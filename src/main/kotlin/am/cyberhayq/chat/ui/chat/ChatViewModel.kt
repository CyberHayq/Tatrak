package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.storage.media.TemporaryMedia
import am.cyberhayq.chat.ui.media.mediaDecodeDispatcher
import am.cyberhayq.chat.ui.settings.appLanguageContext
import am.cyberhayq.chat.ui.state.SnapshotSource
import android.app.Application
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import eu.siacs.conversations.ui.util.Attachment
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.services.XmppConnectionService
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val avatarSize = (34 * application.resources.displayMetrics.density).roundToInt()
    private val textCache = FormattedTextCache()

    /** Read by the snapshot thread; replaced on the main thread. */
    @Volatile private var binding: Binding? = null
    @Volatile private var palette: TextPalette? = null
    /** The chat-list preview's model: snapshots ask nothing of the contact ([SnapshotParams.preview]). */
    @Volatile var preview = false
    private var lastService: XmppConnectionService? = null
    @Volatile private var generation = 0
    /** Makes "still the current chat?" and the publish one step against [bind]'s switch. */
    private val switchLock = Any()

    private data class Binding(
        val conversation: Conversation,
        val generation: Int,
        val unreadAnchorUuid: String?,
        val mentions: MentionTracker = MentionTracker(),
    )

    private val source =
        SnapshotSource(viewModelScope, ChatState()) { service, publish ->
            val binding = binding ?: return@SnapshotSource
            val palette = palette ?: return@SnapshotSource
            // a build for the chat shown before a switch must not replace the new chat's screen
            fun publishIfCurrent(state: ChatState) {
                synchronized(switchLock) { if (binding.generation == generation) publish(state) }
            }
            val replyUuid = reply?.uuid
            val readMarks = ReadMarks.get(application) // read per build: back from Settings, onStart rebuilds
            val showLastSeen = AppSettings(application).isBroadcastLastActivity
            fun params(cachedOnly: Boolean) =
                SnapshotParams(
                    palette = palette,
                    unreadAnchorUuid = binding.unreadAnchorUuid,
                    avatarSize = avatarSize,
                    avatarsCachedOnly = cachedOnly,
                    generation = binding.generation,
                    showLastSeen = showLastSeen,
                    mentions = binding.mentions,
                    preview = preview,
                    replyUuid = replyUuid,
                    readMarks = readMarks,
                )
            val fast =
                ChatSnapshot.build(appLanguageContext(application), service, binding.conversation, params(true), textCache)
            publishIfCurrent(fast)
            if (missingAvatar(fast)) {
                publishIfCurrent(
                    ChatSnapshot.build(appLanguageContext(application), service, binding.conversation, params(false), textCache)
                )
            }
        }

    val state: StateFlow<ChatState> = source.state

    var input by mutableStateOf(TextFieldValue())
    var reply by mutableStateOf<ReplyPreview?>(null)

    /** The group private message's occupant (full JID); set by the fragment together with Conversation.nextCounterpart. */
    var privateTo by mutableStateOf<eu.siacs.conversations.xmpp.Jid?>(null)

    /** Picked attachments waiting for Send, like ConversationFragment's media preview strip. */
    var previews by mutableStateOf<List<Attachment>>(emptyList())

    /** The [previews] that are camera captures or drawn-on photos encrypted into the store: deleted when discarded unsent. */
    val cameraDrafts = HashSet<UUID>()

    /** Previews for chat [heldFor] that is not bound yet (restored, or a result that came first); see ChatFragment.bind. */
    var held: List<Attachment> = emptyList()
    var heldFor: String? = null

    /** The open drawing; shown only while its photo is among the [previews] (a restored one waits for them). */
    var drawing by mutableStateOf<PhotoDrawing?>(null)

    /** Reads [open]'s photo; one that cannot be read closes the drawing and stays attached as it is. */
    fun loadDrawing(open: PhotoDrawing) {
        val uri = previews.firstOrNull { it.uuid == open.key }?.uri
        if (uri == null || open.photo != null) return
        viewModelScope.launch {
            open.photo = withContext(mediaDecodeDispatcher) { PhotoDrawing.load(getApplication(), uri) }
            if (open.photo == null && drawing === open) {
                drawing = null
                toast(R.string.tatrak_drawing_cannot_open)
            }
        }
    }

    /** The chat is on the screen (the fragment is started); the state saved in the background still names the old previews. */
    val started = MutableStateFlow(false)

    /** Puts the drawn-on copy in the photo's place; the photo itself is not written to. */
    fun finishDrawing() {
        val open = drawing ?: return
        val photo = open.photo ?: return
        if (open.saving) return
        if (open.strokes.isEmpty()) {
            drawing = null
            return
        }
        open.saving = true
        val strokes = open.strokes.toList()
        viewModelScope.launch {
            var copy: Attachment? = null
            fun drop() = copy?.uri?.path?.let { File(it).delete() }
            try {
                withContext(mediaDecodeDispatcher) { copy = PhotoDrawing.saveCopy(getApplication(), photo, strokes) }
                // in the background the process can end, and the saved state then needs the old photo
                started.first { it }
            } catch (e: CancellationException) {
                drop() // the chat was closed meanwhile
                throw e
            } catch (e: Exception) {
                Log.w(Config.LOGTAG, "drawing: not saved: ${e.javaClass.simpleName}")
                open.saving = false
                toast(R.string.tatrak_drawing_cannot_save)
                return@launch
            }
            val marked = copy ?: return@launch
            val old = previews.firstOrNull { it.uuid == open.key }
            if (drawing !== open || old == null) { // another chat was opened meanwhile
                drop()
                return@launch
            }
            cameraDrafts += marked.uuid
            previews = previews.map { if (it === old) marked else it }
            drawing = null
            TemporaryMedia.deleteDrafts(cameraDrafts, listOf(old))
        }
    }

    private fun toast(text: Int) {
        val context = appLanguageContext(getApplication())
        Toast.makeText(context, context.getString(text), Toast.LENGTH_LONG).show()
    }

    // the chat screen is gone for good (Back to the list): its unsent camera drafts go with it
    override fun onCleared() {
        TemporaryMedia.deleteDrafts(cameraDrafts, previews + held)
    }

    /** The open schedule picker (Schedule message or Change time); reopened with its old choice after the trust screen. */
    var schedulePick by mutableStateOf<SchedulePick?>(null)

    /** The chat whose composer text is being written as a scheduled message; Send and Schedule wait for it. */
    var scheduling: String? = null

    /** A message to scroll to once the list has it; cleared by the screen when done. */
    var focus by mutableStateOf<MessageFocus?>(null)

    /** A short notice for the top of the chat (string resource): history loading. */
    var notice by mutableStateOf<Int?>(null)

    val conversation: Conversation?
        get() = binding?.conversation

    /** Mentions of the bound chat already shown or jumped to ([MentionTracker.seen]). */
    val seenMentions: Set<String>
        get() = binding?.mentions?.seen.orEmpty()

    fun mentionsSeen(uuids: Collection<String>) {
        binding?.mentions?.markSeen(uuids)
    }

    /**
     * Shows [conversation]; the "Unread messages" divider stays where it was when it opened.
     * [fresh] starts over even for the same chat (each chat preview opens anew).
     */
    fun bind(conversation: Conversation, service: XmppConnectionService, fresh: Boolean = false) {
        val current = binding
        if (fresh || current == null || current.conversation !== conversation) {
            val unreadAnchor = conversation.firstUnreadMessage?.uuid
            synchronized(switchLock) {
                generation++
                binding = Binding(conversation, generation, unreadAnchor)
                notice = null
                // drop the previous chat's messages at once instead of showing them under the new chat
                if (current != null) source.reset(ChatState(generation = generation))
            }
            reply = null
            focus = null
        }
        invalidate(service)
    }

    fun setInput(text: String) {
        input = TextFieldValue(text, TextRange(text.length))
    }

    fun setPalette(palette: TextPalette) {
        if (this.palette != palette) {
            this.palette = palette
            lastService?.let(::invalidate)
        }
    }

    fun invalidate(service: XmppConnectionService) {
        lastService = service
        source.invalidate(service)
    }
}

/** The cached-only snapshot lacks an avatar it should show, so a full pass must follow. */
internal fun missingAvatar(state: ChatState): Boolean =
    state.header.avatar == null ||
        state.items.any {
            (it is MessageItem && it.showAvatar && it.avatar == null) ||
                // a read row always has an avatar ("read-" rows from ChatSnapshot.readMarks)
                (it is ServiceItem && it.key.startsWith("read-") && it.avatar == null) ||
                (it is ReadersItem && it.readers.take(MaxReaderAvatars).any { reader -> reader.avatar == null }) ||
                (it is MessageItem && it.readByAvatars.any { avatar -> avatar == null }) ||
                (it is MessageItem && it.reactions.any { chip -> chip.avatarsPending })
        }
