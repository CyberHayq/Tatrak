package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogReaderSchema.DRAFT
import android.database.Cursor
import android.util.Log
import eu.siacs.conversations.Config
import eu.siacs.conversations.services.XmppConnectionService
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteDatabase

/** An account's unsent posts and edits, and the one operation each may have in flight, in [DRAFT]. */
internal class BlogDrafts(private val service: XmppConnectionService) {
    /** A row as stored: [slot] is [NEW], a [replacement] or an item's [slot], [base] and [opEntry] are raw entries. */
    data class Draft(
        val account: String,
        val slot: String,
        val itemId: String,
        val atomId: String,
        val title: String,
        val body: String,
        val base: String? = null,
        val op: String? = null,
        val opState: String? = null,
        val opEntry: String? = null,
        val savedAt: Long,
        /** [PLAIN] for a draft saved before formatting existed, else [MARKDOWN]: [body] holds that form. */
        val markup: String = MARKDOWN,
        /** [AUTO], or the author's Post or Article choice. */
        val format: String = AUTO,
    )

    /** The draft in [slot]; null when there is none or it cannot be read. */
    suspend fun load(account: String, slot: String): Draft? = stored { read(it, BlogOperations.Key(account, slot)) }

    /** Every account's drafts, oldest first, null for one that cannot be read; null when none can. */
    suspend fun all(): Map<BlogOperations.Key, Draft?>? = stored { db ->
        val keys = db.rawQuery("SELECT account_uuid, slot FROM $DRAFT ORDER BY saved_at", emptyArray()).use { c ->
            buildList { while (c.moveToNext()) add(BlogOperations.Key(c.getString(0), c.getString(1))) }
        }
        // Each on its own: one that does not fit a cursor window must not hide the others.
        keys.associateWith { key ->
            try {
                read(db, key)
            } catch (e: RuntimeException) {
                Log.w(Config.LOGTAG, "blog draft", e)
                null
            }
        }
    }

    private fun read(db: SQLiteDatabase, key: BlogOperations.Key): Draft? = db.rawQuery(
        "SELECT account_uuid, slot, item_id, atom_id, title, body, base, op, op_state, op_entry, saved_at, markup, format FROM $DRAFT WHERE account_uuid = ? AND slot = ?",
        arrayOf(key.account, key.slot),
    ).use { c -> if (c.moveToFirst()) c.draft() else null }

    private fun Cursor.draft() = Draft(
        getString(0), getString(1), getString(2), getString(3), getString(4), getString(5),
        getString(6), getString(7), getString(8), getString(9), getLong(10), getString(11), getString(12),
    )

    /** False when the draft was not stored. */
    suspend fun save(draft: Draft): Boolean = stored { write(it, draft) } != null

    /** Stores [draft] in place of the one in [slot]; false when nothing changed. */
    suspend fun replace(slot: String, draft: Draft): Boolean = stored {
        it.beginTransaction()
        try {
            remove(it, draft.account, slot)
            write(it, draft)
            it.setTransactionSuccessful()
        } finally {
            it.endTransaction()
        }
    } != null

    /** False when the draft is still stored. */
    suspend fun delete(account: String, slot: String): Boolean = stored { remove(it, account, slot) } != null

    private fun write(db: SQLiteDatabase, draft: Draft) = db.execSQL(
        "INSERT OR REPLACE INTO $DRAFT (account_uuid, slot, item_id, atom_id, title, body, base, op, op_state, op_entry, saved_at, markup, format)" +
            " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        with(draft) { arrayOf<Any?>(account, slot, itemId, atomId, title, body, base, op, opState, opEntry, savedAt, markup, format) },
    )

    private fun remove(db: SQLiteDatabase, account: String, slot: String) =
        db.execSQL("DELETE FROM $DRAFT WHERE account_uuid = ? AND slot = ?", arrayOf<Any?>(account, slot))

    /** On the service's serial database writer, in the order of the calls and not cancellable: a draft on its way to storage gets there. */
    private suspend fun <T> stored(block: (SQLiteDatabase) -> T): T? =
        withContext(NonCancellable + service.blogFeedCache.executor.asCoroutineDispatcher()) {
            try {
                service.databaseBackend?.writableDatabase?.let(block)
            } catch (e: RuntimeException) {
                Log.w(Config.LOGTAG, "blog drafts", e)
                null
            }
        }

    companion object {
        /** The new post of an account. No item's slot can be this one: an item may have any ID. */
        const val NEW = "new"
        const val PLAIN = "plain"
        const val MARKDOWN = "markdown"
        const val AUTO = "auto"
        private const val ITEM = "item:"

        /** The place of the edit of [item], or of the new post. */
        fun slot(item: String?): String = if (item == null) NEW else ITEM + item

        /** The item ID behind [slot]; null for a new post. */
        fun item(slot: String): String? = if (slot.startsWith(ITEM)) slot.removePrefix(ITEM) else null

        /** A place of its own for the text of a deleted post that becomes a new one. */
        fun replacement(): String = "$NEW:${UUID.randomUUID()}"
    }
}
