package am.cyberhayq.chat.ui.theme

import android.app.Activity
import android.app.Application
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
// API 35 ignores the bar colour under edge-to-edge, so the colour is observable below it only
@Config(application = Application::class, sdk = [34])
class NavigationBarStyleTest {

    @get:Rule val compose = createComposeRule()

    /** Public issue #21: the owner makes the bar transparent without the contrast scrim; the leaving owner restores the saved values. */
    @Test
    fun setsTheBarAndRestoresItOnLeave() {
        var shown by mutableStateOf(false)
        lateinit var window: android.view.Window
        compose.setContent {
            window = (LocalView.current.context as Activity).window
            if (shown) NavigationBarStyle(darkIcons = true)
        }
        compose.runOnIdle {
            window.navigationBarColor = 0xFF123456.toInt()
            window.isNavigationBarContrastEnforced = true
        }
        compose.runOnIdle { shown = true }
        compose.runOnIdle {
            assertEquals(AndroidColor.TRANSPARENT, window.navigationBarColor)
            assertFalse(window.isNavigationBarContrastEnforced)
        }
        compose.runOnIdle { shown = false }
        compose.runOnIdle {
            assertEquals(0xFF123456.toInt(), window.navigationBarColor)
            assertTrue(window.isNavigationBarContrastEnforced)
        }
    }

    /** A screen that leaves late must not undo the newer screen's style. */
    @Test
    fun lateDisposeKeepsTheNewerScreensStyle() {
        var first by mutableStateOf(false)
        var second by mutableStateOf(false)
        lateinit var window: android.view.Window
        compose.setContent {
            window = (LocalView.current.context as Activity).window
            if (first) NavigationBarStyle(darkIcons = true)
            if (second) NavigationBarStyle(darkIcons = false)
        }
        compose.runOnIdle {
            window.navigationBarColor = 0xFF123456.toInt()
            window.isNavigationBarContrastEnforced = true
            first = true
        }
        compose.runOnIdle { second = true }
        compose.runOnIdle { first = false }
        compose.runOnIdle {
            assertEquals(AndroidColor.TRANSPARENT, window.navigationBarColor)
            assertFalse(window.isNavigationBarContrastEnforced)
            second = false
        }
        // the last one restores the bar as it was before the first, not the first one's transparent bar
        compose.runOnIdle {
            assertEquals(0xFF123456.toInt(), window.navigationBarColor)
            assertTrue(window.isNavigationBarContrastEnforced)
        }
    }
}
