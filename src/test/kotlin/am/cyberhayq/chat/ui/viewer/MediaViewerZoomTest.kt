package am.cyberhayq.chat.ui.viewer

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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

    /** Issue #30: unzoomed, the side thirds jump and the middle zooms; zoomed, a double tap goes back to fit, no jump. */
    @Test
    fun videoDoubleTapJumpsOrZooms() {
        val jumps = mutableListOf<Int>()
        compose.setContent {
            Gestures(
                zoomable = true,
                current = true,
                onTap = {},
                dismiss = Dismiss({}, {}),
                onDoubleTap = { p -> skipFor(p.x, 1233).also { if (it != 0) jumps += it } != 0 },
            ) {
                Box(Modifier.fillMaxSize().testTag("video"))
            }
        }
        val full = compose.onRoot().getBoundsInRoot().width
        fun doubleTapAt(x: Float) {
            compose.onRoot().performTouchInput { doubleClick(Offset(x, centerY)) }
            compose.mainClock.advanceTimeBy(1000)
            compose.waitForIdle()
        }
        fun width() = compose.onNodeWithTag("video").getBoundsInRoot().width

        doubleTapAt(100f)
        assertEquals(listOf(-10_000), jumps)
        assertEquals(full, width())

        doubleTapAt(616f)
        assertTrue(width() > full * 2)

        doubleTapAt(100f)
        assertEquals(listOf(-10_000), jumps)
        assertEquals(full, width())
    }
}
