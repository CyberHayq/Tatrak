package eu.siacs.conversations.ui

import am.cyberhayq.chat.xmpp.StatelessFileShare
import am.cyberhayq.chat.storage.media.TemporaryMedia
import am.cyberhayq.chat.ui.chatlist.ChatFolders
import am.cyberhayq.chat.ui.chatlist.SavedMessages
import am.cyberhayq.chat.ui.common.MenuEntry
import am.cyberhayq.chat.ui.media.mediaDecodeDispatcher
import am.cyberhayq.chat.ui.settings.appLanguageContext
import am.cyberhayq.chat.ui.storage.MediaPrompts
import am.cyberhayq.chat.scheduled.ScheduledDispatcher
import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.ui.chat.SchedulePick
import am.cyberhayq.chat.ui.chat.ScheduleTime
import am.cyberhayq.chat.ui.chat.scheduledFor
import am.cyberhayq.chat.ui.chat.CameraApps
import am.cyberhayq.chat.ui.chat.ChatSnapshot
import am.cyberhayq.chat.ui.common.clearHistoryTicked
import am.cyberhayq.chat.ui.common.confirmAction
import am.cyberhayq.chat.ui.common.confirmClearHistory
import am.cyberhayq.chat.ui.common.deleteFilesText
import am.cyberhayq.chat.ui.chat.ChatActions
import am.cyberhayq.chat.ui.chat.ChatBanner
import am.cyberhayq.chat.ui.chat.ChatScreen
import am.cyberhayq.chat.ui.chat.DownloadQuestion
import am.cyberhayq.chat.ui.chat.PhotoDrawing
import am.cyberhayq.chat.ui.chat.PhotoDrawingScreen
import am.cyberhayq.chat.ui.chat.ChatViewModel
import am.cyberhayq.chat.ui.chat.findMessageOrChild
import am.cyberhayq.chat.ui.chat.FrequentReactions
import am.cyberhayq.chat.ui.chat.LocalSwipeBack
import am.cyberhayq.chat.ui.media.SaveResult
import am.cyberhayq.chat.ui.chat.LocalSwipeMethod
import am.cyberhayq.chat.ui.chat.SwipeMethod
import am.cyberhayq.chat.ui.chat.MentionCandidate
import am.cyberhayq.chat.ui.chat.MessageFocus
import am.cyberhayq.chat.ui.chat.highlightInConference
import am.cyberhayq.chat.ui.chat.ReplyPreview
import am.cyberhayq.chat.ui.chat.reactorAvatarOwner
import am.cyberhayq.chat.ui.chat.reactorWho
import am.cyberhayq.chat.ui.chat.StickerStore
import am.cyberhayq.chat.ui.chat.ScrollAnchor
import am.cyberhayq.chat.ui.chat.SwipeBackLayout
import am.cyberhayq.chat.ui.chat.VoiceSession
import am.cyberhayq.chat.ui.chat.VoiceWaveform
import am.cyberhayq.chat.ui.chat.VoiceRecorder
import am.cyberhayq.chat.ui.chat.Wallpapers
import am.cyberhayq.chat.ui.chat.currentTextPalette
import am.cyberhayq.chat.ui.chat.appendToDraft
import am.cyberhayq.chat.ui.chat.insertLinkAtCursor
import am.cyberhayq.chat.ui.chat.replyId
import am.cyberhayq.chat.ui.chat.replyQuote
import am.cyberhayq.chat.ui.chat.SelectedText
import am.cyberhayq.chat.ui.chat.selectionCopyText
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.commands.CommandScreen
import am.cyberhayq.chat.ui.commands.CommandsSheet
import am.cyberhayq.chat.ui.commands.CommandsViewModel
import am.cyberhayq.chat.ui.commands.LocalCommandsButton
import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.SpannableString
import android.text.Spanned
import android.text.style.URLSpan
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.os.BundleCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import de.gultsch.common.Patterns
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.entities.ReplyTo
import eu.siacs.conversations.entities.TransferablePlaceholder
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.text.FixedURLSpan
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.ui.util.MucDetailsContextMenuHelper
import eu.siacs.conversations.ui.util.PresenceSelector
import eu.siacs.conversations.ui.util.QuoteHelper
import eu.siacs.conversations.ui.util.ShareUtil
import eu.siacs.conversations.ui.util.TrustKeysGate
import eu.siacs.conversations.ui.util.ViewUtil
import eu.siacs.conversations.utils.Compatibility
import eu.siacs.conversations.utils.Emoticons
import eu.siacs.conversations.utils.GeoHelper
import eu.siacs.conversations.utils.MessageUtils
import eu.siacs.conversations.utils.NickValidityChecker
import eu.siacs.conversations.utils.QuickLoader
import eu.siacs.conversations.utils.TimeFrameUtils
import eu.siacs.conversations.utils.UIHelper
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.ChatStateManager
import eu.siacs.conversations.xmpp.jingle.AbstractJingleConnection
import eu.siacs.conversations.xmpp.jingle.Media
import eu.siacs.conversations.xmpp.manager.HttpUploadManager
import eu.siacs.conversations.xmpp.manager.JingleManager
import eu.siacs.conversations.xmpp.manager.MessageArchiveManager
import eu.siacs.conversations.xmpp.manager.ModerationManager
import eu.siacs.conversations.xmpp.mam.MamReference
import im.conversations.android.provider.VCardProvider
import im.conversations.android.xmpp.model.state.Composing
import im.conversations.android.xmpp.model.state.Paused
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/**
 * Hosts the Compose chat screen inside [ConversationsActivity]. Sending, trust checks,
 * attachments and reactions go through the same service and activity methods as
 * [ConversationFragment]; anything not ported is reached via [ConversationsActivity.openClassicConversation].
 *
 * Lives in this package because [XmppFragment.refresh] is package-private.
 */
class ChatFragment : XmppFragment(), ConversationHost, ChatActions {

    /** [chat]: the uuid of the chat the send started in; the retry runs only while that chat is shown. */
    private sealed interface AfterTrust {
        val chat: String?

        /** [to]: the group private-message target; [text], [reply], [editing]: the composer it confirmed (uuids). */
        data class Text(override val chat: String?, val to: Jid?, val text: String, val reply: String?, val editing: String?) : AfterTrust

        /** [text]: the composer's text that goes after the files. */
        data class Attachments(val attachments: List<Attachment>, override val chat: String?, val text: Text?) : AfterTrust

        /** Schedule message: the composer's [text] it confirmed, for [due]. */
        data class Schedule(override val chat: String?, val text: String, val due: Long) : AfterTrust

        /** The scheduled sheet's Send now, for row [uuid] as the user saw it. */
        data class SendScheduled(override val chat: String?, val uuid: String, val state: Int, val reason: Int) : AfterTrust
    }

    private val viewModelLazy = lazy { ViewModelProvider(this)[ChatViewModel::class.java] }
    private val viewModel by viewModelLazy
    private val commandsLazy = lazy { ViewModelProvider(this)[CommandsViewModel::class.java] }
    private val commands by commandsLazy
    private val voiceRecorder by lazy { VoiceRecorder(requireContext().applicationContext) }
    private var voiceWarning: androidx.appcompat.app.AlertDialog? = null
    // open "Clear history" of the shown chat; dismissed when another chat is shown
    private var clearing: androidx.appcompat.app.AlertDialog? = null
    /** "Clear history" open before a recreation: its chat and checkbox, until that chat is bound again. */
    private var clearAgain: Pair<String, Boolean>? = null

    private val voiceBarActions by lazy { VoiceSession.barActions(requireActivity()) }

    private var conversation: Conversation? = null
    private var pendingUuid: String? = null
    /** Picker results that arrived before the service was bound (process death), and the chat they are for. */
    private var pendingAttachments: List<Attachment>? = null
    private var pendingFor: String? = null
    /** Per launcher ([RESULT_GALLERY], …): the chat it was opened in; its result goes nowhere else. */
    private var resultFor = Bundle()

    /** Files whose "Send N files?" question is open, or restored after a recreation that took the dialog away. */
    private var confirming: List<Attachment>? = null
    private var confirmFor: String? = null
    private var confirmShown = false
    private var pendingExtras: Bundle? = null
    private var afterTrust: AfterTrust? = null
    /** The trust screen said yes before the chat and its composer were bound again (recreation): [bind] runs it. */
    private var trustApproved = false
    /** That yes was the screen's "disable encryption". */
    private var trustDisabled = false
    private var afterPermissions: (() -> Unit)? = null
    private var userTyping = false
    private var typingTimeout: Job? = null
    /** Newest message on screen; sent again on resume because the activity ignores reads while paused. */
    private var lastVisibleUuid: String? = null
    /** Loading history up to a search result; see [showMessage]. */
    private var jumpJob: Job? = null

    private val trustKeysLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) {
                // not sent: the files wait in the composer again
                (afterTrust as? AfterTrust.Attachments)?.let { addPreviews(it.attachments, it.chat) }
                afterTrust = null
                return@registerForActivityResult
            }
            trustDisabled = result.data?.getBooleanExtra("disabled", false) == true
            val c = conversation
            if (c == null || xmppConnectionService == null || !showing(c)) trustApproved = true else runAfterTrust()
        }

    /** The send the trust screen confirmed, only into the chat and composer state it was confirmed for. */
    private fun runAfterTrust() {
        val pending = afterTrust
        afterTrust = null
        trustApproved = false
        // confirmed for OMEMO, and the chat lost it meanwhile (a group made open) without the user turning it off:
        // nothing goes unencrypted, the files wait in the composer again
        if (pending != null && !trustDisabled && conversation?.nextEncryption != Message.ENCRYPTION_AXOLOTL) {
            if (stillShowing(pending.chat)) {
                if (pending is AfterTrust.Attachments) addPreviews(pending.attachments, pending.chat)
                notSent()
            }
            return
        }
        when (pending) {
            is AfterTrust.Text ->
                when {
                    !stillShowing(pending.chat) -> Unit
                    privateTarget(conversation) != pending.to ->
                        Toast.makeText(requireContext(), R.string.tatrak_chat_recipient_changed, Toast.LENGTH_LONG).show()
                    // sendMessage would send previews first, or another reply or edit
                    viewModel.input.text != pending.text || viewModel.previews.isNotEmpty() ||
                        viewModel.reply?.uuid != pending.reply || conversation?.correctingMessage?.uuid != pending.editing -> notSent()
                    else -> sendMessage()
                }
            is AfterTrust.Attachments -> if (stillShowing(pending.chat)) commitAttachments(pending.attachments, text = pending.text)
            is AfterTrust.Schedule -> {
                val c = conversation
                when {
                    !stillShowing(pending.chat) || c == null -> Unit
                    viewModel.input.text != pending.text || !schedulable(c, pending.text) -> notSent()
                    // the time passed while the trust screen was open: the picker again, with the old choice
                    pending.due < System.currentTimeMillis() + ScheduleTime.MIN_AHEAD_MS -> viewModel.schedulePick = SchedulePick(pending.due, c.uuid, text = pending.text)
                    else -> scheduleComposer(c, pending.due)
                }
            }
            is AfterTrust.SendScheduled -> conversation?.takeIf { stillShowing(pending.chat) }?.let { sendScheduledNow(it, pending.uuid, pending.state, pending.reason) }
            null -> Unit
        }
    }

    private val pickMediaLauncher =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            val chat = resultChat(RESULT_GALLERY)
            if (uris.isNotEmpty()) addPreviews(Attachment.of(requireContext(), uris, null), chat)
        }

    private val openDocumentsLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            val chat = resultChat(RESULT_FILES)
            if (uris.isNotEmpty()) addPreviews(uris.flatMap { Attachment.ofChosenFile(requireContext(), it) }, chat)
        }

    /** Where the camera app writes the photo; kept across recreation like the classic STATE_PHOTO_URI. */
    private var pendingPhotoUri: Uri? = null

    private val takePhotoLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = pendingPhotoUri
            pendingPhotoUri = null
            val chat = resultChat(RESULT_PHOTO)
            if (result.resultCode == Activity.RESULT_OK && uri != null) {
                // the draft is the encrypted capture; the plain one only if encrypting failed. The view
                // model's scope, not the fragment: a rotation while encrypting must not lose the photo
                val context = requireContext().applicationContext
                viewModel.viewModelScope.launch {
                    val stored = withContext(Dispatchers.IO) { uri.path?.let { TemporaryMedia.encryptCapture(context, File(it)) } }
                    val added = Attachment.of(context, stored?.let(Uri::fromFile) ?: uri, Attachment.Type.IMAGE)
                    viewModel.cameraDrafts += added.map { it.uuid } // the plain capture too: a dropped draft deletes it
                    // another chat opened meanwhile: addPreviews deletes the draft (the composer shown is the view
                    // model's, also when this fragment was recreated in between)
                    addPreviews(added, chat)
                }
            }
        }

    /** ConversationFragment ATTACHMENT_CHOICE_RECORD_VIDEO: the camera app returns the video in the result. */
    private val recordVideoLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val chat = resultChat(RESULT_VIDEO)
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                addPreviews(Attachment.extractAttachments(requireContext(), data, Attachment.Type.FILE), chat)
            }
        }

    // ConversationFragment.handlePositiveActivityResult for ATTACHMENT_CHOICE_CONTACT
    private val pickContactLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val chat = resultChat(RESULT_CONTACT)
            if (result.resultCode != Activity.RESULT_OK || data == null) {
                return@registerForActivityResult
            }
            val vCard =
                try {
                    VCardProvider(requireContext()).vCardFromPickIntent(data.data)
                } catch (e: IllegalArgumentException) {
                    Toast.makeText(requireContext(), R.string.invalid_contact, Toast.LENGTH_LONG).show()
                    Log.d(Config.LOGTAG, "could not find vcf uri", e)
                    return@registerForActivityResult
                }
            addPreviews(Attachment.of(vCard, "text/x-vcard"), chat)
        }

    private val shareLocationLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val chat = resultChat(RESULT_LOCATION)
            if (result.resultCode != Activity.RESULT_OK || data == null || !stillShowing(chat)) {
                return@registerForActivityResult
            }
            // same geo URI as ConversationFragment.handlePositiveActivityResult
            val latitude = data.getDoubleExtra("latitude", 0.0)
            val longitude = data.getDoubleExtra("longitude", 0.0)
            val accuracy = data.getIntExtra("accuracy", 0)
            val geo =
                if (accuracy > 0) {
                    Uri.parse(String.format("geo:%s,%s;u=%s", latitude, longitude, accuracy))
                } else {
                    Uri.parse(String.format("geo:%s,%s", latitude, longitude))
                }
            commitAttachments(Attachment.of(requireContext(), geo, Attachment.Type.LOCATION))
        }

    private val wallpaperPicker =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            val chat = resultChat(RESULT_WALLPAPER)
            if (uri == null || chat != shownUuid()) return@registerForActivityResult
            val context = appLanguageContext(requireContext())
            lifecycleScope.launch {
                val spec = Wallpapers.importPhoto(context, uri)
                if (spec == null) {
                    Toast.makeText(context, R.string.tatrak_wallpaper_failed, Toast.LENGTH_SHORT).show()
                } else if (chat == conversation?.uuid) {
                    // the import takes a while: only the chat it was picked for
                    setWallpaper(spec)
                }
            }
        }

    private val stickerPicker =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            if (uris.isEmpty()) return@registerForActivityResult
            val context = requireContext().applicationContext
            lifecycleScope.launch { StickerStore.import(context, uris) }
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val action = afterPermissions
            afterPermissions = null
            if (result[Manifest.permission.RECORD_AUDIO] == true) {
                XmppConnectionService.toggleForegroundService(activity as? XmppActivity)
            }
            if (result.values.all { it }) {
                action?.invoke()
            } else {
                // the message for the first denied permission, as ConversationFragment
                val res =
                    when (result.entries.firstOrNull { !it.value }?.key) {
                        Manifest.permission.RECORD_AUDIO -> R.string.no_microphone_permission
                        Manifest.permission.CAMERA -> R.string.no_camera_permission
                        else -> R.string.no_storage_permission
                    }
                Toast.makeText(
                        requireContext(),
                        getString(res, getString(R.string.app_name)),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }

    /** Registers its permission request here: a fragment may do so only before it is created. */
    private var calls: RtpCallStarter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        calls = RtpCallStarter(requireXmppActivity(), this)
        if (conversation == null) {
            pendingUuid = savedInstanceState?.getString(STATE_CONVERSATION_UUID)
        }
        // the trust screen's result can arrive in a recreated fragment (rotation, process death)
        savedInstanceState?.let { state ->
            val chat = state.getString(STATE_TRUST_CHAT)
            val trustText =
                state.getStringArray(STATE_TRUST_TEXT)?.let { (text, to, reply, editing) ->
                    AfterTrust.Text(chat, to?.let { Jid.of(it) }, text.orEmpty(), reply, editing)
                }
            afterTrust =
                BundleCompat.getParcelableArrayList(state, STATE_TRUST_ATTACHMENTS, Attachment::class.java)
                    ?.let { AfterTrust.Attachments(it, chat, trustText) }
                    ?: trustText
                    ?: state.getString(STATE_TRUST_SCHEDULE_TEXT)?.let { AfterTrust.Schedule(chat, it, state.getLong(STATE_TRUST_SCHEDULE_DUE)) }
                    ?: state.getString(STATE_TRUST_SEND_SCHEDULED)?.let { uuid ->
                        val (rowState, reason) = state.getIntArray(STATE_TRUST_SEND_SCHEDULED_SEEN) ?: intArrayOf(0, 0)
                        AfterTrust.SendScheduled(chat, uuid, rowState, reason)
                    }
            trustApproved = state.getBoolean(STATE_TRUST_APPROVED)
            trustDisabled = state.getBoolean(STATE_TRUST_DISABLED)
            state.getBundle(STATE_RESULT_CHAT)?.let { resultFor = it }
            pendingAttachments = BundleCompat.getParcelableArrayList(state, STATE_PENDING_ATTACHMENTS, Attachment::class.java)
            pendingFor = state.getString(STATE_PENDING_CHAT)
        }
        pendingPhotoUri = savedInstanceState?.getString(STATE_PHOTO_URI)?.let(Uri::parse)
        // a share's question outlives a recreation (rotation, a changed style) as the classic previews do
        confirming = savedInstanceState?.let { BundleCompat.getParcelableArrayList(it, STATE_CONFIRM_ATTACHMENTS, Attachment::class.java) }
        confirmFor = savedInstanceState?.getString(STATE_CONFIRM_CHAT)
        clearAgain = savedInstanceState?.getString(STATE_CLEAR_CHAT)?.let { it to savedInstanceState.getBoolean(STATE_CLEAR_TICKED) }
        // a rotation keeps them in the view model; this is for a recreated process. Held for their chat until it
        // binds: another chat may be bound first (an intent processed before the restore)
        savedInstanceState
            ?.let { BundleCompat.getParcelableArrayList(it, STATE_MEDIA_PREVIEWS, Attachment::class.java) }
            ?.let {
                if (viewModel.previews.isEmpty() && viewModel.held.isEmpty()) {
                    viewModel.held = it
                    viewModel.heldFor = savedInstanceState.getString(STATE_MEDIA_PREVIEWS_CHAT)
                    savedInstanceState.getStringArrayList(STATE_CAMERA_DRAFTS)?.mapTo(viewModel.cameraDrafts, UUID::fromString)
                    viewModel.drawing = savedInstanceState.getBundle(STATE_DRAWING)?.let(PhotoDrawing::restore)
                }
            }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layout = SwipeBackLayout(requireActivity())
        // two panes: the chat is not on the back stack, nothing to swipe back to
        layout.swipeEnabled = !ConversationsActivity.isTabletView(requireActivity())
        layout.addView(
            ComposeView(requireContext()).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    val swipeMethod = SwipeMethod.remember()
                    SideEffect { layout.dragEnabled = swipeMethod == SwipeMethod.TELEGRAM }
                    val openCommands = if (commands.commands.isNotEmpty()) ({ commands.sheet = true }) else null
                    CompositionLocalProvider(
                        LocalSwipeBack provides layout,
                        LocalSwipeMethod provides swipeMethod,
                        LocalCommandsButton provides openCommands,
                    ) {
                        TatrakTheme {
                            val palette = currentTextPalette()
                            LaunchedEffect(palette) { viewModel.setPalette(palette) }
                            val state by viewModel.state.collectAsStateWithLifecycle()
                            ChatScreen(
                                state = state,
                                input = viewModel.input,
                                onInputChange = ::onInputChange,
                                reply = viewModel.reply?.let { it.copy(thumbnail = it.uuid == state.replyThumbnailUuid) },
                                privateTo = viewModel.privateTo?.resource,
                                actions = this@ChatFragment,
                                voice = VoiceSession.playback,
                                recording = voiceRecorder.state,
                                voiceBar = VoiceSession.bar,
                                voiceBarActions = voiceBarActions,
                                focus = viewModel.focus,
                                onFocused = { if (viewModel.focus == it) viewModel.focus = null },
                                previews = viewModel.previews.map { it.uuid.toString() },
                                notice = viewModel.notice,
                                onNoticeShown = { viewModel.notice = null },
                                seenMentions = viewModel.seenMentions,
                                startAt = startAt,
                                schedulePick = viewModel.schedulePick,
                            )
                            CommandsOverlay()
                            val drawing = viewModel.drawing?.takeIf { open -> viewModel.previews.any { it.uuid == open.key } }
                            // a line drawn to the right is not a swipe back to the list
                            SideEffect { layout.swipeEnabled = drawing == null && !ConversationsActivity.isTabletView(requireActivity()) }
                            if (drawing != null) {
                                PhotoDrawingScreen(
                                    drawing,
                                    onLoad = { viewModel.loadDrawing(drawing) },
                                    onDone = viewModel::finishDrawing,
                                    onClose = { viewModel.drawing = null },
                                )
                            }
                        }
                    }
                }
            }
        )
        return layout
    }

    /** Set by [ConversationsActivity.showConversation] when this chat slides in over the list. */
    var slideAfterLoad = false

    /** Where the list opens: the preview card's place when this chat took over from it ([PreviewHandOff]). */
    private var startAt: ScrollAnchor? = null
    /** The next enter replaces a preview card that already shows this chat full size: no push. */
    private var enterFromPreview = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // slide in once the first messages are laid out (listReady)
        if (slideAfterLoad) postponeForFirstMessages()
    }

    override fun listReady() {
        if (!slideAfterLoad) return
        slideAfterLoad = false
        startAfterFirstMessages()
    }

    /** Animators, not the old view animations: only these can follow a back gesture. */
    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? {
        val fromPreview = enter && enterFromPreview
        if (enter) enterFromPreview = false
        return chatAnimator(this, nextAnim, fromPreview)
    }

    private fun saveTrustText(outState: Bundle, trust: AfterTrust.Text) =
        outState.putStringArray(STATE_TRUST_TEXT, arrayOf(trust.text, trust.to?.toString(), trust.reply, trust.editing))

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // also before the service found the chat again (a second recreation)
        shownUuid()?.let { outState.putString(STATE_CONVERSATION_UUID, it) }
        when (val trust = afterTrust) {
            is AfterTrust.Attachments -> {
                outState.putParcelableArrayList(STATE_TRUST_ATTACHMENTS, ArrayList(trust.attachments))
                trust.text?.let { saveTrustText(outState, it) }
            }
            is AfterTrust.Text -> saveTrustText(outState, trust)
            is AfterTrust.Schedule -> {
                outState.putString(STATE_TRUST_SCHEDULE_TEXT, trust.text)
                outState.putLong(STATE_TRUST_SCHEDULE_DUE, trust.due)
            }
            is AfterTrust.SendScheduled -> {
                outState.putString(STATE_TRUST_SEND_SCHEDULED, trust.uuid)
                outState.putIntArray(STATE_TRUST_SEND_SCHEDULED_SEEN, intArrayOf(trust.state, trust.reason))
            }
            null -> Unit
        }
        afterTrust?.let { outState.putString(STATE_TRUST_CHAT, it.chat) }
        outState.putBoolean(STATE_TRUST_APPROVED, trustApproved)
        outState.putBoolean(STATE_TRUST_DISABLED, trustDisabled)
        outState.putBundle(STATE_RESULT_CHAT, Bundle(resultFor))
        pendingAttachments?.let {
            outState.putParcelableArrayList(STATE_PENDING_ATTACHMENTS, ArrayList(it))
            outState.putString(STATE_PENDING_CHAT, pendingFor)
        }
        pendingPhotoUri?.let { outState.putString(STATE_PHOTO_URI, it.toString()) }
        confirming?.let {
            outState.putParcelableArrayList(STATE_CONFIRM_ATTACHMENTS, ArrayList(it))
            outState.putString(STATE_CONFIRM_CHAT, confirmFor)
        }
        (clearHistoryTicked(clearing)?.let { ticked -> shownUuid()?.let { it to ticked } } ?: clearAgain)?.let { (chat, ticked) ->
            outState.putString(STATE_CLEAR_CHAT, chat)
            outState.putBoolean(STATE_CLEAR_TICKED, ticked)
        }
        val (previews, previewsFor) =
            if (viewModel.previews.isNotEmpty()) viewModel.previews to viewModel.conversation?.uuid
            else viewModel.held to viewModel.heldFor
        if (previews.isNotEmpty()) {
            outState.putParcelableArrayList(STATE_MEDIA_PREVIEWS, ArrayList(previews))
            outState.putString(STATE_MEDIA_PREVIEWS_CHAT, previewsFor)
            outState.putStringArrayList(STATE_CAMERA_DRAFTS, viewModel.cameraDrafts.mapTo(ArrayList()) { it.toString() })
            viewModel.drawing?.let { outState.putBundle(STATE_DRAWING, it.save()) }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.started.value = true
        VoiceSession.setChatShown(shownUuid())
        val service = xmppConnectionService ?: return
        val c = conversation ?: return
        // extras handed to reInit before this fragment was added
        val extras = pendingExtras
        pendingExtras = null
        bind(service, c, extras)
    }

    override fun onResume() {
        super.onResume()
        view?.post { lastVisibleUuid?.let(::markRead) }
    }

    override fun onStop() {
        super.onStop()
        viewModel.started.value = false
        VoiceSession.clearChatShown(shownUuid())
        // like RecordingActivity.onStop: leaving the screen discards the recording
        if (voiceRecorder.state.value.active) stopRecording(send = false)
        voiceWarning?.dismiss() // shown again by the next hold; dismissing does not accept it
        voiceWarning = null
        val c = conversation ?: return
        saveDraft(c)
        xmppConnectionService?.notificationService?.setOpenConversation(null)
    }

    override fun onDestroy() {
        // leaving the chat ends a private message; a configuration change of the open chat keeps it
        if (activity?.isChangingConfigurations != true) conversation?.takeIf { it.mode == Conversation.MODE_MULTI }?.nextCounterpart = null
        clearing?.dismiss() // replaced by the classic screen, or recreated
        super.onDestroy()
    }

    override fun getConversation(): Conversation? = conversation

    /** Called by the activity like [ConversationFragment.reInit]. */
    fun reInit(conversation: Conversation, extras: Bundle?) {
        QuickLoader.set(conversation.uuid)
        // only a chat made for this open takes it, never one already shown that the activity re-inits
        val handOff = if (isAdded) null else takePreviewHandOff(conversation.uuid, this)
        // read when the view is made, which follows
        startAt = handOff?.startAt
        enterFromPreview = handOff != null
        val previous = this.conversation
        // a group private message lasts only while its chat stays open: every entry from outside ends it, except the
        // private-message entry itself; a share or forward into the open chat says so
        if (previous != null && previous !== conversation) endPrivate(previous)
        if (extras?.getBoolean(ConversationsActivity.EXTRA_IS_PRIVATE_MESSAGE, false) != true) {
            val content = extras != null && (extras.containsKey(Intent.EXTRA_STREAM) || extras.containsKey(Intent.EXTRA_TEXT))
            endPrivate(conversation, notice = content && conversation === previous)
        }
        if (previous != null && previous !== conversation) {
            clearing?.dismiss()
            clearing = null
            saveDraft(previous)
            // ConversationFragment.saveMessageDraftStopAudioPlayer clears the media previews too
            dropPreviews()
            voiceRecorder.stop(keep = false)
            if (commandsLazy.isInitialized()) commands.leave()
        }
        this.conversation = conversation
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) VoiceSession.setChatShown(conversation.uuid)
        // as ConversationFragment.reInit: a read chat opens with the last pages only, so loaded
        // history does not keep growing (and every snapshot with it) across visits
        // history keeps its loaded pages when a preview card hands over: the card may show an older message
        if (extras != null && conversation.isRead && handOff == null) conversation.trim()
        val service = xmppConnectionService
        if (service == null || !isAdded) {
            pendingExtras = extras
            return
        }
        bind(service, conversation, extras)
    }

    override fun onBackendConnected() {
        val service = xmppConnectionService ?: return
        VoiceSession.bound(service)
        var c = conversation
        if (c == null) {
            val uuid = pendingUuid ?: return
            c = service.findConversationByUuid(uuid)
            if (c == null) {
                // restored after process death, but the chat is gone: leave like ConversationFragment
                (activity as? ConversationsActivity)?.onConversationArchived(null)
                return
            }
            conversation = c
        }
        pendingUuid = null
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) VoiceSession.setChatShown(c.uuid)
        val extras = pendingExtras
        pendingExtras = null
        bind(service, c, extras)
    }

    override fun refresh() {
        val service = xmppConnectionService ?: return
        val c = conversation ?: return
        if (!service.isConversationStillOpen(c)) {
            (activity as? ConversationsActivity)?.onConversationArchived(c)
            return
        }
        syncPrivate(c)
        dropDeletedReply()
        viewModel.invalidate(service)
        commands.refresh(c)
    }

    private fun bind(service: XmppConnectionService, c: Conversation, extras: Bundle?) {
        if (!service.isConversationStillOpen(c)) {
            (activity as? ConversationsActivity)?.onConversationArchived(c)
            return
        }
        if (viewModel.conversation !== c) {
            // the files in the composer are its chat's (a configuration change keeps them in the view model)
            if (viewModel.conversation?.uuid != c.uuid) dropPreviews()
            // a new view model is a new entry (a configuration change keeps the old one): no private message carries over
            if (c.mode == Conversation.MODE_MULTI) c.nextCounterpart = null
            viewModel.bind(c, service)
            viewModel.setInput(roomDraft(c))
            userTyping = false
            lastVisibleUuid = null
        } else {
            viewModel.invalidate(service)
        }
        syncPrivate(c)
        commands.refresh(c)
        c.messagesLoaded.set(true)
        service.notificationService.setOpenConversation(c)
        extras?.let { processExtras(c, it) }
        if (!confirmShown) confirming?.let { if (stillShowing(confirmFor)) confirmAttachments(it) else confirming = null }
        clearAgain?.let { (chat, ticked) ->
            clearAgain = null
            if (stillShowing(chat)) showClearHistory(c, ticked)
        }
        // work held until its chat is bound (a recreation): run in that chat, dropped in another; cleared first
        val held = viewModel.held
        if (held.isNotEmpty()) {
            val chat = viewModel.heldFor
            viewModel.held = emptyList()
            viewModel.heldFor = null
            addPreviews(held, chat)
        }
        pendingAttachments?.let {
            val chat = pendingFor
            pendingAttachments = null
            pendingFor = null
            if (stillShowing(chat)) commitAttachments(it, c)
        }
        if (trustApproved) runAfterTrust()
        fetchDevicesIfUnknown(c)
        SavedMessages.fetchHistoryIfEmpty(c)
    }

    /**
     * Tatrak: a contact with a trusted OMEMO key but no session and no known device (a backup
     * import keeps its keys, not its sessions) passes the trust check before a send, so the send
     * fails until its device list arrives by PEP. Fetch the list once per bind; the next send's
     * check then sees devices without a session and builds them. A contact with no trusted key
     * already makes that check fetch, and an established chat has sessions: neither sends an IQ.
     */
    private fun fetchDevicesIfUnknown(c: Conversation) {
        if (c.mode != Conversation.MODE_SINGLE || c.contact.isSelf) return
        if (c.nextEncryption != Message.ENCRYPTION_AXOLOTL || !c.account.isOnlineAndConnected) return
        val axolotl = c.account.axolotlService ?: return
        val jid = c.address.asBareJid() // AxolotlService.getCryptoTargets of a 1:1 chat
        if (axolotl.hasEmptyDeviceList(jid) && axolotl.getNumTrustedKeys(jid) > 0) axolotl.fetchDeviceIds(jid)
    }

    // --- composer ---------------------------------------------------------------------------

    private fun onInputChange(value: TextFieldValue) {
        val old = viewModel.input.text
        viewModel.input = value
        if (value.text != old) onTextChanged(value.text)
    }

    /** Chat states as EditMessage + ConversationFragment.onTyping… send them. */
    private fun onTextChanged(text: String) {
        val c = conversation ?: return
        if (xmppConnectionService == null) return
        typingTimeout?.cancel()
        typingTimeout =
            viewLifecycleOwner.lifecycleScope.launch {
                delay(Config.TYPING_TIMEOUT * 1000L)
                if (userTyping) {
                    userTyping = false
                    ChatStateManager.send(c, Paused::class.java)
                }
            }
        if (!userTyping && text.isNotEmpty()) {
            userTyping = true
            ChatStateManager.send(c, Composing::class.java)
        } else if (text.isEmpty()) {
            userTyping = false
            ChatStateManager.send(c, Config.DEFAULT_CHAT_STATE)
            if (storeNextMessage(c, "")) {
                (activity as? ConversationsActivity)?.onConversationsListItemUpdated()
            }
        }
    }

    private fun saveDraft(c: Conversation) {
        if (xmppConnectionService == null) return
        val text = viewModel.input.text
        // the composer's text is a private message's while it shows the bar, even if the target was ended elsewhere
        if (viewModel.privateTo == null) storeNextMessage(c, text)
        typingTimeout?.cancel()
        userTyping = false
        ChatStateManager.send(c, if (text.isEmpty()) Config.DEFAULT_CHAT_STATE else Paused::class.java)
    }

    /** ConversationFragment.storeNextMessage. */
    private fun storeNextMessage(
        c: Conversation,
        text: String,
        service: XmppConnectionService? = xmppConnectionService,
    ): Boolean {
        service ?: return false
        // Tatrak: the draft is the room's; a private message's text never goes there
        if (privateTarget(c) != null) return false
        val participating =
            c.mode == Conversational.MODE_SINGLE || c.mucOptions.participating()
        if (c.status != Conversation.STATUS_ARCHIVED && participating && c.setNextMessage(text)) {
            service.updateConversation(c)
            return true
        }
        return false
    }

    override fun send() = sendMessage()

    /** The sequence of ConversationFragment.sendMessage(), minus PGP which stays classic. */
    private fun sendMessage() {
        // ConversationFragment.sendMessage: with previews, Send commits them; Tatrak: the text goes after them
        val previews = viewModel.previews
        if (previews.isNotEmpty()) {
            // the text cannot go yet (no service): both stay in the composer
            if (viewModel.input.text.isNotEmpty() && (conversation == null || xmppConnectionService == null)) return
            val text = conversation?.let(::textWithFiles)
            viewModel.previews = emptyList()
            commitAttachments(previews, text = text)
            return
        }
        val c = conversation ?: return
        val service = xmppConnectionService ?: return
        // Tatrak: the composer's text is being written as a scheduled message; Send would send it twice
        if (viewModel.scheduling == c.uuid) return
        // the composer and the send target must agree; when something ended or changed the target behind the composer
        // (a late callback of an older fragment), nothing is sent and the composer follows the target
        if (syncPrivate(c)) {
            Toast.makeText(requireContext(), R.string.tatrak_chat_recipient_changed, Toast.LENGTH_LONG).show()
            refresh()
            return
        }
        val typed = viewModel.input.text
        dropDeletedReply()
        if (c.correctingMessage?.type.let { it == Message.TYPE_RETRACTED || it == Message.TYPE_HIDDEN }) return cancelEdit()
        val reply = viewModel.reply
        val quote = if (c.correctingMessage == null) replyQuote(typed) else ""
        val body = quote + typed
        if (body.isEmpty()) return
        if (c.nextEncryption == Message.ENCRYPTION_PGP) {
            openClassic()
            return
        }
        if (trustKeysIfNeeded(c, AfterTrust.Text(c.uuid, privateTarget(c), typed, reply?.uuid, c.correctingMessage?.uuid))) return
        val message: Message
        // a private message is never an edit (entering PM clears it; this also covers a correction not loaded yet)
        val correcting = if (privateTarget(c) != null) null else c.correctingMessage
        if (correcting == null) {
            message = textMessage(c, quote, typed)
        } else {
            message = correcting
            val uuid = message.uuid
            // the quote fallback was hidden while editing; put it back in front of the new text
            val edited = keptFallback(message) + body
            // this resets both encryption and fingerprint; when using axolotl fingerprint will be
            // added again on send
            message.putEdited(Message.BodyVersion(edited, c.nextEncryption, null))
            check(DatabaseBackend.getInstance(requireContext()).updateMessage(message, uuid)) {
                "Could not update message after edit"
            }
        }
        service.sendMessage(message)
        messageSent(c)
    }

    /** The quote of the composer's reply that goes before [typed]. */
    private fun replyQuote(typed: String): String =
        viewModel.reply?.takeIf { typed.isNotEmpty() }?.let { quoteBlock(it.text) + "\n" }.orEmpty()

    /** The composer's text as a new message, with the reference to the message it replies to. */
    private fun textMessage(c: Conversation, quote: String, typed: String): Message {
        val message = Message(c, quote + typed, c.nextEncryption)
        Message.configurePrivateMessage(message)
        if (quote.isNotEmpty()) {
            message.replyTo = viewModel.reply?.let { message(it.uuid) }?.let { replyTo(c, it, quote) }
        }
        return message
    }

    /** The composer's text to send after its files; null when they go alone: no text, or an edit, a private message, PGP. */
    private fun textWithFiles(c: Conversation): AfterTrust.Text? {
        val typed = viewModel.input.text
        if (typed.isBlank() || c.correctingMessage != null || privateTarget(c) != null || viewModel.privateTo != null ||
            viewModel.scheduling == c.uuid || c.nextEncryption == Message.ENCRYPTION_PGP) return null
        dropDeletedReply()
        return AfterTrust.Text(c.uuid, null, typed, viewModel.reply?.uuid, null)
    }

    /**
     * Sends the composer's [text], after the preparation of its [files] has started; [sent] ends as they are sent. The
     * service adds a file to the chat only when it is ready (a video after its compression), so it is moved above the text then, where it stands when
     * loaded from the database. Text changed since Send stays in the composer.
     */
    private fun sendAfter(
        files: List<ListenableFuture<Message>>,
        sent: List<ListenableFuture<*>>,
        c: Conversation,
        text: AfterTrust.Text,
        service: XmppConnectionService,
    ) {
        if (!showing(c)) return
        // a draft restored after a process death is trimmed
        fun AfterTrust.Text.trimmed() = copy(text = this.text.trim())
        val current = textWithFiles(c) ?: return
        if (current.trimmed() != text.trimmed()) return
        val message = textMessage(c, replyQuote(current.text), current.text)
        message.setTime(message.timeSent + 1)
        service.sendMessage(message)
        messageSent(c)
        sent.forEach {
            it.addListener({ filesAbove(c, files, message); service.updateConversationUi() }, ContextCompat.getMainExecutor(service))
        }
    }

    /** Moves the ready ones of [files], those of one send in their order, above the later ones and [text]; the rest stays. */
    private fun filesAbove(c: Conversation, files: List<ListenableFuture<Message>>, text: Message) {
        val ready = files.filter { it.isDone }.mapNotNull { runCatching { Futures.getDone(it) }.getOrNull() } + text
        for (i in ready.lastIndex - 1 downTo 0) c.moveAbove(ready[i], ready.drop(i + 1))
    }

    // --- scheduled messages ------------------------------------------------------------------

    override fun scheduleMessage() {
        val c = conversation ?: return
        val text = viewModel.input.text
        if (!schedulable(c, text) || viewModel.scheduling == c.uuid) return
        viewModel.schedulePick = SchedulePick(ScheduleTime.default(System.currentTimeMillis(), ZoneId.systemDefault()), c.uuid, text = text)
    }

    override fun dismissSchedulePick() {
        viewModel.schedulePick = null
    }

    override fun schedulePicked(pick: SchedulePick, due: Long) {
        viewModel.schedulePick = null
        val c = conversation ?: return
        if (!stillShowing(pick.chat)) return
        val uuid = pick.uuid
        if (uuid == null) {
            // the composer changed while the picker was open (a share appended to it, say): not this text
            if (viewModel.input.text != pick.text) notSent() else scheduleComposer(c, due)
        } else {
            xmppConnectionService?.let { whenApplied(ScheduledDispatcher.get(it).reschedule(uuid, due, pick.state, pick.reason)) }
        }
    }

    /**
     * The composer as Schedule message takes it: text only (no reply, edit, attachments, recording or private message),
     * in a chat the user writes in, plaintext or OMEMO.
     */
    private fun schedulable(c: Conversation, text: String): Boolean =
        text.isNotBlank() && viewModel.previews.isEmpty() && viewModel.reply == null && c.correctingMessage == null &&
            privateTarget(c) == null && !voiceRecorder.state.value.active &&
            (c.mode != Conversation.MODE_MULTI || c.mucOptions.participating()) &&
            (c.nextEncryption == Message.ENCRYPTION_NONE || c.nextEncryption == Message.ENCRYPTION_AXOLOTL)

    /**
     * [sendMessage]'s checks in its order (the private-message target, the trust screen), then the row; the composer and
     * the draft are emptied only once the row is written and while the composer still holds the text.
     */
    private fun scheduleComposer(c: Conversation, due: Long) {
        val service = xmppConnectionService ?: return
        if (syncPrivate(c)) {
            Toast.makeText(requireContext(), R.string.tatrak_chat_recipient_changed, Toast.LENGTH_LONG).show()
            refresh()
            return
        }
        val text = viewModel.input.text
        if (!schedulable(c, text)) {
            notSent()
            return
        }
        if (trustKeysIfNeeded(c, AfterTrust.Schedule(c.uuid, text, due))) return
        if (viewModel.scheduling != null) return
        viewModel.scheduling = c.uuid
        Futures.addCallback(
            ScheduledDispatcher.get(service).schedule(c, text, due),
            object : FutureCallback<String> {
                override fun onSuccess(result: String) {
                    viewModel.scheduling = null
                    if (isAdded && showing(c) && viewModel.input.text == text) messageSent(c)
                }

                override fun onFailure(t: Throwable) {
                    viewModel.scheduling = null
                    context?.let { Toast.makeText(it, R.string.tatrak_scheduled_failed, Toast.LENGTH_LONG).show() }
                }
            },
            ContextCompat.getMainExecutor(requireContext()),
        )
    }

    /** Send now: the trust screen when keys need a decision, as for a send; never the composer's text. */
    override fun sendScheduledNow(row: ScheduledStore.Row) {
        val c = conversation ?: return
        if (row.conversation != c.uuid) return
        sendScheduledNow(c, row.uuid, row.state, row.reason)
    }

    private fun sendScheduledNow(c: Conversation, uuid: String, state: Int, reason: Int) {
        if (trustKeysIfNeeded(c, AfterTrust.SendScheduled(c.uuid, uuid, state, reason))) return
        xmppConnectionService?.let { whenApplied(ScheduledDispatcher.get(it).sendNow(uuid, state, reason)) }
    }

    override fun changeScheduledTime(row: ScheduledStore.Row) {
        val c = conversation ?: return
        if (row.conversation != c.uuid) return
        viewModel.schedulePick = SchedulePick(row.due, c.uuid, row.uuid, row.state, row.reason)
    }

    override fun deleteScheduled(row: ScheduledStore.Row) {
        xmppConnectionService?.let { whenApplied(ScheduledDispatcher.get(it).delete(row.uuid, row.state, row.reason)) }
    }

    /** A row operation found the row changed (or being sent) since the user saw it: nothing was done, and it says so. */
    private fun whenApplied(result: ListenableFuture<Boolean>) {
        Futures.addCallback(
            result,
            object : FutureCallback<Boolean> {
                override fun onSuccess(applied: Boolean) {
                    if (!applied) context?.let { Toast.makeText(it, R.string.tatrak_scheduled_changed, Toast.LENGTH_LONG).show() }
                }

                override fun onFailure(t: Throwable) {
                    context?.let { Toast.makeText(it, R.string.tatrak_scheduled_changed, Toast.LENGTH_LONG).show() }
                }
            },
            ContextCompat.getMainExecutor(requireContext()),
        )
    }

    /** XEP-0461 reference to [parent]; null when it has no [replyId] yet, then only the quote is sent. */
    private fun replyTo(c: Conversation, parent: Message, quote: String): ReplyTo? {
        val id = replyId(parent, c.mode == Conversational.MODE_MULTI) ?: return null
        val to =
            when {
                parent.status == Message.STATUS_RECEIVED -> parent.counterpart
                c.mode == Conversational.MODE_MULTI -> c.mucOptions.self.fullJid
                else -> c.account.jid.asBareJid()
            }
        return ReplyTo(id, to?.toString(), 0, quote.codePointCount(0, quote.length))
    }

    /** The quote fallback at the start of [message]'s body, kept when the text is edited. */
    private fun keptFallback(message: Message): String {
        val reply = message.replyTo ?: return ""
        if (!reply.hasFallback() || reply.fallbackStart != 0) return ""
        val body = message.body
        if (reply.fallbackEnd > body.codePointCount(0, body.length)) return ""
        return body.substring(0, body.offsetByCodePoints(0, reply.fallbackEnd))
    }

    /** ConversationFragment.messageSent. */
    private fun messageSent(c: Conversation) {
        viewModel.reply = null
        if (c.setCorrectingMessage(null)) {
            viewModel.setInput(c.draftMessage.orEmpty())
            c.setDraftMessage(null)
        } else {
            viewModel.setInput("")
        }
        storeNextMessage(c, viewModel.input.text)
        userTyping = false
        refresh()
    }

    /**
     * Same OMEMO gate as ConversationFragment.trustKeysIfNeeded(Conversation, int): only for
     * OMEMO, and the check itself is the shared [TrustKeysGate].
     */
    private fun trustKeysIfNeeded(c: Conversation, then: AfterTrust): Boolean {
        if (c.nextEncryption != Message.ENCRYPTION_AXOLOTL) return false
        val intent = TrustKeysGate.intentIfTrustNeeded(requireActivity(), c) ?: return false
        // one request through its result and its replay after a bind: the screen's answer cannot say which of two it is
        if (afterTrust != null) {
            Toast.makeText(requireContext(), R.string.tatrak_chat_trust_busy, Toast.LENGTH_LONG).show()
            return true
        }
        afterTrust = then
        trustKeysLauncher.launch(intent)
        return true
    }

    // --- attachments ------------------------------------------------------------------------

    override fun attachGallery() {
        if (requireClassicForPgp() || privateMode()) return
        launchFor(
            conversation?.uuid, RESULT_GALLERY, pickMediaLauncher,
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
        )
    }

    /** ConversationFragment.attachFile + invokeAttachFileIntent for ATTACHMENT_CHOICE_TAKE_PHOTO. */
    override fun takePhoto() {
        if (requireClassicForPgp() || privateMode()) return
        // the permission screen may return with another chat shown: the camera opens only for this one
        val chat = conversation?.uuid
        withPermissions(
            listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.CAMERA)
        ) {
            // the permission screen may return after a private message started; an open camera keeps its photo's path
            if (privateMode() || slotBusy(RESULT_PHOTO)) return@withPermissions
            val context = requireContext()
            val file = FileBackend.Cache(context).takePicture()
            val intent = CameraApps.captureIntent(context, FileBackend.getUriForFile(context, file))
            pendingPhotoUri = Uri.fromFile(file)
            if (!launchFor(chat, RESULT_PHOTO, takePhotoLauncher, intent)) pendingPhotoUri = null
        }
    }

    /** ConversationFragment.attachFile + invokeAttachFileIntent for ATTACHMENT_CHOICE_RECORD_VIDEO. */
    override fun recordVideo() {
        if (requireClassicForPgp() || privateMode()) return
        val chat = conversation?.uuid
        withPermissions(
            listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.CAMERA)
        ) {
            if (privateMode()) return@withPermissions
            launchFor(chat, RESULT_VIDEO, recordVideoLauncher, Intent(MediaStore.ACTION_VIDEO_CAPTURE))
        }
    }

    override fun attachFile() {
        if (requireClassicForPgp() || privateMode()) return
        launchFor(conversation?.uuid, RESULT_FILES, openDocumentsLauncher, arrayOf(ViewUtil.WILDCARD))
    }

    override fun attachLocation() {
        if (requireClassicForPgp() || privateMode()) return
        launchFor(conversation?.uuid, RESULT_LOCATION, shareLocationLauncher, Intent(requireContext(), ShareLocationActivity::class.java))
    }

    /** ConversationFragment.attachFile + invokeAttachFileIntent for ATTACHMENT_CHOICE_CONTACT. */
    override fun attachContact() {
        if (requireClassicForPgp() || privateMode()) return
        val chat = conversation?.uuid
        withPermissions(listOf(Manifest.permission.READ_CONTACTS)) {
            if (privateMode()) return@withPermissions
            launchFor(chat, RESULT_CONTACT, pickContactLauncher, ConversationFragment.contactPickIntent(requireContext()))
        }
    }

    override fun startRecording(): Boolean {
        if (requireClassicForPgp() || privateMode()) return false
        val permissions =
            listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.RECORD_AUDIO)
        if (!hasPermissions(permissions)) {
            // the hold is over by the time the dialog closes; the user holds again
            withPermissions(permissions) {}
            return false
        }
        VoiceSession.pause()
        val context = requireContext()
        if (!MediaPrompts.voiceWarningDue(context) && voiceRecorder.start(::recordingFailed)) {
            view?.keepScreenOn = true
            return true
        }
        recordingFailed()
        return false
    }

    private fun recordingFailed() {
        view?.keepScreenOn = false
        val context = context ?: return
        // a plain-file recording is announced first (also right after a failed pipe start); the
        // hold records nothing and the user holds again, as after the permission request
        if (MediaPrompts.voiceWarningDue(context)) voiceWarning = MediaPrompts.warnPlainVoice(context, {}, {})
        else Toast.makeText(context, R.string.unable_to_start_recording, Toast.LENGTH_SHORT).show()
    }

    /** The RecordingActivity result path: the file goes through [commitAttachments]. */
    override fun stopRecording(send: Boolean) {
        view?.keepScreenOn = false
        // the file is written asynchronously: send it to the chat it was recorded in
        val target = conversation
        val host = activity as? XmppActivity
        voiceRecorder.stop(send) { file ->
            val context = host ?: return@stop
            if (file == null) {
                Toast.makeText(context, R.string.unable_to_save_recording, Toast.LENGTH_SHORT).show()
                return@stop
            }
            // the store file is adopted by the message without a copy
            val recordings =
                Attachment.extractAttachments(
                    context,
                    Intent().setData(Uri.fromFile(file)),
                    Attachment.Type.RECORDING,
                )
            if (isAdded) commitAttachments(recordings, target)
            else if (target != null) sendDetached(host, target, recordings)
        }
    }

    /**
     * The chat was left while the note was being written: send it like [commitAttachments] when
     * no dialog is needed (key trust, choosing a device); otherwise say it was not sent.
     */
    private fun sendDetached(host: XmppActivity, c: Conversation, recordings: List<Attachment>) {
        if (endPrivate(c)) Toast.makeText(host, R.string.tatrak_chat_private_cancelled, Toast.LENGTH_LONG).show()
        val service = host.xmppConnectionService
        val needsDialog =
            (c.nextEncryption == Message.ENCRYPTION_AXOLOTL &&
                TrustKeysGate.intentIfTrustNeeded(host, c) != null) ||
                !(c.mode == Conversation.MODE_MULTI ||
                    Attachment.canBeSendInBand(recordings) ||
                    (c.account.httpUploadAvailable() &&
                        FileBackend.allFilesUnderSize(host, recordings, getMaxHttpUploadSize(c))))
        if (service == null || recordings.isEmpty() || needsDialog) {
            Toast.makeText(host, R.string.tatrak_voice_not_sent, Toast.LENGTH_LONG).show()
            return
        }
        for (recording in recordings) {
            Futures.addCallback(
                service.attachFileToConversation(c, recording.uri, recording.mime, false),
                object : FutureCallback<Void?> {
                    override fun onSuccess(result: Void?) = Unit

                    override fun onFailure(t: Throwable) {
                        Log.d(Config.LOGTAG, "could not attach voice note", t)
                        Toast.makeText(host, R.string.tatrak_voice_not_sent, Toast.LENGTH_LONG).show()
                    }
                },
                ContextCompat.getMainExecutor(host),
            )
        }
    }

    private fun requireClassicForPgp(): Boolean {
        val c = conversation ?: return true
        if (c.nextEncryption == Message.ENCRYPTION_PGP) {
            openClassic()
            return true
        }
        return false
    }

    /** The chat shown, also while a recreated fragment waits for the service to find it again. */
    private fun shownUuid(): String? = conversation?.uuid ?: pendingUuid

    /**
     * Deferred work (a picker result, a key-trust retry, a share's question) belongs to the chat it started in
     * ([chat]); when another chat is shown by now it is dropped with a notice, never sent to the shown one.
     */
    private fun stillShowing(chat: String?): Boolean {
        if (chat != null && chat == shownUuid()) return true
        notSent()
        return false
    }

    private fun notSent() {
        context?.let { Toast.makeText(it, R.string.tatrak_chat_changed_not_sent, Toast.LENGTH_LONG).show() }
    }

    /**
     * Opens [launcher] for [chat], the chat shown when the user asked (checked again here, after a permission
     * screen); its result is taken only by that chat ([resultChat]). Returns whether it was opened.
     */
    private fun <I> launchFor(chat: String?, key: String, launcher: ActivityResultLauncher<I>, input: I): Boolean {
        if (chat == null || chat != conversation?.uuid || slotBusy(key)) return false
        resultFor.putString(key, chat)
        try {
            launcher.launch(input)
        } catch (e: ActivityNotFoundException) {
            resultFor.remove(key)
            Toast.makeText(requireContext(), R.string.no_application_found, Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }

    /**
     * One request per launcher: a result cannot say which of two it answers, so an open one keeps its chat until its
     * result or cancellation arrives, and a new tap meanwhile opens nothing and says so.
     * shortcut: a result Android never delivers keeps that button busy until the app starts without saved state;
     * upgrade (a timeout) if that is ever seen.
     */
    private fun slotBusy(key: String): Boolean {
        if (!resultFor.containsKey(key)) return false
        Toast.makeText(requireContext(), R.string.tatrak_chat_picker_busy, Toast.LENGTH_LONG).show()
        return true
    }

    /** The chat [key]'s request was opened in; taken once, also for a cancelled request. */
    private fun resultChat(key: String): String? = resultFor.getString(key).also { resultFor.remove(key) }

    /** [text]: the composer's text that goes after them; only the composer's Send has one. */
    private fun commitAttachments(attachments: List<Attachment>, target: Conversation? = conversation, text: AfterTrust.Text? = null) {
        if (attachments.isEmpty()) return
        val c = target
        val service = xmppConnectionService
        if (c == null || service == null) {
            pendingAttachments = attachments
            pendingFor = c?.uuid ?: shownUuid()
            return
        }
        // a private message is text only: whatever else arrives (a result, a sticker, a share, a voice note, a trust
        // retry) is for the room, so the private message is cancelled first
        endPrivate(c, notice = true)
        if (attachments.any { it.type != Attachment.Type.LOCATION }) {
            if (!hasPermissions(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE))) {
                withPermissions(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                    commitAttachments(attachments, c, text)
                }
                return
            }
        }
        if (trustKeysIfNeeded(c, AfterTrust.Attachments(attachments, c.uuid, text))) return
        val callback =
            PresenceSelector.OnPresenceSelected {
                val encryption = c.nextEncryption
                val (eligible, single) =
                    attachments.partition { attachment ->
                        when (encryption) {
                            Message.ENCRYPTION_NONE -> attachment.type in listOf(Attachment.Type.IMAGE, Attachment.Type.FILE)
                            Message.ENCRYPTION_AXOLOTL -> attachment.type == Attachment.Type.IMAGE ||
                                (attachment.type == Attachment.Type.FILE &&
                                    (attachment.mime?.startsWith("video/") == true || attachment.mime?.startsWith("image/") == true))
                            else -> false
                        }
                    }
                // Tatrak: legacy OMEMO albums rely on a clear-text XEP-0367 link the server can
                // read and regroup. With OMEMO 2, consider sending albums only over OMEMO 2.
                val album =
                    if (
                        eligible.size > 1 &&
                            c.mode == Conversation.MODE_SINGLE &&
                            c.account.httpUploadAvailable() &&
                            FileBackend.allFilesUnderSize(
                                activity, if (encryption == Message.ENCRYPTION_NONE) attachments else eligible, getMaxHttpUploadSize(c),
                            )
                    ) eligible else emptyList()
                val files = ArrayList<ListenableFuture<Message>>()
                val sent = ArrayList<ListenableFuture<*>>()
                // the two steps of the service's attachImageToConversation and attachFileToConversation, to know the message
                fun send(file: ListenableFuture<Message>): ListenableFuture<Void> {
                    files += file
                    return Futures.transformAsync(file, service::encryptIfNeededAndSend, MoreExecutors.directExecutor())
                }
                fun prepareImage(image: Attachment) =
                    service.prepareImageMessage(c, image.uri, image.mime).also { backIfNotWritten(image, it, c) }
                if (album.size > 1) {
                    val prepared =
                        album.mapNotNull { attachment ->
                            if (attachment.type == Attachment.Type.IMAGE) {
                                attach(R.string.preparing_image, attachment.uri) {
                                    prepareImage(attachment)
                                }
                            } else {
                                attach(R.string.preparing_file, attachment.uri) {
                                    service.prepareFileMessage(c, attachment.uri, attachment.mime, attachment.isChosenAsFile)
                                }
                            }
                        }
                    files += prepared
                    sent +=
                        Futures.transform(
                            Futures.successfulAsList(prepared),
                            { messages -> messages.filterNotNull().chunked(StatelessFileShare.MAX_FILES).forEach(service::sendAlbum) },
                            MoreExecutors.directExecutor(),
                        )
                }
                for (attachment in if (album.size > 1) single else attachments) {
                    when (attachment.type) {
                        Attachment.Type.LOCATION ->
                            sent += service.attachLocationToConversation(c, attachment.uri)
                        Attachment.Type.IMAGE ->
                            attach(R.string.preparing_image, attachment.uri) {
                                send(prepareImage(attachment))
                            }?.let(sent::add)
                        else ->
                            attach(R.string.preparing_file, attachment.uri) {
                                send(service.prepareFileMessage(c, attachment.uri, attachment.mime, attachment.isChosenAsFile))
                            }?.let(sent::add)
                    }
                }
                text?.let { sendAfter(files, sent, c, it, service) }
            }
        if (
            c.mode == Conversation.MODE_MULTI ||
                Attachment.canBeSendInBand(attachments) ||
                (c.account.httpUploadAvailable() &&
                    FileBackend.allFilesUnderSize(
                        activity,
                        attachments,
                        getMaxHttpUploadSize(c),
                    ))
        ) {
            callback.onPresenceSelected()
        } else {
            // the chooser may be answered after another chat opened
            (activity as? XmppActivity)?.selectPresence(c) { if (stillShowing(c.uuid)) callback.onPresenceSelected() }
        }
    }

    /** A photo that [prepared] could not write goes back above the input field of [c], or is deleted like any late photo. */
    private fun backIfNotWritten(photo: Attachment, prepared: ListenableFuture<Message>, c: Conversation) =
        Futures.addCallback(
            prepared,
            object : FutureCallback<Message> {
                override fun onSuccess(result: Message) = Unit

                override fun onFailure(t: Throwable) {
                    if (viewModel.viewModelScope.isActive) addPreviews(listOf(photo), c.uuid)
                    else TemporaryMedia.deleteDrafts(viewModel.cameraDrafts, listOf(photo)) // the chat was left for good
                }
            },
            ContextCompat.getMainExecutor(requireContext()),
        )

    private fun <T> attach(
        preparing: Int,
        uri: Uri,
        start: () -> ListenableFuture<T>,
    ): ListenableFuture<T>? {
        val activity = activity as? XmppActivity ?: return null
        val toast = Toast.makeText(activity, preparing, Toast.LENGTH_LONG)
        toast.show()
        activity.delegateUriPermissionsToService(uri)
        val future = start()
        Futures.addCallback(
            future,
            object : FutureCallback<T> {
                override fun onSuccess(result: T) {
                    toast.cancel()
                }

                override fun onFailure(t: Throwable) {
                    Log.d(Config.LOGTAG, "could not attach file", t)
                    toast.cancel()
                    val context = context ?: activity // also after the chat was left: the file is not sent
                    if (t is FileBackend.FileCopyException) {
                        Toast.makeText(context, t.resId, Toast.LENGTH_LONG).show()
                    } else if (!t.message.isNullOrEmpty()) {
                        Toast.makeText(context, t.message, Toast.LENGTH_LONG).show()
                    }
                }
            },
            ContextCompat.getMainExecutor(activity),
        )
        return future
    }

    private fun getMaxHttpUploadSize(c: Conversation): Long? {
        val connection = c.account.xmppConnection
        val service = connection.getManager(HttpUploadManager::class.java).service ?: return -1L
        return service.maxFileSize
    }

    private fun hasPermissions(permissions: List<String>): Boolean =
        missingPermissions(permissions).isEmpty()

    /** ConversationFragment.hasPermissions: storage was needed only for the removed shared-storage setting. */
    private fun missingPermissions(permissions: List<String>): List<String> =
        permissions.filter { permission ->
            permission != Manifest.permission.WRITE_EXTERNAL_STORAGE &&
                requireContext().checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
        }

    private fun withPermissions(permissions: List<String>, action: () -> Unit) {
        val missing = missingPermissions(permissions)
        if (missing.isEmpty()) {
            action()
        } else {
            afterPermissions = action
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    // --- extras -----------------------------------------------------------------------------

    /** TEXT, AS_QUOTE, STREAM and DOWNLOAD_UUID of ConversationFragment.processExtras. */
    private fun processExtras(c: Conversation, extras: Bundle) {
        val downloadUuid = extras.getString(ConversationsActivity.EXTRA_DOWNLOAD_UUID)
        val text = extras.getString(Intent.EXTRA_TEXT)
        val asQuote = extras.getBoolean(ConversationsActivity.EXTRA_AS_QUOTE)
        val doNotAppend = extras.getBoolean(ConversationsActivity.EXTRA_DO_NOT_APPEND, false)
        val type = extras.getString(ConversationsActivity.EXTRA_TYPE)
        extras.getString(EXTRA_MESSAGE_UUID)?.let { showMessage(c, it) }
        val uris = extractUris(extras)
        if (uris.isNotEmpty()) {
            val attachments =
                if (uris.size == 1 && "geo" == uris[0].scheme) {
                    Attachment.of(requireContext(), uris[0], Attachment.Type.LOCATION)
                } else {
                    Attachment.of(requireContext(), cleanUris(uris), type)
                }
            // a forward of several messages (forwardMessages, marked by AS_QUOTE) lands in the composer: the texts as
            // a quote, the files as previews, sent together; other shares keep the send dialog
            if (asQuote) {
                if (requireClassicForPgp()) return
                text?.let(::quote)
                addPreviews(attachments, c.uuid)
            } else {
                confirmAttachments(attachments)
            }
            return
        }
        val nick = extras.getString(ConversationsActivity.EXTRA_NICK)
        if (nick != null && extras.getBoolean(ConversationsActivity.EXTRA_IS_PRIVATE_MESSAGE, false)) {
            // as ConversationFragment.processExtras; a plain EXTRA_NICK (a mention) still opens the classic screen
            try {
                privateMessageWith(c, Jid.of(c.address.local, c.address.domain, nick))
            } catch (ignored: IllegalArgumentException) {
                // do nothing
            }
        } else if (text != null && Patterns.URI_GEO.matcher(text).matches()) {
            confirmAttachments(
                Attachment.of(requireContext(), Uri.parse(text), Attachment.Type.LOCATION)
            )
            return
        } else if (text != null && asQuote) {
            quote(text)
        } else if (text != null) {
            appendText(text, doNotAppend)
        }
        val message = downloadUuid?.let { c.findMessageWithFileAndUuid(it) }
        if (message != null) startDownloadable(message)
    }

    private fun quote(text: String) {
        val current = viewModel.input.text
        val prefix = if (current.isEmpty() || current.endsWith("\n")) current else "$current\n"
        viewModel.setInput(prefix + quoteBlock(text) + "\n")
    }

    private fun appendText(text: String, doNotAppend: Boolean) {
        val previous = viewModel.input.text
        if (doNotAppend && previous.isNotEmpty()) {
            Toast.makeText(activity, R.string.already_drafting_message, Toast.LENGTH_LONG).show()
            return
        }
        val addition =
            when {
                UIHelper.isLastLineQuote(previous) -> "\n" + text
                previous.isNotEmpty() && !previous.last().isWhitespace() -> " $text"
                else -> text
            }
        viewModel.setInput(previous + addition)
    }

    @Suppress("DEPRECATION")
    private fun extractUris(extras: Bundle): List<Uri> {
        extras.getParcelableArrayList<Uri>(Intent.EXTRA_STREAM)?.let { return it.filterNotNull() }
        return listOfNotNull(extras.getParcelable(Intent.EXTRA_STREAM))
    }

    /** ConversationFragment.cleanUris: never attach the app's own private files. */
    private fun cleanUris(uris: List<Uri>): List<Uri> =
        uris.filter { uri ->
            val dangerous = FileBackend.dangerousFile(uri)
            if (dangerous) {
                Toast.makeText(
                        requireActivity(),
                        R.string.security_violation_not_attaching_file,
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
            !dangerous
        }

    /** Shared content has no preview strip here, so ask before sending it. */
    private fun confirmAttachments(attachments: List<Attachment>) {
        if (attachments.isEmpty()) return
        if (requireClassicForPgp()) return
        confirming = attachments
        confirmFor = conversation?.uuid
        val chat = confirmFor
        confirmShown = true
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(conversation?.name)
            .setMessage(
                resources.getQuantityString(
                    R.plurals.tatrak_chat_send_files,
                    attachments.size,
                    attachments.size,
                )
            )
            .setPositiveButton(R.string.tatrak_chat_send) { _, _ ->
                confirming = null
                if (stillShowing(chat)) commitAttachments(attachments)
            }
            .setNegativeButton(R.string.cancel) { _, _ -> confirming = null }
            // not onDismiss: a recreation dismisses the dialog too, and the question must come back then
            .setOnCancelListener { confirming = null }
            .show()
    }

    // --- message actions --------------------------------------------------------------------

    private fun message(uuid: String): Message? = conversation?.findMessageOrChild(uuid)

    override fun reply(uuid: String) = replyWith(uuid) { replyQuote(requireContext(), it) }

    // cut as in Telegram (quoteLengthMax); the reply leads to the whole message
    override fun quote(uuid: String, text: String) =
        replyWith(uuid) { text.take(1024).run { if (lastOrNull()?.isHighSurrogate() == true) dropLast(1) else this } }

    private fun replyWith(uuid: String, quoted: (Message) -> String) {
        val c = conversation ?: return
        val message = message(uuid) ?: return
        val quote = quoted(message)
        if (quote.isEmpty()) return
        // a private message is answered privately: received, to its sender; sent, to its recipient (the snapshot offers
        // Reply only with that full JID)
        if (message.isPrivateMessage) privateMessageWith(c, message.counterpart?.takeIf { it.isFullJid } ?: return)
        if (c.correctingMessage != null) cancelEdit()
        val name = UIHelper.getMessageDisplayName(message)
        viewModel.reply = ReplyPreview(uuid, name, quote, UIHelper.getColorForName(name), thumbnail = false)
        xmppConnectionService?.let(viewModel::invalidate)
    }

    /** The message being answered was deleted meanwhile: its quote is not sent, the typed text stays. */
    private fun dropDeletedReply() {
        val type = message(viewModel.reply?.uuid ?: return)?.type
        if (type == Message.TYPE_RETRACTED || type == Message.TYPE_HIDDEN) viewModel.reply = null
    }

    override fun cancelReply() {
        viewModel.reply = null
    }

    /** The group private-message target ([Conversation.nextCounterpart]); null for the room and one-to-one chats. */
    private fun privateTarget(c: Conversation?): Jid? = c?.takeIf { it.mode == Conversation.MODE_MULTI }?.nextCounterpart

    private fun privateMode() = privateTarget(conversation) != null

    /**
     * ConversationFragment.privateMessageWith: the composer sends text (and a reply) to [counterpart] until the bar's X.
     * Pending content belongs to the recipient it was written for, so a new target drops the typed text, the reply, the
     * previews and a running edit; the room's stored draft is left as it is.
     */
    private fun privateMessageWith(c: Conversation, counterpart: Jid) {
        if (privateTarget(c) == counterpart) return
        ChatStateManager.send(c, Config.DEFAULT_CHAT_STATE)
        // a running edit ends through the legacy cancel, which brings back the room text kept aside, stored as the
        // room's draft; the cancel clears also a correction whose message is not loaded (the attribute alone)
        cancelEdit()
        // the room's text typed since the last save stays its draft (a no-op when the field holds another PM's text)
        storeNextMessage(c, viewModel.input.text)
        dropPreviews()
        viewModel.reply = null
        viewModel.setInput("")
        userTyping = false
        // the bar and the send target change together, on the main thread
        c.nextCounterpart = counterpart
        viewModel.privateTo = counterpart
        refresh()
    }

    /**
     * Ends [c]'s private message as the bar's X does: the target, its text and the reply go, and the composer shows
     * the room's draft again. [notice]: say so (something for the room arrived while it was on). Returns whether a
     * private message was ended.
     *
     * The composer state (input, reply, bar, previews) lives in the view model the live fragment renders, which a
     * detached older instance (a late voice or camera callback after a rotation) shares. It is changed only while the
     * view model shows [c] (by uuid); otherwise only [c]'s own fields change, and the composer reconciles through
     * [syncPrivate] when it next shows [c].
     */
    private fun endPrivate(c: Conversation, notice: Boolean = false): Boolean {
        if (privateTarget(c) == null) return false
        c.nextCounterpart = null
        if (!showing(c)) return true
        clearPrivateContent(c)
        if (notice) context?.let { Toast.makeText(it, R.string.tatrak_chat_private_cancelled, Toast.LENGTH_LONG).show() }
        if (isAdded) refresh()
        return true
    }

    /** The composer's view model is bound to [c]; see [endPrivate]. */
    private fun showing(c: Conversation): Boolean = viewModelLazy.isInitialized() && viewModel.conversation?.uuid == c.uuid

    private fun clearPrivateContent(c: Conversation) {
        viewModel.privateTo = null
        viewModel.reply = null
        viewModel.setInput(roomDraft(c))
        userTyping = false
    }

    /**
     * The composer (its bar, [ChatViewModel.privateTo]) follows [c]'s target when they disagree (the target was ended
     * or changed behind it, e.g. by a late callback of an older fragment); what it held for the other recipient is
     * dropped, never carried over. Returns whether it had to.
     */
    private fun syncPrivate(c: Conversation): Boolean {
        val target = privateTarget(c)
        // the full occupant JID: the same nick taken by someone else after a rejoin is another recipient
        if (viewModel.privateTo == target) return false
        if (target == null) {
            clearPrivateContent(c)
        } else {
            viewModel.privateTo = target
            viewModel.reply = null
            viewModel.setInput("")
        }
        return true
    }

    /** The bar's X: the CANCEL send action of ConversationFragment in a group. */
    override fun cancelPrivateMessage() {
        conversation?.let { endPrivate(it) }
    }

    /** Called by the activity before the chat goes to the classic screen: the private message does not go along. */
    fun endPrivateMessage() = cancelPrivateMessage()

    private fun dropPreviews() {
        // a restored drawing waits for its photo, which is not among them yet
        if (viewModel.previews.any { it.uuid == viewModel.drawing?.key }) viewModel.drawing = null
        TemporaryMedia.deleteDrafts(viewModel.cameraDrafts, viewModel.previews)
        viewModel.previews = emptyList()
    }

    /** ConversationFragment.correctMessage; an edit is never private-message text, so it ends one first. */
    override fun edit(uuid: String) {
        val c = conversation ?: return
        val message = message(uuid) ?: return
        // the text kept aside below must be the room's: reconcile a target ended behind the composer first
        syncPrivate(c)
        endPrivate(c)
        viewModel.reply = null
        c.setCorrectingMessage(message)
        c.setDraftMessage(viewModel.input.text)
        viewModel.setInput(message.bodyWithoutReplyFallback)
        refresh()
    }

    /** SendButtonAction.CANCEL of ConversationFragment. */
    override fun cancelEdit() {
        val c = conversation ?: return
        if (c.setCorrectingMessage(null)) {
            viewModel.setInput(c.draftMessage.orEmpty())
            c.setDraftMessage(null)
        }
        refresh()
    }

    /** [message] is being deleted: Send must not bring it back as a correction. */
    private fun endEditOf(message: Message) {
        val c = message.conversation as Conversation
        if (c.correctingMessage?.uuid != message.uuid) return
        if (c === conversation) return cancelEdit()
        c.setCorrectingMessage(null)
        c.setNextMessage(c.draftMessage)
        c.setDraftMessage(null)
    }

    override fun copy(uuid: String) {
        val message = message(uuid) ?: return
        ShareUtil.copyToClipboard(requireXmppActivity(), message)
    }

    override fun share(uuid: String) {
        val message = message(uuid) ?: return
        ShareUtil.share(requireXmppActivity(), message)
    }

    override fun forward(uuid: String) {
        val message = message(uuid) ?: return
        ShareUtil.forward(requireXmppActivity(), message)
    }

    /** ShareUtil.copyToClipboard with the selected messages' texts in Telegram's format. */
    override fun copyMessages(uuids: List<String>) {
        val c = conversation ?: return
        val messages = uuids.mapNotNull(::message)
        if (messages.isEmpty()) return
        val activity = requireXmppActivity()
        if (activity.copyTextToClipboard(selectionText(c, messages), R.string.message) &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(activity, R.string.message_copied_to_clipboard, Toast.LENGTH_SHORT).show()
        }
    }

    private fun selectionText(c: Conversation, messages: List<Message>): String =
        selectionCopyText(
            messages.map {
                val sender = if (it.status == Message.STATUS_RECEIVED) it.counterpart?.toString() else null
                SelectedText(sender, UIHelper.getMessageDisplayName(it), it.bodyWithoutReplyFallback)
            },
            withNames = !(c.mode == Conversation.MODE_SINGLE && c.contact.isSelf),
        )

    /**
     * ShareUtil.forward (share with inApp) for several messages at once: the files as one ACTION_SEND_MULTIPLE, the
     * texts as one quote in Telegram's copy format. A single message goes the menu's way.
     */
    override fun forwardMessages(uuids: List<String>) {
        val c = conversation ?: return
        val messages = uuids.mapNotNull(::message)
        val activity = requireXmppActivity()
        messages.singleOrNull()?.let { return ShareUtil.forward(activity, it) }
        if (messages.isEmpty()) return
        val files = messages.filter { it.isFileOrImage && !it.isGeoUri }.flatMap(ShareUtil::files)
        val uris = ArrayList<Uri>()
        for (message in files) {
            val file = activity.xmppConnectionService.fileBackend.getFile(message)
            // as ShareUtil.share: getUriForFile throws for a file outside file_paths.xml
            try {
                uris += FileBackend.getUriForFile(activity, file).buildUpon().appendQueryParameter("uuid", message.uuid).build()
            } catch (e: SecurityException) {
                Toast.makeText(activity, activity.getString(R.string.no_permission_to_access_x, file.absolutePath), Toast.LENGTH_SHORT).show()
                return
            }
        }
        val texts = messages.filterNot { it in files }
        // AS_QUOTE also marks a files-only batch as ours (processExtras puts it into the composer)
        val intent = Intent(activity, ShareWithActivity::class.java).putExtra(ConversationsActivity.EXTRA_AS_QUOTE, true)
        if (texts.isNotEmpty()) intent.putExtra(Intent.EXTRA_TEXT, selectionText(c, texts))
        if (uris.isEmpty()) {
            intent.setAction(Intent.ACTION_SEND).setType("text/plain")
        } else {
            intent.setAction(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_application_found_to_open_file, Toast.LENGTH_SHORT).show()
        }
    }

    override fun copyLink(uuid: String) {
        val message = message(uuid) ?: return
        ShareUtil.copyLinkToClipboard(requireXmppActivity(), message)
    }

    override fun copyUrl(uuid: String) {
        val message = message(uuid) ?: return
        ShareUtil.copyUrlToClipboard(requireXmppActivity(), message)
    }

    /** ConversationFragment.viewEditHistory. */
    override fun viewEditHistory(uuid: String) {
        val message = message(uuid) ?: return
        startActivity(
            Intent(requireContext(), EditHistoryActivity::class.java)
                .putExtra(EditHistoryActivity.EXTRA_CONVERSATION_UUID, message.conversationUuid)
                .putExtra(EditHistoryActivity.EXTRA_MESSAGE_UUID, message.uuid)
        )
    }

    /**
     * ConversationFragment.onContactPictureLongClicked, "Contact details" / "Account details" (group:
     * MucDetailsContextMenuHelper's, by the sender's real JID): the key screens highlight the
     * message's OMEMO key. Unlike the group helper, our own group message also passes the key to the
     * account screen, so it is highlighted there too. Only an OMEMO fingerprint is tappable.
     */
    override fun openMessageKey(uuid: String) {
        val message = message(uuid) ?: return
        val fingerprint = message.fingerprint ?: return
        val account = message.conversation.account
        val contact =
            when {
                message.status > Message.STATUS_RECEIVED -> null
                message.conversation is Conversation && message.conversation.mode == Conversational.MODE_MULTI -> {
                    val realJid = (message.conversation as Conversation).mucOptions.getUserOrStub(message).realJid
                    // an anonymous sender: the classic menu opens nothing either
                    realJid?.let { account.roster.getContact(it) } ?: return
                }
                else -> message.contact
            }
        if (contact == null || contact.isSelf) {
            requireXmppActivity().switchToAccount(account, fingerprint)
        } else {
            requireXmppActivity().switchToContactDetails(contact, fingerprint)
        }
    }

    /** ConversationFragment.showErrorMessage. */
    override fun showError(uuid: String) {
        val message = message(uuid) ?: return
        val errorMessage = message.errorMessage
        val parts = errorMessage?.split('\u001f').orEmpty()
        val displayError = if (parts.size == 2) parts[1] else errorMessage
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.error_message)
            .setMessage(displayError)
            .setNegativeButton(R.string.copy_to_clipboard) { _, _ ->
                if (
                    requireXmppActivity().copyTextToClipboard(displayError, R.string.error_message) &&
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                ) {
                    Toast.makeText(requireContext(), R.string.error_message_copied_to_clipboard, Toast.LENGTH_SHORT)
                        .show()
                }
            }
            .setPositiveButton(R.string.confirm, null)
            .show()
    }

    /** ConversationFragment.openWith: bypasses the in-app viewer. */
    override fun openWith(uuid: String) {
        val message = message(uuid) ?: return
        if (message.isGeoUri) {
            GeoHelper.view(activity, message)
            return
        }
        val file = xmppConnectionService?.fileBackend?.getFile(message) ?: return
        if (!file.exists()) {
            Toast.makeText(requireContext(), R.string.file_deleted, Toast.LENGTH_SHORT).show()
            return
        }
        ViewUtil.viewExternally(
            requireContext(),
            file,
            message.uuid,
            ViewUtil.nullToWildcard(eu.siacs.conversations.utils.MimeUtils.getMimeType(file)),
        )
    }

    /** ConversationFragment.deleteFileDialog: asks, and warns when other chats use the file. */
    override fun deleteFile(uuid: String) {
        val message = message(uuid) ?: return
        val location = message.relativeFilePath ?: return
        val future = DatabaseBackend.getInstance(requireContext()).getMessagesWithFileFuture(location.file())
        Futures.addCallback(
            future,
            object : FutureCallback<List<String>> {
                override fun onSuccess(result: List<String>) = confirmDeleteFile(message, result.count { it != message.uuid })

                override fun onFailure(t: Throwable) {
                    Log.e(Config.LOGTAG, "could not retrieve messages count", t)
                    confirmDeleteFile(message, 0)
                }
            },
            ContextCompat.getMainExecutor(requireContext()),
        )
    }

    /** [others]: messages besides this one that show the file; deleteFile removes it from them too. */
    private fun confirmDeleteFile(message: Message, others: Int) {
        // the query may finish after the chat was left
        val host = activity?.takeIf { isAdded && !it.isFinishing } ?: return
        confirmAction(host, getString(R.string.delete_file_dialog), deleteFilesText(host, 1, others), R.string.tatrak_delete) {
            val service = xmppConnectionService ?: return@confirmAction
            if (service.fileBackend.deleteFile(message)) {
                message.isDeleted = true
                service.evictPreview(message.uuid)
                service.updateMessage(message, false)
                (activity as? ConversationsActivity)?.onConversationsListItemUpdated()
                refresh()
            }
        }
    }

    override fun call(video: Boolean) {
        val c = conversation ?: return
        calls?.call(c, video)
    }

    /** ConversationFragment.returnToOngoingCall. */
    override fun returnToCall() {
        val c = conversation ?: return
        val account = c.account
        val ongoing =
            account.xmppConnection?.getManager(JingleManager::class.java)?.getOngoingRtpConnection(c.contact)
                ?: return
        if (!ongoing.isPresent) return
        val id = ongoing.get()
        val intent =
            Intent(requireContext(), RtpSessionActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(RtpSessionActivity.EXTRA_ACCOUNT, account.jid.asBareJid().toString())
                .putExtra(RtpSessionActivity.EXTRA_WITH, id.with.toString())
        if (id is AbstractJingleConnection) {
            intent.putExtra(RtpSessionActivity.EXTRA_SESSION_ID, id.sessionId)
            startActivity(intent)
        } else if (id is JingleManager.RtpSessionProposal) {
            intent.putExtra(
                RtpSessionActivity.EXTRA_LAST_ACTION,
                if (Media.audioOnly(id.media)) RtpSessionActivity.ACTION_MAKE_VOICE_CALL
                else RtpSessionActivity.ACTION_MAKE_VIDEO_CALL,
            )
            intent.putExtra(RtpSessionActivity.EXTRA_PROPOSED_SESSION_ID, id.sessionId)
            startActivity(intent)
        }
    }

    /**
     * The chat list's archive (local, with Undo), not ConversationFragment's action_archive, which
     * closes the chat and leaves a group. Apply the local archive before returning to the tab host for Undo.
     */
    override fun archive() {
        val c = conversation ?: return
        val service = xmppConnectionService ?: return
        updateArchive(service, listOf(c), archived = true)
        parentFragmentManager.setFragmentResult(ChatListFragment.ARCHIVE_FROM_CHAT, bundleOf(ChatListFragment.ARCHIVE_FROM_CHAT to c.uuid))
        (activity as? ConversationsActivity)?.onConversationArchived(c)
    }

    /** ConversationFragment.clearHistoryDialog, including "end the conversation too". */
    override fun clearHistory() {
        showClearHistory(conversation ?: return, ticked = false)
    }

    private fun showClearHistory(c: Conversation, ticked: Boolean) {
        clearing = confirmClearHistory(requireActivity(), c, { xmppConnectionService }, { isAdded && conversation?.uuid == c.uuid }, ticked, scheduledCount(c)) { closed ->
            if (closed) {
                (activity as? ConversationsActivity)?.onConversationArchived(c)
            } else {
                (activity as? ConversationsActivity)?.onConversationsListItemUpdated()
                refresh()
            }
        }
    }

    private fun scheduledCount(c: Conversation): Int = xmppConnectionService?.let { scheduledFor(it, c.uuid).size } ?: 0

    override fun toggleBlock() {
        val c = conversation ?: return
        BlockContactDialog.show(requireXmppActivity(), c)
    }

    /** ConversationFragment.onArrowUpCtrlPressed. */
    override fun editLast(): Boolean {
        val message = conversation?.lastEditableMessage
        if (message == null) {
            Toast.makeText(activity, R.string.could_not_correct_message, Toast.LENGTH_LONG).show()
            return false
        }
        edit(message.uuid)
        return true
    }

    /** The MUC branch of ConversationFragment.onContactPictureClicked for a received message. */
    override fun mentionSender(uuid: String) {
        val message = message(uuid) ?: return
        val c = message.conversation as? Conversation ?: return
        if (message.status > Message.STATUS_RECEIVED || c.mode != Conversation.MODE_MULTI) return
        val mucOptions = c.mucOptions
        if (!mucOptions.participating()) {
            Toast.makeText(requireActivity(), R.string.you_are_not_participating, Toast.LENGTH_SHORT).show()
            return
        }
        val user = mucOptions.getUserOrStub(message)
        if (user.resource() != null) {
            if (user is MucOptions.Stub) {
                Toast.makeText(
                        requireActivity(),
                        requireActivity().getString(R.string.user_has_left_conference, user.displayName),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
            highlightInConference(c, user.resource())
        } else {
            val counterpart = message.counterpart
            if (counterpart != null && counterpart.isFullJid) highlightInConference(c, counterpart.resource)
        }
    }

    /** The group branch of ConversationFragment.onContactPictureLongClicked: the classic participant menu. */
    override fun senderMenu(uuid: String): List<MenuEntry> {
        val message = message(uuid) ?: return emptyList()
        val fingerprint =
            if (message.encryption == Message.ENCRYPTION_PGP || message.encryption == Message.ENCRYPTION_DECRYPTED) "pgp"
            else message.fingerprint
        val contact = message.contact
        val c = message.conversation as? Conversation ?: return emptyList()
        // shortcut: the legacy one-to-one and own-account menus are left out, the avatar shows only for others in a group
        if (message.status > Message.STATUS_RECEIVED || contact?.isSelf == true || c.mode != Conversation.MODE_MULTI) return emptyList()
        val user = c.mucOptions.getUserOrStub(message)
        val activity = requireXmppActivity()
        return participantMenu(activity, user) { item, target ->
            MucDetailsContextMenuHelper.onContextItemSelected(item, target, activity, fingerprint)
        }
    }

    override suspend fun reactorAvatar(uuid: String, who: String, sizePx: Int): Bitmap? {
        val message = message(uuid) ?: return null
        val service = xmppConnectionService ?: return null
        return withContext(mediaDecodeDispatcher) {
            currentCoroutineContext().ensureActive()
            reactorAvatarOwner(message, who)?.let { service.avatarService.get(it, sizePx, false) }
        }
    }

    /** [senderMenu] for a reactor: the same menu, without the message's fingerprint (it is not theirs). */
    override fun reactorMenu(uuid: String, who: String): List<MenuEntry> {
        val message = message(uuid) ?: return emptyList()
        val c = message.conversation as? Conversation ?: return emptyList()
        if (c.mode != Conversation.MODE_MULTI || message.isPrivateMessage) return emptyList()
        val reaction = message.reactions.firstOrNull { it.received && reactorWho(it, true) == who } ?: return emptyList()
        val user = c.mucOptions.getUserOrStub(reaction)
        val activity = requireXmppActivity()
        return participantMenu(activity, user) { item, target ->
            MucDetailsContextMenuHelper.onContextItemSelected(item, target, activity, null)
        }
    }

    /** ConversationFragment.highlightInConference. */
    private fun highlightInConference(c: Conversation, nick: String) {
        onInputChange(viewModel.input.highlightInConference(nick) { NickValidityChecker.check(c, it) })
    }

    /** The source list of ConversationFragment.onTabPressed, without our own nick. */
    override suspend fun mentionCandidates(): List<MentionCandidate> {
        val c = conversation ?: return emptyList()
        if (c.mode != Conversation.MODE_MULTI) return emptyList()
        return withContext(Dispatchers.Default) {
            val mucOptions = c.mucOptions
            val own = mucOptions.actualNick
            mucOptions.users
                .mapNotNull { it.resource() }
                .filter { it != own }
                .distinct()
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
                .map { MentionCandidate(it, UIHelper.getColorForName(it)) }
        }
    }

    override suspend fun mentionAvatar(nick: String, sizePx: Int): Bitmap? {
        val c = conversation ?: return null
        val service = xmppConnectionService ?: return null
        return withContext(mediaDecodeDispatcher) {
            currentCoroutineContext().ensureActive()
            val user = c.mucOptions.users.firstOrNull { it.resource() == nick } ?: return@withContext null
            service.avatarService.get(user, sizePx, false)
        }
    }

    /** ConversationFragment.resendMessage(message, false). */
    override fun retry(uuid: String) {
        val message = message(uuid) ?: return
        // A second tap can arrive before Compose receives the new sending snapshot.
        if (message.status != Message.STATUS_SEND_FAILED) return
        val service = xmppConnectionService ?: return
        if (message.isFileOrImage) {
            val c = message.conversation as? Conversation ?: return
            val file = service.fileBackend.getFile(message)
            if ((file.exists() && file.canRead()) || message.hasFileOnRemoteHost()) {
                val connection = c.account.xmppConnection
                if (
                    !message.hasFileOnRemoteHost() &&
                        connection != null &&
                        c.mode == Conversational.MODE_SINGLE &&
                        !connection
                            .getManager(HttpUploadManager::class.java)
                            .isAvailableForSize(message.fileParams.size)
                ) {
                    // the chooser may be answered after another chat opened, as in commitAttachments
                    requireXmppActivity().selectPresence(c) {
                        if (!stillShowing(c.uuid)) return@selectPresence
                        if (message.status != Message.STATUS_SEND_FAILED) return@selectPresence
                        message.counterpart = c.nextCounterpart
                        service.resendFailedMessages(message, false)
                    }
                    return
                }
            } else if (!Compatibility.hasStoragePermission(activity)) {
                Toast.makeText(
                        requireContext(),
                        getString(R.string.no_storage_permission, getString(R.string.app_name)),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
                return
            } else {
                Toast.makeText(requireContext(), R.string.file_deleted, Toast.LENGTH_SHORT).show()
                message.isDeleted = true
                service.updateMessage(message, false)
                (activity as? ConversationsActivity)?.onConversationsListItemUpdated()
                refresh()
                return
            }
        }
        service.resendFailedMessages(message, false)
    }

    override fun toggleReaction(uuid: String, emoji: String) {
        val message = message(uuid) ?: return
        val normalized = Emoticons.normalizeToVS16(emoji)
        val ours = LinkedHashSet(message.aggregatedReactions.ourReactions)
        if (!ours.remove(normalized)) {
            ours.add(normalized)
            FrequentReactions.record(requireContext(), normalized)
        }
        requireXmppActivity().sendReactions(message, ours)
    }

    /** AddReactionActivity.addReaction: an emoji already among ours re-sends the same set. */
    override fun addReaction(uuid: String, emoji: String) {
        val message = message(uuid)
        if (message == null) {
            Toast.makeText(requireContext(), R.string.could_not_add_reaction, Toast.LENGTH_LONG).show()
            return
        }
        val ours = message.aggregatedReactions.ourReactions
        if (!ours.contains(emoji)) FrequentReactions.record(requireContext(), emoji)
        requireXmppActivity().sendReactions(message, if (ours.contains(emoji)) ours else ours + emoji)
    }

    /** MessageAdapter.openDownloadable. */
    override fun openMedia(uuid: String) {
        val message = message(uuid) ?: return
        val service = xmppConnectionService ?: return
        withPermissions(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            val file = service.fileBackend.getFile(message)
            ViewUtil.view(requireContext(), file, message)
        }
    }

    override fun download(uuid: String) {
        val message = message(uuid) ?: return
        startDownloadable(message)
    }

    /** The first "Save" warns that the copy is not encrypted. */
    override fun saveFile(uuid: String) = MediaPrompts.confirmSave(requireContext()) { saveFileNow(uuid) }

    /** ConversationFragment.saveFile. */
    private fun saveFileNow(uuid: String) {
        val message = message(uuid) ?: return
        val service = xmppConnectionService ?: return
        val storageLocations = ShareUtil.files(message).mapNotNull { it.relativeFilePath }.filterNot { it.sharedStorage() }
        if (storageLocations.isEmpty()) return
        Futures.addCallback(
            service.fileBackend.saveInternalToExternal(storageLocations),
            object : FutureCallback<List<File?>> {
                override fun onSuccess(result: List<File?>) {
                    val context = context ?: return
                    Toast.makeText(context, SaveResult.message(context, result), Toast.LENGTH_LONG).show()
                }

                override fun onFailure(t: Throwable) {
                    Log.e(Config.LOGTAG, "could not save attachment", t)
                    val context = context ?: return
                    Toast.makeText(context, R.string.could_not_save_files, Toast.LENGTH_LONG).show()
                }
            },
            ContextCompat.getMainExecutor(requireContext()),
        )
    }

    /** Sent as a plain file: an image attachment would be re-encoded as JPEG. */
    override fun sendSticker(file: File) {
        if (requireClassicForPgp()) return
        commitAttachments(Attachment.of(Uri.fromFile(file), "image/webp"))
    }

    override fun importStickers() {
        stickerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    override fun addSticker(uuid: String) {
        val message = message(uuid) ?: return
        val file = xmppConnectionService?.fileBackend?.getFile(message) ?: return
        if (!file.exists()) return
        val context = appLanguageContext(requireContext())
        lifecycleScope.launch {
            // the attachment is encrypted: the store reads it through MediaProvider
            if (StickerStore.import(context, listOf(FileBackend.getUriForFile(context, file))) > 0) {
                Toast.makeText(context, R.string.tatrak_sticker_added, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Uploads the own set and its pack JSON over HTTP upload; the link goes into the composer. */
    override fun shareStickers() {
        val c = conversation ?: return
        val manager = c.account.xmppConnection?.getManager(HttpUploadManager::class.java) ?: return
        val files = StickerStore.stickers.value.firstOrNull()?.files.orEmpty().take(StickerStore.MAX_PACK_SIZE)
        if (files.isEmpty()) return
        val context = appLanguageContext(requireContext())
        val name = getString(R.string.tatrak_stickers_my_pack, c.account.displayName ?: c.account.jid.local)
        Toast.makeText(context, R.string.tatrak_stickers_sharing, Toast.LENGTH_SHORT).show()
        val service = xmppConnectionService
        // the activity's scope: leaving the chat destroys this fragment, the link still goes to the draft
        requireActivity().lifecycleScope.launch {
            var failure = R.string.tatrak_stickers_share_failed
            val link =
                withContext(Dispatchers.IO) {
                    try {
                        val urls = files.map { manager.uploadSticker(it, "image/webp").get().toString() }
                        val json = File(context.cacheDir, StickerStore.PACK_FILE)
                        json.writeText(StickerStore.packJson(name, urls))
                        manager.uploadSticker(json, "application/json").get().toString()
                    } catch (e: Exception) {
                        Log.d(Config.LOGTAG, "could not share stickers", e)
                        if (e.cause is HttpUploadManager.WithoutTls) failure = R.string.tatrak_stickers_share_without_tls
                        null
                    }
                }
            if (link == null) {
                Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
            } else {
                if (isAdded && conversation === c && view != null) {
                    onInputChange(viewModel.input.insertLinkAtCursor(link))
                } else if (storeNextMessage(c, appendToDraft(c.draft?.message().orEmpty(), link), service)) {
                    Toast.makeText(context, context.getString(R.string.tatrak_stickers_link_saved, c.name), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, R.string.tatrak_stickers_share_failed, Toast.LENGTH_SHORT).show()
                }
                // without a stickers.<domain> component the server's cleanup will break the link
                if (!manager.hasStickerService()) {
                    Toast.makeText(context, R.string.tatrak_stickers_link_temporary, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** A shared set (ours or a Cheogram / monocles pack): asks, then downloads it. */
    private fun importStickerPack(url: HttpUrl) {
        val account = conversation?.account ?: return
        val service = xmppConnectionService ?: return
        val context = appLanguageContext(requireContext())
        lifecycleScope.launch {
            val pack =
                withContext(Dispatchers.IO) {
                    download(service, account, url, 256 * 1024, null)?.let {
                        StickerStore.parsePack(String(it))
                    }
                }
            if (pack == null) {
                Toast.makeText(context, R.string.tatrak_stickers_pack_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val (name, urls) = pack
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(getString(R.string.tatrak_stickers_pack_title, name.ifEmpty { url.host }, urls.size))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.add) { _, _ ->
                    lifecycleScope.launch {
                        val added =
                            withContext(Dispatchers.IO) {
                                val images =
                                    urls.asSequence().mapNotNull { it.toHttpUrlOrNull() }.mapNotNull {
                                        download(service, account, it, StickerStore.MAX_STICKER_BYTES, "image/")
                                    }
                                StickerStore.addPack(context, name.ifEmpty { url.host }, images)
                            }
                        Toast.makeText(
                                context,
                                if (added > 0) R.string.tatrak_stickers_pack_added else R.string.tatrak_stickers_pack_failed,
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                    }
                }
                .show()
        }
    }

    /** At most [maxBytes] from [url] with the account's HTTP client; null on any failure. */
    private fun download(
        service: XmppConnectionService,
        account: Account,
        url: HttpUrl,
        maxBytes: Int,
        mimePrefix: String?,
    ): ByteArray? =
        try {
            service.httpConnectionManager.buildHttpClient(url, account, 30, false)
                .newBuilder()
                .followSslRedirects(false) // pack links are HTTPS only: no redirect down to plain HTTP
                .build()
                .newCall(Request.Builder().url(url).build())
                .execute()
                .use { response ->
                    val body = response.body
                    val type = body.contentType()?.toString().orEmpty()
                    if (!response.isSuccessful || (mimePrefix != null && !type.startsWith(mimePrefix))) {
                        return@use null
                    }
                    if (body.contentLength() > maxBytes) return@use null
                    val bytes = body.source().apply { request(maxBytes + 1L) }.buffer
                    if (bytes.size > maxBytes) null else bytes.readByteArray()
                }
        } catch (e: IOException) {
            Log.d(Config.LOGTAG, "could not download $url", e)
            null
        }

    override fun setWallpaper(spec: String?) {
        val c = conversation ?: return
        val service = xmppConnectionService ?: return
        c.tatrakWallpaper = spec
        service.updateConversation(c)
        refresh()
        val context = requireContext().applicationContext
        lifecycleScope.launch { Wallpapers.deleteUnused(context, service) }
    }

    override fun pickWallpaperPhoto() {
        launchFor(
            conversation?.uuid, RESULT_WALLPAPER, wallpaperPicker,
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    override fun delete(uuid: String) {
        val message = message(uuid) ?: return
        val builder = MaterialAlertDialogBuilder(requireContext()).setNegativeButton(R.string.cancel, null)
        if (ChatSnapshot.canRetract(message.conversation as Conversation, message)) {
            builder.setItems(arrayOf(getString(R.string.tatrak_delete_for_me), getString(R.string.tatrak_retract))) { _, which ->
                if (which == 0) deleteLocal(message) else retract(message)
            }
        } else {
            builder
                .setMessage(R.string.tatrak_delete_for_me_confirm)
                .setPositiveButton(R.string.delete) { _, _ -> deleteLocal(message) }
        }
        builder.show()
    }

    /** [delete]'s question once for the whole selection; then its per-message actions, oldest first. */
    override fun deleteMessages(uuids: List<String>, onDeleted: () -> Unit) {
        val messages = uuids.mapNotNull(::message)
        if (messages.isEmpty()) return
        val builder = MaterialAlertDialogBuilder(requireContext()).setNegativeButton(R.string.cancel, null)
        if (messages.all { ChatSnapshot.canRetract(it.conversation as Conversation, it) }) {
            builder.setItems(arrayOf(getString(R.string.tatrak_delete_for_me), getString(R.string.tatrak_retract))) { _, which ->
                val kept = ArrayList<Message.StorageLocation>()
                messages.forEach { if (which == 0) deleteLocal(it, kept) else retract(it, kept) }
                warnKeptFiles(kept)
                onDeleted()
            }
        } else {
            builder
                .setMessage(resources.getQuantityString(R.plurals.tatrak_delete_messages_for_me_confirm, messages.size, messages.size))
                .setPositiveButton(R.string.delete) { _, _ ->
                    val kept = ArrayList<Message.StorageLocation>()
                    messages.forEach { deleteLocal(it, kept) }
                    warnKeptFiles(kept)
                    onDeleted()
                }
        }
        builder.show()
    }

    /** XEP-0424 "delete for everyone"; a batch collects files kept in shared storage in [kept] instead of a dialog each. */
    private fun retract(message: Message, kept: MutableList<Message.StorageLocation>? = null) {
        val manager = message.conversation.account.xmppConnection?.getManager(ModerationManager::class.java)
        val location = message.relativeFilePath.takeIf { message.isFileOrImage }
        if (manager?.retract(message) != true) {
            Toast.makeText(activity, R.string.tatrak_retract_failed, Toast.LENGTH_SHORT).show()
            return
        }
        endEditOf(message)
        if (kept == null) {
            warnKeptFile(location)
        } else if (location != null && location.sharedStorage()) {
            kept += location
        }
    }

    /** A file outside the app's store (an imported backup's) stays with the message gone: the user deletes it. */
    private fun warnKeptFile(location: Message.StorageLocation?) {
        if (location == null || !location.sharedStorage()) return
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(getString(R.string.tatrak_shared_file_kept, location.file().absolutePath))
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    /** Only this device: nothing is sent, the others keep the message. A batch collects kept files in [kept]. */
    private fun deleteLocal(message: Message, kept: MutableList<Message.StorageLocation>? = null) {
        val service = xmppConnectionService ?: return
        val c = message.conversation as Conversation // another chat may have opened behind the question
        val db = DatabaseBackend.getInstance(requireContext())
        endEditOf(message)
        // an upload would still send the file, a download would write it after the row is gone
        message.transferable?.cancel()
        val location = message.relativeFilePath
        val hadFile = message.isFileOrImage // the hidden row below is no file message any more
        // the attachment goes too, unless another message still shows it
        if (hadFile && location != null && !location.sharedStorage() &&
            db.getMessagesWithFile(location.file()).none { it != message.uuid }) {
            service.fileBackend.deleteFile(message)
        }
        service.notificationService.clear(message)
        // its further files (XEP-0447) go with it; their rows in the same transaction as the message's
        for (child in message.children) {
            child.transferable?.cancel()
            val file = child.relativeFilePath
            if (child.isFileOrImage && file != null && !file.sharedStorage() &&
                db.getMessagesWithFile(file.file()).none { it != child.uuid }) {
                service.fileBackend.deleteFile(child)
            }
        }
        val replyIds = service.prepareForgetting(message)
        val unsent = message.status == Message.STATUS_UNSEND || message.status == Message.STATUS_WAITING ||
            message.status == Message.STATUS_SEND_FAILED || message.status == Message.STATUS_OFFERED
        if (unsent) {
            c.remove(message)
            db.deleteMessage(message.uuid)
        } else {
            // the server archive still has it: an erased hidden row lets catch-up skip it as a duplicate
            message.eraseContent()
            message.type = Message.TYPE_HIDDEN
            message.markRead()
            db.eraseMessage(message)
        }
        service.forgetDeleted(c, replyIds)
        // an unsent message leaves no row for dropDeletedReply to find
        if (viewModel.reply?.uuid == message.uuid) viewModel.reply = null
        service.updateConversationUi()
        (activity as? ConversationsActivity)?.onConversationsListItemUpdated()
        refresh()
        if (!hadFile) return
        if (kept == null) warnKeptFile(location) else if (location != null && location.sharedStorage()) kept += location
    }

    /** One dialog for a batch delete's files that stay in shared storage. */
    private fun warnKeptFiles(kept: List<Message.StorageLocation>) {
        kept.singleOrNull()?.let { return warnKeptFile(it) }
        if (kept.isEmpty()) return
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(
                resources.getQuantityString(
                    R.plurals.tatrak_shared_files_kept, kept.size, kept.size, kept.joinToString("\n") { it.file().absolutePath }
                )
            )
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    /** ConversationFragment.cancelTransmission. */
    override fun cancelTransfer(uuid: String) {
        val message = message(uuid)
        if (message == null) {
            xmppConnectionService?.cancelVideoCompression(uuid)
            return
        }
        val transferable = message.transferable
        if (transferable != null) {
            transferable.cancel()
        } else if (message.status in listOf(Message.STATUS_WAITING, Message.STATUS_UNSEND, Message.STATUS_OFFERED) && message.needsUploading()) {
            // as the menu shows Cancel: a late tap must not make a sent file "failed"
            xmppConnectionService?.markMessage(
                message,
                Message.STATUS_SEND_FAILED,
                Message.ERROR_MESSAGE_CANCELLED,
            )
        }
    }

    /** ConversationFragment.startDownloadable. */
    private fun startDownloadable(message: Message) {
        withPermissions(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            val service = xmppConnectionService ?: return@withPermissions
            fun download() = DownloadQuestion.ask(requireContext(), message) {
                // the message may be deleted while the question shows
                if (message(message.uuid) != null) service.httpConnectionManager.createNewDownloadConnection(message, true)
            }
            val transferable = message.transferable
            if (transferable != null) {
                if (transferable is TransferablePlaceholder && message.hasFileOnRemoteHost()) {
                    download()
                    return@withPermissions
                }
                if (!transferable.start()) {
                    Toast.makeText(activity, R.string.not_connected_try_again, Toast.LENGTH_SHORT)
                        .show()
                }
            } else if (
                message.treatAsDownloadable() ||
                    message.hasFileOnRemoteHost() ||
                    MessageUtils.unInitiatedButKnownSize(message)
            ) {
                download()
            }
        }
    }

    override fun openLocation(uuid: String) {
        val message = message(uuid) ?: return
        val intent =
            try {
                GeoHelper.showLocationIntent(requireContext(), message)
            } catch (e: IllegalArgumentException) {
                return
            }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                    requireContext(),
                    R.string.no_application_found_to_display_location,
                    Toast.LENGTH_SHORT,
                )
                .show()
        }
    }

    override fun toggleVoice(uuid: String) {
        val message = message(uuid) ?: return
        val service = xmppConnectionService ?: return
        val file = service.fileBackend.getFile(message)
        if (file.exists()) {
            VoiceSession.toggle(service, message.conversation.uuid, uuid, file)
        } else {
            openMedia(uuid)
        }
    }

    override fun seekVoice(uuid: String, fraction: Float) = VoiceSession.seek(uuid, fraction)

    override suspend fun loadWaveform(uuid: String): ByteArray? {
        val message = message(uuid) ?: return null
        val file = xmppConnectionService?.fileBackend?.getFile(message) ?: return null
        return if (file.exists()) VoiceWaveform.load(uuid, file) else null
    }

    /** The chat's command sheet and the running command over the chat (ad-hoc commands, XEP-0050). */
    @Composable
    private fun CommandsOverlay() {
        // not gated on `conversation`: it is a plain field, still null when a rotation recomposes, and
        // nothing recomposes once bind sets it, so the open sheet vanished and the button stopped opening it;
        // open() refuses an item that is not in the current chat's list
        if (commands.sheet && commands.commands.isNotEmpty()) {
            CommandsSheet(commands.commands, onPick = { item -> conversation?.let { commands.open(item, it) } }, onDismiss = { commands.sheet = false })
        }
        commands.session?.let { CommandScreen(it, openLink = ::openLink, copy = ::copyCommandValue) }
        val link = commands.link
        LaunchedEffect(link) {
            if (link != null) {
                commands.link = null
                openLink(link)
            }
        }
    }

    private fun copyCommandValue(text: String) {
        if (requireXmppActivity().copyTextToClipboard(text, R.string.tatrak_command_value) && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(requireContext(), R.string.tatrak_command_value_copied, Toast.LENGTH_SHORT).show()
        }
    }

    /** Routes taps through [FixedURLSpan] so xmpp:, geo: and web links behave as before. */
    override fun openLink(url: String) {
        val http = url.toHttpUrlOrNull()
        if (http != null && isStickerPack(http)) {
            importStickerPack(http)
            return
        }
        val view = view ?: return
        val text = SpannableString(url)
        text.setSpan(URLSpan(url), 0, url.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        FixedURLSpan.fix(text)
        text.getSpans(0, text.length, URLSpan::class.java).firstOrNull()?.onClick(view)
    }

    override suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap? {
        val service = xmppConnectionService ?: return null
        val c = conversation ?: return null
        return loadMessageThumbnail(service, c, uuid, sizePx)
    }

    override fun cachedThumbnail(uuid: String): Bitmap? = xmppConnectionService?.bitmapCache?.get(uuid)

    /** The classic MediaPreviewAdapter's picture: FileBackend.getPreviewForUri (images, video, PDF). */
    override suspend fun previewThumbnail(key: String, sizePx: Int): Bitmap? {
        val attachment = viewModel.previews.firstOrNull { it.uuid.toString() == key } ?: return null
        val service = xmppConnectionService ?: return null
        return withContext(mediaDecodeDispatcher) {
            currentCoroutineContext().ensureActive()
            runCatching { service.fileBackend.getPreviewForUri(attachment, sizePx, false) }.getOrNull()
        }
    }

    override fun removePreview(key: String) {
        val (removed, kept) = viewModel.previews.partition { it.uuid.toString() == key }
        viewModel.previews = kept
        TemporaryMedia.deleteDrafts(viewModel.cameraDrafts, removed)
    }

    override fun canDrawOn(key: String): Boolean =
        viewModel.previews.any { it.uuid.toString() == key && PhotoDrawing.canDraw(it) }

    override fun drawOn(key: String) {
        val photo = viewModel.previews.firstOrNull { it.uuid.toString() == key } ?: return
        viewModel.drawing = PhotoDrawing(photo.uuid)
    }

    override fun isVideo(key: String): Boolean =
        viewModel.previews.any { it.uuid.toString() == key && it.mime?.startsWith("video/") == true }

    /**
     * Picked files wait in the strip above the keyboard until Send, like the classic screen; only in the composer of
     * [chat], the chat they were picked in (see endPrivate). Before that chat is bound again (a recreation) they are
     * held for it in the view model; in another chat they are dropped, their camera drafts deleted.
     */
    private fun addPreviews(attachments: List<Attachment>, chat: String?) {
        if (attachments.isEmpty()) return
        val c = conversation
        if (c != null && c.uuid == chat && showing(c)) {
            endPrivate(c, notice = true)
            viewModel.previews = viewModel.previews + attachments
        } else if (chat != null && chat == shownUuid()) {
            if (viewModel.heldFor != chat) {
                TemporaryMedia.deleteDrafts(viewModel.cameraDrafts, viewModel.held)
                viewModel.held = emptyList()
            }
            viewModel.heldFor = chat
            viewModel.held = viewModel.held + attachments
        } else {
            TemporaryMedia.deleteDrafts(viewModel.cameraDrafts, attachments)
            notSent()
        }
    }

    // --- list -------------------------------------------------------------------------------

    override fun markRead(uuid: String) {
        val c = conversation ?: return
        // right after reInit the previous chat can still be on screen; an unknown uuid would make
        // Conversation.markRead mark the whole new chat as read
        if (viewModel.state.value.conversationUuid != c.uuid) return
        lastVisibleUuid = uuid
        // not yet resumed: still invisible while the slide waits for listReady; onResume sends it
        if (!isResumed) return
        (activity as? ConversationsActivity)?.onConversationRead(c, uuid)
    }

    override fun mentionsSeen(uuids: Collection<String>) = viewModel.mentionsSeen(uuids)

    override fun loadMore() {
        val c = conversation ?: return
        val service = xmppConnectionService ?: return
        if (!c.messagesLoaded.compareAndSet(true, false)) return
        val messages = ArrayList<Message>()
        c.populateWithMessages(messages)
        val oldest = messages.firstOrNull { it.type != Message.TYPE_STATUS }
        if (oldest == null) {
            c.messagesLoaded.set(true)
            return
        }
        service.loadMoreMessages(
            c,
            oldest.timeSent,
            object : XmppConnectionService.OnMoreMessagesLoaded {
                override fun onMoreMessagesLoaded(count: Int, conversation: Conversation) {
                    conversation.messagesLoaded.set(true)
                    activity?.runOnUiThread { refresh() }
                }

                // "Fetching history", "No more history on server": a toast per scroll up stacked; now an
                // optional, softly faded notice in the chat (off by default)
                override fun informUser(r: Int) {
                    val activity = activity ?: return
                    activity.runOnUiThread {
                        if (AppSettings(activity).isHistoryNotices) viewModel.notice = r
                    }
                }
            },
        )
    }

    /**
     * Scrolls to [uuid] (a search result). Older history is loaded page by page, like scrolling
     * up would, until the message is there. Tell the user if the jump cannot reach it.
     */
    private fun showMessage(c: Conversation, uuid: String) = showMessage(c, uuid) { it.findMessageWithUuid(uuid) }

    /** Like [showMessage], for the message whose quote was tapped; matched the way [ChatSnapshot] matches it. */
    override fun openReply(uuid: String) {
        val c = conversation ?: return
        val message = message(uuid) ?: return
        val id = message.replyTo?.id ?: return
        val inRoom = c.mode == Conversational.MODE_MULTI && !message.isPrivateMessage
        showMessage(c, id) { if (inRoom) it.findMessageWithServerMsgId(id) else it.findMessageWithUuidOrRemoteId(id, null, null) }
    }

    private fun showMessage(c: Conversation, wanted: String, find: (Conversation) -> Message?) {
        jumpJob?.cancel()
        viewModel.focus = null
        jumpJob =
            lifecycleScope.launch {
                var pages = 0
                while (conversation === c) {
                    val found = find(c)
                    if (found != null) {
                        viewModel.focus = MessageFocus(found.uuid)
                        refresh()
                        return@launch
                    }
                    if (pages++ >= JUMP_MAX_PAGES) break
                    val loaded = loadOlderPage(c) ?: break
                    if (loaded == 0) break
                }
                Log.d(Config.LOGTAG, "message $wanted not found in the history of ${c.uuid}")
                if (conversation === c) {
                    context?.let { Toast.makeText(it, R.string.tatrak_message_jump_failed, Toast.LENGTH_SHORT).show() }
                    refresh()
                }
            }
    }

    /** One page older than the oldest loaded message; null if there is nothing to load from. */
    private suspend fun loadOlderPage(c: Conversation): Int? {
        val service = xmppConnectionService ?: return null
        // the list's own loadMore holds this flag while a page is loading; wait for it
        var waited = 0
        while (!c.messagesLoaded.compareAndSet(true, false)) {
            if (waited++ >= 50) return null
            delay(100)
        }
        val messages = ArrayList<Message>()
        c.populateWithMessages(messages)
        val oldest = messages.firstOrNull { it.type != Message.TYPE_STATUS }
        if (oldest == null) {
            c.messagesLoaded.set(true)
            return null
        }
        return withTimeoutOrNull(JUMP_PAGE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                service.loadMoreMessages(
                    c,
                    oldest.timeSent,
                    object : XmppConnectionService.OnMoreMessagesLoaded {
                        override fun onMoreMessagesLoaded(count: Int, conversation: Conversation) {
                            conversation.messagesLoaded.set(true)
                            if (continuation.isActive) continuation.resume(count)
                        }

                        override fun informUser(r: Int) = Unit
                    },
                )
            }
        }.also { if (it == null) c.messagesLoaded.set(true) }
    }

    // --- top bar ----------------------------------------------------------------------------

    override fun back() {
        requireActivity().onBackPressedDispatcher.onBackPressed()
    }

    /** The profile; the own chat keeps opening the account like ConversationFragment. */
    override fun openDetails() {
        val c = conversation ?: return
        val intent =
            if (c.mode == Conversational.MODE_SINGLE && c.contact.isSelf) {
                Intent(requireContext(), EditAccountActivity::class.java)
                    .putExtra("jid", c.account.jid.asBareJid().toString())
            } else {
                Intent(requireContext(), ProfileActivity::class.java).putExtra(ProfileActivity.EXTRA_UUID, c.uuid)
            }
        startActivity(intent)
    }

    override fun openSearch() {
        val c = conversation ?: return
        startActivity(
            Intent(requireContext(), SearchActivity::class.java)
                .putExtra(SearchActivity.EXTRA_CONVERSATION_UUID, c.uuid)
        )
    }

    override fun toggleMute() {
        val c = conversation ?: return
        val service = xmppConnectionService ?: return
        toggleMute(requireActivity(), service, c) {
            (activity as? ConversationsActivity)?.onConversationsListItemUpdated()
            refresh()
        }
    }

    override fun togglePin() {
        val c = conversation ?: return
        val service = xmppConnectionService ?: return
        c.isPinnedOnTop = !c.isPinnedOnTop
        service.updateConversation(c)
        (activity as? ConversationsActivity)?.onConversationsListItemUpdated()
        refresh()
    }

    /** The listeners of ConversationFragment.updateSnackBar, each as there. */
    override fun bannerAction(banner: ChatBanner) {
        val c = conversation ?: return
        val activity = requireXmppActivity()
        val service = xmppConnectionService ?: return
        when (banner) {
            // mEnableAccountListener
            ChatBanner.ACCOUNT_DISABLED, ChatBanner.ACCOUNT_LOGGED_OUT -> {
                val account = c.account
                account.setOption(Account.OPTION_SOFT_DISABLED, false)
                account.setOption(Account.OPTION_DISABLED, false)
                service.updateAccount(account)
            }
            // mUnblockClickListener; asks first like the domain case, whose dialog calls the same sendUnblockRequest
            ChatBanner.BLOCKED -> BlockContactDialog.show(activity, c)
            ChatBanner.ADD_BACK -> SubscriptionRequests.addBack(activity, c.contact)
            ChatBanner.ALLOW_SUBSCRIPTION -> {
                SubscriptionRequests.allow(c.contact)
                refresh()
            }
            // clickToMuc
            ChatBanner.NICK_IN_USE, ChatBanner.INVALID_NICK -> ConferenceDetailsActivity.open(activity, c)
            // joinMuc
            ChatBanner.SERVER_NOT_FOUND_RETRY,
            ChatBanner.SERVER_TIMEOUT_RETRY,
            ChatBanner.RESOURCE_CONSTRAINT,
            ChatBanner.KICKED,
            ChatBanner.TECHNICAL_PROBLEMS,
            ChatBanner.UNKNOWN_ERROR,
            ChatBanner.SHUTDOWN -> service.joinMuc(c)
            // leaveMuc
            ChatBanner.SERVER_NOT_FOUND_LEAVE,
            ChatBanner.SERVER_TIMEOUT_LEAVE,
            ChatBanner.BANNED,
            ChatBanner.MEMBERS_ONLY,
            ChatBanner.DESTROYED ->
                confirmAction(
                    activity,
                    getString(R.string.tatrak_leave_group_title, c.name),
                    getString(
                        if (banner == ChatBanner.DESTROYED) R.string.tatrak_leave_destroyed_explained
                        else R.string.tatrak_leave_unjoined_explained
                    ),
                    R.string.leave,
                ) {
                    c.tatrakArchivedAt = null // as in the list's Delete
                    xmppConnectionService?.archiveConversation(c)
                    ChatFolders.removeChats(activity, listOf(c.uuid))
                }
            // enterPassword
            ChatBanner.PASSWORD_REQUIRED ->
                activity.quickPasswordEdit(c.mucOptions.password ?: "") { value ->
                    activity.xmppConnectionService.providePasswordForMuc(c, value)
                    null
                }
            // acceptJoin
            ChatBanner.NON_ANONYMOUS -> {
                c.setAcceptNonAnonymous(true)
                service.updateConversation(c)
                service.joinMuc(c)
            }
            // clickToDecryptListener; ConversationsActivity.onActivityResult handles REQUEST_DECRYPT_PGP
            ChatBanner.PGP_PENDING -> {
                val pendingIntent = c.account.pgpDecryptionService.pendingIntent
                if (pendingIntent != null) {
                    try {
                        @Suppress("DEPRECATION")
                        requireActivity()
                            .startIntentSenderForResult(
                                pendingIntent.intentSender,
                                ConversationFragment.REQUEST_DECRYPT_PGP,
                                null,
                                0,
                                0,
                                0,
                                Compatibility.pgpStartIntentSenderOptions(),
                            )
                    } catch (e: IntentSender.SendIntentException) {
                        Toast.makeText(activity, R.string.unable_to_connect_to_keychain, Toast.LENGTH_SHORT).show()
                        c.account.pgpDecryptionService.continueDecryption(true)
                    }
                }
                refresh()
            }
            ChatBanner.CONNECTING, ChatBanner.JOINING, ChatBanner.STRANGER -> Unit
        }
    }

    /** The reject item of ConversationFragment.showBlockSubmenu. */
    override fun rejectSubscription() {
        val c = conversation ?: return
        if (!SubscriptionRequests.isActive(c.contact)) return
        val name = c.contact.displayName
        confirmAction(
            requireActivity(),
            getString(R.string.tatrak_reject_request_title, name),
            getString(R.string.tatrak_reject_request_explained, name),
            R.string.reject_request,
        ) {
            if (!SubscriptionRequests.isActive(c.contact)) return@confirmAction
            xmppConnectionService?.stopPresenceUpdatesTo(c.contact) ?: return@confirmAction
            refresh()
        }
    }

    /** The block_domain / block_contact items of ConversationFragment.showBlockSubmenu. */
    override fun block(domain: Boolean) {
        val c = conversation ?: return
        val activity = requireXmppActivity()
        if (domain) {
            BlockContactDialog.show(activity, c.account.roster.getContact(c.address.domain))
        } else {
            BlockContactDialog.show(activity, c)
        }
    }

    /** MessageAdapter.loadMoreMessages. */
    override fun loadHistory() {
        val c = conversation ?: return
        val service = xmppConnectionService ?: return
        val connection = c.account.xmppConnection ?: return
        // the row may be stale: a second tap while the first query runs, or a chat archived meanwhile
        // (MessageArchiveManager refuses archived chats with an exception)
        if (c.status == Conversation.STATUS_ARCHIVED || !ChatSnapshot.showLoadMore(c)) {
            refresh()
            return
        }
        c.setLastClearHistory(0, null)
        service.updateConversation(c)
        c.setHasMessagesLeftOnServer(true)
        c.setFirstMamReference(null)
        var timestamp = c.lastMessageTransmitted.timestamp()
        if (timestamp == 0L) {
            timestamp = System.currentTimeMillis()
        }
        c.messagesLoaded.set(true)
        val query =
            connection.getManager(MessageArchiveManager::class.java).query(c, MamReference(0), timestamp, false)
        if (query != null) {
            Toast.makeText(activity, R.string.fetching_history_from_server, Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(activity, R.string.not_fetching_history_retention_period, Toast.LENGTH_SHORT).show()
        }
        // the classic list redraws the row away on its next update; the snapshot is rebuilt now
        refresh()
    }

    /** ConversationFragment.handleEncryptionSelection. */
    override fun selectEncryption(itemId: Int) {
        val c = conversation ?: return
        EncryptionChoice.select(requireXmppActivity(), c, itemId)
        refresh()
        requireXmppActivity().refreshUi()
    }

    override fun openClassic() {
        val c = conversation ?: return
        saveDraft(c)
        (activity as? ConversationsActivity)?.openClassicConversation(c)
    }

    companion object {
        private const val STATE_CONVERSATION_UUID = "tatrak_chat_conversation_uuid"
        private const val STATE_TRUST_ATTACHMENTS = "tatrak_chat_trust_attachments"
        private const val STATE_PHOTO_URI = "tatrak_chat_photo_uri"
        private const val STATE_MEDIA_PREVIEWS = "tatrak_chat_media_previews"
        private const val STATE_CAMERA_DRAFTS = "tatrak_chat_camera_drafts"
        private const val STATE_DRAWING = "tatrak_chat_drawing"
        private const val STATE_CONFIRM_ATTACHMENTS = "tatrak_chat_confirm_attachments"
        private const val STATE_CONFIRM_CHAT = "tatrak_chat_confirm_chat"
        private const val STATE_CLEAR_CHAT = "tatrak_chat_clear_chat"
        private const val STATE_CLEAR_TICKED = "tatrak_chat_clear_ticked"
        private const val STATE_TRUST_CHAT = "tatrak_chat_trust_chat"
        private const val STATE_RESULT_CHAT = "tatrak_chat_result_chat"
        private const val STATE_TRUST_TEXT = "tatrak_chat_trust_text"
        private const val STATE_TRUST_SCHEDULE_TEXT = "tatrak_chat_trust_schedule_text"
        private const val STATE_TRUST_SCHEDULE_DUE = "tatrak_chat_trust_schedule_due"
        private const val STATE_TRUST_SEND_SCHEDULED = "tatrak_chat_trust_send_scheduled"
        private const val STATE_TRUST_SEND_SCHEDULED_SEEN = "tatrak_chat_trust_send_scheduled_seen"
        private const val STATE_TRUST_APPROVED = "tatrak_chat_trust_approved"
        private const val STATE_TRUST_DISABLED = "tatrak_chat_trust_disabled"
        private const val STATE_PENDING_ATTACHMENTS = "tatrak_chat_pending_attachments"
        private const val STATE_PENDING_CHAT = "tatrak_chat_pending_chat"
        private const val STATE_MEDIA_PREVIEWS_CHAT = "tatrak_chat_media_previews_chat"

        // keys of [resultFor], one per result launcher
        private const val RESULT_GALLERY = "gallery"
        private const val RESULT_FILES = "files"
        private const val RESULT_PHOTO = "photo"
        private const val RESULT_VIDEO = "video"
        private const val RESULT_CONTACT = "contact"
        private const val RESULT_LOCATION = "location"
        private const val RESULT_WALLPAPER = "wallpaper"

        /** Set by [ChatListFragment] around its [openChat] call when a preview card became the chat; taken by [reInit]. */
        internal var previewHandOff: PreviewHandOff? = null

        /**
         * Asked by [ConversationsActivity.openConversation] after it has run the pending transactions: a newer
         * navigation that ran there ended the preview's request, and the preview's chat must not replace it.
         */
        @JvmStatic
        fun previewOpenCancelled(): Boolean = previewHandOff?.ended == true

        /** [previewHandOff] if it is [uuid]'s, once; [by] is the chat that takes over from the card. */
        internal fun takePreviewHandOff(uuid: String, by: Fragment): PreviewHandOff? =
            previewHandOff?.takeIf { it.uuid == uuid }?.also {
                previewHandOff = null
                it.taker = by
            }

        /** Opens the chat scrolled to this message (search results); see [showMessage]. */
        const val EXTRA_MESSAGE_UUID = "am.cyberhayq.chat.message_uuid"

        /** 50 messages a page: up to 3000 messages back. */
        private const val JUMP_MAX_PAGES = 60
        private const val JUMP_PAGE_TIMEOUT_MS = 10_000L

        /** EditMessage.insertAsQuote: one more level for existing quotes, "> " for the rest. */
        fun quoteBlock(text: String): String =
            QuoteHelper.replaceAltQuoteCharsInText(text)
                .replace(Regex("(^|\n)(" + QuoteHelper.QUOTE_CHAR + ")"), "$1$2$2")
                .replace(Regex("(^|\n)(?!" + QuoteHelper.QUOTE_CHAR + ")(.*)"), "$1> $2")
    }
}

/**
 * Animators between list and chat for [enterAnim] / [exitAnim]; other transitions keep their
 * resource. A tap opens or closes with Telegram's push ([pushAnimator]); a swipe back
 * ([SwipeBackLayout.isDragging]) slides the chat a full width and the list from `fraction` of it
 * ([dragAnimator]). Width is only known at run time, which the XML animators can't express.
 */
internal fun slideAnimator(fragment: Fragment, nextAnim: Int, enterAnim: Int, exitAnim: Int, fraction: Float): Animator? {
    val view = fragment.view ?: return null
    val enter =
        when (nextAnim) {
            enterAnim -> true
            exitAnim -> false
            else -> return null
        }
    val window = fragment.activity?.window
    if (window == null || !SwipeBackLayout.isDragging(window)) return pushAnimator(view, enter, moves = fraction > 0)
    val width = view.width.takeIf { it > 0 } ?: view.resources.displayMetrics.widthPixels
    return if (enter) dragAnimator(fragment, view, width * fraction, 0f) else dragAnimator(fragment, view, 0f, width * fraction)
}

/**
 * [ChatFragment]'s animators: a chat taking over from a preview card that already shows it full size enters at
 * once ([fromPreview]); the back-stack entry keeps its animations, so Back and swipe-back close as after a row tap.
 */
internal fun chatAnimator(fragment: Fragment, nextAnim: Int, fromPreview: Boolean): Animator? =
    if (fromPreview) ValueAnimator.ofFloat(0f, 1f).setDuration(0)
    else slideAnimator(fragment, nextAnim, R.animator.tatrak_chat_enter, R.animator.tatrak_chat_pop_exit, 1f)

/**
 * Telegram's ActionBarLayout.startLayoutAnimation: the top screen fades in from 48 dp to the
 * right, or out to it, in 150 ms; the screen below stays ([moves] false: it only lasts, so it
 * is still drawn under the fading chat, as long as the classic chat's 220 ms XML fade).
 */
internal fun pushAnimator(view: View, enter: Boolean, moves: Boolean): Animator =
    ValueAnimator.ofFloat(0f, 1f).apply {
        duration = if (moves) 150 else 220
        interpolator = DecelerateInterpolator(1.5f)
        if (moves) {
            val shift = 48 * view.resources.displayMetrics.density
            addUpdateListener {
                val shown = if (enter) it.animatedValue as Float else 1f - it.animatedValue as Float
                view.alpha = shown
                view.translationX = shift * (1f - shown)
            }
        }
    }

/** The swipe-back slide from [from] to [to]; the API 34+ FragmentManager seeks it by the finger. */
internal fun dragAnimator(fragment: Fragment, view: View, from: Float, to: Float): Animator {
    // Below API 34 SwipeBackLayout has already moved the views with the finger: carry on from
    // there. Read on the first frame, since the animator is made when the gesture starts. From 34 on
    // the animator runs from the start, whatever the layout has drawn over it.
    var start: Float? = null
    return ValueAnimator.ofFloat(0f, 1f).apply {
        // Telegram's chat transition curve, 1 - (1 - x)³; SwipeBackLayout.seekProgress inverts it
        duration = 300
        interpolator = DecelerateInterpolator(1.5f)
        addUpdateListener {
            val s = start ?: (if (Build.VERSION.SDK_INT < 34 && view.translationX != 0f) view.translationX else from).also { start = it }
            view.translationX = s + (to - s) * (it.animatedValue as Float)
        }
        addListener(
            object : AnimatorListenerAdapter() {
                // a cancelled swipe-back reverses to a few pixels short of the start
                override fun onAnimationEnd(animation: Animator, isReverse: Boolean) {
                    if (isReverse || (fragment.isAdded && !fragment.isRemoving)) view.translationX = 0f
                }
            }
        )
    }
}

/** Unmutes right away, otherwise asks for how long like ConversationFragment.muteConversationDialog. */
internal fun toggleMute(
    activity: Activity,
    service: XmppConnectionService,
    c: Conversation,
    onChanged: () -> Unit,
) {
    if (c.isMuted) {
        c.mutedTill = null
        service.updateConversation(c)
        onChanged()
        return
    }
    val durations = activity.resources.getIntArray(R.array.mute_options_durations)
    val labels =
        durations
            .map {
                if (it == -1) {
                    activity.getString(R.string.until_further_notice)
                } else {
                    TimeFrameUtils.resolve(activity, 1000L * it)
                }
            }
            .toTypedArray<CharSequence>()
    MaterialAlertDialogBuilder(activity)
        .setTitle(R.string.disable_notifications)
        .setItems(labels) { _, which ->
            c.mutedTill =
                if (durations[which] == -1) {
                    Instant.MAX
                } else {
                    Instant.now().plus(Duration.ofSeconds(durations[which].toLong()))
                }
            service.updateConversation(c)
            onChanged()
        }
        .show()
}

internal fun isStickerPack(url: HttpUrl): Boolean = StickerStore.isPack(url)

/** What the room's composer holds: its stored draft, as a fresh open shows it (also the preview card's, expanded). */
internal fun roomDraft(c: Conversation): String {
    val participating = c.mode == Conversational.MODE_SINGLE || c.mucOptions.participating()
    val draft = c.draft
    return if (participating && draft != null) draft.message() else ""
}

/**
 * One tap on a chat preview card ([ChatPreview]) turning it into [uuid]'s chat: the real chat opens where the card
 * stood ([startAt], known when the pulse ends) without the push. [taker] is the chat fragment made for it.
 */
internal class PreviewHandOff(val uuid: String) {
    var startAt: ScrollAnchor? = null
    var taker: Fragment? = null
    /** Another fragment took the container or the card went: nothing may open for this tap any more. */
    var ended = false
}

/**
 * As Telegram: a chat slides in once its first messages are laid out ([startAfterFirstMessages]); composing them in
 * the middle of the slide dropped frames on slower phones. The fragment still reaches onStart (bind) while postponed;
 * it stays below RESUMED, see [ChatFragment.markRead].
 * shortcut: fixed 300 ms cap, after it the slide starts and messages pop in mid-way as before
 */
internal fun Fragment.postponeForFirstMessages() = postponeEnterTransition(300, TimeUnit.MILLISECONDS)

/** The first messages are laid out ([ChatActions.listReady]): the next frame lays out the initial scroll, the one after starts the slide. */
internal fun Fragment.startAfterFirstMessages() {
    viewLifecycleOwner.lifecycleScope.launch {
        awaitFrame()
        awaitFrame()
        startPostponedEnterTransition()
    }
}
