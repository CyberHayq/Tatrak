package am.cyberhayq.chat.activity

import am.cyberhayq.chat.storage.media.supportDatabase
import android.app.Application
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class ActivitySchemaTest {
    @Test
    fun addsActivityAlongsideExistingHistoryAndRemovesRowsWithAnAccount() {
        SQLiteDatabase.create(null).use { db ->
            db.setForeignKeyConstraintsEnabled(true)
            db.execSQL("CREATE TABLE accounts (uuid TEXT PRIMARY KEY)")
            db.execSQL("CREATE TABLE messages (body TEXT)")
            db.execSQL("INSERT INTO accounts VALUES ('a'), ('b')")
            db.execSQL("INSERT INTO messages VALUES ('existing')")
            ActivityStore.createTable(supportDatabase(db))
            db.execSQL(
                "INSERT INTO tatrak_activity (token,account,address,invite,author,received) " +
                    "VALUES ('x','a','room@example.org',1,'alice@example.org',1)," +
                    " ('y','b','room@example.org',1,'alice@example.org',2)",
            )
            db.execSQL("DELETE FROM accounts WHERE uuid='a'")
            db.rawQuery("SELECT token FROM tatrak_activity", null).use {
                assertEquals(1, it.count)
                it.moveToFirst()
                assertEquals("y", it.getString(0))
            }
            db.rawQuery("SELECT body FROM messages", null).use {
                it.moveToFirst()
                assertEquals("existing", it.getString(0))
            }
        }
    }
}
