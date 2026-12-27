package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogDrafts
import am.cyberhayq.chat.microblog.BlogOperations.Phase
import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModelProvider
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.XmppActivity

/** Writes a new post of one account, or edits one: what belongs in the draft's [SLOT]. */
class ComposeActivity : XmppActivity(), XmppConnectionService.OnAccountUpdate {
    private val model by lazy { ViewModelProvider(this)[ComposeViewModel::class.java] }
    private val slot get() = intent.getStringExtra(ACCOUNT) to (model.slot ?: intent.getStringExtra(SLOT) ?: BlogDrafts.NEW)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Blogs.enabled) return finish()
        savedInstanceState?.getString(SLOT)?.let { intent.putExtra(SLOT, it) }
        // Two composers on one draft would overwrite each other's text.
        val first = open.firstOrNull { it.slot == slot && !it.isFinishing && !it.isDestroyed }
        if (first != null || slot.first == null) {
            first?.let { getSystemService(ActivityManager::class.java).appTasks.firstOrNull { task -> task.taskInfo?.taskId == it.taskId }?.moveToFront() }
            finish()
            return
        }
        open += this
        enableEdgeToEdge()
        setContent {
            TatrakTheme {
                val done = model.closed || model.phase == Phase.Done
                LaunchedEffect(done) { if (done) finish() }
                ComposeScreen(model)
            }
        }
    }

    override fun onBackendConnected() = refreshUiReal()

    override fun onAccountUpdate() = refreshUi()

    override fun refreshUiReal() {
        val service = xmppConnectionService ?: return
        if (isFinishing) return
        val account = service.findAccountByUuid(slot.first) ?: return finish()
        model.bind(service.blogFeedCache.operations, account, slot.second)
    }

    override fun onPause() {
        if (this in open) model.saveNow()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // A replacement of a deleted post has left the slot of the intent.
        outState.putString(SLOT, slot.second)
    }

    override fun finish() {
        if (this in open) model.close()
        super.finish()
    }

    override fun onDestroy() {
        open -= this
        super.onDestroy()
    }

    companion object {
        private const val ACCOUNT = "tatrak_compose_account_uuid"
        private const val SLOT = "tatrak_compose_slot"
        private val open = HashSet<ComposeActivity>()

        /** For the edit of [item], or for the new post. */
        internal fun intent(context: Context, account: String, item: String? = null): Intent = slotIntent(context, account, BlogDrafts.slot(item))

        /** For a draft's [BlogDrafts.Draft.slot]. */
        internal fun slotIntent(context: Context, account: String, slot: String): Intent =
            Intent(context, ComposeActivity::class.java)
                .putExtra(ACCOUNT, account)
                .putExtra(SLOT, slot)
    }
}
