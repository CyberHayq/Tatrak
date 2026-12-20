package eu.siacs.conversations.ui

import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.persistance.DatabaseBackend
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class, sdk = [35],
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class,
        OpenPlatformDatabase::class, SearchMediaTest.Queries::class],
)
class SearchMediaTest {
    @Implements(value = EncryptedDatabase::class, isInAndroidSdk = false)
    class Queries {
        @Implementation fun rawQuery(sql: String, args: Array<String>) = db.rawQuery(sql, args).also { count++ }

        companion object {
            lateinit var db: SQLiteDatabase
            var count = 0
        }
    }

    @Test fun searchBatchesNamesAndKeepsForwardedFilesInOrder() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
        val service = ReviewFlowsTest.TestService(app)
        service.databaseBackend = DatabaseBackend.isolated(app, "unused", byteArrayOf())
        FloatingBars.set(app, true)
        SQLiteDatabase.create(null).use { db ->
            Queries.db = db
            db.execSQL("CREATE TABLE conversations(uuid TEXT, accountUuid TEXT)")
            db.execSQL("INSERT INTO conversations VALUES ('a',?),('b',?)", arrayOf(service.a.uuid, service.b.uuid))
            db.execSQL("CREATE TABLE messages(uuid TEXT,relativeFilePath TEXT,conversationUuid TEXT,type INTEGER,deleted INTEGER,timeSent INTEGER,tatrak_file_name TEXT)")
            db.execSQL("CREATE INDEX message_file_path_index ON messages(relativeFilePath)")
            fun insert(chat: String, time: Int, path: String, name: String?): String {
                val key = UUID.randomUUID().toString()
                db.execSQL("INSERT INTO messages VALUES(?,?,?,2,0,?,?)", arrayOf<Any?>(key, path, chat, time, name))
                return key
            }
            insert("a", 0, "/photo.jpg", "original.jpg")
            insert("a", 1, "/photo.jpg", "later.jpg")
            for (i in 1..500) insert("a", i, "/$i.pdf", "Document $i.pdf")
            val latest = insert("a", 501, "/photo.jpg", null)
            insert("b", 502, "/other.pdf", null)
            insert("b", 503, "legacy.pdf", null)
            val search = SearchMedia(this)
            suspend fun load(account: String) = withTimeout(10000) {
                AccountFilter.select(app, account)
                search.reset(account)
                Queries.count = 0
                search.load(app, service)
                search.state.first { it.loaded }.items
            }
            val files = load(service.a.uuid)
            val queries = Queries.count
            assertEquals(latest, files.first().key)
            assertEquals(listOf("original.jpg") + (500 downTo 1).map { "Document $it.pdf" }, files.map { it.name })
            assertEquals(listOf("legacy.pdf", "other.pdf"), load(service.b.uuid).map { it.name })
            assertEquals("One list query and two name batches", 3, queries)
        }
    }
}
