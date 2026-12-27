package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.chatlist.ChatListDrawer
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.chatlist.NoListActions
import am.cyberhayq.chat.ui.microblog.AuthorPostsActivity
import am.cyberhayq.chat.ui.microblog.ComposeActivity
import am.cyberhayq.chat.ui.microblog.PostActivity
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.preference.PreferenceFragmentCompat
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.fragment.settings.InterfaceSettingsFragment
import eu.siacs.conversations.ui.fragment.settings.NotificationsSettingsFragment
import eu.siacs.conversations.ui.fragment.settings.PrivacySettingsFragment
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.DiscoManager
import im.conversations.android.xmpp.ServiceDescription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.util.ReflectionHelpers

/** A release build has no blogs yet: no way in, no settings, and nothing about them on the network. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    shadows = [
        ReviewFlowsTest.NoAxolotlStore::class,
        ReviewFlowsTest.NoPushRenewal::class,
        ReviewFlowsTest.SearchTaskShadow::class,
        BlogFeedFlowsTest.FailingOpenDatabase::class,
        PlatformDatabase::class,
    ],
)
class BlogsOffTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temp = TemporaryFolder()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun theDockHasCallsInsteadAndASavedBlogsItemIsSkipped() = withoutBlogs {
        assertEquals(listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.PROFILE), DockItems.parse(null))
        assertEquals(listOf(MainTab.CHATS, MainTab.MEDIA, MainTab.PROFILE), DockItems.parse("CHATS,BLOGS,MEDIA,PROFILE"))
    }

    @Test
    fun theDrawerHasNoBlogs() = withoutBlogs {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListDrawer(null, NoListActions) {} } }
        compose.onNodeWithText(context.getString(R.string.tatrak_saved_messages)).assertExists()
        compose.onNodeWithText(context.getString(R.string.tatrak_blogs)).assertDoesNotExist()
    }

    @Test
    fun interfaceSettingsHaveNoBlogs() = assertHidden(InterfaceSettingsFragment(), "tatrak_blog_read_mode", "tatrak_blog_unread_style")

    @Test
    fun notificationSettingsHaveNoBlogs() = assertHidden(NotificationsSettingsFragment(), "tatrak_blog_alerts")

    @Test
    fun privacySettingsHaveNoBlogs() = assertHidden(PrivacySettingsFragment(), "tatrak_open_microblog_links_automatically")

    private fun assertHidden(fragment: PreferenceFragmentCompat, vararg keys: String) = withoutBlogs {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        activity.supportFragmentManager.beginTransaction().replace(R.id.fragment_container, fragment).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val shown = keys.filter { key ->
            generateSequence(fragment.findPreference<androidx.preference.Preference>(key)) { it.parent }.toList().let { it.isNotEmpty() && it.all { p -> p.isVisible } }
        }
        assertEquals(emptyList<String>(), shown)
    }

    @Test
    fun serversAreNotAskedForBlogEvents() = withHarness { h ->
        val features = ReflectionHelpers.callInstanceMethod<ServiceDescription>(
            h.service.a.xmppConnection.getManager(DiscoManager::class.java), "getServiceDescription",
        ).features()
        assertFalse("features: $features", "urn:xmpp:microblog:0+notify" in features)
        assertTrue("features: $features", features.any { it.endsWith("+notify") })
    }

    @Test
    fun anArrivingEventReadsAndStoresNothing() = withHarness { h ->
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        h.deliver(h.service.a, published("new", "A new post"))
        settle()
        assertEquals(emptyList<BlogFeedHarness.FeedRequest>(), h.requests)
        assertEquals(listOf("older+entry"), storedItems(db, h.service.a.uuid))
    }

    @Test
    fun comingOnlineRequestsNoBlogs() = withHarness { h ->
        h.connectReaderDatabase()
        h.storeFresh("older+entry")
        h.service.blogFeedCache.online(h.service.a)
        settle()
        assertEquals(emptyList<BlogFeedHarness.FeedRequest>(), h.requests)
    }

    /** A task or a notification left by a build with blogs on. */
    @Test
    fun blogScreensClose() = withoutBlogs {
        val author = Jid.of("author@example.com")
        val open = listOf(
            PostActivity::class.java to PostActivity.intent(context, PostLink.Item(author, "item"), null),
            AuthorPostsActivity::class.java to AuthorPostsActivity.intent(context, author, "account"),
            ComposeActivity::class.java to ComposeActivity.intent(context, "account"),
        ).filterNot { (type, intent) -> Robolectric.buildActivity(type, intent).create().get().isFinishing }
        assertEquals(emptyList<String>(), open.map { it.first.simpleName })
    }

    private fun withHarness(test: (BlogFeedHarness) -> Unit) = withoutBlogs {
        val h = BlogFeedHarness(temp)
        h.start(context)
        h.automaticReply = { _, _ -> }
        try {
            test(h)
        } finally {
            shadowOf(Looper.getMainLooper()).idle()
            h.stop()
        }
    }

    /** Long enough for a request that would be sent: the tests with blogs on see theirs within it. */
    private fun settle() = repeat(50) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(10)
    }
}
