package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogAlerts
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.microblog.AuthorPostsActivity
import am.cyberhayq.chat.ui.microblog.BlogReadMode
import am.cyberhayq.chat.ui.microblog.ContactsFeed
import am.cyberhayq.chat.ui.microblog.ContactsFeedInput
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
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.OnUpdateBlocklist
import eu.siacs.conversations.xmpp.manager.BlockingManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.rsm.Before
import im.conversations.android.xmpp.model.rsm.Count
import im.conversations.android.xmpp.model.rsm.First
import im.conversations.android.xmpp.model.rsm.Last
import im.conversations.android.xmpp.model.rsm.Max
import im.conversations.android.xmpp.model.rsm.Set as RsmSet
import im.conversations.android.xmpp.model.stanza.Iq
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
        BlogAlertsTest.RecordedNotifications::class,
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

    /** The posts every author's node holds on the fake server, by number, in the order it lists them. */
    private val posts = linkedSetOf<Int>()

    /** Whether the server is ejabberd: an edited post keeps its place. Prosody lists it last. */
    private var ejabberd = false

    /** What the server answers an exact-item read with instead of the item, for every item or by its number. */
    private var itemFailure: Throwable? = null
    private val itemFailures = HashMap<Int, Throwable>()

    /** The post the server sends without readable text, which makes a page incomplete. */
    private var unreadable: Int? = null

    /** The text of each post beside its title. */
    private var body: (Int) -> String = { "Body" }

    /** The new titles of the posts whose author edited them. */
    private val edited = HashMap<Int, String>()

    /** The dates each post carries; a null one is left out. */
    private var published: (Int) -> Instant? = ::time
    private var updated: (Int) -> Instant? = { null }

    @BeforeTest
    fun start() {
        BlogAlertsTest.RecordedNotifications.calls.clear()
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
        assertEquals("the list after the first older read", titles(70 downTo 31), cards())
        older(60)
        assertEquals("the list after the second older read", titles(70 downTo 11), cards())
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
    fun aNewPostReadsAsManyPostsAgainFromProsody() = aNewPostReadsAsManyPostsAgain()

    // 5
    @Test
    fun aNewPostReadsAsManyPostsAgainFromEjabberd() {
        ejabberd = true
        aNewPostReadsAsManyPostsAgain()
    }

    // 5
    @Test
    fun aNewPostDoesNotMoveThePostBeingRead() {
        listWithOlderPosts()
        list().performScrollToNode(hasText(title(20)))
        fun top() = compose.onNode(hasText(title(20)) and hasClickAction()).fetchSemanticsNode().positionInRoot.y
        val before = top()
        publish(46)
        assertTrue("the new post is not in the list", eventually { service.blogFeedCache.lists.single().cards().first().post.link.id == id(46) })
        settle()
        assertEquals("where the post is", before, top(), 0f)
        assertFalse("the list moved to the new post", shown(title(46)))
    }

    // 5
    @Test
    fun aRemovedPostLeavesTheListAndTheOlderPostsStay() = aRemovedPostLeavesTheList(40)

    // 5: the newest page is the same as before.
    @Test
    fun aRemovedPostBelowTheNewestTwentyLeavesTheListFromProsody() = aRemovedPostLeavesTheList(10)

    // 5
    @Test
    fun aRemovedPostBelowTheNewestTwentyLeavesTheListFromEjabberd() {
        ejabberd = true
        aRemovedPostLeavesTheList(10)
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

    // 5: 25 new posts came while events were lost, more than a page holds.
    @Test
    fun moreNewPostsThanAPageHoldsLeaveNoGapInTheList() {
        listWithOlderPosts()
        fill(70)
        announce(70)
        settle()
        assertEquals("the list after the new posts", titles(70 downTo 31), cards())
        older(60)
        assertEquals("the list after the older read", titles(70 downTo 11), cards())
    }

    // 5: the first item of ejabberd's newest page, which stays there.
    @Test
    fun anEditKeepsTheOlderPostsFromProsody() = anEditKeepsTheOlderPosts(26)

    // 5
    @Test
    fun anEditKeepsTheOlderPostsFromEjabberd() {
        ejabberd = true
        anEditKeepsTheOlderPosts(26)
    }

    // 5: Prosody moves it to the newest page, ejabberd's stays as it was.
    @Test
    fun anEditBelowTheNewestTwentyShowsFromProsody() = anEditKeepsTheOlderPosts(10)

    // 5
    @Test
    fun anEditBelowTheNewestTwentyShowsFromEjabberd() {
        ejabberd = true
        anEditKeepsTheOlderPosts(10)
    }

    // 5
    @Test
    fun aRepublicationWithTheSameTextKeepsTheOlderPostsFromProsody() = aRepublicationKeepsTheOlderPosts()

    // 5
    @Test
    fun aRepublicationWithTheSameTextKeepsTheOlderPostsFromEjabberd() {
        ejabberd = true
        aRepublicationKeepsTheOlderPosts()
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
        assertEquals("the notification calls for posts", (21..45).map(::id), notificationCalls())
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
    fun theCatchUpStopsAtAReadPost() = catchUpStopsAtPost26(since = 0) { insert(it, "tatrak_blog_read", 26) }

    // 7
    @Test
    fun theCatchUpStopsAtASeenPost() = catchUpStopsAtPost26(since = 0) { insert(it, "tatrak_blog_seen", 26) }

    // 7: stored before the phone went offline, so too old to be shown.
    @Test
    fun theCatchUpStopsAtAStoredPost() = catchUpStopsAtPost26(since = 0) {
        val stored = System.currentTimeMillis() - Duration.ofHours(8).toMillis()
        it.execSQL(
            "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)",
            arrayOf<Any>(service.a.uuid, publisher.toString(), id(26), title(26), time(26).toEpochMilli(), stored),
        )
    }

    // 7
    @Test
    fun theCatchUpStopsAtAPostOlderThanTheBaseline() = catchUpStopsAtPost26(since = 26)

    // 7: Prosody lists post 10 last, on the newest page, which so holds a known post but not 21 to 26.
    @Test
    fun anOldPostEditedLastDoesNotEndTheCatchUpFromProsody() {
        val db = anOldPostEditedLastDoesNotEndTheCatchUp()
        assertEquals("the seen posts", (listOf(10) + (21..45)).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_seen"))
    }

    // 7
    @Test
    fun anOldPostEditedLastDoesNotEndTheCatchUpFromEjabberd() {
        ejabberd = true
        val db = anOldPostEditedLastDoesNotEndTheCatchUp()
        assertEquals("the seen posts", (21..45).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_seen"))
    }

    // 7: only the first item of a reply says that the posts before it are known.
    @Test
    fun aKnownPostInTheMiddleOfAReplyDoesNotEndTheCatchUp() {
        val db = followedSince(0) { insert(it, "tatrak_blog_read", 30) }
        fill(65)
        reconnect()
        assertPages(20, 40, 60, 80)
        assertEquals("the unread posts", ((1..65) - 30).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
    }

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
        pushedOffThePage()
        deny()
        announce(24)
        assertTrue("unread posts are left after a denial", eventually { unreadCount() == 0 })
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
        fill(24)
        republish(6)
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

    // Review 1
    @Test
    fun aDenialOfTheFirstCatchUpReadRemovesThePage() = deniedCatchUp(40, ::denied)

    // Review 1: the node was deleted while the 60 newest were read.
    @Test
    fun aMissingNodeAtALaterCatchUpReadRemovesThePage() = deniedCatchUp(60, ::missing)

    // Review 2
    @Test
    fun aDenialOfAnOlderPageReachesEveryCopy() = deniedOlderPage(::denied)

    // Review 2
    @Test
    fun aMissingNodeAtAnOlderPageReachesEveryCopy() = deniedOlderPage(::missing)

    // Review 2: the newest page was read before the denial, but its reply comes after it.
    @Test
    fun aDenialOfAnOlderPageOutlivesAnEarlierReadOfTheNewestPage() {
        val db = following(45)
        openList(45)
        val arrive = delayNextReply()
        val requests = h.requests.size
        announce(45)
        assertTrue("the event read nothing", eventually { h.requests.size > requests })
        deny()
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        assertTrue("the denial is not shown", eventually { shown(app.getString(R.string.tatrak_blog_author_denied)) })
        arrive()
        settle()
        assertEquals("the stored posts", emptyList<String>(), storedItems(db, service.a.uuid))
        assertTrue("the earlier reply took the denial back", shown(app.getString(R.string.tatrak_blog_author_denied)))
        assertEquals("posts are shown after a denial", 0, compose.onAllNodes(card).fetchSemanticsNodes().size)
    }

    // Review 3: the page of the opening list is 45 to 27 and the edited post 10.
    @Test
    fun anOldPostEditedBeforeTheListOpensHidesNoOlderPosts() {
        fill(45)
        republish(10)
        openList(45)
        assertEquals("the newest page", titles((45 downTo 27) + 10), cards())
        older(40)
        assertEquals("the list after the first older read", titles(45 downTo 6), cards())
        older(60)
        assertEquals("the list after the second older read", titles(45 downTo 1), cards())
        assertNoButton()
    }

    // Review 3
    @Test
    fun anOldPostEditedBeforeTheFirstOlderReadHidesNoOlderPosts() {
        openList(45)
        republish(10)
        refreshes(20) { announce(10) }
        assertEquals("the list after the edit", titles((45 downTo 27) + 10), cards())
        older(40)
        assertEquals("the list after the older read", titles(45 downTo 6), cards())
        older(60)
        assertEquals("the list after the second older read", titles(45 downTo 1), cards())
    }

    // Review 4: fifteen of the hundred newest are gone, so the same read reaches further back.
    @Test
    fun aRemovalFromAHundredPostsBringsOlderOnes() {
        openList(125)
        for (limit in listOf(40, 60, 80, 100)) older(limit)
        posts.removeAll(111..125)
        refreshes(20, 100) { retract(125) }
        assertEquals("the list after the refresh", titles(110 downTo 11), cards())
        assertNoButton()
        assertTrue("the list does not say that older posts are not shown", shown(limit))
    }

    // Review 5
    @Test
    fun aLateOlderPageDoesNotRestorePurgedPosts() {
        openList(45)
        val arrive = delayNextReply()
        olderWhile {
            posts.clear()
            retract(45)
            assertTrue("the purged posts are shown", eventually { compose.onAllNodes(card).fetchSemanticsNodes().isEmpty() })
            arrive()
            settle()
        }
        assertEquals("purged posts are shown again", 0, compose.onAllNodes(card).fetchSemanticsNodes().size)
        assertNoButton()
    }

    // Review 5: the same number of posts is asked for again.
    @Test
    fun aLateOlderPageDoesNotTakeAnEditBack() {
        openList(45)
        val arrive = delayNextReply()
        olderWhile {
            edit(30)
            announce(30)
            assertTrue("the edit is not shown", eventually { "Post 030, edited" in cards() })
            arrive()
            settle()
        }
        assertEquals("the list after the late reply", titles(45 downTo 31) + "Post 030, edited" + titles(29 downTo 6), cards())
        assertPages(20, 40, 20, 40)
    }

    // Review 6: nine posts fit in 256 KiB and 19 in 512 KiB.
    @Test
    fun postsOfOneDateOverTheBudgetKeepThoseThatFit() {
        published = { time(1) }
        overTheBudgetWithoutAnOrderByDate()
    }

    // Review 6
    @Test
    fun postsWithoutADateOverTheBudgetKeepThoseThatFit() {
        published = { null }
        overTheBudgetWithoutAnOrderByDate()
    }

    // Review 7: both ways round, for the order of the checks is not fixed.
    @Test
    fun aTimeoutOfOneExactReadDoesNotKeepTheNext() = oneTimesOut(X, X + 1)

    // Review 7
    @Test
    fun aTimeoutOfTheOtherExactReadDoesNotKeepTheFirst() = oneTimesOut(X + 1, X)

    // Review 7
    @Test
    fun anExactReadThatGetsNoAnswerDoesNotHoldUpTheOtherAccount() {
        val db = h.connectReaderDatabase {
            for (reader in listOf(service.a, service.b)) {
                it.execSQL(
                    "INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed, baseline_at) VALUES (?, ?, 1, 1)",
                    arrayOf<Any>(reader.uuid, publisher.toString()),
                )
                insert(it, "tatrak_blog_unread", X, reader)
                for (n in 3..24) insert(it, "tatrak_blog_read", n, reader)
            }
        }
        fill(24)
        val answer = checkNotNull(h.automaticReply)
        h.automaticReply = { author, response ->
            val request = h.requests.last()
            if (request.account != service.a.uuid || request.items.items.isEmpty()) answer(author, response)
        }
        posts -= X
        reconnect()
        assertTrue("Alice's post was not asked for", eventually { exactReads() == listOf(id(X)) })
        service.b.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        assertTrue("Bob's post is still unread", eventually { !service.blogFeedCache.unread(service.b.uuid, publisher, id(X)) })
        assertEquals("the unread posts", listOf("A:$publisher:${id(X)}"), rows(db, "tatrak_blog_unread"))
    }

    // Review 7
    @Test
    fun aLostConnectionEndsTheExactReads() {
        followedSince(0) { db ->
            for (n in listOf(X, X + 1)) insert(db, "tatrak_blog_unread", n)
            for (n in 4..24) insert(db, "tatrak_blog_read", n)
        }
        fill(24)
        val answer = checkNotNull(h.automaticReply)
        h.automaticReply = { author, response ->
            if (h.requests.last().items.items.isEmpty()) {
                answer(author, response)
            } else {
                service.a.online = false
                response.setException(TimeoutException())
            }
        }
        reconnect()
        assertTrue("no post was asked for", eventually { exactReads().isNotEmpty() })
        settle()
        assertEquals("the exact-item reads", 1, exactReads().size)
        assertTrue(isUnread(X) && isUnread(X + 1))
    }

    // Review 8: the first page of the old connection (45 to 26) arrives on the new one, with 25 more posts published in between.
    @Test
    fun aReplyFromBeforeAReconnectHidesNoPostOfTheOfflineTime() {
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        val arrive = delayNextReply()
        reconnect()
        assertPages(20)
        fill(70)
        reconnect()
        settle()
        arrive()
        eventually { unreadCount() == 50 }
        settle()
        assertEquals("the unread posts", (21..70).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the stored posts", (51..70).map(::id), storedItems(db, service.a.uuid))
    }

    // Review 8: a retraction's check, taken by a read of the old connection.
    @Test
    fun aReplyFromBeforeAReconnectLosesNoCheck() {
        pushedOffThePage()
        val arrive = delayNextReply()
        val requests = h.requests.size
        posts -= X
        retract(X)
        assertTrue("the retraction read nothing", eventually { h.requests.size > requests })
        reconnect()
        settle()
        arrive()
        assertTrue("the retracted post is still unread", eventually { !isUnread(X) })
    }

    // Review 9: such a post counts as published when it was read.
    @Test
    fun aRefreshKeepsAnOlderPostWithoutADate() {
        published = { n -> time(n).takeIf { n != 10 } }
        listOlderAndRefresh()
    }

    // Review 9: posts 27 and 28, the first ones on the refreshed page, say they are older than the rest.
    @Test
    fun aRefreshKeepsOlderPostsBehindBackdatedOnes() {
        published = { n -> if (n == 27 || n == 28) time(n - 26) else time(n) }
        listOlderAndRefresh()
    }

    // Review 9: post 10, edited last, keeps its first date, and is then removed.
    @Test
    fun aRemovedPostWhoseEditMadeItTheNewestLeavesTheList() {
        updated = { n -> if (n == 10) time(46) else time(n) }
        fill(45)
        republish(10)
        openList(45)
        older(40)
        assertEquals(titles(45 downTo 6), cards())
        posts -= 10
        refreshes(20, 40) { retract(10) }
        assertEquals("the list after the removal", titles((45 downTo 5) - 10), cards())
    }

    // Review 11
    @Test
    fun aBlockDuringAnOlderReadShowsNothing() {
        openList(45)
        val arrive = delayNextReply()
        olderWhile {
            ReflectionHelpers.getField<MutableSet<Jid>>(service.a.xmppConnection.getManager(BlockingManager::class.java), "blocklist").add(publisher)
            service.blogFeedCache.blocked(service.a.uuid, publisher)
            arrive()
            settle()
        }
        val list = service.blogFeedCache.lists.single()
        assertFalse("the late reply was added", list.cards().any { it.post.link.id == id(6) })
    }

    // Review 11: the older posts were in memory only.
    @Test
    fun afterARestartOnlyTheStoredPageIsLeft() {
        val db = following(45)
        val screen = openList(45)
        older(40)
        close(screen)
        val restarted = h.restartOfflineReaderService(db)
        restarted.b.setOption(Account.OPTION_DISABLED, true)
        h.service = restarted
        openList(45)
        assertEquals("the list after a restart", titles(45 downTo 26), cards())
    }

    // Review 11: a server that ignores the limit.
    @Test
    fun aReplyLongerThanAskedForChangesNothing() {
        openList(65)
        h.automaticReply = { author, response -> response.set(page(author, posts.sortedDescending())) }
        older(40)
        compose.runOnIdle { assertTrue("the read did not fail", service.blogFeedCache.lists.single().failed) }
        assertEquals("the list", titles(65 downTo 46), cards())
        assertTrue("the list no longer offers $OLDER", shown(OLDER))
    }

    // Re-review 1: the list that asked is closed while the database deletes the stored copy.
    @Test
    fun aDenialReachesEveryCopyWhenTheListThatAskedIsClosed() {
        val db = following(45)
        val asking = openList(45)
        val list = service.blogFeedCache.lists.single()
        openList(45)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        compose.runOnIdle { CoroutineScope(Dispatchers.Main).launch { feed.load(input, 20, refresh = false) } }
        assertTrue("the feed holds no posts", eventually { feed.cards(input).isNotEmpty() })
        deny()
        val write = holdDatabase()
        compose.runOnIdle { list.loadOlder() }
        settle()
        close(asking)
        write()
        settle()
        assertGone(db)
        assertEquals("the posts in the feed after a denial", 0, feed.cards(input).size)
    }

    // Re-review 1: the connection is lost as the catch-up's denial arrives.
    @Test
    fun aDenialOfACatchUpReachesTheListWithoutAConnection() = deniedCatchUp(40) {
        service.a.online = false
        denied()
    }

    // Re-review 2: access is back and the newest page stored when the denial of an earlier request arrives.
    @Test
    fun aLateDenialAfterANewerPageReadsTheNewestPageOnceMore() {
        val db = following(45)
        openList(45)
        val arrive = delayDenial()
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        announce(45)
        settle()
        val requests = h.requests.size
        arrive()
        settle()
        assertEquals("the stored posts", (26..45).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the list", titles(45 downTo 26), cards())
        assertEquals("the pages read after the denial", listOf(20), h.requests.drop(requests).map(::asked))
    }

    // Re-review 2: the newest page was asked for after access was back, but the denial arrives first.
    @Test
    fun aLateDenialDuringANewerReadReadsTheNewestPageOnceMore() {
        val db = following(45)
        openList(45)
        val denial = delayDenial()
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        settle()
        val page = delayNextReply()
        announce(45)
        settle()
        val requests = h.requests.size
        denial()
        settle()
        assertEquals("the stored posts after the denial", emptyList<String>(), storedItems(db, service.a.uuid))
        page()
        settle()
        assertEquals("the stored posts", (26..45).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the list", titles(45 downTo 26), cards())
        assertEquals("the pages read after the denial", listOf(20), h.requests.drop(requests).map(::asked))
    }

    // Re-review 2: the denied request is the event's, the newer success the older posts'.
    @Test
    fun aLateDenialOfTheNewestPageReadsItOnceMore() {
        val db = following(45)
        openList(45)
        val arrive = delayDenial()
        announce(45)
        settle()
        older(40)
        val requests = h.requests.size
        arrive()
        settle()
        assertEquals("the stored posts", (26..45).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the list", titles(45 downTo 26), cards())
        assertEquals("the pages read after the denial", listOf(20), h.requests.drop(requests).map(::asked))
    }

    // Re-review 4: its new text carries no publication date.
    @Test
    fun anUndatedEditNoEventToldOfIsShown() {
        openList(45)
        edit(10)
        published = { n -> time(n).takeIf { n != 10 } }
        updated = { n -> time(46).takeIf { n == 10 } }
        older(40)
        assertEquals("the list after the older read", listOf("Post 010, edited") + titles((45 downTo 6) - 10), cards())
        older(60)
        assertEquals("the list after the second older read", listOf("Post 010, edited") + titles((45 downTo 1) - 10), cards())
        assertNoButton()
    }

    // Re-review 4
    @Test
    fun newPostsAnOlderReadFindsCountAndAlertFromProsody() = newPostsAnOlderReadFindsCountAndAlert()

    // Re-review 4
    @Test
    fun newPostsAnOlderReadFindsCountAndAlertFromEjabberd() {
        ejabberd = true
        newPostsAnOlderReadFindsCountAndAlert()
    }

    // Round 3 review 2: a server whose replies never agree does not make the app ask again.
    @Test
    fun repliesThatDisagreeEndTheReads() {
        openList(45)
        var next = 100
        h.automaticReply = { author, response -> response.set(page(author, List(asked(h.requests.last())) { next++ }.asReversed())) }
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        assertPages(20, 40)
    }

    // Round 3 review 2: one list's 40 posts always end as the page X does, the other's 60 as Y; the newest page is X and Y in turn.
    @Test
    fun twoListsThatNeverAgreeEndTheReads() {
        openList(70)
        openList(70)
        val lists = service.blogFeedCache.lists.toList()
        compose.runOnIdle { lists[0].loadOlder() }
        settle()
        compose.runOnIdle { lists[1].loadOlder() }
        settle()
        compose.runOnIdle { lists[1].loadOlder() }
        settle()
        val before = h.requests.size
        val held = HashMap<Int, () -> Unit>()
        var x = false
        h.automaticReply = { author, response ->
            val limit = asked(h.requests.last())
            fun answer(first: Int) = response.set(page(author, (first downTo first - limit + 1).toList()))
            when {
                // Ends the reads of an app that would go on for ever.
                h.requests.size > before + 30 -> response.setException(TimeoutException())
                limit == 20 -> {
                    x = !x
                    answer(if (x) 70 else 71)
                }
                else -> {
                    held[limit] = { answer(if (limit == 40) 70 else 71) }
                    // The list that agrees with the last newest page gets its reply first.
                    if (held.size == 2) (if (x) listOf(40, 60) else listOf(60, 40)).map { checkNotNull(held.remove(it)) }.forEach { it() }
                }
            }
        }
        announce(70)
        settle()
        assertEquals("the pages read after the event", listOf(20, 40, 60), h.requests.drop(before).map(::asked).sorted())
    }

    // Round 3 review 3: the newest page lists no post at all, and a read of 40 would get no answer.
    @Test
    fun aShortNewestPageIsTheWholeListFromProsody() = aShortNewestPageIsTheWholeList()

    // Round 3 review 3
    @Test
    fun aShortNewestPageIsTheWholeListFromEjabberd() {
        ejabberd = true
        aShortNewestPageIsTheWholeList()
    }

    // Round 3 review 3: post 45 was removed, and the read of 40 gets no answer.
    @Test
    fun aFailedLargerReadLeavesTheNewestPageFromProsody() = aFailedLargerReadLeavesTheNewestPage()

    // Round 3 review 3
    @Test
    fun aFailedLargerReadLeavesTheNewestPageFromEjabberd() {
        ejabberd = true
        aFailedLargerReadLeavesTheNewestPage()
    }

    // Round 3 review 1: post 46 is removed and the account reconnects while the write of the page listing it waits; the new read gets no answer.
    @Test
    fun aWriteThatWaitedOverAReconnectStoresAndAlertsNothing() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = following(45)
        openList(45)
        val arrive = delayNextReply()
        publish(46)
        settle()
        // The read of the stored sort keys still runs.
        val write = holdDatabase(after = 1)
        arrive()
        settle()
        posts -= 46
        h.automaticReply = { _, response -> response.setException(TimeoutException()) }
        reconnect()
        settle()
        compose.runOnIdle(write)
        settle()
        assertEquals("the posts notified", emptyList<String>(), notified())
        assertEquals("the count", 0, unreadCount())
        assertEquals("the seen posts", emptyList<String>(), rows(db, "tatrak_blog_seen").filter { it.endsWith(id(46)) })
        assertEquals("the stored posts", (26..45).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the list", titles(45 downTo 26), cards())
        val fresh = runBlocking { service.blogFeedCache.fresh(service.a.uuid, System.currentTimeMillis()) }
        assertEquals("the stored posts that may be shown", (26..45).map(::id), fresh?.map { it.itemId }?.sorted())
    }

    // Round 3 review 5: the replies for older posts arrive after two reconnects, each of which asked for them again.
    @Test
    fun aSupersededOlderReadIsNotSentAgainAfterReconnects() {
        openList(45)
        val held = holdOlder()
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        repeat(2) {
            settle()
            reconnect()
        }
        assertPages(20, 40, 20, 40, 20, 40)
        for (reply in held.toList()) {
            compose.runOnIdle(reply)
            settle()
        }
        assertPages(20, 40, 20, 40, 20, 40)
        assertEquals("the list", titles(45 downTo 6), cards())
    }

    // Round 3 review 5: the newest page's own read waits, so only the older read itself can ask again.
    @Test
    fun theLatestOlderReadIsSentAgainOncePerReconnect() {
        openList(45)
        val held = holdOlder { true }
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        settle()
        for (n in 1..2) {
            reconnect()
            settle()
            val older = h.requests.indices.filter { asked(h.requests[it]) == 40 }
            assertEquals("the older reads before the reply", n, older.size)
            // The opening page was answered before.
            compose.runOnIdle(held[older.last() - 1])
            settle()
        }
        val last = h.requests.indexOfLast { asked(it) == 40 }
        compose.runOnIdle(held[last - 1])
        settle()
        assertPages(20, 40, 20, 40, 40)
        assertEquals("the list", titles(45 downTo 6), cards())
    }

    // Round 3 review 5: four reads hold every permit while the list is closed.
    @Test
    fun anOlderReadCancelledInTheQueueIsNeverSent() {
        val screen = openList(45)
        val cache = service.blogFeedCache
        val list = cache.lists.single()
        val release = hold()
        compose.runOnIdle {
            repeat(4) { CoroutineScope(Dispatchers.Main).launch { cache.older(service.a.uuid, publisher, service.a.xmppConnection, 60) } }
        }
        settle()
        compose.runOnIdle { list.loadOlder() }
        settle()
        assertPages(20, 60, 60, 60, 60)
        close(screen)
        release()
        assertPages(20, 60, 60, 60, 60)
    }

    // Round 3 review 6: posts 21 to 45 came offline; the denial of the first page arrives after the older posts were read.
    @Test
    fun aLateDenialOfTheFirstPageLosesNoPostOfTheOfflineTime() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        openList(20)
        fill(45)
        val arrive = delayDenial()
        reconnect()
        settle()
        older(40)
        arrive()
        settle()
        assertAllUnread(db)
    }

    // Round 3 review 6: posts 21 to 45 are unread and notified, five of them off the page.
    @Test
    fun aLateDenialOfTheNewestPageKeepsTheUnreadPostsOffThePage() {
        val db = unreadBeyondThePage()
        val arrive = delayDenial()
        announce(45)
        settle()
        older(40)
        arrive()
        settle()
        assertUnreadWithoutANewAlert(db, 21..45)
    }

    // Round 3 review 6: the denied request is the older posts', and the newest page is still on its way.
    @Test
    fun aLateDenialOfOlderPostsKeepsTheUnreadPostsOffThePage() {
        val db = unreadBeyondThePage()
        val denial = delayDenial()
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        settle()
        val page = delayNextReply()
        announce(45)
        settle()
        denial()
        settle()
        page()
        settle()
        assertUnreadWithoutANewAlert(db, 21..45)
    }

    // Round 3 review 6: the older posts were asked for after the first page, but before the catch-up's 60, which is denied.
    @Test
    fun aDenialOfACatchUpAfterEveryOtherReplyIsNotReadAgain() {
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        openList(20)
        fill(85)
        val answer = checkNotNull(h.automaticReply)
        var catchUp: (() -> Unit)? = null
        h.automaticReply = { author, response ->
            when (asked(h.requests.last())) {
                40 -> if (catchUp == null) catchUp = { answer(author, response) } else answer(author, response)
                60 -> response.setException(IqErrorException(denied()))
                else -> answer(author, response)
            }
        }
        reconnect()
        settle()
        older(40)
        compose.runOnIdle { checkNotNull(catchUp) { "no catch-up" }() }
        assertPages(20, 20, 40, 40, 60)
        assertGone(db)
    }

    // Re-review 7: the page with post 46 was asked for before the reconnect, and 46 was removed since; the new read gets no answer.
    @Test
    fun aPageFromBeforeAReconnectShowsStoresAndAlertsNothing() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = following(45)
        openList(45)
        val arrive = delayNextReply()
        publish(46)
        settle()
        posts -= 46
        reconnect()
        settle()
        val answer = checkNotNull(h.automaticReply)
        h.automaticReply = { _, response -> response.setException(TimeoutException()) }
        val requests = h.requests.size
        arrive()
        settle()
        assertEquals("the posts notified", emptyList<String>(), notified())
        assertEquals("the count", 0, unreadCount())
        assertEquals("the stored posts", (26..45).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the list", titles(45 downTo 26), cards())
        assertEquals("the pages read on the new connection", listOf(20), h.requests.drop(requests).map(::asked))
        h.automaticReply = answer
    }

    // Re-review 7: the older posts too; post 10 was removed since.
    @Test
    fun olderPostsFromBeforeAReconnectAreReadAgain() {
        openList(45)
        val arrive = delayNextReply()
        olderWhile {
            posts -= 10
            val newest = delayNextReply()
            reconnect()
            settle()
            arrive()
            settle()
            assertFalse("the removed post is shown", "Post 010" in cards())
            newest()
            settle()
        }
        assertEquals("the list", titles((45 downTo 5) - 10), cards())
    }

    // Re-review 7: the first of two exact reads is under way; the new connection's own check then asks for both.
    @Test
    fun aReconnectEndsTheExactReadsOfTheOldConnection() {
        followedSince(0) { db ->
            for (n in listOf(X, X + 1)) insert(db, "tatrak_blog_unread", n)
            for (n in 4..24) insert(db, "tatrak_blog_read", n)
        }
        fill(24)
        val answer = checkNotNull(h.automaticReply)
        val held = ArrayList<() -> Unit>()
        h.automaticReply = { author, response ->
            if (h.requests.last().items.items.isEmpty() || held.isNotEmpty()) answer(author, response) else held += { answer(author, response) }
        }
        reconnect()
        assertTrue("no post was asked for", eventually { exactReads().size == 1 })
        val first = h.requests.last().items.items.single().id
        reconnect()
        settle()
        h.automaticReply = answer
        // The held reply is for the first request.
        compose.runOnIdle { h.requests.first { it.items.items.isNotEmpty() }.response.set(page(publisher, listOf(if (first == id(X)) X else X + 1))) }
        assertTrue(eventually { exactReads().size >= 3 })
        settle()
        assertEquals("the exact-item reads", 3, exactReads().size)
        assertTrue(isUnread(X) && isUnread(X + 1))
    }

    // Re-review 8: the reply for older posts never arrives before the next event.
    @Test
    fun onlyTheReplyToTheLatestRequestIsShownAndATapAsksForNoMore() {
        openList(45)
        val held = holdOlder()
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        for (n in 46..48) {
            settle()
            publish(n)
        }
        settle()
        assertPages(20, 40, 20, 40, 20, 40, 20, 40)
        compose.runOnIdle { held.asReversed().forEach { it() } }
        settle()
        assertPages(20, 40, 20, 40, 20, 40, 20, 40)
        assertEquals("the list", titles(48 downTo 9), cards())
        compose.runOnIdle { assertFalse("the list still loads", service.blogFeedCache.lists.single().loading) }
    }

    // Re-review 9: every reply brings the list further back.
    @Test
    fun theButtonStaysUntilTheOldestPostIsShown() {
        openList(40)
        fill(60)
        older(40)
        assertEquals("the list after the older read", titles(60 downTo 21), cards())
        refreshes(20, 40) { announce(60) }
        older(60)
        assertEquals("the list after the second older read", titles(60 downTo 1), cards())
        older(80)
        assertNoButton()
    }

    // Round 4 review 1: posts 21 to 45 were dismissed from the shade before the denial.
    @Test
    fun aDenialAlertsNoDismissedPostAgain() {
        val db = unreadBeyondThePage()
        app.getSystemService(NotificationManager::class.java).cancelAll()
        denyThePage()
        serve()
        announce(45)
        settle()
        assertUnreadWithoutANewAlert(db, 21..45)
    }

    // Round 4 review 1: posts 21 to 45 were found with alerts off, which are on before access returns.
    @Test
    fun aDenialAlertsNoPostFoundWithAlertsOff() {
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        reconnect()
        settle()
        assertEquals("the count", 25, unreadCount())
        denyThePage()
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        serve()
        announce(45)
        settle()
        assertEquals("the unread posts", (21..45).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 25, unreadCount())
        assertEquals("the notifications raised", emptyList<String>(), notificationCalls())
    }

    // Round 4 review 3: the oldest post of the page is read, so the page alone looks caught up; post 40 is read during the denial.
    @Test
    fun aDenialKeepsTheUnreadPostsBesideReadOnes() {
        val db = unreadBeyondThePage()
        read(26)
        denyThePage()
        read(40)
        serve()
        announce(45)
        settle()
        assertUnreadWithoutANewAlert(db, (21..45) - 26 - 40)
    }

    // Round 5 review 1: the denial of the newest page arrives while the account is disabled.
    @Test
    fun aDenialWhileTheAccountIsDisabledKeepsTheUnreadPosts() {
        val db = unreadBeyondThePage()
        read(26)
        val arrive = delayDenial()
        announce(45)
        settle()
        service.a.setOption(Account.OPTION_DISABLED, true)
        arrive()
        settle()
        service.a.setOption(Account.OPTION_DISABLED, false)
        announce(45)
        settle()
        assertUnreadWithoutANewAlert(db, (21..45) - 26)
    }

    // Round 5 review 1: after a denial, a short page arrives while the account is disabled, and the app restarts.
    @Test
    fun aShortPageWhileTheAccountIsDisabledKeepsTheDenialOverARestart() {
        unreadBeyondThePage()
        val screen = screens.last()
        denyThePage()
        posts -= 1..29
        serve()
        val page = delayNextReply()
        announce(45)
        settle()
        service.a.setOption(Account.OPTION_DISABLED, true)
        page()
        settle()
        assertEquals("the count after the page", 0, unreadCount())
        close(screen)
        val restarted = h.restartOfflineReaderService(checkNotNull(h.readerDatabase))
        val db = checkNotNull(h.readerDatabase)
        restarted.b.setOption(Account.OPTION_DISABLED, true)
        h.service = restarted
        service.blogFeedCache.loadFollows()
        assertTrue("the follows were not loaded", eventually { service.blogFeedCache.followsLoaded })
        settle()
        assertEquals("the count after the restart", 0, unreadCount())
        restarted.a.online = true
        h.recordPageRequests(restarted.a, restarted)
        serve()
        announce(45)
        settle()
        assertEquals("the unread posts", (30..45).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 16, unreadCount())
    }

    // Round 4 review 3: post 22, off the page, is removed during the denial.
    @Test
    fun aPostRemovedDuringADenialIsNotUnreadAfterIt() {
        val db = unreadBeyondThePage()
        read(26)
        denyThePage()
        posts -= 22
        serve()
        announce(45)
        settle()
        assertEquals("the exact-item reads", (21..25).map(::id), exactReads().sorted())
        assertUnreadWithoutANewAlert(db, (21..45) - 22 - 26)
    }

    // Round 4 review 3: the app restarts during the denial.
    @Test
    fun aDenialKeepsTheUnreadPostsOverARestart() {
        unreadBeyondThePage()
        val screen = screens.last()
        read(26)
        denyThePage()
        close(screen)
        val restarted = h.restartOfflineReaderService(checkNotNull(h.readerDatabase))
        val db = checkNotNull(h.readerDatabase)
        restarted.b.setOption(Account.OPTION_DISABLED, true)
        h.service = restarted
        service.blogFeedCache.loadFollows()
        assertTrue("the follows were not loaded", eventually { service.blogFeedCache.followsLoaded })
        settle()
        assertEquals("the count after the restart", 0, unreadCount())
        assertFalse("a post is unread after the restart", isUnread(45))
        assertEquals("the notifications after the restart", emptyList<String>(), notified())
        restarted.a.online = true
        h.recordPageRequests(restarted.a, restarted)
        serve()
        announce(45)
        settle()
        assertUnreadWithoutANewAlert(db, (21..45) - 26)
    }

    // Round 4 review 2: the event's page is sent before post 19 goes and arrives after the 40 posts asked for later.
    @Test
    fun anOlderNewestPageArrivingLastIsNotShownFromProsody() = anOlderNewestPageArrivesLast()

    // Round 4 review 2
    @Test
    fun anOlderNewestPageArrivingLastIsNotShownFromEjabberd() {
        ejabberd = true
        anOlderNewestPageArrivesLast()
    }

    // Round 4 review 2: the same two replies, in the order they were sent.
    @Test
    fun anOlderNewestPageArrivingFirstStopsNoLaterReadFromProsody() = anOlderNewestPageArrivesFirst()

    // Round 4 review 2
    @Test
    fun anOlderNewestPageArrivingFirstStopsNoLaterReadFromEjabberd() {
        ejabberd = true
        anOlderNewestPageArrivesFirst()
    }

    // Round 5 review 2: the stale page that lists post 19 restores it neither in storage, nor in the feed, nor in the list reopened offline.
    @Test
    fun anOlderNewestPageArrivingLastRestoresNothing() {
        val db = following(20)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        compose.runOnIdle { CoroutineScope(Dispatchers.Main).launch { feed.load(input, 20, refresh = false) } }
        assertTrue("the feed holds no posts", eventually { feed.cards(input).isNotEmpty() })
        val page = holdAPageThatListsPost19()
        older(40)
        page()
        settle()
        assertEquals("the stored posts", (1..18).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the feed", titles(18 downTo 1), compose.runOnIdle { feed.cards(input) }.map { it.post.text.title })
        close(screens.last())
        service.a.online = false
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, publisher, service.a.uuid))
        assertTrue("the author list shows no posts", eventually { shown(title(18)) })
        assertEquals("the list reopened offline", titles(18 downTo 1), cards())
    }

    // Round 6 review 6: the 40 and then the stale page arrive while the database is busy; both wait for it, the 40 first.
    @Test
    fun anOlderNewestPageWaitingBehindTheDatabaseRestoresNothing() {
        val db = following(20)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        compose.runOnIdle { CoroutineScope(Dispatchers.Main).launch { feed.load(input, 20, refresh = false) } }
        assertTrue("the feed holds no posts", eventually { feed.cards(input).isNotEmpty() })
        val page = holdAPageThatListsPost19()
        val database = holdDatabase()
        older(40)
        page()
        settle()
        database()
        settle()
        assertEquals("the stored posts", (1..18).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the feed", titles(18 downTo 1), compose.runOnIdle { feed.cards(input) }.map { it.post.text.title })
        close(screens.last())
        service.a.online = false
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, publisher, service.a.uuid))
        assertTrue("the author list shows no posts", eventually { shown(title(18)) })
        assertEquals("the list reopened offline", titles(18 downTo 1), cards())
    }

    // Round 7 review 5: the stale page has its sort keys and waits to be written when the 40 arrives.
    @Test
    fun anOlderNewestPageWaitingToBeWrittenRestoresNothing() {
        val db = following(20)
        val input = ContactsFeedInput.from(service, service.a.uuid)
        val feed = ContactsFeed()
        compose.runOnIdle { CoroutineScope(Dispatchers.Main).launch { feed.load(input, 20, refresh = false) } }
        assertTrue("the feed holds no posts", eventually { feed.cards(input).isNotEmpty() })
        val page = holdAPageThatListsPost19()
        // The page's sort key query runs; its write waits.
        val database = holdDatabase(after = 1)
        page()
        settle()
        older(40)
        database()
        settle()
        assertEquals("the stored posts", (1..18).map(::id), storedItems(db, service.a.uuid))
        assertEquals("the feed", titles(18 downTo 1), compose.runOnIdle { feed.cards(input) }.map { it.post.text.title })
        close(screens.last())
        service.a.online = false
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, publisher, service.a.uuid))
        assertTrue("the author list shows no posts", eventually { shown(title(18)) })
        assertEquals("the list reopened offline", titles(18 downTo 1), cards())
    }

    // Round 6 review 6: the catch-up's 40 lists post 50, which is removed before a whole list read and the catch-up's 60.
    @Test
    fun aPostRemovedAfterTheCatchUpListedItIsNotUnread() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(85)
        var forty: (() -> Unit)? = null
        h.automaticReply = { author, response ->
            val request = h.requests.last()
            if (forty == null && request.items.items.isEmpty() && asked(request) == 40) {
                val made = SettableFuture.create<Iq>()
                reply(request, author, made)
                forty = { response.setFuture(made) }
            } else reply(request, author, response)
        }
        reconnect()
        settle()
        posts -= 50
        val cache = service.blogFeedCache
        compose.runOnIdle { CoroutineScope(Dispatchers.Main).launch { cache.older(service.a.uuid, publisher, service.a.xmppConnection, 100) } }
        settle()
        compose.runOnIdle { checkNotNull(forty) { "no catch-up" }() }
        settle()
        assertPages(20, 40, 100, 60, 80)
        val unread = (21..85) - 50
        assertEquals("the unread posts", unread.map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the posts notified", unread.map(::id), notified())
    }

    // Round 6 review 9: the evidence of a whole list read goes once no read sent before it is left.
    @Test
    fun aWholeListReadIsNotKeptAfterTheReadsItCanFilter() {
        openList(45)
        val cache = service.blogFeedCache
        compose.runOnIdle { CoroutineScope(Dispatchers.Main).launch { cache.older(service.a.uuid, publisher, service.a.xmppConnection, 60) } }
        settle()
        assertPages(20, 60)
        val wholes = cache.javaClass.getDeclaredField("wholes").apply { isAccessible = true }.get(cache) as Map<*, *>
        assertEquals("the whole list reads kept", emptyMap<Any, Any>(), compose.runOnIdle { wholes.toMap() })
    }

    // Round 5 review 3: the background page is sent, then the 40 asked for before it, from the queue.
    @Test
    fun aQueuedOlderReadIsNotRepeatedByAnEarlierPage() = aQueuedOlderReadWins(short = false)

    // Round 5 review 3: the same, with a page that lists every post.
    @Test
    fun aQueuedOlderReadIsNotCancelledByAnEarlierShortPage() = aQueuedOlderReadWins(short = true)

    // Round 4 review 2: a full page, which would be read as many again and kept in case that fails.
    @Test
    fun anOlderFullPageIsNeitherReadAgainNorKept() {
        openList(45)
        val page = delayNextReply()
        publish(46)
        settle()
        older(40)
        failOlder()
        page()
        settle()
        assertPages(20, 20, 40)
        assertEquals("the list", titles(46 downTo 7), cards())
        compose.runOnIdle { assertFalse("the list reports a failure", service.blogFeedCache.lists.single().failed) }
    }

    // Round 4 review 4: the account reconnects as the write of a page commits.
    @Test
    fun aReconnectWaitsForACommitThatPassedItsCheck() {
        following(45)
        val arrive = delayNextReply()
        publish(46)
        settle()
        val entered = CountDownLatch(1)
        val online = CountDownLatch(1)
        var between: Boolean? = null
        PlatformDatabase.beforeEnd = {
            PlatformDatabase.beforeEnd = null
            thread {
                entered.countDown()
                service.blogFeedCache.online(service.a)
                online.countDown()
            }
            // Measured from the reconnect's start, so a worker that starts late cannot pass for one that waits.
            check(entered.await(3, TimeUnit.SECONDS)) { "the reconnect never started" }
            between = online.await(500, TimeUnit.MILLISECONDS)
        }
        try {
            arrive()
            settle()
        } finally {
            PlatformDatabase.beforeEnd = null
        }
        assertEquals("a reconnect came between the check and the commit", false, between)
        assertTrue("the reconnect never ended", online.await(3, TimeUnit.SECONDS))
        settle()
        assertEquals("the pages of the baseline, the event and the reconnect", listOf(20, 20, 20), h.requests.map(::asked))
    }

    // Round 4 review 5: the first page of 100 unknown posts arrives after a reconnect.
    @Test
    fun aFirstPageFromBeforeAReconnectStartsNoCatchUp() {
        followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(120)
        val page = delayNextReply()
        reconnect()
        settle()
        reconnect()
        settle()
        page()
        settle()
        assertPages(20, 20, 40, 60, 80, 100)
    }

    // Round 4 review 5: the account reconnects while the catch-up waits for its 40 posts.
    @Test
    fun aReconnectEndsTheCatchUpOfTheEarlierConnection() {
        followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(120)
        val answer = checkNotNull(h.automaticReply)
        val held = holdOlder()
        reconnect()
        settle()
        h.automaticReply = answer
        reconnect()
        settle()
        compose.runOnIdle(held.single())
        settle()
        assertPages(20, 40, 20, 40, 60, 80, 100)
    }

    // Round 4 review, round 3 disposition: the newest page lists 15 long posts, of which nine fit it.
    @Test
    fun aShortPageCutByItsBudgetIsNotTheWholeList() {
        body = { "x".repeat(26_300) }
        openList(15)
        assertEquals("the newest page", titles(15 downTo 7), cards())
        older(40)
        assertEquals("the list after the older read", titles(15 downTo 1), cards())
        refreshes(20, 40) { announce(15) }
        assertEquals("the list after the event", titles(15 downTo 1), cards())
    }

    /** The next page read is denied, and with it every unread post of the author goes from the count and the shade. */
    private fun denyThePage() {
        deny()
        announce(45)
        settle()
        assertEquals("the count after the denial", 0, unreadCount())
        assertFalse("a post is unread after the denial", isUnread(45))
        assertEquals("the notifications after the denial", emptyList<String>(), notified())
    }

    private fun read(n: Int) {
        compose.runOnIdle { service.blogFeedCache.markRead(listOf(service.a.uuid), publisher, id(n)) }
        settle()
    }

    /** The posts [unread] are unread again after a denial; 21 to 45 were notified once each, before it. */
    private fun assertUnreadWithoutANewAlert(db: SQLiteDatabase, unread: Iterable<Int>) {
        assertEquals("the unread posts", unread.map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", unread.count(), unreadCount())
        assertEquals("the notifications raised", (21..45).map(::id), notificationCalls())
        assertEquals("the notifications shown", emptyList<String>(), notified())
    }

    /** Post 20 of 20 is removed, and its event's page (19 to 1) is held; post 19 goes without an event. */
    private fun holdAPageThatListsPost19(): () -> Unit {
        openList(20)
        posts -= 20
        val page = delayNextReply()
        retract(20)
        settle()
        posts -= 19
        return page
    }

    private fun anOlderNewestPageArrivesLast() {
        val page = holdAPageThatListsPost19()
        older(40)
        assertEquals("the list after the older read", titles(18 downTo 1), cards())
        page()
        settle()
        assertPages(20, 20, 40)
        assertEquals("the list", titles(18 downTo 1), cards())
        assertNoButton()
    }

    /**
     * Four reads hold every permit while an event's page and then a tap's 40 queue up; the page is sent first, and
     * its reply, [short] or full, arrives before that of the 40. Each reply is made, when it arrives, for its own
     * request; post 46 comes before the full 20, so the list shows it once that page is applied.
     */
    private fun aQueuedOlderReadWins(short: Boolean) {
        openList(45)
        val cache = service.blogFeedCache
        val list = cache.lists.single()
        val held = ArrayList<() -> Unit>()
        h.automaticReply = { author, response -> h.requests.last().let { request -> held += { reply(request, author, response) } } }
        compose.runOnIdle {
            repeat(4) { CoroutineScope(Dispatchers.Main).launch { cache.older(service.a.uuid, publisher, service.a.xmppConnection, 60) } }
        }
        settle()
        announce(45)
        settle()
        compose.runOnIdle { list.loadOlder() }
        settle()
        compose.runOnIdle { held[0](); held[1]() }
        assertPages(20, 60, 60, 60, 60, 20, 40)
        if (short) posts -= 1..30 else posts += 46
        compose.runOnIdle(held[4])
        settle()
        assertEquals("the list after the 20", titles(if (short) 45 downTo 31 else 46 downTo 27), cards())
        if (short) posts += 46
        compose.runOnIdle { held[5](); held[2](); held[3]() }
        settle()
        assertPages(20, 60, 60, 60, 60, 20, 40)
        assertEquals("the list", titles(46 downTo if (short) 31 else 7), cards())
    }

    private fun anOlderNewestPageArrivesFirst() {
        val page = holdAPageThatListsPost19()
        val held = holdOlder()
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        settle()
        page()
        settle()
        assertEquals("the list after the newest page", titles(19 downTo 1), cards())
        compose.runOnIdle { held.forEach { it() } }
        settle()
        assertPages(20, 20, 40)
        assertEquals("the list", titles(18 downTo 1), cards())
    }

    /** Posts 21 and 22 are unread and notified when 63 more come offline; the catch-up then ends in [error] at the read of [limit]. */
    private fun deniedCatchUp(limit: Int, error: () -> Iq) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(20)
        publish(21)
        publish(22)
        assertUnread(21)
        assertUnread(22)
        openList(22)
        fill(85)
        val answer = checkNotNull(h.automaticReply)
        h.automaticReply = { author, response ->
            val request = h.requests.last()
            if (request.items.items.isEmpty() && asked(request) >= limit) response.setException(IqErrorException(error())) else answer(author, response)
        }
        val requests = h.requests.size
        reconnect()
        assertTrue("the catch-up did not reach $limit", eventually { h.requests.drop(requests).any { it.items.items.isEmpty() && asked(it) == limit } })
        settle()
        assertGone(db)
    }

    /** Post 45 is unread and notified, and two lists of the author are open; one of them asks for older posts and gets [error]. */
    private fun deniedOlderPage(error: () -> Iq) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = following(44)
        publish(45)
        assertUnread(45)
        assertEquals("the posts notified", listOf(id(45)), notified())
        openList(45)
        openList(45)
        deny(error)
        compose.runOnIdle { service.blogFeedCache.lists.first().loadOlder() }
        settle()
        assertGone(db)
    }

    /** No copy of the author's posts is left: in storage, in the open lists, in the count of unread ones or the notifications. */
    private fun assertGone(db: SQLiteDatabase) {
        assertEquals("the stored posts after a denial", emptyList<String>(), storedItems(db, service.a.uuid))
        assertEquals("the count after a denial", 0, unreadCount())
        assertEquals("the notifications after a denial", emptyList<String>(), notified())
        compose.runOnIdle {
            for (list in service.blogFeedCache.lists) assertEquals("the posts in an open list after a denial", 0, list.cards().size)
        }
    }

    /** The next request is denied, but the denial arrives only when the returned function runs; every other request is answered. */
    private fun delayDenial(): () -> Unit {
        val answer = checkNotNull(h.automaticReply)
        var arrive: (() -> Unit)? = null
        h.automaticReply = { _, response ->
            h.automaticReply = answer
            arrive = { response.setException(IqErrorException(denied())) }
        }
        return { compose.runOnIdle { checkNotNull(arrive) { "no request was sent" }() } }
    }

    /** The replies to requests that are [held], as the server gave them when asked; by default those for more than the newest page. */
    private fun holdOlder(held: (Int) -> Boolean = { it > 20 }): List<() -> Unit> {
        val answer = checkNotNull(h.automaticReply)
        val replies = ArrayList<() -> Unit>()
        h.automaticReply = { author, response ->
            if (!held(asked(h.requests.last()))) answer(author, response) else {
                val reply = SettableFuture.create<Iq>()
                answer(author, reply)
                replies += { response.setFuture(reply) }
            }
        }
        return replies
    }

    /** Nothing but the first [after] tasks runs on the database thread until the returned function runs. */
    private fun holdDatabase(after: Int = 0): () -> Unit {
        val cache = service.blogFeedCache
        val real = cache.executor
        val held = LinkedBlockingQueue<Runnable>()
        var left = after
        cache.executor = Executor { if (left-- > 0) real.execute(it) else held += it }
        return {
            cache.executor = real
            held.forEach(real::execute)
        }
    }

    /** Post 46 comes while posts 45 to 6 are shown. */
    private fun aNewPostReadsAsManyPostsAgain() {
        listWithOlderPosts()
        val before = h.requests.size
        publish(46)
        settle()
        assertEquals("the list after a new post", titles(46 downTo 7), cards())
        assertEquals("the pages read after the event", listOf(20, 40), h.requests.drop(before).map(::asked))
    }

    /** Post [n] is removed while posts 45 to 6 are shown. */
    private fun aRemovedPostLeavesTheList(n: Int) {
        listWithOlderPosts()
        posts -= n
        retract(n)
        settle()
        assertEquals("the list after a removal", titles((45 downTo 5) - n), cards())
    }

    /** Post [n] is edited while posts 45 to 6 are shown. */
    private fun anEditKeepsTheOlderPosts(n: Int) {
        listWithOlderPosts()
        edit(n)
        announce(n)
        settle()
        assertEquals("the list after an edit", titles(45 downTo n + 1) + "${title(n)}, edited" + titles(n - 1 downTo 6), cards())
    }

    /** Post 10 is published again, then 46 to 64, while posts 45 to 6 are shown: on Prosody the newest page is 10 and 46 to 64. */
    private fun aRepublicationKeepsTheOlderPosts() {
        listWithOlderPosts()
        republish(10)
        fill(64)
        announce(64)
        settle()
        // The 40 newest, of which Prosody counts post 10 as one.
        val listed = posts.toList().takeLast(40)
        assertEquals("the list after the new posts", titles(listed.sortedDescending()), cards())
        older(60)
        assertEquals("the list after the older read", titles(posts.toList().takeLast(60).sortedDescending()), cards())
    }

    /** Every post is removed while posts 45 to 6 are shown; only the newest page gets an answer. */
    private fun aShortNewestPageIsTheWholeList() {
        listWithOlderPosts()
        posts.clear()
        failOlder()
        refreshes(20) { retract(45) }
        assertEquals("posts are shown", 0, compose.onAllNodes(card).fetchSemanticsNodes().size)
        assertTrue("the list is not shown as empty", shown(app.getString(R.string.tatrak_blog_author_empty)))
    }

    /** Post 45 is removed, and post 10 published again, while posts 45 to 6 are shown; only the newest page gets an answer. */
    private fun aFailedLargerReadLeavesTheNewestPage() {
        listWithOlderPosts()
        posts -= 45
        republish(10)
        failOlder()
        refreshes(20, 40) { retract(45) }
        compose.runOnIdle { assertTrue("the failure is not told", service.blogFeedCache.lists.single().failed) }
        assertEquals("the list", titles(posts.toList().takeLast(20).sortedDescending()), cards())
        serve()
        older(40)
        assertEquals("the list after the next older read", titles(posts.toList().takeLast(40).sortedDescending()), cards())
    }

    /** Requests for more than the newest page get no answer. */
    private fun failOlder() {
        val answer = checkNotNull(h.automaticReply)
        h.automaticReply = { author, response ->
            if (asked(h.requests.last()) > 20) response.setException(TimeoutException()) else answer(author, response)
        }
    }

    /** Posts 21 to 45, published while Alice was offline, are unread and notified, and the author's list is open. */
    private fun unreadBeyondThePage(): SQLiteDatabase {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        reconnect()
        settle()
        assertAllUnread(db)
        openList(45)
        return db
    }

    /** Posts 21 to 45 are unread and notified. */
    private fun assertAllUnread(db: SQLiteDatabase) {
        assertEquals("the unread posts", (21..45).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 25, unreadCount())
        assertEquals("the posts notified", (21..45).map(::id), notified())
    }

    /** Posts 66 to 70 have the date of 65 and came without an event: the read for older posts shows them, the next newest page counts them. */
    private fun newPostsAnOlderReadFindsCountAndAlert() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        published = { n -> time(minOf(n, 65)) }
        val db = following(65)
        openList(65)
        fill(70)
        older(40)
        assertEquals("the unread posts after the older read", emptyList<String>(), rows(db, "tatrak_blog_unread"))
        // Opened from the list meanwhile.
        compose.runOnIdle { service.blogFeedCache.markRead(listOf(service.a.uuid), publisher, id(66)) }
        refreshes(20, 40) { announce(70) }
        assertEquals("the unread posts", (67..70).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the posts notified", (67..70).map(::id), notified())
        assertEquals("the list", titles(31..70), cards().sorted())
        assertEquals("the unread posts in the list", titles(67..70), cards(unread).sorted())
    }

    /** Asks for the older posts and, before the reply, runs [meanwhile]. */
    private fun olderWhile(meanwhile: () -> Unit) {
        val requests = h.requests.size
        compose.runOnIdle { service.blogFeedCache.lists.single().loadOlder() }
        assertTrue("$OLDER sent no request", eventually { h.requests.size > requests })
        meanwhile()
    }

    /** 45 posts of 26,300 bytes whose dates do not order them: the server's order does, and every post is reached. */
    private fun overTheBudgetWithoutAnOrderByDate() {
        body = { "x".repeat(26_300) }
        fill(45)
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, publisher, service.a.uuid))
        // Posts of one date are ordered by their IDs: the newest may be below the screen.
        assertTrue("the author list shows no posts", eventually { compose.onAllNodes(card).fetchSemanticsNodes().isNotEmpty() })
        settle()
        assertEquals("the newest page", titles(37..45), cards().sorted())
        older(40)
        assertEquals("the list after the older read", titles(27..45), cards().sorted())
        refreshes(20, 40) { announce(45) }
        assertEquals("the list after a refresh", titles(27..45), cards().sorted())
        for (limit in listOf(60, 80, 100)) older(limit)
        assertEquals("the list after the last older read", titles(1..45), cards().sorted())
        assertNoButton()
    }

    /** Two unread posts are off the page: the exact read of [slow] gets no answer, and [gone] was removed. */
    private fun oneTimesOut(slow: Int, gone: Int) {
        followedSince(0) { db ->
            for (n in listOf(slow, gone)) insert(db, "tatrak_blog_unread", n)
            for (n in 4..24) insert(db, "tatrak_blog_read", n)
        }
        fill(24)
        posts -= gone
        itemFailures[slow] = TimeoutException()
        reconnect()
        assertTrue("the removed post is still unread", eventually { !isUnread(gone) })
        settle()
        assertTrue("a timeout dropped the unread post", isUnread(slow))
        assertEquals("the exact-item reads", listOf(id(X), id(X + 1)), exactReads().sorted())
    }

    /** Posts 45 to 6 are shown, whatever their dates; after post 46 the list holds the 40 newest again. */
    private fun listOlderAndRefresh() {
        following(45)
        openList(45)
        older(40)
        assertEquals("the list after the older read", titles(6..45), cards().sorted())
        publish(46)
        settle()
        assertEquals("the list after a new post", titles(7..46), cards().sorted())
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
        val open = openList(30, OUTSIDER)
        change()
        // What the service tells every open screen.
        compose.runOnIdle {
            open.get().onAccountUpdate()
            open.get().OnUpdateBlocklist(OnUpdateBlocklist.Status.BLOCKED)
        }
        assertTrue("the open list does not say that it is closed", eventually { shown(app.getString(R.string.tatrak_blog_author_closed)) })
        assertEquals("posts are shown in the open list", 0, compose.onAllNodes(card).fetchSemanticsNodes().size)
        close(open)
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

    /** Taps the button at the end of the list, which asks for the newest [limit] posts and nothing else. */
    private fun older(limit: Int) {
        cards()
        assertTrue("the list does not end with $OLDER", shown(OLDER))
        val before = h.requests.size
        compose.onNode(hasText(OLDER) and hasClickAction()).performClick()
        assertTrue("$OLDER sent no request", eventually { h.requests.size > before })
        settle()
        val sent = h.requests.drop(before)
        assertEquals("the posts asked for", listOf(limit), sent.map(::asked))
        assertEquals(setOf(service.a.uuid to publisher), sent.map { it.account to it.publisher }.toSet())
    }

    /** The list of 45 posts asks for 40, whose titles and texts hold [bytes] in all; the newest 20 hold less than 256 KiB. */
    private fun readFortyPostsOf(bytes: Int) {
        val each = bytes / 40
        body = { n -> "x".repeat(each - title(n).length + if (n == 6) bytes % 40 else 0) }
        openList(45)
        older(40)
    }

    /** [event] makes the app read [pages] and nothing else. */
    private fun refreshes(vararg pages: Int, event: () -> Unit) {
        val before = h.requests.size
        event()
        assertTrue("the event read nothing", eventually { h.requests.size > before })
        settle()
        assertEquals("the pages read after the event", pages.toList(), h.requests.drop(before).map(::asked))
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

    /** The author has 65 posts; of the 40 newest only the first listed, post 26, is known, by [seed] or the baseline. */
    private fun catchUpStopsAtPost26(since: Int, seed: (SQLiteDatabase) -> Unit = {}) {
        val db = followedSince(since, seed)
        fill(65)
        reconnect()
        assertPages(20, 40)
        val expected = (27..65).map { "A:$publisher:${id(it)}" }
        assertEquals("the unread posts of both readers", expected, rows(db, "tatrak_blog_unread"))
        assertEquals("the new posts observed", expected, rows(db, "tatrak_blog_seen") - "A:$publisher:${id(26)}")
    }

    /** Posts 1 to 20 are read; offline 21 to 45 are published, and then post 10 is edited. */
    private fun anOldPostEditedLastDoesNotEndTheCatchUp(): SQLiteDatabase {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, true).commit()
        val db = followedSince(20) { for (n in 1..20) insert(it, "tatrak_blog_read", n) }
        fill(45)
        edit(10)
        reconnect()
        settle()
        assertEquals("the unread posts", (21..45).map { "A:$publisher:${id(it)}" }, rows(db, "tatrak_blog_unread"))
        assertEquals("the count", 25, unreadCount())
        assertEquals("the posts notified", (21..45).map(::id), notified())
        assertPages(20, 40)
        return db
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

    private fun insert(db: SQLiteDatabase, table: String, n: Int, reader: Account = service.a) = db.execSQL(
        if (table == "tatrak_blog_read") "INSERT INTO $table (account_uuid, publisher, item_id, read_at) VALUES (?, ?, ?, 1)"
        else "INSERT INTO $table (account_uuid, publisher, item_id) VALUES (?, ?, ?)",
        arrayOf(reader.uuid, publisher.toString(), id(n)),
    )

    /** The IDs of the author's posts with a notification. */
    private fun notified() = app.getSystemService(NotificationManager::class.java).activeNotifications
        .mapNotNull { it.tag?.removePrefix(BlogAlerts.tag(publisher.toString(), "")) }.sorted()

    /** The posts handed to Android as notifications, a post notified twice twice. */
    private fun notificationCalls() = BlogAlertsTest.RecordedNotifications.calls
        .mapNotNull { it.first?.removePrefix(BlogAlerts.tag(publisher.toString(), "")) }.sorted()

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

    /** The author publishes post [n] once more, with the same text. */
    private fun republish(n: Int) {
        if (!ejabberd) {
            posts -= n
            posts += n
        }
    }

    private fun edit(n: Int) {
        edited[n] = "${title(n)}, edited"
        republish(n)
    }

    /** Answers every request as Prosody or [ejabberd] does: the last `max_items` posts, or the items asked for by ID. */
    private fun serve() {
        h.automaticReply = { author, response -> reply(h.requests.last(), author, response) }
    }

    private fun reply(request: BlogFeedHarness.FeedRequest, author: Jid, response: SettableFuture<Iq>) {
        val wanted = request.items.items.map { it.id }
        val newest = posts.toList().asReversed()
        if (wanted.isEmpty()) {
            val listed = newest.take(request.items.getAttribute("max_items").toInt())
            response.set(page(author, listed).apply {
                if (ejabberd && listed.size < posts.size) getExtension(PubSub::class.java).addExtension(RsmSet()).apply {
                    addExtension(Count()).setContent(posts.size.toString())
                    addExtension(First()).setContent(id(listed.last()))
                    addExtension(Last()).setContent(id(listed.first()))
                }
            })
        } else {
            val found = newest.filter { id(it) in wanted }
            val failure = itemFailure ?: itemFailures.entries.firstOrNull { id(it.key) in wanted }?.value
                ?: IqErrorException(errorFrom(Condition.ItemNotFound(), author)).takeIf { found.isEmpty() }
            if (failure != null) response.setException(failure) else response.set(page(author, found))
        }
    }

    private fun deny(error: () -> Iq = ::denied) {
        h.automaticReply = { _, response -> response.setException(IqErrorException(error())) }
    }

    private fun missing() = errorFrom(Condition.ItemNotFound(), publisher)

    /** The server answers the next request at once, from what it holds then, but the reply arrives only when the returned function runs. */
    private fun delayNextReply(): () -> Unit {
        val answer = checkNotNull(h.automaticReply)
        var arrive: (() -> Unit)? = null
        h.automaticReply = { author, response ->
            h.automaticReply = answer
            val reply = SettableFuture.create<Iq>()
            answer(author, reply)
            arrive = { response.setFuture(reply) }
        }
        return { compose.runOnIdle { checkNotNull(arrive) { "no request was sent" }() } }
    }

    /** A reply with [numbers], given newest first and sent oldest first. */
    private fun page(author: Jid, numbers: List<Int>) = Iq(Iq.Type.RESULT).apply {
        from = author
        val items = addExtension(PubSub()).addExtension(PubSub.ItemsWrapper())
        items.setNode(MICROBLOG_NODE)
        for (n in numbers.asReversed()) items.addExtension(PubSub.Item()).apply {
            this.id = id(n)
            val atom = "http://www.w3.org/2005/Atom"
            val entry = addChild("entry", atom)
            if (n == unreadable) return@apply
            entry.addChild("title", atom).setContent(edited[n] ?: title(n))
            entry.addChild("content", atom).setContent(body(n))
            published(n)?.let { entry.addChild("published", atom).setContent(it.toString()) }
            updated(n)?.let { entry.addChild("updated", atom).setContent(it.toString()) }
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

    private fun list() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.IndexForKey) and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(card))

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
