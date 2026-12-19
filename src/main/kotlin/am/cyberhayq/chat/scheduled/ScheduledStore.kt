package am.cyberhayq.chat.scheduled

import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Scheduled messages, one row each until it is handed over to the send path
 * (`knowledge/architecture/chat-screen.md`, Scheduled messages). Every write runs on the dispatcher thread;
 * the per-chat lists in memory let a chat snapshot read them without touching the table.
 */
class ScheduledStore(private val db: () -> SupportSQLiteDatabase) {

    data class Row(
        val uuid: String,
        val conversation: String,
        val mode: Int,
        val address: String,
        val body: String,
        val encryption: Int,
        val due: Long,
        val nextAttempt: Long,
        val attempts: Int,
        val created: Long,
        val state: Int,
        val reason: Int,
    )

    private val memory = ConcurrentHashMap<String, List<Row>>()

    /** The chat's rows in `due, created, rowid` order. */
    fun forConversation(conversation: String): List<Row> = memory[conversation].orEmpty()

    fun load() {
        val all = rows("1", emptyArray()).groupBy { it.conversation }
        memory.clear()
        memory.putAll(all)
    }

    fun insert(conversation: String, mode: Int, address: String, body: String, encryption: Int, due: Long, now: Long): Row {
        val uuid = UUID.randomUUID().toString()
        db().execSQL(
            "INSERT INTO $TABLE (uuid, conversation, mode, address, body, encryption, due, next_attempt, created)" +
                " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any>(uuid, conversation, mode, address, body, encryption, due, due, now),
        )
        refresh(conversation)
        return checkNotNull(get(uuid))
    }

    fun get(uuid: String): Row? = rows("uuid = ?", arrayOf(uuid)).firstOrNull()

    fun ready(now: Long): List<Row> = rows("state = $PENDING AND next_attempt <= ?", arrayOf(now))

    /** The earliest pending row still ahead; rows already due wait for a service start. */
    fun nextAlarm(now: Long): Row? = db().query(
        "SELECT $COLUMNS FROM $TABLE WHERE state = $PENDING AND next_attempt > ? ORDER BY next_attempt, rowid LIMIT 1",
        arrayOf<Any>(now),
    ).use { if (it.moveToFirst()) row(it) else null }

    fun claim(uuid: String) = update(uuid, "state = $PENDING", "state = $SENDING")

    fun block(uuid: String, reason: Int) = update(uuid, "1", "state = $BLOCKED, reason = $reason")

    /** Back to pending as it was: a wait for the connection counts no attempt. */
    fun release(uuid: String) = update(uuid, "1", "state = $PENDING")

    fun retry(uuid: String, nextAttempt: Long) =
        update(uuid, "1", "state = $PENDING, attempts = attempts + 1, next_attempt = ?", nextAttempt)

    /** Send now: only on the state and reason the user saw, never while the row is being handed over. */
    fun sendNow(uuid: String, now: Long, state: Int, reason: Int) =
        update(uuid, seen(state, reason), "state = $PENDING, reason = 0, attempts = 0, next_attempt = ?", now)

    /** Change time: as Send now. */
    fun reschedule(uuid: String, due: Long, state: Int, reason: Int) =
        update(uuid, seen(state, reason), "state = $PENDING, reason = 0, attempts = 0, due = ?, next_attempt = ?", due, due)

    /** Delete: as Send now. */
    fun delete(uuid: String, state: Int, reason: Int) = remove(uuid, seen(state, reason))

    // A row that changed after the user read it (a hand over that became unclear) needs a new decision.
    private fun seen(state: Int, reason: Int) = "state = $state AND reason = $reason AND state != $SENDING"

    /** After a hand over that left the message in the database. */
    fun handedOver(uuid: String) = remove(uuid, "state = $SENDING")

    /** Every row of the chat; returns the deleted uuids. */
    fun deleteForConversation(conversation: String): List<String> {
        val uuids = rows("conversation = ? AND state != $SENDING", arrayOf(conversation)).map { it.uuid }
        db().execSQL("DELETE FROM $TABLE WHERE conversation = ? AND state != $SENDING", arrayOf<Any>(conversation))
        refresh(conversation)
        return uuids
    }

    /** Start-up: a row left in state 1 may or may not have gone out, so the user decides. */
    fun recover(): List<Row> {
        val stuck = rows("state = $SENDING", emptyArray())
        stuck.forEach { block(it.uuid, BlockReason.HAND_OVER_UNCLEAR) }
        return stuck.mapNotNull { get(it.uuid) }
    }

    private fun update(uuid: String, condition: String, set: String, vararg args: Any) =
        change(uuid, condition, "UPDATE $TABLE SET $set", *args)

    private fun remove(uuid: String, condition: String) = change(uuid, condition, "DELETE FROM $TABLE")

    /** Runs [statement] on the row only when it meets [condition]; true when it did. */
    private fun change(uuid: String, condition: String, statement: String, vararg args: Any): Boolean {
        val db = db()
        val conversation: String?
        db.beginTransaction()
        try {
            conversation = db.query("SELECT conversation FROM $TABLE WHERE uuid = ? AND ($condition)", arrayOf<Any>(uuid))
                .use { if (it.moveToFirst()) it.getString(0) else null }
            if (conversation != null) db.execSQL("$statement WHERE uuid = ?", arrayOf(*args, uuid))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        conversation?.let(::refresh)
        return conversation != null
    }

    private fun refresh(conversation: String) {
        val rows = rows("conversation = ?", arrayOf(conversation))
        if (rows.isEmpty()) memory.remove(conversation) else memory[conversation] = rows
    }

    private fun rows(where: String, args: Array<Any>): List<Row> =
        db().query("SELECT $COLUMNS FROM $TABLE WHERE $where ORDER BY due, created, rowid", args).use { cursor ->
            buildList { while (cursor.moveToNext()) add(row(cursor)) }
        }

    private fun row(c: android.database.Cursor) = Row(
        c.getString(0), c.getString(1), c.getInt(2), c.getString(3), c.getString(4), c.getInt(5),
        c.getLong(6), c.getLong(7), c.getInt(8), c.getLong(9), c.getInt(10), c.getInt(11),
    )

    object BlockReason {
        const val UNAVAILABLE = 1 // archived chat or disabled account
        const val ENCRYPTION_CHANGED = 2
        const val CHAT_CHANGED = 3 // chat type or address
        const val TRUST_NEEDED = 4
        const val NETWORK_WAIT_RAN_OUT = 5
        const val NOT_PARTICIPANT = 6
        const val HAND_OVER_UNCLEAR = 7
    }

    companion object {
        const val TABLE = "tatrak_scheduled_message"
        const val PENDING = 0
        const val SENDING = 1
        const val BLOCKED = 2
        private const val COLUMNS =
            "uuid, conversation, mode, address, body, encryption, due, next_attempt, attempts, created, state, reason"

        @JvmStatic
        fun createTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE $TABLE (uuid TEXT PRIMARY KEY," +
                    " conversation TEXT NOT NULL REFERENCES conversations(uuid) ON DELETE CASCADE," +
                    " mode INTEGER NOT NULL, address TEXT NOT NULL, body TEXT NOT NULL, encryption INTEGER NOT NULL," +
                    " due INTEGER NOT NULL, next_attempt INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0," +
                    " created INTEGER NOT NULL, state INTEGER NOT NULL DEFAULT 0, reason INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL("CREATE INDEX ${TABLE}_next ON $TABLE(state, next_attempt)")
            db.execSQL("CREATE INDEX ${TABLE}_conv ON $TABLE(conversation, due)")
        }
    }
}
