package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogAlerts
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.microblog.AuthorPostsActivity
import am.cyberhayq.chat.ui.microblog.BlogReadMode
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.BlockingManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.rsm.Before
import im.conversations.android.xmpp.model.rsm.Max
import im.conversations.android.xmpp.model.stanza.Iq
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before as BeforeTest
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
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

/** Older posts of one author and unread posts off the newest page (slice 2e), plan tests 1 to 9. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp-xxhdpi",
    shadows = [
        ReviewFlowsTest.NoAxolotlStore::class,
        ReviewFlowsTest.NoPushRenewal::class,
        ReviewFlowsTest.SearchTaskShadow::class,
        BlogFeedFlowsTest.FailingOpenDatabase::class,
        PlatformDatabase::class,
    ],
)
class BlogHistoryTest {
    @get:Rule val compose = createEmptyComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })
    @get:Rule val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val h = BlogFeedHarness(temp)
    private val service get() = h.service
    private val publisher = BLOG_PUBLISHER
    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val screens = ArrayList<ActivityController<out XmppActivity>>()

    /** The posts every author's node holds on the fake server, by number: a higher one is newer. */
    private val posts = sortedSetOf<Int>()

    /** What the server answers an exact-item read with instead of the item. */
    private var itemFailure: Throwable? = null

    /** The post the server sends without readable text, which makes a page incomplete. */
    private var unreadable: Int? = null

    /** The post the server sends after the newest one, as it does with an edited post. */
    private var sentLast: Int? = null

    /** The text of each post beside its title. */
    private var body: (Int) -> String = { "Body" }

    @BeforeTest
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        FloatingBars.set(app, true)
        AccountFilter.select(app, null)
        DockItems.set(app, listOf(MainTab.CHATS, MainTab.BLOGS, MainTab.PROFILE))
        // Only a tap reads a post.
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(BlogReadMode.KEY, BlogReadMode.POST.key).commit()
        h.onIdle = { compose.runOnIdle(it) }
        h.start(app)
        ReviewFlowsTest.Host.service = service
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
    }

    @After
    fun stop() {
        try {
            screens.toList().forEach(::close)
            shadowOf(Looper.getMainLooper()).idle()
            if (::controller.isInitialized) controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
            h.stop()
        }
    }

    // 1
    @Test
    fun theViewerOpensTheListOfAContactUnderItsReader() = opensFromTheViewer(publisher)

    // 1
    @Test
    fun theViewerOpensTheListOfAnOwnPost() = opensFromTheViewer(service.b.jid.asBareJid())

    // 1: neither followed nor on the roster.
    @Test
    fun theViewerOpensTheListOfAnUnfollowedAuthor() = opensFromTheViewer(OUTSIDER)

    // 1: decision 9, for an author neither followed nor on the roster.
    @Test
    fun theListStaysClosedForABlockedAuthor() = staysClosed {
        ReflectionHelpers.getField<MutableSet<Jid>>(service.a.xmppConnection.getManager(BlockingManager::class.java), "blocklist").add(OUTSIDER)
        service.blogFeedCache.blocked(service.a.uuid, OUTSIDER)
    }

    // 1: decision 9.
    @Test
    fun theListStaysClosedForADisabledReader() = staysClosed { service.a.setOption(Account.OPTION_DISABLED, true) }

    // 1: decision 12; being online only gates the requests.
    @Test
    fun offlineTheListShowsTheStoredPageAndRequestsNothing() {
        following(30)
        service.a.online = false
        val requests = h.requests.size
        openList(30)
        assertEquals("the stored page", titles(30 downTo 11), cards())
        assertEquals("the requests of the list", requests, h.requests.size)
    }

    // 2
    @Test
    fun olderPostsAreReadWithAGrowingLimitAndAppendedInDateOrder() {
        openList(65)
        assertEquals("the newest page", titles(65 downTo 46), cards())
        older(40)
        assertEquals("the list after the first older read", titles(65 downTo 26), cards())
        older(60)
        assertEquals("the list after the second older read", titles(65 downTo 6), cards())
    }

    // 2: five posts of which no event told; the 40 newest are then 70 to 31.
    @Test
    fun postsPublishedMeanwhileNeitherRepeatNorSkipOlderOnes() {
        openList(65)
        fill(70)
        older(40)
        assertEquals("the list after the first older read", titles(65 downTo 31), cards())
        older(60)
        assertEquals("the list after the second older read", titles(65 downTo 11), cards())
    }

    // 3
    @Test
    fun theButtonGoesAfterAReplyListingFewerPostsThanAsked() {
        openList(25)
        older(40)
        assertEquals(titles(25 downTo 1), cards())
        assertNoButton()
        assertFalse("the limit line is shown below the limit", shown(limit))
    }

    // 3: the author has fewer than 20 posts.
    @Test
    fun aShortNewestPageHasNoButton() {
        openList(3)
        assertEquals(titles(3 downTo 1), cards())
        assertNoButton()
    }

    // 3: twenty new posts took the added places, and the reply lists as many as asked.
    @Test
    fun theButtonGoesAfterAReplyThatAddsNoOlderPost() {
        openList(20)
        fill(40)
        older(40)
        assertEquals(titles(20 downTo 1), cards())
        assertNoButton()
    }

    // 3
    @Test
    fun atAHundredPostsALineTakesTheButtonsPlace() {
        openList(125)
        for (limit in listOf(40, 60, 80, 100)) {
            assertFalse("the limit line is shown below the limit", shown(this.limit))
            older(limit)
        }
        assertEquals(titles(125 downTo 26), cards())
        assertNoButton()
        assertTrue("the list does not say that older posts are not shown", shown(limit))
    }

    // 3: five new posts took places among the hundred newest, so the list holds 95 and no larger read is left.
    @Test
    fun afterTheReadOfAHundredPostsTheLineShowsEvenIfTheListHoldsFewer() {
        openList(125)
        for (limit in listOf(40, 60, 80)) older(limit)
        fill(130)
        older(100)
        assertEquals(titles(125 downTo 31), cards())
        assertNoButton()
        assertTrue("the list does not say that older posts are not shown", shown(limit))
    }

    // 3: 256 KiB for every 20 posts asked for.
    @Test
    fun aReplyOfFortyPostsMayHold512KiB() {
        readFortyPostsOf(512 * 1024)
        assertEquals(titles(45 downTo 6), cards())
    }

    // 3: posts 6 to 25 hold more than 512 KiB. The newest are counted first, so 6 does not fit; the next read brings it.
    @Test
    fun aReplyOfFortyPostsOver512KiBKeepsThePostsThatFit() {
        body = { n -> if (n > 25) "Body" else "x".repeat(26_300) }
        openList(45)
        older(40)
        assertEquals("the list after the reply over the budget", titles(45 downTo 7), cards())
        older(60)
        assertEquals("the list after the next read", titles(45 downTo 1), cards())
        assertNoButton()
    }

    // 3: the page lists all 15 posts, but only nine fit in 256 KiB, so it is not the end of the history.
    @Test
    fun theButtonStaysAfterAShortReplyThatDroppedPosts() {
        body = { "x".repeat(26_300) }
        openList(15)
        assertEquals("the newest page", titles(15 downTo 7), cards())
        older(40)
        assertEquals("the list after the older read", titles(15 downTo 1), cards())
        assertNoButton()
    }

    // 4
    @Test
    fun anOlderPageIsNotStoredAndMakesNothingUnreadWhileReadingItsPostWritesTheMarker() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = following(45)
        openList(45)
        fun stored() = listOf("tatrak_blog_post", "tatrak_blog_unread", "tatrak_blog_seen").associateWith { rows(db, it) }
        val before = stored()
        older(40)
        assertEquals(titles(45 downTo 6), cards())
        assertEquals("the older page was stored", before, stored())
        assertEquals("an older post is shown as unread", emptyList<String>(), cards(unread))
        assertEquals(0, unreadCount())
        val alerts = app.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.notification.channelId == BlogAlerts.CHANNEL }
        assertEquals("an older page alerted", 0, alerts.size)

        val marker = "A:$publisher:${id(20)}"
        assertFalse(marker in rows(db, "tatrak_blog_read"))
        list().performScrollToNode(hasText(title(20)))
        compose.onNode(hasText(title(20)) and hasClickAction()).performClick()
        assertTrue("reading an older post wrote no marker", eventually { marker in rows(db, "tatrak_blog_read") })
    }

    // 5
    @Test
    fun aNewPostRefreshesOnlyTheNewestPageAndKeepsTheOlderPosts() {
        listWithOlderPosts()
        refreshes { publish(46) }
        assertEquals("the list after a new post", titles(46 downTo 6), cards())
    }

    // 5
    @Test
    fun aRemovedPostLeavesTheListAndTheOlderPostsStay() {
        listWithOlderPosts()
        refreshes {
            posts -= 40
            retract(40)
        }
        assertEquals("the list after a removal", titles((45 downTo 6) - 40), cards())
    }

    // 5
    @Test
    fun aDenialEmptiesTheList() {
        listWithOlderPosts()
        deny()
        announce(45)
        assertTrue("the denial is not shown", eventually { shown(app.getString(R.string.tatrak_blog_author_denied)) })
        assertEquals("posts are shown after a denial", 0, compose.onAllNodes(card).fetchSemanticsNodes().size)
        assertNoButton()
    }

    // 5: 25 new posts came while events were lost, so five are on no page; the list must not hide that they are missing.
    @Test
    fun moreNewPostsThanAPageHoldsLeaveNoGapInTheList() {
        listWithOlderPosts()
        fill(70)
        announce(70)
        settle()
        assertEquals("the list after the new posts", titles(70 downTo 51), cards())
        older(40)
        assertEquals("the list after the older read", titles(70 downTo 31), cards())
    }

    // 5: the server sends an edited post last, with its old date, which says nothing about the posts between.
    @Test
    fun anEditedOlderPostOnTheNewestPageRemovesNothing() {
        listWithOlderPosts()
        sentLast = 10
        h.automaticReply = { author, response -> response.set(page(author, (45 downTo 27) + 10)) }
        refreshes { announce(10) }
        assertEquals("the list after an edit", titles(45 downTo 6), cards())
    }

    // 5
    @Test
    fun anAuthorWithoutABlogIsShownAsEmptyNotAsDenied() {
        h.automaticReply = { author, response -> response.setException(IqErrorException(errorFrom(Condition.ItemNotFound(), author))) }
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, OUTSIDER, service.a.uuid))
        assertTrue("the list is not shown as empty", eventually { shown(app.getString(R.string.tatrak_blog_author_empty)) })
        assertFalse(shown(app.getString(R.string.tatrak_blog_author_denied)))
    }

    // 1: decision 12; nothing is stored, so the list waits for the connection.
    @Test
    fun aListOpenedOfflineLoadsOnceTheAccountIsOnline() {
        service.a.online = false
        fill(30)
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, OUTSIDER, service.a.uuid))
        val retry = app.getString(R.string.tatrak_blog_feed_retry)
        assertTrue("the failed load is not shown", eventually { shown(retry) })
        service.a.online = true
        service.blogFeedCache.online(service.a)
        assertTrue("the list did not load", eventually { shown(title(30)) })
        // Before cards() scrolls the note off the screen.
        assertTrue("the failure is still shown", eventually { !shown(retry) })
        assertEquals(titles(30 downTo 11), cards())
    }

    @Test
    fun screenshotsShowTheViewerEntryAndTheAuthorList() {
        following(1)
        (2..4).forEach(::publish)
        assertUnread(4)
        val viewer = launch(PostActivity::class.java, PostActivity.intent(app, PostLink.Item(publisher, id(1)), service.a.uuid))
        assertTrue(eventually { shown(ENTRY) && shown(title(1)) })
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_post_author_entry.png")
        close(viewer)
        val screen = openList(4)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_author_list.png")
        close(screen)
        val long = openList(125)
        cards()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_author_older.png")
        for (limit in listOf(40, 60, 80, 100)) older(limit)
        cards()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_author_limit.png")
        close(long)
        deny()
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, OUTSIDER, service.a.uuid))
        assertTrue(eventually { shown(app.getString(R.string.tatrak_blog_author_denied)) })
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_author_denied.png")
    }

    // 6
    @Test
    fun onlyAReturnAfterMoreThanFiveMinutesDropsTheOlderPosts() {
        val screen = openList(45)
        older(40)
        away(screen, minutes = 4)
        assertEquals("a return after 4 minutes", titles(45 downTo 6), cards())

        val requests = h.requests.size
        away(screen, minutes = 6)
        assertTrue("the newest page was not read again", eventually { h.requests.size > requests })
        settle()
        assertEquals("the posts asked for after the return", 20, asked(h.requests.last()))
        assertEquals("a return after 6 minutes", titles(45 downTo 26), cards())
        assertTrue("the reloaded list has no Older posts", shown(OLDER))
    }

    // 7
    @Test
    fun allOfTwentyFiveNewPostsCountAndTheFiveOffThePageAreUnreadInTheList() {
        following(20)
        for (n in 21..45) {
            publish(n)
            assertUnread(n)
        }
        assertEquals("the unread posts of 25 new ones", 25, unreadCount())

        val screen = openList(45)
        older(40)
        assertEquals(titles(45 downTo 6), cards())
        assertEquals("the unread posts in the author list", titles(45 downTo 21), cards(unread))
        close(screen)

        openBlogs()
        assertTrue("the feed shows no posts", eventually { shown(title(45)) })
        assertEquals("the feed", titles(45 downTo 26), cards())
        assertEquals("the count on the Blogs tab", listOf("25"), dockBadge())
    }

    // 7: the phone was offline while they were published; the reconnect reads back to a known post.
    @Test
    fun allOfTwentyFivePostsPublishedWhileOfflineCount() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        reconnect()
        assertPages(20, 40)
        assertEquals("the unread posts", (21..45).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 25, unreadCount())
        assertEquals("the stored posts", (26..45).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the posts notified", (21..45).map(::id), notified())
    }

    // 7: decision 12. Neither page has room for posts 21 to 26 (nine posts fit in 256 KiB, 19 in 512 KiB), but they were read whole.
    @Test
    fun aCatchUpOverItsBudgetCountsThePostsItDropped() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        body = { "x".repeat(26_300) }
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        reconnect()
        assertPages(20, 40)
        assertEquals("the unread posts", (21..45).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 25, unreadCount())
        assertEquals("the posts notified", (21..45).map(::id), notified())
        assertEquals("the stored posts", emptyList<String>(), storedItems(db, service.a.uuid))

        announce(45)
        assertPages(20, 40, 20)
        assertEquals("the count after one more event", 25, unreadCount())
    }

    // 7: decision 12, fifth round. Post 40 is on the newest page, but its text cannot be read.
    @Test
    fun aCatchUpWithAnUnreadablePostCountsTheOthers() {
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        unreadable = 40
        fill(45)
        reconnect()
        assertPages(20, 40)
        assertEquals("the unread posts", ((21..45) - 40).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 24, unreadCount())
    }

    // 7: the feed's read, without a reconnect.
    @Test
    fun theFirstReadAfterStartCatchesUp() {
        followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        openBlogs()
        assertPages(20, 40)
        assertEquals("the count", 25, unreadCount())
    }

    // 7
    @Test
    fun theCatchUpStopsAtAReadPost() = catchUpStopsAtPost30(since = 0) { insert(it, "tatrak_blog_read", 30) }

    // 7
    @Test
    fun theCatchUpStopsAtASeenPost() = catchUpStopsAtPost30(since = 0) { insert(it, "tatrak_blog_seen", 30) }

    // 7: stored before the phone went offline, so too old to be shown.
    @Test
    fun theCatchUpStopsAtAStoredPost() = catchUpStopsAtPost30(since = 0) {
        val stored = System.currentTimeMillis() - Duration.ofHours(8).toMillis()
        it.execSQL(
            "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)",
            arrayOf<Any>(service.a.uuid, publisher.toString(), id(30), title(30), time(30).toEpochMilli(), stored),
        )
    }

    // 7
    @Test
    fun theCatchUpStopsAtAPostOlderThanTheBaseline() = catchUpStopsAtPost30(since = 30)

    // 7: the author has 30 posts, all new.
    @Test
    fun theCatchUpStopsAtAShortReply() {
        followedSince(0)
        fill(30)
        reconnect()
        assertPages(20, 40)
        assertEquals("the count", 30, unreadCount())
    }

    // 7
    @Test
    fun theCatchUpStopsAtAHundredPosts() {
        followedSince(0)
        fill(125)
        reconnect()
        assertPages(20, 40, 60, 80, 100)
        assertEquals("the count", 100, unreadCount())
        assertTrue("the hundredth post is not unread", isUnread(26))
    }

    // 7 and 8: the server sends the last post of an author whose presence Alice sees, so a reconnect reads nothing itself.
    @Test
    fun theFirstReadOfAConnectionCatchesUpAndChecksWhenAnEventCausesIt() {
        val db = followedSince(20) { for (n in listOf(1) + (3..20)) insert(it, "tatrak_blog_read", n) }
        service.a.roster.getContact(publisher).setOption(Contact.Options.TO)
        fill(20)
        announce(20)
        assertPages(20)
        assertEquals("the unread posts before", listOf("A:$publisher:${id(X)}"), rows(db, "tatrak_blog_unread"))

        // Overnight in the same process: the stored page expires.
        ShadowSystemClock.advanceBy(Duration.ofHours(8))
        fill(45)
        reconnect()
        assertPages(20)
        announce(45)
        assertPages(20, 20, 40)
        assertEquals("exact-item reads after the first event", listOf(id(X)), exactReads())
        assertEquals("the count", 1 + 25, unreadCount())

        announce(45)
        assertPages(20, 20, 40, 20)
        assertEquals("exact-item reads after the second event", listOf(id(X)), exactReads())
    }

    // 7: decision 12.
    @Test
    fun aFailedCatchUpRunsAgainOnTheNextConnection() {
        failedCatchUp()
        reconnect()
        caughtUp()
    }

    // 7: decision 12. Only the catch-up that finished uses up the connection's one.
    @Test
    fun aFailedCatchUpRunsAgainAtTheNextPostOfTheSameConnection() {
        failedCatchUp()
        publish(46)
        caughtUp(46)
        announce(46)
        assertPages(20, 40, 20, 40, 20)
        assertEquals("the count after one more event", 26, unreadCount())
    }

    // 7: decision 12.
    @Test
    fun aFailedCatchUpRunsAgainAfterARestart() {
        val restarted = h.restartOfflineReaderService(failedCatchUp())
        restarted.b.setOption(Account.OPTION_DISABLED, true)
        restarted.a.online = true
        h.recordPageRequests(restarted.a, restarted)
        h.service = restarted
        reconnect()
        caughtUp()
    }

    // 7: the page of the event holds no known post either.
    @Test
    fun anItemsEventDoesNotCatchUp() {
        followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        reconnect()
        assertPages(20, 40)
        fill(90)
        announce(90)
        assertPages(20, 40, 20)
        assertEquals("the count", 25 + 20, unreadCount())
    }

    // 8: the kind `PubSubManager` passes on.
    @Test
    fun aRetractionReachesTheCacheAsRetract() {
        retract(24)
        eventually { service.blogFeedCache.lastEvent != null }
        assertEquals("the kind of the event", "retract", service.blogFeedCache.lastEvent)
    }

    // 8
    @Test
    fun aPublicationReachesTheCacheAsItems() {
        announce(24)
        eventually { service.blogFeedCache.lastEvent != null }
        assertEquals("the kind of the event", "items", service.blogFeedCache.lastEvent)
    }

    // 8: the node was emptied and filled again.
    @Test
    fun aPurgeChecksAnUnreadPostOffThePage() {
        pushedOffThePage()
        checksX { h.deliver(service.a, "<purge node='$MICROBLOG_NODE'/>") }
    }

    // 8
    @Test
    fun aDeletedNodeChecksAnUnreadPostOffThePage() {
        pushedOffThePage()
        checksX { h.deliver(service.a, "<delete node='$MICROBLOG_NODE'/>") }
    }

    // 8: the newest page holds known posts, so there is no catch-up.
    @Test
    fun aReconnectChecksAnUnreadPostOffThePage() {
        leftOffThePage()
        checksX { reconnect() }
        assertPages(20)
    }

    // 8
    @Test
    fun theFirstReadAfterStartChecksAnUnreadPostOffThePage() {
        leftOffThePage()
        checksX { openBlogs() }
        assertPages(20)
    }

    // 8
    @Test
    fun aNewPostOrAnEditSendsNoExactReadOfAnUnreadPostOffThePage() {
        pushedOffThePage()
        publish(25)
        assertUnread(25)
        val requests = h.requests.size
        announce(25)
        assertTrue("the edit did not read the page again", eventually { h.requests.size > requests })
        settle()
        assertTrue("the post off the page is no longer unread", isUnread(X))
        assertEquals("exact-item reads after a new post and an edit", emptyList<String>(), exactReads())
    }

    // 8: decision 12. The read that runs asked for the page before the retraction, so one more follows it.
    @Test
    fun aRetractionDuringTheReadOfANewPostStillChecks() {
        pushedOffThePage()
        val before = h.requests.size
        val release = hold()
        announce(24)
        assertTrue("the event did not read the page again", eventually { h.requests.size > before })
        retractionIsChecked(release)
    }

    // 8: decision 12. The new post's read waits for a feed's, and the retraction is merged into it.
    @Test
    fun aRetractionMergedIntoTheQueuedReadOfANewPostStillChecks() {
        pushedOffThePage()
        val before = h.requests.size
        val release = hold()
        CoroutineScope(Dispatchers.Main).launch { service.blogFeedCache.read(service.a.uuid, publisher, service.a.xmppConnection) }
        assertTrue("the feed did not read the page", eventually { h.requests.size > before })
        announce(24)
        settle()
        retractionIsChecked(release)
    }

    // 8: the author retracts X itself, so the page stays as it was.
    @Test
    fun aRetractionDropsAnUnreadPostOffThePageThatIsGone() {
        pushedOffThePage()
        posts -= X
        retract(X)
        assertTrue("the retracted post is still unread", eventually { !isUnread(X) })
        settle()
        assertEquals(listOf(id(X)), exactReads())
        assertEquals("the unread posts on the page", 20, unreadCount())
    }

    // 8: post 24, unread too, is missing from the full page as [X] is, so the app asks for both.
    @Test
    fun aRetractionKeepsAnUnreadPostOffThePageThatIsFound() {
        pushedOffThePage()
        posts -= 24
        retract(24)
        assertTrue("the retracted post is still unread", eventually { !isUnread(24) })
        settle()
        assertTrue("a found post is no longer unread", isUnread(X))
        assertEquals(listOf(id(X), id(24)), exactReads().sorted())
    }

    // 8
    @Test
    fun aRetractionDropsAnUnreadPostOffThePageThatIsDenied() {
        pushedOffThePage()
        itemFailure = IqErrorException(denied())
        retractTheOldest()
        assertTrue("the denied post is still unread", eventually { !isUnread(X) })
    }

    // 8: the next reread that checks is a reconnect's.
    @Test
    fun aConnectionErrorKeepsAnUnreadPostOffThePageUntilTheNextCheck() {
        pushedOffThePage()
        itemFailure = TimeoutException()
        retractTheOldest()
        settle()
        assertTrue("a connection error dropped the unread post", isUnread(X))

        itemFailure = null
        posts -= X
        reconnect()
        assertTrue("the post was not checked again", eventually { !isUnread(X) })
        assertEquals(listOf(id(X), id(X)), exactReads())
    }

    // 9
    @Test
    fun aPageWithFewerThanTwentyItemsDropsTheMissingUnreadPostsWithoutARequest() {
        val db = pushedOffThePage()
        posts.removeAll(X..19)
        retract(19)
        assertTrue("a post missing from the whole history is still unread", eventually { !isUnread(X) })
        settle()
        assertEquals((20..24).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("exact-item reads after a short page", emptyList<String>(), exactReads())
    }

    // 9
    @Test
    fun aDenialOfThePageDropsEveryUnreadPost() {
        val db = pushedOffThePage()
        deny()
        announce(24)
        assertTrue("unread posts are left after a denial", eventually { rows(db, "tatrak_blog_unread").isEmpty() })
    }

    // 9: a full page of 20 items, one of them unreadable.
    @Test
    fun anIncompleteReplyKeepsTheUnreadPostsOffThePage() {
        pushedOffThePage()
        unreadable = 24
        val requests = h.requests.size
        announce(24)
        assertTrue("the event did not read the page again", eventually { h.requests.size > requests })
        settle()
        assertEquals("the requests of the event", requests + 1, h.requests.size)
        assertTrue("an incomplete reply dropped an unread post off the page", isUnread(X))
        assertTrue("an incomplete reply dropped the unreadable post", isUnread(24))
        assertEquals(21, unreadCount())
    }

    // 9: decision 12. Of the 20 posts listed (24 to 5) only 17 fit in 256 KiB. Post 6 was edited, so the server sends it last; post 5 is short.
    @Test
    fun aNewestPageOverItsBudgetKeepsTheNewestPostsAndTheUnreadStateOfTheRest() {
        val db = followedSince(0) {
            for (n in listOf(X) + (5..24)) for (table in listOf("tatrak_blog_seen", "tatrak_blog_unread")) insert(it, table, n)
        }
        body = { n -> if (n == 5) "Body" else "x".repeat(15_000) }
        sentLast = 6
        fill(24)
        openBlogs()
        assertTrue("the feed shows no posts", eventually { shown(title(23)) })
        settle()
        assertEquals("the feed", titles(24 downTo 8), cards())
        assertEquals("the unread posts", (listOf(X) + (5..24)).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 21, unreadCount())
    }

    // 9: decision 12. The 17 long posts from 8 to 24 fit in 256 KiB; with 25 there are 18, so 8 to 6 are dropped.
    @Test
    fun aNewPostOnANewestPageOverItsBudgetIsUnreadAndAlertsOnce() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        body = { n -> if (n < 8) "Body" else "x".repeat(15_000) }
        val db = following(24)
        assertEquals("the stored posts before", (5..24).map(::id), storedItems(db, service.a.uuid))
        publish(25)
        assertUnread(25)
        settle()
        assertEquals("the count", 1, unreadCount())
        assertEquals("the posts notified", listOf(id(25)), notified())
        assertEquals("the stored posts", (5..24).map(::id), storedItems(db, service.a.uuid))

        app.getSystemService(NotificationManager::class.java).cancelAll()
        val requests = h.requests.size
        announce(25)
        assertTrue("the page was not read again", eventually { h.requests.size > requests })
        settle()
        assertEquals("the posts notified again", emptyList<String>(), notified())
        assertEquals("the count after one more event", 1, unreadCount())
    }

    // 9: every newest page of this author is over its budget, the one read on the follow too, so that page is the baseline.
    @Test
    fun aFollowOfAnAuthorWhosePagesAreOverTheBudgetTakesABaseline() {
        body = { "x".repeat(15_000) }
        following(24)
        assertEquals("the count after the follow", 0, unreadCount())
        publish(25)
        assertUnread(25)
        settle()
        assertEquals("the count", 1, unreadCount())
    }

    // 9: decision 12, fifth round. Post 24 is unread and post 25 new when their text cannot be read; post 26 can.
    @Test
    fun anUnreadablePostKeepsItsStateWhileTheNewPostsBesideItCountAndAlertOnce() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = following(23)
        publish(24)
        assertUnread(24)
        unreadable = 24
        publish(25)
        assertUnread(25)
        settle()
        assertTrue("the unreadable post is no longer unread", isUnread(24))
        assertEquals("the count", 2, unreadCount())
        assertEquals("the posts notified", listOf(id(24), id(25)), notified())
        assertEquals("the stored posts", (5..24).map(::id), storedItems(db, service.a.uuid))

        unreadable = 26
        publish(26)
        publish(27)
        assertUnread(27)
        settle()
        assertFalse("a post that was never readable is unread", isUnread(26))
        unreadable = null
        app.getSystemService(NotificationManager::class.java).cancelAll()
        announce(27)
        assertUnread(26)
        settle()
        assertEquals("the count once every post is readable", 4, unreadCount())
        assertEquals("the posts notified once every post is readable", listOf(id(26)), notified())
    }

    // 9: decision 12, fifth round. Of the 19 readable posts listed (25 to 6, without 24) 17 fit in 256 KiB, so 7 and 6 are dropped.
    @Test
    fun aPageWithAnUnreadablePostAndPostsOverItsBudgetCountsEveryPostReadWhole() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        body = { "x".repeat(15_000) }
        val db = following(5)
        unreadable = 24
        fill(25)
        announce(25)
        assertUnread(25)
        settle()
        assertEquals("the unread posts", ((6..25) - 24).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 19, unreadCount())
        assertEquals("the posts notified", ((6..25) - 24).map(::id), notified())
        assertEquals("the stored posts", (1..5).map(::id), storedItems(db, service.a.uuid))
    }

    // 9: decision 12, fifth round. The follow's first page lists post 24 without readable text, and later with it.
    @Test
    fun aFollowTakesItsBaselineFromAPageWithAnUnreadablePostToo() {
        unreadable = 24
        val db = following(24)
        assertEquals("the read posts", (5..24).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_read"))
        assertEquals("the count after the follow", 0, unreadCount())
        unreadable = null
        publish(25)
        assertUnread(25)
        settle()
        assertEquals("the count once the old post is readable", 1, unreadCount())
    }

    // 9: five items listed, one of them unreadable.
    @Test
    fun aShortIncompleteReplyDropsTheMissingUnreadPosts() {
        val db = pushedOffThePage()
        unreadable = 24
        posts.removeAll(X..19)
        retract(19)
        assertTrue("a post missing from the whole history is still unread", eventually { !isUnread(X) })
        settle()
        assertEquals((20..24).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("exact-item reads after a short page", emptyList<String>(), exactReads())
    }

    /** The viewer of a post by [author], under Bob's account, opens the author's list under the same account. */
    private fun opensFromTheViewer(author: Jid) {
        fill(30)
        val viewer = launch(PostActivity::class.java, PostActivity.intent(app, PostLink.Item(author, id(30)), service.b.uuid))
        assertTrue("the viewer does not show the post", eventually { shown(title(30)) })
        assertTrue("the viewer has no $ENTRY", eventually { shown(ENTRY) })
        compose.onNode(hasText(ENTRY) and hasClickAction()).performClick()
        val intent = shadowOf(viewer.get() as Activity).nextStartedActivity
        assertNotNull("$ENTRY opened nothing", intent)
        assertEquals(AuthorPostsActivity::class.java.name, intent.component?.className)
        close(viewer)
        val requests = h.requests.size
        launch(AuthorPostsActivity::class.java, intent)
        assertTrue("the author list shows no posts", eventually { shown(title(30)) })
        assertEquals(titles(30 downTo 11), cards())
        assertEquals("who read whose posts", setOf(service.b.uuid to author), h.requests.drop(requests).map { it.account to it.publisher }.toSet())
    }

    /** The list of [OUTSIDER]'s posts opens under Alice's account, and after [change] it shows and requests nothing. */
    private fun staysClosed(change: () -> Unit) {
        // With storage, so that a stored copy of the page cannot show either.
        h.connectReaderDatabase()
        close(openList(30, OUTSIDER))
        change()
        val requests = h.requests.size
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, OUTSIDER, service.a.uuid))
        settle()
        assertEquals("posts are shown", 0, compose.onAllNodes(card).fetchSemanticsNodes().size)
        assertEquals("the requests of the list", requests, h.requests.size)
    }

    /** The author has posts 1 to [count]; the list opens under Alice's account and shows the newest. */
    private fun openList(count: Int, author: Jid = publisher): ActivityController<AuthorPostsActivity> {
        fill(count)
        val screen = launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, author, service.a.uuid))
        assertTrue("the author list shows no posts", eventually { shown(title(count)) })
        settle()
        return screen
    }

    /** Alice follows the author, and the list holds posts 45 to 6. */
    private fun listWithOlderPosts() {
        following(45)
        openList(45)
        older(40)
        assertEquals(titles(45 downTo 6), cards())
    }

    /** Taps the button at the end of the list, which sends one request, for the newest [limit] posts. */
    private fun older(limit: Int) {
        cards()
        assertTrue("the list does not end with $OLDER", shown(OLDER))
        val before = h.requests.size
        compose.onNode(hasText(OLDER) and hasClickAction()).performClick()
        assertTrue("$OLDER sent no request", eventually { h.requests.size > before })
        settle()
        assertEquals("the requests of $OLDER", before + 1, h.requests.size)
        val request = h.requests.last()
        assertEquals(service.a.uuid to publisher, request.account to request.publisher)
        assertEquals("the posts asked for", limit, asked(request))
    }

    /** The list of 45 posts asks for 40, whose titles and texts hold [bytes] in all; the newest 20 hold less than 256 KiB. */
    private fun readFortyPostsOf(bytes: Int) {
        val each = bytes / 40
        body = { n -> "x".repeat(each - title(n).length + if (n == 6) bytes % 40 else 0) }
        openList(45)
        older(40)
    }

    /** [event] makes the app read the newest page once and nothing else. */
    private fun refreshes(event: () -> Unit) {
        val before = h.requests.size
        event()
        assertTrue("the event read nothing", eventually { h.requests.size > before })
        settle()
        val sent = h.requests.drop(before)
        assertEquals("the requests of the event", 1, sent.size)
        assertEquals("the posts asked for", 20, asked(sent.single()))
    }

    /** The screen is left and opened again after [minutes]. */
    private fun away(screen: ActivityController<AuthorPostsActivity>, minutes: Long) {
        screen.pause().stop()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(minutes))
        screen.restart().resume()
        settle()
    }

    /** Post [X] is unread for Alice, and 22 newer posts have pushed it off the newest page (24 to 5); 3 and 4 were on none. */
    private fun pushedOffThePage(): SQLiteDatabase {
        val db = following(1)
        publish(X)
        assertUnread(X)
        fill(24)
        announce(24)
        assertUnread(24)
        settle()
        assertTrue("an unread post pushed off the newest page is no longer unread", isUnread(X))
        assertEquals("exact-item reads after a new-post event", emptyList<String>(), exactReads())
        return db
    }

    /** The author retracts post 1, a read one; the full page stays as it was, without [X], which the app then asks for. */
    private fun retractTheOldest() {
        posts -= 1
        retract(1)
        assertTrue("the post off the page was not asked for", eventually { exactReads() == listOf(id(X)) })
    }

    /** The author retracts post 1 while the replies are held; after [release] the app reads the page once more and asks for [X]. */
    private fun retractionIsChecked(release: () -> Unit) {
        val held = h.requests.size
        posts -= 1
        retract(1)
        settle()
        assertEquals("the requests while a read runs", held, h.requests.size)
        release()
        assertTrue("the post off the page was not asked for", eventually { exactReads().isNotEmpty() })
        settle()
        assertEquals(listOf(id(X)), exactReads())
        assertEquals("the page reads after the held one", listOf(20), h.requests.drop(held).filter { it.items.items.isEmpty() }.map(::asked))
    }

    /** Requests get no answer until the returned function runs. */
    private fun hold(): () -> Unit {
        val answer = checkNotNull(h.automaticReply)
        val held = ArrayList<() -> Unit>()
        h.automaticReply = { author, response -> held += { answer(author, response) } }
        return {
            h.automaticReply = answer
            compose.runOnIdle { held.forEach { it() } }
        }
    }

    /** Alice was offline while posts 21 to 45 were published, and the read of 40 posts fails on the first connection: nothing is stored. */
    private fun failedCatchUp(): SQLiteDatabase {
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        val answer = checkNotNull(h.automaticReply)
        h.automaticReply = { author, response ->
            if (asked(h.requests.last()) == 40) response.setException(TimeoutException()) else answer(author, response)
        }
        reconnect()
        assertPages(20, 40)
        assertEquals("the stored posts after a failed catch-up", emptyList<String>(), storedItems(db, service.a.uuid))
        assertEquals("the seen posts after a failed catch-up", emptyList<String>(), rows(db, "tatrak_blog_seen"))
        assertEquals("the count after a failed catch-up", 0, unreadCount())
        h.automaticReply = answer
        return db
    }

    /** After [failedCatchUp], both pages were read again, and every post from 21 to [newest] counts. */
    private fun caughtUp(newest: Int = 45) {
        assertPages(20, 40, 20, 40)
        val db = checkNotNull(h.readerDatabase)
        assertEquals("the unread posts", (21..newest).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", newest - 20, unreadCount())
        assertEquals("the stored posts", (newest - 19..newest).map(::id), storedItems(db, service.a.uuid))
    }

    /** [cause] makes the app ask for [X] once, by its ID; the post is found and stays unread. */
    private fun checksX(cause: () -> Unit) {
        cause()
        assertTrue("the post off the page was not asked for", eventually { exactReads().isNotEmpty() })
        settle()
        assertEquals(listOf(id(X)), exactReads())
        assertTrue("a found post is no longer unread", isUnread(X))
    }

    /** What an earlier process left: [X] unread and off the newest page, whose posts but the newest are read. Nothing was read since. */
    private fun leftOffThePage() {
        followedSince(0) { db ->
            insert(db, "tatrak_blog_unread", X)
            for (n in 3..23) insert(db, "tatrak_blog_read", n)
        }
        fill(24)
    }

    /** The author has 65 posts, all unknown but those [seed] or the baseline cover: post 30 is the newest known one, off the newest page. */
    private fun catchUpStopsAtPost30(since: Int, seed: (SQLiteDatabase) -> Unit = {}) {
        followedSince(since, seed)
        fill(65)
        reconnect()
        assertPages(20, 40)
        assertEquals("the posts newer than the known one that are not unread", emptyList<Int>(), (31..65).filterNot(::isUnread))
    }

    /** Alice's account, the only enabled one, has followed the author since just after post [n]; nothing was read since the start. */
    private fun followedSince(n: Int, seed: (SQLiteDatabase) -> Unit = {}): SQLiteDatabase {
        service.b.setOption(Account.OPTION_DISABLED, true)
        return h.connectReaderDatabase {
            it.execSQL(
                "INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed, baseline_at) VALUES (?, ?, 1, ?)",
                arrayOf<Any>(service.a.uuid, publisher.toString(), time(n).plusSeconds(60).toEpochMilli()),
            )
            seed(it)
        }
    }

    private fun insert(db: SQLiteDatabase, table: String, n: Int) = db.execSQL(
        if (table == "tatrak_blog_read") "INSERT INTO $table (account_uuid, publisher, item_id, read_at) VALUES (?, ?, ?, 1)"
        else "INSERT INTO $table (account_uuid, publisher, item_id) VALUES (?, ?, ?)",
        arrayOf(service.a.uuid, publisher.toString(), id(n)),
    )

    /** The IDs of the author's posts with a notification. */
    private fun notified() = app.getSystemService(NotificationManager::class.java).activeNotifications
        .mapNotNull { it.tag?.removePrefix(BlogAlerts.tag(publisher.toString(), "")) }.sorted()

    private fun reconnect() = service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)

    private fun openBlogs() {
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        compose.runOnIdle { chats.openBlogs() }
    }

    /** The page reads so far, by the number of posts asked for. */
    private fun assertPages(vararg limits: Int) {
        fun pages() = h.requests.filter { it.items.items.isEmpty() }.map(::asked)
        eventually { pages() == limits.toList() }
        settle()
        assertEquals("the pages read", limits.toList(), pages())
    }

    /** Alice's account, the only enabled one, follows the author, whose newest page of [count] posts was read as the baseline. */
    private fun following(count: Int): SQLiteDatabase {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase {
            it.execSQL("INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed) VALUES (?, ?, 1)", arrayOf<Any>(service.a.uuid, publisher.toString()))
        }
        fill(count)
        announce(count)
        assertTrue("the first read took no baseline", eventually { rows(db, "tatrak_blog_read").size == minOf(count, 20) })
        settle()
        return db
    }

    private fun fill(count: Int) {
        posts += 1..count
        serve()
    }

    /** Answers every request as Prosody and ejabberd do: the newest `max_items` posts, or the items asked for by ID. No reply has an RSM `<set>`. */
    private fun serve() {
        h.automaticReply = { author, response ->
            val request = h.requests.last()
            val wanted = request.items.items.map { it.id }
            val newest = posts.reversed()
            if (wanted.isEmpty()) {
                response.set(page(author, newest.take(request.items.getAttribute("max_items").toInt())))
            } else {
                val found = newest.filter { id(it) in wanted }
                val failure = itemFailure ?: IqErrorException(errorFrom(Condition.ItemNotFound(), author)).takeIf { found.isEmpty() }
                if (failure != null) response.setException(failure) else response.set(page(author, found))
            }
        }
    }

    private fun deny() {
        h.automaticReply = { _, response -> response.setException(IqErrorException(denied())) }
    }

    /** A reply with [numbers], given newest first and sent oldest first. */
    private fun page(author: Jid, numbers: List<Int>) = Iq(Iq.Type.RESULT).apply {
        from = author
        val items = addExtension(PubSub()).addExtension(PubSub.ItemsWrapper())
        items.setNode(MICROBLOG_NODE)
        for (n in numbers.reversed().sortedBy { it == sentLast }) items.addExtension(PubSub.Item()).apply {
            this.id = id(n)
            val atom = "http://www.w3.org/2005/Atom"
            val entry = addChild("entry", atom)
            if (n == unreadable) return@apply
            entry.addChild("title", atom).setContent(title(n))
            entry.addChild("content", atom).setContent(body(n))
            entry.addChild("published", atom).setContent(time(n).toString())
        }
    }

    /** The author publishes post [n] and the server tells Alice's account. */
    private fun publish(n: Int) {
        posts += n
        announce(n)
    }

    private fun announce(n: Int) = h.deliver(service.a, published(id(n), title(n)))

    private fun retract(n: Int) = h.deliver(service.a, "<items node='$MICROBLOG_NODE'><retract id='${id(n)}'/></items>")

    private fun id(n: Int) = "p%03d".format(n)

    private fun time(n: Int) = Instant.parse("2026-12-01T00:00:00Z").plus(Duration.ofHours(n.toLong()))

    private fun title(n: Int) = "Post %03d".format(n)

    private fun titles(numbers: Iterable<Int>) = numbers.map(::title)

    /** How many of the newest posts [request] asks for. An RSM `<set>` beside it may neither send a cursor nor ask for another number. */
    private fun asked(request: BlogFeedHarness.FeedRequest): Int {
        val limit = request.items.getAttribute("max_items")
        assertTrue("a cursor was sent", request.set?.getExtension(Before::class.java)?.content.isNullOrEmpty())
        assertEquals("the max of the request's <set>", limit, request.set?.getExtension(Max::class.java)?.content ?: limit)
        return limit.toInt()
    }

    /** The items asked for by ID, in order. */
    private fun exactReads() = h.requests.flatMap { request -> request.items.items.map { it.id } }

    private val limit get() = app.getString(R.string.tatrak_blog_author_limit)

    private val card = hasText("Post ", substring = true) and hasClickAction()

    private val unread = hasContentDescription("Unread")

    private fun list() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.IndexForKey) and hasAnyDescendant(card))

    /** The titles of the list's cards that match [filter], top to bottom; leaves the list at its end. */
    private fun cards(filter: SemanticsMatcher = card): List<String> {
        val found = LinkedHashSet<String>()
        list().performScrollToIndex(0)
        while (true) {
            compose.waitForIdle()
            compose.onAllNodes(card and filter).fetchSemanticsNodes().sortedBy { it.positionInRoot.y }
                .mapTo(found) { node -> node.config[SemanticsProperties.Text].first { it.text.startsWith("Post ") }.text }
            val node = list().fetchSemanticsNode()
            val range = node.config[SemanticsProperties.VerticalScrollAxisRange]
            if (range.value() >= range.maxValue()) return found.toList()
            list().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, node.size.height / 2f) }
        }
    }

    /** After [cards], which leaves the list at its end. */
    private fun assertNoButton() = assertFalse("the list still offers $OLDER", shown(OLDER))

    /** What the dock's Blogs item shows beside its name. */
    private fun dockBadge(): List<String> {
        val item = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasText("Blogs") and hasClickAction()
        return compose.onNode(item).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } - "Blogs"
    }

    private fun assertUnread(n: Int) = assertTrue("${title(n)} is not unread", eventually { isUnread(n) })

    private fun isUnread(n: Int) = service.blogFeedCache.unread(service.a.uuid, publisher, id(n))

    private fun unreadCount() = service.blogFeedCache.unreadCount(listOf(service.a.uuid))

    private fun <T : XmppActivity> launch(type: Class<T>, intent: Intent): ActivityController<T> {
        // The activities resolve their account through the real service lookup.
        ReflectionHelpers.setField(service, "accounts", ArrayList(service.accounts))
        val screen = Robolectric.buildActivity(type, intent).create()
        screen.get().xmppConnectionService = service
        screen.get().xmppConnectionServiceBound = true
        screen.start().postCreate(null).resume().visible()
        screens += screen
        return screen
    }

    private fun close(screen: ActivityController<out XmppActivity>) {
        screens -= screen
        screen.get().xmppConnectionServiceBound = false
        screen.get().finish()
        screen.pause().stop().destroy()
        compose.waitForIdle()
    }

    /** The table's rows, as `<A|B>:<publisher>:<item>`. */
    private fun rows(db: SQLiteDatabase, table: String): List<String> = db.rawQuery("SELECT account_uuid, publisher, item_id FROM $table", null).use { c ->
        buildList { while (c.moveToNext()) add("${if (c.getString(0) == service.a.uuid) "A" else "B"}:${c.getString(1)}:${c.getString(2)}") }.sorted()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Lets writes and reads in flight finish before a check that something did not happen. */
    private fun settle() {
        val end = System.nanoTime() + 300 * 1_000_000L
        while (System.nanoTime() < end) {
            compose.waitForIdle()
            Thread.sleep(10)
        }
    }

    /** Idles the UI until [done] or three seconds; false when it timed out, so a missing result fails as an assertion. */
    private fun eventually(done: () -> Boolean): Boolean {
        val end = System.nanoTime() + 3_000 * 1_000_000L
        while (true) {
            compose.waitForIdle()
            if (done()) return true
            if (System.nanoTime() > end) return false
            Thread.sleep(10)
        }
    }

    private companion object {
        const val ENTRY = "All posts by this author"
        const val OLDER = "Older posts"

        /** The unread post that newer ones push off the newest page. */
        const val X = 2
    }
}
