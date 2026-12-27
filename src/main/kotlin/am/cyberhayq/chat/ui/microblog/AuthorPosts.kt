package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogFeedCache
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xmpp.manager.BlockingManager
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

/** One author's posts under one reader account, newest first, older ones on request; kept in memory only. Main thread. */
internal class AuthorPosts : ViewModel() {
    lateinit var key: BlogContact
        private set
    private var service by mutableStateOf<XmppConnectionService?>(null)
    val bound get() = service != null
    val cache get() = service?.blogFeedCache
    private var posts by mutableStateOf(emptyList<ContactsFeed.Post>())
    private var active by mutableIntStateOf(0)
    val loading get() = active > 0
    var failed by mutableStateOf(false)
        private set
    /** Whether the reader account is enabled and the author not blocked; otherwise nothing is shown or requested. */
    var allowed by mutableStateOf(false)
        private set
    var denied by mutableStateOf(false)
        private set
    /** A reply has been shown, not only the stored copy. */
    var loaded by mutableStateOf(false)
        private set
    /** The read of [BlogFeedCache.MAX_HISTORY] was full: what is older is not offered. */
    var limited by mutableStateOf(false)
        private set
    private var end by mutableStateOf(false)
    val hasOlder get() = loaded && !end && !limited

    /** How many of the newest items the reply shown was asked for, and how many the latest request asks for. */
    private var limit = BlogFeedCache.PAGE_SIZE
    private var asked = BlogFeedCache.PAGE_SIZE
    /** The [BlogFeedCache.token] of the reply shown, and one from just before the latest request: a reply sent earlier is older. */
    private var shown = Int.MIN_VALUE
    private var requested = Int.MIN_VALUE
    /** The latest request for more than the newest page; an earlier one is cancelled, so its reply is not shown. */
    private var request: Job? = null
    /** A newest page that came while more is shown: shown itself only if the read of as much again fails. */
    private var fresh: BlogFeedCache.Read.Items? = null
    private var leftAt: Long? = null

    /** On each change of the accounts or the blocklist. */
    fun bind(service: XmppConnectionService, key: BlogContact) {
        this.key = key
        this.service = service
        service.blogFeedCache.lists += this
        allowed = allows(service, key.reader, key.publisher)
        if (!allowed) reset()
    }

    /** Reads snapshot state. */
    fun cards(): List<ContactsFeed.Card> {
        val service = service?.takeIf { allowed } ?: return emptyList()
        val account = service.accounts.firstOrNull { it.uuid == key.reader } ?: return emptyList()
        val reader = ContactsFeedInput.Reader(key.reader, account.jid.asBareJid().toString(), listOf(key.publisher), account.xmppConnection)
        val cache = service.blogFeedCache
        return posts.filterNot { cache.hidesItem(key.reader, key.publisher.toString(), it.link.id) }
            .map { ContactsFeed.Card(it, listOf(reader), cache.unread(key.reader, key.publisher, it.link.id)) }
    }

    /** While the list is on screen: loads it, and starts again after an absence longer than a page's lifetime. */
    suspend fun show() {
        try {
            leftAt?.let { if (SystemClock.elapsedRealtime() - it > BlogFeedCache.LIFETIME) reset() }
            if (!loaded) refresh()
            awaitCancellation()
        } finally {
            leftAt = SystemClock.elapsedRealtime()
        }
    }

    /** Reads the newest page, after the stored copy when the list is empty. */
    suspend fun refresh() = loading {
        val cache = service?.blogFeedCache ?: return@loading
        if (posts.isEmpty() && !loaded) restore(cache)
        val connection = connection()
        // Set only on a failure: the page may have started a read of more that failed already.
        if (connection == null || !cache.read(key.reader, key.publisher, connection) || !loaded) failed = true
    }

    fun loadNewest() {
        viewModelScope.launch { refresh() }
    }

    fun loadOlder() {
        if (loading || !hasOlder) return
        load(limit + BlogFeedCache.PAGE_SIZE)
    }

    private fun load(count: Int) {
        request?.cancel()
        // Until it is sent every page is older than its reply; then its own token, also for a retry.
        requested = Int.MAX_VALUE
        asked = count
        request = viewModelScope.launch {
            loading {
                val read = connection()?.let { service?.blogFeedCache?.older(key.reader, key.publisher, it, count) { requested = it } }
                if (read == null) {
                    // The older posts may be out of date: they go, rather than stay beside a newer page.
                    fresh?.let { show(it, BlogFeedCache.PAGE_SIZE) }
                    asked = limit
                    failed = true
                    return@loading
                }
                // It has come through [apply], unless the account was closed meanwhile.
                // Posts the newest page did not have are counted and alerted by its next read, which this never starts.
                if (!read.denied) show(read, count)
            }
        }
    }

    private suspend fun loading(block: suspend () -> Unit) {
        active++
        failed = false
        try {
            block()
        } finally {
            // Counted, so a cancelled load that finishes late does not end its successor's loading state.
            active--
        }
    }

    private fun connection(): XmppConnection? {
        val service = service ?: return null
        return service.accounts.firstOrNull { it.uuid == key.reader }?.xmppConnection
            ?.takeIf { allows(service, key.reader, key.publisher, it) }
    }

    private suspend fun restore(cache: BlogFeedCache) {
        val rows = cache.fresh(key.reader, System.currentTimeMillis(), key.publisher.toString())
        // The account, or the list, can change while this waits for the database thread.
        if (rows.isNullOrEmpty() || !allowed || loaded || posts.isNotEmpty()) return
        if (SystemClock.elapsedRealtime() - rows.minOf { it.validatedElapsed } !in 0 until BlogFeedCache.LIFETIME) return
        posts = newestFirst(rows.map {
            val sortAt = Instant.ofEpochMilli(it.sortAt)
            cache.sortKeys[Triple(key.reader, it.publisher, it.itemId)] = sortAt
            ContactsFeed.Post(PostLink.Item(key.publisher, it.itemId), PostResult.Content(it.title, it.body, it.edited, it.revision, it.rich, BlogMarkdown.Format.of(it.format)), sortAt, it.atomId)
        })
    }

    private fun reset() {
        request?.cancel()
        fresh = null
        posts = emptyList()
        shown = Int.MIN_VALUE
        limit = BlogFeedCache.PAGE_SIZE
        asked = BlogFeedCache.PAGE_SIZE
        loaded = false
        denied = false
        limited = false
        end = false
        failed = false
    }

    /** The newest page, read for this list, a feed, an event or a reconnect, or a denial. A list that shows or asks for more reads as much again. */
    fun apply(read: BlogFeedCache.Read) {
        // Closed meanwhile, before the account or blocklist change reached [bind].
        if (!allowed || !allows(service ?: return, key.reader, key.publisher)) return
        when (read) {
            is BlogFeedCache.Read.Items -> if (read.denied) {
                reset()
                loaded = true
                denied = !read.missing
                end = true
            } else if (read.order >= shown) {
                // A request sent after this page goes on: its reply is the newer one.
                val overtaken = request?.isActive == true && read.order < requested
                // Fewer than asked for, and none cut off by the budget: there are no older posts to read.
                val whole = read.count < BlogFeedCache.PAGE_SIZE && read.dropped.isEmpty()
                if (whole && !overtaken) {
                    request?.cancel()
                    asked = BlogFeedCache.PAGE_SIZE
                }
                if (whole || limit == BlogFeedCache.PAGE_SIZE) show(read, BlogFeedCache.PAGE_SIZE) else fresh = read
                if (asked > BlogFeedCache.PAGE_SIZE && !overtaken) load(asked)
            }
            BlogFeedCache.Read.Unsupported -> if (!loaded) {
                loaded = true
                end = true
            }
            BlogFeedCache.Read.Skipped, is BlogFeedCache.Read.Removed -> Unit
        }
    }

    /** The reply to a read of the newest [asked] items, as it is. */
    private fun show(read: BlogFeedCache.Read.Items, asked: Int) {
        posts = newestFirst(read.posts)
        shown = read.order
        fresh = null
        limit = asked
        end = read.count < asked && read.dropped.isEmpty()
        limited = asked >= BlogFeedCache.MAX_HISTORY && !end
        loaded = true
        denied = false
        // Also after a failed load, when an event or a reconnect brings the page.
        failed = false
    }

    private fun newestFirst(posts: List<ContactsFeed.Post>) =
        posts.sortedWith(compareByDescending<ContactsFeed.Post> { it.published }.thenBy { it.link.id })

    override fun onCleared() {
        service?.blogFeedCache?.lists?.remove(this)
    }

    companion object {
        /**
         * Live check on the main thread: the account [reader] is enabled and has not blocked [publisher], followed or
         * not, and, when [connection] is given, is still online on it.
         */
        fun allows(service: XmppConnectionService, reader: String, publisher: Jid, connection: XmppConnection? = null): Boolean {
            val account = service.accounts.firstOrNull { it.uuid == reader }?.takeIf { it.isConnectionEnabled } ?: return false
            val live = account.xmppConnection
            if (connection != null && (live !== connection || !account.isOnlineAndConnected)) return false
            return !service.blogFeedCache.blockPending(account, publisher) &&
                live?.getManager(BlockingManager::class.java)?.isBlocked(publisher) != true
        }
    }
}
