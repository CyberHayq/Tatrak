package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogReaderSchema.FOLLOW
import am.cyberhayq.chat.microblog.BlogReaderSchema.POST
import am.cyberhayq.chat.microblog.BlogReaderSchema.READ
import am.cyberhayq.chat.microblog.BlogReaderSchema.SEEN
import am.cyberhayq.chat.microblog.BlogReaderSchema.SUSPENDED
import am.cyberhayq.chat.microblog.BlogReaderSchema.UNREAD
import am.cyberhayq.chat.ui.microblog.AuthorPosts
import am.cyberhayq.chat.ui.microblog.BlogContact
import am.cyberhayq.chat.ui.microblog.ContactsFeed
import am.cyberhayq.chat.ui.microblog.ContactsFeedInput
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.microblog.PostReader
import am.cyberhayq.chat.ui.microblog.PostResult
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.preference.PreferenceManager
import net.zetetic.database.sqlcipher.SQLiteDatabase
import eu.siacs.conversations.Config
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xmpp.manager.BlockingManager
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The Contacts feed's stored pages in [POST], one copy per reader account and publisher. Runs on
 * the service's serial database writer, so a read never overtakes an earlier write. A row is
 * displayable only within [LIFETIME] of its validation on the monotonic clock of the same boot.
 * Also reads the pages from the server, for the feeds and for [BlogEvents] and reconnects, and
 * hands each result to every open [ContactsFeed] and [AuthorPosts].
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
        val edited: Boolean = false,
        val revision: String? = null,
        /** The format's value and the Markdown of a rich post (rich-plan Decision 12). */
        val format: String? = null,
        val rich: String? = null,
    )

    /** What this process must not show although storage may still hold it: a failed invalidation, a viewer denial, a block. */
    private data class Hidden(val account: String, val publisher: String, val domain: Boolean, val item: String?) {
        fun covers(account: String, publisher: String, item: String?) =
            this.account == account && (this.item == null || this.item == item) &&
                (this.publisher == publisher || (domain && publisher.endsWith("@" + this.publisher)))
    }

    internal sealed interface Read {
        /**
         * [posts], newest first. [complete] is false when some item was skipped: unreadable, too large or malformed.
         * [listed]: the valid item IDs of the reply, in its order, oldest first; an edited item keeps its place (ejabberd) or comes last (Prosody). [denied]: a confirmed denial, read as an empty page; [missing]: it says there is no such blog.
         * [count]: how many items the reply lists, readable or not. [dropped]: the posts read whole that did not fit the
         * reply's byte budget. [order]: the [token] of the request, which grows with each one sent.
         */
        data class Items(
            val posts: List<ContactsFeed.Post>,
            val complete: Boolean = true,
            val listed: Set<String> = emptySet(),
            val denied: Boolean = false,
            val missing: Boolean = false,
            val count: Int = 0,
            val dropped: List<ContactsFeed.Post> = emptyList(),
            val order: Int = Int.MIN_VALUE,
        ) : Read
        data object Unsupported : Read
        data object Skipped : Read
        /** A complete reply whose reader or author may no longer be added to: only the [listed] items stay. */
        data class Removed(val listed: Set<String>) : Read
    }

    // Snapshot state, so the feed redraws when a viewer denial hides one of its cards.
    private val hidden = mutableStateListOf<Hidden>()
    // shortcut: an unblock is not tracked, so an unblocked author is not stored or restored until restart; track unblocks if that matters.
    // With the monotonic time each block was recorded, for [blockPending].
    private val blocks = ConcurrentHashMap<Hidden, Long>()

    /** Each item's first sort key, by (reader, publisher, item ID), for every Contacts feed of this service. Main thread only. */
    val sortKeys = sortKeyMap()

    // Main thread only, as are the page reads below.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Publishing to the own blogs, and the drafts. */
    internal val operations = BlogOperations(service)
    /** The open feeds, which get every page read; weak, as a feed is never closed explicitly. */
    internal val feeds: MutableSet<ContactsFeed> = Collections.newSetFromMap(WeakHashMap())
    /** The open author lists, which get their own author's page reads; weak, as the feeds are. */
    internal val lists: MutableSet<AuthorPosts> = Collections.newSetFromMap(WeakHashMap())
    private val permits = HashMap<String, Semaphore>()
    // Per account: the publishers read, with the catch-up, since it last came online. The connection cannot tell: it is
    // reused, so a request whose set was replaced since was sent before a reconnect. Any thread compares the set itself;
    // only the main thread reads its content.
    private val caughtUp = ConcurrentHashMap<String, MutableSet<String>>()
    // Per account: held while [online] replaces that set, and while a page's write checks it and commits.
    private val gates = ConcurrentHashMap<String, Any>()
    // Keys whose next read is followed by the exact reads of [checkOffPage].
    private val checks = HashSet<Pair<String, String>>()
    private val checking = HashMap<String, Mutex>()
    // Per (reader, publisher): how many reads were denied, so a reply to a request sent before one restores nothing.
    private val denials = HashMap<Pair<String, String>, Int>()
    // Per (reader, publisher): the [token] of the latest request that was answered with posts, which an earlier one's denial contradicts.
    private val confirmed = HashMap<Pair<String, String>, Int>()
    // Per (reader, publisher): the [token] and items of the latest list read that had all the items, which an earlier page cannot bring back.
    // Written on the main thread; a page's commit compares it on the database thread.
    private val wholes = ConcurrentHashMap<Pair<String, String>, Pair<Int, Set<String>>>()
    // Per (reader, publisher): the page reads running. [wholes] goes with the last: only a read sent before one can need it.
    private val running = HashMap<Pair<String, String>, Int>()
    // The running read per (reader, publisher).
    private val reads = HashMap<Pair<String, String>, Deferred<Boolean>>()
    // Keys with an event or reconnect reread queued or running, and those a signal reached while its request ran.
    private val rereads = HashSet<Pair<String, String>>()
    private val again = HashSet<Pair<String, String>>()
    // The outstanding viewer tokens per (reader, publisher, item); the last one holds the item's row. Database thread only.
    private val viewers = HashMap<Triple<String, String, String>, MutableList<Int>>()
    // The reader's choice per (reader, publisher), an unfollow kept as false; snapshot state, so the views and the viewer redraw on a change.
    private val follows = mutableStateMapOf<Pair<String, String>, Boolean>()
    private var followLoad: Deferred<Boolean>? = null
    // Per (reader, publisher) once chosen: the last value stored (null when absent), and the number of the latest choice. Main thread.
    private val storedFollows = HashMap<Pair<String, String>, Boolean?>()
    private val choices = HashMap<Pair<String, String>, Int>()
    // Per (reader, publisher): how many follow writes were stored, so a page read sent before one does not take its baseline.
    private val followWrites = ConcurrentHashMap<Pair<String, String>, Int>()
    // The stored unread rows, by (reader, publisher, item); snapshot state, so the cards and the count redraw. Written on the database thread.
    private val unreadItems = mutableStateMapOf<Triple<String, String, String>, Boolean>()
    // The stored alerts choice per (reader, publisher), absent for the global switch; snapshot state. Written on the database thread.
    private val alertChoices = mutableStateMapOf<Pair<String, String>, Boolean>()
    // Held here: the preferences keep only a weak reference.
    private val globalAlerts = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == BlogAlerts.KEY) executor.execute { cancelAlerts() }
    }

    /** Whether the stored follows are in memory; until then no view or viewer shows them. Snapshot state. */
    var followsLoaded by mutableStateOf(false)
        private set

    /** The kind of the last event [BlogEvents] passed on; any thread. */
    @Volatile @VisibleForTesting internal var lastEvent: String? = null
        private set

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
    suspend fun fresh(account: String, now: Long, publisher: String? = null): List<Row>? =
        if (service.databaseBackend == null) emptyList() else withContext(executor.asCoroutineDispatcher()) {
            displayable(account, now, publisher)
        }?.filterNot { hides(account, it.publisher, it.itemId) }
            // Read here, so that the feed draws them from the parse cache (code review of the 3b-1 fixes, 5).
            ?.also { rows ->
                val large = rows.mapNotNull { row -> row.rich?.takeIf(BlogMarkdown::large) }
                if (large.isNotEmpty()) BlogMarkdown.reading(true) { large.forEach(BlogMarkdown::parse) }
            }

    /** On the database thread: the rows of [fresh], with those this process [hides]. */
    private fun displayable(account: String, now: Long, publisher: String?): List<Row>? {
        val boot = boot
        if (boot < 0) return emptyList()
        val elapsed = SystemClock.elapsedRealtime()
        return guarded {
            service.databaseBackend.readableDatabase.rawQuery(
                "SELECT publisher, item_id, atom_id, title, body, sort_at, validated_at, validated_elapsed, edited, revision, format, rich FROM $POST" +
                    " WHERE account_uuid = ? AND validated_boot = ? AND validated_elapsed <= ? AND validated_elapsed > ?" +
                    " AND validated_at > ? AND validated_at <= ? AND sort_at <= validated_at" + if (publisher == null) "" else " AND publisher = ?",
                listOfNotNull(account, boot.toString(), elapsed.toString(), (elapsed - LIFETIME).toString(), (now - LIFETIME).toString(), now.toString(), publisher).toTypedArray(),
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(Row(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getLong(6), c.getLong(7), c.getInt(8) != 0, c.getString(9), c.getString(10), c.getString(11)))
                    }
                }
            }
        }
    }

    /**
     * Makes [rows] the reader's whole copy of the publisher's page, validated at [now] and [elapsed];
     * no rows, a disabled or removed account, or a block of the publisher in this process removes the
     * copy, and an item this process hides is left out. A new row takes the sort key the caller
     * gives, a stored one keeps its first: a reread without an open feed has no sort keys in memory.
     * Expired pages and the oldest beyond [MAX_PAGES] go in the same transaction. False on a database
     * error; the copy is then no longer displayable. Without [store] (an incomplete page) the copy stays
     * as it is, and the rows only count as unread and alert. So do the [older] ones, off the page, always.
     * [listed] and [count] are the reply's: a page of [PAGE_SIZE] items or more keeps the unread state of
     * the items off it. With [caught], the connection's set as the page was asked for, a write that a
     * reconnect overtook in the queue changes and alerts nothing: the caller reads the page again. So does one that is no
     * longer [fresh], asked as it commits.
     */
    suspend fun replace(
        account: String,
        publisher: String,
        rows: List<Row>,
        now: Long,
        elapsed: Long = SystemClock.elapsedRealtime(),
        followWritesAtSend: Int? = null,
        denied: Boolean = false,
        listed: Set<String> = rows.mapTo(HashSet()) { it.itemId },
        count: Int = 0,
        older: List<Row> = emptyList(),
        store: Boolean = true,
        caught: Set<String>? = null,
        fresh: () -> Boolean = { true },
    ): Boolean {
        if (service.databaseBackend == null) return true
        val reader = service.accounts.firstOrNull { it.uuid == account }
        val boot = boot.takeIf { it >= 0 }
        // Not cancellable: the reply was confirmed, so the stored copy must follow it.
        return withContext(NonCancellable + executor.asCoroutineDispatcher()) {
            // The pair's unread items after this write; null when they stay as they are.
            var unread: Set<String>? = null
            var alerts = emptyList<Row>()
            val stored = guarded {
                val db = service.databaseBackend.writableDatabase
                db.beginTransaction()
                try {
                    // A queued write can run after its account was disabled, removed or blocked the publisher.
                    val exists = db.rawQuery("SELECT 1 FROM ${Account.TABLENAME} WHERE ${Account.UUID} = ?", arrayOf(account)).use { it.moveToFirst() }
                    val valid = exists && reader?.isConnectionEnabled == true && blocks.keys.none { it.covers(account, publisher, null) }
                    val kept = if (valid) rows.filterNot { hidesItem(account, publisher, it.itemId) } else emptyList()
                    if (store) {
                        // Removed by item ID: two writes can share a millisecond. A page holds at most 20 items.
                        db.execSQL(
                            "DELETE FROM $POST WHERE account_uuid = ? AND publisher = ?" +
                                " AND item_id NOT IN (${kept.joinToString { "?" }})",
                            arrayOf<Any?>(account, publisher, *kept.map { it.itemId }.toTypedArray()),
                        )
                        val held = holders(account, publisher, null)
                        for (row in kept) {
                            // A row a viewer still reads stays undisplayable: the viewer settles it.
                            val at = held[row.itemId] ?: boot
                            db.execSQL(
                                "INSERT OR IGNORE INTO $POST (account_uuid, publisher, item_id, atom_id, title, body," +
                                    " sort_at, edited, revision, format, rich, validated_at, validated_elapsed, validated_boot) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                                arrayOf<Any?>(account, publisher, row.itemId, row.atomId, row.title, row.body, row.sortAt, if (row.edited) 1 else 0, row.revision, row.format, row.rich, now, elapsed, at),
                            )
                            db.execSQL(
                                "UPDATE $POST SET atom_id = ?, title = ?, body = ?, edited = ?, revision = ?, format = ?, rich = ?, validated_at = ?," +
                                    " validated_elapsed = ?, validated_boot = ? WHERE account_uuid = ? AND publisher = ? AND item_id = ?",
                                arrayOf<Any?>(row.atomId, row.title, row.body, if (row.edited) 1 else 0, row.revision, row.format, row.rich, now, elapsed, at, account, publisher, row.itemId),
                            )
                        }
                        // By the clock, not [now]: a read sent later may already have stored a later validation.
                        val clock = System.currentTimeMillis()
                        db.execSQL(
                            "DELETE FROM $POST WHERE validated_at <= ? OR validated_at > ? OR sort_at > validated_at",
                            arrayOf<Any?>(clock - LIFETIME, maxOf(now, clock)),
                        )
                        db.execSQL(
                            "DELETE FROM $POST WHERE rowid IN (SELECT p.rowid FROM $POST p JOIN" +
                                " (SELECT account_uuid AS a, publisher AS b FROM $POST GROUP BY a, b" +
                                " ORDER BY MAX(validated_at) DESC LIMIT -1 OFFSET $MAX_PAGES) old" +
                                " ON p.account_uuid = old.a AND p.publisher = old.b)",
                        )
                    }
                    // A disabled or blocked reader keeps its unread rows: they count again once it is back.
                    // A reply to a request sent before the follow was stored takes no baseline: a later read does.
                    val mayBaseline = followWritesAtSend == null || followWritesAtSend == (followWrites[account to publisher] ?: 0)
                    // A denial suspends them too, so they do not count again before a page read settles them.
                    if (exists && denied) {
                        // Access can come back: the unread rows are kept, but not counted until a page read settles them.
                        db.execSQL(
                            "INSERT OR IGNORE INTO $UNREAD (account_uuid, publisher, item_id)" +
                                " SELECT account_uuid, publisher, '$SUSPENDED' FROM $UNREAD WHERE account_uuid = ? AND publisher = ?",
                            arrayOf(account, publisher),
                        )
                        unread = emptySet()
                    } else if (valid) {
                        val news = kept + older.filterNot { hidesItem(account, publisher, it.itemId) }
                        val counted = recount(db, account, publisher, news.map { it.itemId }, listed, count >= PAGE_SIZE, reader?.jid?.asBareJid()?.toString(), now, mayBaseline)
                        unread = counted
                        // Nor is it observed: a post it lists may first turn unread later.
                        if (mayBaseline) alerts = observe(db, account, publisher, news, counted)
                    }
                } catch (e: Throwable) {
                    db.endTransaction()
                    throw e
                }
                // A reconnect rolls all of it back until the commit, and waits for one that began.
                val current = synchronized(gate(account)) {
                    try {
                        ((caught == null || caughtUp[account] === caught) && fresh()).also { if (it) db.setTransactionSuccessful() }
                    } finally {
                        db.endTransaction()
                    }
                }
                if (!current) return@guarded
                unread?.let { items -> setUnread(account, publisher, items) { it in items } }
                if (reader != null && alerts.isNotEmpty()) BlogAlerts.post(service, reader, publisher, alerts)
                // Only a failed publisher invalidation is superseded; a denied item stays hidden.
                if (store) hidden.removeAll { it.account == account && it.publisher == publisher && !it.domain && it.item == null }
            }
            if (stored == null && store) invalidate(account, publisher, domain = false, item = null)
            stored != null
        }
    }

    /**
     * Before a read that may revalidate the stored copy (one item, or the whole page): marks it with
     * [token], from [token], so it is not displayable and a crash or an unfinished delete after a
     * denial cannot bring it back. False when the mark could not be written; the caller then does not
     * send the read. An [item] read holds that row until its own [refinalize] or [deny]: a page read
     * neither makes it displayable nor restores it.
     */
    suspend fun prepare(account: String, publisher: String, token: Int, item: String? = null): Boolean =
        mark(account, publisher, item, from = boot, to = token) {
            if (item != null) viewers.getOrPut(Triple(account, publisher, item)) { ArrayList() } += token
        }

    /** After a read that confirmed nothing: the rows [prepare] marked with [token] are displayable again until their original expiry. */
    suspend fun refinalize(account: String, publisher: String, token: Int, item: String? = null) {
        mark(account, publisher, item, from = token, to = boot) {
            val key = Triple(account, publisher, item ?: return@mark)
            viewers[key]?.let { if (it.remove(token) && it.isEmpty()) viewers -= key }
        }
    }

    /** A mark for one [prepare]: its own, so another operation's failure never restores the rows it marked. */
    fun token(): Int = marks.incrementAndGet()

    /** A confirmed viewer denial: removes exactly this item of the reader's copy and hides it from this process. */
    suspend fun deny(account: String, publisher: String, item: String) {
        hidden += Hidden(account, publisher, domain = false, item = item)
        withContext(NonCancellable + executor.asCoroutineDispatcher()) {
            viewers -= Triple(account, publisher, item)
            invalidate(account, publisher, domain = false, item = item)
            // A failed delete keeps the row, and the post stays counted until a reread settles it.
            service.databaseBackend?.let { backend ->
                guarded {
                    backend.writableDatabase.execSQL("DELETE FROM $UNREAD WHERE account_uuid = ? AND publisher = ? AND item_id = ?", arrayOf(account, publisher, item))
                    setUnread(account, publisher) { it != item }
                }
            }
        }
    }

    /** For `XmppConnectionService.removeBlockedConversations`: a bare JID blocks that publisher, a domain every publisher on it. */
    fun blocked(account: String, address: Jid) {
        if (address.isFullJid) return
        // Before the queued delete: a page read or restored meanwhile must not be stored or shown.
        blocks[Hidden(account, address.toString(), domain = address.local == null, item = null)] = SystemClock.elapsedRealtime()
        if (service.databaseBackend == null) return
        executor.execute {
            invalidate(account, address.toString(), domain = address.local == null, item = null)
            cancelAlerts()
        }
    }

    /**
     * A block of [publisher] by [account] that this process recorded less than the connect timeout ago
     * and the server has not confirmed yet; once confirmed or older, `Contact.isBlocked` decides.
     */
    fun blockPending(account: Account, publisher: Jid): Boolean {
        val now = SystemClock.elapsedRealtime()
        return blocks.any { (block, at) -> now - at < Config.CONNECT_TIMEOUT * 1000L && block.covers(account.uuid, publisher.toString(), null) } &&
            account.xmppConnection?.getManager(BlockingManager::class.java)?.isBlocked(publisher) != true
    }

    /** Whether a read of the reader [account]'s copy of [publisher]'s page is running. Main thread. */
    internal fun reading(account: String, publisher: Jid): Boolean = (account to publisher.toString()) in reads

    /**
     * Reads the publisher's page under the reader [account] on [connection], writes it to storage and
     * hands it to every open feed. One read per reader and publisher: a caller during a running read
     * gets its outcome. The read runs in this cache's scope, so a cancelled caller only stops waiting.
     * False when the read or the storage write failed. Main thread.
     */
    internal suspend fun read(account: String, publisher: Jid, connection: XmppConnection): Boolean {
        val key = account to publisher.toString()
        // Lazy and immediate: started in place by its first caller, so a read finished at once is not left in the map.
        val running = reads[key] ?: scope.async(Dispatchers.Main.immediate, CoroutineStart.LAZY) {
            try {
                fetch(account, publisher, connection)
            } finally {
                reads.remove(key)
            }
        }.also { reads[key] = it }
        return running.await()
    }

    /**
     * Loads the stored follows once per process, on the database thread. False when that failed or
     * storage is not open yet; the next call tries again. Main thread.
     */
    suspend fun followsReady(): Boolean {
        if (followsLoaded) return true
        val load = followLoad ?: scope.async {
            try {
                val backend = service.databaseBackend ?: return@async false
                val stored = withContext(executor.asCoroutineDispatcher()) {
                    guarded {
                        val db = backend.readableDatabase
                        // Here, in order with the writes: a write queued before this load is already in storage.
                        db.rawQuery("SELECT account_uuid, publisher, item_id FROM $unsuspended", emptyArray()).use { c ->
                            while (c.moveToNext()) unreadItems[Triple(c.getString(0), c.getString(1), c.getString(2))] = true
                        }
                        db.rawQuery("SELECT account_uuid, publisher, followed, alerts FROM $FOLLOW", emptyArray()).use { c ->
                            buildMap<Pair<String, String>, Boolean> {
                                while (c.moveToNext()) {
                                    val key = c.getString(0) to c.getString(1)
                                    put(key, c.getInt(2) == 1)
                                    if (!c.isNull(3)) alertChoices[key] = c.getInt(3) == 1
                                }
                            }
                        }
                    }
                } ?: return@async false
                follows.putAll(stored)
                followsLoaded = true
                PreferenceManager.getDefaultSharedPreferences(service).registerOnSharedPreferenceChangeListener(globalAlerts)
                // An earlier process may have left notifications it did not get to remove.
                executor.execute { cancelAlerts() }
                true
            } finally {
                followLoad = null
            }
        }.also { followLoad = it }
        return load.await()
    }

    /** [followsReady] without waiting for it. Main thread. */
    fun loadFollows() {
        scope.launch { followsReady() }
    }

    /** Whether the reader [account] follows [publisher]; null until the follows are loaded. Reads snapshot state. */
    fun following(account: String, publisher: Jid): Boolean? =
        if (followsLoaded) follows[account to publisher.toString()] == true else null

    /** The publishers the reader [account] follows, by address; empty until the follows are loaded. Reads snapshot state. */
    fun followed(account: String): List<Jid> =
        follows.filter { (key, followed) -> followed && key.first == account }.map { Jid.ofOrInvalid(it.key.second) }.sortedBy { it.toString() }

    /**
     * The reader's choice: in memory at once, then stored on the database thread; an unfollow is
     * stored as `followed = 0`. Writes settle in order; once the latest has settled, memory holds the
     * last value stored. A follow that is still the latest choice then reads the author's page, when
     * the account is online. Main thread.
     */
    fun follow(account: Account, publisher: Jid, followed: Boolean) {
        val key = account.uuid to publisher.toString()
        if (key !in storedFollows) storedFollows[key] = follows[key]
        val choice = (choices[key] ?: 0) + 1
        choices[key] = choice
        follows[key] = followed
        scope.launch {
            val backend = service.databaseBackend
            val stored = backend != null && withContext(NonCancellable + executor.asCoroutineDispatcher()) {
                guarded {
                    val db = backend.writableDatabase
                    val args = arrayOf<Any>(key.first, key.second)
                    db.beginTransaction()
                    try {
                        db.execSQL("INSERT OR IGNORE INTO $FOLLOW (account_uuid, publisher, followed) VALUES (?, ?, ?)", args + (if (followed) 1 else 0))
                        // A change of choice drops the baseline, so a new follow takes a new one; a repeated choice keeps it.
                        db.execSQL(
                            "UPDATE $FOLLOW SET baseline_at = CASE WHEN followed = ? THEN baseline_at END, followed = ? WHERE account_uuid = ? AND publisher = ?",
                            arrayOf<Any>(if (followed) 1 else 0, if (followed) 1 else 0, *args),
                        )
                        if (!followed) {
                            db.execSQL("DELETE FROM $READ WHERE account_uuid = ? AND publisher = ?", args)
                            db.execSQL("DELETE FROM $UNREAD WHERE account_uuid = ? AND publisher = ?", args)
                            db.execSQL("DELETE FROM $SEEN WHERE account_uuid = ? AND publisher = ?", args)
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    followWrites.merge(key, 1, Int::plus)
                    if (!followed) setUnread(key.first, key.second) { false }
                }
            } != null
            if (stored) storedFollows[key] = followed
            // A later choice owns memory now; its own write settles it.
            if (choices[key] != choice) return@launch
            when {
                !stored -> {
                    val restored = storedFollows[key]
                    if (restored == null) follows.remove(key) else follows[key] = restored
                    // A stored follow whose read a later choice skipped reads now.
                    if (restored == true && ContactsFeedInput.allows(service, account.uuid, publisher, account.xmppConnection)) reread(account, publisher)
                }
                followed && ContactsFeedInput.allows(service, account.uuid, publisher, account.xmppConnection) -> reread(account, publisher)
            }
        }
    }

    /** Whether the reader [account] gets alerts for [publisher]'s posts; null for the global switch. Reads snapshot state. */
    fun alerts(account: String, publisher: Jid): Boolean? = alertChoices[account to publisher.toString()]

    /** Stores the reader's [alerts] choice for a followed [publisher], null for the global switch. Memory follows only a successful write. */
    fun setAlerts(account: Account, publisher: Jid, alerts: Boolean?) {
        val backend = service.databaseBackend ?: return
        val key = account.uuid to publisher.toString()
        executor.execute {
            guarded {
                backend.writableDatabase.execSQL(
                    "UPDATE $FOLLOW SET alerts = ? WHERE account_uuid = ? AND publisher = ?", arrayOf<Any?>(alerts?.let { if (it) 1 else 0 }, key.first, key.second),
                )
                if (alerts == null) alertChoices -= key else alertChoices[key] = alerts
                cancelAlerts()
            }
        }
    }

    /** Whether the reader [account]'s copy of [publisher]'s [item] is unread. Reads snapshot state. */
    fun unread(account: String, publisher: Jid, item: String): Boolean = unreadItems[Triple(account, publisher.toString(), item)] == true

    /**
     * Distinct unread posts (publisher and item) over [accounts], without blocked authors. Reads snapshot
     * state; the blocklist is not, so a caller recounts when it changes.
     */
    fun unreadCount(accounts: Collection<String>): Int {
        val readers = service.accounts.filter { it.uuid in accounts }.associateBy { it.uuid }
        return unreadItems.keys.filter { (account, publisher) ->
            val reader = readers[account] ?: return@filter false
            blocks.keys.none { it.covers(account, publisher, null) } &&
                reader.xmppConnection?.getManager(BlockingManager::class.java)?.isBlocked(Jid.ofOrInvalid(publisher)) != true
        }.mapTo(HashSet()) { it.second to it.third }.size
    }

    /**
     * Marks [publisher]'s [item] read under each of [accounts] that follows it, stored in order on the
     * database thread; a reader whose follow is no longer stored when the write runs is skipped alone.
     * Memory follows only a successful write. Main thread.
     */
    fun markRead(accounts: Collection<String>, publisher: Jid, item: String) {
        val author = publisher.toString()
        val readers = accounts.filter { follows[it to author] == true }
        val backend = service.databaseBackend
        if (readers.isEmpty() || backend == null) return
        val now = System.currentTimeMillis()
        executor.execute {
            guarded {
                val db = backend.writableDatabase
                db.beginTransaction()
                val written = try {
                    // The follow write may have failed, or the account been removed, since the mark was queued.
                    readers.filter { account ->
                        db.rawQuery(
                            "SELECT 1 FROM $FOLLOW WHERE account_uuid = ? AND publisher = ? AND followed = 1", arrayOf(account, author),
                        ).use { it.moveToFirst() }
                    }.onEach { account ->
                        db.execSQL(
                            "INSERT OR IGNORE INTO $READ (account_uuid, publisher, item_id, read_at) VALUES (?, ?, ?, ?)",
                            arrayOf<Any>(account, author, item, now),
                        )
                        db.execSQL("DELETE FROM $UNREAD WHERE account_uuid = ? AND publisher = ? AND item_id = ?", arrayOf(account, author, item))
                    }.also { db.setTransactionSuccessful() }
                } finally {
                    db.endTransaction()
                }
                written.forEach { setUnread(it, author) { id -> id != item } }
            }
        }
    }

    /**
     * From [BlogEvents], any thread: rereads the page the account caches for the publisher, or of a
     * followed author even without one, unless the event is to be ignored. Any [kind] but "items" can
     * mean a removed post, so the unread posts off the page are checked too.
     */
    internal fun event(account: Account, publisher: Jid, kind: String) {
        lastEvent = kind
        scope.launch {
            followsReady()
            val key = account.uuid to publisher.toString()
            if (!allows(account.uuid, publisher, account.xmppConnection)) return@launch
            // A page under a read is marked in storage, so the running read counts as the cached page.
            if (key in rereads || key in reads || follows[key] == true || key.second in cached(account.uuid, key.second)) {
                if (kind != "items") checks += key
                reread(account, publisher)
            }
        }
    }

    /**
     * From `AccountStateProcessor` when the account comes online: rereads its cached pages once, and
     * the followed authors it has no presence subscription to. A subscribed one sends its last item
     * on connect, and that event rereads it.
     */
    fun online(account: Account) {
        if (!Blogs.enabled) {
            if (service.databaseBackend != null) executor.execute { cancelAlerts() }
            return
        }
        // A new set, at once: a read still running for the old one, or its queued write, must not count for this connection.
        synchronized(gate(account.uuid)) { caughtUp[account.uuid] = HashSet() }
        operations.reconnected(account.uuid)
        scope.launch {
            followsReady()
            // Checked here, not by the caller: the account can go offline again before this runs.
            if (!account.isOnlineAndConnected) return@launch
            operations.online(account.uuid)
            // Also the reads still running: sent before this, they confirm nothing now. The connection object is reused.
            val running = reads.keys.filter { it.first == account.uuid }.map { it.second }
            val unsubscribed = followed(account.uuid).filter {
                account.roster.getContactFromContactList(it)?.getOption(Contact.Options.TO) != true
            }.map { it.toString() }
            for (publisher in (cached(account.uuid) + running + unsubscribed).take(MAX_PAGES)) {
                val address = Jid.ofOrInvalid(publisher)
                if (allows(account.uuid, address, account.xmppConnection)) reread(account, address)
            }
        }
    }

    private fun gate(account: String): Any = gates.getOrPut(account) { Any() }

    /** Whether a read of [publisher] may go out under [account] and be shown: by the feeds' check, or by an open author list's own. */
    private fun allows(account: String, publisher: Jid, connection: XmppConnection? = null): Boolean =
        ContactsFeedInput.allows(service, account, publisher, connection) ||
            (lists.any { it.key == BlogContact(account, publisher) } && AuthorPosts.allows(service, account, publisher, connection))

    /** The publishers (or only [publisher]) whose page the reader has in an open feed, an open author list or in storage. */
    private suspend fun cached(account: String, publisher: String? = null): Set<String> =
        feeds.flatMapTo(HashSet()) { it.cached(account) } +
            lists.filter { it.key.reader == account }.map { it.key.publisher.toString() } + fresh(account, System.currentTimeMillis(), publisher).orEmpty().map { it.publisher }

    /** One reread per key; a signal while its request runs schedules exactly one more, a signal before it is merged into it. */
    internal fun reread(account: Account, publisher: Jid) {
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

    /** Whether the reply to a request sent when [caught] and [denied] held is out of date: a reconnect or a denial came since. Then the page is read again. */
    private fun outdated(account: String, publisher: Jid, caught: Set<String>, denied: Int?): Boolean {
        val outdated = caughtUp[account] !== caught || denials[account to publisher.toString()] != denied
        if (outdated) readAgain(account, publisher)
        return outdated
    }

    /** Whether a request sent after the denied one, [order], was answered with posts: access may be back. */
    private fun contradicted(account: String, publisher: Jid, order: Int): Boolean =
        // Tokens are negative, so an absent one has no number to compare.
        confirmed[account to publisher.toString()]?.let { it > order } ?: false

    /** Also undoes the catch-up, so the next page read checks the unread posts off the page, which the denial suspended. */
    private fun countDenial(account: String, publisher: String) {
        denials.merge(account to publisher, 1, Int::plus)
        caughtUp[account]?.remove(publisher)
    }

    private fun readAgain(account: String, publisher: Jid) {
        service.accounts.firstOrNull { it.uuid == account }?.let { reread(it, publisher) }
    }

    private suspend fun fetch(account: String, publisher: Jid, connection: XmppConnection): Boolean {
        val author = publisher.toString()
        val key = BlogContact(account, publisher)
        // The live recheck as the request is sent: the account can go offline, or drop the contact, while this waits.
        val allowed = { allows(account, publisher, connection) }
        if (!allowed()) return true
        val token = token()
        var settled = false
        // Taken by this read as its request is sent; given back unless the page was applied.
        var check = false
        begin(account to author)
        try {
            if (!prepare(account, author, token)) return false
            // When the request is sent, on both clocks: the reply confirms the page as of then.
            var sentAt = 0L
            var sent = 0L
            var followWritesAtSend = 0
            var denialsAtSend: Int? = null
            var order = 0
            // The token of the catch-up read that listed each older post.
            val orders = HashMap<String, Int>()
            var caught = caughtUp.getOrPut(account) { HashSet() }
            val newest = permits.getOrPut(account) { Semaphore(4) }.withPermit {
                if (!allowed()) return@withPermit Read.Skipped
                sentAt = System.currentTimeMillis()
                sent = SystemClock.elapsedRealtime()
                followWritesAtSend = followWrites[account to author] ?: 0
                denialsAtSend = denials[account to author]
                order = token()
                caught = caughtUp.getOrPut(account) { HashSet() }
                check = checks.remove(account to author)
                readPage(connection, publisher, sentAt)
            }
            when (newest) {
                is Read.Items -> {
                    // Only a stored page uses the connection's first read up, so a failed catch-up runs again at the next one.
                    val first = author !in caught
                    val pageOrder = order
                    val catchesUp = first && newest.count >= PAGE_SIZE && caughtUp[account] === caught
                    val older = if (catchesUp) catchUp(account, publisher, connection, newest, caught, allowed, orders) { token().also { order = it } } ?: return false else Read.Items(emptyList())
                    // Before the checks: nothing may suspend between the last one and an incomplete reply's publication.
                    // Before the filter too: a whole list read can arrive meanwhile.
                    val keys = storedSortKeys(account, author)
                    // The whole list read the filter below goes by: a later one, while the write waits, leaves it out of date.
                    val whole = wholes[account to author]
                    // A denial after the first page takes that page back too.
                    val result = (if (older.denied) older else newest).without(account to author, pageOrder)
                    if (result.denied) countDenial(account, author)
                    if (!result.denied && outdated(account, publisher, caught, denialsAtSend)) return true
                    // A denial counts without the connection, and for a disabled or blocking reader too: their unread rows are suspended.
                    val applies = allowed() || result.denied
                    if (result.complete && !applies) {
                        // Nothing is added any more, but what the reply no longer lists is gone; the rest is refinalized below.
                        retain(account, author, result)
                        publish(key, Read.Removed(result.listed))
                        return true
                    }
                    if (!applies) return true
                    val posts = ordered(account, result.posts, keys)
                    val page = result.copy(posts = posts, order = pageOrder)
                    // Some items were not readable: storage keeps its copy and original expiry (refinalized below).
                    if (!result.complete) publish(key, page, sent)
                    settled = result.complete
                    fun rows(posts: List<ContactsFeed.Post>) =
                        posts.map { Row(author, it.link.id, it.atomId, it.text.title, it.text.body, it.published.toEpochMilli(), sentAt, edited = it.text.edited, revision = it.text.revision, format = it.text.format?.value, rich = it.text.rich) }
                    val stored = replace(
                        account, author, rows(posts + result.dropped), sentAt, sent, followWritesAtSend, result.denied,
                        result.listed, result.count, rows(older.posts.without(account to author, orders)), store = result.complete,
                        caught = caught.takeUnless { result.denied }, fresh = { result.denied || wholes[account to author] === whole },
                    )
                    // The write may have waited: the reply can be too old, or its reader or author gone.
                    if (!result.denied) {
                        // During the write: a denial then has deleted the page, or a whole list read discarded it.
                        val overtaken = wholes[account to author] !== whole
                        if (overtaken) readAgain(account, publisher)
                        if (overtaken || outdated(account, publisher, caught, denialsAtSend)) {
                            // The write may have been discarded, and the read's marks are then still there.
                            settled = false
                            return true
                        }
                        confirmed.merge(account to author, order, ::maxOf)
                    }
                    if (result.complete) when {
                        !allows(account, publisher) -> publish(key, Read.Removed(result.listed))
                        SystemClock.elapsedRealtime() - sent < LIFETIME -> publish(key, page, sent)
                    }
                    if (result.denied && contradicted(account, publisher, order)) readAgain(account, publisher)
                    if (stored && !result.denied) {
                        caught += author
                        if (first || check) scope.launch { checkOffPage(account, publisher, connection, caught, result.listed + older.listed) }
                        check = false
                    }
                    return stored
                }
                Read.Unsupported -> if (allowed()) publish(key, newest)
                Read.Skipped, is Read.Removed -> Unit
                null -> return false
            }
            return true
        } finally {
            end(account to author)
            if (check) checks += account to author
            if (!settled) withContext(NonCancellable) { refinalize(account, author, token) }
        }
    }

    /**
     * After a full newest [page] of a followed author whose first item is unknown (posts published while offline):
     * reads the newest 40, 60, 80, 100 until a reply's first item is known or it lists fewer than asked. The
     * unknown posts off the [page] with every item ID read, or the denial a read got; null when a read failed.
     * [sending] runs as each request is sent and gives its [token], which [orders] keeps for each post the reply lists.
     * A reconnect, which replaces [caught], ends it: the caller reads the page again.
     */
    private suspend fun catchUp(
        account: String, publisher: Jid, connection: XmppConnection, page: Read.Items, caught: Set<String>, allowed: () -> Boolean,
        orders: MutableMap<String, Int>, sending: () -> Int,
    ): Read.Items? {
        val posts = LinkedHashMap<String, ContactsFeed.Post>()
        val listed = HashSet<String>()
        var read = page
        var limit = PAGE_SIZE
        var order = 0
        while (true) {
            val (known, unknown) = news(account, publisher.toString(), read) ?: return null
            unknown.forEach {
                if (it.link.id !in page.listed) {
                    posts[it.link.id] = it
                    orders[it.link.id] = order
                }
            }
            listed += read.listed
            if (known || read.count < limit || limit >= MAX_HISTORY) return Read.Items(posts.values.toList(), listed = listed)
            limit += PAGE_SIZE
            read = permits.getOrPut(account) { Semaphore(4) }.withPermit {
                if (!allowed()) return@withPermit null
                if (caughtUp[account] !== caught) return@withPermit Read.Items(emptyList())
                order = sending()
                readPage(connection, publisher, System.currentTimeMillis(), limit)
            } as? Read.Items ?: return null
            if (read.denied) return read
        }
    }

    /**
     * Whether the reader knows the first item of [page], the oldest (stored, marked read, seen, or older than the
     * follow's baseline), and the posts it does not know. A known item after it proves nothing: a server can list
     * an edited post last. An author without a baseline has no news; null on a database error.
     */
    private suspend fun news(account: String, publisher: String, page: Read.Items): Pair<Boolean, List<ContactsFeed.Post>>? {
        val none = true to emptyList<ContactsFeed.Post>()
        if (service.databaseBackend == null) return none
        return withContext(executor.asCoroutineDispatcher()) {
            guarded {
                val db = service.databaseBackend.readableDatabase
                val baseline = db.rawQuery(
                    "SELECT baseline_at FROM $FOLLOW WHERE account_uuid = ? AND publisher = ? AND followed = 1 AND baseline_at IS NOT NULL", arrayOf(account, publisher),
                ).use { if (it.moveToFirst()) it.getLong(0) else return@guarded none }
                val known = listOf(POST, READ, SEEN).flatMapTo(HashSet()) { items(db, it, account, publisher) }
                val (before, after) = (page.posts + page.dropped).partition { it.published.toEpochMilli() <= baseline }
                val first = page.listed.firstOrNull()
                (first in known || before.any { it.link.id == first }) to after.filter { it.link.id !in known }
            }
        }
    }

    /** On the database thread: the item IDs [table] holds for the reader and publisher. */
    private fun items(db: SQLiteDatabase, table: String, account: String, publisher: String): Set<String> =
        db.rawQuery("SELECT item_id FROM $table WHERE account_uuid = ? AND publisher = ?", arrayOf(account, publisher))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    /**
     * Reads the reader's unread posts of [publisher] that are not [listed], one at a time: a post pushed
     * off the page stays unread, a removed or denied one goes. Any other outcome keeps it for the next check.
     */
    private suspend fun checkOffPage(account: String, publisher: Jid, connection: XmppConnection, caught: Set<String>, listed: Set<String>) {
        val author = publisher.toString()
        val items = unreadItems.keys.filter { it.first == account && it.second == author && it.third !in listed }.map { it.third }
        for (item in items) checking.getOrPut(account) { Mutex() }.withLock {
            // After a reconnect, its own newest page checks them all.
            if (!allows(account, publisher, connection) || caughtUp[account] !== caught) return
            // Read or removed while this waited.
            if (!unread(account, publisher, item)) return@withLock
            when (PostReader.read(connection, PostLink.Item(publisher, item))) {
                PostResult.Failure.Denied, PostResult.Failure.Unavailable -> deny(account, author, item)
                else -> Unit
            }
        }
    }

    /**
     * The newest [limit] items for an open author list, which alone keeps them: nothing is stored, counted or
     * alerted. A denial clears every copy. Runs in this cache's scope, so that also happens when the caller is
     * cancelled. Null when the read failed. Main thread.
     */
    internal suspend fun older(account: String, publisher: Jid, connection: XmppConnection, limit: Int, sending: (Int) -> Unit = {}): Read.Items? {
        val caller = currentCoroutineContext().job
        while (true) {
            val read = scope.async(Dispatchers.Main.immediate) {
                val key = account to publisher.toString()
                begin(key)
                try {
                    readOlder(account, publisher, connection, limit, caller, sending)
                } finally {
                    end(key)
                }
            }.await()
            // Asked again here, not in the cache's scope, so a cancelled caller never asks again.
            if (read != Read.Skipped) return read as? Read.Items
        }
    }

    /**
     * [Read.Skipped] when a reconnect came after the request was sent. One whose [caller] was cancelled before that is not sent.
     * [sending] gets the request's [token] as it is sent.
     */
    private suspend fun readOlder(account: String, publisher: Jid, connection: XmppConnection, limit: Int, caller: Job, sending: (Int) -> Unit): Read? {
        val allowed = { allows(account, publisher, connection) }
        val author = publisher.toString()
        val key = account to author
        var sentAt = 0L
        var sent = 0L
        var order = 0
        var denialsAtSend: Int? = null
        var caught = caughtUp.getOrPut(account) { HashSet() }
        val read = permits.getOrPut(account) { Semaphore(4) }.withPermit {
            sentAt = System.currentTimeMillis()
            sent = SystemClock.elapsedRealtime()
            order = token()
            denialsAtSend = denials[key]
            caught = caughtUp.getOrPut(account) { HashSet() }
            if (caller.isActive && allowed()) {
                sending(order)
                readPage(connection, publisher, sentAt, limit)
            } else null
        } as? Read.Items ?: return null
        if (read.denied) {
            countDenial(account, author)
            replace(account, author, emptyList(), sentAt, sent, denied = true)
            publish(BlogContact(account, publisher), if (allows(account, publisher)) read else Read.Removed(emptySet()), sent)
            if (contradicted(account, publisher, order)) readAgain(account, publisher)
            return read
        }
        // As it arrives: a page sent before it may be applied while this waits for the database.
        if (read.count < limit && order > (wholes[key]?.first ?: Int.MIN_VALUE)) wholes[key] = order to read.listed
        val keys = storedSortKeys(account, author)
        if (!allowed()) return null
        if (denials[key] != denialsAtSend) {
            readAgain(account, publisher)
            return null
        }
        if (caughtUp[account] !== caught) return Read.Skipped
        confirmed.merge(key, order, ::maxOf)
        return read.copy(posts = ordered(account, read.posts, keys), order = order)
    }

    private fun begin(key: Pair<String, String>) {
        running.merge(key, 1, Int::plus)
    }

    private fun end(key: Pair<String, String>) {
        if (running.merge(key, -1, Int::plus) != 0) return
        running -= key
        wholes -= key
    }

    /** Without the posts that a whole list read sent after the one that listed them, by [orders], no longer had. */
    private fun List<ContactsFeed.Post>.without(key: Pair<String, String>, orders: Map<String, Int>): List<ContactsFeed.Post> {
        val (order, later) = wholes[key] ?: return this
        return filter { it.link.id in later || (orders[it.link.id] ?: Int.MIN_VALUE) >= order }
    }

    /** Without the items that a whole list read sent after [order] no longer had: they were retracted since this was sent. */
    private fun Read.Items.without(key: Pair<String, String>, order: Int): Read.Items {
        val later = wholes[key]?.takeIf { it.first > order }?.second ?: return this
        return copy(posts = posts.filter { it.link.id in later }, dropped = dropped.filter { it.link.id in later }, listed = listed intersect later)
    }

    /**
     * The reader's stored copy keeps only the items [page] lists, as they are; if that fails, the whole copy is
     * invalidated. So do the unread rows, unless the page is full: it says nothing of the items off it.
     */
    private suspend fun retain(account: String, publisher: String, page: Read.Items) {
        if (service.databaseBackend == null) return
        val listed = page.listed
        val whole = page.count < PAGE_SIZE
        withContext(NonCancellable + executor.asCoroutineDispatcher()) {
            val removed = guarded {
                val db = service.databaseBackend.writableDatabase
                for (table in if (whole) listOf(POST, UNREAD) else listOf(POST)) {
                    db.execSQL(
                        // The suspension stays until a page read settles storage and memory together.
                        "DELETE FROM $table WHERE account_uuid = ? AND publisher = ? AND item_id != '$SUSPENDED'" +
                            " AND item_id NOT IN (${listed.joinToString { "?" }})",
                        arrayOf<Any?>(account, publisher, *listed.toTypedArray()),
                    )
                }
                if (whole) setUnread(account, publisher) { it in listed }
            }
            if (removed == null) invalidate(account, publisher, domain = false, item = null)
        }
    }

    /** The first sort keys stored for the reader's copy of [publisher], marked or not; empty without storage or on an error. */
    private suspend fun storedSortKeys(account: String, publisher: String): Map<String, Long> {
        if (service.databaseBackend == null) return emptyMap()
        return withContext(executor.asCoroutineDispatcher()) {
            guarded {
                service.databaseBackend.readableDatabase.rawQuery(
                    "SELECT item_id, sort_at FROM $POST WHERE account_uuid = ? AND publisher = ?", arrayOf(account, publisher),
                ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1)) } }
            }
        }.orEmpty()
    }

    private fun publish(key: BlogContact, read: Read, received: Long = SystemClock.elapsedRealtime()) {
        feeds.toList().forEach { it.apply(key, read, received) }
        lists.filter { it.key == key }.forEach { it.apply(read) }
    }

    /** Each post with its first sort key: from the service's map, else from storage, else the reply's time. */
    private fun ordered(account: String, posts: List<ContactsFeed.Post>, stored: Map<String, Long>) = posts.map { post ->
        post.copy(published = sortKeys.getOrPut(Triple(account, post.link.publisher.toString(), post.link.id)) {
            stored[post.link.id]?.let(Instant::ofEpochMilli) ?: post.published
        })
    }

    private suspend fun readPage(connection: XmppConnection, publisher: Jid, sentAt: Long, limit: Int = PAGE_SIZE): Read? = try {
        val request = Iq(Iq.Type.GET).apply {
            to = publisher
            addExtension(PubSub()).apply {
                addExtension(PubSub.ItemsWrapper()).apply {
                    setNode(MICROBLOG_NODE)
                    setMaxItems(limit)
                }
                addExtension(RsmSet()).apply {
                    addExtension(Max()).setMax(limit)
                    addExtension(Before())
                }
            }
        }
        val result = PostReader.send(connection, request)
        val items = result.getOnlyExtension(PubSub::class.java)
            ?.getOnlyExtension(PubSub.ItemsWrapper::class.java)
        // A stanza without a sender is from the user's own account (RFC 6120, 8.1.2.1).
        val from = result.from ?: service.accounts.firstOrNull { it.xmppConnection === connection }?.jid?.asBareJid()
        if (result.type != Iq.Type.RESULT || from != publisher || items?.node != MICROBLOG_NODE ||
            items.children.size > limit
        ) null else BlogMarkdown.reading(!PostReader.within(items, BlogMarkdown.SMALL)) { decodePage(publisher, items, sentAt, PAGE_BYTES * (limit / PAGE_SIZE)) }
    } catch (_: TimeoutCancellationException) {
        null
    } catch (_: TimeoutException) {
        null
    } catch (error: IqErrorException) {
        when (error.errorCondition) {
            is Condition.FeatureNotImplemented, is Condition.ServiceUnavailable,
            is Condition.RemoteServerNotFound -> Read.Unsupported
            else -> when (PostReader.failure(error)) {
                PostResult.Failure.Denied -> Read.Items(emptyList(), denied = true)
                PostResult.Failure.Unavailable -> Read.Items(emptyList(), denied = true, missing = true)
                else -> null
            }
        }
    }

    private fun decodePage(publisher: Jid, items: PubSub.ItemsWrapper, sentAt: Long, budget: Int): Read.Items {
        // Not after the validation, which is when the request was sent; milliseconds, as stored.
        val now = Instant.ofEpochMilli(sentAt)
        val ids = LinkedHashSet<String>()
        val sizes = HashMap<String, Int>()
        val whole = items.children.mapNotNull { child ->
            val item = child as? PubSub.Item ?: return@mapNotNull null
            val id = item.id?.takeIf { it.isNotEmpty() && it.length <= 1024 && ids.add(it) } ?: return@mapNotNull null
            val entry = item.children.singleOrNull()
                ?.takeIf { it.name == "entry" && it.namespace == PostReader.ATOM } ?: return@mapNotNull null
            // The Markdown is what is stored and what the author's limit counts (rich-plan Decision 10).
            val (text, bytes) = PostReader.bounded(entry) ?: return@mapNotNull null
            sizes[id] = bytes
            fun time(name: String) = entry.findChild(name, PostReader.ATOM)?.content?.let { timestamp ->
                try {
                    // The sort key is stored as epoch milliseconds, which Instant's range exceeds.
                    timestamp.takeIf { it.length <= 40 }?.let(Instant::parse)?.truncatedTo(ChronoUnit.MILLIS)?.coerceAtMost(now)?.also { it.toEpochMilli() } ?: now
                } catch (_: DateTimeParseException) {
                    now
                } catch (_: ArithmeticException) {
                    now
                }
            }
            val published = time("published") ?: time("updated") ?: now
            val atomId = entry.findChild("id", PostReader.ATOM)?.content?.trim()?.takeIf { it.isNotEmpty() && it.length <= 1024 }
            ContactsFeed.Post(PostLink.Item(publisher, id), text.copy(revision = BlogPublisher.revision(entry)), published, atomId)
            // Of posts with one date, the one the server lists later is the newer.
        }.asReversed().sortedByDescending { it.published }
        // From the newest post to the first that does not fit, so the posts kept have no gap.
        var remaining = budget
        val posts = whole.takeWhile { post ->
            remaining -= sizes.getValue(post.link.id)
            remaining >= 0
        }
        return Read.Items(
            posts, complete = posts.size == items.children.size, listed = ids, count = items.children.size,
            dropped = whole.drop(posts.size),
        )
    }

    private suspend fun mark(account: String, publisher: String, item: String?, from: Int, to: Int, viewer: () -> Unit = {}): Boolean {
        if (service.databaseBackend == null || boot < 0) return true
        return withContext(NonCancellable + executor.asCoroutineDispatcher()) {
            viewer()
            guarded {
                val db = service.databaseBackend.writableDatabase
                // A row a viewer still reads goes to that viewer's token, not to [to].
                for ((held, token) in holders(account, publisher, item)) {
                    db.execSQL(
                        "UPDATE $POST SET validated_boot = ? WHERE account_uuid = ? AND publisher = ? AND validated_boot = ? AND item_id = ?",
                        arrayOf<Any>(token, account, publisher, from, held),
                    )
                }
                db.execSQL(
                    "UPDATE $POST SET validated_boot = ? WHERE account_uuid = ? AND publisher = ? AND validated_boot = ?" +
                        if (item == null) "" else " AND item_id = ?",
                    listOfNotNull<Any>(to, account, publisher, from, item).toTypedArray(),
                )
            } != null
        }
    }

    /** On the database thread: the token holding each item (or only [item]) of the reader's copy that a viewer reads. */
    private fun holders(account: String, publisher: String, item: String?): Map<String, Int> =
        viewers.entries.filter { (key) -> key.first == account && key.second == publisher && (item == null || key.third == item) }
            .associate { (key, tokens) -> key.third to tokens.last() }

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

    /**
     * On the database thread, in [replace]'s transaction: the reader's unread items of a followed
     * [publisher]: the [items] without a read marker, and those already unread, unless this process hides
     * them or a page that is not [full] no longer lists them. A follow without a baseline marks every
     * [listed] item read and takes one (decision 1 of the read markers plan), only when [mayBaseline].
     */
    private fun recount(
        db: SQLiteDatabase, account: String, publisher: String, items: List<String>, listed: Set<String>, full: Boolean, own: String?, now: Long, mayBaseline: Boolean,
    ): Set<String> {
        val baseline = db.rawQuery(
            "SELECT baseline_at IS NOT NULL FROM $FOLLOW WHERE account_uuid = ? AND publisher = ? AND followed = 1", arrayOf(account, publisher),
        ).use { if (it.moveToFirst()) it.getInt(0) == 1 else null }
        // The account's own posts never are unread.
        if (baseline != true || publisher == own) {
            db.execSQL("DELETE FROM $UNREAD WHERE account_uuid = ? AND publisher = ?", arrayOf(account, publisher))
            if (baseline == null || publisher == own || !mayBaseline) return emptySet()
            for (item in listed) db.execSQL(
                "INSERT OR IGNORE INTO $READ (account_uuid, publisher, item_id, read_at) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(account, publisher, item, now),
            )
            db.execSQL("UPDATE $FOLLOW SET baseline_at = ? WHERE account_uuid = ? AND publisher = ?", arrayOf<Any>(now, account, publisher))
            return emptySet()
        }
        for (item in items(db, UNREAD, account, publisher)) if (item == SUSPENDED || hidesItem(account, publisher, item) || (!full && item !in listed)) {
            db.execSQL("DELETE FROM $UNREAD WHERE account_uuid = ? AND publisher = ? AND item_id = ?", arrayOf(account, publisher, item))
        }
        for (item in items) db.execSQL(
            "INSERT OR IGNORE INTO $UNREAD (account_uuid, publisher, item_id) SELECT ?, ?, ? WHERE NOT EXISTS" +
                " (SELECT 1 FROM $READ WHERE account_uuid = ? AND publisher = ? AND item_id = ?)",
            arrayOf(account, publisher, item, account, publisher, item),
        )
        return items(db, UNREAD, account, publisher)
    }

    /**
     * On the database thread, in [replace]'s transaction after [recount]: marks [rows] of a followed
     * [publisher]'s page seen by the reader, and returns those to alert for: the [unread] ones new to it,
     * unless another account alerted for them or the reader's choice is off.
     */
    private fun observe(db: SQLiteDatabase, account: String, publisher: String, rows: List<Row>, unread: Set<String>): List<Row> {
        val alerts = db.rawQuery(
            "SELECT $alertsOn FROM $FOLLOW WHERE account_uuid = ? AND publisher = ? AND followed = 1", arrayOf(account, publisher),
        ).use { if (it.moveToFirst()) it.getInt(0) == 1 else return emptyList() }
        return rows.filter { row ->
            val accounts = db.rawQuery("SELECT account_uuid, alerted FROM $SEEN WHERE publisher = ? AND item_id = ?", arrayOf(publisher, row.itemId))
                .use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1) == 1) } }
            if (account in accounts) return@filter false
            // Also when the open Blogs page or the missing permission then keeps it silent: no account shows it late.
            val alert = alerts && row.itemId in unread && accounts.values.none { it }
            db.execSQL(
                "INSERT INTO $SEEN (account_uuid, publisher, item_id, alerted) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(account, publisher, row.itemId, if (alert) 1 else 0),
            )
            alert
        }
    }

    /**
     * On the database thread: keeps only the notifications of posts still unread for an enabled reader whose
     * choice is on and who did not block the author. One whose own reader is no longer among them goes to another.
     */
    private fun cancelAlerts() = BlogAlerts.retain(service) { shown ->
        if (!Blogs.enabled) return@retain emptySet()
        val wanted = HashSet<String>()
        val moved = ArrayList<Pair<Account, Row>>()
        service.databaseBackend.readableDatabase.rawQuery(
            // The reader a notification opens under comes first, so it keeps it.
            "SELECT account_uuid, publisher, item_id, COALESCE(alerted, 0) AS own FROM $unsuspended JOIN $FOLLOW USING (account_uuid, publisher)" +
                " LEFT JOIN $SEEN USING (account_uuid, publisher, item_id) WHERE $alertsOn = 1 ORDER BY own DESC",
            emptyArray(),
        ).use { c ->
            while (c.moveToNext()) {
                val publisher = c.getString(1)
                val item = c.getString(2)
                val tag = BlogAlerts.tag(publisher, item)
                if (tag !in shown || tag in wanted || blocks.keys.any { it.covers(c.getString(0), publisher, null) }) continue
                val reader = service.accounts.firstOrNull { it.uuid == c.getString(0) && it.isConnectionEnabled } ?: continue
                wanted += tag
                if (c.getInt(3) == 0) moved += reader to Row(publisher, item, null, null, null, 0, 0)
            }
        }
        for ((reader, row) in moved) {
            // Its own copy's text, while that may be shown; without one the notification has no post text.
            val copy = displayable(reader.uuid, System.currentTimeMillis(), row.publisher)
                ?.firstOrNull { it.itemId == row.itemId && !hides(reader.uuid, it.publisher, it.itemId) }
            BlogAlerts.post(service, reader, row.publisher, listOf(copy ?: row), shown = true)
            guarded {
                val db = service.databaseBackend.writableDatabase
                db.execSQL("INSERT OR REPLACE INTO $SEEN (account_uuid, publisher, item_id, alerted) VALUES (?, ?, ?, 1)", arrayOf(reader.uuid, row.publisher, row.itemId))
                db.execSQL("UPDATE $SEEN SET alerted = 0 WHERE publisher = ? AND item_id = ? AND account_uuid != ?", arrayOf(row.publisher, row.itemId, reader.uuid))
            }
        }
        wanted
    }

    /** SQL: the [UNREAD] rows without those of an author whose last read was denied. */
    private val unsuspended = "(SELECT * FROM $UNREAD u WHERE NOT EXISTS (SELECT 1 FROM $UNREAD s" +
        " WHERE s.account_uuid = u.account_uuid AND s.publisher = u.publisher AND s.item_id = '$SUSPENDED'))"

    /** SQL: whether a [FOLLOW] row's posts alert. */
    private val alertsOn get() = "COALESCE(alerts, ${if (BlogAlerts.enabled(service)) 1 else 0})"

    /** After a stored change: the reader's unread items of [publisher] are those [keep] accepts of the ones in memory, plus [add]. */
    private fun setUnread(account: String, publisher: String, add: Collection<String> = emptyList(), keep: (String) -> Boolean) {
        val removed = unreadItems.keys.removeAll { it.first == account && it.second == publisher && !keep(it.third) }
        add.forEach { unreadItems[Triple(account, publisher, it)] = true }
        if (removed) cancelAlerts()
    }

    /** Whether this process must not show the item, even from memory. Reads snapshot state. */
    fun hidesItem(account: String, publisher: String, item: String): Boolean =
        hidden.any { it.item == item && it.account == account && it.publisher == publisher }

    private fun hides(account: String, publisher: String, item: String): Boolean =
        hidden.any { it.covers(account, publisher, item) } || blocks.keys.any { it.covers(account, publisher, item) }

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
        /** The most items one read asks for, in steps of [PAGE_SIZE]. */
        const val MAX_HISTORY = 100
        internal const val POST_BYTES = 32 * 1024
        private const val PAGE_BYTES = 256 * 1024
        // Negative, so a marked row is never displayable; from a random start, so an earlier process's mark is never restored.
        private val marks = AtomicInteger(Random.nextInt(Int.MIN_VALUE, Int.MIN_VALUE / 2))

        /** A first-sort-key map bounded to twice the items of [MAX_PAGES] full pages, oldest entry out first. */
        fun sortKeyMap(): MutableMap<Triple<String, String, String>, Instant> =
            object : LinkedHashMap<Triple<String, String, String>, Instant>() {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<String, String, String>, Instant>) =
                    size > 2 * MAX_PAGES * PAGE_SIZE
            }
    }
}
