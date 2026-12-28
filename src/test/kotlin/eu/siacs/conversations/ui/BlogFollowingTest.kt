package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.BlockingManager
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Following authors from the post viewer, and the Subscriptions and My blog views of the Blogs screen (slice 2b). */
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
class BlogFollowingTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val h = BlogFeedHarness(temp)
    private val service get() = h.service
    private val publisher = BLOG_PUBLISHER
    private val requests get() = h.requests
    private val viewers = ArrayList<ActivityController<PostActivity>>()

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
            viewers.toList().forEach(::close)
            shadowOf(Looper.getMainLooper()).idle()
            if (::controller.isInitialized) controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            BlogFeedFlowsTest.FailingOpenDatabase.failReads = false
            BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
            h.stop()
        }
    }

    // 1
    @Test
    fun aFollowSurvivesAProcessRestartAndShowsUnderItsAccountOnly() {
        val db = h.connectReaderDatabase()
        answerEveryone()
        val viewer = openViewer()
        assertTrue("the viewer offers no Follow control", eventually { shown("Follow") })
        compose.onNodeWithText("Follow").performClick()
        close(viewer)

        val restarted = h.restartOfflineReaderService(db)
        controller.close()
        h.service = restarted
        ReviewFlowsTest.Host.service = restarted
        for (account in listOf(restarted.a, restarted.b)) {
            h.recordPageRequests(account, restarted)
            account.online = true
        }
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
        assertEquals(listOf("A:$publisher:1"), follows(checkNotNull(h.readerDatabase)))

        val chats = openBlogs()
        restarted.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        restarted.b.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        selectAccount(chats, restarted.a.uuid)
        assertTrue("Subscriptions under A does not show the followed author", eventually { shown("Post by blogger") })
        selectAccount(chats, restarted.b.uuid)
        assertTrue("Subscriptions under B is not empty", eventually { shown(SUBSCRIPTIONS_EMPTY) })
        assertFalse(shown("Post by blogger"))
    }

    // 2
    @Test
    fun subscriptionsShowOnlyFollowedAuthorsAndContactsShowsTheOthers() {
        val friend = Jid.of("friend@example.com")
        service.a.roster.getContact(friend).setOption(Contact.Options.IN_ROSTER)
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { db ->
            follow(db, service.a.uuid, friend)
            follow(db, service.a.uuid, publisher, followed = false)
        }
        answerEveryone()

        openBlogs()
        assertTrue("Subscriptions does not show the followed contact", eventually { shown("Post by friend") })
        assertFalse("Subscriptions shows an unfollowed contact", shown("Post by blogger"))
        compose.onNodeWithText("Contacts").performClick()
        assertTrue("Contacts does not show the unfollowed contact", eventually { shown("Post by blogger") })
        assertTrue(shown("Post by friend"))
        compose.onNodeWithText("Subscriptions").performClick()
        compose.waitForIdle()
        assertFalse("Contacts' page reached Subscriptions", shown("Post by blogger"))
    }

    // 2: the design's sixth journey.
    @Test
    fun browsingContactsLeavesSubscriptionsEmpty() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase()
        answerEveryone()

        openBlogs()
        compose.onNodeWithText("Contacts").performClick()
        assertTrue("Contacts does not show the contact", eventually { shown("Post by blogger") })
        compose.onNodeWithText("Subscriptions").performClick()
        assertTrue("Subscriptions does not show its empty text", eventually { shown(SUBSCRIPTIONS_EMPTY) })
        assertFalse(shown("Post by blogger"))
    }

    // 3
    @Test
    fun aFollowedAuthorOutsideTheRosterIsReadUnderTheFollowingAccount() {
        h.connectReaderDatabase { db -> follow(db, service.a.uuid, OUTSIDER) }
        answerEveryone()

        openBlogs()
        assertTrue("no page request for the followed outsider", eventually { "A:$OUTSIDER" in pages() })
        assertEquals(listOf("A:$OUTSIDER"), pages().filter { it.endsWith(OUTSIDER.toString()) })
        assertTrue("Subscriptions does not show the outsider's post", eventually { shown("Post by outsider") })
    }

    // 4
    @Test
    fun anUnfollowRemovesTheCardsAtOnceAndALateReadDoesNotRestoreThem() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { db -> follow(db, service.a.uuid, publisher) }
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author)) }
        openBlogs()
        assertTrue("Subscriptions does not show the followed contact", eventually { shown("Post by blogger") })

        // A reread in flight: its answer arrives after the unfollow.
        h.automaticReply = { _, _ -> }
        h.deliver(service.a, published("older+entry", "Event"))
        assertTrue("the event was not reread", eventually { requests.any { it.items.items.isEmpty() && !it.response.isDone } })
        val late = requests.last { !it.response.isDone }
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author)) }

        val viewer = openViewer()
        assertTrue("the viewer offers no Unfollow control", eventually { shown("Unfollow") })
        compose.onNodeWithText("Unfollow").performClick()
        close(viewer)
        compose.waitForIdle()
        assertFalse("the unfollowed author's card stayed in Subscriptions", shown("Post by blogger"))

        late.response.set(postPage(title = "Late page"))
        compose.waitForIdle()
        assertFalse("a late read brought the card back", eventually(QUIET) { shown("Late page") })
        compose.onNodeWithText("Contacts").performClick()
        assertTrue("Contacts lost the contact's post", eventually { shown("Late page") })
        assertEquals(listOf("A:$publisher:0"), follows(db))
    }

    // 5
    @Test
    fun twoFollowingAccountsShareOneCardUntilOneUnfollows() {
        h.connectReaderDatabase { db ->
            follow(db, service.a.uuid, publisher)
            follow(db, service.b.uuid, publisher)
        }
        answerEveryone()
        openBlogs()
        assertTrue("Subscriptions does not show the followed contact", eventually { shown("Post by blogger") })
        assertEquals(1, compose.onAllNodesWithText("Post by blogger").fetchSemanticsNodes().size)
        compose.onNodeWithText("Post by blogger").performClick()
        assertTrue(eventually { shown("alice@example.com") && shown("bob@example.com") })
        compose.onNodeWithText(service.getString(R.string.cancel)).performClick()

        val viewer = openViewer(reader = service.a.uuid)
        assertTrue("the viewer offers no Unfollow control", eventually { shown("Unfollow") })
        compose.onNodeWithText("Unfollow").performClick()
        close(viewer)
        compose.waitForIdle()
        shadowOf(controller.get()).clearNextStartedActivities()
        compose.onNodeWithText("Post by blogger").performClick()
        val opened = shadowOf(controller.get()).nextStartedActivity
        assertEquals(PostActivity::class.java.name, opened?.component?.className)
        assertEquals(service.b.uuid, opened.getStringExtra("tatrak_post_account_uuid"))
    }

    // 6
    @Test
    fun aFollowReadsThePageAtOnceAndSubscriptionsRestoresItWithoutANewRequest() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase()
        h.automaticReply = { author, response ->
            response.set(postPage(title = "Followed page", publisher = author))
        }
        val viewer = openViewer()
        assertTrue("the viewer offers no Follow control", eventually { shown("Follow") })
        compose.onNodeWithText("Follow").performClick()
        assertTrue("the follow did not read the author's page", eventually { pages() == listOf("A:$publisher") })
        close(viewer)

        openBlogs()
        assertTrue("Subscriptions does not show the stored page", eventually { shown("Followed page") })
        assertEquals(listOf("A:$publisher"), pages())
    }

    // 7
    @Test
    fun anEventFromAFollowedContactRereadsWithoutACachedPage() {
        val other = Jid.of("other@example.com")
        service.a.roster.getContact(other).setOption(Contact.Options.IN_ROSTER)
        val db = h.connectReaderDatabase { db -> follow(db, service.a.uuid, publisher) }
        h.automaticReply = { _, _ -> }

        h.deliver(service.a, published("older+entry", "Event"))
        assertTrue("the followed contact's event was not reread", eventually { pages() == listOf("A:$publisher") })
        requests.single().response.set(postPage(title = "Reread"))
        assertTrue("the reread page was not stored", eventually { storedItems(db, service.a.uuid) == listOf("older+entry") })

        h.deliver(service.a, published("other+entry", "Event"), from = other)
        eventually(QUIET) { false }
        assertEquals(listOf("A:$publisher"), pages())
    }

    // 8
    @Test
    fun aReconnectRereadsFollowedAuthorsWithoutAPresenceSubscription() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        service.a.roster.getContact(publisher).setOption(Contact.Options.TO)
        h.connectReaderDatabase { db ->
            follow(db, service.a.uuid, OUTSIDER)
            follow(db, service.a.uuid, publisher)
        }
        h.automaticReply = { _, _ -> }

        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        assertTrue("the reconnect did not reread the followed outsider", eventually { "A:$OUTSIDER" in pages() })
        eventually(QUIET) { false }
        assertEquals(listOf("A:$OUTSIDER"), pages())
    }

    // 9
    @Test
    fun aBlockedFollowedAuthorIsNeverReadOrShown() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { db ->
            follow(db, service.a.uuid, OUTSIDER)
            follow(db, service.a.uuid, publisher)
        }
        h.storeFresh("blocked+entry", publisher = OUTSIDER)
        ReflectionHelpers.getField<MutableSet<Jid>>(service.a.xmppConnection.getManager(BlockingManager::class.java), "blocklist").add(OUTSIDER)
        answerEveryone()

        openBlogs()
        // Control: the unblocked followed author is read.
        assertTrue("Subscriptions does not show the unblocked followed author", eventually { shown("Post by blogger") })
        assertFalse("the blocked author's stored post is shown", shown("Stored blocked+entry"))
        h.deliver(service.a, published("blocked+entry", "Event"), from = OUTSIDER)
        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        eventually(QUIET) { false }
        assertEquals(emptyList<String>(), pages().filter { it.endsWith(OUTSIDER.toString()) })
        assertFalse(shown("Stored blocked+entry"))
    }

    // 10
    @Test
    fun aDisabledAccountKeepsItsFollowButReadsNothingUntilEnabled() {
        service.a.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { db -> follow(db, service.a.uuid, OUTSIDER) }
        answerEveryone()

        val chats = openBlogs()
        assertTrue("Subscriptions does not show its empty text", eventually { shown(SUBSCRIPTIONS_EMPTY) })
        assertEquals(emptyList<String>(), pages())
        assertFalse(shown("Post by outsider"))

        service.a.setOption(Account.OPTION_DISABLED, false)
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(chats, "refresh") }
        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        assertTrue("the re-enabled account's follow did not return", eventually { shown("Post by outsider") })
    }

    // 11
    @Test
    fun myBlogReadsEachAccountsOwnNodeAndRereadsOnItsOwnEvent() {
        h.connectReaderDatabase()
        answerEveryone()

        val chats = openBlogs()
        compose.onNodeWithText("My blog").performClick()
        val own = listOf("A:${service.a.jid.asBareJid()}", "B:${service.b.jid.asBareJid()}")
        assertTrue("My blog did not request the accounts' own nodes", eventually { pages().containsAll(own) })
        assertTrue("My blog does not show both accounts' posts", eventually { shown("Post by alice") && shown("Post by bob") })
        selectAccount(chats, service.a.uuid)
        assertTrue("the account filter does not apply to My blog", eventually { !shown("Post by bob") })
        assertTrue(shown("Post by alice"))

        h.automaticReply = { author, response -> response.set(postPage(title = "Own reread", publisher = author)) }
        h.deliver(service.a, published("older+entry", "Event"), from = service.a.jid.asBareJid())
        assertTrue("the account's own event was not reread", eventually { shown("Own reread") })
    }

    // Prosody answers a request for the account's own node without a sender (RFC 6120, 8.1.2.1).
    @Test
    fun myBlogReadsAReplyWithoutASender() {
        h.connectReaderDatabase()
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author).apply { removeAttribute("from") }) }

        openBlogs()
        compose.onNodeWithText("My blog").performClick()

        assertTrue("My blog does not show both accounts' posts", eventually { shown("Post by alice") && shown("Post by bob") })
        compose.onNodeWithText(service.getString(R.string.tatrak_blog_feed_retry)).assertDoesNotExist()
    }

    @Test
    fun aContactsReplyWithoutASenderIsRefused() {
        h.connectReaderDatabase()
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author).apply { removeAttribute("from") }) }

        openBlogs()
        compose.onNodeWithText("Contacts").performClick()

        val retry = service.getString(R.string.tatrak_blog_feed_retry)
        assertTrue("the read did not fail", eventually { shown(retry) })
        assertFalse(shown("Post by ${BLOG_PUBLISHER.local}"))
    }

    // 12
    @Test
    fun myBlogDoesNotTakeContactPagesThatEventsReread() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val authors = (0 until BlogFeedCache.MAX_PAGES).map { Jid.of("author$it@example.com") }
        authors.forEach { service.a.roster.getContact(it).setOption(Contact.Options.IN_ROSTER) }
        h.connectReaderDatabase()
        answerEveryone()

        openBlogs()
        compose.onNodeWithText("My blog").performClick()
        assertTrue("My blog does not show the account's own post", eventually { shown("Post by alice") })
        val own = "A:${service.a.jid.asBareJid()}"
        assertEquals(1, pages().count { it == own })
        // Stored pages, so each contact's event is reread; enough of them to fill a feed.
        authors.forEach { h.storeFresh("older+entry", publisher = it) }
        h.automaticReply = { author, response -> response.set(postPage(title = "Contact reread", publisher = author)) }
        authors.forEach { h.deliver(service.a, published("older+entry", "Event"), from = it) }
        // One settled reread per author: each event's read answered and written.
        assertTrue("the contacts' events were not reread", eventually { authors.all { a -> pages().count { it == "A:$a" } == 1 } })
        assertTrue("a reread is unanswered", eventually { requests.all { it.response.isDone } })
        assertTrue("a reread did not settle", eventually { authors.all { storedTitles(it) == listOf("Contact reread") } })
        compose.waitForIdle()

        assertFalse("My blog took a contact's page", shown("Contact reread"))
        assertFalse(shown(service.getString(R.string.tatrak_blog_feed_cache_limit)))
        // My blog still holds its page: switching back shows it without another read.
        compose.onNodeWithText("Contacts").performClick()
        compose.onNodeWithText("My blog").performClick()
        assertTrue("My blog lost the account's own post", eventually { shown("Post by alice") })
        eventually(QUIET) { false }
        assertEquals("returning to My blog read the own page again", 1, pages().count { it == own })
    }

    // 13
    @Test
    fun theViewerOffersFollowAndUnfollowForTheSelectedReaderOnly() {
        val db = h.connectReaderDatabase()
        answerEveryone()
        // The follows load on the database executor: hold it to see the viewer before they are loaded.
        val held = ArrayList<Runnable>()
        service.blogFeedCache.executor = Executor { held += it }
        val viewer = openViewer(reader = service.a.uuid)
        assertFalse("Follow is offered before the follows are loaded", eventually(QUIET) { shown("Follow") || shown("Unfollow") })
        service.blogFeedCache.executor = Executor { it.run() }
        held.toList().forEach(Runnable::run)
        assertTrue("the viewer does not show the post", eventually { shown("Post by blogger") })

        assertTrue("the viewer offers no Follow control", eventually { shown("Follow") })
        compose.onNodeWithText("Follow").performClick()
        assertTrue("Follow did not turn into Unfollow", eventually { shown("Unfollow") })
        close(viewer)
        assertEquals(listOf("A:$publisher:1"), follows(db))

        val own = openViewer(author = service.a.jid.asBareJid(), reader = service.a.uuid)
        assertTrue("the viewer did not request the own post", eventually { requests.any { it.publisher == service.a.jid.asBareJid() } })
        eventually(QUIET) { false }
        assertFalse("Follow is offered for the reader's own post", shown("Follow") || shown("Unfollow"))
        close(own)
    }

    // 14
    @Test
    fun aFailedFollowWriteReturnsTheControlToTheStoredState() {
        val db = choose(listOf("Follow"), written = listOf(false), control = "Follow")
        assertEquals(emptyList<String>(), follows(db))
        assertEquals(false, followingAfterRestart(db))
    }

    // Round 4, F1: each choice settles on its own write; only the latest may set memory, to the stored value.
    @Test
    fun twoFailedWritesReturnTheControlToTheStoredState() {
        val db = choose(listOf("Follow", "Unfollow"), written = listOf(false, false), control = "Follow")
        assertEquals(emptyList<String>(), follows(db))
        assertSubscriptions(followed = false)
        assertEquals(false, followingAfterRestart(db))
    }

    @Test
    fun aFailedWriteFollowedByAStoredOneKeepsTheStoredChoice() {
        val db = choose(listOf("Follow", "Unfollow"), written = listOf(false, true), control = "Follow")
        assertEquals(listOf("A:$publisher:0"), follows(db))
        assertSubscriptions(followed = false)
        assertEquals(false, followingAfterRestart(db))
    }

    @Test
    fun aStoredWriteFollowedByAFailedOneReturnsToTheStoredChoice() {
        val db = choose(listOf("Follow", "Unfollow"), written = listOf(true, false), control = "Unfollow")
        assertEquals(listOf("A:$publisher:1"), follows(db))
        // Review 2c, R4-2: the restored follow reads the author's page by itself, before any view asks.
        assertTrue("the restored follow did not read the author's page", eventually { "A:$publisher" in pages() })
        assertSubscriptions(followed = true)
        assertEquals(true, followingAfterRestart(db))
    }

    @Test
    fun followUnfollowFollowWithTheFirstWriteFailingEndsFollowed() {
        val db = choose(listOf("Follow", "Unfollow", "Follow"), written = listOf(false, true, true), control = "Unfollow")
        assertEquals(listOf("A:$publisher:1"), follows(db))
        // The last choice is the latest and a follow: it reads the author's page.
        assertEquals(listOf("A:$publisher"), pages())
        assertSubscriptions(followed = true)
        assertEquals(true, followingAfterRestart(db))
    }

    // Round 4, F2
    @Test
    fun aFailedFollowsLoadOffersARetryAndRefreshLoadsThem() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { db -> follow(db, service.a.uuid, publisher) }
        answerEveryone()
        BlogFeedFlowsTest.FailingOpenDatabase.failReads = true

        openBlogs()
        val retry = service.getString(R.string.tatrak_blog_feed_retry)
        assertTrue("Subscriptions does not offer a retry after the follows failed to load", eventually { shown(retry) })
        assertFalse(shown("Post by blogger"))

        BlogFeedFlowsTest.FailingOpenDatabase.failReads = false
        compose.onNodeWithText(service.getString(R.string.tatrak_blog_refresh_feed)).performClick()
        assertTrue("Refresh did not load the follows", eventually { shown("Post by blogger") })
        assertFalse(shown(retry))
    }

    /**
     * Reader A's viewer of [publisher]'s post, with B disabled: clicks each of [clicks] while every follow
     * write is held, each showing its choice at once, then runs the writes in order, each failing unless
     * [written]. Then the control must read [control]; the viewer is closed.
     */
    private fun choose(clicks: List<String>, written: List<Boolean>, control: String): SQLiteDatabase {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase()
        answerEveryone()
        val viewer = openViewer()
        assertTrue("the viewer does not show the post", eventually { shown("Post by blogger") })
        assertTrue("the viewer offers no Follow control", eventually { shown("Follow") })
        val held = ArrayList<Runnable>()
        service.blogFeedCache.executor = Executor { held += it }
        for (click in clicks) {
            compose.onNodeWithText(click).performClick()
            val next = if (click == "Follow") "Unfollow" else "Follow"
            assertTrue("the control does not show the choice before its write", eventually { shown(next) && !shown(click) })
        }
        assertEquals(clicks.size, held.size)
        service.blogFeedCache.executor = Executor { it.run() }
        for ((write, stored) in held.zip(written)) {
            // Only the held write fails: the reads its settlement starts on the main thread write normally.
            BlogFeedFlowsTest.FailingOpenDatabase.failWrites = !stored
            write.run()
            BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
            compose.waitForIdle()
        }
        val other = if (control == "Follow") "Unfollow" else "Follow"
        assertTrue("the control does not read $control", eventually { shown(control) && !shown(other) })
        close(viewer)
        return db
    }

    private fun assertSubscriptions(followed: Boolean) {
        openBlogs()
        if (followed) {
            assertTrue("Subscriptions does not show the followed author", eventually { shown("Post by blogger") })
        } else {
            assertTrue("Subscriptions is not empty", eventually { shown(SUBSCRIPTIONS_EMPTY) })
            assertFalse(shown("Post by blogger"))
        }
    }

    /** Whether reader A follows [publisher] once a new service has loaded the stored follows. */
    private fun followingAfterRestart(db: SQLiteDatabase): Boolean? {
        val restarted = h.restartOfflineReaderService(db)
        restarted.blogFeedCache.loadFollows()
        shadowOf(Looper.getMainLooper()).idle()
        return restarted.blogFeedCache.following(restarted.a.uuid, publisher)
    }

    /** Answers every recorded page and item request with one post titled after its author's local part. */
    private fun answerEveryone() {
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author)) }
    }

    private fun openBlogs(): ChatListFragment {
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        compose.runOnIdle { chats.openBlogs() }
        compose.onNodeWithText("Subscriptions").assertIsSelected()
        return chats
    }

    private fun selectAccount(chats: ChatListFragment, uuid: String) {
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(chats, "selectAccount", ClassParameter.from(String::class.java, uuid))
        }
    }

    /** The post viewer, resumed and bound to the test service, as a shared link under [reader] opens it. */
    private fun openViewer(author: Jid = publisher, reader: String = service.a.uuid): ActivityController<PostActivity> {
        // PostActivity resolves its pinned account through the real service lookup.
        ReflectionHelpers.setField(service, "accounts", ArrayList(service.accounts))
        val intent = Intent(service.applicationContext, PostActivity::class.java)
            .putExtra("tatrak_post_publisher", author.toString())
            .putExtra("tatrak_post_item_id", "older+entry")
            .putExtra("tatrak_post_account_uuid", reader)
        val viewer = Robolectric.buildActivity(PostActivity::class.java, intent).create()
        viewer.get().xmppConnectionService = service
        // The fake backend is injected directly: onStart registers the listeners and binds the view model.
        viewer.get().xmppConnectionServiceBound = true
        viewer.start().postCreate(null).resume().visible()
        viewers += viewer
        return viewer
    }

    private fun close(viewer: ActivityController<PostActivity>) {
        viewers -= viewer
        viewer.get().xmppConnectionServiceBound = false
        viewer.get().finish()
        viewer.pause().stop().destroy()
        compose.waitForIdle()
    }

    private fun follow(db: SQLiteDatabase, account: String, author: Jid, followed: Boolean = true) {
        db.execSQL(
            "INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed) VALUES (?, ?, ?)",
            arrayOf<Any>(account, author.toString(), if (followed) 1 else 0),
        )
    }

    /** The stored follow rows, as `<A|B>:<publisher>:<followed>`. */
    /** Reader A's stored titles of [author]'s page. */
    private fun storedTitles(author: Jid): List<String?> = checkNotNull(h.readerDatabase).rawQuery(
        "SELECT title FROM tatrak_blog_post WHERE account_uuid = ? AND publisher = ?", arrayOf(service.a.uuid, author.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun follows(db: SQLiteDatabase): List<String> = db.rawQuery(
        "SELECT account_uuid, publisher, followed FROM tatrak_blog_follow ORDER BY account_uuid, publisher", null,
    ).use { c -> buildList { while (c.moveToNext()) add("${who(c.getString(0))}:${c.getString(1)}:${c.getInt(2)}") } }

    /** The page requests sent so far (not the viewer's item requests), as `<A|B>:<publisher>`. */
    private fun pages(): List<String> = requests.filter { it.items.items.isEmpty() }.map { "${who(it.account)}:${it.publisher}" }

    private fun who(account: String) = when (account) {
        service.a.uuid -> "A"
        service.b.uuid -> "B"
        else -> account
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Idles the UI until [done] or [timeoutMs]; false when it timed out, so a missing result fails as an assertion. */
    private fun eventually(timeoutMs: Long = 3_000, done: () -> Boolean): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            compose.waitForIdle()
            if (done()) return true
            if (System.nanoTime() > end) return false
            Thread.sleep(10)
        }
    }

    private companion object {
        /** How long a negative check waits for work that must not happen. */
        const val QUIET = 300L
        const val SUBSCRIPTIONS_EMPTY = "No posts from the authors you follow."
    }
}
