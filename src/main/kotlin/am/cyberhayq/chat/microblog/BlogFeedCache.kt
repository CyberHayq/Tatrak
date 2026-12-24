package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogReaderSchema.FOLLOW
import am.cyberhayq.chat.microblog.BlogReaderSchema.POST
import am.cyberhayq.chat.microblog.BlogReaderSchema.READ
import am.cyberhayq.chat.microblog.BlogReaderSchema.SEEN
import am.cyberhayq.chat.microblog.BlogReaderSchema.UNREAD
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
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
        /**
         * [complete] is false when some item was skipped: unreadable, too large or malformed. [listed]: the valid item IDs of the reply.
         * [denied]: a confirmed denial, read as an empty page.
         */
        data class Items(
            val posts: List<ContactsFeed.Post>,
            val complete: Boolean = true,
            val listed: Set<String> = emptySet(),
            val denied: Boolean = false,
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
    /** The open feeds, which get every page read; weak, as a feed is never closed explicitly. */
    internal val feeds: MutableSet<ContactsFeed> = Collections.newSetFromMap(WeakHashMap())
    private val permits = HashMap<String, Semaphore>()
    // The running read per (reader, publisher), with the connection it reads on.
    private val reads = HashMap<Pair<String, String>, Pair<XmppConnection, Deferred<Boolean>>>()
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

    /** On the database thread: the rows of [fresh], with those this process [hides]. */
    private fun displayable(account: String, now: Long, publisher: String?): List<Row>? {
        val boot = boot
        if (boot < 0) return emptyList()
        val elapsed = SystemClock.elapsedRealtime()
        return guarded {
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
        followWritesAtSend: Int? = null,
        denied: Boolean = false,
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
                    val valid = reader?.isConnectionEnabled == true && blocks.keys.none { it.covers(account, publisher, null) } && db.rawQuery(
                        "SELECT 1 FROM ${Account.TABLENAME} WHERE ${Account.UUID} = ?", arrayOf(account),
                    ).use { it.moveToFirst() }
                    val kept = if (valid) rows.filterNot { hidesItem(account, publisher, it.itemId) } else emptyList()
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
                                " sort_at, validated_at, validated_elapsed, validated_boot) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                            arrayOf<Any?>(account, publisher, row.itemId, row.atomId, row.title, row.body, row.sortAt, now, elapsed, at),
                        )
                        db.execSQL(
                            "UPDATE $POST SET atom_id = ?, title = ?, body = ?, validated_at = ?," +
                                " validated_elapsed = ?, validated_boot = ? WHERE account_uuid = ? AND publisher = ? AND item_id = ?",
                            arrayOf<Any?>(row.atomId, row.title, row.body, now, elapsed, at, account, publisher, row.itemId),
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
                    // A disabled or blocked reader keeps its unread rows: they count again once it is back.
                    // A denial, or a reply to a request sent before the follow was stored, takes no baseline: a later read does.
                    val mayBaseline = !denied && (followWritesAtSend == null || followWritesAtSend == (followWrites[account to publisher] ?: 0))
                    if (valid) {
                        val counted = recount(db, account, publisher, kept.map { it.itemId }, reader?.jid?.asBareJid()?.toString(), now, mayBaseline)
                        unread = counted
                        // Nor is it observed: a post it lists may first turn unread later.
                        if (mayBaseline) alerts = observe(db, account, publisher, kept, counted)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                unread?.let { items -> setUnread(account, publisher, items) { it in items } }
                if (reader != null && alerts.isNotEmpty()) BlogAlerts.post(service, reader, publisher, alerts)
                // Only a failed publisher invalidation is superseded; a denied item stays hidden.
                hidden.removeAll { it.account == account && it.publisher == publisher && !it.domain && it.item == null }
            }
            if (stored == null) invalidate(account, publisher, domain = false, item = null)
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
        val running = reads[key]?.second ?: scope.async(Dispatchers.Main.immediate, CoroutineStart.LAZY) {
            try {
                fetch(account, publisher, connection)
            } finally {
                reads.remove(key)
            }
        }.also { reads[key] = connection to it }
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
                        db.rawQuery("SELECT account_uuid, publisher, item_id FROM $UNREAD", emptyArray()).use { c ->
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
     * followed author even without one, unless the event is to be ignored.
     */
    internal fun event(account: Account, publisher: Jid) {
        scope.launch {
            followsReady()
            val key = account.uuid to publisher.toString()
            if (!ContactsFeedInput.allows(service, account.uuid, publisher, account.xmppConnection)) return@launch
            // A page under a read is marked in storage, so the running read counts as the cached page.
            if (key in rereads || key in reads || follows[key] == true || key.second in cached(account.uuid, key.second)) reread(account, publisher)
        }
    }

    /**
     * From `AccountStateProcessor` when the account comes online: rereads its cached pages once, and
     * the followed authors it has no presence subscription to. A subscribed one sends its last item
     * on connect, and that event rereads it.
     */
    fun online(account: Account) {
        scope.launch {
            followsReady()
            // Checked here, not by the caller: the account can go offline again before this runs.
            if (!account.isOnlineAndConnected) return@launch
            // Also the reads still running on the old connection: their reply confirms nothing on this one.
            val running = reads.filter { (key, read) -> key.first == account.uuid && read.first !== account.xmppConnection }.keys.map { it.second }
            val unsubscribed = followed(account.uuid).filter {
                account.roster.getContactFromContactList(it)?.getOption(Contact.Options.TO) != true
            }.map { it.toString() }
            for (publisher in (cached(account.uuid) + running + unsubscribed).take(MAX_PAGES)) {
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
                    reads[key]?.second?.await()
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
        val token = token()
        var settled = false
        try {
            if (!prepare(account, author, token)) return false
            // When the request is sent, on both clocks: the reply confirms the page as of then.
            var sentAt = 0L
            var sent = 0L
            var followWritesAtSend = 0
            val result = permits.getOrPut(account) { Semaphore(4) }.withPermit {
                if (!allowed()) return@withPermit Read.Skipped
                sentAt = System.currentTimeMillis()
                sent = SystemClock.elapsedRealtime()
                followWritesAtSend = followWrites[account to author] ?: 0
                readPage(connection, publisher, sentAt)
            }
            when (result) {
                is Read.Items -> {
                    // Before the checks: nothing may suspend between the last one and an incomplete reply's publication.
                    val keys = storedSortKeys(account, author)
                    if (result.complete && !allowed()) {
                        // Nothing is added any more, but what the reply no longer lists is gone; the rest is refinalized below.
                        retain(account, author, result.listed)
                        publish(key, Read.Removed(result.listed))
                        return true
                    }
                    if (!allowed()) return true
                    val posts = ordered(account, result.posts, keys)
                    if (!result.complete) {
                        // Some items were not readable: storage keeps its copy and original expiry (refinalized below).
                        publish(key, result.copy(posts = posts), sent)
                        // What the reply no longer lists is gone, so it is no longer unread; the unreadable items keep their state.
                        retain(account, author, result.listed, posts = false)
                        return true
                    }
                    settled = true
                    val rows = posts.map { Row(author, it.link.id, it.atomId, it.text.title, it.text.body, it.published.toEpochMilli(), sentAt) }
                    val stored = replace(account, author, rows, sentAt, sent, followWritesAtSend, result.denied)
                    // The write may have waited: the reply can be too old, or its reader or author gone.
                    when {
                        !ContactsFeedInput.allows(service, account, publisher) -> publish(key, Read.Removed(result.listed))
                        SystemClock.elapsedRealtime() - sent < LIFETIME -> publish(key, Read.Items(posts), sent)
                    }
                    return stored
                }
                Read.Unsupported -> if (allowed()) publish(key, result)
                Read.Skipped, is Read.Removed -> Unit
                null -> return false
            }
            return true
        } finally {
            if (!settled) withContext(NonCancellable) { refinalize(account, author, token) }
        }
    }

    /**
     * The reader's stored copy keeps only the [listed] items, as they are; if that fails, the whole copy is invalidated.
     * Without [posts], only the unread rows are trimmed.
     */
    private suspend fun retain(account: String, publisher: String, listed: Set<String>, posts: Boolean = true) {
        if (service.databaseBackend == null) return
        withContext(NonCancellable + executor.asCoroutineDispatcher()) {
            val removed = guarded {
                val db = service.databaseBackend.writableDatabase
                for (table in if (posts) listOf(POST, UNREAD) else listOf(UNREAD)) {
                    db.execSQL(
                        "DELETE FROM $table WHERE account_uuid = ? AND publisher = ? AND item_id NOT IN (${listed.joinToString { "?" }})",
                        arrayOf<Any?>(account, publisher, *listed.toTypedArray()),
                    )
                }
                setUnread(account, publisher) { it in listed }
            }
            if (removed == null && posts) invalidate(account, publisher, domain = false, item = null)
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
    }

    /** Each post with its first sort key: from the service's map, else from storage, else the reply's time. */
    private fun ordered(account: String, posts: List<ContactsFeed.Post>, stored: Map<String, Long>) = posts.map { post ->
        post.copy(published = sortKeys.getOrPut(Triple(account, post.link.publisher.toString(), post.link.id)) {
            stored[post.link.id]?.let(Instant::ofEpochMilli) ?: post.published
        })
    }

    private suspend fun readPage(connection: XmppConnection, publisher: Jid, sentAt: Long): Read? = try {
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
        ) null else decodePage(publisher, items, sentAt)
    } catch (_: TimeoutCancellationException) {
        null
    } catch (_: TimeoutException) {
        null
    } catch (error: IqErrorException) {
        when (error.errorCondition) {
            is Condition.FeatureNotImplemented, is Condition.ServiceUnavailable,
            is Condition.RemoteServerNotFound -> Read.Unsupported
            else -> when (PostReader.failure(error)) {
                PostResult.Failure.Denied, PostResult.Failure.Unavailable -> Read.Items(emptyList(), denied = true)
                else -> null
            }
        }
    }

    private fun decodePage(publisher: Jid, items: PubSub.ItemsWrapper, sentAt: Long): Read.Items {
        var remaining = PAGE_BYTES
        // Not after the validation, which is when the request was sent; milliseconds, as stored.
        val now = Instant.ofEpochMilli(sentAt)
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
     * On the database thread, in [replace]'s transaction: the unread items of the reader's newest page
     * of a followed [publisher], the [items] it keeps without a read marker. A follow without a baseline
     * marks them all read and takes one (decision 1 of the read markers plan), only when [mayBaseline].
     */
    private fun recount(db: SQLiteDatabase, account: String, publisher: String, items: List<String>, own: String?, now: Long, mayBaseline: Boolean): Set<String> {
        val baseline = db.rawQuery(
            "SELECT baseline_at IS NOT NULL FROM $FOLLOW WHERE account_uuid = ? AND publisher = ? AND followed = 1", arrayOf(account, publisher),
        ).use { if (it.moveToFirst()) it.getInt(0) == 1 else null }
        db.execSQL("DELETE FROM $UNREAD WHERE account_uuid = ? AND publisher = ?", arrayOf(account, publisher))
        // The account's own posts never are unread.
        if (baseline == null || publisher == own || (!baseline && !mayBaseline)) return emptySet()
        for (item in items) {
            if (baseline) {
                db.execSQL(
                    "INSERT INTO $UNREAD (account_uuid, publisher, item_id) SELECT ?, ?, ? WHERE NOT EXISTS" +
                        " (SELECT 1 FROM $READ WHERE account_uuid = ? AND publisher = ? AND item_id = ?)",
                    arrayOf(account, publisher, item, account, publisher, item),
                )
            } else {
                db.execSQL(
                    "INSERT OR IGNORE INTO $READ (account_uuid, publisher, item_id, read_at) VALUES (?, ?, ?, ?)",
                    arrayOf<Any>(account, publisher, item, now),
                )
            }
        }
        if (!baseline) db.execSQL("UPDATE $FOLLOW SET baseline_at = ? WHERE account_uuid = ? AND publisher = ?", arrayOf<Any>(now, account, publisher))
        return db.rawQuery("SELECT item_id FROM $UNREAD WHERE account_uuid = ? AND publisher = ?", arrayOf(account, publisher))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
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
        val wanted = HashSet<String>()
        val moved = ArrayList<Pair<Account, Row>>()
        service.databaseBackend.readableDatabase.rawQuery(
            // The reader a notification opens under comes first, so it keeps it.
            "SELECT account_uuid, publisher, item_id, COALESCE(alerted, 0) AS own FROM $UNREAD JOIN $FOLLOW USING (account_uuid, publisher)" +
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
        // shortcut: read state covers the newest 20 items, so an unread post pushed off that page loses it; older history (2e) can keep it.
        const val PAGE_SIZE = 20
        private const val POST_BYTES = 32 * 1024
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
