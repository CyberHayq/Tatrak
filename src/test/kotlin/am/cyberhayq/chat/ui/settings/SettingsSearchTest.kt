package am.cyberhayq.chat.ui.settings

import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.chatlist.SettingsPage
import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.fragment.settings.settingsSearchIndex
import eu.siacs.conversations.ui.fragment.settings.settingsSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The settings search (issue #32): what a query finds, and the search on the main screen's Settings tab. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsSearchTest {

    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private var back: OnBackPressedDispatcher? = null

    private fun entry(title: String, summary: String? = null) = SettingsSearchEntry(title, summary, "Page", R.drawable.ic_search_24dp, Color.Gray) {}

    private fun found(query: String, vararg entries: SettingsSearchEntry) = settingsSearch(entries.toList(), query).map { it.entry.title }

    @Test
    fun titlesComeBeforeDescriptions() {
        val inSummary = entry("Colourful bubbles", "Give sent messages an accent")
        val inTitle = entry("Accent colour")
        assertEquals(listOf("Accent colour", "Colourful bubbles"), found("acc", inSummary, inTitle, entry("Wallpaper", "A picture")))
        // one word in each
        assertEquals(listOf("Colourful bubbles"), found("bubbles sent", inSummary, inTitle))
    }

    @Test
    fun wordsStartWordsInAnyOrderAndCase() {
        val vibration = entry("Вибрация", "Вибрировать при новом сообщении")
        assertEquals(listOf("Вибрация"), found("ВИБ", vibration))
        assertEquals(emptyList<String>(), found("брация", vibration))
        assertEquals(listOf("Вибрация"), found("  новом   сообщ ", vibration))
        assertEquals(listOf("Вибрация"), found("сообщ новом", vibration))
        assertEquals(emptyList<String>(), found("сообщ старом", vibration))
        assertEquals(listOf("Тёмная тема"), found("темная", entry("Тёмная тема")))
        assertEquals(listOf("Темная тема"), found("ТЁМ", entry("Темная тема")))
        assertEquals(listOf("消息的系统设置"), found("系统设置", entry("消息的系统设置")))
        assertEquals(emptyList<String>(), found(" ", vibration))
    }

    /** Armenian և is ԵՒ in capitals, and ắ may be written as one character or as two. */
    @Test
    fun lettersWrittenInAnotherWayAreFound() {
        for (query in listOf("ներքև", "ՆԵՐՔԵՒ", "ներքեւ")) assertEquals(query, listOf("Ոլորել ներքև"), found(query, entry("Ոլորել ներքև")))
        val hit = settingsSearch(listOf(entry("և ներքև է")), "ՆԵՐՔԵՒ").single()
        assertEquals("ներքև", hit.entry.title.substring(hit.inTitle.single()))
        val split = java.text.Normalizer.normalize("Tin nhắn", java.text.Normalizer.Form.NFD)
        assertEquals("nhắn", settingsSearch(listOf(entry(split)), "nhắn").single().let { it.entry.title.substring(it.inTitle.single()) })
    }

    /** A tap on the open Settings tab goes to the top of the results. */
    @Test
    fun theTabScrollsTheResultsToTheTop() {
        var taps by mutableIntStateOf(0)
        compose.setContent { Page(dark = false, taps) }
        type("a")
        val list = compose.onNode(hasScrollToIndexAction())
        fun scrolled() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        list.performScrollToIndex(15)
        assertTrue(scrolled() > 0)
        compose.runOnIdle { taps++ }
        compose.waitForIdle()
        assertEquals(0f, scrolled())
    }

    @Composable
    private fun Page(dark: Boolean, scrollToTop: Int = 0) {
        TatrakTheme(darkTheme = dark) {
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            SettingsPage(
                null,
                {},
                { settingsSections(context) {} },
                {},
                scrollToTop = scrollToTop,
                searchIndex = { settingsSearchIndex(context, it) { _, _ -> } },
            )
        }
    }

    private fun search() = compose.onNodeWithContentDescription(context.getString(R.string.search))

    private fun type(query: String) {
        search().performClick()
        compose.onNode(hasSetTextAction()).performTextInput(query)
    }

    @Test
    fun backClosesTheSearchFirst() {
        compose.setContent { Page(dark = false) }
        assertFalse(back!!.hasEnabledCallbacks())
        type("wallp")
        compose.onNodeWithText("Wallpaper").assertIsDisplayed()
        compose.runOnIdle { back!!.onBackPressed() }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.pref_privacy)).assertIsDisplayed()
        assertFalse(back!!.hasEnabledCallbacks())
    }

    @Test
    fun theQueryOutlivesARotation() {
        val restore = StateRestorationTester(compose)
        restore.setContent { Page(dark = false) }
        type("wallp")
        restore.emulateSavedInstanceStateRestore()
        compose.onNode(hasSetTextAction()).assertExists()
        compose.onNodeWithText("Wallpaper").assertIsDisplayed()
    }

    private fun looks(dark: Boolean, name: String) {
        compose.setContent { Page(dark) }
        type("not")
        compose.onAllNodesWithText("Notifications").onFirst().assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/settings_search_$name.png")
        compose.onNode(hasSetTextAction()).performTextReplacement("zzz")
        compose.onNodeWithText(context.getString(R.string.tatrak_new_chat_nothing_found)).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/settings_search_nothing_$name.png")
    }

    @Test fun light() = looks(dark = false, "light")

    @Test @Config(qualifiers = "+night") fun dark() = looks(dark = true, "dark")

    @Test
    @Config(qualifiers = "+ru")
    fun inRussian() {
        compose.setContent { Page(dark = false) }
        type("цвет")
        compose.onNodeWithText("Цвет акцента").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/settings_search_ru.png")
    }
}
