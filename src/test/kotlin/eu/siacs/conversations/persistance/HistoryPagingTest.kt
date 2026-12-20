package eu.siacs.conversations.persistance

import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.scheduled.TestAccount
import am.cyberhayq.chat.scheduled.TestApp
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.xmpp.Jid
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = TestApp::class, sdk = [35], shadows = [OpenPlatformDatabase::class, PlatformDatabase::class])
class HistoryPagingTest {
    @Test fun pairAcrossPages() = checkPages((1..100).map { if (it == 51) 50 else it })
    @Test fun threePagesOfTies() = checkPages(List(107) { 100 })
    @Test fun deletedBoundary() = checkPages(List(51) { 100 }, deleteFirst = true)

    private fun checkPages(times: List<Int>, deleteFirst: Boolean = false) {
        val account = TestAccount("alice@example.org").apply { online = false }
        val chat = Conversation("bob", account, Jid.of("bob@example.org"), Conversation.MODE_SINGLE)
        val backend = DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", byteArrayOf())
        SQLiteDatabase.create(null).use { db ->
            PlatformDatabase.sqlite = db
            val values = Message(chat, "fixture", Message.ENCRYPTION_NONE).contentValues
            val columns = values.keySet().joinToString { if (it == Message.TIME_SENT) "$it INTEGER" else "$it TEXT" }
            db.execSQL("CREATE TABLE messages ($columns, ${Message.SHARED_STORAGE})")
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
