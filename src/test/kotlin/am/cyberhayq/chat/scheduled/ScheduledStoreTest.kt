package am.cyberhayq.chat.scheduled

import am.cyberhayq.chat.storage.media.supportDatabase
import android.app.Application
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.persistance.DatabaseBackend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadow.api.Shadow
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], shadows = [OpenPlatformDatabase::class, PlatformDatabase::class])
class ScheduledStoreTest {
    private val sqlite = SQLiteDatabase.create(null).also {
        it.execSQL("PRAGMA foreign_keys = ON")
        PlatformDatabase.sqlite = it
    }
    private val backend = DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", ByteArray(0))
    private val encrypted = Shadow.newInstanceOf(EncryptedDatabase::class.java)

    @After fun close() = sqlite.close()

    private fun count(sql: String) = DatabaseUtils.longForQuery(sqlite, sql, null)

    private fun account(uuid: String) = sqlite.execSQL("INSERT INTO accounts (uuid, username, server) VALUES (?, 'u', 's')", arrayOf(uuid))

    private fun chat(uuid: String, account: String) =
        sqlite.execSQL("INSERT INTO conversations (uuid, accountUuid, contactJid, mode, status) VALUES (?, ?, 'bob@example.com', 0, 0)", arrayOf(uuid, account))

    @Test fun aFreshInstallHasTheTableAndItsIndexes() {
        backend.onCreate(encrypted)
        assertEquals(1, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'tatrak_scheduled_message'"))
        assertEquals(2, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name LIKE 'tatrak_scheduled_message_%'"))
    }

    @Test fun theUpgradeFrom65AddsTheTableAndKeepsTheData() {
        backend.onCreate(encrypted)
        sqlite.execSQL("DROP TABLE tatrak_scheduled_message") // the version 65 schema
        account("a")
        chat("c", "a")
        sqlite.execSQL("INSERT INTO messages (uuid, conversationUuid, body) VALUES ('m', 'c', 'kept')")
        backend.onUpgrade(encrypted, 65, 66)
        assertEquals("kept", DatabaseUtils.stringForQuery(sqlite, "SELECT body FROM messages WHERE uuid = 'm'", null))
        assertEquals(1, count("SELECT COUNT(*) FROM conversations"))
        val store = ScheduledStore { supportDatabase(sqlite) }
        store.insert("c", Conversation.MODE_SINGLE, "bob@example.com", "later", 0, 2_000, 1_000)
        assertEquals(1, count("SELECT COUNT(*) FROM tatrak_scheduled_message"))
        assertTrue(backend.hasMessageWithUuid("m"))
        assertFalse(backend.hasMessageWithUuid("missing"))
    }

    @Test fun deletingAnAccountDeletesItsScheduledMessages() {
        backend.onCreate(encrypted)
        account("a")
        account("other")
        chat("c", "a")
        chat("d", "other")
        val store = ScheduledStore { supportDatabase(sqlite) }
        store.insert("c", Conversation.MODE_SINGLE, "bob@example.com", "one", 0, 2_000, 1_000)
        store.insert("d", Conversation.MODE_SINGLE, "bob@example.com", "two", 0, 2_000, 1_000)
        sqlite.execSQL("DELETE FROM accounts WHERE uuid = 'a'")
        assertEquals(listOf("two"), sqlite.rawQuery("SELECT body FROM tatrak_scheduled_message", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        })
    }

    @Test fun theMemoryListFollowsEveryWrite() {
        backend.onCreate(encrypted)
        account("a")
        chat("c", "a")
        chat("d", "a")
        val store = ScheduledStore { supportDatabase(sqlite) }
        val late = store.insert("c", Conversation.MODE_SINGLE, "bob@example.com", "late", 0, 9_000, 1_000)
        val early = store.insert("c", Conversation.MODE_SINGLE, "bob@example.com", "early", 0, 5_000, 1_000)
        val other = store.insert("d", Conversation.MODE_SINGLE, "eve@example.com", "other", 0, 5_000, 1_000)
        assertEquals(listOf("early", "late"), store.forConversation("c").map { it.body })

        assertTrue(store.reschedule(late.uuid, 3_000, ScheduledStore.PENDING, 0))
        assertEquals(listOf(late.uuid, early.uuid), store.forConversation("c").map { it.uuid })
        assertEquals(3_000L, store.forConversation("c").first().nextAttempt)

        assertTrue(store.claim(early.uuid))
        assertFalse(store.claim(early.uuid))
        assertEquals(ScheduledStore.SENDING, store.forConversation("c")[1].state)
        assertFalse(store.delete(early.uuid, ScheduledStore.SENDING, 0))
        assertFalse(store.reschedule(early.uuid, 1, ScheduledStore.SENDING, 0))
        assertFalse(store.sendNow(early.uuid, 1, ScheduledStore.SENDING, 0))

        assertTrue(store.block(early.uuid, ScheduledStore.BlockReason.TRUST_NEEDED))
        assertEquals(ScheduledStore.BlockReason.TRUST_NEEDED, store.forConversation("c")[1].reason)
        assertTrue(store.retry(late.uuid, 4_000))
        assertEquals(1, store.forConversation("c").first().attempts)

        assertFalse(store.delete(early.uuid, ScheduledStore.BLOCKED, 0))
        assertTrue(store.delete(early.uuid, ScheduledStore.BLOCKED, ScheduledStore.BlockReason.TRUST_NEEDED))
        assertEquals(listOf("late"), store.forConversation("c").map { it.body })
        assertEquals(listOf(late.uuid), store.deleteForConversation("c"))
        assertTrue(store.forConversation("c").isEmpty())

        // A new process fills the memory from the table.
        val restarted = ScheduledStore { supportDatabase(sqlite) }
        assertTrue(restarted.forConversation("d").isEmpty())
        restarted.load()
        assertEquals(listOf(other.uuid), restarted.forConversation("d").map { it.uuid })
    }
}
