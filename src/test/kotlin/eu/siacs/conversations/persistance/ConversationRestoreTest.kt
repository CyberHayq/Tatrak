package eu.siacs.conversations.persistance

import am.cyberhayq.chat.scheduled.NoPushRenewal
import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.scheduled.TestAccount
import am.cyberhayq.chat.scheduled.TestApp
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversation.STATUS_ARCHIVED
import eu.siacs.conversations.entities.Conversation.STATUS_AVAILABLE
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.utils.SerialSingleThreadExecutor
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = TestApp::class,
    sdk = [35],
    shadows = [OpenPlatformDatabase::class, HistoryPagingTest.WritableDatabase::class],
)
class ConversationRestoreTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val backend = DatabaseBackend.isolated(app, "unused", byteArrayOf())
    private val first = TestAccount("first@example.org")
    private val second = TestAccount("second@example.org")
    private val db = SQLiteDatabase.create(null)

    @Before
    fun createSchema() {
        PlatformDatabase.sqlite = db
        backend.onCreate(Shadow.newInstanceOf(EncryptedDatabase::class.java))
    }

    @After
    fun closeDatabase() = db.close()

    private fun store(id: String, account: Account, created: Long, status: Int = STATUS_AVAILABLE, jid: String? = "$id@example.org") {
        val values = ContentValues().apply {
            put(Conversation.UUID, id)
            put(Conversation.ACCOUNT, account.uuid)
            put(Conversation.CONTACTJID, jid)
            put(Conversation.CREATED, created)
            put(Conversation.STATUS, status)
            put(Conversation.MODE, Conversation.MODE_SINGLE)
            put(Conversation.ATTRIBUTES, "{}")
        }
        db.insertOrThrow(Conversation.TABLENAME, null, values)
    }

    @Test
    fun queriesFilterAndOrderRowsAndReturnIndependentSnapshots() {
        assertTrue(backend.getConversations(STATUS_AVAILABLE).isEmpty())
        store("old", first, 1)
        assertEquals("old", backend.getConversations(STATUS_AVAILABLE).single().uuid)
        store("closed", second, 3, STATUS_ARCHIVED)
        store("missing", first, 4, jid = null)
        store("invalid", second, 5, jid = "@")
        store("tie-a", first, 2)
        store("tie-b", second, 2)
        store("new", second, 3)
        store("older-closed", first, 1, STATUS_ARCHIVED)

        val rows = backend.getConversations(STATUS_AVAILABLE)
        assertEquals(listOf(3L, 2L, 2L, 1L), rows.map { it.created })
        assertEquals(setOf("new", "tie-a", "tie-b", "old"), rows.map { it.uuid }.toSet())
        assertEquals(listOf("closed", "older-closed"), backend.getConversations(STATUS_ARCHIVED).map { it.uuid })

        val other = backend.getConversations(STATUS_AVAILABLE)
        val original = rows.toList()
        val snapshot = rows.iterator()
        rows.clear()
        assertTrue(rows.isEmpty())
        assertEquals(original, snapshot.asSequence().toList())
        assertEquals(original.map { it.uuid }.toSet(), other.map { it.uuid }.toSet())
    }

    // Keep the reader's roster and message work out of the synchronous restore.
    @Implements(value = SerialSingleThreadExecutor::class, isInAndroidSdk = false)
    class StopQueue {
        @Implementation fun execute(job: Runnable) = Unit
    }

    @Test
    @Config(shadows = [StopQueue::class, NoPushRenewal::class])
    fun restoreBindsAvailableChatsToTheirAccountsInTheSharedList() {
        store("old", first, 1)
        store("closed", first, 3, STATUS_ARCHIVED)
        store("new", second, 2)
        val service = object : XmppConnectionService() {
            init { attachBaseContext(app) }
        }
        service.databaseBackend = backend
        ReflectionHelpers.setField(service, "accounts", CopyOnWriteArrayList(listOf(first, second)))
        val shared = service.conversations
        assertTrue(shared is CopyOnWriteArrayList<*>)
        XmppConnectionService::class.java.getDeclaredMethod("restoreFromDatabase")
            .apply { isAccessible = true }
            .invoke(service)

        assertSame(shared, service.conversations)
        assertEquals(listOf("new", "old"), shared.map { it.uuid })
        assertSame(second, shared[0].account)
        assertSame(first, shared[1].account)
    }
}
