package eu.siacs.conversations.ui

import am.cyberhayq.chat.storage.media.MediaProvider
import am.cyberhayq.chat.ui.media.MediaActions
import am.cyberhayq.chat.ui.media.MediaBrowserScreen
import am.cyberhayq.chat.ui.media.MediaItem
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.media.MediaTab
import am.cyberhayq.chat.ui.media.allChatsAttachments
import am.cyberhayq.chat.ui.media.mediaDecodeDispatcher
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.adapter.MediaAdapter
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.ui.util.ViewUtil
import eu.siacs.conversations.utils.UIHelper
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tatrak: the Compose media browser of [MediaBrowserActivity]. Loading stays in the activity;
 * sharing, saving and deleting (with their confirmation dialogs) are [MediaActionsHelper]'s, which
 * the chat list's Media page shares; this class sorts what the activity loaded into tabs and passes
 * the selection back.
 */
internal class MediaBrowserCompose(private val activity: MediaBrowserActivity) : MediaActions {

    // no chat in the intent: the files of all chats (MediaBrowserActivity.gallery)
    private val allChats = activity.intent.getStringExtra("account") == null

    private val state = MutableStateFlow(MediaState(allChats = allChats))

    // replaced on the main thread with each publish
    private var attachments: Map<String, Attachment> = emptyMap()

    // attachment uuid -> chat uuid, all chats only; main thread, set just before publish
    private var chats: Map<String, String> = emptyMap()
    private var loads = 0
    private var building: Job? = null

    fun attach(classic: View) {
        activity.composeOver(classic) {
            val current by state.collectAsStateWithLifecycle()
            MediaBrowserScreen(current, this)
        }
    }

    /** The all-chats counterpart of XmppConnectionService.getAttachments, on its own thread too. */
    fun loadAllChats(service: XmppConnectionService) {
        val load = ++loads
        Thread {
            val all = allChatsAttachments(service)
            val byFile = all.associate { it.attachment.uuid.toString() to it.chat }
            activity.runOnUiThread {
                // an older load (an earlier reconnect) finishing last must not replace a newer list
                if (load == loads) {
                    chats = byFile
                    activity.onMediaLoaded(all.map { it.attachment })
                }
            }
        }.start()
    }

    /** Called on the main thread with every attachment of the chat, newest first. */
    fun publish(all: List<Attachment>) {
        attachments = all.associateBy { it.uuid.toString() }
        building?.cancel()
        // read on the main thread: the service's chat list is not safe to walk elsewhere
        val names =
            if (allChats) activity.xmppConnectionService?.conversations.orEmpty().associate { it.uuid to it.name.toString() }
            else emptyMap()
        val fileChats = chats
        val database = activity.xmppConnectionService?.databaseBackend
        // file sizes, dates and names touch the disk
        building =
            activity.lifecycleScope.launch {
                val items = withContext(Dispatchers.IO) {
                    val lookup = { file: File -> database?.getAnnouncedFileName(file) }
                    all.map { mediaItem(activity, it, fileChats[it.uuid.toString()]?.let(names::get), announcedName = lookup) }
                }
                state.value = state.value.copy(items = items, loaded = true)
            }
    }

    private fun selected(keys: Set<String>): List<Attachment> = keys.mapNotNull { attachments[it] }

    // --- actions ------------------------------------------------------------------------------

    override fun back() = activity.finish()

    override fun open(key: String) {
        // the gallery's chat (or all chats), so the viewer swipes through all of it
        ViewUtil.view(activity, attachments[key] ?: return, activity.intent.getStringExtra("account"), activity.intent.getStringExtra("jid"), allChats)
    }

    override fun share(keys: Set<String>) = activity.shareAttachments(selected(keys))

    override fun save(keys: Set<String>) = activity.saveAttachments(selected(keys))

    override fun delete(keys: Set<String>) = activity.deleteAttachments(selected(keys))

    override fun canSave(keys: Set<String>) = activity.canSaveAttachments(selected(keys))

    override suspend fun thumbnail(key: String, sizePx: Int): Bitmap? {
        val attachment = attachments[key] ?: return null
        val service = activity.xmppConnectionService ?: return null
        return mediaThumbnail(service, attachment, sizePx)
    }

    override fun cachedThumbnail(key: String, sizePx: Int): Bitmap? =
        attachments[key]?.let { cachedMediaThumbnail(activity.xmppConnectionService, it, sizePx) }
}

/** [attachment] as a list shows it. The grid shows no names: a photo or video gets its real one only if [named]. Touches the disk. */
internal fun mediaItem(
    context: Context,
    attachment: Attachment,
    chat: String?,
    named: Boolean = false,
    announcedName: (File) -> String?,
): MediaItem {
    val type = MediaBrowserActivity.typeOf(attachment)
    val tab =
        when (type) {
            MediaBrowserActivity.FilterType.IMAGES, MediaBrowserActivity.FilterType.VIDEOS -> MediaTab.MEDIA
            MediaBrowserActivity.FilterType.AUDIO -> MediaTab.AUDIO
            else -> MediaTab.FILES
        }
    val uri = attachment.uri
    val file = if (uri.scheme == "file") uri.path?.let(::File) else null
    val details =
        if (file != null && file.exists()) {
            UIHelper.filesizeToString(am.cyberhayq.chat.storage.media.EncryptedMediaStore.get().length(file)) + " · " +
                DateFormat.getDateInstance(DateFormat.SHORT).format(Date(file.lastModified()))
        } else {
            attachment.mime.orEmpty()
        }
    return MediaItem(
        key = attachment.uuid.toString(),
        tab = tab,
        name =
            if (file == null || (tab == MediaTab.MEDIA && !named)) uri.lastPathSegment ?: attachment.mime.orEmpty()
            else MediaProvider.listedName(context, announcedName(file), file),
        details = if (chat == null) details else "$details · $chat",
        icon = MediaAdapter.getImageDrawable(attachment),
        video = type == MediaBrowserActivity.FilterType.VIDEOS,
        thumbnail = attachment.renderThumbnail(),
    )
}

/** [attachment]'s preview when the app's bitmap cache has it; no disk access. */
internal fun cachedMediaThumbnail(service: XmppConnectionService?, attachment: Attachment, sizePx: Int): Bitmap? =
    service?.fileBackend?.getPreviewForUri(attachment, sizePx, true)

/** [attachment]'s preview; FileBackend keeps it in the app's bitmap cache. */
internal suspend fun mediaThumbnail(service: XmppConnectionService, attachment: Attachment, sizePx: Int): Bitmap? =
    withContext(mediaDecodeDispatcher) {
        currentCoroutineContext().ensureActive()
        runCatching { service.fileBackend.getPreviewForUri(attachment, sizePx, false) }.getOrNull()
    }
