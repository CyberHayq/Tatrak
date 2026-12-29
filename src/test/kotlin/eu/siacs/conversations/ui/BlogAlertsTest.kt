package eu.siacs.conversations.ui

import am.cyberhayq.chat.lock.PlannedAppLock
import am.cyberhayq.chat.lock.TestPin
import am.cyberhayq.chat.storage.JvmDurable
import java.time.Duration
import am.cyberhayq.chat.microblog.BlogAlerts
import am.cyberhayq.chat.microblog.TATRAK_BLOG
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.microblog.BlogReadMode
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.NotificationCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.BlockingManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.stanza.Iq
import java.util.concurrent.CopyOnWriteArrayList
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Notifications for new blog posts (slice 2d), plan tests 2 to 14. */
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
class BlogAlertsTest {
    @get:Rule val compose = createEmptyComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })
    @get:Rule val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val h = BlogFeedHarness(temp)
    private val service get() = h.service
    private val publisher = BLOG_PUBLISHER
    private val writer = Jid.of("writer@example.com")
    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val notifications get() = app.getSystemService(NotificationManager::class.java)
    private val viewers = ArrayList<ActivityController<PostActivity>>()

    /** Every notification the app hands to Android, which the tray alone does not show: one posted twice looks the same there. */
    @Implements(NotificationManager::class)
    class RecordedNotifications : ShadowNotificationManager() {
        @Implementation
        override fun notify(tag: String?, id: Int, notification: Notification) {
            calls += tag to notification
            super.notify(tag, id, notification)
        }

        companion object {
            val calls = CopyOnWriteArrayList<Pair<String?, Notification>>()
        }
    }

    /** Each author's posts (item ID to title) as the server holds them, newest first. */
    private val pages = HashMap<Jid, List<Pair<String, String>>>()

    @Before
    fun start() {
        RecordedNotifications.calls.clear()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        FloatingBars.set(app, true)
        AccountFilter.select(app, null)
        DockItems.set(app, listOf(MainTab.CHATS, MainTab.BLOGS, MainTab.PROFILE))
        setMode(BlogReadMode.POST)
        h.onIdle = { compose.runOnIdle(it) }
        h.start(app)
        host()
    }

    @After
    fun stop() {
        try {
            viewers.toList().forEach(::close)
            shadowOf(Looper.getMainLooper()).idle()
            if (::controller.isInitialized) controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
            h.stop()
        }
    }

    // 2
    @Test
    fun withTheGlobalSwitchOffANewPostOnlyRaisesTheCount() {
        // No stored value: the switch starts off.
        following(global = null)
        publish("new", "New post")
        assertUnread("new")
        assertNoAlerts("a post alerted with the global switch off")

        // Control: the same author alerts once the switch is on.
        setGlobal(true)
        publish("next", "Next post")
        assertAlerts("Next post")
        assertEquals(2, service.blogFeedCache.unreadCount(listOf(service.a.uuid)))
    }

    // 3
    @Test
    fun withTheGlobalSwitchOffOnlyTheAuthorSetToOnAlertsAndBothCount() {
        following(global = false, authors = listOf(publisher, writer))
        service.blogFeedCache.setAlerts(service.a, publisher, true)
        publish("w1", "Post by writer", writer)
        publish("p1", "Post by blogger")
        assertAlerts("Post by blogger")
        assertEquals("the notification is not titled with the author's name", "Blogger Name", title(alert("Post by blogger")))
        assertEquals(2, service.blogFeedCache.unreadCount(listOf(service.a.uuid)))
    }

    // 3
    @Test
    fun withTheGlobalSwitchOnOnlyTheAuthorSetToOffIsSilentAndBothCount() {
        following(authors = listOf(publisher, writer))
        service.blogFeedCache.setAlerts(service.a, writer, false)
        publish("w1", "Post by writer", writer)
        publish("p1", "Post by blogger")
        assertAlerts("Post by blogger")
        assertEquals(2, service.blogFeedCache.unreadCount(listOf(service.a.uuid)))
    }

    // 3
    @Test
    fun useGlobalSettingClearsTheChoice() {
        val db = following(global = false)
        service.blogFeedCache.setAlerts(service.a, publisher, true)
        publish("one", "Post one")
        assertAlerts("Post one")
        dismissAll()

        service.blogFeedCache.setAlerts(service.a, publisher, null)
        settle()
        assertEquals(listOf<Int?>(null), choices(db))
        publish("two", "Post two")
        assertUnread("two")
        assertNoAlerts("the cleared choice still alerts with the global switch off")

        service.blogFeedCache.setAlerts(service.a, publisher, false)
        service.blogFeedCache.setAlerts(service.a, publisher, null)
        setGlobal(true)
        publish("three", "Post three")
        assertAlerts("Post three")
    }

    // 3: the choice is stored, and an unfollow keeps it.
    @Test
    fun theChoiceSurvivesARestartAndAnUnfollow() {
        val db = following(global = false)
        service.blogFeedCache.setAlerts(service.a, publisher, true)
        settle()
        assertEquals("the choice is not stored", listOf<Int?>(1), choices(db))
        restart()
        publish("one", "Post one")
        assertAlerts("Post one")
        dismissAll()

        service.blogFeedCache.follow(service.a, publisher, false)
        settle()
        assertEquals("the unfollow kept what it had seen", emptyList<String>(), seen())
        service.blogFeedCache.follow(service.a, publisher, true)
        settle()
        publish("two", "Post two")
        assertAlerts("Post two")
    }

    // 4
    @Test
    fun theSamePageReadTwiceAlertsOnce() = alertsOnce {
        // On connect the account rereads the authors it has no presence subscription to.
        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
    }

    // 4
    @Test
    fun theServersReplayOfThePostAlertsOnce() = alertsOnce {
        announce(service.a, publisher, "new", "New post")
    }

    // 4
    @Test
    fun aRefreshRacingAnEventAlertsOnce() {
        following()
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        h.automaticReply = { _, _ -> }
        val first = h.requests.size
        compose.onNodeWithText("Refresh posts").performClick()
        assertTrue("the refresh sent no request", eventually { h.requests.size == first + 1 })
        // Alerts are for a reader who is not on the Blogs page.
        selectTab(MainTab.CHATS)
        settle()
        pages[publisher] = listOf("new" to "New post", "old" to "Old post")
        announce(service.a, publisher, "new", "New post")
        settle()
        h.requests[first].response.set(page(pages.getValue(publisher)))
        assertAlerts("New post")
        dismissAll()

        assertTrue("the event did not read the page again", eventually { h.requests.size == first + 2 })
        h.requests[first + 1].response.set(page(pages.getValue(publisher)))
        assertNoAlerts("the event's read alerted for a post the refresh had found")
        serve()
        publish("next", "Next post")
        assertAlerts("Next post")
    }

    // 4
    @Test
    fun aRestartOnTheSameStorageAlertsOnce() = alertsOnce {
        restart()
        assertEquals("what alerted is not stored", listOf("A:$publisher:new", "A:$publisher:old"), seen())
        announce(service.a, publisher, "new", "New post")
    }

    // 4
    @Test
    fun anEditAlertsOnce() = alertsOnce {
        pages[publisher] = listOf("new" to "Edited post", "old" to "Old post")
        announce(service.a, publisher, "new", "Edited post")
    }

    // 4
    @Test
    fun aPostThatLeavesTheNewestTwentyAndReturnsAlertsOnce() {
        val db = following()
        publish("new", "New post")
        assertUnread("new")
        assertAlerts("New post")
        val before = pages.getValue(publisher)
        val newer = (1..20).map { "n$it" to "Newer $it" }
        pages[publisher] = newer + before
        announce(service.a, publisher, "n1", "Newer 1")
        assertTrue("the post off the full page did not stay unread", eventually { isUnread("new") && isUnread("n1") })
        settle()
        assertAlerts("New post", *newer.map { it.second }.toTypedArray())
        dismissAll()
        // The author retracts the newer ones.
        pages[publisher] = before
        retract("n1")
        assertTrue("the returned page was not stored", eventually { !isUnread("n1") && storedItems(db, service.a.uuid).sorted() == listOf("new", "old") })
        assertNoAlerts("the post alerted again")
        assertUnread("new")
        publish("next", "Next post")
        assertAlerts("Next post")
    }

    // 4
    @Test
    fun anUnblockAlertsOnce() = alertsOnce {
        block(publisher)
        settle()
        // An unblock is effective once the process has restarted without the block.
        restart()
        announce(service.a, publisher, "new", "New post")
        assertUnread("new")
    }

    // 5
    @Test
    fun theFirstReadAfterAFollowRaisesNothing() {
        setGlobal(true)
        service.b.setOption(Account.OPTION_DISABLED, true)
        val db = h.connectReaderDatabase()
        pages[publisher] = listOf("second" to "Second post", "old" to "Old post")
        serve()
        service.blogFeedCache.follow(service.a, publisher, true)
        assertTrue("the follow did not read the page", eventually { rows(db, "tatrak_blog_read").size == 2 })
        assertNoAlerts("the first read after a follow alerted")

        publish("new", "New post")
        assertAlerts("New post")
    }

    // 5
    @Test
    fun theFirstReadOfAnUpgradedFollowRaisesNothing() {
        // A follow stored without a baseline, as schema 71 left the ones it upgraded.
        following()
        assertNoAlerts("the first read of an upgraded follow alerted")
        publish("new", "New post")
        assertAlerts("New post")
    }

    // 5: a schema 71 follow with a baseline and an unread post.
    @Test
    fun anUpgradedFollowsUnreadPostStaysSilentAndALaterOneAlerts() {
        setGlobal(true)
        service.b.setOption(Account.OPTION_DISABLED, true)
        val encrypted = Shadow.newInstanceOf(EncryptedDatabase::class.java)
        val backend = DatabaseBackend.isolated(app, "unused", ByteArray(0))
        val db = h.connectReaderDatabase { db ->
            for (table in listOf("follow", "post", "read", "unread", "seen", "draft")) db.execSQL("DROP TABLE tatrak_blog_$table")
            backend.onUpgrade(encrypted, 68, 71)
            follow(db, service.a.uuid, publisher)
            db.execSQL("UPDATE tatrak_blog_follow SET baseline_at = 1000")
            val row = arrayOf<Any>(service.a.uuid, publisher.toString())
            db.execSQL("INSERT INTO tatrak_blog_read (account_uuid, publisher, item_id, read_at) VALUES (?, ?, 'old', 1000)", row)
            db.execSQL("INSERT INTO tatrak_blog_unread (account_uuid, publisher, item_id) VALUES (?, ?, 'waiting')", row)
            backend.onUpgrade(encrypted, 71, 72)
            // The current code reads the current schema.
            backend.onUpgrade(encrypted, 72, 74)
        }
        pages[publisher] = listOf("waiting" to "Waiting post", "old" to "Old post")
        serve()
        publish("new", "New post")
        assertUnread("new")
        assertAlerts("New post")
        assertUnread("waiting")
        assertEquals(listOf("A:$publisher:new", "A:$publisher:waiting"), rows(db, "tatrak_blog_unread"))
        assertNotified("new", null)
    }

    // 5: X is first unread when a retraction brings it back, although a reply from before the follow listed it.
    @Test
    fun aReplySentBeforeTheFollowUsesUpNoAlert() {
        setGlobal(true)
        service.b.setOption(Account.OPTION_DISABLED, true)
        h.connectReaderDatabase()
        openBlogs()
        val early = held { compose.onNodeWithText("Contacts").performClick() }
        // Alerts are for a reader who is not on the Blogs page.
        selectTab(MainTab.CHATS)
        service.blogFeedCache.follow(service.a, publisher, true)
        settle()
        val before = h.requests.size
        early.response.set(page(listOf("x" to "Post X")))
        assertTrue("the follow did not read the page", eventually { h.requests.size == before + 1 })
        settle()
        assertEquals("the reply sent before the follow was observed", emptyList<String>(), seen())

        // The baseline: twenty newer posts have pushed X off the page.
        pages[publisher] = (1..20).map { "n$it" to "Newer $it" } + ("x" to "Post X")
        serve()
        h.requests[before].response.set(page(pages.getValue(publisher).take(20)))
        assertTrue("the follow took no baseline", eventually { rows(checkNotNull(h.readerDatabase), "tatrak_blog_read").size == 20 })
        assertNoAlerts("the baseline alerted")

        pages[publisher] = pages.getValue(publisher).drop(1)
        retract("n1")
        assertUnread("x")
        assertAlerts("Post X")
        assertNotified("x", null)
    }

    // 5
    @Test
    fun postsFoundWhileTheGlobalSwitchWasOffStaySilentAfterItIsTurnedOn() {
        following(global = false)
        publish("missed", "Missed post")
        assertUnread("missed")
        setGlobal(true)
        announce(service.a, publisher, "missed", "Missed post")
        assertNoAlerts("a post found while alerts were off alerted later")
        restart()
        announce(service.a, publisher, "missed", "Missed post")
        assertNoAlerts("a post found while alerts were off alerted after a restart")

        publish("new", "New post")
        assertAlerts("New post")
    }

    // 5
    @Test
    fun postsFoundWhileTheAuthorWasOffStaySilentAfterItIsTurnedOn() {
        following()
        service.blogFeedCache.setAlerts(service.a, publisher, false)
        publish("missed", "Missed post")
        assertUnread("missed")
        service.blogFeedCache.setAlerts(service.a, publisher, true)
        announce(service.a, publisher, "missed", "Missed post")
        settle()
        publish("new", "New post")
        assertAlerts("New post")
    }

    // 6: Bob's account finds the post first, so the order of the accounts cannot pass for the order of the reads.
    @Test
    fun twoAccountsFollowingOneAuthorRaiseOneNotificationThatOpensUnderTheFirst() {
        following(readers = listOf(service.a, service.b))
        publish("new", "New post", readers = listOf(service.b))
        assertTrue(eventually { isUnread("new", service.b) })
        announce(service.a, publisher, "new", "New post")
        assertUnread("new")
        settle()
        assertAlerts("New post")
        assertEquals(Triple("$publisher", "new", service.b.uuid), target(alert("New post")))
        dismissAll()

        listOf(service.a, service.b).forEach { announce(it, publisher, "new", "New post") }
        assertNoAlerts("the second account alerted for the same post")
    }

    // 6: what alerted under one account is stored for the others.
    @Test
    fun aSecondAccountThatFindsThePostAfterARestartDoesNotAlert() {
        following(readers = listOf(service.a, service.b))
        publish("new", "New post")
        assertUnread("new")
        assertAlerts("New post")
        dismissAll()
        restart()
        assertFalse("the other account read the post too early", isUnread("new", service.b))

        announce(service.b, publisher, "new", "New post")
        assertTrue(eventually { isUnread("new", service.b) })
        assertNoAlerts("the second account alerted for the same post after a restart")
        publish("next", "Next post", readers = listOf(service.b))
        assertAlerts("Next post")
        assertEquals(service.b.uuid, target(alert("Next post"))?.third)
    }

    // 6
    @Test
    fun oneAccountWithTheAuthorSetToOnIsEnough() {
        following(global = false, readers = listOf(service.a, service.b))
        service.blogFeedCache.setAlerts(service.b, publisher, true)
        publish("new", "New post", readers = listOf(service.b))
        assertTrue(eventually { isUnread("new", service.b) })
        announce(service.a, publisher, "new", "New post")
        assertUnread("new")
        settle()
        assertAlerts("New post")
        assertEquals(service.b.uuid, target(alert("New post"))?.third)
    }

    // 6, decision 6
    @Test
    fun aSilentReadOfAnotherAccountDoesNotUseUpTheAlert() {
        following(global = false, readers = listOf(service.a, service.b))
        service.blogFeedCache.setAlerts(service.b, publisher, true)
        publish("new", "New post", readers = listOf(service.a))
        assertUnread("new")
        assertNoAlerts("the account with alerts off alerted")
        assertFalse("the other account read the post too early", isUnread("new", service.b))

        announce(service.b, publisher, "new", "New post")
        assertTrue(eventually { isUnread("new", service.b) })
        assertAlerts("New post")
        assertEquals(Triple("$publisher", "new", service.b.uuid), target(alert("New post")))
        dismissAll()

        listOf(service.a, service.b).forEach { announce(it, publisher, "new", "New post") }
        assertNoAlerts("the post alerted again")
    }

    // 7, decision 8
    @Test
    fun anOwnPostAlertsOnlyTheOtherAccountThatFollowsIt() {
        val own = service.a.jid.asBareJid()
        following(readers = listOf(service.a, service.b), authors = listOf(own))
        val requests = h.requests.size
        publish("mine", "My own post", own)
        assertTrue("the own page was not read", eventually { h.requests.size > requests })
        assertNoAlerts("an own post alerted under the account that wrote it")

        announce(service.b, own, "mine", "My own post")
        assertTrue(eventually { service.blogFeedCache.unread(service.b.uuid, own, "mine") })
        assertAlerts("My own post")
        assertEquals(Triple("$own", "mine", service.b.uuid), target(alert("My own post")))
    }

    // 7
    @Test
    fun aBlockedAuthorRaisesNothing() {
        following(authors = listOf(publisher, writer))
        // Blocked while the read that finds the post runs.
        val held = held { publish("p1", "Post by blogger") }
        block(publisher)
        held.response.set(page(pages.getValue(publisher)))
        assertNoAlerts("a blocked author's post alerted")
        serve()
        publish("p2", "Another post by blogger")
        assertNoAlerts("a blocked author's later post alerted")

        publish("w1", "Post by writer", writer)
        assertAlerts("Post by writer")
    }

    // 7
    @Test
    fun aDisabledAccountRaisesNothing() {
        following(readers = listOf(service.a, service.b), authors = listOf(publisher, writer))
        // Disabled while the read that finds the post runs.
        val held = held { publish("p1", "Post by blogger") }
        service.a.setOption(Account.OPTION_DISABLED, true)
        held.response.set(page(pages.getValue(publisher)))
        assertNoAlerts("a disabled account's post alerted")
        serve()

        publish("w1", "Post by writer", writer, readers = listOf(service.b))
        assertAlerts("Post by writer")
        assertEquals(service.b.uuid, target(alert("Post by writer"))?.third)
    }

    // 8
    @Test
    fun threeNewPostsInOneReadRaiseThreeNotificationsInOneGroupThatSoundsOnce() {
        following()
        pages[publisher] = listOf("n3" to "Post three", "n2" to "Post two", "n1" to "Post one") + pages.getValue(publisher)
        announce(service.a, publisher, "n3", "Post three")
        assertAlerts("Post one", "Post three", "Post two")
        val summary = posted().filter(NotificationCompat::isGroupSummary)
        assertEquals("summaries", 1, summary.size)
        assertNotNull("the summary has no group", summary.single().group)
        assertEquals("the posts are not in the summary's group", setOf(summary.single().group), alerts().map { it.group }.toSet())
        assertEquals("notifications that sound", 1, posted().count(::sounds))
        assertNotified("n1", "n2", "n3", null)
        val channel = notifications.getNotificationChannel(BlogAlerts.CHANNEL)
        assertEquals("chats", channel?.group)
        assertEquals(app.getString(R.string.tatrak_blog_alerts_channel), channel?.name)
    }

    // 8: the text is the title or the first line.
    @Test
    fun aPostWithoutATitleShowsItsFirstLine() {
        following()
        h.automaticReply = { _, response -> response.set(postPage(title = null, body = "First line\nSecond line", id = "new")) }
        announce(service.a, publisher, "new", "New post")
        assertAlerts("First line")
    }

    // Rich posts plan, test 38: the extension makes the text Markdown (rich-plan Decision 4); the notification shows what a reader sees.
    @Test
    fun aFormattedPostWithoutATitleShowsItsVisibleFirstLine() {
        following()
        h.automaticReply = { _, response ->
            response.set(
                postPage(title = null, body = "**Bold** first line\n\nSecond paragraph", id = "new").apply {
                    getOnlyExtension(PubSub::class.java)!!.getOnlyExtension(PubSub.ItemsWrapper::class.java)!!.children.single().children.single()
                        .addChild("blog", TATRAK_BLOG).setAttribute("format", "post")
                },
            )
        }
        announce(service.a, publisher, "new", "New post")
        assertAlerts("Bold first line")
    }

    // 9
    @Test
    fun readingInTheFeedWhileScrollingCancels() = cancels {
        setMode(BlogReadMode.FEED)
        openBlogs()
    }

    // 9
    @Test
    fun readingInTheFeedAfterTwoSecondsCancels() = cancels {
        setMode(BlogReadMode.READING)
        openBlogs()
        assertTrue("the feed did not mark the post read", eventually { compose.mainClock.advanceTimeBy(100); !isUnread("new") })
    }

    // 9
    @Test
    fun openingThePostFromTheFeedCancels() = cancels {
        openBlogs()
        assertTrue(eventually { shown("New post") })
        settle()
        // Only seeing the card does not read the post in this mode.
        assertAlerts("New post")
        compose.onNode(hasText("New post") and hasClickAction()).performClick()
        launchViewer(checkNotNull(shadowOf(controller.get()).nextStartedActivity) { "the card started no viewer" })
    }

    // 9
    @Test
    fun openingThePostInTheViewerCancels() = cancels { openViewer("new") }

    // 9
    @Test
    fun aRetractionCancels() = cancels {
        pages[publisher] = listOf("old" to "Old post")
        retract("new")
    }

    // 9
    @Test
    fun aDenialOfThePageCancels() = cancels {
        h.automaticReply = { _, response -> response.setException(IqErrorException(denied())) }
        announce(service.a, publisher, "new", "New post")
    }

    // 9
    @Test
    fun aDenialOfThePostInTheViewerCancels() = cancels {
        h.automaticReply = { _, response -> response.setException(IqErrorException(denied())) }
        openViewer("new")
    }

    // 9
    @Test
    fun anUnfollowCancels() = cancels { service.blogFeedCache.follow(service.a, publisher, false) }

    // 9
    @Test
    fun aBlockCancels() = cancels { block(publisher) }

    // 9
    @Test
    fun turningTheAuthorOffCancelsOnlyThatAuthor() {
        following(authors = listOf(publisher, writer))
        publish("new", "New post")
        publish("w1", "Post by writer", writer)
        assertAlerts("New post", "Post by writer")
        service.blogFeedCache.setAlerts(service.a, publisher, false)
        assertAlerts("Post by writer")
    }

    // 9
    @Test
    fun turningTheGlobalSwitchOffCancelsAllButTheAuthorsSetToOn() {
        following(authors = listOf(publisher, writer))
        service.blogFeedCache.setAlerts(service.a, writer, true)
        publish("new", "New post")
        publish("w1", "Post by writer", writer)
        assertAlerts("New post", "Post by writer")
        setGlobal(false)
        assertAlerts("Post by writer")
    }

    // 9
    @Test
    fun aNotificationStaysWhileAnotherAccountHasThePostUnread() {
        handsOver { service.blogFeedCache.markRead(listOf(service.a.uuid), publisher, "new") }
        service.blogFeedCache.markRead(listOf(service.b.uuid), publisher, "new")
        assertCancelled()
    }

    // 9
    @Test
    fun aDenialOfTheAccountThatAlertedLeavesTheNotificationToTheOther() {
        handsOver {
            h.automaticReply = { _, response -> response.setException(IqErrorException(denied())) }
            announce(service.a, publisher, "new", "New post")
        }
        announce(service.b, publisher, "new", "New post")
        assertCancelled()
    }

    // 9: an unfollow also deletes the stored mark of the account that alerted.
    @Test
    fun anUnfollowOfTheAccountThatAlertedLeavesTheNotificationToTheOther() {
        handsOver { service.blogFeedCache.follow(service.a, publisher, false) }
        service.blogFeedCache.follow(service.b, publisher, false)
        assertCancelled()
    }

    // 9: the text one account may read is not shown for the other, whose own copy is gone.
    @Test
    fun aNotificationLeftToAnAccountWithoutAStoredCopyShowsNoPostText() {
        handsOver(app.getString(R.string.tatrak_blog_alerts_hidden)) {
            checkNotNull(h.readerDatabase).execSQL("DELETE FROM tatrak_blog_post WHERE account_uuid = ?", arrayOf(service.b.uuid))
            service.blogFeedCache.markRead(listOf(service.a.uuid), publisher, "new")
        }
    }

    // 10
    @Test
    fun aPostRaisesNothingWhileTheBlogsPageIsResumed() {
        following()
        openBlogs()
        assertTrue(eventually { shown("Old post") })
        settle()
        publish("seen", "Seen post")
        assertTrue("the feed does not show the new post", eventually { shown("Seen post") })
        assertUnread("seen")
        assertNoAlerts("a post alerted while the Blogs page was on screen")

        controller.pause()
        publish("paused", "Post while paused")
        assertAlerts("Post while paused")
        dismissAll()

        controller.resume()
        selectTab(MainTab.CHATS)
        settle()
        publish("chats", "Post while on Chats")
        assertAlerts("Post while on Chats")
    }

    // 11
    @Test
    fun withoutThePermissionNothingIsShownAndGrantingItLaterShowsNothingOld() {
        following()
        // The manager stays enabled: it would show what the app posts.
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        publish("missed", "Missed post")
        assertUnread("missed")
        assertNoAlerts("a post was notified without the permission")
        assertNotified()

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        announce(service.a, publisher, "missed", "Missed post")
        assertNoAlerts("granting the permission showed an old post")

        publish("new", "New post")
        assertAlerts("New post")
    }

    // 12
    @Test
    fun hiddenNotificationTextShowsNoPostText() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(AppSettings.HIDE_NOTIFICATION_TEXT, true).commit()
        following()
        publish("n1", "Secret title")
        publish("n2", "Secret second title")
        val hidden = app.getString(R.string.tatrak_blog_alerts_hidden)
        assertAlerts(hidden, hidden)
        for (notification in posted().flatMap { listOfNotNull(it, it.publicVersion) }) {
            val texts = notification.extras.keySet().map { key ->
                @Suppress("DEPRECATION") val value = notification.extras.get(key)
                if (value is Array<*>) value.joinToString() else value.toString()
            } + "${notification.tickerText}"
            assertEquals("the notification holds post text", emptyList<String>(), texts.filter { "Secret" in it || "Body" in it })
        }
    }

    /** Step 2 of the app lock plan: the shown posts lose their text with the lock and get it back, without a sound. */
    @Test
    fun lockingHidesTheShownPostsAndUnlockingBringsThemBack() {
        val hidden = app.getString(R.string.tatrak_blog_alerts_hidden)
        following()
        JvmDurable.install()
        try {
            TestPin.locked(app)
            PlannedAppLock.serviceStarted(service)
            TestPin.unlock()
            publish("n1", "Post one")
            publish("n2", "Post two")
            assertAlerts("Post one", "Post two")
            val summaries = RecordedNotifications.calls.count { it.first == null }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))
            assertAlerts(hidden, hidden)
            TestPin.unlock()
            assertAlerts("Post one", "Post two")
            assertEquals("only the summary sounds", summaries, RecordedNotifications.calls.count { it.first == null })
        } finally {
            TestPin.remove(app)
            JvmDurable.uninstall()
        }
    }

    // 13
    @Test
    fun theOpenActionOpensThatPostUnderThatAccountAndMarksItRead() {
        following()
        publish("n1", "Post one")
        publish("n2", "Post two")
        assertAlerts("Post one", "Post two")
        // Both: pending intents that differ only in their extras would open the same post.
        assertEquals(Triple("$publisher", "n1", service.a.uuid), target(alert("Post one")))
        assertEquals(Triple("$publisher", "n2", service.a.uuid), target(alert("Post two")))

        launchViewer(shadowOf(alert("Post one")!!.contentIntent).savedIntent)
        assertTrue("the opened post is not shown", eventually { shown("Post one") })
        assertTrue("the opened post is not marked read", eventually { !isUnread("n1") })
        assertAlerts("Post two")
        assertUnread("n2")
    }

    // 14, without its screenshots
    @Test
    fun theViewersBellSetsTheAuthorsChoice() {
        following(global = false)
        val labels = listOf(R.string.tatrak_blog_alerts_on, R.string.tatrak_blog_alerts_off, R.string.tatrak_blog_alerts_global).map(app::getString)
        // The chosen label, the global switch, and whether the next post alerts.
        for ((i, case) in listOf(Triple(labels[0], false, true), Triple(labels[1], true, false), Triple(labels[2], true, true)).withIndex()) {
            val (label, global, alerts) = case
            setGlobal(global)
            val viewer = openViewer("old")
            assertTrue("the viewer does not show Unfollow", eventually { shown("Unfollow") })
            assertTrue("the viewer has no notifications button beside Unfollow", eventually { bells() == 1 })
            compose.onNode(bell).performClick()
            assertTrue("the button's menu does not offer $labels", eventually { labels.all { compose.onAllNodes(hasText(it) and hasClickAction()).fetchSemanticsNodes().size == 1 } })
            compose.onNode(hasText(label) and hasClickAction()).performClick()
            settle()
            close(viewer)
            publish("p$i", "Post $i")
            assertUnread("p$i")
            if (alerts) assertAlerts("Post $i") else assertNoAlerts("the author set to $label alerted")
            dismissAll()
        }
    }

    // 14, decision 9
    @Test
    fun theViewersBellAppearsOnceTheAuthorIsFollowed() {
        following(authors = listOf(writer))
        pages[publisher] = listOf("old" to "Old post")
        openViewer("old")
        assertTrue("the viewer does not show Follow", eventually { shown("Follow") })
        assertEquals("the notifications button for an author not followed", 0, bells())
        compose.onNodeWithText("Follow").performClick()
        assertTrue("the viewer does not show Unfollow", eventually { shown("Unfollow") })
        assertTrue("the viewer has no notifications button after Follow", eventually { bells() == 1 })
    }

    /** "New post" alerts; after [again], which makes the app find it once more, it does not, while a later post does. */
    private fun alertsOnce(again: () -> Unit) {
        following()
        publish("new", "New post")
        assertUnread("new")
        assertAlerts("New post")
        assertNotified("new", null)
        dismissAll()
        val requests = h.requests.size
        again()
        assertTrue("the page was not read again", eventually { h.requests.size > requests })
        assertNoAlerts("the post alerted again")
        assertUnread("new")
        publish("next", "Next post")
        assertAlerts("Next post")
    }

    /**
     * Alice's account alerts for a post Bob's also has unread; once [lose] takes it from hers, the same
     * notification is Bob's in silence: his name for the author, his copy's title ([text]), his account to open it.
     */
    private fun handsOver(text: String = "Post as Bob reads it", lose: () -> Unit) {
        following(readers = listOf(service.a, service.b))
        service.b.roster.getContact(publisher).setServerName("Bob's Blogger")
        publish("new", "New post")
        assertUnread("new")
        pages[publisher] = listOf("new" to "Post as Bob reads it", "old" to "Old post")
        announce(service.b, publisher, "new", "Post as Bob reads it")
        assertTrue(eventually { isUnread("new", service.b) })
        settle()
        assertAlerts("New post")
        assertEquals(service.a.uuid, target(alert("New post"))?.third)
        lose()
        assertTrue("the post is still unread", eventually { !isUnread("new") })
        settle()
        assertEquals("the reader the notification opens under", Triple("$publisher", "new", service.b.uuid), target(alerts().single()))
        assertAlerts(text)
        assertEquals("Bob's Blogger", title(alerts().single()))
        assertFalse("the notification sounds again", sounds(RecordedNotifications.calls.last().second))
        assertNotified("new", null, "new")
        assertTrue("the post is no longer unread for the other account", isUnread("new", service.b))
    }

    /** "New post" alerts, and [action] removes its notification. */
    private fun cancels(action: () -> Unit) {
        following()
        publish("new", "New post")
        assertUnread("new")
        assertAlerts("New post")
        action()
        assertTrue("the post is still unread", eventually { !isUnread("new") || isBlocked(publisher) })
        assertCancelled()
    }

    /** [readers] follow [authors], whose pages were read once with only "Old post"; the other account is disabled. */
    /** Notifications left by a build with blogs on: gone once online, and a block does not post them again. */
    @Test
    fun withBlogsOffComingOnlineRemovesTheAlerts() = leftAlert { service.blogFeedCache.online(service.a) }

    @Test
    fun withBlogsOffABlockRemovesTheAlerts() = leftAlert { block(writer) }

    private fun leftAlert(action: () -> Unit) {
        following(authors = listOf(publisher, writer))
        publish("new", "New post")
        assertAlerts("New post")
        RecordedNotifications.calls.clear()
        withoutBlogs {
            action()
            assertCancelled()
            assertNotified()
        }
    }

    private fun following(
        global: Boolean? = true,
        readers: List<ReviewFlowsTest.TestAccount> = listOf(service.a),
        authors: List<Jid> = listOf(publisher),
    ): SQLiteDatabase {
        if (global != null) setGlobal(global)
        if (service.b !in readers) service.b.setOption(Account.OPTION_DISABLED, true)
        for (reader in readers) for (author in authors) {
            reader.roster.getContact(author).setOption(Contact.Options.IN_ROSTER)
            reader.roster.getContact(author).setServerName(if (author == publisher) "Blogger Name" else "Writer Name")
        }
        val db = h.connectReaderDatabase { db -> for (reader in readers) for (author in authors) follow(db, reader.uuid, author) }
        serve()
        for (author in authors) {
            pages[author] = listOf("old" to "Old post")
            readers.forEach { announce(it, author, "old", "Old post") }
        }
        val own = readers.sumOf { reader -> authors.count { it == reader.jid.asBareJid() } }
        assertTrue("the first reads took no baseline", eventually { rows(db, "tatrak_blog_read").size == readers.size * authors.size - own })
        settle()
        return db
    }

    /** Answers every request from [pages]: the newest 20 posts, or the one the viewer asks for. */
    private fun serve() {
        h.automaticReply = { author, response ->
            val wanted = h.requests.last().items.items.map { it.id }
            val posts = pages[author].orEmpty()
            response.set(page(if (wanted.isEmpty()) posts.take(20) else posts.filter { it.first in wanted }, author))
        }
    }

    /** [author] publishes a post and the server tells [readers]. */
    private fun publish(id: String, title: String, author: Jid = publisher, readers: List<ReviewFlowsTest.TestAccount> = listOf(service.a)) {
        pages[author] = listOf(id to title) + pages.getValue(author)
        readers.forEach { announce(it, author, id, title) }
    }

    private fun announce(reader: ReviewFlowsTest.TestAccount, author: Jid, id: String, title: String) = h.deliver(reader, published(id, title), author)

    private fun retract(id: String) = h.deliver(service.a, "<items node='$MICROBLOG_NODE'><retract id='$id'/></items>")

    /** The request [action] causes, left unanswered. */
    private fun held(action: () -> Unit): BlogFeedHarness.FeedRequest {
        h.automaticReply = { _, _ -> }
        val before = h.requests.size
        action()
        assertTrue("no page was requested", eventually { h.requests.size == before + 1 })
        return h.requests[before]
    }

    /** The block as the server confirms it and `XmppConnectionService` passes it on. */
    private fun block(author: Jid) {
        blocklist().add(author)
        service.blogFeedCache.blocked(service.a.uuid, author)
    }

    private fun isBlocked(author: Jid) = author in blocklist()

    private fun blocklist() =
        ReflectionHelpers.getField<MutableSet<Jid>>(service.a.xmppConnection.getManager(BlockingManager::class.java), "blocklist")

    /** A new process on the same storage, its accounts back online. */
    private fun restart() {
        settle()
        val disabled = service.b.isOptionSet(Account.OPTION_DISABLED)
        val restarted = h.restartOfflineReaderService(checkNotNull(h.readerDatabase))
        restarted.b.setOption(Account.OPTION_DISABLED, disabled)
        controller.close()
        h.service = restarted
        for (account in listOf(restarted.a, restarted.b)) {
            h.recordPageRequests(account, restarted)
            account.online = true
        }
        host()
        compose.runOnIdle { ReflectionHelpers.callInstanceMethod<Unit>(controller.get(), "onBackendConnected") }
        settle()
    }

    private fun host() {
        ReviewFlowsTest.Host.service = service
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().supportFragmentManager.executePendingTransactions()
    }

    /** Everything the blog channel shows, the summary included. */
    private fun posted(): List<Notification> =
        notifications.activeNotifications.map { it.notification }.filter { it.channelId == BlogAlerts.CHANNEL }

    /** The notifications for posts, without the summary. */
    private fun alerts() = posted().filterNot(NotificationCompat::isGroupSummary)

    private fun alert(text: String) = alerts().singleOrNull { text(it) == text }

    private fun text(notification: Notification) = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

    private fun title(notification: Notification?) = notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    /** The post and the account the notification opens: publisher, item, account. */
    private fun target(notification: Notification?): Triple<String?, String?, String?>? {
        val intent = shadowOf((notification ?: return null).contentIntent).savedIntent
        assertEquals(PostActivity::class.java.name, intent.component?.className)
        return Triple(
            intent.getStringExtra("tatrak_post_publisher"),
            intent.getStringExtra("tatrak_post_item_id"),
            intent.getStringExtra("tatrak_post_account_uuid"),
        )
    }

    /** Whether Android lets it sound: a group's alert behaviour mutes either its posts or its summary. */
    private fun sounds(notification: Notification): Boolean = notification.group == null || when (notification.groupAlertBehavior) {
        Notification.GROUP_ALERT_SUMMARY -> NotificationCompat.isGroupSummary(notification)
        Notification.GROUP_ALERT_CHILDREN -> !NotificationCompat.isGroupSummary(notification)
        else -> true
    }

    private fun assertAlerts(vararg texts: String) {
        val expected = texts.sorted()
        eventually { alerts().map(::text).sorted() == expected }
        assertEquals("the posts notified", expected, alerts().map(::text).sorted())
    }

    /** Every post notified so far, in order, null for the summary. */
    private fun assertNotified(vararg items: String?) =
        assertEquals("the calls to Android", items.toList(), RecordedNotifications.calls.map { it.first?.substringAfter('\n') })

    private fun assertNoAlerts(message: String) {
        settle()
        assertEquals(message, emptyList<String>(), posted().map(::text))
    }

    /** Neither the post nor a summary is left. */
    private fun assertCancelled() {
        eventually { posted().isEmpty() }
        assertEquals("the notification stayed", emptyList<String>(), posted().map(::text))
    }

    /** The reader swipes the notifications away, so a second one for the same post cannot hide behind the first. */
    private fun dismissAll() = notifications.cancelAll()

    private fun assertUnread(id: String) = assertTrue("$id is not unread", eventually { isUnread(id) })

    private fun isUnread(id: String, reader: Account = service.a) = service.blogFeedCache.unread(reader.uuid, publisher, id)

    private fun setGlobal(on: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(BlogAlerts.KEY, on).commit()
    }

    private fun setMode(mode: BlogReadMode) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(BlogReadMode.KEY, mode.key).commit()
    }

    /** A microblog page of [posts] (item ID to title), newest first, each with a one-line body. */
    private fun page(posts: List<Pair<String, String>>, author: Jid = publisher) = Iq(Iq.Type.RESULT).apply {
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
                entry.addChild("published", atom).setContent(if (id == "old") "2026-12-01T00:00:00Z" else "2026-12-21T12:%02d:00Z".format(59 - i))
            }
        }
    }

    private fun openBlogs() {
        val chats = controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatListFragment
        compose.runOnIdle { chats.openBlogs() }
        compose.onNodeWithText("Subscriptions").assertIsSelected()
    }

    private fun selectTab(tab: MainTab) {
        compose.runOnIdle {
            ReflectionHelpers.callInstanceMethod<Unit>(
                controller.get().supportFragmentManager.findFragmentById(R.id.main_fragment), "selectTab", ClassParameter.from(MainTab::class.java, tab),
            )
        }
    }

    private val bell get() = hasContentDescription(app.getString(R.string.tatrak_blog_alerts_author)) and hasClickAction()

    private fun bells() = compose.onAllNodes(bell).fetchSemanticsNodes().size

    /** The post viewer for [item] under Alice's account, as a shared link opens it. */
    private fun openViewer(item: String) = launchViewer(
        Intent(service.applicationContext, PostActivity::class.java)
            .putExtra("tatrak_post_publisher", publisher.toString())
            .putExtra("tatrak_post_item_id", item)
            .putExtra("tatrak_post_account_uuid", service.a.uuid),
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

    private fun follow(db: SQLiteDatabase, account: String, author: Jid) {
        db.execSQL("INSERT INTO tatrak_blog_follow (account_uuid, publisher, followed) VALUES (?, ?, 1)", arrayOf<Any>(account, author.toString()))
    }

    /** Each follow's `alerts`; fails as an assertion while the column is missing. */
    private fun choices(db: SQLiteDatabase): List<Int?> {
        val columns = db.rawQuery("PRAGMA table_info(tatrak_blog_follow)", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }
        assertTrue("tatrak_blog_follow has no alerts column", "alerts" in columns)
        return db.rawQuery("SELECT alerts FROM tatrak_blog_follow", null).use { c ->
            buildList { while (c.moveToNext()) add(if (c.isNull(0)) null else c.getInt(0)) }
        }
    }

    /** The stored seen posts, as `<A|B>:<publisher>:<item>`; fails as an assertion while the table is missing. */
    private fun seen(): List<String> {
        val db = checkNotNull(h.readerDatabase)
        val exists = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'tatrak_blog_seen'", null).use { it.moveToFirst() }
        assertTrue("there is no tatrak_blog_seen table", exists)
        return rows(db, "tatrak_blog_seen")
    }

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
}
