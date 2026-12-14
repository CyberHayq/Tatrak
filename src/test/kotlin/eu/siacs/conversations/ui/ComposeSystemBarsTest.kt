package eu.siacs.conversations.ui

import android.app.Application
import android.graphics.Color
import android.view.View
import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [30])
class ComposeSystemBarsTest {

    /** Before Android 15 the theme's accent status bar and black navigation bar showed over the screen. */
    @Test
    fun aComposeScreenDrawsUnderTransparentBars() {
        Robolectric.buildActivity(SetupModeActivity::class.java).setup().use {
            assertEquals(Color.TRANSPARENT, it.get().window.statusBarColor)
            assertEquals(Color.TRANSPARENT, it.get().window.navigationBarColor)
        }
    }

    /** The classic layout asks for dark navigation buttons, but hidden under the Compose screen its flag does not count. */
    @Test
    fun theHiddenClassicLayoutKeepsItsDarkNavigationButtons() {
        Robolectric.buildActivity(SetupModeActivity::class.java).setup().use {
            val activity = it.get()
            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            bars.isAppearanceLightNavigationBars = false
            activity.composeOver(View(activity)) {}
            assertFalse(bars.isAppearanceLightNavigationBars)
            activity.composeOver(View(activity).apply { systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR }) {}
            assertTrue(bars.isAppearanceLightNavigationBars)
        }
    }
}
