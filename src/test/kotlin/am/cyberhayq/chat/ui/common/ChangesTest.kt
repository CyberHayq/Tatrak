package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.chat.panelProgress
import am.cyberhayq.chat.ui.chat.panelSlide
import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The shared pieces of motion ([ChangeVisibility], [reorderShift], [panelSlide]): half way, at the end, and dead to touches on the way out. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChangesTest {
    @get:Rule val compose = createComposeRule()

    /** A row that moved one place is drawn where it was and slides to its new place; the held one follows the finger and slides home from there. */
    @Test
    fun reorderedRowsSlide() {
        var index by mutableIntStateOf(0)
        var held by mutableStateOf(false)
        var finger by mutableFloatStateOf(0f)
        var shift = { 0f }
        compose.setContent { shift = reorderShift(index, 100f, held) { finger } }
        compose.mainClock.autoAdvance = false
        index = 1
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(-100f, shift(), 40f)
        compose.mainClock.advanceTimeBy(60)
        assertTrue("${shift()}", shift() > -100f && shift() < 0f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0f, shift(), 0f)

        held = true
        finger = 37f
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(37f, shift(), 0f)
        held = false
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(48)
        assertTrue("${shift()}", shift() > 0f && shift() < 37f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0f, shift(), 0f)
    }

    /** What closes keeps its last text while it shrinks, and a tap on it does nothing. */
    @Test
    fun theLastValueShrinksAway() {
        var value by mutableStateOf<String?>("Alice")
        var taps = 0
        compose.setContent {
            Box(Modifier.testTag("bar")) { ChangeVisibility(value) { Box(Modifier.size(100.dp).clickable { taps++ }) { Text(it) } } }
        }
        val bar = compose.onNodeWithTag("bar")
        val tap = { compose.onRoot().performTouchInput { down(center); up() } }
        fun height() = bar.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        tap()
        compose.runOnIdle { assertEquals(1, taps) }
        compose.mainClock.autoAdvance = false
        value = null
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        assertTrue("${height()}", height() > 0.dp && height() < 100.dp)
        // TalkBack does not read it any more
        compose.onNodeWithText("Alice").assertDoesNotExist()
        bar.performTouchInput { down(center); up() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, taps)
        assertEquals(0.dp, height())
    }

    private fun panel(atOnce: Boolean): Pair<() -> Float, (Boolean) -> Unit> {
        var shown by mutableStateOf(false)
        compose.setContent { Box(Modifier.testTag("panel").panelSlide(panelProgress(shown) { atOnce })) { Box(Modifier.size(100.dp)) } }
        compose.mainClock.autoAdvance = false
        return { compose.onNodeWithTag("panel").getUnclippedBoundsInRoot().let { (it.bottom - it.top).value } } to { shown = it }
    }

    /** The emoji panel without a keyboard slides up and down. */
    @Test
    fun thePanelSlides() {
        val (height, show) = panel(atOnce = false)
        assertEquals(0f, height(), 0f)
        show(true)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(120)
        assertTrue("${height()}", height() > 0f && height() < 100f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(100f, height(), 0.5f)
        show(false)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(120)
        assertTrue("${height()}", height() > 0f && height() < 100f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0f, height(), 0f)
    }

    /** Over the keyboard it is there at once: the keyboard slides over it. */
    @Test
    fun thePanelOverTheKeyboardDoesNotSlide() {
        val (height, show) = panel(atOnce = true)
        show(true)
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(100f, height(), 0.5f)
    }
}
