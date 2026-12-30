package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.settings.setAppLanguage
import am.cyberhayq.chat.ui.chat.SwipeBackLayout
import am.cyberhayq.chat.ui.theme.FloatingBars
import android.Manifest
import android.app.LocaleManager
import android.app.NotificationManager
import android.os.Build
import android.os.LocaleList
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.fragment.settings.SettingsHomeFragment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * The Language page in the real SettingsActivity and the chat list's Profile tab: API 30 is AppCompat's own path (it
 * recreates the activity), API 35 the system per-app language (Robolectric's LocaleManager sends no configuration change,
 * so the test recreates as the framework would). A process restart cannot run here.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [30],
    qualifiers = "w411dp-h891dp",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class],
)
class LanguageLifecycleTest {

    class SettingsHost : SettingsActivity() {
        override fun connectToBackend() {
            if (bindAtStart) bindNow()
        }

        /** The service connection arriving: what XmppActivity's ServiceConnection does. */
        fun bindNow() {
            xmppConnectionService = ReviewFlowsTest.Host.service
            xmppConnectionServiceBound = true
            registerListeners()
            onBackendConnected()
        }

        companion object {
            var bindAtStart = true
        }

        override fun onStop() {
            xmppConnectionServiceBound = false
            super.onStop()
        }
    }

    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        FloatingBars.set(app, true)
        ReviewFlowsTest.Host.service = ReviewFlowsTest.TestService(app)
    }

    @After
    fun reset() {
        SettingsHost.bindAtStart = true
        ReviewFlowsTest.Host.service = null // the service holds the Robolectric sandbox's objects
        // AppCompat's choice is static; on 33+ it lives in the (shadow) LocaleManager
        if (Build.VERSION.SDK_INT >= 33) frameworkLocales(LocaleList.getEmptyLocaleList()) else setAppLanguage(null)
    }

    private fun frameworkLocales(locales: LocaleList) {
        app.getSystemService(LocaleManager::class.java).applicationLocales = locales
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    @Test fun fromSettingsHome() = settingsHome()

    @Test
    @Config(sdk = [30, 35])
    fun swipeBackClosesOnlyTheCurrentSettingsPage() {
        val controller = Robolectric.buildActivity(SettingsHost::class.java).setup()
        val activity = controller.get()
        try {
            idle()
            val window = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as SwipeBackLayout
            val pages = activity.findViewById<ViewGroup>(R.id.fragment_container)
            val home = activity.title
            compose.onNodeWithText("Language").performClick()
            idle()
            val title = activity.title
            assertNotEquals(home.toString(), title.toString())
            val page = pages.getChildAt(0) as SwipeBackLayout

            // a vertical drag is the list's
            touch(activity, page, MotionEvent.ACTION_DOWN, 0f, intercept = true)
            assertFalse(touch(activity, page, MotionEvent.ACTION_MOVE, 20f, vertical = 100f, intercept = true))
            // the whole window leaves the drag to the page
            touch(activity, window, MotionEvent.ACTION_DOWN, 0f, intercept = true)
            assertFalse(touch(activity, window, MotionEvent.ACTION_MOVE, window.width * 0.12f, intercept = true))

            // the page below is there during the drag, and a cancelled drag leaves everything as it was
            startSwipe(activity, page)
            frames()
            touch(activity, page, MotionEvent.ACTION_MOVE, page.width * 0.15f)
            frames()
            // (the FragmentManager takes the leaving page out of the children and keeps drawing it)
            val below = (0 until pages.childCount).map(pages::getChildAt).single { it !== page }
            assertSame(activity.supportFragmentManager.fragments.single { it is SettingsHomeFragment }.view, below)
            // (they follow the finger from where the swipe started, at 0.12)
            assertEquals(-0.25f * page.width * 0.97f, below.translationX, 0.5f)
            assertEquals(page.width * 0.03f, page.translationX, 0.5f)
            assertEquals(0f, window.translationX, 0f)
            touch(activity, page, MotionEvent.ACTION_CANCEL, page.width * 0.15f)
            frames()
            assertEquals(1, activity.supportFragmentManager.backStackEntryCount)
            assertEquals(0f, page.translationX, 0f)
            assertEquals(title.toString(), activity.title.toString())

            startSwipe(activity, page)
            frames()
            touch(activity, page, MotionEvent.ACTION_MOVE, page.width * 0.5f)
            touch(activity, page, MotionEvent.ACTION_UP, page.width * 0.5f)
            frames()
            assertEquals(0, activity.supportFragmentManager.backStackEntryCount)
            assertFalse(activity.isFinishing)
            assertEquals(1, pages.childCount)
            assertEquals(0f, pages.getChildAt(0).translationX, 0f)
            assertEquals(home.toString(), activity.title.toString())

            // the first page: the window's content goes with the finger, then closes without jumping back
            startSwipe(activity, window)
            touch(activity, window, MotionEvent.ACTION_MOVE, window.width * 0.15f)
            assertEquals(window.width * 0.03f, window.translationX, 0.5f)
            touch(activity, window, MotionEvent.ACTION_CANCEL, window.width * 0.15f)
            // a tap on a row while the window settles opens nothing
            touch(activity, window, MotionEvent.ACTION_DOWN, 0f)
            touch(activity, window, MotionEvent.ACTION_UP, 0f)
            frames()
            assertEquals(0, activity.supportFragmentManager.backStackEntryCount)
            assertEquals(0f, window.translationX, 0f)
            assertFalse(activity.isFinishing)
            startSwipe(activity, window)
            touch(activity, window, MotionEvent.ACTION_MOVE, window.width * 0.5f)
            touch(activity, window, MotionEvent.ACTION_UP, window.width * 0.5f)
            frames()
            assertTrue(activity.isFinishing)
            assertEquals(window.width.toFloat(), window.translationX, 0f)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private var touchTime = 0L

    private fun startSwipe(activity: SettingsHost, layout: SwipeBackLayout) {
        touch(activity, layout, MotionEvent.ACTION_DOWN, 0f, intercept = true)
        assertTrue(touch(activity, layout, MotionEvent.ACTION_MOVE, layout.width * 0.12f, intercept = true))
    }

    /** Slow events (200 ms apart, so no fling): to [layout]'s intercept, or to the window once the drag has started. */
    private fun touch(
        activity: SettingsHost, layout: SwipeBackLayout, action: Int, distance: Float, vertical: Float = 0f, intercept: Boolean = false,
    ): Boolean {
        touchTime = maxOf(touchTime, SystemClock.uptimeMillis()) + 200
        val event = MotionEvent.obtain(touchTime, touchTime, action, layout.width * 0.2f + distance, layout.height * 0.4f + vertical, 0)
        return try {
            if (intercept) layout.onInterceptTouchEvent(event) else activity.window.callback.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun frames() = repeat(64) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    /**
     * A choice made while the service is not bound reaches it at the next bind of any activity, also when the
     * Language page was left before its own bind (API 30): XmppActivity's bind hands the language over.
     */
    @Test
    fun choiceBeforeBindingReachesTheService() {
        val service = ReviewFlowsTest.Host.service!!
        ReflectionHelpers.callInstanceMethod<Unit>(service.notificationService, "initializeChannels")
        val channels = app.getSystemService(NotificationManager::class.java)
        assertEquals("Messages", channels.getNotificationChannel("messages").name)
        SettingsHost.bindAtStart = false
        val settings = Robolectric.buildActivity(SettingsHost::class.java).setup()
        idle()
        compose.onNodeWithText("Language").performClick()
        idle()
        // near the end of the lazy list: not composed until scrolled to
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Русский"))
        compose.onNodeWithText("Русский").performClick()
        idle()
        assertEquals("not bound: nothing reached the service yet", "Messages", channels.getNotificationChannel("messages").name)
        // Back closes the page, then the settings screen, before the bind ever arrives
        settings.get().onBackPressedDispatcher.onBackPressed()
        idle()
        settings.get().onBackPressedDispatcher.onBackPressed()
        idle()
        assertTrue(settings.get().isFinishing)
        settings.pause().stop().destroy()
        assertEquals("Messages", channels.getNotificationChannel("messages").name)
        // the next activity to bind, not the Language page, hands the language over
        SettingsHost.bindAtStart = true
        val next = Robolectric.buildActivity(SettingsHost::class.java).setup()
        assertEquals("Сообщения", channels.getNotificationChannel("messages").name)
        next.pause().stop().destroy()
    }

    @Test @Config(sdk = [35]) fun fromSettingsHomeOnAndroid13() = settingsHome()

    private fun settingsHome() {
        val settings = Robolectric.buildActivity(SettingsHost::class.java).setup()
        idle()
        compose.onNodeWithText("System default").assertExists()
        compose.onNodeWithText("Language").performClick()
        idle()
        val before = settings.get()
        compose.onNodeWithText("Deutsch").performScrollTo().performClick()
        idle()
        if (Build.VERSION.SDK_INT >= 33) settings.recreate()
        assertNotSame("the activity is recreated", before, settings.get())
        idle()
        compose.onNodeWithText("Deutsch").performScrollTo().assertIsSelected()
        settings.get().onBackPressedDispatcher.onBackPressed()
        idle()
        compose.onNodeWithText("Deutsch").assertExists()
        if (Build.VERSION.SDK_INT >= 33) {
            // cleared in Android's own per-app setting while the page is in the background
            settings.pause()
            frameworkLocales(LocaleList.getEmptyLocaleList())
            settings.resume()
            idle()
            compose.onNodeWithText("System default").assertExists()
            compose.onNodeWithText("Deutsch").assertDoesNotExist()
        }
        settings.pause().stop().destroy()
    }
}
