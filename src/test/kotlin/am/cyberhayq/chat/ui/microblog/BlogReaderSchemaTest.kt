package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogReaderSchema.FOLLOW
import am.cyberhayq.chat.microblog.BlogReaderSchema.SEEN
import am.cyberhayq.chat.microblog.BlogReaderSchema.UNREAD
import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.scheduled.PlatformDatabase
import android.app.Application
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.xmpp.Jid
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], shadows = [OpenPlatformDatabase::class, PlatformDatabase::class])
class BlogReaderSchemaTest {
    @get:Rule val temp = TemporaryFolder()

    private val backend = DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", ByteArray(0))
    private val encrypted = Shadow.newInstanceOf(EncryptedDatabase::class.java)
    private lateinit var sqlite: SQLiteDatabase
    private val tables = listOf("tatrak_blog_follow", "tatrak_blog_post", "tatrak_blog_read")
    // An older schema lacks some of them: dropped before an upgrade from it.
    private val readerTables = tables + "tatrak_blog_unread" + "tatrak_blog_seen" + DRAFT

    @After
    fun close() {
        if (::sqlite.isInitialized) sqlite.close()
    }

    @Test
    fun newDatabaseCreatesTheAccountScopedBlogTables() {
        openDatabase()
        backend.onCreate(encrypted)

        assertBlogTables()
    }

    @Test
    fun upgradingAnExistingAccountPreservesItsMessagesAndAddsBlogTables() {
        openDatabase()
        backend.onCreate(encrypted)
        readerTables.forEach { sqlite.execSQL("DROP TABLE IF EXISTS $it") }
        val reader = account("alice")
        sqlite.execSQL(
            "INSERT INTO conversations (uuid, accountUuid, contactJid, mode, status) VALUES ('chat', ?, 'friend@example.com', 0, 0)",
            arrayOf(reader.uuid),
        )
        sqlite.execSQL("INSERT INTO messages (uuid, conversationUuid, body) VALUES ('old-message', 'chat', 'kept')")

        backend.onUpgrade(encrypted, 68, DatabaseBackend.DATABASE_VERSION)

        assertEquals("kept", scalar("SELECT body FROM messages WHERE uuid = 'old-message'"))
        assertBlogTables()
        assertEquals(listOf("validated_at", "validated_elapsed", "validated_boot"), columns().filter { it.startsWith("validated") })
        sqlite.execSQL("INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed) VALUES (?, 'blog@example.com', 1)", arrayOf(reader.uuid))
        assertEquals(1L, count("tatrak_blog_follow"))
    }

    @Test
    fun upgradingFrom69KeepsReaderStateAndLeavesStoredPostsWithoutAValidationClock() {
        val upgraded = temp.newFile("upgraded.db").path
        openDatabase(upgraded)
        backend.onCreate(encrypted)
        readerTables.forEach { sqlite.execSQL("DROP TABLE IF EXISTS $it") }
        backend.onUpgrade(encrypted, 68, 69)
        assertEquals(listOf("validated_at"), columns().filter { it.startsWith("validated") })
        val reader = account("alice")
        sqlite.execSQL(
            "INSERT INTO conversations (uuid, accountUuid, contactJid, mode, status) VALUES ('chat', ?, 'friend@example.com', 0, 0)",
            arrayOf(reader.uuid),
        )
        sqlite.execSQL("INSERT INTO messages (uuid, conversationUuid, body) VALUES ('old-message', 'chat', 'kept')")
        seedReader(reader, "legacy copy")

        backend.onUpgrade(encrypted, 69, DatabaseBackend.DATABASE_VERSION)

        assertEquals(listOf("validated_at", "validated_elapsed", "validated_boot"), columns().filter { it.startsWith("validated") })

        assertEquals("kept", scalar("SELECT body FROM messages WHERE uuid = 'old-message'"))
        assertEquals("legacy copy", scalar("SELECT body FROM tatrak_blog_post"))
        // No clock: the cache never shows this row again before a new read.
        assertEquals(1L, DatabaseUtils.longForQuery(
            sqlite, "SELECT COUNT(*) FROM tatrak_blog_post WHERE validated_elapsed IS NULL AND validated_boot IS NULL", null,
        ))
        assertEquals("1", scalar("SELECT followed FROM tatrak_blog_follow"))
        assertEquals("entry+1", scalar("SELECT item_id FROM tatrak_blog_read"))
        val upgradedSchema = schema()
        sqlite.close()

        openDatabase(temp.newFile("fresh.db").path)
        backend.onCreate(encrypted)
        assertEquals(upgradedSchema, schema())
    }

    @Test
    fun readerRecordsSurviveReopenAndRemovingCachedPostsDoesNotEraseReadMarkers() {
        val file = temp.newFile("reader.db")
        openDatabase(file.path)
        backend.onCreate(encrypted)
        assertBlogTables()
        val reader = account("alice")
        seedReader(reader, "first copy")

        sqlite.close()
        openDatabase(file.path)

        assertEquals("first copy", scalar("SELECT body FROM tatrak_blog_post"))
        assertEquals("1", scalar("SELECT followed FROM tatrak_blog_follow"))
        sqlite.execSQL("DELETE FROM tatrak_blog_post")
        assertEquals("entry+1", scalar("SELECT item_id FROM tatrak_blog_read"))
        assertEquals(1L, count("tatrak_blog_follow"))
    }

    @Test
    fun deletingOneAccountRemovesOnlyItsCopyOfTheSharedPostAndReaderState() {
        openDatabase()
        backend.onCreate(encrypted)
        assertBlogTables()
        val alice = account("alice")
        val bob = account("bob")
        seedReader(alice, "first copy")
        seedReader(bob, "second copy")

        assertTrue(backend.deleteAccount(alice))

        assertEquals("second copy", scalar("SELECT body FROM tatrak_blog_post"))
        for (table in tables) {
            assertEquals(1L, count(table))
            assertEquals(bob.uuid, scalar("SELECT account_uuid FROM $table"))
        }
    }

    @Test
    fun blogTablesRejectRecordsWhoseReaderDoesNotExist() {
        openDatabase()
        backend.onCreate(encrypted)

        assertThrows(SQLiteConstraintException::class.java) { insertFollow("missing") }
        assertThrows(SQLiteConstraintException::class.java) { insertPost("missing", "orphan") }
        assertThrows(SQLiteConstraintException::class.java) { insertRead("missing") }
    }

    @Test
    fun duplicateKeysCannotOverwriteAReadersExistingState() {
        openDatabase()
        backend.onCreate(encrypted)
        val reader = account("alice")
        seedReader(reader, "kept")

        assertThrows(SQLiteConstraintException::class.java) { insertFollow(reader.uuid) }
        assertThrows(SQLiteConstraintException::class.java) { insertPost(reader.uuid, "replacement") }
        assertThrows(SQLiteConstraintException::class.java) { insertRead(reader.uuid) }
        assertEquals("kept", scalar("SELECT body FROM tatrak_blog_post"))
    }

    @Test
    fun cachedPostsKeepAStandaloneTitleAndTheTwoDistinctItemIds() {
        openDatabase()
        backend.onCreate(encrypted)
        val reader = account("alice")
        sqlite.execSQL(
            "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, atom_id, title, sort_at, validated_at)" +
                " VALUES (?, 'blog@example.com', 'Entry+1', 'urn:fixture:atom', 'Title only', 1000, 2000)",
            arrayOf(reader.uuid),
        )

        assertEquals("Entry+1", scalar("SELECT item_id FROM tatrak_blog_post"))
        assertEquals("urn:fixture:atom", scalar("SELECT atom_id FROM tatrak_blog_post"))
        assertEquals("Title only", scalar("SELECT title FROM tatrak_blog_post WHERE body IS NULL"))
    }

    // Read markers plan, test 1.
    @Test
    fun upgradingFrom70KeepsReaderRowsAndAddsTheReadStateLikeAFreshInstall() {
        openDatabase(temp.newFile("upgraded70.db").path)
        backend.onCreate(encrypted)
        readerTables.forEach { sqlite.execSQL("DROP TABLE IF EXISTS $it") }
        backend.onUpgrade(encrypted, 68, 70)
        val reader = account("alice")
        seedReader(reader, "kept copy")

        backend.onUpgrade(encrypted, 70, 71)

        assertEquals("kept copy", scalar("SELECT body FROM tatrak_blog_post"))
        assertEquals("1", scalar("SELECT followed FROM tatrak_blog_follow"))
        assertEquals("entry+1", scalar("SELECT item_id FROM tatrak_blog_read"))
        assertTrue("follow columns: ${columns(FOLLOW)}", "baseline_at" in columns(FOLLOW))
        assertTableExists(UNREAD)
        // An upgraded follow has no baseline: its first read takes one.
        assertEquals(1L, DatabaseUtils.longForQuery(sqlite, "SELECT COUNT(*) FROM tatrak_blog_follow WHERE baseline_at IS NULL", null))
        assertEquals(0L, count(UNREAD))
        backend.onUpgrade(encrypted, 71, 74)
        val upgradedSchema = schema(readerTables)
        sqlite.close()

        openDatabase(temp.newFile("fresh.db").path)
        backend.onCreate(encrypted)
        assertEquals(upgradedSchema, schema(readerTables))
    }

    // Read markers plan, test 1.
    @Test
    fun deletingOneAccountRemovesOnlyItsUnreadRows() {
        openDatabase()
        backend.onCreate(encrypted)
        assertTableExists(UNREAD)
        val alice = account("alice")
        val bob = account("bob")
        for (reader in listOf(alice, bob)) {
            sqlite.execSQL(
                "INSERT INTO $UNREAD (account_uuid, publisher, item_id) VALUES (?, 'blog@example.com', 'entry+2')",
                arrayOf(reader.uuid),
            )
        }

        assertTrue(backend.deleteAccount(alice))

        assertEquals(1L, count(UNREAD))
        assertEquals(bob.uuid, scalar("SELECT account_uuid FROM $UNREAD"))
        assertThrows(SQLiteConstraintException::class.java) {
            sqlite.execSQL("INSERT INTO $UNREAD (account_uuid, publisher, item_id) VALUES ('missing', 'blog@example.com', 'entry+2')")
        }
    }

    // Blog alerts plan, test 1.
    @Test
    fun upgradingFrom71KeepsReaderRowsAndAddsTheAlertsStateLikeAFreshInstall() {
        openDatabase(temp.newFile("upgraded71.db").path)
        backend.onCreate(encrypted)
        readerTables.forEach { sqlite.execSQL("DROP TABLE IF EXISTS $it") }
        backend.onUpgrade(encrypted, 68, 71)
        val reader = account("alice")
        seedReader(reader, "kept copy")
        sqlite.execSQL("UPDATE tatrak_blog_follow SET baseline_at = 4000")
        sqlite.execSQL("INSERT INTO $UNREAD (account_uuid, publisher, item_id) VALUES (?, 'blog@example.com', 'entry+2')", arrayOf(reader.uuid))

        backend.onUpgrade(encrypted, 71, 72)

        assertEquals("kept copy", scalar("SELECT body FROM tatrak_blog_post"))
        assertEquals("1", scalar("SELECT followed FROM tatrak_blog_follow"))
        assertEquals("4000", scalar("SELECT baseline_at FROM tatrak_blog_follow"))
        assertEquals("entry+1", scalar("SELECT item_id FROM tatrak_blog_read"))
        assertEquals("entry+2", scalar("SELECT item_id FROM $UNREAD"))
        assertTrue("follow columns: ${columns(FOLLOW)}", "alerts" in columns(FOLLOW))
        // An upgraded follow uses the global switch.
        assertEquals(1L, DatabaseUtils.longForQuery(sqlite, "SELECT COUNT(*) FROM tatrak_blog_follow WHERE alerts IS NULL", null))
        assertTableExists(SEEN)
        // What is stored, read or unread, was seen: nothing old alerts.
        assertEquals("entry+1,entry+2", scalar("SELECT group_concat(item_id) FROM (SELECT item_id FROM $SEEN WHERE account_uuid = '${reader.uuid}' AND publisher = 'blog@example.com' ORDER BY item_id)"))
        assertEquals(2L, count(SEEN))
        // Every page read looks its posts up over all accounts.
        val plan = sqlite.rawQuery("EXPLAIN QUERY PLAN SELECT account_uuid, alerted FROM $SEEN WHERE publisher = ? AND item_id = ?", arrayOf("blog@example.com", "entry+1"))
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(3)) } }
        assertTrue("the lookup scans the table: $plan", plan.single().startsWith("SEARCH"))
        backend.onUpgrade(encrypted, 72, 74)
        val upgradedSchema = schema(readerTables)
        sqlite.close()

        openDatabase(temp.newFile("fresh72.db").path)
        backend.onCreate(encrypted)
        assertEquals(upgradedSchema, schema(readerTables))
    }

    // Blog alerts plan, test 1.
    @Test
    fun deletingOneAccountRemovesOnlyItsSeenRows() {
        openDatabase()
        backend.onCreate(encrypted)
        assertTableExists(SEEN)
        val alice = account("alice")
        val bob = account("bob")
        for (reader in listOf(alice, bob)) {
            sqlite.execSQL("INSERT INTO $SEEN (account_uuid, publisher, item_id) VALUES (?, 'blog@example.com', 'entry+2')", arrayOf(reader.uuid))
        }

        assertTrue(backend.deleteAccount(alice))

        assertEquals(1L, count(SEEN))
        assertEquals(bob.uuid, scalar("SELECT account_uuid FROM $SEEN"))
    }

    // Publishing plan, test 12.
    @Test
    fun upgradingFrom72KeepsReaderRowsAndAddsDraftsLikeAFreshInstall() {
        openDatabase(temp.newFile("upgraded72.db").path)
        backend.onCreate(encrypted)
        readerTables.forEach { sqlite.execSQL("DROP TABLE IF EXISTS $it") }
        backend.onUpgrade(encrypted, 68, 72)
        val reader = account("alice")
        seedReader(reader, "kept copy")
        for (table in listOf(UNREAD, SEEN)) {
            sqlite.execSQL("INSERT INTO $table (account_uuid, publisher, item_id) VALUES (?, 'blog@example.com', 'entry+2')", arrayOf(reader.uuid))
        }

        backend.onUpgrade(encrypted, 72, 74)

        assertTableExists(DRAFT)
        assertEquals("kept copy", scalar("SELECT body FROM tatrak_blog_post"))
        // Nothing is known about the revisions of a stored copy.
        assertEquals("0", scalar("SELECT edited FROM tatrak_blog_post"))
        assertEquals("1", scalar("SELECT followed FROM tatrak_blog_follow"))
        assertEquals("entry+1", scalar("SELECT item_id FROM tatrak_blog_read"))
        assertEquals("entry+2", scalar("SELECT item_id FROM $UNREAD"))
        assertEquals("entry+2", scalar("SELECT item_id FROM $SEEN"))
        assertPublishingSchemaOfAFreshInstall()
    }

    // Publishing plan, test 12.
    @Test
    fun aChainedUpgradeFrom69AddsDraftsLikeAFreshInstall() {
        openDatabase(temp.newFile("upgraded69.db").path)
        backend.onCreate(encrypted)
        readerTables.forEach { sqlite.execSQL("DROP TABLE IF EXISTS $it") }
        backend.onUpgrade(encrypted, 68, 69)
        seedReader(account("alice"), "kept copy")

        backend.onUpgrade(encrypted, 69, 74)

        assertTableExists(DRAFT)
        assertEquals("kept copy", scalar("SELECT body FROM tatrak_blog_post"))
        assertPublishingSchemaOfAFreshInstall()
    }

    // Rich posts plan, test 26.
    @Test
    fun upgradingFrom73KeepsEveryDraftAsPlainTextWithFormatAuto() {
        openDatabase(temp.newFile("rich73.db").path)
        backend.onCreate(encrypted)
        readerTables.forEach { sqlite.execSQL("DROP TABLE IF EXISTS $it") }
        backend.onUpgrade(encrypted, 68, 73)
        val reader = account("alice")
        seedReader(reader, "kept copy")
        for ((slot, body) in listOf("new" to "2*3*4 is _not_ italic", "entry+4" to "# not a heading")) {
            sqlite.execSQL(
                "INSERT INTO $DRAFT (account_uuid, slot, item_id, atom_id, title, body, saved_at) VALUES (?, ?, 'entry+4', 'tag:example.com,2026-12-20:entry+4', '', ?, 1)",
                arrayOf(reader.uuid, slot, body),
            )
        }

        backend.onUpgrade(encrypted, 73, DatabaseBackend.DATABASE_VERSION)

        assertTrue("the draft columns: ${columns(DRAFT)}", columns(DRAFT).containsAll(listOf("markup", "format")))
        assertTrue("the post columns: ${columns()}", columns().containsAll(listOf("format", "rich")))
        assertEquals(
            listOf("entry+4|# not a heading|plain|auto", "new|2*3*4 is _not_ italic|plain|auto"),
            sqlite.rawQuery("SELECT slot, body, markup, format FROM $DRAFT ORDER BY slot", null).use { c ->
                buildList { while (c.moveToNext()) add((0..3).joinToString("|") { c.getString(it) }) }
            },
        )
        assertEquals("kept copy", scalar("SELECT body FROM tatrak_blog_post"))
        val upgradedSchema = schema(readerTables)
        sqlite.close()

        openDatabase(temp.newFile("freshRich.db").path)
        backend.onCreate(encrypted)
        assertEquals(upgradedSchema, schema(readerTables))
    }

    // Rich posts plan, test 34: the draft table gets markup and format, the post table format and rich (Decision 12).
    @Test
    fun aFreshInstallHasTheRichDraftAndPostColumns() {
        openDatabase()

        backend.onCreate(encrypted)

        assertTrue("the draft columns: ${columns(DRAFT)}", columns(DRAFT).containsAll(listOf("markup", "format")))
        assertTrue("the post columns: ${columns()}", columns().containsAll(listOf("format", "rich")))
    }

    // Publishing plan, test 12.
    @Test
    fun deletingOneAccountRemovesOnlyItsDrafts() {
        openDatabase()
        backend.onCreate(encrypted)
        assertTableExists(DRAFT)
        val alice = account("alice")
        val bob = account("bob")
        for (author in listOf(alice, bob)) {
            sqlite.execSQL(
                "INSERT INTO $DRAFT (account_uuid, slot, item_id, atom_id, title, body, saved_at) VALUES (?, 'new', 'entry+3', 'tag:example.com,2026-12-20:entry+3', '', 'text', 1)",
                arrayOf(author.uuid),
            )
        }

        assertTrue(backend.deleteAccount(alice))

        assertEquals(1L, count(DRAFT))
        assertEquals(bob.uuid, scalar("SELECT account_uuid FROM $DRAFT"))
    }

    private fun assertPublishingSchemaOfAFreshInstall() {
        assertEquals(
            listOf("account_uuid", "slot", "item_id", "atom_id", "title", "body", "base", "op", "op_state", "op_entry", "saved_at", "markup", "format"),
            columns(DRAFT),
        )
        val upgradedSchema = schema(readerTables)
        sqlite.close()

        openDatabase(temp.newFile("fresh73.db").path)
        backend.onCreate(encrypted)
        assertEquals(upgradedSchema, schema(readerTables))
    }

    private fun openDatabase(path: String? = null) {
        sqlite = if (path == null) SQLiteDatabase.create(null) else SQLiteDatabase.openOrCreateDatabase(path, null)
        sqlite.setForeignKeyConstraintsEnabled(true)
        PlatformDatabase.sqlite = sqlite
    }

    private fun account(username: String): Account = Account(Jid.of("$username@example.com"), "fixture").also {
        sqlite.execSQL("INSERT INTO accounts (uuid, username, server) VALUES (?, ?, 'example.com')", arrayOf(it.uuid, username))
    }

    private fun seedReader(reader: Account, body: String) {
        insertFollow(reader.uuid)
        insertPost(reader.uuid, body)
        insertRead(reader.uuid)
    }

    private fun insertFollow(account: String) = sqlite.execSQL(
        "INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed) VALUES (?, 'blog@example.com', 1)",
        arrayOf(account),
    )

    private fun insertPost(account: String, body: String) =
        sqlite.execSQL(
            "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, body, sort_at, validated_at) VALUES (?, 'blog@example.com', 'entry+1', ?, 1000, 2000)",
            arrayOf(account, body),
        )

    private fun insertRead(account: String) =
        sqlite.execSQL(
            "INSERT INTO tatrak_blog_read (account_uuid, publisher, item_id, read_at) VALUES (?, 'blog@example.com', 'entry+1', 3000)",
            arrayOf(account),
        )

    private fun columns(table: String = "tatrak_blog_post"): List<String> = sqlite.rawQuery("PRAGMA table_info($table)", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(1)) }
    }

    /** Every column of the blog tables with its type, nullability and default, in order, and their indexes. */
    private fun schema(of: List<String> = tables): List<String> = of.flatMap { table ->
        sqlite.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildList { while (c.moveToNext()) add("$table.${c.getString(1)} ${c.getString(2)} ${c.getInt(3)} ${c.getString(4)} ${c.getInt(5)}") }
        } + sqlite.rawQuery("SELECT sql FROM sqlite_master WHERE type = 'index' AND tbl_name = ? AND sql IS NOT NULL ORDER BY sql", arrayOf(table)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    private fun count(table: String): Long = DatabaseUtils.longForQuery(sqlite, "SELECT COUNT(*) FROM $table", null)

    private fun scalar(sql: String): String = DatabaseUtils.stringForQuery(sqlite, sql, null)

    private fun assertTableExists(table: String) = assertEquals("Missing $table", 1L, DatabaseUtils.longForQuery(
        sqlite, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(table),
    ))

    private fun assertBlogTables() {
        for (table in tables) {
            assertEquals("Missing $table", 1L, DatabaseUtils.longForQuery(
                sqlite, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(table),
            ))
        }
    }

    private companion object {
        const val DRAFT = "tatrak_blog_draft"
    }
}
