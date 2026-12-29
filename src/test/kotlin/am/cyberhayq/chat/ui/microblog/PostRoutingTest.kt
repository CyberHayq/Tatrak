package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.URLSpan
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Conversations
import eu.siacs.conversations.R
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.ui.ChatFragment
import eu.siacs.conversations.ui.ConversationFragment
import eu.siacs.conversations.ui.EditAccountActivity
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.YuriLauncherActivity
import eu.siacs.conversations.ui.withoutBlogs
import eu.siacs.conversations.ui.text.FixedURLSpan
import eu.siacs.conversations.xmpp.Jid
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = PostRoutingTest.TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class],
)
class PostRoutingTest {
    class TestApp : Conversations() {
        override fun onCreate() = Unit

        override fun getAccounts() = listOf(DatabaseBackend.AccountWithOptions(Jid.of("alice@example.com"), 0))
    }

    private companion object {
        const val POST_ACTIVITY = "am.cyberhayq.chat.ui.microblog.PostActivity"
        const val READER_ACCOUNT = "tatrak_post_account_uuid"
        const val ITEM_ID = "tatrak_post_item_id"
        const val POST_LINK = "xmpp:alice@example.com?;node=urn:xmpp:microblog:0;item=trip-17"
    }

    /** [TestApp] has accounts but opens no storage, and a link screen waits until the storage is ready. */
    private val storageState = DatabaseStorage::class.java.getDeclaredField("state").apply { isAccessible = true }
    private val stateBefore = storageState.get(null)

    @Before
    fun storageIsReady() = storageState.set(null, DatabaseStorage.State.READY)

    @After
    fun clearBackend() {
        ReviewFlowsTest.Host.service = null
        storageState.set(null, stateBefore)
    }

    @Test
    fun composeChatKeepsTheSourceAccountEvenWhenThePublisherHasAnExistingChat() = fromChat(false)

    @Test
    fun sharedChatSpanKeepsTheSourceAccountWithAnEncodedNodeAndItem() = fromChat(true)

    private fun fromChat(useSpan: Boolean) {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        FloatingBars.set(app, true)
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(AppSettings.SEND_CHAT_STATES, false).apply()
        val service = ReviewFlowsTest.TestService(app)
        ReviewFlowsTest.Host.service = service
        val source = service.chat(service.a, Jid.of("friend@example.com"))
        service.chat(service.b, Jid.of("alice@example.com"))

        Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).use { controller ->
            val host = controller.setup().get()
            val fm = host.supportFragmentManager
            fm.executePendingTransactions()
            if (useSpan) host.openClassicConversation(source) else host.switchToConversation(source)
            fm.executePendingTransactions()
            val chat = requireNotNull(fm.findFragmentById(R.id.main_fragment))
            assertEquals(source.uuid, ConversationFragment.getConversationReliable(host)?.uuid)
            // The fake backend does not initialize storage; exclude intents sent during host setup.
            while (shadowOf(host).nextStartedActivity != null) Unit
            if (useSpan) {
                val url = "xmpp:alice@example.com?;node=urn%3Axmpp%3Amicroblog%3A0;item=a%252Bb"
                val text = SpannableString(url)
                text.setSpan(URLSpan(url), 0, url.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                FixedURLSpan.fix(text)
                text.getSpans(0, text.length, URLSpan::class.java).single()
                    .onClick((chat as ConversationFragment).requireView())
            } else {
                (chat as ChatFragment).openLink(POST_LINK)
            }
            fm.executePendingTransactions()
            val intent = shadowOf(host).nextStartedActivity
            assertEquals(POST_ACTIVITY, intent?.component?.className)
            assertEquals(service.a.uuid, intent.getStringExtra(READER_ACCOUNT))
            assertEquals(if (useSpan) "a%2Bb" else "trip-17", intent.getStringExtra(ITEM_ID))
            assertEquals(source.uuid, ConversationFragment.getConversationReliable(host)?.uuid)
            shadowOf(Looper.getMainLooper()).idle()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun androidViewRoutesOwnPostToViewerWithoutTrustingCallerExtras() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(POST_LINK))
            .putExtra(READER_ACCOUNT, "forged")
            .putExtra(ITEM_ID, "different-item")
        Robolectric.buildActivity(YuriLauncherActivity::class.java, intent).use { controller ->
            val launched = shadowOf(controller.setup().get()).nextStartedActivity
            assertEquals(POST_ACTIVITY, launched?.component?.className)
            assertNull(launched.getStringExtra(READER_ACCOUNT))
            assertEquals("trip-17", launched.getStringExtra(ITEM_ID))
        }
    }

    @Test
    fun externalPostLinkWithDuplicateItemDoesNotOpenAnAccountOrViewer() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("$POST_LINK;item=other"))
        Robolectric.buildActivity(YuriLauncherActivity::class.java, intent).use { controller ->
            assertNull(shadowOf(controller.setup().get()).nextStartedActivity)
        }
    }

    @Test
    fun wrappedPostTappedInChatKeepsItsLegacyRoute() {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        FloatingBars.set(app, true)
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(AppSettings.SEND_CHAT_STATES, false).apply()
        val service = ReviewFlowsTest.TestService(app)
        ReviewFlowsTest.Host.service = service
        val source = service.chat(service.a, Jid.of("friend@example.com"))
        val wrapped = Uri.parse("https://xmpp.link/").buildUpon()
            .fragment(POST_LINK.removePrefix("xmpp:")).build()

        Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).use { controller ->
            val host = controller.setup().get()
            val fm = host.supportFragmentManager
            fm.executePendingTransactions()
            host.switchToConversation(source)
            fm.executePendingTransactions()
            val chat = fm.findFragmentById(R.id.main_fragment) as ChatFragment
            while (shadowOf(host).nextStartedActivity != null) Unit

            chat.openLink(wrapped.toString())
            val dispatch = requireNotNull(shadowOf(host).nextStartedActivity)
            assertEquals(YuriLauncherActivity::class.java.name, dispatch.component?.className)
            assertEquals(wrapped, dispatch.data)
            Robolectric.buildActivity(YuriLauncherActivity::class.java, dispatch).use { launcher ->
                val launched = shadowOf(launcher.setup().get()).nextStartedActivity
                assertEquals(EditAccountActivity::class.java.name, launched?.component?.className)
            }
            assertEquals(source.uuid, ConversationFragment.getConversationReliable(host)?.uuid)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun withoutBlogsAPostLinkFromAnotherAppOpensNoViewer() = withoutBlogs {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(POST_LINK))
        Robolectric.buildActivity(YuriLauncherActivity::class.java, intent).use { controller ->
            val launched = shadowOf(controller.setup().get()).nextStartedActivity
            assertEquals(EditAccountActivity::class.java.name, launched?.component?.className)
        }
    }

    @Test
    fun withoutBlogsAPostLinkInAChatTakesTheOrdinaryRoute() = withoutBlogs {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        FloatingBars.set(app, true)
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(AppSettings.SEND_CHAT_STATES, false).apply()
        val service = ReviewFlowsTest.TestService(app)
        ReviewFlowsTest.Host.service = service
        val source = service.chat(service.a, Jid.of("friend@example.com"))
        Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).use { controller ->
            val host = controller.setup().get()
            host.supportFragmentManager.executePendingTransactions()
            host.switchToConversation(source)
            host.supportFragmentManager.executePendingTransactions()
            while (shadowOf(host).nextStartedActivity != null) Unit
            (host.supportFragmentManager.findFragmentById(R.id.main_fragment) as ChatFragment).openLink(POST_LINK)
            assertEquals(YuriLauncherActivity::class.java.name, shadowOf(host).nextStartedActivity?.component?.className)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun ordinaryOwnAddressStillOpensAccountDetails() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("xmpp:alice@example.com"))
        Robolectric.buildActivity(YuriLauncherActivity::class.java, intent).use { controller ->
            val launched = shadowOf(controller.setup().get()).nextStartedActivity
            assertEquals(EditAccountActivity::class.java.name, launched?.component?.className)
        }
    }
}
