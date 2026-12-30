package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogAlerts
import am.cyberhayq.chat.microblog.BlogDrafts
import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.microblog.BlogOperations
import am.cyberhayq.chat.ui.chatlist.LocalTabSwitching
import am.cyberhayq.chat.ui.chatlist.SwipeGate
import am.cyberhayq.chat.ui.chatlist.trackTouch
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.changeProgress
import am.cyberhayq.chat.ui.common.listBottom
import am.cyberhayq.chat.ui.common.listPadding
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import am.cyberhayq.chat.ui.theme.rememberStringPreference
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ListItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.siacs.conversations.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest

internal enum class BlogFeed(@StringRes val label: Int, @StringRes val empty: Int, @StringRes val more: Int) {
    SUBSCRIPTIONS(R.string.tatrak_blog_subscriptions, R.string.tatrak_blog_subscriptions_empty, R.string.tatrak_blog_more_authors),
    CONTACTS(R.string.contacts, R.string.tatrak_blog_contacts_empty, R.string.tatrak_blog_more_contacts),
    MY_BLOG(R.string.tatrak_blog_my_blog, R.string.tatrak_blog_my_blog_empty, R.string.tatrak_blog_more_authors),
}

/** When a feed card counts as read, picked in the Interface settings; read by key as `SwipeMethod`. */
internal enum class BlogReadMode(val key: String) {
    FEED("feed"),
    READING("reading"),
    POST("post");

    companion object {
        const val KEY = "tatrak_blog_read_mode"

        fun of(key: String?): BlogReadMode = entries.firstOrNull { it.key == key } ?: READING

        @Composable fun remember(): BlogReadMode = of(rememberStringPreference(KEY))
    }
}

/** How an unread card is marked: a dot by the author line, or a bold first line. */
internal enum class BlogUnreadStyle(val key: String) {
    DOT("dot"),
    BOLD("bold");

    companion object {
        const val KEY = "tatrak_blog_unread_style"

        fun of(key: String?): BlogUnreadStyle = entries.firstOrNull { it.key == key } ?: DOT

        @Composable fun remember(): BlogUnreadStyle = of(rememberStringPreference(KEY))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlogsScreen(
    onBack: () -> Unit,
    dock: (@Composable (BarBackdrop?) -> Unit)? = null,
    contacts: ContactsFeedInput = ContactsFeedInput(),
) {
    val pager = rememberPagerState { BlogFeed.entries.size }
    val strip = rememberScrollState()
    val onStrip = remember { booleanArrayOf(false) }
    // as Calls: the main tabs' swipe only past the first and the last section, and not while the strip can scroll under the finger
    SwipeGate { forward ->
        !(if (forward) pager.canScrollForward else pager.canScrollBackward) &&
            !(onStrip[0] && if (forward) strip.canScrollForward else strip.canScrollBackward)
    }
    val scope = rememberCoroutineScope()
    val tabSwitching = LocalTabSwitching.current
    // Under a pixel's rounding a section still counts as in place.
    val between = remember(pager) { { abs(pager.currentPageOffsetFraction) > 0.01f } }
    // The sections' own swipe hides the cards from the read timers too.
    val moving = remember(pager, tabSwitching) { { tabSwitching() || between() } }
    // The section the pager rests on; its settledPage also names one that a swipe flung back only passes.
    var open by remember { mutableIntStateOf(pager.currentPage) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage.takeUnless { pager.isScrollInProgress || between() } }.collect { if (it != null) open = it }
    }
    // A restart in the middle of a swipe restores its offset, but nothing that would finish it.
    LaunchedEffect(pager) { if (pager.currentPageOffsetFraction != 0f) pager.scrollToPage(pager.currentPage) }
    // One feed per view: each holds a bounded number of pages, which another view's must not push out.
    val feeds = remember { BlogFeed.entries.associateWith { ContactsFeed() } }
    // On every draw, so an unfollow hides the author's cards at once.
    val inputs = BlogFeed.entries.associateWith { contacts.view(it) }
    // The last follows load failed: Subscriptions offers a retry instead of waiting.
    var followsFailed by remember { mutableStateOf(false) }
    val loadFollows: suspend () -> Unit = { contacts.cache?.let { followsFailed = !it.followsReady() } }
    // Also on each new input, so a failed load is tried again.
    LaunchedEffect(contacts) { loadFollows() }
    LifecycleResumeEffect(Unit) {
        BlogAlerts.openPages++
        onPauseOrDispose { BlogAlerts.openPages-- }
    }
    BlogFeed.entries.forEach { view -> LaunchedEffect(inputs.getValue(view)) { feeds.getValue(view).prune(inputs.getValue(view)) } }
    val colors = MaterialTheme.colorScheme
    val floating = LocalFloatingBars.current
    val tabColor = if (floating || LocalGlassBars.current) Color.Transparent else colors.surface
    TatrakScaffold(
        modifier = Modifier.fillMaxSize().background(colors.surface),
        topBar = {
            TatrakTopBar(stringResource(R.string.tatrak_blogs), onBack = if (dock == null) onBack else null)
        },
        tabs = {
            // scrollable: "Subscriptions" does not fit a third of a narrow screen
            PrimaryScrollableTabRow(
                selectedTabIndex = pager.currentPage,
                modifier = Modifier.trackTouch(onStrip),
                scrollState = strip,
                containerColor = tabColor,
                edgePadding = 0.dp,
                // no line across the floating pill
                divider = { if (!floating) HorizontalDivider() },
            ) {
                BlogFeed.entries.forEach { option ->
                    Tab(
                        selected = option.ordinal == pager.currentPage,
                        onClick = { scope.launch { pager.animateScrollToPage(option.ordinal) } },
                        text = { Text(stringResource(option.label), maxLines = 1) },
                        selectedContentColor = colors.primary,
                        unselectedContentColor = colors.onSurfaceVariant,
                    )
                }
            }
        },
        bottomBar = dock,
    ) { top ->
        HorizontalPager(state = pager, beyondViewportPageCount = 0) { page ->
            val feed = BlogFeed.entries[page]
            val unloaded = feed == BlogFeed.SUBSCRIPTIONS && contacts.cache?.followsLoaded == false
            // A section a swipe only shows beside the open one loads nothing and marks nothing read until the swipe has come to rest on it.
            val lifecycle = rememberLifecycleOwner(if (page == open) Lifecycle.State.RESUMED else Lifecycle.State.STARTED)
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycle, LocalTabSwitching provides moving) {
                // The pager keeps a neighbour composed off screen, and TalkBack would read it there (as in MainTabs).
                val visible by remember(pager, page) { derivedStateOf { abs(pager.getOffsetDistanceInPages(page)) < 1f } }
                Box(if (visible) Modifier else Modifier.clearAndSetSemantics {}) {
                    FeedPage(
                        feed, feeds.getValue(feed), inputs.getValue(feed), top,
                        waiting = unloaded && !followsFailed, retry = unloaded && followsFailed,
                        loadFollows = if (feed == BlogFeed.SUBSCRIPTIONS) loadFollows else null,
                    )
                }
            }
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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var batch by remember(input.selected) { mutableIntStateOf(0) }
    // Per account: a refresh left unfinished must not force reads for the next account.
    var reload by remember(input.selected) { mutableIntStateOf(0) }
    var consumedReload by remember(input.selected) { mutableIntStateOf(0) }
    var ready by remember(input) { mutableStateOf(false) }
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
    val operations = input.cache?.operations?.takeIf { view == BlogFeed.MY_BLOG }
    var choosingAuthor by remember(input.selected) { mutableStateOf(false) }
    val context = LocalContext.current
    fun compose(account: String, slot: String = BlogDrafts.NEW) = context.startActivity(ComposeActivity.slotIntent(context, account, slot))
    if (operations != null) LaunchedEffect(operations, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { if (operations.load()) operations.checkAll(null) }
    }
    BlogCards(
        cards = { feed.cards(input) }, cache = input.cache, input = input, selected = input.selected, top = top,
        header = {
            if (operations != null) {
                item {
                    TextButton(onClick = {
                        input.visibleReaders.singleOrNull()?.let { compose(it.id) } ?: run { choosingAuthor = true }
                    }) { Text(stringResource(R.string.tatrak_blog_compose)) }
                }
                items(operations.drafts(input.selected).mapNotNull { row -> row.status()?.let { row to it } }) { (row, status) ->
                    ListItem(
                        headlineContent = {
                            val text = row.title.ifBlank { if (row.markup == BlogDrafts.MARKDOWN) BlogMarkdown.visibleText(row.body) else row.body }
                            Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = { Text(stringResource(status)) },
                        modifier = Modifier.clickable { compose(row.account, row.slot) },
                    )
                }
            }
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
        },
        footer = {
            if (input.visibleReaders.any { it.authors.size > limit }) item {
                TextButton(enabled = !feed.loading, onClick = { batch++ }) {
                    Text(stringResource(view.more))
                }
            }
        },
    )
    if (choosingAuthor) ReaderPicker(input.visibleReaders, onDismiss = { choosingAuthor = false }) {
        choosingAuthor = false
        compose(it.id)
    }
}

/** What My blog says of a stored draft; null for one with nothing to tell: a new post's text, or a request on its way. */
@StringRes
private fun BlogDrafts.Draft.status(): Int? = when {
    opState == BlogOperations.SENDING -> null
    opState == BlogOperations.UNRESOLVED -> R.string.tatrak_blog_unresolved
    base != null -> R.string.tatrak_blog_unsent
    opState == BlogOperations.CONFLICT -> R.string.tatrak_blog_changed_elsewhere
    slot != BlogDrafts.NEW -> R.string.tatrak_blog_unsent_post
    else -> null
}

/**
 * The cards of a feed or of an author's list, between [header] and [footer]: marks them read, and opens a post under
 * its reader, asking which when it has more than one. [input] restarts the read timers, [selected] closes that question.
 */
@Composable
internal fun BlogCards(
    cards: () -> List<ContactsFeed.Card>,
    cache: BlogFeedCache?,
    input: Any,
    selected: String?,
    top: Dp,
    header: LazyListScope.() -> Unit,
    footer: LazyListScope.() -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var picking by remember(selected) { mutableStateOf<PostLink.Item?>(null) }
    // For the taps, which look the card up again.
    val latestCards by rememberUpdatedState(cards)
    val shownCards = cards()
    val list = rememberLazyListState()
    val mode = BlogReadMode.remember()
    val style = BlogUnreadStyle.remember()
    val unreadByKey by rememberUpdatedState(shownCards.filter { it.unread }.associateBy(::cardKey))
    val markRead: (ContactsFeed.Card) -> Unit = { card ->
        cache?.markRead(card.readers.map { it.id }, card.post.link.publisher, card.post.link.id)
    }
    val link = picking
    val choices = shownCards.firstOrNull { it.post.link == link }?.readers.orEmpty()
    // One condition for the dialog and for marking: a picker whose post lost its last reader is closed.
    val pickerOpen by rememberUpdatedState(link != null && choices.isNotEmpty())
    LaunchedEffect(link, pickerOpen) { if (link != null && !pickerOpen) picking = null }
    val switching = LocalTabSwitching.current
    // A new input (the account filter), mode or view restarts this, and so every card's timer; so does leaving RESUMED.
    LaunchedEffect(input, lifecycle, mode) {
        if (mode == BlogReadMode.POST) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (mode == BlogReadMode.FEED) {
                // Every loaded card, those below the fold too, and each one that arrives while the view is resumed.
                snapshotFlow { if (!pickerOpen) unreadByKey.values.toList() else emptyList() }.collect { it.forEach(markRead) }
                return@repeatOnLifecycle
            }
            // A tab swipe that moves the page aside hides every card; one cancelled back starts the timers from zero.
            fun shown(): Set<String> {
                if (pickerOpen || switching()) return emptySet()
                val info = list.layoutInfo
                // The items' offsets start under the top bar; the dock's padding ends the visible part.
                val end = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding
                return info.visibleItemsInfo.filter {
                    it.key in unreadByKey && (minOf(it.offset + it.size, end) - maxOf(it.offset, 0)) * 5 >= it.size * 4
                }.mapTo(HashSet()) { it.key as String }
            }
            coroutineScope {
                val timers = HashMap<String, Job>()
                snapshotFlow { shown() }.collect { visible ->
                    timers.keys.filter { it !in visible }.forEach { timers.remove(it)?.cancel() }
                    for (key in visible) if (key !in timers) timers[key] = launch {
                        delay(READ_AFTER_MS)
                        if (key in shown()) unreadByKey[key]?.let(markRead)
                    }
                }
            }
        }
    }
    // the page is no Surface, so its plain text would be black in the dark theme
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        LazyColumn(Modifier.fillMaxSize().listBottom(), state = list, contentPadding = listPadding(top)) {
            header()
            items(shownCards, key = ::cardKey) { card ->
                val text = card.post.text
                val unread = card.unread
                val unreadLabel = stringResource(R.string.tatrak_blog_unread)
                val account = card.readers.singleOrNull()?.id
                ListItem(
                    headlineContent = {
                        if (text.title != null) Text(
                            text.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (unread && style == BlogUnreadStyle.BOLD) FontWeight.Bold else null,
                        ) else PostPreview(text, account, if (unread && style == BlogUnreadStyle.BOLD) FontWeight.Bold else null)
                    },
                    overlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val dot = changeProgress(unread && style == BlogUnreadStyle.DOT, 200)
                            Box(
                                Modifier.layout { measurable, constraints ->
                                    val placeable = measurable.measure(constraints)
                                    layout((placeable.width * dot()).roundToInt(), placeable.height) { placeable.placeRelative(0, 0) }
                                }
                                    .graphicsLayer { alpha = dot() }
                                    .padding(end = 6.dp)
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                            Text(card.post.link.publisher.toString(), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (text.edited) Text(stringResource(R.string.tatrak_blog_edited), Modifier.padding(start = 6.dp))
                        }
                    },
                    supportingContent = if (text.title != null && text.body != null) {
                        { PostPreview(text, account) }
                    } else null,
                    trailingContent = cache?.operations?.owner(card.post.link.publisher)?.let { owner ->
                        { OwnPostMenu(cache.operations, owner.uuid, card.post.link.id, text) }
                    },
                    // The label in both styles: the bold line alone tells a screen reader nothing.
                    modifier = (if (unread) Modifier.semantics { contentDescription = unreadLabel } else Modifier).clickable {
                        val latest = latestCards().firstOrNull { it.post.link == card.post.link }
                        val reader = latest?.readers?.singleOrNull()
                        if (reader != null) {
                            markRead(latest)
                            PostActivity.open(context, card.post.link, reader.id)
                        } else if (latest != null) picking = card.post.link
                    },
                )
            }
            footer()
        }
    }
    if (link != null && pickerOpen) ReaderPicker(choices, onDismiss = { picking = null }) { reader ->
        picking = null
        val card = latestCards().firstOrNull { card -> card.post.link == link && card.readers.any { it.id == reader.id } }
        if (card != null) {
            // For every account the card shows, not only the one that opens it.
            markRead(card)
            PostActivity.open(context, link, reader.id)
        }
    }
}

@Composable
private fun ReaderPicker(choices: List<ContactsFeedInput.Reader>, onDismiss: () -> Unit, onPick: (ContactsFeedInput.Reader) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.tatrak_blog_choose_reader)) },
    text = {
        LazyColumn(Modifier.heightIn(max = 280.dp)) {
            items(choices, key = { it.id }) { reader -> TextButton(onClick = { onPick(reader) }) { Text(reader.address) } }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

/** The feed's item key of [card]: the publisher's length keeps two publishers' keys apart. */
private fun cardKey(card: ContactsFeed.Card): String {
    val publisher = card.post.link.publisher.toString()
    return "${publisher.length}:$publisher${card.post.link.id}"
}

/** How long a card stays 80% visible before it counts as read, in the While reading mode. */
private const val READ_AFTER_MS = 2_000L
