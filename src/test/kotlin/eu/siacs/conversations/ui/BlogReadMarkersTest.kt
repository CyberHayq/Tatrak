package eu.siacs.conversations.ui

import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.chatlist.TAB_SWITCH_MS
import am.cyberhayq.chat.ui.microblog.BlogReadMode
import am.cyberhayq.chat.ui.microblog.BlogUnreadStyle
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.xmpp.OnUpdateBlocklist
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.BlockingManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.stanza.Iq
import java.time.Duration
import java.util.concurrent.Executor
import kotlin.math.ceil
import kotlin.math.floor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Read markers and the unread count of the Blogs screen (slice 2c), plan tests 2 to 16. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    // xxhdpi: one pixel is under 0.4% of a card, so 79% and 80% visible are apart.
    qualifiers = "w411dp-h891dp-xxhdpi",
    shadows = [
        ReviewFlowsTest.NoAxolotlStore::class,
        ReviewFlowsTest.NoPushRenewal::class,
        ReviewFlowsTest.SearchTaskShadow::class,
        BlogFeedFlowsTest.FailingOpenDatabase::class,
        PlatformDatabase::class,
    ],
)
class BlogReadMarkersTest {
    // Animations end in their first frame, so a semantic scroll moves a card in one frame and the timer tests know when.
    @get:Rule val compose = createEmptyComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })
    @get:Rule val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val h = BlogFeedHarness(temp)
    private val service get() = h.service
    private val publisher = BLOG_PUBLISHER
    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val viewers = ArrayList<ActivityController<PostActivity>>()

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        FloatingBars.set(app, true)
        AccountFilter.select(app, null)
        DockItems.set(app, listOf(MainTab.CHATS, MainTab.BLOGS, MainTab.PROFILE))
        // Only the timer tests and those about the modes read the feed while it is shown.
        setMode(BlogReadMode.POST)
        h.onIdle = { compose.runOnIdle(it) }
        h.start(app)
        ReviewFlowsTest.Host.service = service
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
    }

    @After
    fun stop() {
        try {
            compose.mainClock.autoAdvance = true
            viewers.toList().forEach(::close)
            shadowOf(Looper.getMainLooper()).idle()
            if (::controller.isInitialized) controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            BlogFeedFlowsTest.FailingOpenDatabase.failReads = false
            BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
            PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
            h.stop()
        }
    }

    // 2
    @Test
    fun theFirstReadAfterAFollowIsReadAndALaterPostIsUnreadThoughDatedBeforeTheFollow() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase()
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author)) }
        val viewer = openViewer()
        assertTrue("the viewer offers no Follow control", eventually { shown("Follow") })
        compose.onNodeWithText("Follow").performClick()
        close(viewer)

        openBlogs()
        assertTrue("Subscriptions does not show the followed author", eventually { shown("Post by blogger") })
        assertFalse("a post of the first read after the follow is unread", unread("Post by blogger"))
        assertEquals(0, dockCount())

        // Dated 1970, long before the follow, but new on this read.
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author).withSecondPost()) }
        refresh("Between")
        assertTrue("a post that appeared after the baseline read is not unread", eventually { unread("Between") })
        assertFalse(unread("Post by blogger"))
        assertEquals(1, dockCount())
        assertTrue(service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
        assertEquals(listOf("A:$publisher:older+entry"), markers(db))
        assertEquals(listOf("A:$publisher:between"), unreadRows(db))
        assertTrue("the follow has no baseline_at", baselines(db).single() != null)

        // Review 2c, T3: the production count reaches the Blogs entry of Profile (the menu's place with a bottom bar) through ChatListFragment.
        DockItems.set(app, listOf(MainTab.CHATS, MainTab.PROFILE))
        selectTab(MainTab.PROFILE)
        settle()
        // the bar has no Blogs now, so the only one is the page's row
        assertTrue("Profile's Blogs entry does not show the count", eventually { dockCount() == 1 })
        compose.onNode(hasText("Blogs") and hasClickAction()).performClick()
        settle()
        compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
        settle()
        assertTrue("Back from Blogs does not return to Profile", shown("Scan QR Code"))
    }

    // 3
    @Test
    fun anUpgradedFollowAddsNoUnreadPostsOnItsFirstRead() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        // A follow from schema 70: no baseline yet.
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        openBlogs()
        assertTrue("Subscriptions does not show the followed author", eventually { shown("Post by blogger") && shown("Between") })
        settle()
        assertFalse(unread("Post by blogger"))
        assertFalse(unread("Between"))
        assertEquals(0, dockCount())

        // Control: the baseline is taken, so a later post counts.
        h.automaticReply = { _, response -> response.set(page(publisher, "third" to "Third", "older+entry" to "Post by blogger", "between" to "Between")) }
        refresh("Third")
        assertTrue("a post after the upgraded follow's first read is not unread", eventually { unread("Third") })
        assertEquals(1, dockCount())
        assertEquals(listOf("A:$publisher:between", "A:$publisher:older+entry"), markers(db))
    }

    // 4
    @Test
    fun aPostReadThroughTwoAccountsCountsOnceAndMarkingItWritesBothMarkers() {
        val db = h.connectReaderDatabase {
            follow(it, service.a.uuid, publisher)
            follow(it, service.b.uuid, publisher)
        }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        refresh("Between")

        assertTrue("the new post is not unread", eventually { unread("Between") })
        assertEquals("one post through two accounts", 1, dockCount())
        assertEquals(listOf("A:$publisher:between", "B:$publisher:between"), unreadRows(db))

        openFromFeed("Between", reader = service.a.jid.asBareJid().toString())
        assertTrue("the card stays unread after it was opened", eventually { !unread("Between") })
        assertEquals(0, dockCount())
        assertEquals(
            listOf("A:$publisher:between", "A:$publisher:older+entry", "B:$publisher:between", "B:$publisher:older+entry"),
            markers(db),
        )
        assertEquals(emptyList<String>(), unreadRows(db))
    }

    // 5
    @Test
    fun ownPostsAndUnfollowedContactsHaveNoUnreadState() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val own = checkNotNull(service.a.jid.local)
        h.connectReaderDatabase { follow(it, service.a.uuid, OUTSIDER) }
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author)) }
        openBlogs()
        assertTrue(eventually { shown("Post by outsider") })
        settle()
        h.automaticReply = { author, response ->
            response.set(page(author, "new" to "New by ${author.local}", "older+entry" to "Post by ${author.local}"))
        }

        refresh("New by outsider")
        assertTrue("the followed author's new post is not unread", eventually { unread("New by outsider") })
        compose.onNodeWithText("Contacts").performClick()
        refresh("New by blogger")
        assertFalse("an unfollowed contact's post is unread", unread("New by blogger"))
        compose.onNodeWithText("My blog").performClick()
        refresh("New by $own")
        assertFalse("the account's own post is unread", unread("New by $own"))
        assertEquals(1, dockCount())
        assertFalse(service.blogFeedCache.unread(service.a.uuid, publisher, "new"))
        assertFalse(service.blogFeedCache.unread(service.a.uuid, service.a.jid.asBareJid(), "new"))
    }

    // 6
    @Test
    fun blockedAuthorsDisabledAccountsAndAccountsOutsideTheFilterAddNothing() {
        h.connectReaderDatabase {
            follow(it, service.a.uuid, publisher)
            follow(it, service.b.uuid, OUTSIDER)
        }
        h.automaticReply = { author, response -> response.set(postPage(title = "Post by ${author.local}", publisher = author)) }
        val chats = openBlogs()
        assertTrue(eventually { shown("Post by blogger") && shown("Post by outsider") })
        settle()
        h.automaticReply = { author, response ->
            response.set(page(author, "new" to "New by ${author.local}", "older+entry" to "Post by ${author.local}"))
        }
        refresh("New by outsider")
        assertTrue(eventually { shown("New by blogger") })

        assertTrue("the two new posts are not counted", eventually { dockCount() == 2 })
        selectAccount(chats, service.b.uuid)
        assertTrue("an account outside the filter is counted", eventually { dockCount() == 1 })
        selectAccount(chats, null)
        assertTrue(eventually { dockCount() == 2 })

        service.b.setOption(Account.OPTION_DISABLED, true)
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(chats, "refresh") }
        assertTrue("a disabled account is counted", eventually { dockCount() == 1 })
        service.b.setOption(Account.OPTION_DISABLED, false)
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(chats, "refresh") }
        service.b.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        assertTrue("enabling the account again does not bring its unread post back", eventually { dockCount() == 2 })

        // Host binds without the service callback, which registers the activity for block list updates.
        ReflectionHelpers.getField<MutableCollection<OnUpdateBlocklist>>(service, "mOnUpdateBlocklist").add(controller.get())
        ReflectionHelpers.getField<MutableSet<Jid>>(service.a.xmppConnection.getManager(BlockingManager::class.java), "blocklist").add(publisher)
        service.updateBlocklistUi(OnUpdateBlocklist.Status.BLOCKED)
        assertTrue("a blocked author is counted", eventually { dockCount() == 1 })
        assertTrue(service.blogFeedCache.unread(service.b.uuid, OUTSIDER, "new"))
    }

    // 7
    @Test
    fun editsKeepTheReadStateAndRemovalsLowerTheCountNeverBelowZero() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response ->
            response.set(page(publisher, "third" to "Third", "between" to "Between", "older+entry" to "Post by blogger"))
        }
        refresh("Third")
        assertTrue("two new posts are not counted", eventually { dockCount() == 2 })

        // An edit of the read post.
        h.automaticReply = { _, response ->
            response.set(page(publisher, "third" to "Third", "between" to "Between", "older+entry" to "Edited post"))
        }
        refresh("Edited post")
        assertFalse("an edit made a read post unread", unread("Edited post"))
        assertEquals(2, dockCount())

        // A retraction event; the reread no longer lists the item.
        h.automaticReply = { _, response -> response.set(page(publisher, "third" to "Third", "older+entry" to "Edited post")) }
        h.deliver(service.a, "<items node='$MICROBLOG_NODE'><retract id='between'/></items>")
        assertTrue("a retraction does not lower the count", eventually { dockCount() == 1 })

        // An item missing on reread.
        h.automaticReply = { _, response -> response.set(page(publisher, "fourth" to "Fourth", "older+entry" to "Edited post")) }
        refresh("Fourth")
        assertTrue("an item missing on reread is still counted", eventually { !shown("Third") && dockCount() == 1 })
        assertFalse(service.blogFeedCache.unread(service.a.uuid, publisher, "third"))

        // A confirmed denial of the remaining unread item, from the viewer.
        h.automaticReply = { _, response -> response.setException(IqErrorException(denied())) }
        val viewer = openViewer(item = "fourth")
        assertTrue("a confirmed denial does not lower the count", eventually { dockCount() == 0 })
        close(viewer)

        // Removing a read item again: the count stays at 0.
        h.automaticReply = { _, response -> response.set(emptyPage()) }
        h.deliver(service.a, "<items node='$MICROBLOG_NODE'><retract id='older+entry'/></items>")
        settle()
        assertEquals(0, dockCount())
        assertEquals(0, service.blogFeedCache.unreadCount(listOf(service.a.uuid)))
    }

    // 8
    @Test
    fun anUnfollowClearsThatAccountOnlyAndANewFollowTakesANewBaseline() {
        val db = h.connectReaderDatabase {
            follow(it, service.a.uuid, publisher)
            follow(it, service.b.uuid, publisher)
        }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        refresh("Between")
        assertTrue("the new post is not unread", eventually { unread("Between") })
        assertEquals(listOf("A:$publisher:between", "B:$publisher:between"), unreadRows(db))

        // The viewer's Follow control calls this.
        service.blogFeedCache.follow(service.a, publisher, false)
        assertTrue("A's unread rows stay after the unfollow", eventually { unreadRows(db) == listOf("B:$publisher:between") })
        assertEquals(listOf("B:$publisher:older+entry"), markers(db))
        assertTrue(service.blogFeedCache.unread(service.b.uuid, publisher, "between"))
        assertFalse(service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
        assertEquals(1, dockCount())

        service.blogFeedCache.follow(service.a, publisher, true)
        refresh("Between")
        assertTrue(
            "the new follow did not take a new baseline",
            eventually { markers(db) == listOf("A:$publisher:between", "A:$publisher:older+entry", "B:$publisher:older+entry") },
        )
        assertFalse(service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
        assertEquals(listOf("B:$publisher:between"), unreadRows(db))
        assertEquals(1, dockCount())
    }

    // 9: the visibility timer of "While reading the feed", on card 03 (T)
    @Test
    fun whileReadingACard80PercentVisibleStaysUnreadAt1999msAndIsReadAt2000ms() {
        val area = readingFeed()
        hideAbove(T, area)
        startReading()
        val shown = moveDown(T, ceil(0.8f * height(T)), area)
        assertTrue("card $T is ${visible(T, area)} visible, not 80%", visible(T, area) in 0.8f..0.82f)
        compose.mainClock.advanceTimeBy(shown + 1_999 - now(), ignoreFrameDuration = true)
        assertTrue("card $T was read before 2000 ms", unreadInCache(T))
        compose.mainClock.advanceTimeBy(1, ignoreFrameDuration = true)
        assertTrue("card $T is still unread at 2000 ms", readWithinTwoFrames(T))
    }

    @Test
    fun whileReadingACard79PercentVisibleStaysUnread() {
        val area = readingFeed()
        hideAbove(T, area)
        startReading()
        moveDown(T, floor(0.79f * height(T)), area)
        assertTrue("card $T is ${visible(T, area)} visible, not 79%", visible(T, area) in 0.78f..0.79f)
        compose.mainClock.advanceTimeBy(5_000, ignoreFrameDuration = true)
        assertTrue("a card 79% visible was read", unreadInCache(T))
        // Control: a few pixels more make it count.
        val shown = moveDown(T, ceil(0.8f * height(T)) - floor(0.79f * height(T)), area)
        compose.mainClock.advanceTimeBy(shown + 2_000 - now(), ignoreFrameDuration = true)
        assertTrue("card $T at 80% is not read after 2000 ms", readWithinTwoFrames(T))
    }

    @Test
    fun whileReadingAPauseAt1500msNeedsAnotherFull2sAfterTheResume() {
        val area = readingFeed()
        hideAbove(T, area)
        startReading()
        val shown = moveDown(T, height(T), area)
        assertEquals(1f, visible(T, area))
        compose.mainClock.advanceTimeBy(shown + 1_500 - now(), ignoreFrameDuration = true)
        controller.pause()
        compose.mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
        assertTrue("card $T was read while the screen was paused", unreadInCache(T))
        val resumed = now()
        controller.resume()
        compose.mainClock.advanceTimeBy(resumed + 1_999 - now(), ignoreFrameDuration = true)
        assertTrue("the timer kept the time before the pause", unreadInCache(T))
        compose.mainClock.advanceTimeBy(1, ignoreFrameDuration = true)
        assertTrue("card $T is not read 2000 ms after the resume", readWithinTwoFrames(T))
    }

    @Test
    fun whileReadingLeavingTheVisibleAreaResetsTheTimer() {
        val area = readingFeed()
        hideAbove(T, area)
        startReading()
        val shown = moveDown(T, height(T), area)
        compose.mainClock.advanceTimeBy(shown + 1_500 - now(), ignoreFrameDuration = true)
        // Under the top bar again, then back.
        moveDown(T, -height(T), area)
        assertEquals(0f, visible(T, area))
        compose.mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
        assertTrue("card $T was read while it was out of view", unreadInCache(T))
        val back = moveDown(T, height(T), area)
        compose.mainClock.advanceTimeBy(back + 1_999 - now(), ignoreFrameDuration = true)
        assertTrue("the timer kept the time before the card left the view", unreadInCache(T))
        compose.mainClock.advanceTimeBy(1, ignoreFrameDuration = true)
        assertTrue("card $T is not read 2000 ms after it came back", readWithinTwoFrames(T))
    }

    @Test
    fun whileReadingChangingTheAccountFilterResetsTheTimer() {
        val area = readingFeed()
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        hideAbove(T, area)
        startReading()
        val shown = moveDown(T, height(T), area)
        compose.mainClock.advanceTimeBy(shown + 1_500 - now(), ignoreFrameDuration = true)
        val changed = now()
        // B is disabled, so the filter to A shows the same cards.
        selectAccount(chats, service.a.uuid)
        compose.mainClock.advanceTimeByFrame()
        assertTrue("card $T left the view on the filter change", visible(T, area) >= 0.8f)
        compose.mainClock.advanceTimeBy(changed + 1_999 - now(), ignoreFrameDuration = true)
        assertTrue("the timer kept the time before the filter change", unreadInCache(T))
        compose.mainClock.advanceTimeBy(1, ignoreFrameDuration = true)
        assertTrue("card $T is not read 2000 ms after the filter change", readWithinTwoFrames(T))
    }

    @Test
    fun whileReadingACardUnderTheTopBarIsNotVisible() {
        val area = readingFeed()
        hideAbove(T, area)
        assertTrue("card $T is not on screen under the top bar", bounds(T).top >= 0f)
        startReading()
        compose.mainClock.advanceTimeBy(5_000, ignoreFrameDuration = true)
        assertTrue("a card under the top bar was read", unreadInCache(T))
        // Control: fully in the list.
        val shown = moveDown(T, height(T), area)
        compose.mainClock.advanceTimeBy(shown + 2_000 - now(), ignoreFrameDuration = true)
        assertTrue("card $T is not read 2000 ms after it was fully shown", readWithinTwoFrames(T))
    }

    @Test
    fun whileReadingACardHalfUnderTheDockIsNotVisible() {
        val area = readingFeed()
        // The list's end: card 12 sits right above "Old post", whose bottom is the area's bottom.
        list().performScrollToKey(key("old"))
        moveDown(12, area.bottom - height(12) / 2 - bounds(12).top, area)
        assertTrue("card 12 is not on screen under the dock", bounds(12).bottom <= rootHeight())
        assertEquals(0.5f, visible(12, area), 0.01f)
        startReading()
        compose.mainClock.advanceTimeBy(5_000, ignoreFrameDuration = true)
        assertTrue("a card half under the dock was read", unreadInCache(12))
        // Control: fully in the list.
        val shown = moveDown(12, -height(12) / 2, area)
        compose.mainClock.advanceTimeBy(shown + 2_000 - now(), ignoreFrameDuration = true)
        assertTrue("card 12 is not read 2000 ms after it was fully shown", readWithinTwoFrames(12))
    }

    // 10
    @Test
    fun onOpeningTheFeedEveryLoadedCardIsReadAndOneArrivingInTheBackgroundIsNot() {
        setMode(BlogReadMode.FEED)
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        // Every view marks by itself (decision 6), so the feed is closed by leaving the Blogs tab.
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment), "selectTab", ClassParameter.from(MainTab::class.java, MainTab.CHATS)) }
        // The page sliding out stays live until the tab switch ends (MainTabs).
        settle()
        h.automaticReply = { _, response -> response.set(cards(12)) }
        h.deliver(service.a, published("c12", "Event"))
        assertTrue("the posts that arrived while Subscriptions was closed are not counted", eventually { dockCount() == 12 })

        openBlogs()
        assertTrue("opening the feed did not read every loaded card", eventually { dockCount() == 0 })
        assertTrue("a card below the fold stayed unread", (1..12).none(::unreadInCache))
        assertEquals(13, markers(db).size)

        // Arrives while the view stays open.
        h.automaticReply = { _, response -> response.set(cards(13)) }
        h.deliver(service.a, published("c13", "Event"))
        assertTrue(eventually { markers(db).size == 14 })
        assertFalse(unreadInCache(13))

        // Arrives while the app is in the background.
        controller.pause().stop()
        h.automaticReply = { _, response -> response.set(cards(14)) }
        h.deliver(service.a, published("c14", "Event"))
        assertTrue("a card that arrived in the background is not unread", eventually { unreadInCache(14) })
        assertEquals(14, markers(db).size)

        // Decision 5: a return to the app with the feed on screen counts as opening it.
        controller.restart().resume()
        assertTrue("the card that arrived in the background is not read on resume", eventually { !unreadInCache(14) })
        assertEquals(15, markers(db).size)
    }

    // 11
    @Test
    fun onOpeningAPostScrollingMarksNothingAndOpeningMarksIt() {
        val db = unreadFeed()
        assertEquals("the twelve new posts are not counted", 12, dockCount())
        list().performScrollToKey(key("old"))
        compose.mainClock.advanceTimeBy(5_000)
        list().performScrollToKey(key("c01"))
        compose.mainClock.advanceTimeBy(5_000)
        assertTrue("scrolling read a card", (1..12).all(::unreadInCache))
        assertEquals(12, dockCount())

        openFromFeed("Card 01")
        assertTrue("opening a post did not read it", eventually { !unreadInCache(1) })
        assertEquals(11, dockCount())
        assertEquals(listOf("A:$publisher:c01", "A:$publisher:old"), markers(db))
    }

    // 12
    @Test
    fun openingAPostMarksItInEveryModeAndALinkMarksOnlyTheViewersAccount() {
        val db = h.connectReaderDatabase {
            follow(it, service.a.uuid, publisher)
            follow(it, service.b.uuid, publisher)
        }
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        h.automaticReply = { _, response -> response.set(cards(3)) }
        refresh("Card 01")
        assertTrue("the three new posts are not counted", eventually { dockCount() == 3 })
        // Leave the feed, so only the viewer can mark.
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment), "selectTab", ClassParameter.from(MainTab::class.java, MainTab.CHATS)) }
        // The viewer asks for one item: answered with that item alone, as a server does.
        h.automaticReply = { _, response ->
            val asked = h.requests.last().items.children.mapNotNull { (it as? PubSub.Item)?.id }.toSet()
            response.set(if (asked.isEmpty()) cards(3) else page(publisher, *(1..3).map { id(it) to title(it) }.filter { it.first in asked }.toTypedArray()))
        }

        for ((item, mode) in listOf(1 to BlogReadMode.READING, 2 to BlogReadMode.FEED, 3 to BlogReadMode.POST)) {
            setMode(mode)
            close(openViewer(item = id(item), reader = service.a.uuid).also { assertTrue(eventually { shown(title(item)) }) })
            assertTrue("opening a post under ${mode.key} did not mark it", eventually { !service.blogFeedCache.unread(service.a.uuid, publisher, id(item)) })
            assertTrue("a link marked the post for the other account", service.blogFeedCache.unread(service.b.uuid, publisher, id(item)))
        }
        assertEquals(listOf("A:$publisher:c01", "A:$publisher:c02", "A:$publisher:c03", "A:$publisher:old", "B:$publisher:old"), markers(db))
        assertEquals(3, dockCount())
    }

    // 13
    @Test
    fun afterARestartWithNoConnectionTheCountAndMarksAreTheSame() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        refresh("Between")
        assertTrue("the new post is not unread", eventually { unread("Between") })
        assertEquals(1, dockCount())

        h.automaticReply = null
        val restarted = h.restartOfflineReaderService(db)
        restarted.b.setOption(Account.OPTION_DISABLED, true)
        controller.close()
        h.service = restarted
        ReviewFlowsTest.Host.service = restarted
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
        // Host binds without the service callback; a real start calls this once the service is bound.
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(controller.get(), "onBackendConnected") }
        assertTrue("the count is not restored from storage", eventually { dockCount() == 1 })
        openBlogs()
        assertTrue("the stored posts are not shown offline", eventually { shown("Between") && shown("Post by blogger") })
        assertTrue(unread("Between"))
        assertFalse(unread("Post by blogger"))
        assertEquals(1, dockCount())
    }

    // 14
    @Test
    fun anExpiredCopyKeepsItsUnreadStateAndCount() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        refresh("Between")
        assertTrue("the new post is not unread", eventually { unread("Between") })

        service.a.online = false
        ShadowSystemClock.advanceBy(Duration.ofMinutes(6))
        compose.onNodeWithText("Contacts").performClick()
        compose.onNodeWithText("Subscriptions").performClick()
        assertTrue("the expired copy is still shown", eventually { !shown("Between") })
        assertTrue(service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
        assertEquals(1, dockCount())
    }

    // 15
    @Test
    fun aFailedMarkerWriteLeavesThePostUnread() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        refresh("Between")
        assertTrue("the new post is not unread", eventually { unread("Between") })

        // Fails at the marker insert, after the database opened: the unread delete must roll back with it.
        db.execSQL("CREATE TRIGGER fail_marker BEFORE INSERT ON tatrak_blog_read BEGIN SELECT RAISE(ABORT, 'test'); END")
        service.blogFeedCache.markRead(listOf(service.a.uuid), publisher, "between")
        settle()
        db.execSQL("DROP TRIGGER fail_marker")
        assertTrue("a failed write marked the post read", service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
        assertTrue(unread("Between"))
        assertEquals(1, dockCount())
        assertEquals(listOf("A:$publisher:older+entry"), markers(db))
        assertEquals(listOf("A:$publisher:between"), unreadRows(db))
    }

    // 16
    @Test
    fun theSettingsDefaultToTheDotAndWhileReadingAndKeepTheirValues() {
        // Set up in "On opening a post", so nothing is read before the checks.
        readingFeed()
        assertTrue("an unread card has no Unread label by default", unread("Card 05"))
        assertFalse("the default style is not the dot", bold("Card 05"))

        setStyle(BlogUnreadStyle.BOLD)
        assertTrue("changing the style does not redraw the open feed", eventually { bold("Card 05") })
        assertTrue("the bold style drops the Unread label", unread("Card 05"))

        // Both values stay over a new screen.
        controller.close()
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
        openBlogs()
        assertTrue(eventually { shown("Card 01") })
        assertTrue("the bold style was not kept", bold("Card 01"))
        compose.mainClock.advanceTimeBy(5_000)
        assertTrue("the post mode was not kept", unreadInCache(1))
        assertEquals(BlogUnreadStyle.BOLD.key, PreferenceManager.getDefaultSharedPreferences(app).getString(BlogUnreadStyle.KEY, null))

        // With no stored mode, a card shown for 2 s is read, and a read card is not bold.
        val area = measure()
        hideAbove(T, area)
        startReading(null)
        val shown = moveDown(T, height(T), area)
        compose.mainClock.advanceTimeBy(shown + 2_000 - now(), ignoreFrameDuration = true)
        assertTrue("the default mode is not While reading the feed", readWithinTwoFrames(T))
        compose.mainClock.autoAdvance = true
        assertTrue("a read card is bold", eventually { !bold(title(T)) })
    }

    // 17
    @Test
    fun screenshotsShowAnUnreadCardInEachStyleAReadCardAndTheDockBadge() {
        setMode(BlogReadMode.POST)
        unreadFeed()
        compose.runOnIdle { service.blogFeedCache.markRead(listOf(service.a.uuid), publisher, id(1)) }
        assertTrue("card 01 is not read", eventually { !unread(title(1)) })
        assertTrue(unread(title(2)))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_unread_dot.png")

        setStyle(BlogUnreadStyle.BOLD)
        assertTrue(eventually { bold(title(2)) })
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_unread_bold.png")
    }

    // Review 2c, 2C-1 (a): a page request sent before the follow was stored does not take its baseline.
    @Test
    fun aPageRequestedBeforeTheFollowWasStoredDoesNotTakeItsBaseline() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase()
        openBlogs()
        compose.onNodeWithText("Contacts").performClick()
        assertTrue("Contacts did not request the author's page", eventually { h.requests.any { it.publisher == publisher } })
        val early = h.requests.single { it.publisher == publisher }

        compose.runOnIdle { service.blogFeedCache.follow(service.a, publisher, true) }
        compose.waitForIdle()
        h.automaticReply = { _, response -> response.set(page(publisher, "new" to "New post", "old" to "Old post")) }
        early.response.set(page(publisher, "old" to "Old post"))

        assertTrue(
            "the reply to a request sent before the follow took the baseline",
            eventually { markers(db) == listOf("A:$publisher:new", "A:$publisher:old") },
        )
        settle()
        assertFalse(service.blogFeedCache.unread(service.a.uuid, publisher, "new"))
        assertEquals(emptyList<String>(), unreadRows(db))
        assertEquals(0, dockCount())
    }

    // Review 2c, 2C-1 (b): a confirmed denial takes no baseline.
    @Test
    fun aConfirmedDenialTakesNoBaseline() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.setException(IqErrorException(denied())) }
        openBlogs()
        assertTrue("Subscriptions did not request the author's page", eventually { h.requests.any { it.publisher == publisher } })
        settle()
        assertEquals("a denial took the baseline", listOf<Long?>(null), baselines(db))

        // Control: the first page read after the denial is the baseline.
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        h.deliver(service.a, published("old", "Old post"))
        assertTrue(eventually { shown("Old post") })
        settle()
        assertFalse(unread("Old post"))
        assertEquals(0, dockCount())
        assertEquals(listOf("A:$publisher:old"), markers(db))
    }

    // Review 2c, 2C-2: an incomplete reply drops the unread rows of the items it no longer lists, and keeps the unreadable ones.
    @Test
    fun anIncompleteReplyDropsTheUnreadRowsOfItemsItNoLongerLists() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response ->
            response.set(page(publisher, "third" to "Third", "between" to "Between", "older+entry" to "Post by blogger"))
        }
        refresh("Third")
        assertTrue("two new posts are not counted", eventually { dockCount() == 2 })

        // "between" is retracted; the reread lists "third" without readable text.
        h.automaticReply = { _, response -> response.set(withUnreadable(page(publisher, "older+entry" to "Post by blogger"), "third")) }
        h.deliver(service.a, "<items node='$MICROBLOG_NODE'><retract id='between'/></items>")
        assertTrue("an incomplete reply kept the retracted post's unread row", eventually { dockCount() == 1 })
        assertEquals(listOf("A:$publisher:third"), unreadRows(db))
        assertTrue(service.blogFeedCache.unread(service.a.uuid, publisher, "third"))
        assertFalse(service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
    }

    // Review 2c, 2C-3: a mark queued behind a follow write that fails writes no marker.
    @Test
    fun aMarkQueuedBehindAFailedFollowWriteWritesNothing() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase()
        val held = ArrayList<Runnable>()
        service.blogFeedCache.executor = Executor { held += it }
        compose.runOnIdle { service.blogFeedCache.follow(service.a, publisher, true) }
        assertTrue("the follow write was not queued", eventually { held.size == 1 })
        compose.runOnIdle { service.blogFeedCache.markRead(listOf(service.a.uuid), publisher, "older+entry") }
        assertEquals("the mark was not queued", 2, held.size)

        service.blogFeedCache.executor = Executor { it.run() }
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true
        held[0].run()
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
        compose.waitForIdle()
        held[1].run()
        settle()
        assertEquals("a mark for a follow that was never stored was written", emptyList<String>(), markers(db))
        assertEquals(emptyList<String>(), follows(db))
    }

    // Review 2c, 2C-3: one reader removed before a merged mark is written does not undo the other's.
    @Test
    fun aMergedMarkQueuedBehindAnAccountsDeletionStillMarksTheOtherAccount() {
        val db = h.connectReaderDatabase {
            follow(it, service.a.uuid, publisher)
            follow(it, service.b.uuid, publisher)
        }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        refresh("Between")
        assertTrue("the new post is not unread", eventually { unread("Between") })

        val held = ArrayList<Runnable>()
        service.blogFeedCache.executor = Executor { held += it }
        compose.runOnIdle { service.blogFeedCache.markRead(listOf(service.a.uuid, service.b.uuid), publisher, "between") }
        assertEquals("the mark was not queued", 1, held.size)
        // The account's rows go with it (foreign keys), as the account removal deletes it.
        db.execSQL("DELETE FROM accounts WHERE uuid = ?", arrayOf(service.b.uuid))
        service.blogFeedCache.executor = Executor { it.run() }
        held.single().run()
        settle()

        assertEquals("the deleted account rolled back the other's mark", listOf("A:$publisher:between", "A:$publisher:older+entry"), markers(db))
        assertFalse(service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
        assertEquals(emptyList<String>(), unreadRows(db))
    }

    // Review 2c, 2C-4: a held swipe that slides the Blogs page away stops the reading timers.
    @Test
    fun whileReadingAHeldSwipeAwayMarksNothing() {
        val area = readingFeed()
        hideAbove(T, area)
        startReading()
        val shown = moveDown(T, height(T), area)
        holdSwipe()
        compose.mainClock.advanceTimeBy(maxOf(0L, shown + 2_500 - now()), ignoreFrameDuration = true)
        assertTrue("card $T was read while a swipe held the Blogs page aside", unreadInCache(T))
        list().performTouchInput { up() }
    }

    @Test
    fun whileReadingASwipeCancelledBackRestartsTheTimerFromZero() {
        val area = readingFeed()
        hideAbove(T, area)
        startReading()
        val shown = moveDown(T, height(T), area)
        compose.mainClock.advanceTimeBy(shown + 1_500 - now(), ignoreFrameDuration = true)
        holdSwipe()
        compose.mainClock.advanceTimeBy(300, ignoreFrameDuration = true)
        assertTrue("card $T was read while a swipe held the Blogs page aside", unreadInCache(T))
        // Under a third of the way and slow: the page springs back within TAB_SWITCH_MS (at once under the test's motion scale).
        list().performTouchInput { up() }
        val back = now()
        compose.mainClock.advanceTimeBy(1_900, ignoreFrameDuration = true)
        assertTrue("the timer kept the time before the swipe", unreadInCache(T))
        compose.mainClock.advanceTimeBy(100L + TAB_SWITCH_MS, ignoreFrameDuration = true)
        assertTrue("card $T is not read 2000 ms after the page came back (${now() - back} ms)", readWithinTwoFrames(T))
    }

    // Review 2c, 2C-5: a reader picker whose post was removed does not keep the feed from marking.
    @Test
    fun aPickerWhosePostWasRemovedDoesNotBlockMarking() {
        h.connectReaderDatabase {
            follow(it, service.a.uuid, publisher)
            follow(it, service.b.uuid, publisher)
        }
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        h.automaticReply = { _, response -> response.set(cards(2)) }
        refresh("Card 01")
        assertTrue("the two new posts are not unread", eventually { unreadInCache(1) && unreadInCache(2) })

        compose.onNode(hasText(title(1)) and hasClickAction()).performClick()
        assertTrue("the feed does not ask for the reader", eventually { shown(service.a.jid.asBareJid().toString()) })
        setMode(BlogReadMode.FEED)
        h.automaticReply = { _, response -> response.set(page(publisher, id(2) to title(2), "old" to "Old post")) }
        for (account in listOf(service.a, service.b)) h.deliver(account, "<items node='$MICROBLOG_NODE'><retract id='${id(1)}'/></items>")
        assertTrue("the picked post was not removed", eventually { !shown(title(1)) })
        assertTrue("a picker with no reader left keeps the feed from marking", eventually { !unreadInCache(2) })
    }

    // Review 2c, 2C-6: the viewer marks its post once it shows it in a resumed activity.
    @Test
    fun theViewerMarksAPostOnlyWhileItShowsIt() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger")) }
        openBlogs()
        assertTrue(eventually { shown("Post by blogger") })
        settle()
        h.automaticReply = { _, response -> response.set(postPage(title = "Post by blogger").withSecondPost()) }
        refresh("Between")
        assertTrue("the new post is not unread", eventually { unread("Between") })

        h.automaticReply = null
        val viewer = openViewer(item = "between")
        assertTrue("the viewer did not request the item", eventually { h.requests.any { it.items.items.isNotEmpty() } })
        viewer.pause().stop()
        h.requests.single { it.items.items.isNotEmpty() }.response.set(page(publisher, "between" to "Between"))
        settle()
        assertTrue("the viewer marked a post it does not show", service.blogFeedCache.unread(service.a.uuid, publisher, "between"))
        assertEquals(listOf("A:$publisher:older+entry"), markers(db))

        viewer.restart().resume()
        assertTrue("the viewer did not mark the post it shows", eventually { !service.blogFeedCache.unread(service.a.uuid, publisher, "between") })
        assertEquals(listOf("A:$publisher:between", "A:$publisher:older+entry"), markers(db))
        // Once: another return to the viewer queues no second mark.
        val held = ArrayList<Runnable>()
        service.blogFeedCache.executor = Executor { held += it }
        viewer.pause().stop().restart().resume()
        compose.waitForIdle()
        service.blogFeedCache.executor = Executor { it.run() }
        assertEquals("the viewer marked the post again", 0, held.size)
    }

    // Review 2c, closing note: automatic marking works in the Contacts view too (decision 6).
    @Test
    fun contactsMarksAutomaticallyToo() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        compose.onNodeWithText("Contacts").performClick()
        h.automaticReply = { _, response -> response.set(cards(1)) }
        refresh("Card 01")
        assertTrue("Contacts does not show the followed author's new post as unread", eventually { unread(title(1)) })

        setMode(BlogReadMode.FEED)
        assertTrue("Contacts does not mark automatically", eventually { !unreadInCache(1) })
    }

    /** A section that a held swipe only shows beside the open one marks nothing; it does once the swipe has settled on it. */
    @Test
    fun aSectionMarksNothingWhileASwipeOnlyShowsIt() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        compose.onNodeWithText("Contacts").performClick()
        h.automaticReply = { _, response -> response.set(cards(1)) }
        refresh("Card 01")
        compose.onNodeWithText("My blog").performClick()
        settle()
        assertFalse("My blog shows the contact's post", shown(title(1)))
        setMode(BlogReadMode.FEED)
        settle()

        val root = compose.onAllNodes(SemanticsMatcher("root") { it.isRoot })[0]
        root.performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(width * 0.05f, 0f), delayMillis = 100) }
        }
        settle()
        assertTrue("the swipe does not show Contacts beside My blog", shown(title(1)))
        assertTrue("the post was read while the swipe only showed its section", unreadInCache(1))
        root.performTouchInput {
            repeat(8) { moveBy(Offset(width * 0.05f, 0f), delayMillis = 20) }
            up()
        }
        assertTrue("the post is not read once Contacts is open", eventually { !unreadInCache(1) })
        compose.onNodeWithText("Contacts").assertIsSelected()
    }

    /** A swipe that shows most of a section and is flung back opens nothing: that section marks nothing on the way. */
    @Test
    fun aSectionMarksNothingWhenTheSwipeToItIsFlungBack() {
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        compose.onNodeWithText("Contacts").performClick()
        h.automaticReply = { _, response -> response.set(cards(1)) }
        refresh("Card 01")
        compose.onNodeWithText("My blog").performClick()
        settle()
        setMode(BlogReadMode.FEED)
        settle()

        compose.onAllNodes(SemanticsMatcher("root") { it.isRoot })[0].performTouchInput {
            down(center.copy(x = width * 0.1f))
            repeat(14) { moveBy(Offset(width * 0.05f, 0f), delayMillis = 50) }
            repeat(3) { moveBy(Offset(-width * 0.03f, 0f), delayMillis = 8) }
            up()
        }
        settle()
        compose.onNodeWithText("My blog").assertIsSelected()
        assertTrue("the post was read by a swipe that went back", unreadInCache(1))
    }

    /** The visible part of the feed's list, between the top bar and the dock that float over it. */
    private data class Area(val top: Float, val bottom: Float)

    /** [unreadFeed] with card [T] still unread, and the visible area measured; card 05 at the top. */
    private fun readingFeed(): Area {
        unreadFeed()
        assertTrue("card $T is not unread before it was shown", unreadInCache(T))
        return measure()
    }

    /**
     * Measures the visible area from the list itself: the last item scrolled to ends at its bottom, and an item with
     * a screen of items below it starts at its top. Leaves card 05 at the top, cards 01 to 04 hidden.
     */
    private fun measure(): Area {
        list().performScrollToKey(key("old"))
        val bottom = bounds("Old post").bottom
        list().performScrollToKey(key("c05"))
        return Area(bounds(5).top, bottom)
    }

    /** Switches to [mode] (null: no stored value) after the cards are placed, and stops the test clock. */
    private fun startReading(mode: BlogReadMode? = BlogReadMode.READING) {
        if (mode == null) PreferenceManager.getDefaultSharedPreferences(app).edit().remove(BlogReadMode.KEY).commit() else setMode(mode)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    /** One follow under A with "Old post" read as its baseline, then twelve new unread cards; B is disabled. */
    private fun unreadFeed(): SQLiteDatabase {
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase { follow(it, service.a.uuid, publisher) }
        h.automaticReply = { _, response -> response.set(page(publisher, "old" to "Old post")) }
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        h.automaticReply = { _, response -> response.set(cards(12)) }
        refresh("Card 01")
        return db
    }

    /** Card [n] just above the visible area, under the top bar: the next card scrolled to the top. */
    private fun hideAbove(n: Int, area: Area) {
        list().performScrollToKey(key(id(n + 1)))
        assertEquals("card $n is not just above the visible area", area.top, bounds(n).bottom, 1f)
    }

    /** Moves the list content down by [pixels] in one frame; returns the time of the frame that laid card [n] out there. */
    private fun moveDown(n: Int, pixels: Float, area: Area): Long {
        val before = bounds(n).top
        list().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -pixels) }
        repeat(3) { if (bounds(n).top == before) compose.mainClock.advanceTimeByFrame() }
        assertEquals("the list did not move by $pixels", before + pixels, bounds(n).top, 1f)
        return now()
    }

    private fun visible(n: Int, area: Area): Float {
        val b = bounds(n)
        return (minOf(b.bottom, area.bottom) - maxOf(b.top, area.top)).coerceAtLeast(0f) / b.height
    }

    private fun readWithinTwoFrames(n: Int): Boolean {
        repeat(2) { if (unreadInCache(n)) compose.mainClock.advanceTimeByFrame() }
        return !unreadInCache(n)
    }

    private fun now() = compose.mainClock.currentTime

    private fun height(n: Int) = bounds(n).height

    private fun rootHeight() = compose.onAllNodes(SemanticsMatcher("root") { it.isRoot }).fetchSemanticsNodes().maxOf { it.boundsInRoot.height }

    private fun bounds(n: Int) = bounds(title(n))

    private fun bounds(title: String): Rect = compose.onNode(hasText(title) and hasClickAction()).fetchSemanticsNode().boundsInRoot

    private fun list() = compose.onNode(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.IndexForKey) and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText("Card ", substring = true)),
    )

    /** The feed's item key of [item] by [publisher], as `BlogsScreen` builds it. */
    private fun key(item: String) = "${publisher.toString().length}:$publisher$item"

    private fun id(n: Int) = "c%02d".format(n)

    private fun title(n: Int) = "Card %02d".format(n)

    private fun unreadInCache(n: Int) = service.blogFeedCache.unread(service.a.uuid, publisher, id(n))

    /** A page of "Card 01" (newest) to "Card <count>" and "Old post". */
    private fun cards(count: Int) = page(publisher, *((1..count).map { id(it) to title(it) } + ("old" to "Old post")).toTypedArray())

    /** A microblog page of [posts] (item ID to title), newest first, each with a one-line body. */
    private fun page(author: Jid, vararg posts: Pair<String, String>) = Iq(Iq.Type.RESULT).apply {
        from = author
        val items = addExtension(PubSub()).addExtension(PubSub.ItemsWrapper())
        items.setNode(MICROBLOG_NODE)
        posts.forEachIndexed { i, (id, title) ->
            items.addExtension(PubSub.Item()).apply {
                this.id = id
                val atom = "http://www.w3.org/2005/Atom"
                val entry = addChild("entry", atom)
                entry.addChild("title", atom).setContent(title)
                entry.addChild("content", atom).setContent("Body")
                // "Old post" stays the oldest, so it is the list's last card on every page.
                entry.addChild("published", atom).setContent(if (id == "old") "2026-12-01T00:00:00Z" else "2026-12-21T12:%02d:00Z".format(59 - i))
            }
        }
    }

    /** Whether the card titled [title] carries the "Unread" label. */
    private fun unread(title: String) =
        compose.onAllNodes(hasText(title) and hasClickAction() and hasContentDescription("Unread")).fetchSemanticsNodes().isNotEmpty()

    /** Whether the first line of the card titled [title] is set in bold. */
    private fun bold(title: String): Boolean {
        val results = ArrayList<TextLayoutResult>()
        compose.onNode(hasText(title), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val input = results.single().layoutInput
        val weights = listOfNotNull(input.style.fontWeight) + input.text.spanStyles.filter { it.start == 0 }.mapNotNull { it.item.fontWeight }
        return weights.any { it >= FontWeight.SemiBold }
    }

    /** The count on the dock's Blogs item; 0 when it shows none. */
    private fun dockCount(): Int {
        val item = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasText("Blogs") and hasClickAction()
        val texts = compose.onNode(item).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        return texts.filter { it != "Blogs" }.singleOrNull()?.toIntOrNull() ?: 0
    }

    private fun setMode(mode: BlogReadMode) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(BlogReadMode.KEY, mode.key).commit()
    }

    private fun setStyle(style: BlogUnreadStyle) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(BlogUnreadStyle.KEY, style.key).commit()
    }

    /** Clicks the feed's "Refresh posts" and waits for [expected]. */
    private fun refresh(expected: String) {
        compose.onNodeWithText("Refresh posts").performClick()
        assertTrue("the refresh did not show $expected", eventually { shown(expected) })
        settle()
    }

    /** Opens the card titled [title] from the feed, choosing [reader] when it asks, and the viewer the click starts. */
    private fun openFromFeed(title: String, reader: String? = null) {
        compose.onNode(hasText(title) and hasClickAction()).performClick()
        if (reader != null) {
            assertTrue("the feed does not ask for the reader", eventually { shown(reader) })
            compose.onNodeWithText(reader).performClick()
        }
        val intent = checkNotNull(shadowOf(controller.get()).nextStartedActivity) { "the card started no viewer" }
        launchViewer(intent)
        compose.waitForIdle()
    }

    private fun openBlogs(): ChatListFragment {
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        compose.runOnIdle { chats.openBlogs() }
        compose.onNodeWithText("Subscriptions").assertIsSelected()
        return chats
    }

    private fun selectAccount(chats: ChatListFragment, uuid: String?) {
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(chats, "selectAccount", ClassParameter.from(String::class.java, uuid))
        }
    }

    /** The post viewer for [item] by [author] under [reader], as a shared link opens it. */
    private fun openViewer(author: Jid = publisher, item: String = "older+entry", reader: String = service.a.uuid) = launchViewer(
        Intent(service.applicationContext, PostActivity::class.java)
            .putExtra("tatrak_post_publisher", author.toString())
            .putExtra("tatrak_post_item_id", item)
            .putExtra("tatrak_post_account_uuid", reader),
    )

    private fun launchViewer(intent: Intent): ActivityController<PostActivity> {
        // PostActivity resolves its pinned account through the real service lookup.
        ReflectionHelpers.setField(service, "accounts", ArrayList(service.accounts))
        val viewer = Robolectric.buildActivity(PostActivity::class.java, intent).create()
        viewer.get().xmppConnectionService = service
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

    /** Holds a slow sideways swipe from Blogs towards Profile, a tenth of the way: the finger stays down. */
    private fun holdSwipe() {
        list().performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(-width * 0.02f, 0f), delayMillis = 100) }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun selectTab(tab: MainTab) {
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(
                controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment), "selectTab", ClassParameter.from(MainTab::class.java, tab),
            )
        }
    }

    /** The count on the drawer's Blogs entry (a tab); 0 when it shows none. */
    /** [page] with one more item [id] that has no readable text, so the reply is incomplete. */
    private fun withUnreadable(page: Iq, id: String) = page.apply {
        getOnlyExtension(PubSub::class.java)!!.getOnlyExtension(PubSub.ItemsWrapper::class.java)!!
            .addExtension(PubSub.Item()).apply {
                this.id = id
                addChild("entry", "http://www.w3.org/2005/Atom")
            }
    }

    private fun follows(db: SQLiteDatabase): List<String> = db.rawQuery(
        "SELECT account_uuid, publisher, followed FROM tatrak_blog_follow ORDER BY account_uuid", null,
    ).use { c -> buildList { while (c.moveToNext()) add("${who(c.getString(0))}:${c.getString(1)}:${c.getInt(2)}") } }

    private fun follow(db: SQLiteDatabase, account: String, author: Jid) {
        db.execSQL("INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed) VALUES (?, ?, 1)", arrayOf<Any>(account, author.toString()))
    }

    /** The stored read markers, as `<A|B>:<publisher>:<item>`. */
    private fun markers(db: SQLiteDatabase) = rows(db, "tatrak_blog_read")

    /** The stored unread rows, as `<A|B>:<publisher>:<item>`; fails as an assertion while the table is missing. */
    private fun unreadRows(db: SQLiteDatabase): List<String> {
        val exists = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'tatrak_blog_unread'", null).use { it.moveToFirst() }
        assertTrue("there is no tatrak_blog_unread table", exists)
        return rows(db, "tatrak_blog_unread")
    }

    /** Each follow's `baseline_at`; fails as an assertion while the column is missing. */
    private fun baselines(db: SQLiteDatabase): List<Long?> {
        val columns = db.rawQuery("PRAGMA table_info(tatrak_blog_follow)", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }
        assertTrue("tatrak_blog_follow has no baseline_at", "baseline_at" in columns)
        return db.rawQuery("SELECT baseline_at FROM tatrak_blog_follow", null).use { c ->
            buildList { while (c.moveToNext()) add(if (c.isNull(0)) null else c.getLong(0)) }
        }
    }

    private fun rows(db: SQLiteDatabase, table: String): List<String> = db.rawQuery(
        "SELECT account_uuid, publisher, item_id FROM $table ORDER BY account_uuid, publisher, item_id", null,
    ).use { c -> buildList { while (c.moveToNext()) add("${who(c.getString(0))}:${c.getString(1)}:${c.getString(2)}") }.sorted() }

    private fun who(account: String) = when (account) {
        service.a.uuid -> "A"
        service.b.uuid -> "B"
        else -> account
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Lets writes and reads in flight finish before a check that something did not happen. */
    private fun settle() {
        val end = System.nanoTime() + QUIET * 1_000_000
        while (System.nanoTime() < end) {
            compose.waitForIdle()
            Thread.sleep(10)
        }
    }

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

        /** The card the timer tests watch: early in the list, so the next card can be scrolled to the top. */
        const val T = 3
    }
}
