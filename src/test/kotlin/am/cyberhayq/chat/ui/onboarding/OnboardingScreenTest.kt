package am.cyberhayq.chat.ui.onboarding

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import org.junit.Assert.assertEquals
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
class OnboardingScreenTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var finished = 0

    private fun show(tour: OnboardingTour, dark: Boolean = false) =
        compose.setContent { TatrakTheme(darkTheme = dark) { OnboardingScreen(tour) { finished++ } } }

    private fun text(id: Int) = compose.onNodeWithText(compose.activity.getString(id))

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun theButtonWalksThroughAllPagesAndFinishesOnTheLast() {
        show(OnboardingTour.NEW)
        for (page in OnboardingPage.entries) {
            text(page.title).assertIsDisplayed()
            assertEquals(0, finished)
            text(if (page == OnboardingPage.BACKUP) R.string.tatrak_onboarding_start else R.string.next).performClick()
        }
        compose.waitForIdle()
        assertEquals(1, finished)
    }

    @Test fun existingUsersSeeFourPagesUnderALineThatNamesTheTour() =
        walk(OnboardingTour.EXISTING, OnboardingPage.ENCRYPTED, OnboardingPage.LOOKS, OnboardingPage.REPLY, OnboardingPage.ORDER)

    @Test fun whoSawTheOldTourSeesTheChoices() =
        walk(OnboardingTour.CHOICES, OnboardingPage.LOOKS, OnboardingPage.REPLY, OnboardingPage.ORDER)

    private fun walk(tour: OnboardingTour, vararg pages: OnboardingPage) {
        show(tour)
        text(R.string.tatrak_onboarding).assertIsDisplayed()
        for (page in pages) {
            text(page.title).assertIsDisplayed()
            assertEquals(0, finished)
            text(if (page == pages.last()) R.string.done else R.string.next).performClick()
        }
        compose.waitForIdle()
        assertEquals(1, finished)
    }

    @Test
    fun skipFinishesFromTheFirstPage() {
        show(OnboardingTour.NEW)
        text(R.string.skip).performClick()
        compose.waitForIdle()
        assertEquals(1, finished)
    }

    @Test
    fun aDoubleTapMovesOnOnce() {
        show(OnboardingTour.EXISTING)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        text(R.string.next).performClick()
        compose.mainClock.advanceTimeBy(250) // still scrolling; the button may already say Done
        val next = compose.activity.getString(R.string.next)
        val done = compose.activity.getString(R.string.done)
        compose.onNode(hasText(next) or hasText(done)).performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        text(R.string.tatrak_onboarding_looks_title).assertIsDisplayed()
        assertEquals(0, finished)
    }

    @Test
    fun aTapRightAfterBackFromTheLastPageDoesNotFinish() {
        show(OnboardingTour.EXISTING)
        repeat(3) { text(R.string.next).performClick() }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        back()
        val next = hasText(compose.activity.getString(R.string.next))
        // the page has just begun to scroll: the button still says Done
        compose.mainClock.advanceTimeBy(32)
        text(R.string.done).performClick()
        back()
        compose.mainClock.advanceTimeUntil { compose.onAllNodes(next).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(next).performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0, finished)
        text(R.string.tatrak_onboarding_order_title).assertIsDisplayed()
    }

    @Test
    fun backGoesToThePreviousPageAndThenClosesWithoutFinishingTheTour() {
        show(OnboardingTour.NEW)
        text(R.string.next).performClick()
        text(R.string.tatrak_onboarding_encrypted_title).assertIsDisplayed()
        back()
        text(R.string.tatrak_onboarding_phone_title).assertIsDisplayed()
        back()
        compose.waitForIdle()
        assertEquals(0, finished)
        assertTrue(compose.activity.isFinishing)
    }

    @Test fun lastFramesByDay() = captureAll(dark = false, name = "day")

    @Test fun lastFramesByNight() = captureAll(dark = true, name = "night")

    private fun captureAll(dark: Boolean, name: String) {
        show(OnboardingTour.SETTINGS, dark)
        OnboardingPage.entries.forEachIndexed { index, page ->
            compose.waitForIdle() // the scene has played
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/tour_${index + 1}_$name.png")
            if (page != OnboardingPage.BACKUP) text(R.string.next).performClick()
        }
    }

    /** The longest texts on a small screen with a large font: the button stays in view. */
    @Test
    @Config(qualifiers = "ru-w320dp-h533dp-xhdpi")
    fun smallScreenWithALargeFont() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) {
                TatrakTheme(darkTheme = false) { OnboardingScreen(OnboardingTour.EXISTING) {} }
            }
        }
        text(R.string.next).assertIsDisplayed()
        text(R.string.skip).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tour_small_large_font.png")
    }

    @Test
    fun rightToLeft() {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TatrakTheme(darkTheme = false) { OnboardingScreen(OnboardingTour.NEW) {} }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tour_rtl.png")
    }
}
