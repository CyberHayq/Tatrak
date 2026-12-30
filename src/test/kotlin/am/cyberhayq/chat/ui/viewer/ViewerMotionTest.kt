package am.cyberhayq.chat.ui.viewer

import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.CompositionLocalProvider
import org.junit.Assert.assertNotNull
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.layout.Layout
import am.cyberhayq.chat.ui.common.MediaPlaces
import am.cyberhayq.chat.ui.common.mediaPlace
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The viewer grows out of the tapped thumbnail and goes back into it; a zoomed photo glides on after a pan and a pinch springs back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ViewerMotionTest {
    @get:Rule val compose = createComposeRule()

    private val red = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }
    private var closed = 0

    private val actions = object : ViewerActions {
        override fun close() { closed++ }

        override fun share(key: String) {}

        override fun save(key: String) {}

        override fun openWith(key: String) {}

        override fun canSave(key: String) = true

        override suspend fun info(key: String) = ViewerInfo("Ani", "")

        override suspend fun image(key: String, maxPx: Int): ViewerImage? = ViewerImage.Still(red)

        override fun videoFile(key: String): java.io.File? = null
    }

    @After
    fun clear() {
        MediaPlaces.taken = null
    }

    /** At 0 the picture covers the thumbnail, cut as the thumbnail is; at 1 it is the page. */
    @Test
    fun theFlightEndsOnTheThumbnailAndOnTheScreen() {
        val bounds = Rect(100f, 300f, 300f, 500f)
        val place = MediaPlaces.Place(bounds, Rect(100f, 350f, 300f, 500f), 24f, red)
        val page = Size(1000f, 2000f)
        val start = flight(place, Offset(0f, 50f), page, 2f, 0f, 0f)
        // fitted into the page the picture is 1000x500: the 200 px height decides, the width is cut off
        assertEquals(0.4f, start.scale, 0.001f)
        assertEquals(Offset(200f - 500f, 350f - 1000f), start.move)
        assertEquals(Rect(100f, 300f, 300f, 450f), start.clip)
        assertEquals(24f, start.radius, 0f)
        val end = flight(place, Offset(0f, 50f), page, 2f, 120f, 1f)
        assertEquals(1f, end.scale, 0f)
        assertEquals(Offset(0f, 120f), end.move)
        assertEquals(Rect(0f, 870f, 1000f, 1370f), end.clip)
        assertEquals(0f, end.radius, 0f)
    }

    private var open by mutableStateOf(false)

    private fun chat(thumbnail: Boolean) {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    if (thumbnail) {
                        Image(
                            red.asImageBitmap(), null, contentScale = ContentScale.Crop,
                            modifier = Modifier.offset(40.dp, 600.dp).size(80.dp).mediaPlace("a", red, 0.dp),
                        )
                    }
                    if (open) MediaViewerScreen(ViewerState(listOf(ViewerItem("a"))), actions)
                }
            }
        }
        compose.mainClock.autoAdvance = false
    }

    private fun pixel(x: Int, y: Int): Color {
        val map = compose.onRoot().captureToImage().toPixelMap()
        val px = map.width / 411f
        return map[(x * px).toInt(), (y * px).toInt()]
    }

    @Test
    fun aPhotoGrowsOutOfItsThumbnailAndGoesBack() {
        chat(thumbnail = true)
        assertEquals(Color.Red, pixel(80, 640))
        open = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        // still in its place, and not in the middle of the screen
        assertEquals(Color.Red, pixel(80, 640))
        assertNotEquals(Color.Red, pixel(205, 445))
        compose.mainClock.advanceTimeBy(80)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_viewer_opening.png")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(Color.Red, pixel(205, 445))
        assertEquals("a", MediaPlaces.taken)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_viewer_open.png")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(112)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_viewer_closing.png")
        assertEquals(0, closed)
        assertNotEquals(Color.Red, pixel(5, 445))
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, closed)
        assertNull(MediaPlaces.taken)
    }

    /** No thumbnail on screen (it was scrolled away): it fades in, and dragged down it leaves downwards. */
    @Test
    fun aPhotoWithoutAPlaceLeavesTheWayItWasDragged() {
        chat(thumbnail = false)
        open = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(Color.Red, pixel(205, 445))
        compose.onRoot().performTouchInput {
            down(center)
            repeat(12) { moveBy(Offset(0f, 60f)) }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().performTouchInput { up() }
        // dragged 220 dp down its lower edge is at 820 dp; half way out it is already further
        assertFalse(pixel(205, 860).let { it.red > it.green + 0.1f })
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(128)
        assertTrue(pixel(205, 860).let { it.red > it.green + 0.1f })
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, closed)
    }

    private fun drag(vararg moves: Int, delay: Long, hold: Long = 0) {
        compose.onRoot().performTouchInput {
            down(center)
            moves.forEach { moveBy(Offset(0f, it.toFloat()), delay) }
            advanceEventTime(hold)
            up()
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500)
    }

    private fun opened() {
        chat(thumbnail = false)
        open = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
    }

    /** As in Signal: a short quick flick closes, down or up. */
    @Test
    fun aShortFlickCloses() {
        opened()
        drag(90, 90, 90, 90, delay = 16)
        assertEquals(1, closed)
    }

    @Test
    fun aShortFlickUpCloses() {
        opened()
        drag(-90, -90, -90, -90, delay = 16)
        assertEquals(1, closed)
    }

    /** The same way slowly, a stop before the lift and a flick back towards the middle all keep the photo, back in its place. */
    @Test
    fun aShortSlowDragAStopAndAFlickBackKeepThePhoto() {
        opened()
        drag(*IntArray(12) { 30 }, delay = 40)
        assertEquals(0, closed)
        assertEquals(Color.Red, pixel(205, 445))
        drag(90, 90, 90, 90, delay = 16, hold = 200)
        assertEquals(0, closed)
        drag(90, 90, 90, 90, 90, -90, -90, -90, delay = 16)
        assertEquals(0, closed)
        assertEquals(Color.Red, pixel(205, 445))
    }

    private fun zoomable() {
        compose.setContent {
            TatrakTheme(darkTheme = true) {
                Gestures(zoomable = true, current = true, onTap = {}, dismiss = Dismiss({}, {}, {})) { Box(Modifier.fillMaxSize().testTag("page")) }
            }
        }
        compose.mainClock.autoAdvance = false
    }

    private fun page() = compose.onNodeWithTag("page").getUnclippedBoundsInRoot()

    @Test
    fun aPannedPhotoGlidesOn() {
        zoomable()
        compose.onRoot().performTouchInput { pinch(center + Offset(-50f, 0f), center + Offset(-200f, 0f), center + Offset(50f, 0f), center + Offset(200f, 0f)) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, -40f), 16) }
            up()
        }
        compose.mainClock.advanceTimeByFrame()
        val lifted = page().top
        compose.mainClock.advanceTimeBy(2_000)
        assertTrue("${page().top} above $lifted", page().top < lifted - 5.dp)
    }

    @Test
    fun aPinchBelowTheScreenSizeComesBackSmoothly() {
        zoomable()
        // the bounds keep the size before the zoom: the left edge tells how far it shrank
        fun left() = page().left
        compose.onRoot().performTouchInput {
            down(0, center + Offset(-300f, 0f))
            down(1, center + Offset(300f, 0f))
            repeat(5) {
                updatePointerBy(0, Offset(40f, 0f))
                updatePointerBy(1, Offset(-40f, 0f))
                move()
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        val pinched = left()
        assertTrue("$pinched", pinched > 40.dp)
        compose.onRoot().performTouchInput { up(0); up(1) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80)
        assertTrue("0 < ${left()} < $pinched", left() > 0.dp && left() < pinched)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0f, left().value, 0.5f)
    }

    private var placed by mutableStateOf(true)

    /** The page of a tab that is not shown stays composed but is not placed: its thumbnail is no place to go back to. */
    @Test
    fun aThumbnailOfAHiddenTabIsNoPlace() {
        compose.setContent {
            Layout({ Box(Modifier.size(80.dp).mediaPlace("a", red, 0.dp)) }) { measurables, constraints ->
                val thumbnail = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(constraints.maxWidth, constraints.maxHeight) { if (placed) thumbnail.place(100, 100) }
            }
        }
        compose.runOnIdle { assertNotNull(MediaPlaces.find("a")) }
        placed = false
        compose.runOnIdle { assertNull(MediaPlaces.find("a")) }
        placed = true
        compose.runOnIdle { assertNotNull(MediaPlaces.find("a")) }
    }

    /** Android ends the process while the photo leaves: restored, the viewer finishes closing instead of standing open. */
    @Test
    fun aCloseSurvivesTheProcess() {
        // StateRestorationTester waits for the animation to end before it saves
        var saved by mutableStateOf<SaveableStateRegistry?>(SaveableStateRegistry(null) { true })
        compose.setContent {
            if (saved != null) CompositionLocalProvider(LocalSaveableStateRegistry provides saved) {
                TatrakTheme(darkTheme = false) { MediaViewerScreen(ViewerState(listOf(ViewerItem("a"))), actions) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        assertEquals(0, closed)
        val state = compose.runOnUiThread { saved!!.performSave().also { saved = null } }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        assertEquals("the process ended first", 0, closed)
        compose.runOnUiThread { saved = SaveableStateRegistry(state) { true } }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, closed)
    }

    private val blue = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF0000FF.toInt()) }

    /** Back while the pager still settles: neither picture flies into the other's thumbnail. */
    @Test
    fun backDuringASettleDoesNotFlyIntoAThumbnail() {
        val two = object : ViewerActions by actions {
            override suspend fun image(key: String, maxPx: Int): ViewerImage? = ViewerImage.Still(if (key == "a") red else blue)
        }
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.offset(40.dp, 600.dp).size(80.dp).mediaPlace("a", red, 0.dp))
                    Box(Modifier.offset(160.dp, 600.dp).size(80.dp).mediaPlace("b", blue, 0.dp))
                    MediaViewerScreen(ViewerState(listOf(ViewerItem("a"), ViewerItem("b"))), two)
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(-60f, 0f), 16) }
            up()
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        var flown = false
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            // the thumbnails' own boxes are empty: a picture that flew home stands there on the last frame, one without a place has faded
            if (closed == 0) flown = listOf(80, 200).any { x -> pixel(x, 640).let { it.red > it.green + 0.2f || it.blue > it.green + 0.2f } }
        }
        assertFalse("flew into a thumbnail", flown)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, closed)
    }

    /** The bars leave after a tap on the photo; a tap where a button fades out must not press it. */
    @Test
    fun theLeavingBarsTakeNoTaps() {
        var shared = 0
        val counting = object : ViewerActions by actions {
            override fun share(key: String) { shared++ }

            override fun save(key: String) { shared++ }
        }
        compose.setContent { TatrakTheme(darkTheme = false) { MediaViewerScreen(ViewerState(listOf(ViewerItem("a"))), counting) } }
        compose.waitForIdle()
        val buttons = listOf("Share", "Save").map { compose.onNodeWithContentDescription(it, substring = true, ignoreCase = true).fetchSemanticsNode().boundsInRoot.center }
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(center); up() }
        compose.waitForIdle()
        // the tap waits for a second one first; then the bars pale
        fun bright() = compose.onRoot().captureToImage().toPixelMap().let { map ->
            (-30..30).sumOf { x -> (-30..30).sumOf { y -> map[buttons[0].x.toInt() + x, buttons[0].y.toInt() + y].green.toDouble() } }
        }
        val full = bright()
        var left = 0
        while (left++ < 60 && bright() > full * 0.98) compose.mainClock.advanceTimeByFrame()
        assertTrue("the bars stay", left < 60)
        for (at in buttons) compose.onRoot().performTouchInput { down(at); up() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, shared)
    }
}
