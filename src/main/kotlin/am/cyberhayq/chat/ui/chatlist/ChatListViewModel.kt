package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.settings.appLanguageContext
import am.cyberhayq.chat.ui.state.SnapshotSource
import android.app.Application
import androidx.annotation.MainThread
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import eu.siacs.conversations.R
import eu.siacs.conversations.services.XmppConnectionService
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

class ChatListViewModel(application: Application) : AndroidViewModel(application) {

    private val avatarSize =
        application.resources.getDimensionPixelSize(R.dimen.tatrak_chat_list_avatar)

    private val thumbnailSize =
        (PREVIEW_THUMBNAIL_DP * application.resources.displayMetrics.density).roundToInt()

    private lateinit var lastService: XmppConnectionService

    private val source =
        SnapshotSource(viewModelScope, ChatListState()) { service, publish ->
            val job = currentCoroutineContext().job
            suspend fun publishIfCurrent(candidate: ChatListState) =
                withContext(Dispatchers.Main.immediate) {
                    // Order the final check with UI account switches and retry only on the latest binding.
                    val current = service === lastService && candidate.selectedAccount == AccountFilter.selected(service)?.uuid
                    job.ensureActive()
                    if (current) publish(candidate) else invalidate(lastService)
                    current
                }

            // cached avatars and thumbnails only first, so the list shows up without waiting for
            // the disk; those not cached yet keep the previous snapshot's bitmap
            val previous = state.value
            // this model outlives the recreation after a language choice
            val context = appLanguageContext(application)
            job.ensureActive()
            val fast = ChatListSnapshot.build(context, service, avatarSize, true, thumbnailSize = thumbnailSize, previousConnections = state.value.connections)
            if (!publishIfCurrent(fast.keepAvatars(previous))) return@SnapshotSource
            if (fast.missingBitmaps() || fast.activity.any { it.avatarPending }) {
                // the rows on screen first, then the rest
                job.ensureActive()
                val top = ChatListSnapshot.build(context, service, avatarSize, false, TOP_ROWS, thumbnailSize, state.value.connections)
                if (!publishIfCurrent(top.keepAvatars(previous))) return@SnapshotSource
                if (top.missingBitmaps()) {
                    job.ensureActive()
                    val full = ChatListSnapshot.build(context, service, avatarSize, false, thumbnailSize = thumbnailSize, previousConnections = state.value.connections)
                    publishIfCurrent(full)
                }
            }
        }

    val state: StateFlow<ChatListState> get() = source.state

    @MainThread
    fun invalidate(service: XmppConnectionService) {
        lastService = service
        source.invalidate(service)
    }

    private fun ChatListState.missingBitmaps() =
        (chats + archived).any { it.avatar == null || (it.previewMediaKey != null && it.previewThumbnail == null) } ||
            account?.avatar == null ||
            accounts.any { it.avatar == null }

    private companion object {
        const val TOP_ROWS = 20
    }
}
