package am.cyberhayq.chat.ui.onboarding

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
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
class OnboardingScenesTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun scrambleKeepsTheLengthAndChangesEveryCharacterAtTheEnd() {
        val text = "Hi! See you at 0600"
        assertEquals(text, scramble(text, 0f))
        val stored = scramble(text, 1f)
        assertEquals(text.length, stored.length)
        assertTrue(text.indices.all { text[it] != stored[it] })
        assertEquals(stored, scramble(text, 1f))
    }

    /** Middle frames: address typed and message on its way, the copy coming out, sorted tab, the chat filling up, file on its way. */
    @Test fun phone() = capture(OnboardingPage.NO_PHONE, 0.7f)

    @Test fun encrypted() = capture(OnboardingPage.ENCRYPTED, 0.42f)

    @Test fun order() = capture(OnboardingPage.ORDER, 0.38f)

    @Test fun looks() = capture(OnboardingPage.LOOKS, 0.5f)

    @Test fun backup() = capture(OnboardingPage.BACKUP, 0.3f)

    @Test
    fun playingTheScenesLeavesThePreferencesAlone() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext<Context>())
        val before = HashMap(preferences.all)
        val progress = mutableFloatStateOf(0f)
        val page = mutableStateOf(OnboardingPage.NO_PHONE)
        compose.setContent { TatrakTheme { OnboardingScene(page.value, { progress.floatValue }) } }
        for (next in OnboardingPage.entries) for (step in 0..20) {
            compose.runOnIdle {
                page.value = next
                progress.floatValue = step / 20f
            }
            compose.waitForIdle()
        }
        assertEquals(before, HashMap(preferences.all))
    }

    private fun capture(page: OnboardingPage, at: Float, name: String = page.name.lowercase()) {
        compose.setContent {
            TatrakTheme(darkTheme = false) { OnboardingScene(page, { at }, Modifier.size(360.dp, 400.dp)) }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tour_scene_$name.png")
    }
}
