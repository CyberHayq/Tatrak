package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.listBottom
import am.cyberhayq.chat.ui.common.listPadding
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ListItem
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.siacs.conversations.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal enum class BlogFeed(@StringRes val label: Int, @StringRes val empty: Int, @StringRes val more: Int) {
    SUBSCRIPTIONS(R.string.tatrak_blog_subscriptions, R.string.tatrak_blog_subscriptions_empty, R.string.tatrak_blog_more_authors),
    CONTACTS(R.string.contacts, R.string.tatrak_blog_contacts_empty, R.string.tatrak_blog_more_contacts),
    MY_BLOG(R.string.tatrak_blog_my_blog, R.string.tatrak_blog_my_blog_empty, R.string.tatrak_blog_more_authors),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlogsScreen(
    onBack: () -> Unit,
    dock: (@Composable (BarBackdrop?) -> Unit)? = null,
    contacts: ContactsFeedInput = ContactsFeedInput(),
) {
    var feed by rememberSaveable { mutableStateOf(BlogFeed.SUBSCRIPTIONS) }
    // One feed per view: each holds a bounded number of pages, which another view's must not push out.
    val feeds = remember { BlogFeed.entries.associateWith { ContactsFeed() } }
    // On every draw, so an unfollow hides the author's cards at once.
    val inputs = BlogFeed.entries.associateWith { contacts.view(it) }
    // The last follows load failed: Subscriptions offers a retry instead of waiting.
    var followsFailed by remember { mutableStateOf(false) }
    val loadFollows: suspend () -> Unit = { contacts.cache?.let { followsFailed = !it.followsReady() } }
    // Also on each new input, so a failed load is tried again.
    LaunchedEffect(contacts) { loadFollows() }
    BlogFeed.entries.forEach { view -> LaunchedEffect(inputs.getValue(view)) { feeds.getValue(view).prune(inputs.getValue(view)) } }
    val colors = MaterialTheme.colorScheme
    val tabColor = if (LocalFloatingBars.current || LocalGlassBars.current) Color.Transparent else colors.surface
    TatrakScaffold(
        modifier = Modifier.fillMaxSize().background(colors.surface),
        topBar = {
            TatrakTopBar(stringResource(R.string.tatrak_blogs), onBack = if (dock == null) onBack else null)
        },
        tabs = {
            PrimaryTabRow(selectedTabIndex = feed.ordinal, containerColor = tabColor) {
                BlogFeed.entries.forEach { option ->
                    Tab(
                        selected = feed == option,
                        onClick = { feed = option },
                        text = { Text(stringResource(option.label)) },
                    )
                }
            }
        },
        bottomBar = dock,
    ) { top ->
        key(feed) {
            val unloaded = feed == BlogFeed.SUBSCRIPTIONS && contacts.cache?.followsLoaded == false
            FeedPage(
                feed, feeds.getValue(feed), inputs.getValue(feed), top,
                waiting = unloaded && !followsFailed, retry = unloaded && followsFailed,
                loadFollows = if (feed == BlogFeed.SUBSCRIPTIONS) loadFollows else null,
            )
        }
    }
}

@Composable
private fun FeedPage(
    view: BlogFeed,
    feed: ContactsFeed,
    input: ContactsFeedInput,
    top: Dp,
    waiting: Boolean,
    retry: Boolean,
    loadFollows: (suspend () -> Unit)?,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var batch by remember(input.selected) { mutableIntStateOf(0) }
    // Per account: a refresh left unfinished must not force reads for the next account.
    var reload by remember(input.selected) { mutableIntStateOf(0) }
    var consumedReload by remember(input.selected) { mutableIntStateOf(0) }
    var ready by remember(input) { mutableStateOf(false) }
    var picking by remember(input.selected) { mutableStateOf<PostLink.Item?>(null) }
    val limit = (batch + 1) * ContactsFeed.BATCH_SIZE
    LaunchedEffect(feed, lifecycle, input, batch, reload) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // On each resume and refresh, so a failed follows load is tried again.
            loadFollows?.invoke()
            feed.prune(input)
            feed.load(input, limit, reload != consumedReload)
            consumedReload = reload
            ready = true
            while (true) {
                delay(15_000L)
                val expired = feed.prune(input)
                if (expired.isNotEmpty()) feed.load(input, limit, refresh = false, expired = expired)
            }
        }
    }
    LaunchedEffect(feed, input) {
        // Takes a page down when it expires, even while a slow read keeps the loop above waiting.
        snapshotFlow { feed.nextExpiry() }.collectLatest { at ->
            if (at != null) {
                delay((at - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                feed.expire()
            }
        }
    }
    val cards = feed.cards(input)
    LazyColumn(Modifier.fillMaxSize().listBottom(), contentPadding = listPadding(top)) {
        item {
            TextButton(
                enabled = !feed.loading,
                onClick = { batch = 0; reload++ },
            ) { Text(stringResource(R.string.tatrak_blog_refresh_feed)) }
        }
        if (cards.isEmpty() || feed.failed) item {
            Text(
                text = stringResource(
                    when {
                        feed.loading || !ready || waiting -> R.string.please_wait
                        feed.failed || retry -> R.string.tatrak_blog_feed_retry
                        else -> view.empty
                    },
                ),
                modifier = Modifier.padding(16.dp),
            )
        }
        if (feed.limited(input, limit)) item {
            Text(stringResource(R.string.tatrak_blog_feed_cache_limit), modifier = Modifier.padding(16.dp))
        }
        items(cards, key = { card ->
            val publisher = card.post.link.publisher.toString()
            "${publisher.length}:$publisher${card.post.link.id}"
        }) { card ->
            val text = card.post.text
            ListItem(
                headlineContent = {
                    Text(text.title ?: text.body.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                overlineContent = {
                    Text(card.post.link.publisher.toString(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = if (text.title != null && text.body != null) {
                    { Text(text.body, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                } else null,
                modifier = Modifier.clickable {
                    val latest = feed.cards(input).firstOrNull { it.post.link == card.post.link }
                    val reader = latest?.readers?.singleOrNull()
                    if (reader != null) PostActivity.open(context, card.post.link, reader.id)
                    else if (latest != null) picking = card.post.link
                },
            )
        }
        if (input.visibleReaders.any { it.authors.size > limit }) item {
            TextButton(enabled = !feed.loading, onClick = { batch++ }) {
                Text(stringResource(view.more))
            }
        }
    }
    val link = picking
    val choices = cards.firstOrNull { it.post.link == link }?.readers.orEmpty()
    if (link != null && choices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(stringResource(R.string.tatrak_blog_choose_reader)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(choices, key = { it.id }) { reader ->
                        TextButton(onClick = {
                            picking = null
                            if (feed.cards(input).any { card ->
                                card.post.link == link && card.readers.any { it.id == reader.id }
                            }) PostActivity.open(context, link, reader.id)
                        }) { Text(reader.address) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
