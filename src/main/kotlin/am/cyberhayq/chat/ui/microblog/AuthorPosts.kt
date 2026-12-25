package am.cyberhayq.chat.ui.microblog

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

    /** How many of the newest items the last read for this list asked for. */
    private var limit = BlogFeedCache.PAGE_SIZE
    // Counts the times the list started again: a read for older posts sent before one no longer continues it.
    private var generation = 0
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
        failed = connection == null || !cache.read(key.reader, key.publisher, connection) || !loaded
    }

    fun loadNewest() {
        viewModelScope.launch { refresh() }
    }

    fun loadOlder() {
        if (loading || !hasOlder) return
        viewModelScope.launch {
            loading {
                val asked = limit + BlogFeedCache.PAGE_SIZE
                val started = generation
                val read = connection()?.let { service?.blogFeedCache?.older(key.reader, key.publisher, it, asked) }
                if (started != generation) return@loading
                if (read == null) failed = true else apply(read, asked)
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
            ContactsFeed.Post(PostLink.Item(key.publisher, it.itemId), PostResult.Content(it.title, it.body, it.edited, it.revision), sortAt, it.atomId)
        })
    }

    private fun reset() {
        generation++
        posts = emptyList()
        limit = BlogFeedCache.PAGE_SIZE
        loaded = false
        denied = false
        limited = false
        end = false
        failed = false
    }

    /** The reply to a read of the newest [asked] items: this list's own, or one of the newest page for a feed, an event or a reconnect. */
    fun apply(read: BlogFeedCache.Read, asked: Int = BlogFeedCache.PAGE_SIZE) {
        // Closed meanwhile, before the account or blocklist change reached [bind].
        if (!allowed || !allows(service ?: return, key.reader, key.publisher)) return
        when (read) {
            is BlogFeedCache.Read.Items -> if (read.denied) {
                reset()
                loaded = true
                denied = !read.missing
                end = true
            } else {
                merge(read, asked)
            }
            BlogFeedCache.Read.Unsupported -> if (!loaded) {
                loaded = true
                end = true
            }
            BlogFeedCache.Read.Skipped, is BlogFeedCache.Read.Removed -> Unit
        }
    }

    private fun merge(read: BlogFeedCache.Read.Items, asked: Int) {
        val whole = read.count < asked
        val older = asked > BlogFeedCache.PAGE_SIZE
        val replies = (read.posts + read.dropped).associateBy { it.link.id }
        val newest = replies.values.maxOfOrNull { it.published }
        // The reply reaches back past this date: a post it does not list is gone when newer, and may only be off the page when not.
        val floor = read.settled.firstOrNull()?.published
        val shown = posts.filter { post ->
            post.link.id in read.listed || (!whole && (floor == null || post.published <= floor)) ||
                // Shown by a newest page read after this one.
                (older && newest != null && post.published > newest)
        }.map { post -> replies[post.link.id]?.copy(published = post.published) ?: post }
        if (older) {
            val oldest = shown.minOfOrNull { it.published }
            val ids = shown.mapTo(HashSet()) { it.link.id }
            val added = read.posts.filter { it.link.id !in ids && (oldest == null || it.published <= oldest) }
            posts = newestFirst(shown + added)
            limit = asked
            limited = asked >= BlogFeedCache.MAX_HISTORY && (!whole || read.dropped.isNotEmpty())
            end = read.dropped.isEmpty() && (whole || (added.isEmpty() && read.complete))
            return
        }
        val before = posts.mapTo(HashSet()) { it.link.id }
        // More new posts than one page holds: the ones between are unknown, so what is older is read again.
        val gap = !whole && before.isNotEmpty() && read.settled.none { it.link.id in before }
        var merged = newestFirst((if (gap) emptyList() else shown) + read.posts.filter { post -> gap || shown.none { it.link.id == post.link.id } })
        // The same for a post that did not fit the page's budget: the list ends above it.
        val missing = read.dropped.filter { post -> merged.none { it.link.id == post.link.id } }.maxOfOrNull { it.published }
        if (missing != null) merged = merged.filter { it.published > missing }
        val first = !loaded || denied || gap || missing != null
        if (first) {
            generation++
            limit = BlogFeedCache.PAGE_SIZE
            limited = false
        }
        if (first || whole) end = whole && read.dropped.isEmpty()
        posts = merged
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
