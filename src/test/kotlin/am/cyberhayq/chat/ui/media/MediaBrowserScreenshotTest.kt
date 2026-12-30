package am.cyberhayq.chat.ui.media

import am.cyberhayq.chat.ui.common.assertOneSelectionBar
import am.cyberhayq.chat.ui.theme.TatrakTheme
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performTouchInput
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.BarBlur
import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import eu.siacs.conversations.R

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class MediaBrowserScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private object NoActions : MediaActions {
        override fun back() {}

        override fun open(key: String) {}

        override fun share(keys: Set<String>) {}

        override fun save(keys: Set<String>) {}

        override fun delete(keys: Set<String>) {}

        override fun canSave(keys: Set<String>) = true

        override suspend fun thumbnail(key: String, sizePx: Int): Bitmap? =
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
                eraseColor(listOf(0xFF8E7CC3.toInt(), 0xFF6FA8DC.toInt(), 0xFF93C47D.toInt())[key.hashCode().mod(3)])
            }
    }

    private val state =
        MediaState(
            items =
                (1..8).map { MediaItem("m$it", MediaTab.MEDIA, "IMG_$it.jpg", "", R.drawable.ic_image_48dp, video = it == 2, thumbnail = true) } +
                    listOf(
                        MediaItem("f1", MediaTab.FILES, "report.pdf", "1.2 MB · 30.10.26", R.drawable.ic_description_48dp),
                        MediaItem("f2", MediaTab.FILES, "photos.zip", "34 MB · 12.10.26", R.drawable.ic_archive_48dp),
                    ),
            loaded = true,
        )

    @Test
    fun grid() {
        compose.setContent { TatrakTheme(darkTheme = false) { MediaBrowserScreen(state, NoActions) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/media.png")
    }

    /** A preview in memory is there on the first frame, with no icon flashing before it. */
    @Test
    fun aCachedPreviewShowsAtOnce() {
        val asked = mutableListOf<String>()
        val actions = object : MediaActions by NoActions {
            override suspend fun thumbnail(key: String, sizePx: Int): Bitmap? = kotlinx.coroutines.awaitCancellation()

            override fun cachedThumbnail(key: String, sizePx: Int) =
                Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }.also { asked += key }
        }
        compose.setContent { TatrakTheme(darkTheme = false) { MediaBrowserScreen(state, actions) } }
        val shot = compose.onRoot().captureToImage().toPixelMap()
        // the middle of the first cell
        assertEquals(androidx.compose.ui.graphics.Color.Red, shot[shot.width / 6, shot.height / 4])
        assertTrue(asked.isNotEmpty())
    }

    /** A swipe left moves from the media grid to the file list. */
    @Test
    fun swipeToFiles() {
        compose.setContent { TatrakTheme(darkTheme = false) { MediaBrowserScreen(state, NoActions) } }
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("report.pdf").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/media_swiped_files.png")
    }

    /** The drawer's browser of all chats: its own title, each file row names its chat. */
    @Test
    fun allChatsFiles() {
        val all =
            MediaState(
                items = listOf(MediaItem("f1", MediaTab.FILES, "report.pdf", "1.2 MB · 30.10.26 · Work", R.drawable.ic_description_48dp)),
                loaded = true,
                allChats = true,
            )
        compose.setContent { TatrakTheme(darkTheme = false) { MediaBrowserScreen(all, NoActions) } }
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("1.2 MB · 30.10.26 · Work").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/media_all_chats_files.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun emptyDark() {
        compose.setContent { TatrakTheme(darkTheme = true) { MediaBrowserScreen(MediaState(loaded = true), NoActions) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/media_empty_dark.png")
    }

    /** Floating bars (Glass): the top bar in a capsule over the list; frosted with the rows scrolled under it. */
    @Test
    fun floatingLight() = floating(dark = false, BarBlur.OFF, "media_floating_light")

    @Test
    @Config(qualifiers = "+night")
    fun floatingDark() = floating(dark = true, BarBlur.OFF, "media_floating_dark")

    @Test
    fun floatingFrosted() = floating(dark = false, BarBlur.FROSTED, "media_floating_frosted", scrolled = true)

    private fun floating(dark: Boolean, blur: BarBlur, file: String, scrolled: Boolean = false) {
        compose.setContent {
            TatrakTheme(darkTheme = dark, style = TatrakStyle.GLASS, barBlur = blur) { MediaBrowserScreen(if (scrolled) state.copy(items = (1..30).map { MediaItem("m$it", MediaTab.MEDIA, "IMG_$it.jpg", "", R.drawable.ic_image_48dp, thumbnail = true) }) else state, NoActions) }
        }
        if (scrolled) {
            compose.onRoot().performTouchInput { swipeUp(startY = centerY + 300f, endY = centerY - 100f, durationMillis = 800) }
            compose.waitForIdle()
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$file.png")
    }

    /** Selecting: the close button, the count and the actions share one bar. */
    @Test
    fun floatingSelectionIsOneBar() {
        compose.setContent {
            TatrakTheme(darkTheme = true, style = TatrakStyle.TELEGRAM, floatingBars = true, barBlur = BarBlur.OFF) { MediaBrowserScreen(state, NoActions) }
        }
        compose.onRoot().performTouchInput { longClick(Offset(60.dp.toPx(), 200.dp.toPx())) }
        compose.assertOneSelectionBar("Back", "Share")
    }

    /** Selected items are acted on from a bar, as in the chat list: its buttons keep their glass, a page's title has none. */
    @Test
    fun floatingSelectionKeepsItsGlass() {
        compose.setContent {
            TatrakTheme(darkTheme = true, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) { MediaBrowserScreen(state, NoActions) }
        }
        val page = circleEdge()
        compose.onRoot().performTouchInput { longClick(Offset(60.dp.toPx(), 200.dp.toPx())) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/media_floating_selection.png")
        compose.onNodeWithText("1").assertIsDisplayed()
        val selection = circleEdge()
        assertTrue("page $page, selection $selection", page < 6 && selection >= 6)
    }

    /** The sharpest step in the column between the first button's circle and its icon, within the bar. */
    private fun circleEdge(): Int {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val x = (image.width * 0.035f).toInt()
        return (1 until image.height / 14).maxOf { y -> abs(Color.green(image.getPixel(x, y - 1)) - Color.green(image.getPixel(x, y))) }
    }

    /** A picked photo shrinks to its frame and the title gives way to the selection bar, both gradually. */
    @Test
    fun selectionMovesIn() {
        val red = object : MediaActions by NoActions {
            override fun cachedThumbnail(key: String, sizePx: Int) =
                Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }

            override suspend fun thumbnail(key: String, sizePx: Int): Bitmap? = cachedThumbnail(key, sizePx)
        }
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { MediaBrowserScreen(state, red) } }
        // red pixels from the first cell's left edge along its middle: the picture's own margin
        fun margin(): Int {
            val map = compose.onRoot().captureToImage().toPixelMap()
            val y = with(compose.density) { 200.dp.roundToPx() }
            return (0 until map.width).first { map[it, y] == androidx.compose.ui.graphics.Color.Red }
        }
        assertEquals(0, margin())
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { longClick(Offset(60.dp.toPx(), 200.dp.toPx())) }
        compose.mainClock.advanceTimeBy(100)
        val half = margin()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_media_selecting.png")
        compose.mainClock.advanceTimeBy(1_000)
        val full = margin()
        assertTrue("0 < $half < $full", half in 1 until full)
        compose.onNodeWithText("1").assertIsDisplayed()
    }
}
