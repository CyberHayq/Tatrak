package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogFeedCache
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xmpp.manager.BlockingManager
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal data class BlogContact(val reader: String, val publisher: Jid)

internal data class ContactsFeedInput(
    val readers: List<Reader> = emptyList(),
    val selected: String? = null,
    val cache: BlogFeedCache? = null,
    private val service: XmppConnectionService? = null,
) {
    data class Reader(val id: String, val address: String, val authors: List<Jid>, val connection: XmppConnection?)

    val visibleReaders get() = readers.filter { selected == null || it.id == selected }

    /**
     * Live recheck on the main thread: the reader account still exists and reads, [publisher] is still
     * one of its authors (a roster contact, the account itself, or an author it follows and has not
     * blocked), and, when [connection] is given, the account is still online on that same connection.
     */
    fun allows(reader: Reader, publisher: Jid, connection: XmppConnection? = null): Boolean =
        service == null || allows(service, reader.id, publisher, connection)

    /** This input with each reader's authors in [feed]: its roster contacts, the authors it follows, or itself. Reads snapshot state. */
    fun view(feed: BlogFeed): ContactsFeedInput = when (feed) {
        BlogFeed.CONTACTS -> this
        BlogFeed.SUBSCRIPTIONS -> copy(readers = readers.map { reader ->
            reader.copy(authors = cache?.followed(reader.id).orEmpty().filter { allows(reader, it) })
        })
        BlogFeed.MY_BLOG -> copy(readers = readers.map { it.copy(authors = listOf(Jid.ofOrInvalid(it.address))) })
    }

    companion object {
        /** [allows] for the reader account [reader] of [service]. */
        fun allows(service: XmppConnectionService, reader: String, publisher: Jid, connection: XmppConnection? = null): Boolean {
            val account = service.accounts.firstOrNull { it.uuid == reader }?.takeIf { it.isConnectionEnabled } ?: return false
            val live = account.xmppConnection
            if (connection != null && (live !== connection || !account.isOnlineAndConnected)) return false
            // A block sent but not yet confirmed: the roster does not show it, so nothing of the author is read or shown.
            if (service.blogFeedCache.blockPending(account, publisher)) return false
            if (publisher == account.jid.asBareJid()) return true
            if (account.roster.getContactFromContactList(publisher)?.let { isAuthor(it, live) } == true) return true
            return service.blogFeedCache.following(account.uuid, publisher) == true &&
                live?.getManager(BlockingManager::class.java)?.isBlocked(publisher) != true
        }

        private fun isAuthor(contact: Contact, connection: XmppConnection?) =
            contact.showInRoster() && !contact.isSelf && (connection == null || !contact.isBlocked)

        fun from(service: XmppConnectionService, selected: String?): ContactsFeedInput = ContactsFeedInput(
            service.accounts.filter(Account::isConnectionEnabled).map { account ->
                val connection = account.xmppConnection
                Reader(
                    account.uuid,
                    account.jid.asBareJid().toString(),
                    account.roster.contacts.asSequence()
                        .filter { isAuthor(it, connection) }
                        .map { it.address.asBareJid() }
                        .distinct()
                        .sortedBy { it.toString() }
                        .toList(),
                    connection.takeIf { account.isOnlineAndConnected },
                )
            },
            selected,
            service.blogFeedCache,
            service,
        )
    }
}

internal class ContactsFeed {
    data class Post(val link: PostLink.Item, val text: PostResult.Content, val published: Instant, val atomId: String? = null)
    data class Card(val post: Post, val readers: List<ContactsFeedInput.Reader>, val unread: Boolean = false)

    private data class Page(val posts: List<Post>, val received: Long)
    private data class Check(val received: Long, val omitted: Boolean = false)
    private val pages = mutableStateMapOf<BlogContact, Page>()
    private val checks = mutableStateMapOf<BlogContact, Check>()
    // Keys already looked up in storage; memory decides after that, so an expired page is never restored.
    private val restored = HashSet<BlogContact>()
    // Keys this feed's own load or restore asked for; only these, and the keys it holds, take a page read for another feed.
    private val requested = HashSet<BlogContact>()
    // Pages removed on expiry and not yet read again.
    private val stale = HashSet<BlogContact>()
    private var active by mutableIntStateOf(0)
    val loading get() = active > 0
    var failed by mutableStateOf(false)
        private set

    /** Unexpired posts only: a page past its lifetime is never shown or opened, even before [expire] runs. */
    fun cards(input: ContactsFeedInput): List<Card> {
        val now = SystemClock.elapsedRealtime()
        val grouped = input.visibleReaders.flatMap { reader ->
            reader.authors.flatMap { publisher ->
                pages[BlogContact(reader.id, publisher)]?.takeIf { now - it.received < CACHE_LIFETIME }?.posts.orEmpty()
                    .filter { input.cache?.hidesItem(reader.id, publisher.toString(), it.link.id) != true }
                    .map { it to reader }
            }
        }.groupBy { (post, _) -> post.link }
        return grouped.values.map { copies ->
            // Unread while any reader's copy is.
            val unread = copies.any { (post, reader) -> input.cache?.unread(reader.id, post.link.publisher, post.link.id) == true }
            Card(copies.first().first, copies.map { it.second }, unread)
        }
            .sortedWith(compareByDescending<Card> { it.post.published }
                .thenBy { it.post.link.publisher.toString() }.thenBy { it.post.link.id })
    }

    fun limited(input: ContactsFeedInput, limit: Int): Boolean = input.visibleReaders.any { reader ->
        reader.authors.take(limit).any { checks[BlogContact(reader.id, it)]?.omitted == true }
    }

    /** The keys expired since the last call, to read again; also forgets keys no longer eligible. */
    fun prune(input: ContactsFeedInput): Set<BlogContact> {
        val eligible = input.readers.flatMap { reader -> reader.authors.map { BlogContact(reader.id, it) } }.toSet()
        restored.retainAll(eligible)
        requested.retainAll(eligible)
        expire()
        val now = SystemClock.elapsedRealtime()
        pages.keys.filter { it !in eligible }.forEach { pages.remove(it) }
        checks.keys.filter { it !in eligible || now - checks.getValue(it).received >= CACHE_LIFETIME }.forEach { key ->
            checks.remove(key)
            stale.add(key)
        }
        return stale.filterTo(HashSet()) { it in eligible }.also { stale.clear() }
    }

    /** Removes the pages past their lifetime; [prune] hands them out for a new read. */
    fun expire() {
        val now = SystemClock.elapsedRealtime()
        pages.keys.filter { now - pages.getValue(it).received >= CACHE_LIFETIME }.forEach { key ->
            pages.remove(key)
            stale.add(key)
        }
    }

    /** When the oldest page expires on the monotonic clock; null without pages. Reads snapshot state. */
    fun nextExpiry(): Long? = pages.values.minOfOrNull { it.received }?.plus(CACHE_LIFETIME)

    suspend fun load(input: ContactsFeedInput, limit: Int, refresh: Boolean, expired: Set<BlogContact>? = null) {
        active++
        if (expired == null) failed = false
        input.cache?.feeds?.add(this)
        try {
            if (expired == null) restore(input, limit)
            coroutineScope {
                input.visibleReaders.forEach { reader ->
                    val connection = reader.connection
                    if (connection == null) {
                        failed = failed || reader.authors.isNotEmpty()
                        return@forEach
                    }
                    reader.authors.take(limit).forEach publisherLoop@{ publisher ->
                        val key = BlogContact(reader.id, publisher)
                        if (expired != null && key !in expired) return@publisherLoop
                        if (refresh || (key !in pages && key !in checks)) {
                            requested += key
                            launch { fetch(input, reader, connection, key, limit) }
                        }
                    }
                }
            }
        } finally {
            // Counted, so a cancelled load that finishes late does not end its successor's loading state.
            active--
        }
    }

    private suspend fun fetch(input: ContactsFeedInput, reader: ContactsFeedInput.Reader, connection: XmppConnection, key: BlogContact, limit: Int) {
        val cache = input.cache ?: return
        if (!input.allows(reader, key.publisher, connection)) return
        try {
            if (!cache.read(key.reader, key.publisher, connection)) failed = true
        } catch (e: CancellationException) {
            // The read goes on without this feed: its next load looks the stored copy up again.
            if (key !in pages && key !in checks) restored.remove(key)
            throw e
        }
        // A read that confirmed nothing has unmarked the stored copy, which a restore during the read could not see.
        if (key !in pages && key !in checks) {
            restored.remove(key)
            restore(input, limit)
        }
    }

    /** A page the cache read under [key]'s reader, for this feed's own load or for an event or reconnect. Main thread. */
    fun apply(key: BlogContact, read: BlogFeedCache.Read, received: Long) {
        if (read !is BlogFeedCache.Read.Removed && key !in pages && key !in checks && key !in requested) return
        when (read) {
            is BlogFeedCache.Read.Items -> {
                val old = pages[key]
                if (read.complete || old == null) {
                    save(key, read.posts, received)
                } else {
                    // Some items were not readable: memory keeps the earlier posts the reply still lists, with their original expiry.
                    val fresh = read.posts.map { it.link }.toSet()
                    val kept = old.posts.filter { it.link !in fresh && it.link.id in read.listed }
                    put(key, Page(read.posts + kept, old.received))
                }
            }
            BlogFeedCache.Read.Unsupported -> recordCheck(key)
            BlogFeedCache.Read.Skipped -> Unit
            is BlogFeedCache.Read.Removed -> pages[key]?.let { old ->
                val kept = old.posts.filter { it.link.id in read.listed }
                if (kept.isEmpty()) pages.remove(key) else pages[key] = old.copy(posts = kept)
            }
        }
    }

    /** The publishers whose unexpired page this feed holds for the reader [account]. */
    fun cached(account: String): List<String> {
        val now = SystemClock.elapsedRealtime()
        return pages.filter { (key, page) -> key.reader == account && now - page.received < CACHE_LIFETIME }.map { it.key.publisher.toString() }
    }

    /** Fresh stored pages for the keys not yet in memory, keeping the age they had when stored. */
    private suspend fun restore(input: ContactsFeedInput, limit: Int) {
        val cache = input.cache ?: return
        input.visibleReaders.forEach { reader ->
            val wanted = reader.authors.take(limit).map { BlogContact(reader.id, it) }
                .filter { it !in pages && it !in checks && it !in restored }
            if (wanted.isEmpty()) return@forEach
            val rows = cache.fresh(reader.id, System.currentTimeMillis())
            if (rows == null) {
                failed = true
                return@forEach
            }
            val now = SystemClock.elapsedRealtime()
            val byPublisher = rows.groupBy { it.publisher }
            wanted.forEach { key ->
                // The account or contact can change while the read waits for the database thread.
                if (!input.allows(reader, key.publisher)) return@forEach
                requested += key
                val page = byPublisher[key.publisher.toString()]
                // A running read hides the stored copy until it settles: the next load looks again.
                if (page == null && cache.reading(key.reader, key.publisher)) return@forEach
                restored += key
                if (page == null) return@forEach
                val age = now - page.minOf { it.validatedElapsed }
                if (age < 0 || age >= CACHE_LIFETIME || key in pages || key in checks) return@forEach
                page.forEach { cache.sortKeys[Triple(key.reader, it.publisher, it.itemId)] = Instant.ofEpochMilli(it.sortAt) }
                put(key, Page(page.map {
                    Post(PostLink.Item(key.publisher, it.itemId), PostResult.Content(it.title, it.body, it.edited, it.revision, it.rich, BlogMarkdown.Format.of(it.format)), Instant.ofEpochMilli(it.sortAt), it.atomId)
                }, now - age))
            }
        }
    }

    private fun save(key: BlogContact, posts: List<Post>, received: Long = SystemClock.elapsedRealtime()) {
        if (posts.isEmpty()) {
            pages.remove(key)
            recordCheck(key, Check(received))
            return
        }
        put(key, Page(posts, received))
    }

    private fun put(key: BlogContact, page: Page) {
        checks.remove(key)
        if (key !in pages && pages.size >= MAX_CACHED_PAGES) {
            pages.minByOrNull { it.value.received }?.let { (oldKey, old) ->
                pages.remove(oldKey)
                recordCheck(oldKey, Check(old.received, omitted = true))
            }
        }
        pages[key] = page
    }

    private fun recordCheck(key: BlogContact, check: Check = Check(SystemClock.elapsedRealtime())) {
        if (key !in checks && checks.size >= MAX_CACHED_CHECKS) {
            checks.minByOrNull { it.value.received }?.let { checks.remove(it.key) }
        }
        checks[key] = check
    }

    companion object {
        const val BATCH_SIZE = 20
        private const val CACHE_LIFETIME = BlogFeedCache.LIFETIME
        private const val MAX_CACHED_PAGES = BlogFeedCache.MAX_PAGES
        private const val MAX_CACHED_CHECKS = 1_000
    }
}
