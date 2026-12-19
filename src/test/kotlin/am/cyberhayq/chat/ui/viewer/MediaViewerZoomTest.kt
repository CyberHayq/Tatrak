package am.cyberhayq.chat.ui.viewer

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * A pan of a zoomed photo that reaches the side edge midway stops there; a new drag from the edge turns the page.
 * A playing video zooms with the same gestures (issue #30).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class MediaViewerZoomTest {
    @get:Rule val compose = createComposeRule()

    private object Fake : ViewerActions {
        override fun close() {}

        override fun share(key: String) {}

        override fun save(key: String) {}

        override fun openWith(key: String) {}

        override fun canSave(key: String) = true

        override suspend fun info(key: String) = ViewerInfo("title-$key", "")

        override suspend fun image(key: String, maxPx: Int): ViewerImage? =
            ViewerImage.Still(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888))

        override fun videoFile(key: String): java.io.File? = null
    }

    private fun panLeft(steps: Int) {
        compose.onRoot().performTouchInput {
            down(center)
            repeat(steps) {
                moveBy(Offset(-60f, 0f))
                advanceEventTime(16)
            }
            up()
        }
        compose.mainClock.advanceTimeBy(2000)
        compose.waitForIdle()
    }

    @Test
    fun panReachingTheEdgeKeepsThePage() {
        val items = listOf(ViewerItem("a"), ViewerItem("b"), ViewerItem("c"))
        compose.setContent { TatrakTheme(darkTheme = true) { MediaViewerScreen(ViewerState(items, start = 1), Fake) } }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { doubleClick(center) }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        // 2.5x on a 1233 px wide page leaves 925 px of pan to the edge; 1500 px overshoots it midway
        panLeft(25)
        compose.onNodeWithText("title-b").assertExists()
        panLeft(10)
        compose.onNodeWithText("title-c").assertExists()
    }

    private val jumps = mutableListOf<Int>()
    private val seeks = mutableListOf<Float>()
    private var taps = 0

    /** The production video page layout with a plain box for the picture and the real bar. */
    private fun videoPage() {
        compose.setContent {
            TatrakTheme(darkTheme = true) {
                VideoGestures(
                    current = true,
                    onTap = { taps++ },
                    dismiss = Dismiss({}, {}, {}),
                    onSkip = { jumps += it; true },
                    video = { Box(Modifier.fillMaxSize().testTag("video")) },
                ) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp)) {
                        VideoBar(true, 83_000, 245_000, 0.34f, 1f, {}, { seeks += it }, {}, {}, { false })
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun doubleTapAt(fraction: Float) {
        compose.onRoot().performTouchInput { doubleClick(Offset(width * fraction, height * 0.4f)) }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
    }

    private fun video() = compose.onNodeWithTag("video").getBoundsInRoot()

    private fun full() = compose.onRoot().getBoundsInRoot().width

    /** Issue #30: unzoomed, the side thirds jump and the middle zooms; zoomed, a double tap goes back to fit, no jump. */
    @Test
    fun videoDoubleTapJumpsOrZooms() {
        videoPage()
        doubleTapAt(0.1f)
        doubleTapAt(0.9f)
        assertEquals(listOf(-10_000, 10_000), jumps)
        assertEquals(full(), video().width)

        doubleTapAt(0.5f)
        assertTrue(video().width > full() * 2)

        doubleTapAt(0.9f)
        assertEquals(listOf(-10_000, 10_000), jumps)
        assertEquals(full(), video().width)
    }

    /** Codex review of #30: on a zoomed video the seek bar still seeks without panning, and a shaky tap still toggles the bars. */
    @Test
    fun zoomedVideoKeepsTheBarAndTaps() {
        videoPage()
        doubleTapAt(0.5f)
        val zoomed = video()
        assertTrue(zoomed.width > full() * 2)

        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).performTouchInput {
            swipe(center, centerRight - Offset(20f, 0f), 300)
        }
        compose.waitForIdle()
        assertTrue(seeks.isNotEmpty())
        assertEquals(zoomed, video())

        compose.onRoot().performTouchInput {
            down(Offset(width / 2f, height * 0.4f))
            moveBy(Offset(4f, 3f))
            up()
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        assertEquals(1, taps)
        assertEquals(zoomed, video())
    }

    /** Codex review of #30: a swipe-down cut short when the page's gestures go away (playback failed) puts the page back, not closes. */
    @Test
    fun dismissCutShortPutsThePageBack() {
        var show by mutableStateOf(true)
        var released = 0
        var cancelled = 0
        compose.setContent {
            if (show) {
                Gestures(zoomable = true, current = true, onTap = {}, dismiss = Dismiss({}, { released++ }, { cancelled++ })) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        compose.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, 200f))
            up()
        }
        compose.waitForIdle()
        assertEquals(1, released)
        compose.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, 200f))
            advanceEventTime(16)
            moveBy(Offset(0f, 100f))
        }
        compose.runOnIdle { show = false }
        compose.waitForIdle()
        assertEquals(1, cancelled)
        assertEquals(1, released)
    }
}
