package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import androidx.preference.PreferenceManager
import de.gultsch.common.MiniUri
import eu.siacs.conversations.R
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.XmppActivity
import eu.siacs.conversations.xmpp.Jid

class PostActivity : XmppActivity(), XmppConnectionService.OnAccountUpdate {
    private val viewModel by lazy { ViewModelProvider(this)[PostViewModel::class.java] }
    private lateinit var link: PostLink.Item

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val publisher = intent.getStringExtra(PUBLISHER)
        val item = intent.getStringExtra(ITEM)
        if (publisher == null || item == null) {
            finish()
            return
        }
        link = PostLink.Item(Jid.of(publisher), item)
        enableEdgeToEdge()
        setContent {
            TatrakTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                // Marked read only once the post is shown in the resumed activity.
                LaunchedEffect(state) { lifecycle.withResumed { viewModel.markShown(link) } }
                PostScreen(
                    publisher = link.publisher.toString(),
                    state = state,
                    onSelect = viewModel::select,
                    onOpen = { viewModel.confirm(link) },
                    onRetry = { viewModel.retry(link) },
                    onClose = ::finish,
                    // Read in composition: a follow change elsewhere redraws the control.
                    following = viewModel.following(link),
                    onFollow = { viewModel.follow(link, it) },
                    alerts = viewModel.alerts(link),
                    onAlerts = { viewModel.setAlerts(link, it) },
                    onAuthor = { state.selected?.let { startActivity(AuthorPostsActivity.intent(this, link.publisher, it.uuid)) } },
                )
            }
        }
    }

    override fun onBackendConnected() = refreshUiReal()

    override fun onAccountUpdate() = refreshUi()

    override fun refreshUiReal() {
        val service = xmppConnectionService ?: return
        if (!::link.isInitialized || isFinishing) return
        viewModel.bound(
            link,
            intent.getStringExtra(READER),
            PreferenceManager.getDefaultSharedPreferences(this).getBoolean(OPEN_AUTOMATICALLY, false),
            service.accounts,
            service.blogFeedCache,
            service::findAccountByUuid,
        )
    }

    override fun onDestroy() {
        if (isFinishing && ::link.isInitialized) viewModel.cancel()
        super.onDestroy()
    }

    companion object {
        private const val PUBLISHER = "tatrak_post_publisher"
        private const val ITEM = "tatrak_post_item_id"
        private const val READER = "tatrak_post_account_uuid"
        private const val OPEN_AUTOMATICALLY = "tatrak_open_microblog_links_automatically"

        @JvmStatic
        fun openFromChat(context: Context, uri: MiniUri.Xmpp, account: String?): Boolean =
            route(context, uri, account, fromChat = true)

        @JvmStatic
        fun openExternal(context: Context, uri: MiniUri.Xmpp): Boolean =
            route(context, uri, account = null, fromChat = false)

        private fun route(context: Context, uri: MiniUri.Xmpp, account: String?, fromChat: Boolean): Boolean {
            val link = PostLink.parse(uri)
            when {
                link == PostLink.Unrelated -> return false
                link == PostLink.Invalid ->
                    Toast.makeText(context, R.string.tatrak_blog_invalid_link, Toast.LENGTH_LONG).show()
                fromChat && account == null ->
                    Toast.makeText(context, R.string.tatrak_blog_source_unavailable, Toast.LENGTH_LONG).show()
                link is PostLink.Item -> open(context, link, account)
            }
            return true
        }

        internal fun open(context: Context, link: PostLink.Item, account: String?) = context.startActivity(intent(context, link, account))

        internal fun intent(context: Context, link: PostLink.Item, account: String?): Intent =
            Intent(context, PostActivity::class.java)
                .putExtra(PUBLISHER, link.publisher.toString())
                .putExtra(ITEM, link.id)
                .putExtra(READER, account)
    }
}
