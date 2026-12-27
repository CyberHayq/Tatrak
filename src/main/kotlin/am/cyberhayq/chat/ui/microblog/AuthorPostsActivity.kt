package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.siacs.conversations.R
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.XmppActivity
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.OnUpdateBlocklist

/** All posts by one author, read under one account. */
class AuthorPostsActivity : XmppActivity(), XmppConnectionService.OnAccountUpdate, OnUpdateBlocklist {
    private val list by lazy { ViewModelProvider(this)[AuthorPosts::class.java] }
    private var key: BlogContact? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val publisher = intent.getStringExtra(PUBLISHER)
        val account = intent.getStringExtra(READER)
        if (!Blogs.enabled || publisher == null || account == null) {
            finish()
            return
        }
        key = BlogContact(account, Jid.of(publisher))
        enableEdgeToEdge()
        setContent { TatrakTheme { AuthorPostsScreen(list, ::finish) } }
    }

    override fun onBackendConnected() = refreshUiReal()

    override fun onAccountUpdate() = refreshUi()

    override fun OnUpdateBlocklist(status: OnUpdateBlocklist.Status) = refreshUi()

    override fun refreshUiReal() {
        list.bind(xmppConnectionService ?: return, key ?: return)
    }

    companion object {
        private const val PUBLISHER = "tatrak_author_publisher"
        private const val READER = "tatrak_author_account_uuid"

        internal fun intent(context: Context, publisher: Jid, account: String?): Intent =
            Intent(context, AuthorPostsActivity::class.java)
                .putExtra(PUBLISHER, publisher.toString())
                .putExtra(READER, account)
    }
}

@Composable
private fun AuthorPostsScreen(list: AuthorPosts, onBack: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(list, list.allowed, lifecycle) {
        if (list.allowed) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { list.show() }
    }
    TatrakScaffold(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        topBar = { TatrakTopBar(stringResource(R.string.tatrak_blog_author_posts), onBack = onBack) },
    ) { top ->
        val empty = list.cards().isEmpty()
        BlogCards(
            cards = list::cards, cache = list.cache, input = list, selected = null, top = top,
            header = {
                if (list.allowed) item {
                    TextButton(enabled = !list.loading, onClick = list::loadNewest) { Text(stringResource(R.string.tatrak_blog_refresh_feed)) }
                }
                if (empty || list.failed) item {
                    Note(
                        when {
                            !list.bound -> R.string.please_wait
                            !list.allowed -> R.string.tatrak_blog_author_closed
                            list.failed -> R.string.tatrak_blog_feed_retry
                            list.loading || !list.loaded -> R.string.please_wait
                            list.denied -> R.string.tatrak_blog_author_denied
                            else -> R.string.tatrak_blog_author_empty
                        },
                    )
                }
            },
            footer = {
                if (list.hasOlder) item {
                    TextButton(enabled = !list.loading, onClick = list::loadOlder) { Text(stringResource(R.string.tatrak_blog_author_older)) }
                }
                if (list.limited) item { Note(R.string.tatrak_blog_author_limit) }
            },
        )
    }
}

@Composable
private fun Note(@StringRes text: Int) = Text(stringResource(text), Modifier.padding(16.dp))
