package eu.siacs.conversations.ui.fragment.settings

import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.ui.settings.SettingsSearchEntry
import am.cyberhayq.chat.ui.settings.SettingsSearchTarget
import am.cyberhayq.chat.ui.settings.setAppLanguage
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.TatrakStyle
import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The settings search against the real pages: the index knows their rows, and a result opens its page at the row. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    qualifiers = "en-rUS-w411dp-h891dp-xxhdpi",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class],
)
class SettingsSearchPagesTest {

    @get:Rule val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @After
    fun reset() {
        Blogs.enabled = true
        setAppLanguage(null)
    }

    /** A page opens once the service is bound; [bind] says when. */
    class Host : SettingsActivity() {
        override fun connectToBackend() = Unit

        fun bind() = onBackendConnected()
    }

    private class Opened(val page: Int, val target: String?)

    private var opened: Opened? = null

    private fun index(appLock: Boolean = true): List<SettingsSearchEntry> =
        settingsSearchIndex(context, settingsSections(context) { opened = Opened(it, null) }, appLock) { page, target -> opened = Opened(page, target) }

    private fun intent(page: Int, target: String? = null) =
        Intent(context, Host::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page).putExtra(SettingsSearchTarget, target)

    private fun launch(intent: Intent = Intent(context, Host::class.java)): ActivityController<Host> =
        Robolectric.buildActivity(Host::class.java, intent).setup().visible().also { it.get().bind(); settle() }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun SettingsActivity.page() = supportFragmentManager.findFragmentById(R.id.fragment_container)

    private val pages =
        listOf(
            R.string.pref_title_interface,
            R.string.pref_chat_bubbles,
            R.string.notifications,
            R.string.pref_privacy,
            R.string.pref_title_security,
            R.string.pref_presence_settings,
            R.string.pref_attachments,
            R.string.pref_connection_options,
            R.string.backup_and_restore,
            R.string.tatrak_updates,
        )

    /** The titles a page shows; its rows without one (explanations) are no settings. */
    private fun rows(group: PreferenceGroup): List<String> =
        (0 until group.preferenceCount).map(group::getPreference).filter { it.isVisible }.flatMap { preference ->
            if (preference is PreferenceCategory) rows(preference) else listOfNotNull(preference.title?.toString()?.takeIf { it.isNotBlank() })
        }

    private fun assertThePagesRowsAreKnown() {
        val index = index()
        for (page in pages) {
            val name = context.getString(page)
            val controller = launch(intent(page))
            val fragment = controller.get().page()
            assertTrue("$name opens", fragment is XmppPreferenceFragment)
            assertEquals(name, rows((fragment as XmppPreferenceFragment).preferenceScreen), index.filter { it.path?.substringAfterLast(" › ") == name }.map { it.title })
            controller.pause().stop().destroy()
        }
    }

    @Test fun everyRowOfEveryPageIsKnown() = assertThePagesRowsAreKnown()

    @Test
    fun everyRowIsKnownWithoutBlogs() {
        Blogs.enabled = false
        assertThePagesRowsAreKnown()
    }

    /** The page's own switches and headings, in the looks that show and hide some of them. */
    @Test
    fun everyRowOfAppearanceIsKnown() {
        for (style in listOf(TatrakStyle.GLASS, TatrakStyle.TELEGRAM, TatrakStyle.SLATE_SEA)) {
            for (floating in listOf(true, false)) {
                TatrakStyle.set(context, style)
                FloatingBars.set(context, floating)
                val known = index().filter { it.path == context.getString(R.string.tatrak_appearance) }.map { it.title }
                val controller = launch(intent(R.string.tatrak_appearance))
                val shown =
                    compose.onAllNodes(isHeading() or isToggleable()).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.Text)!!.first().text }
                // the two rows that are neither
                val others = listOf(R.string.tatrak_corners, R.string.tatrak_dock_editor).map(context::getString).filter { compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
                assertEquals("$style, floating $floating", (shown + others).sorted(), known.sorted())
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun whatThePhoneHidesIsNotFound() {
        fun found(title: Int, appLock: Boolean = true) = index(appLock).any { it.title == context.getString(title) }
        assertTrue(found(R.string.tatrak_lock_title))
        assertFalse(found(R.string.tatrak_lock_title, appLock = false))
        // Android 8+ has the system's channel settings instead
        assertTrue(found(R.string.pref_message_notification_settings))
        assertFalse(found(R.string.pref_vibrate))
        assertTrue(found(R.string.tatrak_blog_alerts))
        Blogs.enabled = false
        assertFalse(found(R.string.tatrak_blog_alerts))
        assertFalse(found(R.string.tatrak_blog_read_mode))
    }

    @Test
    fun searchingStoresNoSetting() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val before = preferences.all.toMap()
        assertTrue(index().size > 50)
        assertEquals(before, preferences.all.toMap())
    }

    @Test
    fun everyResultNamesAnExistingPageAndRow() {
        val results = index().filter { it.path != null }
        assertTrue(results.isNotEmpty())
        for (result in results) {
            opened = null
            result.open()
            assertTrue(result.title, SettingsHomeFragment.page(opened!!.page) != null)
            assertTrue(result.title, opened!!.target != null)
        }
    }

    private fun pixel(title: String): Int {
        val image = compose.onNodeWithText(title, useUnmergedTree = true).captureToImage()
        return IntArray(1).also { image.readPixels(it, 0, 0, 1, 1) }[0]
    }

    /** Opens the page of the result [title] and checks that its row is there, lit once, 60 dp from the top where the page allows. */
    private fun assertLitOnce(title: Int, page: Int) {
        val name = context.getString(title)
        index().single { it.title == name && it.path?.endsWith(context.getString(page)) == true }.open()
        compose.mainClock.autoAdvance = false
        val controller = Robolectric.buildActivity(Host::class.java, intent(opened!!.page, opened!!.target)).setup().visible()
        controller.get().bind()
        fun advance(ms: Long) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.mainClock.advanceTimeBy(ms)
            shadowOf(Looper.getMainLooper()).idle()
        }
        repeat(5) { advance(100) }
        compose.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
        val lit = pixel(name)
        repeat(20) { advance(100) }
        val plain = pixel(name)
        assertNotEquals("$name is lit", plain, lit)
        // a view made again (rotation, back from a page above) does not light it again
        controller.recreate()
        repeat(5) { advance(100) }
        assertEquals("$name is lit once", plain, pixel(name))
        assertNull(controller.get().page()!!.arguments?.getString(SettingsSearchTarget))
        controller.pause().stop().destroy()
        compose.mainClock.autoAdvance = true
    }

    @Test fun aRowIsScrolledToAndLitOnce() = assertLitOnce(R.string.tatrak_notification_content, R.string.notifications)

    /** It has no key of its own. */
    @Test fun theBubblesRowIsLitOnce() = assertLitOnce(R.string.pref_chat_bubbles, R.string.pref_title_interface)

    @Test fun anAppearanceSectionIsLitOnce() = assertLitOnce(R.string.tatrak_call_buttons, R.string.tatrak_appearance)

    @Test
    fun anAppearanceSwitchIsLitOnce() = assertLitOnce(R.string.tatrak_show_contact_local_time, R.string.tatrak_appearance)

    private fun SettingsActivity.toolbar() = findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.material_toolbar)

    private fun SettingsActivity.openSearch(query: String) {
        val menu = toolbar().menu
        val search = (0 until menu.size()).map(menu::getItem).single { it.title == getString(R.string.search) }
        menu.performIdentifierAction(search.itemId, 0)
        settle()
        compose.onNode(hasSetTextAction()).performTextInput(query)
        settle()
    }

    /** The settings window: a result opens its page over the search, and the way back leads through the search. */
    @Test
    fun theQueryIsStillThereAfterAPageAndARotation() {
        val controller = launch()
        controller.get().openSearch("read rec")
        controller.get().window.decorView.captureRoboImage("build/outputs/roborazzi/settings_search_window.png")
        compose.onNodeWithText("Read receipts").performClick()
        settle()
        assertTrue(controller.get().page() is PrivacySettingsFragment)
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        controller.get().onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue(controller.get().page() is SettingsHomeFragment)
        compose.onNodeWithText("read rec").assertExists()
        compose.onNodeWithText("Read receipts").assertIsDisplayed()
        controller.recreate()
        settle()
        compose.onNodeWithText("read rec").assertExists()
        // the bar's arrow, as the system's back: the search first
        val arrow = controller.get().toolbar().let { bar -> (0 until bar.childCount).map(bar::getChildAt).first { it is android.widget.ImageButton } }
        arrow.performClick()
        settle()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        assertFalse(controller.get().isFinishing)
        assertEquals(context.getString(R.string.title_activity_settings), controller.get().toolbar().title.toString())
        arrow.performClick()
        settle()
        assertTrue(controller.get().isFinishing)
    }

    @Test
    @Config(sdk = [30])
    fun aNewLanguageIsSearchedAtOnce() {
        val controller = launch()
        controller.get().openSearch("wallp")
        compose.onAllNodesWithText("Wallpaper").onFirst().assertIsDisplayed()
        setAppLanguage("ru")
        controller.recreate()
        settle()
        compose.onNode(hasSetTextAction()).performTextReplacement("обои")
        settle()
        compose.onAllNodesWithText("Обои").onFirst().assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("wallp")
        settle()
        compose.onNodeWithText("Ничего не найдено").assertIsDisplayed()
    }
}
