package am.cyberhayq.chat.ui.media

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
class AllChatsMediaTest {
    @Test fun filesOfEveryChatNewestFirst() {
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("CREATE TABLE messages(uuid TEXT, relativeFilePath TEXT, conversationUuid TEXT, type INTEGER, deleted INTEGER, timeSent INTEGER)")
            db.execSQL(
                "INSERT INTO messages VALUES" +
                    "('a-old','/a.jpg','chat-a',1,0,1)," +
                    "('b-new','/b.pdf','chat-b',2,0,3)," +
                    "('a-mid','/c.ogg','chat-a',5,0,2)," +
                    "('gone','/d.jpg','chat-a',1,1,4)," + // deleted
                    "('text',null,'chat-b',0,0,5)," + // no file
                    "('status','/e.jpg','chat-b',0,0,6)," + // not a file message type
                    "('fwd-old','/f.jpg','chat-a',1,0,0)," + // forwarded: listed once, by its newest message
                    "('fwd-new','/f.jpg','chat-b',1,0,7)",
            )
            val rows =
                db.rawQuery(allChatsFilesSql(), null).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(2)) }
                }
            assertEquals(listOf("fwd-new" to "chat-b", "b-new" to "chat-b", "a-mid" to "chat-a", "a-old" to "chat-a"), rows)
        }
    }

    /** The files of an album share a timeSent. */
    @Test fun filesOfAnAlbumKeepTheirOrder() {
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("CREATE TABLE messages(uuid TEXT, relativeFilePath TEXT, conversationUuid TEXT, type INTEGER, deleted INTEGER, timeSent INTEGER)")
            db.execSQL("INSERT INTO messages VALUES('1','/m.jpg','c',1,0,5),('2','/z.jpg','c',1,0,5),('3','/a.jpg','c',1,0,5)")
            val rows = db.rawQuery(allChatsFilesSql(), null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            assertEquals(listOf("3", "2", "1"), rows) // newest first
        }
    }

    /** The search under one account: no other account's files, and its own newest message of a file both have. */
    @Test fun filesOfOneAccount() {
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("CREATE TABLE messages(uuid TEXT, relativeFilePath TEXT, conversationUuid TEXT, type INTEGER, deleted INTEGER, timeSent INTEGER)")
            db.execSQL("CREATE TABLE conversations(uuid TEXT, accountUuid TEXT)")
            db.execSQL("INSERT INTO conversations VALUES('chat-a','one'),('chat-b','two')")
            db.execSQL("INSERT INTO messages VALUES('1','/a.jpg','chat-a',1,0,1),('2','/b.jpg','chat-b',1,0,2),('3','/c.jpg','chat-a',1,0,3),('4','/c.jpg','chat-b',1,0,4)")
            val rows = db.rawQuery(allChatsFilesSql(oneAccount = true), arrayOf("one")).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            assertEquals(listOf("3", "1"), rows)
        }
    }
}
