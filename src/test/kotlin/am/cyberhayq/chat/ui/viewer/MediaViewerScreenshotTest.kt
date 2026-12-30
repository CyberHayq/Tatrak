package am.cyberhayq.chat.ui.viewer

import am.cyberhayq.chat.ui.theme.TatrakTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.isPopup
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.MediaViewerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
class MediaViewerScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private object Fake : ViewerActions {
        override fun close() {}

        override fun share(key: String) {}

        override fun save(key: String) {}

        override fun openWith(key: String) {}

        override fun canSave(key: String) = true

        override suspend fun info(key: String) = ViewerInfo("Juliet Capulet", "30 Oct 2026, 18:42")

        override suspend fun image(key: String, maxPx: Int): ViewerImage? =
            if (key == "gone") null
            else ViewerImage.Still(
                Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(if (key == "v") 0xFF6FA8DC.toInt() else 0xFF93C47D.toInt())
                    Canvas(this).drawCircle(200f, 150f, 90f, Paint().apply { color = 0xFFFFD966.toInt() })
                }
            )

        override fun videoFile(key: String): java.io.File? = null
    }

    private val items = listOf(ViewerItem("a"), ViewerItem("b"), ViewerItem("v", video = true))

    @Test
    fun photo() {
        compose.setContent { TatrakTheme(darkTheme = true) { MediaViewerScreen(ViewerState(items, start = 1), Fake) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/viewer_photo.png")
    }

    private val spinner = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    /** The chat's own preview takes the spinner's place as soon as the service that has it is bound. */
    @Test
    fun thePreviewShowsOnceTheServiceIsBound() {
        val bound = mutableStateOf(false)
        val actions = object : ViewerActions by Fake {
            override suspend fun image(key: String, maxPx: Int): ViewerImage? = kotlinx.coroutines.awaitCancellation()

            override fun preview(key: String) = if (bound.value) Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888) else null
        }
        compose.setContent { TatrakTheme(darkTheme = true) { MediaViewerScreen(ViewerState(listOf(ViewerItem("a"))), actions) } }
        compose.onNode(spinner).assertExists()
        compose.runOnIdle { bound.value = true }
        compose.waitForIdle()
        compose.onNode(spinner).assertDoesNotExist()
    }

    /** The gallery grows round the open photo: it stays on screen instead of loading again. */
    @Test
    fun theOpenPhotoStaysWhenTheGalleryLoads() {
        var loads = 0
        val actions = object : ViewerActions by Fake {
            override suspend fun image(key: String, maxPx: Int): ViewerImage? =
                if (key == "b" && loads++ > 0) kotlinx.coroutines.awaitCancellation() else Fake.image(key, maxPx)
        }
        val state = mutableStateOf(ViewerState(listOf(ViewerItem("b"))))
        compose.setContent { TatrakTheme(darkTheme = true) { MediaViewerScreen(state.value, actions) } }
        compose.waitForIdle()
        compose.runOnIdle { state.value = ViewerState(items, start = 1) }
        compose.waitForIdle()
        compose.onNode(spinner).assertDoesNotExist()
    }

    @Test
    fun failed() {
        compose.setContent {
            TatrakTheme(darkTheme = true) { MediaViewerScreen(ViewerState(listOf(ViewerItem("gone")), start = 0), Fake) }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/viewer_failed.png")
    }

    @Test
    fun video() {
        compose.setContent { TatrakTheme(darkTheme = true) { MediaViewerScreen(ViewerState(items, start = 1), Fake) } }
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/viewer_video.png")
    }

    @Test
    fun autoplayOnlyOnEntry() {
        val attempts = mutableListOf<String>()
        val actions = object : ViewerActions by Fake {
            override fun videoFile(key: String): java.io.File? {
                attempts.add(key)
                return null // playback fails, never retry during this visit
            }
        }
        val opened = ViewerItem("v", video = true)
        val state = mutableStateOf(ViewerState(listOf(opened)))
        val restoration = StateRestorationTester(compose)
        restoration.setContent { TatrakTheme(darkTheme = true) { MediaViewerScreen(state.value, actions) } }
        compose.runOnIdle { state.value = ViewerState(listOf(items.first(), opened, ViewerItem("w", video = true)), start = 1) }
        compose.waitForIdle()
        fun next() = compose.onRoot().performTouchInput { swipeLeft() }
        fun back() = compose.onRoot().performTouchInput { swipeRight() }
        next()
        restoration.emulateSavedInstanceStateRestore()
        back()
        compose.runOnIdle { assertEquals(listOf("v"), attempts) }
        val context = ApplicationProvider.getApplicationContext<Application>()
        VideoAutoplay.set(context, true)
        try {
            compose.waitForIdle()
            next()
            compose.waitForIdle()
            restoration.emulateSavedInstanceStateRestore()
            back()
            compose.runOnIdle { assertEquals(listOf("v", "w", "v"), attempts) }
        } finally {
            VideoAutoplay.set(context, false)
        }
    }

    /** Issue #30: the bar with the speed, and both double-tap hints while they show. */
    @Test
    fun videoBar() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TatrakTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    SkipHint(-10_000)
                    SkipHint(10_000)
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        VideoBar(true, 83_000, 245_000, 0.34f, 1.5f, {}, {}, {}, {}, { false })
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/viewer_video_bar.png")
    }

    /** Issue #30: the speed opens a list with the current speed checked; a pick reports its speed and closes the list. */
    @Test
    fun speedMenu() {
        val picked = mutableListOf<Float>()
        compose.setContent {
            TatrakTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        VideoBar(true, 83_000, 245_000, 0.34f, 1.5f, {}, {}, {}, { picked += it }, { false })
                    }
                }
            }
        }
        val button = compose.onNodeWithContentDescription("Playback speed: 1.5×")
        assertEquals(Role.DropdownList, button.fetchSemanticsNode().config[SemanticsProperties.Role])
        button.performClick()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/viewer_video_speed_menu.png")
        val labels =
            compose.onAllNodes(hasClickAction() and hasAnyAncestor(isPopup())).fetchSemanticsNodes().map {
                it.config[SemanticsProperties.Text].joinToString()
            }
        assertEquals(listOf("0.5×", "1×", "1.5×", "2×"), labels)
        for (s in SPEEDS) {
            val selected = compose.onNode(hasText(speedLabel(s)) and hasAnyAncestor(isPopup())).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false }
            assertEquals(s == 1.5f, selected)
        }
        compose.onNode(hasText("0.5×") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()
        assertEquals(listOf(0.5f), picked)
        compose.onNode(isPopup()).assertDoesNotExist()
    }

    /** Issue #30: a video the phone's player rejects says so and still offers another app. */
    @Test
    fun videoUnsupported() {
        compose.setContent {
            TatrakTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(Color.Black)) { LoadFailed(R.string.tatrak_viewer_video_unsupported) {} }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/viewer_video_unsupported.png")
    }

    /** Codex review of issue #30: the tap zones are physical, so in RTL the hints stay on their side too. */
    @Test
    fun backHintStaysLeftInRtl() = assertHintSide(-10_000, R.string.tatrak_viewer_skip_back, left = true)

    @Test
    fun aheadHintStaysRightInRtl() = assertHintSide(10_000, R.string.tatrak_viewer_skip_ahead, left = false)

    private fun assertHintSide(by: Int, text: Int, left: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TatrakTheme(darkTheme = true) { Box(Modifier.fillMaxSize()) { SkipHint(by) } }
            }
        }
        val hint = compose.onNodeWithText(ApplicationProvider.getApplicationContext<Application>().getString(text)).getBoundsInRoot()
        val middle = compose.onRoot().getBoundsInRoot().right / 2
        assertEquals(left, hint.right < middle)
        assertEquals(!left, hint.left > middle)
    }

    /** TalkBack's double tap activates the focused control, so the jumps are custom actions on the seek bar. */
    @Test
    fun talkBackJumps() {
        val skips = mutableListOf<Int>()
        compose.setContent {
            TatrakTheme(darkTheme = true) {
                VideoBar(true, 83_000, 245_000, 0.34f, 1f, {}, {}, {}, {}, { skips += it; true })
            }
        }
        val actions =
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
        val context = ApplicationProvider.getApplicationContext<Application>()
        compose.runOnIdle {
            actions.first { it.label == context.getString(R.string.tatrak_viewer_skip_back) }.action()
            actions.first { it.label == context.getString(R.string.tatrak_viewer_skip_ahead) }.action()
        }
        assertEquals(listOf(-10_000, 10_000), skips)
    }

    /** Only a format the phone cannot play says so; a dead media server, I/O or a damaged stream stays generic. */
    @Test
    fun playerErrors() {
        val unsupported = R.string.tatrak_viewer_video_unsupported
        val generic = R.string.tatrak_viewer_load_failed
        assertEquals(unsupported, videoError(false, MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_UNSUPPORTED))
        assertEquals(unsupported, videoError(false, MediaPlayer.MEDIA_ERROR_UNKNOWN, Int.MIN_VALUE))
        assertEquals(generic, videoError(true, MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_UNSUPPORTED))
        assertEquals(generic, videoError(false, MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0))
        assertEquals(generic, videoError(false, MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_IO))
        assertEquals(generic, videoError(false, MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_TIMED_OUT))
        assertEquals(generic, videoError(false, MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_MALFORMED))
    }

    @Test
    fun doubleTapThirds() {
        assertEquals(-10_000, skipFor(100f, 900))
        assertEquals(0, skipFor(450f, 900))
        assertEquals(10_000, skipFor(800f, 900))
        assertEquals(0, skipFor(10f, 0))
    }

    @Test
    fun speedLabels() {
        assertEquals("1×", speedLabel(1f))
        assertEquals("1.5×", speedLabel(1.5f))
        assertEquals("0.5×", speedLabel(0.5f))
        assertEquals("2×", speedLabel(2f))
    }

    @Test
    fun sampleSizeFitsTheLargerSide() {
        assertEquals(1, ViewerImages.sampleSize(1000, 800, 2048))
        assertEquals(2, ViewerImages.sampleSize(4000, 3000, 2048))
        assertEquals(4, ViewerImages.sampleSize(3000, 9000, 2400))
    }

    @Test
    fun onlyPhotosAndVideosOpenInside() {
        assertTrue(MediaViewerActivity.canShow("image/jpeg"))
        assertTrue(MediaViewerActivity.canShow("image/gif"))
        assertTrue(MediaViewerActivity.canShow("video/mp4"))
        assertFalse(MediaViewerActivity.canShow("image/svg+xml"))
        assertFalse(MediaViewerActivity.canShow("application/pdf"))
        assertFalse(MediaViewerActivity.canShow("audio/ogg"))
        assertFalse(MediaViewerActivity.canShow(null))
    }
}
