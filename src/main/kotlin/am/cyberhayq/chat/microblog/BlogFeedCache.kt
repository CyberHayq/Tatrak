package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogReaderSchema.POST
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.mutableStateListOf
import eu.siacs.conversations.Config
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * The Contacts feed's stored pages in [POST], one copy per reader account and publisher. Runs on
 * the service's serial database writer, so a read never overtakes an earlier write. A row is
 * displayable only within [LIFETIME] of its validation on the monotonic clock of the same boot.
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

    // Snapshot state, so the feed redraws when a viewer denial hides one of its cards.
    private val hidden = mutableStateListOf<Hidden>()
    // shortcut: an unblock is not tracked, so an unblocked author is not stored or restored until restart; track unblocks if that matters.
    private val blocks: MutableSet<Hidden> = ConcurrentHashMap.newKeySet()

    /** Each item's first sort key, by (reader, publisher, item ID), for every Contacts feed of this service. Main thread only. */
    val sortKeys = sortKeyMap()

    // A reboot ends the process, so the boot is read once; -1 when unknown, and then nothing is restored.
    private val boot: Int by lazy {
        try {
            Settings.Global.getInt(service.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (e: RuntimeException) {
            -1
        }
    }

    /** The reader's rows validated within [LIFETIME] on this boot's monotonic clock, and not after [now] on the wall clock; null on a database error. */
    suspend fun fresh(account: String, now: Long): List<Row>? {
        val boot = boot
        if (service.databaseBackend == null || boot < 0) return emptyList()
        return withContext(executor.asCoroutineDispatcher()) {
            val elapsed = SystemClock.elapsedRealtime()
            guarded {
                service.databaseBackend.readableDatabase.rawQuery(
                    "SELECT publisher, item_id, atom_id, title, body, sort_at, validated_at, validated_elapsed FROM $POST" +
                        " WHERE account_uuid = ? AND validated_boot = ? AND validated_elapsed <= ? AND validated_elapsed > ?" +
                        " AND validated_at > ? AND validated_at <= ? AND sort_at <= validated_at",
                    arrayOf(account, boot.toString(), elapsed.toString(), (elapsed - LIFETIME).toString(), (now - LIFETIME).toString(), now.toString()),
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
     * copy, and an item this process hides is left out. Rows keep the sort key the caller gives.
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
                            "UPDATE $POST SET atom_id = ?, title = ?, body = ?, sort_at = ?, validated_at = ?," +
                                " validated_elapsed = ?, validated_boot = ? WHERE account_uuid = ? AND publisher = ? AND item_id = ?",
                            arrayOf<Any?>(row.atomId, row.title, row.body, row.sortAt, now, elapsed, boot, account, publisher, row.itemId),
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

        /** A first-sort-key map bounded to twice the items of [MAX_PAGES] full pages, oldest entry out first. */
        fun sortKeyMap(): MutableMap<Triple<String, String, String>, Instant> =
            object : LinkedHashMap<Triple<String, String, String>, Instant>() {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<String, String, String>, Instant>) =
                    size > 2 * MAX_PAGES * PAGE_SIZE
            }
    }
}
