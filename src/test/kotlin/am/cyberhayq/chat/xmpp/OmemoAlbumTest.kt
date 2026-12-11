package am.cyberhayq.chat.xmpp

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.persistance.DatabaseBackend
import im.conversations.android.xmpp.model.attach.AttachTo
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import im.conversations.android.xmpp.model.stanza.Message as Stanza
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], shadows = [OmemoAlbumTest.OpenDatabase::class, OmemoAlbumTest.Database::class])
class OmemoAlbumTest {
    @Implements(value = SQLiteOpenHelper::class, isInAndroidSdk = false)
    class OpenDatabase {
        @Implementation fun getReadableDatabase(): EncryptedDatabase = Shadow.newInstanceOf(EncryptedDatabase::class.java)
        @Implementation fun getWritableDatabase(): EncryptedDatabase = getReadableDatabase()
    }

    // Exercise the same SQL on platform SQLite; the SQLCipher native library runs on Android.
    @Implements(value = EncryptedDatabase::class, isInAndroidSdk = false)
    class Database {
        @Implementation fun rawQuery(sql: String, args: Array<String>) = sqlite.rawQuery(sql, args)
        @Implementation fun update(table: String, values: ContentValues, where: String, args: Array<String>) =
            sqlite.update(table, values, where, args)
        @Implementation fun execSQL(sql: String, args: Array<Any>) = sqlite.execSQL(sql, args)

        companion object {
            lateinit var sqlite: SQLiteDatabase
        }
    }

    private fun chat(id: String = "chat", mode: Int = Conversation.MODE_SINGLE) =
        Conversation(id, "Alice", null, "account", null, 0, Conversation.STATUS_AVAILABLE, mode, Conversation.Attributes.parse(null))

    private fun file(
        chat: Conversation,
        id: String,
        link: String? = null,
        time: Long = 1_000_000,
        extension: String = "jpg",
        encryption: Int = Message.ENCRYPTION_AXOLOTL,
        status: Int = Message.STATUS_RECEIVED,
    ): Message =
        Message(chat, "aesgcm://example.org/$id.$extension#${"ab".repeat(44)}", encryption, status).apply {
            remoteMsgId = id
            setOmemoAttachTo(link)
            fingerprint = "same-key"
            setTime(time)
        }

    @Test fun attachReaderDistinguishesMissingAndAmbiguousLinks() {
        val stanza = Stanza(Stanza.Type.CHAT)
        assertNull(OmemoAlbum.attachTo(stanza))
        stanza.addExtension(AttachTo("parent"))
        assertEquals("parent", OmemoAlbum.attachTo(stanza))
        stanza.addExtension(AttachTo("other"))
        assertEquals("", OmemoAlbum.attachTo(stanza))
    }

    @Test fun onlyMatchingPhotosAndVideosInOneToOneChatsCanJoin() {
        val chat = chat()
        val parent = file(chat, "parent")
        val part = file(chat, "child", "parent", time = parent.timeSent + 600_000, extension = "mp4")
        assertTrue(OmemoAlbum.canJoin(parent, part))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent", time = parent.timeSent + 600_001)))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent", time = parent.timeSent - 600_001)))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent", extension = "pdf")))
        assertFalse(OmemoAlbum.canJoin(file(chat, "parent", extension = "pdf"), part))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent", encryption = Message.ENCRYPTION_NONE)))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent", encryption = Message.ENCRYPTION_AXOLOTL_FAILED)))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent", status = Message.STATUS_SEND)))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat("another"), "child", "parent")))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent").apply { fingerprint = "other-key" }))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent").apply { fingerprint = null }))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent").apply { type = Message.TYPE_PRIVATE_FILE }))
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent").apply { parentUuid = "assigned" }))
        assertFalse(OmemoAlbum.canJoin(file(chat, "parent", "its-parent"), part))
        assertFalse(OmemoAlbum.canJoin(file(chat, "parent", ""), part))
        assertFalse(OmemoAlbum.canJoin(file(chat, "parent").apply { eraseContent() }, part))
        val room = chat(mode = Conversation.MODE_MULTI)
        assertFalse(OmemoAlbum.canJoin(file(room, "parent"), file(room, "child", "parent")))
        parent.children = listOf(part)
        assertFalse(OmemoAlbum.canJoin(parent, file(chat, "child", "parent")))
        parent.children = (1..9).map { file(chat, "photo-$it", "parent") }
        assertFalse(OmemoAlbum.canJoin(parent, part))
    }

    @Test fun lateParentRelinksStoredPartsByTimeThenArrivalAndPreventsReassignment() {
        val chat = chat()
        val parent = file(chat, "parent")
        val later = file(chat, "later", "parent", parent.timeSent + 1)
        val first = file(chat, "first", "parent")
        val second = file(chat, "second", "parent")
        val bad = file(chat, "bad", "parent").apply { fingerprint = "different" }
        val competitor = file(chat, "other-parent")
        val replay = file(chat, "first", "other-parent")
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = DatabaseBackend.isolated(context, "unused", byteArrayOf())
        SQLiteDatabase.create(null).use { sqlite ->
            Database.sqlite = sqlite
            val columns = parent.contentValues.keySet().joinToString(", ") {
                when (it) {
                    Message.STATUS, Message.ENCRYPTION, Message.TIME_SENT -> "$it INTEGER"
                    else -> "$it TEXT"
                }
            }
            sqlite.execSQL("CREATE TABLE messages ($columns, ${Message.SHARED_STORAGE})")
            for (part in listOf(later, first, second, bad)) {
                assertNull(OmemoAlbum.parentFor(database, chat, part))
                chat.add(part)
                sqlite.insertOrThrow(Message.TABLENAME, null, part.contentValues)
            }
            val staleDownload = database.getOmemoAlbumMessage(chat, "first", true, false)
            chat.add(parent)
            sqlite.insertOrThrow(Message.TABLENAME, null, parent.contentValues)
            assertEquals(listOf(later, first, second), OmemoAlbum.relink(database, chat, parent))
            assertEquals(listOf(first, second, later), parent.children)
            assertNull(chat.findMessageWithUuid(first.uuid))
            assertSame(bad, chat.findMessageWithUuid(bad.uuid))
            // A paged-out download may update its old Message object after the re-link.
            assertNull(staleDownload.parentUuid)
            assertTrue(database.updateMessage(staleDownload, true))
            val restored = database.getOmemoAlbumMessage(chat, "parent", true, false)
            assertEquals(listOf("first", "second", "later"), restored.children.map { it.messageId })
            assertTrue(restored.children.all { it.parentUuid == parent.uuid && it.encryption == Message.ENCRYPTION_AXOLOTL && it.fingerprint == parent.fingerprint })
            sqlite.insertOrThrow(Message.TABLENAME, null, competitor.contentValues)
            assertTrue(OmemoAlbum.isDuplicatePart(database, chat, replay))
            assertTrue(OmemoAlbum.relink(database, chat, parent).isEmpty())
        }
    }

    @Test fun retractingTheFirstFileHandsTheAlbumToTheNextPart() {
        val chat = chat()
        val parent = file(chat, "parent")
        val parts = listOf(file(chat, "a", "parent", parent.timeSent + 1), file(chat, "b", "parent", parent.timeSent + 2))
        val database = DatabaseBackend.isolated(ApplicationProvider.getApplicationContext<Application>(), "unused", byteArrayOf())
        SQLiteDatabase.create(null).use { sqlite ->
            Database.sqlite = sqlite
            val columns = parent.contentValues.keySet().joinToString(", ") {
                if (it == Message.STATUS || it == Message.ENCRYPTION || it == Message.TIME_SENT) "$it INTEGER" else "$it TEXT"
            }
            sqlite.execSQL("CREATE TABLE messages ($columns, ${Message.SHARED_STORAGE})")
            for (part in parts) { chat.add(part); sqlite.insertOrThrow(Message.TABLENAME, null, part.contentValues) }
            chat.add(parent)
            sqlite.insertOrThrow(Message.TABLENAME, null, parent.contentValues)
            assertEquals(parts, OmemoAlbum.relink(database, chat, parent))

            val head = OmemoAlbum.promoteNext(database, chat, parent)
            assertSame(parts[0], head)
            assertNull(head!!.parentUuid)
            assertEquals(listOf(parts[1]), head.children)
            assertTrue(parent.children.isEmpty())
            assertSame(head, chat.findMessageWithUuid(head.uuid))
            val stored = database.getOmemoAlbumMessage(chat, "a", true, false)
            assertEquals(listOf("b"), stored.children.map { it.messageId })
            assertNull(database.getOmemoAlbumMessage(chat, "parent", true, false).children.firstOrNull())
        }
    }
}
