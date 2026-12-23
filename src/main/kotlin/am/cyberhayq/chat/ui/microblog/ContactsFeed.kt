package am.cyberhayq.chat.ui.microblog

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
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.rsm.Before
import im.conversations.android.xmpp.model.rsm.Max
import im.conversations.android.xmpp.model.rsm.Set as RsmSet
import im.conversations.android.xmpp.model.stanza.Iq
import java.time.Instant
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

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
     * Live recheck on the main thread: the reader account still exists and reads, still lists [publisher]
     * as an author, and, when [connection] is given, is still online on that same connection.
     */
    fun allows(reader: Reader, publisher: Jid, connection: XmppConnection? = null): Boolean {
        val service = service ?: return true
        val account = service.accounts.firstOrNull { it.uuid == reader.id }?.takeIf { it.isConnectionEnabled } ?: return false
        val live = account.xmppConnection
        if (connection != null && (live !== connection || !account.isOnlineAndConnected)) return false
        val contact = account.roster.getContactFromContactList(publisher) ?: return false
        return isAuthor(contact, live)
    }

    companion object {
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
    data class Card(val post: Post, val readers: List<ContactsFeedInput.Reader>)

    private data class Page(val posts: List<Post>, val received: Long)
    private data class Check(val received: Long, val omitted: Boolean = false)
    private val pages = mutableStateMapOf<BlogContact, Page>()
    private val checks = mutableStateMapOf<BlogContact, Check>()
    // Keys already looked up in storage; memory decides after that, so an expired page is never restored.
    private val restored = HashSet<BlogContact>()
    // Pages removed on expiry and not yet read again.
    private val stale = HashSet<BlogContact>()
    // Each item's first sort key per reader, so a post keeps its place across expiry and reloads; the cache's when there is one.
    private val localSortKeys = BlogFeedCache.sortKeyMap()
    private val permits = Semaphore(4)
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
        return grouped.values.map { copies -> Card(copies.first().first, copies.map { it.second }) }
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
                        if (refresh || (key !in pages && key !in checks)) launch { fetch(input, reader, connection, key) }
                    }
                }
            }
        } finally {
            // Counted, so a cancelled load that finishes late does not end its successor's loading state.
            active--
        }
    }

    private suspend fun fetch(input: ContactsFeedInput, reader: ContactsFeedInput.Reader, connection: XmppConnection, key: BlogContact) {
        if (!input.allows(reader, key.publisher, connection)) return
        val cache = input.cache
        val publisher = key.publisher.toString()
        var settled = false
        try {
            // Inside the try: a cancelled caller still gets its mark undone.
            if (cache != null && !cache.prepare(key.reader, publisher)) {
                failed = true
                return
            }
            val result = permits.withPermit {
                if (input.allows(reader, key.publisher, connection)) readPage(connection, key.publisher) else Read.Skipped
            }
            // A confirmed empty or denied page applies even if cancelled or no longer allowed: removing shows nothing.
            val removal = result is Read.Items && result.complete && result.posts.isEmpty()
            if (removal) {
                save(key, emptyList()) // first: a cancelled caller does not resume after replace()
            } else {
                currentCoroutineContext().ensureActive()
                if (!input.allows(reader, key.publisher, connection)) return
            }
            when (result) {
                is Read.Items -> {
                    val old = pages[key]
                    if (!result.complete) {
                        // Some items were not readable: storage keeps its copy and original expiry (refinalized
                        // below), memory the earlier posts the reply still lists, with their original expiry.
                        if (old == null) {
                            save(key, ordered(input, key, result.posts))
                        } else {
                            val fresh = result.posts.map { it.link }.toSet()
                            val kept = old.posts.filter { it.link !in fresh && it.link.id in result.listed }
                            put(key, Page(ordered(input, key, result.posts + kept), old.received))
                        }
                        return
                    }
                    settled = true
                    val posts = ordered(input, key, result.posts)
                    val now = System.currentTimeMillis()
                    val received = SystemClock.elapsedRealtime()
                    val rows = posts.map {
                        BlogFeedCache.Row(publisher, it.link.id, it.atomId, it.text.title, it.text.body, it.published.toEpochMilli(), now)
                    }
                    if (cache != null && !cache.replace(key.reader, publisher, rows, now, received)) failed = true
                    // The write may have waited: the reply can be too old, or its reader or author gone.
                    if (SystemClock.elapsedRealtime() - received >= CACHE_LIFETIME || !input.allows(reader, key.publisher)) return
                    save(key, posts, received)
                }
                Read.Unsupported -> recordCheck(key)
                Read.Skipped -> Unit
                null -> failed = true
            }
        } finally {
            if (!settled && cache != null) withContext(NonCancellable) { cache.refinalize(key.reader, publisher) }
        }
    }

    private fun sortKeys(input: ContactsFeedInput) = input.cache?.sortKeys ?: localSortKeys

    private fun ordered(input: ContactsFeedInput, key: BlogContact, posts: List<Post>) = posts.map { post ->
        post.copy(published = sortKeys(input).getOrPut(Triple(key.reader, post.link.publisher.toString(), post.link.id)) { post.published })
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
                restored += key
                val page = byPublisher[key.publisher.toString()] ?: return@forEach
                val age = now - page.minOf { it.validatedElapsed }
                if (age < 0 || age >= CACHE_LIFETIME || key in pages || key in checks) return@forEach
                page.forEach { cache.sortKeys[Triple(key.reader, it.publisher, it.itemId)] = Instant.ofEpochMilli(it.sortAt) }
                put(key, Page(page.map {
                    Post(PostLink.Item(key.publisher, it.itemId), PostResult.Content(it.title, it.body), Instant.ofEpochMilli(it.sortAt), it.atomId)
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

    private sealed interface Read {
        /** [complete] is false when some item was skipped: unreadable, too large or malformed. [listed]: the valid item IDs of the reply. */
        data class Items(val posts: List<Post>, val complete: Boolean = true, val listed: Set<String> = emptySet()) : Read
        data object Unsupported : Read
        data object Skipped : Read
    }

    private suspend fun readPage(connection: XmppConnection, publisher: Jid): Read? = try {
        val request = Iq(Iq.Type.GET).apply {
            to = publisher
            addExtension(PubSub()).apply {
                addExtension(PubSub.ItemsWrapper()).apply {
                    setNode(MICROBLOG_NODE)
                    setMaxItems(PAGE_SIZE)
                }
                addExtension(RsmSet()).apply {
                    addExtension(Max()).setMax(PAGE_SIZE)
                    addExtension(Before())
                }
            }
        }
        val result = PostReader.send(connection, request)
        val items = result.getOnlyExtension(PubSub::class.java)
            ?.getOnlyExtension(PubSub.ItemsWrapper::class.java)
        if (result.type != Iq.Type.RESULT || result.from != publisher || items?.node != MICROBLOG_NODE ||
            items.children.size > PAGE_SIZE
        ) null else decodePage(publisher, items)
    } catch (_: TimeoutCancellationException) {
        null
    } catch (_: TimeoutException) {
        null
    } catch (error: IqErrorException) {
        when (error.errorCondition) {
            is Condition.FeatureNotImplemented, is Condition.ServiceUnavailable,
            is Condition.RemoteServerNotFound -> Read.Unsupported
            else -> when (PostReader.failure(error)) {
                PostResult.Failure.Denied, PostResult.Failure.Unavailable -> Read.Items(emptyList())
                else -> null
            }
        }
    }

    private fun decodePage(publisher: Jid, items: PubSub.ItemsWrapper): Read.Items {
        var remaining = PAGE_BYTES
        // Milliseconds, as stored: two posts within one millisecond sort the same live and restored.
        val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        val ids = HashSet<String>()
        val posts = items.children.mapNotNull { child ->
            val item = child as? PubSub.Item ?: return@mapNotNull null
            val id = item.id?.takeIf { it.isNotEmpty() && it.length <= 1024 && ids.add(it) } ?: return@mapNotNull null
            val entry = item.children.singleOrNull()
                ?.takeIf { it.name == "entry" && it.namespace == PostReader.ATOM } ?: return@mapNotNull null
            if (entry.children.any { (it.content?.length ?: 0) > POST_BYTES }) return@mapNotNull null
            val text = PostReader.content(entry) ?: return@mapNotNull null
            val parts = listOfNotNull(text.title, text.body)
            if (parts.sumOf { it.length } > POST_BYTES) return@mapNotNull null
            val bytes = parts.sumOf { it.toByteArray(Charsets.UTF_8).size }
            if (bytes > POST_BYTES || bytes > remaining) return@mapNotNull null
            remaining -= bytes
            val timestamp = entry.findChild("published", PostReader.ATOM)?.content
                ?: entry.findChild("updated", PostReader.ATOM)?.content
            val published = try {
                // The sort key is stored as epoch milliseconds, which Instant's range exceeds.
                timestamp?.takeIf { it.length <= 40 }?.let(Instant::parse)?.truncatedTo(ChronoUnit.MILLIS)?.coerceAtMost(now)?.also { it.toEpochMilli() } ?: now
            } catch (_: DateTimeParseException) {
                now
            } catch (_: ArithmeticException) {
                now
            }
            val atomId = entry.findChild("id", PostReader.ATOM)?.content?.trim()?.takeIf { it.isNotEmpty() && it.length <= 1024 }
            Post(PostLink.Item(publisher, id), text, published, atomId)
        }
        return Read.Items(posts, complete = posts.size == items.children.size, listed = ids)
    }

    companion object {
        const val BATCH_SIZE = 20
        private const val CACHE_LIFETIME = BlogFeedCache.LIFETIME
        private const val PAGE_SIZE = BlogFeedCache.PAGE_SIZE
        private const val POST_BYTES = 32 * 1024
        private const val PAGE_BYTES = 256 * 1024
        private const val MAX_CACHED_PAGES = BlogFeedCache.MAX_PAGES
        private const val MAX_CACHED_CHECKS = 1_000
    }
}
