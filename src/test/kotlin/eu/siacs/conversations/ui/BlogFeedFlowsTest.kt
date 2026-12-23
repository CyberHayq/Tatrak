package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.microblog.ContactsFeed
import am.cyberhayq.chat.ui.microblog.ContactsFeedInput
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.microblog.PostResult
import am.cyberhayq.chat.ui.microblog.PostViewModel
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.content.Intent
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.State
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.SettableFuture
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xmpp.manager.BlockingManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.blocking.Blocklist
import im.conversations.android.xmpp.model.blocking.Item as BlockedItem
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.error.Error
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.stanza.Iq
import java.time.Duration
import java.util.concurrent.Executor
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp",
    shadows = [
        ReviewFlowsTest.NoAxolotlStore::class,
        ReviewFlowsTest.NoPushRenewal::class,
        ReviewFlowsTest.SearchTaskShadow::class,
        BlogFeedFlowsTest.FailingOpenDatabase::class,
        PlatformDatabase::class,
    ],
)
class BlogFeedFlowsTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val h = BlogFeedHarness(temp)
    private val service get() = h.service
    private val publisher = BLOG_PUBLISHER
    private val requests get() = h.requests
    private var automaticReply by h::automaticReply
    // See holdingExecutor().
    private var holdNext = false
    private var held: Runnable? = null

    @Before
    fun start() {
        val app = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        FloatingBars.set(app, true)
        AccountFilter.select(app, null)
        DockItems.set(app, listOf(MainTab.CHATS, MainTab.PROFILE))
        h.onIdle = { compose.runOnIdle(it) }
        h.start(app)
        ReviewFlowsTest.Host.service = service
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
    }

    @After
    fun stop() {
        try {
            shadowOf(Looper.getMainLooper()).idle()
            if (::controller.isInitialized) controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            ReviewFlowsTest.Host.service = null
            h.stop()
            FailingOpenDatabase.failReads = false
            FailingOpenDatabase.failWrites = false
        }
    }

    @Test
    fun contactsReadsTheBlogWithEachAccountAndDisplaysOnlyThePermittedCopy() {
        val activity = controller.get()
        val chats = openContacts()
        compose.waitUntil(timeoutMillis = 5000) { requests.size >= 2 }
        assertEquals(setOf(service.a.uuid, service.b.uuid), requests.map { it.account }.toSet())
        requests.forEach { assertEquals("20", it.items.getAttribute("max_items")) }
        requests.single { it.account == service.a.uuid }.response.set(postPage())
        requests.single { it.account == service.b.uuid }.response.setException(IqErrorException(denied()))

        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blogs_contacts.png")
        selectAccount(chats, service.b.uuid)
        compose.onNodeWithText("A post for Alice").assertDoesNotExist()
        selectAccount(chats, service.a.uuid)
        compose.onNodeWithText("A post for Alice").performClick()

        val viewer = shadowOf(activity).nextStartedActivity
        assertEquals(PostActivity::class.java.name, viewer.component?.className)
        assertEquals(service.a.uuid, viewer.getStringExtra("tatrak_post_account_uuid"))
        assertEquals("older+entry", viewer.getStringExtra("tatrak_post_item_id"))
    }

    @Test
    fun disabledAccountDoesNotReadTheBlogOrContributePosts() {
        compose.runOnIdle { service.b.setOption(Account.OPTION_DISABLED, true) }
        openContacts()
        compose.waitUntil(timeoutMillis = 5000) { requests.isNotEmpty() }
        requests.single { it.account == service.a.uuid }.response.set(postPage())

        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        assertEquals(listOf(service.a.uuid), requests.map { it.account })
        compose.runOnIdle {
            service.a.setOption(Account.OPTION_DISABLED, true)
            controller.get().onAccountUpdate()
        }
        compose.waitUntil(timeoutMillis = 5000) {
            compose.onAllNodesWithText("A post for Alice").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun openContactsReloadsExpiredPages() {
        serveRoster(0)
        openContacts()
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()

        expirePages()
        compose.mainClock.advanceTimeBy(16_000)
        compose.waitForIdle()

        assertEquals("The expired page should be read again", 2, requests.count { it.publisher == publisher })
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
    }

    @Test
    fun emptyContactPagesDoNotEvictReadablePosts() {
        serveRoster(60)
        openContacts()
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        repeat(3) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            compose.onNodeWithText("Load posts from more contacts").performClick()
            compose.waitForIdle()
        }

        assertEquals(61, requests.map { it.publisher }.distinct().size)
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
    }

    @Test
    fun returningAfterExpiryReloadsEarlierBatchesToo() {
        serveRoster(20)
        val chats = openContacts()
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        compose.onNodeWithText("Load posts from more contacts").performClick()
        compose.waitForIdle()
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(chats, "selectTab", ClassParameter.from(MainTab::class.java, MainTab.CHATS))
        }
        compose.waitForIdle()

        expirePages()
        compose.runOnIdle { chats.openBlogs() }
        compose.waitForIdle()

        assertEquals("The publisher from the first batch should be read again", 2, requests.count { it.publisher == publisher })
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
    }

    @Test
    fun unsupportedPublisherDoesNotReportAConnectionFailure() {
        serveRoster(1, unsupported = true)
        openContacts()

        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        assertEquals(2, requests.size)
        compose.onNodeWithText(controller.get().getString(R.string.tatrak_blog_feed_retry)).assertDoesNotExist()
    }

    @Test
    fun nextBlogsSwipeUsesTheAccountChosenFromChats() {
        val chats = openContacts()
        selectAccount(chats, service.a.uuid)
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(chats, "selectTab", ClassParameter.from(MainTab::class.java, MainTab.CHATS))
        }
        compose.waitForIdle()
        selectAccount(chats, service.b.uuid)

        // MainTabs can draw the incoming page before it commits the swipe and refreshes the tab.
        compose.runOnIdle {
            val incoming = ReflectionHelpers.getField<State<ContactsFeedInput>>(chats, "blogContacts\$delegate").value
            assertEquals(service.b.uuid, incoming.selected)
        }
    }

    @Test
    fun offlineFeedLoadsOnlyTheSelectedReadersFreshCopyFromReopenedStorage() {
        val now = System.currentTimeMillis()
        h.connectReaderDatabase { db ->
            val insert = "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)"
            db.execSQL(insert, arrayOf(service.a.uuid, publisher.toString(), "offline+entry", "Saved for Alice", now, now))
            db.execSQL(insert, arrayOf(service.a.uuid, publisher.toString(), "old", "Expired for Alice", now - 600_000L, now - 600_000L))
            db.execSQL(insert, arrayOf(service.b.uuid, publisher.toString(), "offline+entry", "Saved for Bob", now, now))
        }
        compose.runOnIdle {
            service.a.online = false
            service.b.online = false
        }
        val chats = openContacts()
        selectAccount(chats, service.a.uuid)

        compose.onNodeWithText("Saved for Alice").assertIsDisplayed()
        compose.onNodeWithText("Expired for Alice").assertDoesNotExist()
        compose.onNodeWithText("Saved for Bob").assertDoesNotExist()
        selectAccount(chats, service.b.uuid)
        compose.onNodeWithText("Saved for Bob").assertIsDisplayed()
        compose.onNodeWithText("Saved for Alice").assertDoesNotExist()
        compose.runOnIdle {
            service.b.setOption(Account.OPTION_DISABLED, true)
            controller.get().onAccountUpdate()
        }
        compose.waitUntil(timeoutMillis = 5000) {
            compose.onAllNodesWithText("Saved for Bob").fetchSemanticsNodes().isEmpty()
        }
        selectAccount(chats, service.a.uuid)
        compose.onNodeWithText("Saved for Alice").assertIsDisplayed()
        assertEquals(0, requests.size)
    }

    @Test
    fun successfulReadPersistsBothCopiesAndAConfirmedDenialRemovesOnlyItsReadersCopy() {
        val db = h.connectReaderDatabase()
        val chats = openContacts()
        compose.waitUntil(timeoutMillis = 5000) { requests.size == 2 }
        requests.forEach { it.response.set(postPage()) }
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 5000) { savedCopies(db, service.a.uuid) == 1L && savedCopies(db, service.b.uuid) == 1L }

        selectAccount(chats, service.a.uuid)
        compose.onNodeWithText("Refresh posts").performClick()
        // The test thread is the main looper: waitUntil alone does not run the reload the click posts.
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 5000) { requests.size == 3 }
        assertEquals(service.a.uuid, requests.last().account)
        requests.last().response.setException(IqErrorException(denied()))

        compose.waitUntil(timeoutMillis = 5000) { savedCopies(db, service.a.uuid) == 0L }
        compose.onNodeWithText("A post for Alice").assertDoesNotExist()
        selectAccount(chats, service.b.uuid)
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        assertEquals(1L, savedCopies(db, service.b.uuid))
    }

    @Test
    fun restoredPageKeepsItsStoredAgeAndTheItemsFirstSortKey() {
        val now = System.currentTimeMillis()
        val db = h.connectReaderDatabase { db ->
            val insert = "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)"
            db.execSQL(insert, arrayOf(service.a.uuid, publisher.toString(), "older+entry", "Saved for Alice", 1_000L, now - 240_000L))
            db.execSQL(insert, arrayOf(service.a.uuid, "contact0@example.com", "ahead", "Future copy", now, now + 60_000L))
            repeat(BlogFeedCache.MAX_PAGES) { index ->
                db.execSQL(insert, arrayOf(service.b.uuid, "p$index@example.com", "x", "Other page", now - 250_000L, now - 250_000L))
            }
        }
        serveRoster(1)
        openContacts()

        compose.onNodeWithText("Saved for Alice").assertIsDisplayed()
        compose.onNodeWithText("Future copy").assertDoesNotExist()
        assertEquals("A fresh stored page needs no read", 0, requests.count { it.publisher == publisher })

        // The stored copy was four minutes old: it expires after one more, not five.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        compose.mainClock.advanceTimeBy(16_000)
        compose.waitForIdle()

        assertEquals(1, requests.count { it.publisher == publisher })
        compose.onNodeWithText("A post for Alice").assertIsDisplayed()
        db.rawQuery(
            "SELECT sort_at, atom_id, title, validated_at FROM tatrak_blog_post WHERE account_uuid = ? AND publisher = ? AND item_id = 'older+entry'",
            arrayOf(service.a.uuid, publisher.toString()),
        ).use { row ->
            check(row.moveToFirst())
            assertEquals(1_000L, row.getLong(0))
            assertEquals("urn:tatrak:fixture:atom-entry", row.getString(1))
            assertEquals("A post for Alice", row.getString(2))
            check(row.getLong(3) >= now)
        }
        assertEquals(0L, DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM tatrak_blog_post WHERE item_id = 'ahead'", null))
        assertEquals(
            BlogFeedCache.MAX_PAGES.toLong(),
            DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM (SELECT 1 FROM tatrak_blog_post GROUP BY account_uuid, publisher)", null),
        )
    }

    @Test
    fun storedPageFollowsTheLatestWriteInTheSameMillisecondAndADisabledReader() {
        val db = h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        fun row(id: String) = BlogFeedCache.Row(publisher.toString(), id, null, "Title $id", null, now, now)
        fun stored(account: String) = DatabaseUtils.longForQuery(
            db, "SELECT COUNT(*) FROM tatrak_blog_post WHERE account_uuid = ?", arrayOf(account),
        )
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row("one"), row("two")), now))
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row("two").copy(title = "Edited two")), now))
            assertEquals(1L, stored(service.a.uuid))
            assertEquals(
                "two|Edited two",
                DatabaseUtils.stringForQuery(db, "SELECT item_id || '|' || title FROM tatrak_blog_post WHERE account_uuid = ?", arrayOf(service.a.uuid)),
            )
            check(cache.replace(service.a.uuid, publisher.toString(), emptyList(), now))
            assertEquals(0L, stored(service.a.uuid))

            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row("one")), now))
            service.b.setOption(Account.OPTION_DISABLED, true)
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row("one")), now + 1))
            assertEquals(0L, stored(service.b.uuid))
        }
    }

    @Test
    fun failedDenialWriteCannotRestoreTheDeniedReadersCopyAfterDatabaseRecovery() {
        val db = h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        val row = BlogFeedCache.Row(publisher.toString(), "older+entry", null, "Saved post", null, now, now)
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row), now))
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row), now))
            db.execSQL("CREATE TRIGGER fixture_fail_delete BEFORE DELETE ON tatrak_blog_post BEGIN SELECT RAISE(ABORT, 'fixture'); END")
            assertEquals(false, cache.replace(service.a.uuid, publisher.toString(), emptyList(), now))
            db.execSQL("DROP TRIGGER fixture_fail_delete")

            assertEquals(emptyList<BlogFeedCache.Row>(), cache.fresh(service.a.uuid, now))
            assertEquals(listOf("older+entry"), cache.fresh(service.b.uuid, now)?.map { it.itemId })
        }
    }

    @Test
    fun aDenialAfterAnUncommittedDeleteStaysHiddenAcrossServiceRecreation() {
        val db = h.connectReaderDatabase()
        val now = System.currentTimeMillis()
        val cache = service.blogFeedCache
        val row = BlogFeedCache.Row(publisher.toString(), "older+entry", null, "Previously readable", null, now, now)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row), now))
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row), now))
            feed.load(input, 20, refresh = false)
            assertEquals(listOf("Previously readable"), feed.cards(input).map { it.post.text.title })

            automaticReply = { _, response ->
                // The write failures begin only after the revalidation IQ has been issued.
                db.execSQL("CREATE TRIGGER fixture_fail_delete BEFORE DELETE ON tatrak_blog_post BEGIN SELECT RAISE(ABORT, 'fixture'); END")
                db.execSQL("CREATE TRIGGER fixture_fail_update BEFORE UPDATE ON tatrak_blog_post BEGIN SELECT RAISE(ABORT, 'fixture'); END")
                response.setException(IqErrorException(denied()))
            }
            feed.load(input, 20, refresh = true)
            assertEquals(1, requests.size)
            assertEquals(emptyList<ContactsFeed.Card>(), feed.cards(input))
            db.execSQL("DROP TRIGGER fixture_fail_delete")
            db.execSQL("DROP TRIGGER fixture_fail_update")
        }

        val restarted = h.restartOfflineReaderService(db)
        val both = ContactsFeedInput.from(restarted, null)
        val reopened = ContactsFeed()
        runBlocking { reopened.load(both, 20, refresh = false) }
        assertEquals(listOf(restarted.b.uuid), reopened.cards(both).single().readers.map { it.id })
    }

    @Test
    fun aStoredPageExpiresWhileAnotherPublisherRequestIsStillPending() {
        val now = System.currentTimeMillis()
        h.connectReaderDatabase { db ->
            db.execSQL(
                "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any>(service.a.uuid, publisher.toString(), "older+entry", "Nearly expired", now - 500_000L, now - 299_000L),
            )
        }
        serveRoster(1)
        compose.runOnIdle { automaticReply = { _, _ -> } }
        openContacts()
        compose.waitUntil(timeoutMillis = 5000) { requests.size == 1 }
        compose.onNodeWithText("Nearly expired").assertIsDisplayed()

        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        check(!requests.single().response.isDone)
        compose.onNodeWithText("Nearly expired").assertDoesNotExist()
    }

    @Test
    fun queuedRestoreDoesNotUseAReaderDisabledBeforeTheDatabaseReadCompletes() {
        val now = System.currentTimeMillis()
        h.connectReaderDatabase { db ->
            db.execSQL(
                "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any>(service.a.uuid, publisher.toString(), "older+entry", "Saved post", now, now),
            )
        }
        serveRoster(1)
        var pending: Runnable? = null
        var hold = true
        service.blogFeedCache.executor = Executor { command ->
            if (hold) pending = command else command.run()
        }
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking {
            val load = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = false) }
            val queuedRead = checkNotNull(pending)
            service.a.setOption(Account.OPTION_DISABLED, true)
            hold = false
            queuedRead.run()
            load.join()
        }

        assertEquals("No IQ may use the disabled reader", 0, requests.size)
        assertEquals(emptyList<ContactsFeed.Card>(), feed.cards(input))
    }

    @Test
    fun incompletePageDoesNotEraseAStillFreshReadableCopy() {
        val db = h.connectReaderDatabase()
        serveRoster(0)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking {
            feed.load(input, 20, refresh = false)
            assertEquals(1L, savedCopies(db, service.a.uuid))
            automaticReply = { _, response -> response.set(postPage(title = null, body = null)) }
            feed.load(input, 20, refresh = true)
        }

        assertEquals(1L, savedCopies(db, service.a.uuid))
        assertEquals(listOf("A post for Alice"), feed.cards(input).map { it.post.text.title })
    }

    @Test
    fun unrepresentablePublicationDateDoesNotAbortThePageWrite() {
        val db = h.connectReaderDatabase()
        serveRoster(0)
        automaticReply = { _, response ->
            response.set(postPage(published = "-400000000-01-01T00:00:00Z").withSecondPost())
        }
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }

        assertEquals(setOf("A post for Alice", "Between"), feed.cards(input).map { it.post.text.title }.toSet())
        assertEquals(2L, DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM tatrak_blog_post", null))
    }

    @Test
    fun refreshedAndRestoredCardsKeepTheSameFirstObservationOrder() {
        val now = System.currentTimeMillis()
        h.connectReaderDatabase { db ->
            val insert = "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)"
            db.execSQL(insert, arrayOf<Any>(service.a.uuid, publisher.toString(), "older+entry", "Original older", 1_000L, now - 240_000L))
            db.execSQL(insert, arrayOf<Any>(service.a.uuid, publisher.toString(), "between", "Between", 2_000L, now - 240_000L))
        }
        serveRoster(0)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        automaticReply = { _, response -> response.set(postPage().withSecondPost()) }
        runBlocking {
            feed.load(input, 20, refresh = false)
            assertEquals(listOf("Between", "Original older"), feed.cards(input).map { it.post.text.title })

            ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
            val expired = feed.prune(input)
            feed.load(input, 20, refresh = false, expired = expired)

            val expected = listOf("Between", "A post for Alice")
            assertEquals(expected, feed.cards(input).map { it.post.text.title })
            val reopened = ContactsFeed()
            reopened.load(input, 20, refresh = false)
            assertEquals(expected, reopened.cards(input).map { it.post.text.title })
        }
    }

    @Test
    fun aConfirmedBlockSurvivesServiceRecreationBeforeTheBlocklistReloads() {
        val db = h.connectReaderDatabase()
        val now = System.currentTimeMillis()
        val row = BlogFeedCache.Row(publisher.toString(), "older+entry", null, "Saved post", null, now, now)
        runBlocking { check(service.blogFeedCache.replace(service.a.uuid, publisher.toString(), listOf(row), now)) }

        service.a.xmppConnection = object : XmppConnection(service.a, service) {
            override fun sendIqPacket(request: Iq): SettableFuture<Iq> = SettableFuture.create<Iq>().also { response ->
                check(request.getOnlyExtension(Blocklist::class.java) != null)
                response.set(Iq(Iq.Type.RESULT).apply {
                    addExtension(Blocklist()).addExtension(BlockedItem()).jid = publisher
                })
            }
        }
        service.a.xmppConnection.getManager(BlockingManager::class.java).request()
        check(service.a.roster.getContact(publisher).isBlocked)

        val restarted = h.restartOfflineReaderService(db)
        check(!restarted.a.roster.getContact(publisher).isBlocked)

        val input = ContactsFeedInput.from(restarted, restarted.a.uuid)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }
        assertEquals(emptyList<ContactsFeed.Card>(), feed.cards(input))
    }

    @Test
    fun rollingBackWallTimeCannotReviveAReadThatExpiredOnTheMonotonicClock() {
        h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val validated = System.currentTimeMillis()
        val row = BlogFeedCache.Row(publisher.toString(), "older+entry", null, "Saved post", null, validated, validated)
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row), validated))
            ShadowSystemClock.advanceBy(Duration.ofMinutes(8))

            // The caller's wall clock has been corrected backwards, while elapsed time advanced.
            val correctedWallTime = validated + Duration.ofMinutes(3).toMillis()
            assertEquals(emptyList<BlogFeedCache.Row>(), cache.fresh(service.a.uuid, correctedWallTime))
        }
    }

    @Test
    fun aCancelledWritersFinallyDoesNotClearItsSuccessorLoadingState() {
        h.connectReaderDatabase()
        val feed = ContactsFeed()
        val alice = ContactsFeedInput.from(service, service.a.uuid)
        val bob = ContactsFeedInput.from(service, service.b.uuid)
        runBlocking {
            val first = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(alice, 20, refresh = false) }
            withTimeout(5000) { while (requests.isEmpty()) yield() }

            var heldWrite: Runnable? = null
            service.blogFeedCache.executor = Executor { command ->
                if (heldWrite == null) heldWrite = command else command.run()
            }
            requests.single().response.set(postPage())
            withTimeout(5000) { while (heldWrite == null) yield() }
            first.cancel()
            val second = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(bob, 20, refresh = false) }
            withTimeout(5000) { while (requests.size < 2) yield() }

            checkNotNull(heldWrite).run()
            first.join()
            val stillLoading = feed.loading
            requests.last().response.set(postPage())
            second.join()

            assertEquals(true, stillLoading)
        }
    }

    @Test
    fun unfinishedManualRefreshDoesNotForceAnIqForTheNextReadersFreshCopy() {
        val now = System.currentTimeMillis()
        h.connectReaderDatabase { db ->
            val insert = "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)"
            db.execSQL(insert, arrayOf<Any>(service.a.uuid, publisher.toString(), "older+entry", "Saved for Alice", now, now))
            db.execSQL(insert, arrayOf<Any>(service.b.uuid, publisher.toString(), "older+entry", "Saved for Bob", now, now))
        }
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        selectAccount(chats, service.a.uuid)
        openContacts()
        compose.onNodeWithText("Saved for Alice").assertIsDisplayed()
        compose.onNodeWithText("Refresh posts").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 5000) { requests.isNotEmpty() }
        assertEquals(service.a.uuid, requests.single().account)

        selectAccount(chats, service.b.uuid)
        compose.waitForIdle()
        compose.onNodeWithText("Saved for Bob").assertIsDisplayed()

        assertEquals(0, requests.count { it.account == service.b.uuid })
    }

    @Test
    fun viewerDenialInvalidatesOnlyTheExactItemForItsReader() {
        val db = h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        fun row(id: String) = BlogFeedCache.Row(publisher.toString(), id, null, id, null, now, now)
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row("older+entry"), row("sibling")), now))
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row("older+entry")), now))
        }
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }
        assertEquals(setOf("older+entry", "sibling"), feed.cards(input).map { it.post.link.id }.toSet())
        // PostActivity resolves its pinned account through the real service lookup.
        ReflectionHelpers.setField(service, "accounts", ArrayList(service.accounts))
        val intent = Intent(service.applicationContext, PostActivity::class.java)
            .putExtra("tatrak_post_publisher", publisher.toString())
            .putExtra("tatrak_post_item_id", "older+entry")
            .putExtra("tatrak_post_account_uuid", service.a.uuid)
        val reader = Robolectric.buildActivity(PostActivity::class.java, intent).create()
        try {
            reader.get().xmppConnectionService = service
            ReflectionHelpers.callInstanceMethod<Unit>(reader.get(), "refreshUiReal")
            shadowOf(Looper.getMainLooper()).idle()
            val request = requests.single()
            assertEquals(service.a.uuid, request.account)
            assertEquals("older+entry", request.items.items.single().id)
            request.response.setException(IqErrorException(denied()))
            shadowOf(Looper.getMainLooper()).idle()
            val model = ReflectionHelpers.getField<Lazy<PostViewModel>>(reader.get(), "viewModel\$delegate").value
            assertEquals(PostResult.Failure.Denied, model.state.value.result)

            runBlocking {
                assertEquals(listOf("sibling"), cache.fresh(service.a.uuid, now)?.map { it.itemId })
                assertEquals(listOf("older+entry"), cache.fresh(service.b.uuid, now)?.map { it.itemId })
            }
            // Going back to Contacts does not show the denied card from memory.
            assertEquals(listOf("sibling"), feed.cards(input).map { it.post.link.id })
        } finally {
            reader.destroy()
        }
        assertEquals(listOf("sibling"), storedItems(db, service.a.uuid))
        assertEquals(listOf("older+entry"), storedItems(db, service.b.uuid))
        assertEquals(
            mapOf(service.a.uuid to listOf("sibling"), service.b.uuid to listOf("older+entry")),
            afterTransientRevalidationAndReopen(db, service.a.uuid),
        )
    }

    @Test
    fun revalidationMarksTheStoredCopyBeforeTheIqAndATransientFailureKeepsOnlyItsOriginalExpiry() {
        val db = h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        val row = BlogFeedCache.Row(publisher.toString(), "older+entry", null, "Saved post", null, now, now)
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row), now))
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row), now))
        }
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        var displayableDuringIq: Long? = null
        ShadowSystemClock.advanceBy(Duration.ofMinutes(2))
        automaticReply = { _, response ->
            // What a fresh service would restore if the process died now.
            displayableDuringIq = DatabaseUtils.longForQuery(
                db, "SELECT COUNT(*) FROM tatrak_blog_post WHERE account_uuid = ? AND validated_boot = 1", arrayOf(service.a.uuid),
            )
            response.setException(IqErrorException(Iq(Iq.Type.ERROR).apply {
                from = publisher
                addExtension(Error()).setCondition(Condition.InternalServerError())
            }))
        }
        runBlocking {
            feed.load(input, 20, refresh = false)
            feed.load(input, 20, refresh = true)
        }

        assertEquals(1, requests.size)
        assertEquals(0L, displayableDuringIq)
        assertEquals(true, feed.failed)
        runBlocking {
            assertEquals(listOf("older+entry"), cache.fresh(service.a.uuid, now)?.map { it.itemId })
            // Not renewed: the copy still expires five minutes after its first validation.
            ShadowSystemClock.advanceBy(Duration.ofMinutes(3))
            assertEquals(emptyList<BlogFeedCache.Row>(), cache.fresh(service.a.uuid, now))
        }
    }

    @Test
    fun aDomainBlockRemovesOnlyThatAccountsPagesFromTheDomain() {
        val db = h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        fun row(author: String) = BlogFeedCache.Row(author, "entry", null, author, null, now, now)
        runBlocking {
            for (author in listOf(publisher.toString(), "example.com", "other@notexample.com", "other@example.org")) {
                check(cache.replace(service.a.uuid, author, listOf(row(author)), now))
            }
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row(publisher.toString())), now))
        }

        service.removeBlockedConversations(service.a, Jid.of("example.com"))

        val restarted = h.restartOfflineReaderService(db)
        runBlocking {
            assertEquals(
                setOf("other@notexample.com", "other@example.org"),
                restarted.blogFeedCache.fresh(service.a.uuid, now)?.map { it.publisher }?.toSet(),
            )
            assertEquals(listOf(publisher.toString()), restarted.blogFeedCache.fresh(service.b.uuid, now)?.map { it.publisher })
        }
    }

    @Test
    fun aReplyArrivingAfterABlockIsNotStored() {
        val db = h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking {
            val load = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = false) }
            withTimeout(5000) { while (requests.isEmpty()) yield() }
            // As a confirmed block does: the blocklist first, then the removal.
            ReflectionHelpers.getField<MutableSet<Jid>>(service.a.xmppConnection.getManager(BlockingManager::class.java), "blocklist")
                .add(publisher)
            service.removeBlockedConversations(service.a, publisher)
            requests.single().response.set(postPage())
            load.join()
        }

        assertEquals(0L, savedCopies(db, service.a.uuid))
        assertEquals(emptyList<ContactsFeed.Card>(), feed.cards(input))
    }

    @Test
    fun aDenialArrivingAfterTheReaderWentOfflineStillRemovesItsCopy() {
        val db = h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        val row = BlogFeedCache.Row(publisher.toString(), "older+entry", null, "Saved post", null, now, now)
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row), now))
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row), now))
        }
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking {
            feed.load(input, 20, refresh = false)
            check(feed.cards(input).isNotEmpty())
            automaticReply = { _, response ->
                // The connection drops while the denial is on its way.
                service.a.online = false
                response.setException(IqErrorException(denied()))
            }
            feed.load(input, 20, refresh = true)
        }

        assertEquals(1, requests.size)
        assertEquals(emptyList<ContactsFeed.Card>(), feed.cards(input))
        runBlocking {
            assertEquals(emptyList<BlogFeedCache.Row>(), cache.fresh(service.a.uuid, now))
            assertEquals(listOf("older+entry"), cache.fresh(service.b.uuid, now)?.map { it.itemId })
        }
        assertEquals(emptyList<String>(), storedItems(db, service.a.uuid))
        assertEquals(listOf("older+entry"), storedItems(db, service.b.uuid))
        service.a.online = true
        assertEquals(
            mapOf(service.a.uuid to emptyList(), service.b.uuid to listOf("older+entry")),
            afterTransientRevalidationAndReopen(db, service.a.uuid),
        )
    }

    @Test
    fun aViewerDenialArrivingAfterTheReaderWentOfflineStillRemovesTheItem() {
        val db = h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        fun row(id: String) = BlogFeedCache.Row(publisher.toString(), id, null, id, null, now, now)
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row("older+entry"), row("sibling")), now))
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row("older+entry")), now))
        }
        ReflectionHelpers.setField(service, "accounts", ArrayList(service.accounts))
        val intent = Intent(service.applicationContext, PostActivity::class.java)
            .putExtra("tatrak_post_publisher", publisher.toString())
            .putExtra("tatrak_post_item_id", "older+entry")
            .putExtra("tatrak_post_account_uuid", service.a.uuid)
        val reader = Robolectric.buildActivity(PostActivity::class.java, intent).create()
        try {
            reader.get().xmppConnectionService = service
            ReflectionHelpers.callInstanceMethod<Unit>(reader.get(), "refreshUiReal")
            shadowOf(Looper.getMainLooper()).idle()
            service.a.online = false
            requests.single().response.setException(IqErrorException(denied()))
            shadowOf(Looper.getMainLooper()).idle()

            runBlocking { assertEquals(listOf("sibling"), cache.fresh(service.a.uuid, now)?.map { it.itemId }) }
        } finally {
            reader.destroy()
        }
        assertEquals(listOf("sibling"), storedItems(db, service.a.uuid))
        assertEquals(listOf("older+entry"), storedItems(db, service.b.uuid))
        service.a.online = true
        assertEquals(
            mapOf(service.a.uuid to listOf("sibling"), service.b.uuid to listOf("older+entry")),
            afterTransientRevalidationAndReopen(db, service.a.uuid),
        )
    }

    @Test
    fun aBlockOfSomeoneElseDuringTheRefreshStoresAndShowsTheNewPage() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking {
            feed.load(input, 20, refresh = false)
            assertEquals(listOf("Stored older+entry"), feed.cards(input).map { it.post.text.title })
            val refresh = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = true) }
            withTimeout(5000) { while (requests.isEmpty()) yield() }
            // The blocklist that arrives after login lists another address.
            service.removeBlockedConversations(service.a, Jid.of("spammer@example.net"))
            requests.single().response.set(postPage(title = "Edited"))
            refresh.join()
        }

        assertEquals(1, requests.size)
        assertEquals(listOf("Edited"), feed.cards(input).map { it.post.text.title })
        assertEquals("Edited", DatabaseUtils.stringForQuery(db, "SELECT title FROM tatrak_blog_post WHERE account_uuid = ?", arrayOf(service.a.uuid)))
        assertEquals(listOf("older+entry"), restoredIds(db))
    }

    @Test
    fun aRefreshAfterALocalBlockStoresNoRowBeforeTheServerConfirms() {
        val db = h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        // BlockingManager.block() removes the conversations before the server confirms.
        service.removeBlockedConversations(service.a, publisher)
        automaticReply = { _, response -> response.set(postPage()) }
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }

        // Finding 4: until the server confirms or the connect timeout passes, the author is not read.
        assertEquals(0, requests.size)
        assertEquals(emptyList<String>(), ids(feed, input))
        assertEquals(0L, savedCopies(db, service.a.uuid))
    }

    // Finding 1: another process's mark is not restored by a later read's failure.
    @Test
    fun aMarkLeftByAnEarlierProcessStaysHiddenWhenALaterReadFails() {
        val db = h.connectReaderDatabase()
        val now = System.currentTimeMillis()
        val cache = service.blogFeedCache
        val row = BlogFeedCache.Row(publisher.toString(), "older+entry", null, "Previously readable", null, now, now)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        runBlocking {
            check(cache.replace(service.a.uuid, publisher.toString(), listOf(row), now))
            check(cache.replace(service.b.uuid, publisher.toString(), listOf(row), now))
            automaticReply = { _, response ->
                db.execSQL("CREATE TRIGGER fixture_fail_delete BEFORE DELETE ON tatrak_blog_post BEGIN SELECT RAISE(ABORT, 'fixture'); END")
                db.execSQL("CREATE TRIGGER fixture_fail_update BEFORE UPDATE ON tatrak_blog_post BEGIN SELECT RAISE(ABORT, 'fixture'); END")
                response.setException(IqErrorException(denied()))
            }
            ContactsFeed().load(input, 20, refresh = true)
            db.execSQL("DROP TRIGGER fixture_fail_delete")
            db.execSQL("DROP TRIGGER fixture_fail_update")
        }

        // The next process reads the same page; the read fails and its own mark is undone.
        val restarted = h.restartOfflineReaderService(db)
        restarted.a.online = true
        h.recordPageRequests(restarted.a, restarted)
        automaticReply = { _, response -> response.setException(IqErrorException(serverError())) }
        runBlocking { ContactsFeed().load(ContactsFeedInput.from(restarted, restarted.a.uuid), 20, refresh = true) }
        assertEquals(2, requests.size)

        val reopened = h.restartOfflineReaderService(db)
        val both = ContactsFeedInput.from(reopened, null)
        val feed = ContactsFeed()
        runBlocking { feed.load(both, 20, refresh = false) }
        assertEquals(listOf(reopened.b.uuid), feed.cards(both).single().readers.map { it.id })
    }

    // Finding 2: a reply that arrives after its reader stopped being eligible still removes what it no longer lists.
    @Test
    fun aReplyAfterTheReaderWasDisabledStillRemovesTheItemsItNoLongerLists() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        val validated = DatabaseUtils.longForQuery(db, "SELECT validated_at FROM tatrak_blog_post WHERE item_id = 'between' AND account_uuid = ?", arrayOf(service.a.uuid))
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }
        assertEquals(setOf("older+entry", "between"), ids(feed, input).toSet())

        val refresh = CoroutineScope(Dispatchers.Main + Job()).launch { feed.load(input, 20, refresh = true) }
        shadowOf(Looper.getMainLooper()).idle()
        val response = requests.single().response
        service.a.setOption(Account.OPTION_DISABLED, true)
        refresh.cancel()
        response.set(postPage(id = "between", title = "Between"))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("between"), ids(feed, input))
        assertEquals(listOf("Stored between"), feed.cards(input).map { it.post.text.title })
        assertEquals(listOf("between"), storedItems(db, service.a.uuid))
        assertEquals(
            validated,
            DatabaseUtils.longForQuery(db, "SELECT validated_at FROM tatrak_blog_post WHERE item_id = 'between' AND account_uuid = ?", arrayOf(service.a.uuid)),
        )
        assertEquals(listOf("between"), restoredIds(db))
    }

    // Finding 3: a page's validation is the time its request was sent.
    @Test
    fun aSlowReplyExpiresFiveMinutesAfterItsRequestWasSent() {
        val db = h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        val load = CoroutineScope(Dispatchers.Main + Job()).launch { feed.load(input, 20, refresh = false) }
        shadowOf(Looper.getMainLooper()).idle()
        val response = requests.single().response
        ShadowSystemClock.advanceBy(Duration.ofMinutes(4))
        // Answered before the looper runs the 15 s timeout: the completed reply is used.
        response.set(postPage())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, load.isCompleted)
        assertEquals(listOf("older+entry"), ids(feed, input))

        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        assertEquals(emptyList<String>(), ids(feed, input))
        assertEquals(emptyList<String>(), restoredIds(db))
    }

    @Test
    fun aRestoreRacingWithALoginBlockOfSomeoneElseStillRestoresThePage() {
        h.connectReaderDatabase()
        h.storeFresh("older+entry")
        service.a.online = false
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        holdingExecutor()
        holdNext = true
        runBlocking {
            val load = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = false) }
            val queuedRead = checkNotNull(held)
            service.removeBlockedConversations(service.a, Jid.of("spammer@example.net"))
            queuedRead.run()
            load.join()
        }

        assertEquals(listOf("older+entry"), ids(feed, input))
    }

    @Test
    fun aRefreshWrittenAfterAViewerDenialDoesNotBringTheDeniedItemBack() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        holdingExecutor()
        runBlocking {
            feed.load(input, 20, refresh = false)
            assertEquals(setOf("older+entry", "between"), ids(feed, input).toSet())
            service.blogFeedCache.deny(service.a.uuid, publisher.toString(), "older+entry")
            automaticReply = { _, response ->
                holdNext = true
                response.set(postPage(id = "between", title = "Between"))
            }
            val refresh = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = true) }
            withTimeout(5000) { while (held == null) yield() }
            // The reader filter changes while the page write waits for the database thread.
            refresh.cancel()
            checkNotNull(held).run()
            refresh.join()
            feed.load(input, 20, refresh = false)
        }

        assertEquals(1, requests.size)
        assertEquals(listOf("between"), ids(feed, input))
        assertEquals(listOf("between"), storedItems(db, service.a.uuid))
    }

    @Test
    fun aPageRequestedBeforeAViewerDenialNeitherShowsNorStoresTheDeniedItem() {
        val db = h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking {
            val load = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = false) }
            withTimeout(5000) { while (requests.isEmpty()) yield() }
            service.blogFeedCache.deny(service.a.uuid, publisher.toString(), "older+entry")
            requests.single().response.set(postPage().withSecondPost())
            load.join()
        }

        assertEquals(listOf("between"), ids(feed, input))
        assertEquals(listOf("between"), storedItems(db, service.a.uuid))
        assertEquals(listOf("between"), restoredIds(db))
    }

    @Test
    fun aDatabaseThatCannotBeOpenedForWritingStillHidesDeniedAndBlockedCopies() {
        h.connectReaderDatabase()
        val cache = service.blogFeedCache
        val now = System.currentTimeMillis()
        h.storeFresh("older+entry", "sibling")
        runBlocking {
            check(cache.replace(service.a.uuid, "other@example.org", listOf(BlogFeedCache.Row("other@example.org", "entry", null, "Other", null, now, now)), now))
        }
        FailingOpenDatabase.failWrites = true

        runBlocking { cache.deny(service.a.uuid, publisher.toString(), "older+entry") }
        service.removeBlockedConversations(service.a, Jid.of("other@example.org"))

        assertEquals(true, cache.hidesItem(service.a.uuid, publisher.toString(), "older+entry"))
        runBlocking { assertEquals(listOf("sibling"), cache.fresh(service.a.uuid, now)?.map { it.itemId }) }
    }

    @Test
    fun anEmptyPageAnsweredBeforeItsCancelledLoadResumesStillRemovesTheStoredCopy() =
        answeredBeforeTheLoadIsCancelled { it.set(emptyPage()) }

    @Test
    fun aDenialAnsweredBeforeItsCancelledLoadResumesStillRemovesTheStoredCopy() =
        answeredBeforeTheLoadIsCancelled { it.setException(IqErrorException(denied())) }

    private fun answeredBeforeTheLoadIsCancelled(answer: (SettableFuture<Iq>) -> Unit) {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }
        check(ids(feed, input).isNotEmpty())
        val refresh = CoroutineScope(Dispatchers.Main + Job()).launch { feed.load(input, 20, refresh = true) }
        shadowOf(Looper.getMainLooper()).idle()
        val response = requests.single().response
        // The answer completes on the network thread; the load is cancelled before main resumes it.
        Thread { answer(response) }.apply { start(); join() }
        refresh.cancel()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(emptyList<String>(), storedItems(db, service.a.uuid))
        runBlocking { feed.load(input, 20, refresh = false) }
        assertEquals(emptyList<String>(), ids(feed, input))
        assertEquals(emptyList<String>(), restoredIds(db))
    }

    @Test
    fun aViewerDenialAnsweredBeforeTheViewerIsCancelledStillRemovesTheItem() =
        viewerAnsweredBeforeItIsCancelled { it.setException(IqErrorException(denied())) }

    @Test
    fun aViewerAbsenceAnsweredBeforeTheViewerIsCancelledStillRemovesTheItem() =
        viewerAnsweredBeforeItIsCancelled { it.set(emptyPage()) }

    private fun viewerAnsweredBeforeItIsCancelled(answer: (SettableFuture<Iq>) -> Unit) {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "sibling")
        val model = PostViewModel(SavedStateHandle())
        bindViewer(model)
        shadowOf(Looper.getMainLooper()).idle()
        val response = requests.single().response
        Thread { answer(response) }.apply { start(); join() }
        model.cancel()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("sibling"), storedItems(db, service.a.uuid))
        assertEquals(listOf("sibling"), restoredIds(db))
    }

    @Test
    fun aRefreshCancelledWhileItsMarkWaitsLeavesTheStoredPageRestorable() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }
        holdingExecutor()
        holdNext = true
        runBlocking {
            val refresh = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = true) }
            withTimeout(5000) { while (held == null) yield() }
            // The reader filter changes while the mark waits for the database thread.
            refresh.cancel()
            checkNotNull(held).run()
            refresh.join()
        }

        // The cancelled caller only stopped waiting: the read goes on, and its failure unmarks the page.
        assertEquals(1, requests.size)
        requests.single().response.setException(TimeoutException())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("older+entry"), restoredIds(db))
    }

    @Test
    fun aViewerCancelledWhileItsMarkWaitsLeavesTheStoredItemRestorable() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        holdingExecutor()
        holdNext = true
        val model = PostViewModel(SavedStateHandle())
        bindViewer(model)
        val mark = checkNotNull(held)
        model.cancel()
        mark.run()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, requests.size)
        assertEquals(listOf("older+entry"), restoredIds(db))
    }

    // Round 4, R1: a page read that overlaps a viewer's read of one item leaves that item's row to the viewer.
    @Test
    fun aViewerDenialAfterAnOverlappingPageSuccessIsNotRestoredAfterARestart() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        holdingExecutor()
        val viewer = viewerRequest()
        answer(pageRequest()) { it.set(postPage().withSecondPost()) }

        denyWithTheDeleteHeld(viewer)
        assertEquals(listOf("between"), restoredIds(db))
    }

    @Test
    fun aViewerDenialAfterAPageReadPreparedFirstIsNotRestoredAfterARestart() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        holdingExecutor()
        val page = pageRequest()
        val viewer = viewerRequest()
        answer(page) { it.set(postPage().withSecondPost()) }

        denyWithTheDeleteHeld(viewer)
        assertEquals(listOf("between"), restoredIds(db))
    }

    @Test
    fun aPageReadsFailureDoesNotRestoreAnItemAViewerStillReads() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        val page = pageRequest()
        viewerRequest()
        answer(page) { it.setException(TimeoutException()) }

        // The process dies while the viewer's read is outstanding.
        assertEquals(listOf("between"), restoredIds(db))
    }

    @Test
    fun aViewersTransientFailureAfterAnOverlappingPageSuccessLeavesTheItemDisplayable() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        val viewer = viewerRequest()
        answer(pageRequest()) { it.set(postPage().withSecondPost()) }

        answer(viewer) { it.setException(IqErrorException(serverError())) }
        assertEquals(listOf("between", "older+entry"), restoredIds(db).sorted())
    }

    /** Opens a viewer of "older+entry" under reader A; its item request, still unanswered. */
    private fun viewerRequest(): SettableFuture<Iq> {
        val before = requests.size
        bindViewer(PostViewModel(SavedStateHandle()))
        shadowOf(Looper.getMainLooper()).idle()
        return requests.drop(before).single().response
    }

    /** Starts a refresh of reader A's Contacts feed; its page request, still unanswered. */
    private fun pageRequest(): SettableFuture<Iq> {
        val before = requests.size
        val input = ContactsFeedInput.from(service, service.a.uuid)
        CoroutineScope(Dispatchers.Main + Job()).launch { ContactsFeed().load(input, 20, refresh = true) }
        shadowOf(Looper.getMainLooper()).idle()
        return requests.drop(before).single().response
    }

    private fun answer(request: SettableFuture<Iq>, reply: (SettableFuture<Iq>) -> Unit) {
        reply(request)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The viewer's denial, with its delete held on the database thread: the process may die before it runs. */
    private fun denyWithTheDeleteHeld(viewer: SettableFuture<Iq>) {
        holdNext = true
        answer(viewer) { it.setException(IqErrorException(denied())) }
        checkNotNull(held) { "the denial queued no delete" }
    }

    @Test
    fun aReplyWrittenLateExpiresFiveMinutesAfterItArrived() {
        h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        loadWithTheWriteHeldFor(feed, input, Duration.ofSeconds(90))
        assertEquals(listOf("older+entry"), ids(feed, input))

        ShadowSystemClock.advanceBy(Duration.ofSeconds(210))
        assertEquals(emptyList<String>(), ids(feed, input))
    }

    @Test
    fun aReplyWhoseWriteWaitedPastTheLifetimeIsNeitherShownNorRestorable() {
        val db = h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        loadWithTheWriteHeldFor(feed, input, Duration.ofSeconds(301))

        assertEquals(emptyList<String>(), ids(feed, input))
        assertEquals(emptyList<String>(), restoredIds(db))
    }

    @Test
    fun aReaderDisabledWhileItsPageWaitsForTheWriterShowsNoCard() =
        changedWhileTheWriteWaits { service.a.setOption(Account.OPTION_DISABLED, true) }

    @Test
    fun anAuthorRemovedFromTheRosterWhileItsPageWaitsForTheWriterShowsNoCard() =
        changedWhileTheWriteWaits { service.a.roster.getContact(publisher).resetOption(Contact.Options.IN_ROSTER) }

    private fun changedWhileTheWriteWaits(change: () -> Unit) {
        h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        loadWithTheWriteHeldFor(feed, input, Duration.ZERO, change)

        assertEquals(1, requests.size)
        assertEquals(emptyList<String>(), ids(feed, input))
    }

    @Test
    fun anIncompleteReplyAfterAFailedRestoreKeepsTheStoredPage() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        val input = ContactsFeedInput.from(service, service.a.uuid)
        automaticReply = { _, response -> response.set(postPage(title = null, body = null)) }
        FailingOpenDatabase.failReads = true
        runBlocking { ContactsFeed().load(input, 20, refresh = false) }
        FailingOpenDatabase.failReads = false

        assertEquals(1, requests.size)
        assertEquals(listOf("older+entry"), restoredIds(db))
    }

    @Test
    fun anIncompleteReplyDropsFromMemoryAnOldItemItNoLongerLists() {
        h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        automaticReply = { _, response -> response.set(postPage().withSecondPost()) }
        runBlocking { feed.load(input, 20, refresh = false) }
        assertEquals(setOf("older+entry", "between"), ids(feed, input).toSet())

        // Lists only the first item, and that one cannot be read.
        automaticReply = { _, response -> response.set(postPage(title = null, body = null)) }
        runBlocking { feed.load(input, 20, refresh = true) }

        assertEquals(listOf("older+entry"), ids(feed, input))
    }

    @Test
    fun postsWithinOneMillisecondSortTheSameLiveAndAfterRestore() {
        val db = h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        automaticReply = { _, response ->
            response.set(postPage(published = "2026-12-21T12:00:00.000900Z").withSecondPost(published = "2026-12-21T12:00:00.000100Z"))
        }
        runBlocking { feed.load(input, 20, refresh = false) }

        assertEquals(ids(feed, input), restoredIds(db))
    }

    @Test
    fun aNewFeedInTheSameServiceKeepsTheFirstObservedOrderOfAnEditedPost() {
        h.connectReaderDatabase()
        val input = ContactsFeedInput.from(service, service.a.uuid)
        automaticReply = { _, response -> response.set(postPage().withSecondPost()) }
        val first = ContactsFeed()
        runBlocking { first.load(input, 20, refresh = false) }
        assertEquals(listOf("older+entry", "between"), ids(first, input))

        expirePages()
        automaticReply = { _, response -> response.set(postPage().withSecondPost(published = "2026-12-22T12:00:00Z")) }
        val recreated = ContactsFeed()
        runBlocking { recreated.load(input, 20, refresh = false) }

        assertEquals(2, requests.size)
        assertEquals(listOf("older+entry", "between"), ids(recreated, input))
    }

    /** Loads [input]'s page; its write waits on the database thread for [wait] of monotonic time and [change]. */
    private fun loadWithTheWriteHeldFor(feed: ContactsFeed, input: ContactsFeedInput, wait: Duration, change: () -> Unit = {}) {
        holdingExecutor()
        automaticReply = { _, response ->
            holdNext = true
            response.set(postPage())
        }
        runBlocking {
            val load = launch(start = CoroutineStart.UNDISPATCHED) { feed.load(input, 20, refresh = false) }
            withTimeout(5000) { while (held == null) yield() }
            ShadowSystemClock.advanceBy(wait)
            change()
            checkNotNull(held).run()
            load.join()
        }
    }

    private fun bindViewer(model: PostViewModel) {
        model.bound(PostLink.Item(publisher, "older+entry"), service.a.uuid, false, service.accounts, service.blogFeedCache) { uuid ->
            service.accounts.firstOrNull { it.uuid == uuid }
        }
    }

    @Test
    fun rowsWithoutAValidationClockOrFromAnotherBootAreNotRestored() {
        val db = h.connectReaderDatabase()
        val now = System.currentTimeMillis()
        val insert = "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at, validated_elapsed, validated_boot)" +
            " VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
        // A row stored before schema 70 has no clock; the other is from an earlier boot.
        db.execSQL(insert, arrayOf<Any?>(service.a.uuid, publisher.toString(), "legacy", "Legacy", now, now, null, null))
        db.execSQL(insert, arrayOf<Any?>(service.b.uuid, publisher.toString(), "earlier", "Earlier boot", now, now, SystemClock.elapsedRealtime(), 1))
        Settings.Global.putInt(service.contentResolver, Settings.Global.BOOT_COUNT, 2)
        val restarted = h.restartOfflineReaderService(db)
        runBlocking {
            assertEquals(emptyList<BlogFeedCache.Row>(), restarted.blogFeedCache.fresh(service.a.uuid, now))
            assertEquals(emptyList<BlogFeedCache.Row>(), restarted.blogFeedCache.fresh(service.b.uuid, now))
        }
    }

    private fun savedCopies(db: SQLiteDatabase, account: String): Long = DatabaseUtils.longForQuery(
        db, "SELECT COUNT(*) FROM tatrak_blog_post WHERE account_uuid = ? AND item_id = 'older+entry'", arrayOf(account),
    )

    private fun serveRoster(extraContacts: Int, unsupported: Boolean = false) {
        compose.runOnIdle {
            service.b.setOption(Account.OPTION_DISABLED, true)
            repeat(extraContacts) { index ->
                service.a.roster.getContact(Jid.of("contact$index@example.com")).setOption(Contact.Options.IN_ROSTER)
            }
            automaticReply = { author, response ->
                when {
                    author == publisher -> response.set(postPage())
                    unsupported -> response.setException(IqErrorException(Iq(Iq.Type.ERROR).apply {
                        from = author
                        addExtension(Error()).setCondition(Condition.FeatureNotImplemented())
                    }))
                    else -> response.set(Iq(Iq.Type.RESULT).apply {
                        from = author
                        addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).setNode(MICROBLOG_NODE)
                    })
                }
            }
        }
    }

    private fun expirePages() {
        ShadowSystemClock.advanceBy(Duration.ofMinutes(6))
    }

    private fun openContacts(): ChatListFragment {
        val activity = controller.get()
        val chats = activity.supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        compose.runOnIdle { chats.openBlogs() }
        compose.onNodeWithText("Contacts").performClick()
        compose.onNodeWithText("Contacts").assertIsSelected()
        return chats
    }

    private fun selectAccount(chats: ChatListFragment, uuid: String) {
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(chats, "selectAccount", ClassParameter.from(String::class.java, uuid))
        }
    }

    /** Database work runs at once, except the first command after [holdNext] is set, which waits in [held]. */
    private fun holdingExecutor() {
        service.blogFeedCache.executor = Executor { command ->
            if (holdNext) {
                holdNext = false
                held = command
            } else {
                command.run()
            }
        }
    }

    private fun ids(feed: ContactsFeed, input: ContactsFeedInput) = feed.cards(input).map { it.post.link.id }

    /** What a fresh offline feed of one reader shows after a service restart. */
    private fun restoredIds(db: SQLiteDatabase, account: String = service.a.uuid): List<String> {
        val restarted = h.restartOfflineReaderService(db)
        val input = ContactsFeedInput.from(restarted, account)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }
        return ids(feed, input)
    }

    /** A revalidation of [account]'s page that fails transiently, then each reader's restored items after a restart. */
    private fun afterTransientRevalidationAndReopen(db: SQLiteDatabase, account: String): Map<String, List<String>> {
        automaticReply = { _, response -> response.setException(IqErrorException(serverError())) }
        val input = ContactsFeedInput.from(service, account)
        runBlocking { ContactsFeed().load(input, 20, refresh = true) }
        val restarted = h.restartOfflineReaderService(db)
        return listOf(restarted.a, restarted.b).associate { reader ->
            val offline = ContactsFeedInput.from(restarted, reader.uuid)
            val feed = ContactsFeed()
            runBlocking { feed.load(offline, 20, refresh = false) }
            reader.uuid to ids(feed, offline).sorted()
        }
    }

    /** Routes `DatabaseBackend` to platform SQLite as `OpenPlatformDatabase` does, and can fail opening it. */
    @Implements(value = SQLiteOpenHelper::class, isInAndroidSdk = false)
    class FailingOpenDatabase {
        @Implementation fun getReadableDatabase(): EncryptedDatabase = open(failReads)

        @Implementation fun getWritableDatabase(): EncryptedDatabase = open(failWrites)

        private fun open(fail: Boolean): EncryptedDatabase =
            if (fail) throw SQLiteException("fixture") else Shadow.newInstanceOf(EncryptedDatabase::class.java)

        companion object {
            @Volatile var failReads = false
            @Volatile var failWrites = false
        }
    }
}
