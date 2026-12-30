package am.cyberhayq.chat.ui.choosecontact

import org.junit.Assert.assertTrue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.AnnotatedString
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChooseContactScreenshotTest {

    @get:Rule val compose = createComposeRule()

    /** Records what the screen asks for. */
    private open class Recorder : ChooseContactActions {
        val calls = ArrayList<String>()

        override fun back() {}

        override fun search(needle: String) {
            calls += "search:$needle"
        }

        override fun searchDone() {}

        override fun pick(key: String) {
            calls += "pick:$key"
        }

        override fun toggle(jid: String, key: String?) {
            calls += "toggle:$jid"
        }

        override fun clearSelection() {
            calls += "clear"
        }

        override fun fab() {
            calls += "fab"
        }

        override fun cachedAvatar(key: String, sizePx: Int): Bitmap? = null

        // a generated picture for one contact, letters for the others
        override suspend fun avatar(key: String, sizePx: Int): Bitmap? =
            if (!key.endsWith("mallory@example.org")) null
            else Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawColor(0xFF7E57C2.toInt()) }
    }

    private fun entry(jid: String, name: String) = ChooseContactEntry("acc/$jid", jid, name, AnnotatedString(jid))

    private val contacts =
        listOf(
            entry("alice@example.org", "Alice"),
            entry("bob@example.net", "Bob Builder"),
            entry("carol@example.org", "Carol"),
            entry("mallory@example.org", "Mallory"),
        )

    private val single = ChooseContactState(title = "Choose Contact", showEnterJid = true, contacts = contacts, loaded = true)

    private val multi =
        ChooseContactState(
            title = "Invite Contact",
            multiple = true,
            showEnterJid = true,
            contacts = contacts,
            selected = listOf(ChosenContact("bob@example.net", "Bob Builder"), ChosenContact("mallory@example.org", "Mallory")),
            loaded = true,
        )

    private fun show(state: ChooseContactState, actions: ChooseContactActions = Recorder(), dark: Boolean = false, search: String? = null) =
        compose.setContent { TatrakTheme(darkTheme = dark) { ChooseContactScreen(state, actions, search) } }

    @Test
    fun singleMode() {
        val actions = Recorder()
        show(single, actions)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/choose_contact_single.png")
        compose.onNodeWithText("Carol").performClick()
        compose.onNodeWithContentDescription("Enter Contact").performClick()
        assertEquals(listOf("search:", "pick:acc/carol@example.org", "fab"), actions.calls)
    }

    @Test
    fun multiModeWithChips() {
        show(multi)
        compose.onNodeWithText("2 contacts selected").assertExists()
        compose.onNodeWithContentDescription("Next").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/choose_contact_multi.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun multiModeDark() {
        show(multi, dark = true)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/choose_contact_multi_dark.png")
    }

    @Test
    fun emptySearch() {
        show(single.copy(contacts = emptyList()), search = "zzz")
        compose.onNodeWithText("Nothing found").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/choose_contact_nothing_found.png")
    }

    @Test
    fun noContactsAndNoEnterJid() {
        show(ChooseContactState(title = "Choose Contacts", multiple = true, loaded = true))
        compose.onNodeWithText("No contacts").assertExists()
        // nothing picked and no enter-address: no FAB
        compose.onNodeWithContentDescription("Enter Contact").assertDoesNotExist()
        compose.onNodeWithContentDescription("Next").assertDoesNotExist()
    }

    /** Adding from the search clears it; removing a picked row or a chip does not touch the search. */
    @Test
    fun multiModeTaps() {
        val actions = Recorder()
        show(multi, actions, search = "a")
        compose.onNodeWithText("Alice").performClick()
        compose.onNodeWithText("Carol").performClick()
        compose.onNodeWithContentDescription("Remove Mallory").performClick()
        compose.onNodeWithContentDescription("Next").performClick()
        assertEquals(
            listOf("search:a", "toggle:alice@example.org", "search:", "toggle:carol@example.org", "toggle:mallory@example.org", "fab"),
            actions.calls,
        )
    }

    /** System Back closes the search first, then drops the picks, as the classic action mode did. */
    @Test
    fun backClosesSearchThenDropsPicks() {
        val actions = Recorder()
        var back: OnBackPressedDispatcher? = null
        compose.setContent {
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            TatrakTheme { ChooseContactScreen(multi, actions, "a") }
        }
        compose.runOnIdle { back!!.onBackPressed() }
        compose.runOnIdle { back!!.onBackPressed() }
        compose.runOnIdle { assertEquals(listOf("search:a", "search:", "clear"), actions.calls) }
    }

    /** The first picked contact's chip pushes the list down gradually, and the last one's removal lets it back up. */
    @Test
    fun chipsMoveTheList() {
        var state by mutableStateOf(multi.copy(selected = emptyList()))
        compose.setContent { TatrakTheme(darkTheme = false) { ChooseContactScreen(state, Recorder(), null) } }
        fun top() = compose.onNodeWithText("Alice", useUnmergedTree = true).getUnclippedBoundsInRoot().top
        val plain = top()
        compose.mainClock.autoAdvance = false
        state = multi
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        val half = top()
        compose.mainClock.advanceTimeBy(1_000)
        val full = top()
        assertTrue("$plain < $half < $full", plain < half && half < full)
        state = multi.copy(selected = emptyList())
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        assertTrue("$plain < ${top()} < $full", top() > plain && top() < full)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(plain, top())
    }
}
