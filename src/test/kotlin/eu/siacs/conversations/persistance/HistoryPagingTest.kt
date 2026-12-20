package eu.siacs.conversations.persistance

import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.scheduled.TestAccount
import am.cyberhayq.chat.scheduled.TestApp
import am.cyberhayq.chat.xmpp.OmemoAlbum
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.xmpp.Jid
import net.zetetic.database.sqlcipher.SQLiteQueryBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = TestApp::class, sdk = [35], shadows = [OpenPlatformDatabase::class, PlatformDatabase::class])
class HistoryPagingTest {
    private val legacyIndex = "CREATE INDEX message_conversation_index ON messages(conversationUuid)"
    private val historyIndex = "CREATE INDEX message_conversation_index ON messages(conversationUuid, timeSent DESC)"

    @Test fun pairAcrossPages() = checkPages((1..100).map { if (it == 51) 50 else it })
    @Test fun threePagesOfTies() = checkPages(List(107) { 100 })
    @Test fun deletedBoundary() = checkPages(List(51) { 100 }, deleteFirst = true)

    @Test fun liveOrderSurvivesReload() = checkReload(archivePages = 0)
    @Test fun archivedPageOrderSurvivesReload() = checkReload(archivePages = 1)
    @Test fun tiesAcrossArchivePagesSurviveReload() = checkReload(archivePages = 2)

    private fun checkReload(archivePages: Int) {
        val account = TestAccount("alice@example.org").apply { online = false }
        val chat = Conversation("bob", account, Jid.of("bob@example.org"), Conversation.MODE_SINGLE)
        val backend = DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", byteArrayOf())
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            val columns = Message(chat, "fixture", Message.ENCRYPTION_NONE).contentValues.keySet()
                .joinToString { if (it == Message.TIME_SENT) "$it INTEGER" else "$it TEXT" }
            db.execSQL("CREATE TABLE messages ($columns, ${Message.SHARED_STORAGE})")
            db.execSQL(historyIndex)
            fun receive(body: String, time: Long, offset: Int? = null) {
                val message = Message(chat, body, Message.ENCRYPTION_NONE).apply { setTime(time) }
                if (offset == null) chat.add(message) else chat.prepend(offset, message)
                db.insertOrThrow(Message.TABLENAME, null, message.contentValues)
            }
            val archive = archivePages > 0
            if (archive) receive("later", 200)
            // Older MAM pages are prepended, with offsets starting at zero on each page.
            if (archivePages == 2) {
                receive("third", 100, 0)
                receive("fourth", 100, 1)
                chat.sort()
            }
            receive("first", 100, if (archive) 0 else null)
            receive("second", 100, if (archive) 1 else null)
            if (archive) chat.sort()
            val before = ArrayList<Message>().also { chat.populateWithMessages(it) }
            chat.clearMessages()
            assertEquals(before.map { it.body }, backend.getMessages(chat, 50).map { it.body })
        }
    }

    @Implements(value = EncryptedDatabase::class, isInAndroidSdk = false)
    class WritableDatabase {
        companion object {
            lateinit var lastQuery: Pair<String, Array<String>>
        }

        private val db get() = PlatformDatabase.sqlite
        @Implementation fun execSQL(sql: String) = db.execSQL(sql)
        @Implementation fun execSQL(sql: String, args: Array<Any>) = db.execSQL(sql, args)
        @Implementation fun rawQuery(sql: String, args: Array<String>) = db.rawQuery(sql, args)
        @Implementation fun query(table: String, columns: Array<String>?, where: String, args: Array<String>,
            group: String?, having: String?, order: String, limit: String): android.database.Cursor {
            val sql = SQLiteQueryBuilder.buildQueryString(false, table, columns, where, group, having, order, limit)
            lastQuery = sql to args
            return db.rawQuery(sql, args)
        }
        @Implementation fun beginTransaction() = db.beginTransaction()
        @Implementation fun setTransactionSuccessful() = db.setTransactionSuccessful()
        @Implementation fun endTransaction() = db.endTransaction()
        @Implementation fun insert(table: String, nullColumn: String?, values: ContentValues) =
            db.insertOrThrow(table, nullColumn, values)
        @Implementation fun update(table: String, values: ContentValues, where: String, args: Array<String>) =
            db.update(table, values, where, args)
    }

    private fun backend() = DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", byteArrayOf())
    private fun chat() = Conversation("chat", "bob", null, "a", Jid.of("bob@example.org"), 0,
        Conversation.STATUS_AVAILABLE, Conversation.MODE_SINGLE, Conversation.Attributes.parse(null))
    private fun Conversation.tied(body: String) = Message(this, body, Message.ENCRYPTION_NONE).apply { setTime(100) }

    private fun SQLiteDatabase.restoreLegacyIndex() {
        execSQL("DROP INDEX message_conversation_index")
        execSQL(legacyIndex)
    }

    private fun SQLiteDatabase.indexKeys() =
        rawQuery("PRAGMA index_xinfo(message_conversation_index)", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    if (cursor.getInt(5) == 1) add(cursor.getString(2) to cursor.getInt(3))
                }
            }
        }

    private fun SQLiteDatabase.checkHistoryIndex() {
        assertEquals(listOf("conversationUuid" to 0, "timeSent" to 1), indexKeys())
        assertEquals(68, DatabaseBackend.DATABASE_VERSION)
    }

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun freshHistoryPlansAfterAnalyze() = checkHistory(upgrade = false)

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun upgradeFrom67PreservesHistoryAndPlansAfterAnalyze() = checkHistory(upgrade = true)

    private fun checkHistory(upgrade: Boolean) {
        val backend = backend()
        val encrypted = Shadow.newInstanceOf(EncryptedDatabase::class.java)
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            backend.onCreate(encrypted)
            if (upgrade) db.restoreLegacyIndex()
            val chat = chat()
            db.insertOrThrow("conversations", null, chat.contentValues)
            val parent = chat.tied("parent").also { chat.add(it) }
            val child = chat.tied("child").apply { parentUuid = parent.uuid }
            val archive = chat.tied("archive").also { chat.prepend(0, it) }
            val older = chat.tied("older").apply { setTime(50) }
            val latest = chat.tied("latest").apply { setTime(200) }
            for (message in listOf(latest, archive, older, parent, child)) backend.createMessage(message)
            val other = chat.tied("other").contentValues.apply { put(Message.CONVERSATION, "other-chat") }
            db.insertOrThrow("messages", null, other)
            if (upgrade) backend.onUpgrade(encrypted, 67, 68)
            db.execSQL("ANALYZE")

            fun plan(sql: String, args: Array<String>) =
                db.rawQuery("EXPLAIN QUERY PLAN $sql", args).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(3)) }.joinToString()
                }
            fun checkPagePlan(predicate: String) {
                val (sql, args) = WritableDatabase.lastQuery
                assertTrue(sql, "INDEXED BY message_conversation_index" in sql)
                val detail = plan(sql, args)
                assertTrue(detail, "SEARCH messages USING INDEX message_conversation_index ($predicate)" in detail)
                assertTrue(detail, "USE TEMP B-TREE FOR ORDER BY" !in detail)
            }

            val reader = chat()
            val page = backend.getMessages(reader, 2)
            assertEquals(listOf(parent.uuid, latest.uuid), page.map { it.uuid })
            assertEquals(child.uuid, page.first().children.single().uuid)
            checkPagePlan("conversationUuid=?")
            page.forEachIndexed { index, message -> reader.prepend(index, message) }
            val previous = backend.getMessages(reader, 2, page.first().timeSent)
            assertEquals(listOf(older.uuid, archive.uuid), previous.map { it.uuid })
            checkPagePlan("conversationUuid=? AND timeSent<?")
            db.checkHistoryIndex()
            val count = "SELECT count(*) FROM messages WHERE conversationUuid=?"
            val args = arrayOf(chat.uuid)
            val detail = plan(count, args)
            assertTrue(detail, "USING COVERING INDEX message_conversation_index (conversationUuid=?)" in detail)
            db.rawQuery(count, args).use { assertTrue(it.moveToFirst()); assertEquals(5, it.getInt(0)) }
            db.rawQuery(count, arrayOf("other-chat")).use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
        }
    }

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun failedIndexCreationRollsBackWithUpgradeTransaction() {
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            // Missing timeSent makes CREATE INDEX fail after DROP inside the helper's transaction.
            db.execSQL("CREATE TABLE messages(conversationUuid TEXT)")
            db.execSQL(legacyIndex)
            db.execSQL("INSERT INTO messages VALUES ('chat')")
            val encrypted = Shadow.newInstanceOf(EncryptedDatabase::class.java)
            val failure = assertThrows(SQLiteException::class.java) {
                db.beginTransaction()
                try {
                    backend().onUpgrade(encrypted, 67, 68)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
            assertTrue(failure.message.orEmpty().contains("timeSent"))
            assertEquals(listOf("conversationUuid" to 0), db.indexKeys())
            db.rawQuery("SELECT conversationUuid FROM messages", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("chat", it.getString(0))
            }
        }
    }

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun upgradeFrom66KeepsLegacyOrderEvenAfterEdits() = checkLegacyOrder(68)

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun upgradeStoppingAt67KeepsLegacyIndexAndOrder() = checkLegacyOrder(67)

    private fun checkLegacyOrder(target: Int) {
        val backend = backend()
        val chat = chat()
        val encrypted = Shadow.newInstanceOf(EncryptedDatabase::class.java)
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            backend.onCreate(encrypted)
            db.restoreLegacyIndex()
            db.execSQL("DROP TRIGGER tatrak_message_order_insert")
            db.execSQL("DROP TRIGGER tatrak_message_order_update")
            db.execSQL("ALTER TABLE conversations DROP COLUMN tatrak_message_order")
            db.execSQL("ALTER TABLE messages DROP COLUMN tatrak_order_group")
            db.execSQL("ALTER TABLE messages DROP COLUMN tatrak_page_offset")
            db.insertOrThrow("conversations", null, chat.contentValues)
            for (body in listOf("old1", "old2")) {
                val values = chat.tied(body).contentValues
                values.remove("tatrak_order_group")
                values.remove("tatrak_page_offset")
                db.insertOrThrow("messages", null, values)
            }
            backend.onUpgrade(encrypted, 66, target)
            if (target == 67) assertEquals(listOf("conversationUuid" to 0), db.indexKeys())
            else db.checkHistoryIndex()
            val old = backend.getMessages(chat, 50)
            assertEquals(listOf("old2", "old1"), old.map { it.body })
            old.first().body = "edited"
            assertTrue(backend.updateMessage(old.first(), true))
            backend.createMessage(chat.tied("live").also { chat.add(it) })
            backend.createMessage(chat.tied("archive").also { chat.prepend(0, it) })
            val restored = backend.getMessages(chat, 50)
            assertTrue(backend.updateMessage(restored.first(), restored.first().uuid))
            assertTrue(backend.updateMessage(restored.last(), false))
            assertEquals(listOf("archive", "edited", "old1", "live"), backend.getMessages(chat, 50).map { it.body })
        }
    }

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun freshDatabaseKeepsTiesAcrossRestartAndLocalPages() {
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            val first = backend()
            first.onCreate(Shadow.newInstanceOf(EncryptedDatabase::class.java))
            val original = chat()
            db.insertOrThrow("conversations", null, original.contentValues)
            fun archive(backend: DatabaseBackend, chat: Conversation, range: IntRange) {
                range.forEachIndexed { offset, id ->
                    backend.createMessage(chat.tied("$id").also { chat.prepend(offset, it) })
                }
                chat.sort()
            }
            archive(first, original, 51..100)
            archive(first, original, 1..50)
            val live = original.tied("101").also { original.add(it) }
            first.createMessage(original.tied("102").also { original.add(it) })
            first.createMessage(live) // delayed asynchronous write

            val reopened = backend()
            val fresh = db.rawQuery("SELECT * FROM conversations", null).use {
                assertTrue(it.moveToFirst())
                Conversation.fromCursor(it)
            }
            assertEquals((53..102).map { "$it" }, reopened.getMessages(fresh, 50).map { it.body })
            archive(reopened, fresh, -4..0)
            reopened.createMessage(fresh.tied("103").also { fresh.add(it) })
            val earlyWrite = fresh.tied("104")
            reopened.createMessage(earlyWrite)
            fresh.add(earlyWrite)
            val reader = chat()
            val loaded = mutableListOf<String>()
            var page = reopened.getMessages(reader, 50)
            for (size in listOf(50, 50, 9)) {
                assertEquals(size, page.size)
                loaded.addAll(0, page.map { it.body })
                page.forEachIndexed { index, message -> reader.prepend(index, message) }
                page = reopened.getMessages(reader, 50, page.first().timeSent)
            }
            assertTrue(page.isEmpty())
            assertEquals((-4..104).map { "$it" }, loaded)
        }
    }

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun promotedChildAppendsAfterTies() = checkPromotion(relinked = false)

    @Test
    @Config(shadows = [WritableDatabase::class])
    fun promotedArchivePartLosesItsOldPagePosition() = checkPromotion(relinked = true)

    private fun checkPromotion(relinked: Boolean) {
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            val backend = backend()
            backend.onCreate(Shadow.newInstanceOf(EncryptedDatabase::class.java))
            val chat = chat()
            db.insertOrThrow("conversations", null, chat.contentValues)
            fun file(id: String) = Message(chat, id, Message.ENCRYPTION_AXOLOTL, Message.STATUS_RECEIVED)
                .apply { type = Message.TYPE_FILE; setTime(100) }
            val parent = file("parent")
            val head = file("head")
            val rest = listOf(file("b"), file("c")).onEach { it.parentUuid = parent.uuid }
            if (relinked) {
                chat.prepend(0, parent)
                chat.prepend(1, head)
                backend.createMessage(parent)
                backend.createMessage(head)
                assertTrue(backend.linkOmemoAlbumPart(head, parent))
                assertTrue(chat.remove(head))
            } else {
                chat.add(parent)
                backend.createMessage(parent)
                head.parentUuid = parent.uuid
                backend.createMessage(head)
            }
            rest.forEach { backend.createMessage(it) }
            parent.children = listOf(head) + rest
            backend.createMessage(chat.tied("peer").also { chat.add(it) })
            assertEquals(head, OmemoAlbum.promoteNext(backend, chat, parent))
            val before = ArrayList<Message>().also { chat.populateWithMessages(it) }.map { it.body }
            assertEquals(listOf("parent", "peer", "head"), before)

            val reopened = backend()
            val fresh = db.rawQuery("SELECT * FROM conversations", null).use {
                assertTrue(it.moveToFirst())
                Conversation.fromCursor(it)
            }
            val restored = reopened.getMessages(fresh, 50)
            assertEquals(before, restored.map { it.body })
            assertTrue(restored.first().children.isEmpty())
            assertEquals(rest.map { it.uuid }, restored.last().children.map { it.uuid })
            assertTrue(restored.last().children.all { it.parentUuid == head.uuid })
            assertEquals(0, head.contentValues.getAsInteger(Message.PAGE_OFFSET))
            db.rawQuery("SELECT tatrak_page_offset FROM messages WHERE uuid=?", arrayOf(head.uuid)).use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
            reopened.createMessage(fresh.tied("next").also { fresh.add(it) })
            assertEquals(before + "next", reopened.getMessages(fresh, 50).map { it.body })
        }
    }

    private fun checkPages(times: List<Int>, deleteFirst: Boolean = false) {
        val account = TestAccount("alice@example.org").apply { online = false }
        val chat = Conversation("bob", account, Jid.of("bob@example.org"), Conversation.MODE_SINGLE)
        val backend = DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", byteArrayOf())
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            val values = Message(chat, "fixture", Message.ENCRYPTION_NONE).contentValues
            val columns = values.keySet().joinToString { if (it == Message.TIME_SENT) "$it INTEGER" else "$it TEXT" }
            db.execSQL("CREATE TABLE messages ($columns, ${Message.SHARED_STORAGE})")
            db.execSQL(historyIndex)
            times.forEachIndexed { id, time ->
                values.put(Message.UUID, id.toString())
                values.put(Message.TIME_SENT, time)
                db.insertOrThrow(Message.TABLENAME, null, values)
            }
            values.put(Message.UUID, "child")
            values.put(Message.PARENT_UUID, "0")
            db.insertOrThrow(Message.TABLENAME, null, values)
            values.putNull(Message.PARENT_UUID)
            values.put(Message.UUID, "other")
            values.put(Message.CONVERSATION, "different-chat")
            db.insertOrThrow(Message.TABLENAME, null, values)
            var page = backend.getMessages(chat, 50)
            assertEquals(50, page.size)
            if (deleteFirst) db.delete("messages", "uuid=?", arrayOf(page.first().uuid))
            val loaded = mutableListOf<String>()
            while (page.isNotEmpty()) {
                assertEquals(minOf(50, times.size - loaded.size), page.size)
                page.find { it.uuid == "0" }?.let { assertEquals("child", it.children.single().uuid) }
                loaded.addAll(0, page.map { it.uuid })
                check(loaded.size <= times.size)
                page.forEachIndexed { index, message -> chat.prepend(index, message) }
                page = backend.getMessages(chat, 50, page.first().timeSent)
            }
            assertEquals(times.size, loaded.size)
            assertEquals(times.indices.reversed().sortedBy { times[it] }.map { it.toString() }, loaded)
        }
    }
}
