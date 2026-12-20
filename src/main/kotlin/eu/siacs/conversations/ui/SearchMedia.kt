package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.media.allChatsAttachments
import am.cyberhayq.chat.ui.media.announcedNames
import android.content.Context
import android.graphics.Bitmap
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.ui.util.ViewUtil
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tatrak: the files behind the Media, Files and Audio tabs of the chat list's search, of the account the app is filtered to. */
internal class SearchMedia(private val scope: CoroutineScope) {
    val state = MutableStateFlow(MediaState(allChats = true))
    private var attachments: Map<String, Attachment> = emptyMap()
    private var account: String? = null
    private var loading: Job? = null

    /** Main thread: drops the files and the load of the account shown so far, as the switcher chooses [selected]. */
    fun reset(selected: String?) {
        loading?.cancel()
        account = selected
        attachments = emptyMap()
        state.value = MediaState(allChats = true, account = selected)
    }

    /** Main thread: the service's chat list is not safe to walk elsewhere. */
    fun load(context: Context, service: XmppConnectionService) {
        val selected = AccountFilter.selected(service)?.uuid
        if (selected != account) reset(selected)
        val names = service.conversations.associate { it.uuid to it.name.toString() }
        loading?.cancel()
        loading =
            scope.launch {
                val (byKey, items) =
                    withContext(Dispatchers.IO) {
                        val files = allChatsAttachments(service, selected)
                        val indexed = HashMap<String, Attachment>(files.size)
                        indexed to buildList(files.size) {
                            // Bound both the SQLite bind count and the temporary name map.
                            for (batch in files.asSequence().chunked(500)) {
                                ensureActive()
                                val announced = announcedNames(service, batch)
                                val lookup = { file: File -> announced[file.absolutePath] }
                                for (file in batch) {
                                    ensureActive()
                                    val item = mediaItem(context, file.attachment, names[file.chat], named = true, announcedName = lookup)
                                    indexed[item.key] = file.attachment
                                    add(item)
                                }
                            }
                        }
                    }
                attachments = byKey
                state.value = MediaState(items, loaded = true, allChats = true, account = selected)
            }
    }

    /** The viewer swipes through the same files. */
    fun open(context: Context, key: String) {
        ViewUtil.view(context, attachments[key] ?: return, account, null, true)
    }

    /** The file behind a shown [key], for the Media tab's share, save and delete. */
    fun attachment(key: String): Attachment? = attachments[key]

    suspend fun thumbnail(service: XmppConnectionService, key: String, sizePx: Int): Bitmap? =
        attachments[key]?.let { mediaThumbnail(service, it, sizePx) }
}
