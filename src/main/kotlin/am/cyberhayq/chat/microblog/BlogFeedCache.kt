package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogReaderSchema.POST
import am.cyberhayq.chat.ui.microblog.BlogContact
import am.cyberhayq.chat.ui.microblog.ContactsFeed
import am.cyberhayq.chat.ui.microblog.ContactsFeedInput
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.microblog.PostReader
import am.cyberhayq.chat.ui.microblog.PostResult
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.mutableStateListOf
import eu.siacs.conversations.Config
import eu.siacs.conversations.entities.Account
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
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The Contacts feed's stored pages in [POST], one copy per reader account and publisher. Runs on
 * the service's serial database writer, so a read never overtakes an earlier write. A row is
 * displayable only within [LIFETIME] of its validation on the monotonic clock of the same boot.
 * Also reads the pages from the server, for the feeds and for [BlogEvents] and reconnects, and
 * hands each result to every open [ContactsFeed].
 */
class BlogFeedCache(
    private val service: XmppConnectionService,
    @get:VisibleForTesting @set:VisibleForTesting var executor: Executor,
) {
    data class Row(
        val publisher: String,
        val itemId: String,
        val atomId: String?,
        val title: String?,
        val body: String?,
        val sortAt: Long,
        val validatedAt: Long,
        val validatedElapsed: Long = 0,
    )

    /** What this process must not show although storage may still hold it: a failed invalidation, a viewer denial, a block. */
    private data class Hidden(val account: String, val publisher: String, val domain: Boolean, val item: String?) {
        fun covers(account: String, publisher: String, item: String?) =
            this.account == account && (this.item == null || this.item == item) &&
                (this.publisher == publisher || (domain && publisher.endsWith("@" + this.publisher)))
    }

    internal sealed interface Read {
        /** [complete] is false when some item was skipped: unreadable, too large or malformed. [listed]: the valid item IDs of the reply. */
        data class Items(val posts: List<ContactsFeed.Post>, val complete: Boolean = true, val listed: Set<String> = emptySet()) : Read
        data object Unsupported : Read
        data object Skipped : Read
    }

    // Snapshot state, so the feed redraws when a viewer denial hides one of its cards.
    private val hidden = mutableStateListOf<Hidden>()
    // shortcut: an unblock is not tracked, so an unblocked author is not stored or restored until restart; track unblocks if that matters.
    private val blocks: MutableSet<Hidden> = ConcurrentHashMap.newKeySet()

    /** Each item's first sort key, by (reader, publisher, item ID), for every Contacts feed of this service. Main thread only. */
    val sortKeys = sortKeyMap()

    // Main thread only, as are the page reads below.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** The open feeds, which get every page read; weak, as a feed is never closed explicitly. */
    internal val feeds: MutableSet<ContactsFeed> = Collections.newSetFromMap(WeakHashMap())
    private val permits = HashMap<String, Semaphore>()
    // The running read per (reader, publisher).
    private val reads = HashMap<Pair<String, String>, CompletableDeferred<Boolean?>>()
    // Keys with an event or reconnect reread queued or running, and those a signal reached while its request ran.
    private val rereads = HashSet<Pair<String, String>>()
    private val again = HashSet<Pair<String, String>>()

    init {
        BlogEvents.cache = this
    }

    // A reboot ends the process, so the boot is read once; -1 when unknown, and then nothing is restored.
    private val boot: Int by lazy {
        try {
            Settings.Global.getInt(service.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (e: RuntimeException) {
            -1
        }
    }

    /** The reader's rows (only [publisher]'s, when given) validated within [LIFETIME] on this boot's monotonic clock, and not after [now] on the wall clock; null on a database error. */
    suspend fun fresh(account: String, now: Long, publisher: String? = null): List<Row>? {
        val boot = boot
        if (service.databaseBackend == null || boot < 0) return emptyList()
        return withContext(executor.asCoroutineDispatcher()) {
            val elapsed = SystemClock.elapsedRealtime()
            guarded {
                service.databaseBackend.readableDatabase.rawQuery(
                    "SELECT publisher, item_id, atom_id, title, body, sort_at, validated_at, validated_elapsed FROM $POST" +
                        " WHERE account_uuid = ? AND validated_boot = ? AND validated_elapsed <= ? AND validated_elapsed > ?" +
                        " AND validated_at > ? AND validated_at <= ? AND sort_at <= validated_at" + if (publisher == null) "" else " AND publisher = ?",
                    listOfNotNull(account, boot.toString(), elapsed.toString(), (elapsed - LIFETIME).toString(), (now - LIFETIME).toString(), now.toString(), publisher).toTypedArray(),
                ).use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            add(Row(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getLong(6), c.getLong(7)))
                        }
                    }
                }
            }
        }?.filterNot { hides(account, it.publisher, it.itemId) }
    }

    /**
     * Makes [rows] the reader's whole copy of the publisher's page, validated at [now] and [elapsed];
     * no rows, a disabled or removed account, or a block of the publisher in this process removes the
     * copy, and an item this process hides is left out. A new row takes the sort key the caller
     * gives, a stored one keeps its first: a reread without an open feed has no sort keys in memory.
     * Expired pages and the oldest beyond [MAX_PAGES] go in the same transaction. False on a database
     * error; the copy is then no longer displayable.
     */
    suspend fun replace(
        account: String,
        publisher: String,
        rows: List<Row>,
        now: Long,
        elapsed: Long = SystemClock.elapsedRealtime(),
    ): Boolean {
        if (service.databaseBackend == null) return true
        val reader = service.accounts.firstOrNull { it.uuid == account }
        val boot = boot.takeIf { it >= 0 }
        // Not cancellable: the reply was confirmed, so the stored copy must follow it.
        return withContext(NonCancellable + executor.asCoroutineDispatcher()) {
            val stored = guarded {
                val db = service.databaseBackend.writableDatabase
                db.beginTransaction()
                try {
                    // A queued write can run after its account was disabled, removed or blocked the publisher.
                    val kept = if (reader?.isConnectionEnabled == true && blocks.none { it.covers(account, publisher, null) } && db.rawQuery(
                            "SELECT 1 FROM ${Account.TABLENAME} WHERE ${Account.UUID} = ?", arrayOf(account),
                        ).use { it.moveToFirst() }
                    ) rows.filterNot { hidesItem(account, publisher, it.itemId) } else emptyList()
                    // Removed by item ID: two writes can share a millisecond. A page holds at most 20 items.
                    db.execSQL(
                        "DELETE FROM $POST WHERE account_uuid = ? AND publisher = ?" +
                            " AND item_id NOT IN (${kept.joinToString { "?" }})",
                        arrayOf<Any?>(account, publisher, *kept.map { it.itemId }.toTypedArray()),
                    )
                    for (row in kept) {
                        db.execSQL(
                            "INSERT OR IGNORE INTO $POST (account_uuid, publisher, item_id, atom_id, title, body," +
                                " sort_at, validated_at, validated_elapsed, validated_boot) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                            arrayOf<Any?>(account, publisher, row.itemId, row.atomId, row.title, row.body, row.sortAt, now, elapsed, boot),
                        )
                        db.execSQL(
                            "UPDATE $POST SET atom_id = ?, title = ?, body = ?, validated_at = ?," +
                                " validated_elapsed = ?, validated_boot = ? WHERE account_uuid = ? AND publisher = ? AND item_id = ?",
                            arrayOf<Any?>(row.atomId, row.title, row.body, now, elapsed, boot, account, publisher, row.itemId),
                        )
                    }
                    db.execSQL(
                        "DELETE FROM $POST WHERE validated_at <= ? OR validated_at > ? OR sort_at > validated_at",
                        arrayOf<Any?>(now - LIFETIME, now),
                    )
                    db.execSQL(
                        "DELETE FROM $POST WHERE rowid IN (SELECT p.rowid FROM $POST p JOIN" +
                            " (SELECT account_uuid AS a, publisher AS b FROM $POST GROUP BY a, b" +
                            " ORDER BY MAX(validated_at) DESC LIMIT -1 OFFSET $MAX_PAGES) old" +
                            " ON p.account_uuid = old.a AND p.publisher = old.b)",
                    )
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                // Only a failed publisher invalidation is superseded; a denied item stays hidden.
                hidden.removeAll { it.account == account && it.publisher == publisher && !it.domain && it.item == null }
            }
            if (stored == null) invalidate(account, publisher, domain = false, item = null)
            stored != null
        }
    }

    /**
     * Before a read that may revalidate the stored copy (one item, or the whole page): marks it not
     * displayable, so a crash or an unfinished delete after a denial cannot bring it back. False when
     * the mark could not be written; the caller then does not send the read.
     */
    suspend fun prepare(account: String, publisher: String, item: String? = null): Boolean =
        mark(account, publisher, item, from = boot, to = -1 - boot)

    /** After a read that confirmed nothing: the copy [prepare] marked is displayable again until its original expiry. */
    suspend fun refinalize(account: String, publisher: String, item: String? = null) {
        mark(account, publisher, item, from = -1 - boot, to = boot)
    }

    /** A confirmed viewer denial: removes exactly this item of the reader's copy and hides it from this process. */
    suspend fun deny(account: String, publisher: String, item: String) {
        hidden += Hidden(account, publisher, domain = false, item = item)
        withContext(NonCancellable + executor.asCoroutineDispatcher()) { invalidate(account, publisher, domain = false, item = item) }
    }

    /** For `XmppConnectionService.removeBlockedConversations`: a bare JID blocks that publisher, a domain every publisher on it. */
    fun blocked(account: String, address: Jid) {
        if (address.isFullJid) return
        // Before the queued delete: a page read or restored meanwhile must not be stored or shown.
        blocks += Hidden(account, address.toString(), domain = address.local == null, item = null)
        if (service.databaseBackend == null) return
        executor.execute { invalidate(account, address.toString(), domain = address.local == null, item = null) }
    }

    /**
     * Reads the publisher's page under the reader [account] on [connection], writes it to storage and
     * hands it to every open feed. One read per reader and publisher: a caller during a running read
     * gets its outcome. False when the read or the storage write failed. Main thread.
     */
    internal suspend fun read(account: String, publisher: Jid, connection: XmppConnection): Boolean {
        val key = account to publisher.toString()
        while (true) {
            val running = reads[key] ?: break
            // No outcome: its caller was cancelled, and the next caller reads in its place.
            running.await()?.let { return it }
        }
        val shared = CompletableDeferred<Boolean?>()
        reads[key] = shared
        var outcome: Boolean? = null
        try {
            outcome = fetch(account, publisher, connection)
            return outcome
        } finally {
            reads.remove(key)
            shared.complete(outcome)
        }
    }

    /** From [BlogEvents], any thread: rereads the page the account caches for the publisher, unless the event is to be ignored. */
    internal fun event(account: Account, publisher: Jid) {
        scope.launch {
            val key = account.uuid to publisher.toString()
            if (!ContactsFeedInput.allows(service, account.uuid, publisher, account.xmppConnection)) return@launch
            // A page under a read is marked in storage, so the running read counts as the cached page.
            if (key in rereads || key in reads || key.second in cached(account.uuid, key.second)) reread(account, publisher)
        }
    }

    /** From `AccountStateProcessor` when the account comes online: rereads its cached pages once. */
    fun online(account: Account) {
        scope.launch {
            // Checked here, not by the caller: the account can go offline again before this runs.
            if (!account.isOnlineAndConnected) return@launch
            for (publisher in cached(account.uuid)) {
                val address = Jid.ofOrInvalid(publisher)
                if (ContactsFeedInput.allows(service, account.uuid, address, account.xmppConnection)) reread(account, address)
            }
        }
    }

    /** The publishers (or only [publisher]) whose page the reader has in an open feed or in storage. */
    private suspend fun cached(account: String, publisher: String? = null): Set<String> =
        feeds.flatMapTo(HashSet()) { it.cached(account) } + fresh(account, System.currentTimeMillis(), publisher).orEmpty().map { it.publisher }

    /** One reread per key; a signal while its request runs schedules exactly one more, a signal before it is merged into it. */
    private fun reread(account: Account, publisher: Jid) {
        val key = account.uuid to publisher.toString()
        if (key in rereads) {
            if (key in reads) again += key
            return
        }
        rereads += key
        scope.launch {
            try {
                do {
                    // A feed's read that began before the signal may predate the change: read again after it.
                    reads[key]?.await()
                    again -= key
                    read(account.uuid, publisher, account.xmppConnection)
                } while (again.remove(key))
            } finally {
                // Also after a failure, so the next event or reconnect reads again.
                rereads -= key
                again -= key
            }
        }
    }

    private suspend fun fetch(account: String, publisher: Jid, connection: XmppConnection): Boolean {
        val author = publisher.toString()
        val key = BlogContact(account, publisher)
        // The live recheck as the request is sent: the account can go offline, or drop the contact, while this waits.
        val allowed = { ContactsFeedInput.allows(service, account, publisher, connection) }
        if (!allowed()) return true
        var settled = false
        try {
            // Inside the try: a cancelled caller still gets its mark undone.
            if (!prepare(account, author)) return false
            val result = permits.getOrPut(account) { Semaphore(4) }.withPermit {
                if (allowed()) readPage(connection, publisher) else Read.Skipped
            }
            // A confirmed empty or denied page applies even if cancelled or no longer allowed: removing shows nothing.
            val removal = result is Read.Items && result.complete && result.posts.isEmpty()
            if (removal) {
                publish(key, result) // first: a cancelled caller does not resume after replace()
            } else {
                currentCoroutineContext().ensureActive()
                if (!allowed()) return true
            }
            when (result) {
                is Read.Items -> {
                    if (!result.complete) {
                        // Some items were not readable: storage keeps its copy and original expiry (refinalized below).
                        publish(key, result.copy(posts = ordered(account, result.posts)))
                        return true
                    }
                    settled = true
                    val posts = ordered(account, result.posts)
                    val now = System.currentTimeMillis()
                    val received = SystemClock.elapsedRealtime()
                    val rows = posts.map { Row(author, it.link.id, it.atomId, it.text.title, it.text.body, it.published.toEpochMilli(), now) }
                    val stored = replace(account, author, rows, now, received)
                    // The write may have waited: the reply can be too old, or its reader or author gone.
                    if (SystemClock.elapsedRealtime() - received < LIFETIME && ContactsFeedInput.allows(service, account, publisher)) {
                        publish(key, Read.Items(posts), received)
                    }
                    return stored
                }
                Read.Unsupported -> publish(key, result)
                Read.Skipped -> Unit
                null -> return false
            }
            return true
        } finally {
            if (!settled) withContext(NonCancellable) { refinalize(account, author) }
        }
    }

    private fun publish(key: BlogContact, read: Read, received: Long = SystemClock.elapsedRealtime()) {
        feeds.toList().forEach { it.apply(key, read, received) }
    }

    private fun ordered(account: String, posts: List<ContactsFeed.Post>) = posts.map { post ->
        post.copy(published = sortKeys.getOrPut(Triple(account, post.link.publisher.toString(), post.link.id)) { post.published })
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
            ContactsFeed.Post(PostLink.Item(publisher, id), text, published, atomId)
        }
        return Read.Items(posts, complete = posts.size == items.children.size, listed = ids)
    }

    private suspend fun mark(account: String, publisher: String, item: String?, from: Int, to: Int): Boolean {
        if (service.databaseBackend == null || boot < 0) return true
        return withContext(NonCancellable + executor.asCoroutineDispatcher()) {
            guarded {
                service.databaseBackend.writableDatabase.execSQL(
                    "UPDATE $POST SET validated_boot = ? WHERE account_uuid = ? AND publisher = ? AND validated_boot = ?" +
                        if (item == null) "" else " AND item_id = ?",
                    listOfNotNull<Any>(to, account, publisher, from, item).toTypedArray(),
                )
            } != null
        }
    }

    /** On the database thread: deletes the matching rows; if that fails, makes them not displayable and hides them. */
    private fun invalidate(account: String, publisher: String, domain: Boolean, item: String?) {
        val match = "account_uuid = ? AND " +
            (if (domain) "(publisher = ? OR substr(publisher, -length(?) - 1) = '@' || ?)" else "publisher = ?") +
            (if (item == null) "" else " AND item_id = ?")
        val args = listOfNotNull(account, publisher, publisher.takeIf { domain }, publisher.takeIf { domain }, item).toTypedArray()
        val backend = service.databaseBackend ?: return
        if (guarded { backend.writableDatabase.execSQL("DELETE FROM $POST WHERE $match", args) } != null) return
        hidden += Hidden(account, publisher, domain, item)
        guarded { backend.writableDatabase.execSQL("UPDATE $POST SET validated_boot = NULL, validated_elapsed = NULL WHERE $match", args) }
    }

    /** Whether this process must not show the item, even from memory. Reads snapshot state. */
    fun hidesItem(account: String, publisher: String, item: String): Boolean =
        hidden.any { it.item == item && it.account == account && it.publisher == publisher }

    private fun hides(account: String, publisher: String, item: String): Boolean =
        hidden.any { it.covers(account, publisher, item) } || blocks.any { it.covers(account, publisher, item) }

    private fun <T> guarded(block: () -> T): T? = try {
        block()
    } catch (e: RuntimeException) {
        Log.w(Config.LOGTAG, "blog feed cache", e)
        null
    }

    companion object {
        /** How long a page read stays displayable without a new successful read. */
        const val LIFETIME = 5 * 60_000L
        const val MAX_PAGES = 40
        const val PAGE_SIZE = 20
        private const val POST_BYTES = 32 * 1024
        private const val PAGE_BYTES = 256 * 1024

        /** A first-sort-key map bounded to twice the items of [MAX_PAGES] full pages, oldest entry out first. */
        fun sortKeyMap(): MutableMap<Triple<String, String, String>, Instant> =
            object : LinkedHashMap<Triple<String, String, String>, Instant>() {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<String, String, String>, Instant>) =
                    size > 2 * MAX_PAGES * PAGE_SIZE
            }
    }
}
