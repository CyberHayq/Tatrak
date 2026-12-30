package eu.siacs.conversations.ui

import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.ui.settings.appLanguageContext
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.media.SaveResult
import am.cyberhayq.chat.ui.media.allChatsAttachments
import am.cyberhayq.chat.ui.media.mediaDecodeDispatcher
import am.cyberhayq.chat.ui.storage.MediaPrompts
import am.cyberhayq.chat.ui.viewer.MediaViewerScreen
import am.cyberhayq.chat.ui.viewer.ViewerActions
import am.cyberhayq.chat.ui.viewer.ViewerImage
import am.cyberhayq.chat.ui.viewer.ViewerImages
import am.cyberhayq.chat.ui.viewer.ViewerInfo
import am.cyberhayq.chat.ui.viewer.ViewerItem
import am.cyberhayq.chat.ui.viewer.ViewerState
import android.graphics.Bitmap
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.ui.util.ViewUtil
import eu.siacs.conversations.utils.MimeUtils
import eu.siacs.conversations.utils.UIHelper
import eu.siacs.conversations.xmpp.Jid
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tatrak: shows a chat's photos and videos inside the app instead of handing them to another app.
 * Opens on the tapped file at once, then loads the chat's other media (the same query as the
 * media browser) so one can swipe through them. "Open with…" still hands the file out.
 */
class MediaViewerActivity : XmppActivity(), ViewerActions {

    private class Entry(val file: File, val mime: String?)

    private val state = MutableStateFlow(ViewerState())
    private var entries: Map<String, Entry> = emptyMap()
    private var conversation: Conversation? = null

    // attachment uuid -> chat uuid when swiping through all chats; info() waits for it, so the
    // first page, shown before the load, still gets its chat
    private val chats = CompletableDeferred<Map<String, String>>()
    private val allChats get() = intent.getBooleanExtra(EXTRA_ALL_CHATS, false)
    private var loadStarted = false
    /** Compose state, so a preview asked for before the service is bound is asked for again. */
    private var bound by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val path = intent.getStringExtra(EXTRA_FILE)
        val uuid = intent.getStringExtra(EXTRA_UUID)
        if (path == null || uuid == null) {
            finish()
            return
        }
        val mime = intent.getStringExtra(EXTRA_MIME)
        entries = mapOf(uuid to Entry(File(path), mime))
        state.value = ViewerState(listOf(ViewerItem(uuid, isVideo(mime))))
        setContent {
            val current by state.collectAsStateWithLifecycle()
            TatrakTheme(darkTheme = true) { MediaViewerScreen(current, this) }
        }
    }

    override fun refreshUiReal() {}

    override fun onBackendConnected() {
        bound = true
        if (loadStarted) return
        val service = xmppConnectionService ?: return
        val uuid = intent.getStringExtra(EXTRA_UUID) ?: return
        val account = intent.getStringExtra(EXTRA_ACCOUNT)
        val scope = lifecycleScope
        loadStarted = true
        if (allChats) {
            scope.launch {
                val (byFile, pages) =
                    withContext(Dispatchers.IO) {
                        val all = try {
                            allChatsAttachments(service, account)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: RuntimeException) {
                            ensureActive()
                            Log.w(Config.LOGTAG, "could not load viewer attachments")
                            emptyList()
                        }
                        ensureActive()
                        val lookup = HashMap<String, String>(all.size)
                        val attachments = all.map {
                            ensureActive()
                            lookup[it.attachment.uuid.toString()] = it.chat
                            it.attachment
                        }
                        lookup to preparePages(uuid, attachments)
                    }
                publish(pages, byFile)
            }
            return
        }
        val jid = intent.getStringExtra(EXTRA_JID)?.let(Jid::ofOrInvalid)
        conversation =
            if (account != null && jid != null) {
                service.findAccountByUuid(account)?.let { service.find(it, jid) }
            } else {
                service.conversations.firstOrNull { it.findMessageWithUuid(uuid) != null }
            }
        val chat = conversation
        // getAttachments invokes this callback on its own thread.
        val onLoaded: (List<Attachment>) -> Unit = { all ->
            scope.preparePages(uuid, all)?.let { pages -> scope.launch { publish(pages) } }
        }
        when {
            chat != null -> service.getAttachments(chat, 0, onLoaded)
            account != null && jid != null -> service.getAttachments(account, jid, 0, onLoaded)
        }
    }

    private fun CoroutineScope.preparePages(start: String, all: List<Attachment>): Pair<Map<String, Entry>, ViewerState>? {
        if (!isActive) return null
        val (media, index) = viewerPages(start, all) ?: return null
        if (!isActive) return null
        val byKey = HashMap<String, Entry>(media.size)
        val items = media.map {
            if (!isActive) return null
            val key = it.uuid.toString()
            byKey[key] = Entry(File(it.uri.path!!), it.mime)
            ViewerItem(key, isVideo(it.mime))
        }
        return byKey to ViewerState(items, index)
    }

    private fun publish(pages: Pair<Map<String, Entry>, ViewerState>?, byFile: Map<String, String>? = null) {
        if (isFinishing || isDestroyed) return
        // The initial page's header waits for this lookup even when there are no other pages.
        if (byFile != null) chats.complete(byFile)
        val (files, viewer) = pages ?: return
        entries = files
        state.value = viewer
    }

    private fun attachment(key: String): Attachment? {
        val entry = entries[key] ?: return null
        return Attachment.of(UUID.fromString(key), entry.file, entry.mime)
    }

    // --- actions ------------------------------------------------------------------------------

    override fun close() = finish()

    /** The photo has flown home by now; a theme without animations still gets Android's slide for a translucent window. */
    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, 0)
    }

    override fun share(key: String) {
        val entry = entries[key] ?: return
        val uri =
            try {
                FileBackend.getUriForUri(this, Uri.fromFile(entry.file)).buildUpon().appendQueryParameter("uuid", key).build()
            } catch (e: SecurityException) {
                Toast.makeText(this, getString(R.string.no_permission_to_access_x, entry.file.absolutePath), Toast.LENGTH_SHORT).show()
                return
            }
        val intent =
            Intent(Intent.ACTION_SEND)
                .setType(ViewUtil.nullToWildcard(entry.mime))
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(intent, null))
    }

    // only a store file is saved (a shared-folder file already is one); no service needed, so the
    // button is right on the first frame, before the service is bound
    override fun canSave(key: String): Boolean {
        val entry = entries[key] ?: return false
        return runCatching { EncryptedMediaStore.get(this).sharedName(entry.file) != null }.getOrDefault(false)
    }

    /** The first "Save" warns that the copy is not encrypted. */
    override fun save(key: String) = MediaPrompts.confirmSave(this) { saveNow(key) }

    /** Same as the media browser's "save": copies a file from private storage to the shared one. */
    private fun saveNow(key: String) {
        val service = xmppConnectionService ?: return
        val attachment = attachment(key) ?: return
        val fileBackend = service.fileBackend
        val locations = fileBackend.inferStorageLocation(listOf(attachment))
        if (locations.isEmpty()) return
        Futures.addCallback(
            fileBackend.saveInternalToExternal(locations),
            object : FutureCallback<List<File?>> {
                override fun onSuccess(result: List<File?>) {
                    val context = appLanguageContext(this@MediaViewerActivity)
                    Toast.makeText(context, SaveResult.message(context, result), Toast.LENGTH_LONG)
                        .show()
                }

                override fun onFailure(t: Throwable) {
                    Log.e(Config.LOGTAG, "could not save attachment", t)
                    Toast.makeText(appLanguageContext(this@MediaViewerActivity), R.string.could_not_save_files, Toast.LENGTH_LONG).show()
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    override fun openWith(key: String) {
        val entry = entries[key] ?: return
        // the stored file's own type: one guessed from the sender's file name may be wrong, and the
        // other app is the way out when it was
        ViewUtil.viewExternally(this, entry.file, key, ViewUtil.nullToWildcard(MimeUtils.getMimeType(entry.file)))
    }

    override suspend fun info(key: String): ViewerInfo? {
        val entry = entries[key] ?: return null
        val all = if (allChats) chats.await() else null
        // after the wait: the service may bind while the header waits
        val service = xmppConnectionService
        val chat = if (all == null) conversation else all[key]?.let { service?.findConversationByUuid(it) }
        return withContext(Dispatchers.IO) {
            val message =
                if (chat == null) null
                else chat.findMessageWithUuid(key) ?: runCatching { service?.databaseBackend?.getMessageWithUuid(chat, key) }.getOrNull()
            if (message != null) {
                val sender = UIHelper.getMessageDisplayName(message)
                val date = dateTime(message.timeSent)
                // all chats: name the chat unless the sender already does (a 1:1 chat's peer)
                val name = chat?.name?.toString()
                ViewerInfo(sender, if (all != null && name != null && name != sender) "$name · $date" else date)
            } else {
                ViewerInfo(entry.file.name, if (entry.file.exists()) dateTime(entry.file.lastModified()) else "")
            }
        }
    }

    override suspend fun image(key: String, maxPx: Int): ViewerImage? {
        val entry = entries[key] ?: return null
        return withContext(mediaDecodeDispatcher) {
            currentCoroutineContext().ensureActive()
            ViewerImages.decode(entry.file, entry.mime, maxPx)
        }
    }

    // the chat and the media browser keep thumbnails under the message uuid
    override fun preview(key: String): Bitmap? = if (bound) xmppConnectionService?.bitmapCache?.get(key) else null

    override fun videoFile(key: String): java.io.File? = entries[key]?.file

    private fun dateTime(time: Long) =
        DateUtils.formatDateTime(this, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR)

    companion object {
        private const val EXTRA_FILE = "file"
        private const val EXTRA_UUID = "uuid"
        private const val EXTRA_MIME = "mime"
        private const val EXTRA_ACCOUNT = "account"
        private const val EXTRA_JID = "jid"
        private const val EXTRA_ALL_CHATS = "all_chats"

        private fun isVideo(mime: String?) = mime?.startsWith("video/") == true

        /** Photos and videos open here; SVG and everything else go to another app. */
        @JvmStatic
        fun canShow(mime: String?): Boolean =
            mime != null && ((mime.startsWith("image/") && !mime.startsWith("image/svg")) || isVideo(mime))

        /**
         * @param account with [jid], the chat whose media to swipe through; without them the chat
         *   is found by the message [uuid] among the loaded ones; [allChats] swipes through the media of
         *   every chat instead.
         */
        @JvmStatic
        @JvmOverloads
        fun intent(
            context: Context,
            file: File,
            uuid: String,
            mime: String?,
            account: String? = null,
            jid: String? = null,
            allChats: Boolean = false,
        ): Intent =
            Intent(context, MediaViewerActivity::class.java)
                .putExtra(EXTRA_FILE, file.absolutePath)
                .putExtra(EXTRA_UUID, uuid)
                .putExtra(EXTRA_MIME, mime)
                .putExtra(EXTRA_ACCOUNT, account)
                .putExtra(EXTRA_JID, jid)
                .putExtra(EXTRA_ALL_CHATS, allChats)
    }
}

/** Returns null when the viewer should keep its initial single page. */
internal fun viewerPages(start: String, all: List<Attachment>): Pair<List<Attachment>, Int>? {
    val media = all.filter { MediaViewerActivity.canShow(it.mime) && it.uri.scheme == "file" }.reversed()
    val index = media.indexOfFirst { it.uuid.toString() == start }
    return if (index < 0 || media.size < 2) null else media to index
}
