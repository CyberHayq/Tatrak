package am.cyberhayq.chat.ui

import android.app.UiModeManager
import android.content.ComponentCallbacks2
import android.os.Looper
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.util.SettingsUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Android draws the start screen before the app runs, so it must know Tatrak's own theme (Android 12 and later). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], shadows = [ReviewFlowsTest.NoAxolotlStore::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE) // the fade to a new theme draws the window into a bitmap
class StartScreenThemeTest {

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val told get() = shadowOf(app.getSystemService(UiModeManager::class.java)).applicationNightMode

    @After fun stop() = AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

    @Test fun androidIsToldTheThemeAsTatrakStarts() {
        for ((theme, mode) in Modes) {
            AppSettings(app).setTheme(theme)
            SettingsUtils.applyThemeSettings(app)
            assertEquals(theme, mode, told)
        }
    }

    /** Told on screen, Android 12+ builds the activity a second time: a black flash and no fade (owner, 2026-12-31). */
    @Test fun androidIsToldAChangedThemeOnceTatrakIsOffTheScreen() {
        AppSettings(app).setTheme("light")
        SettingsUtils.applyThemeSettings(app)
        for ((theme, mode) in Modes) {
            val before = told
            AppSettings(app).setTheme(theme)
            Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
                it.get().setDesiredNightMode(AppSettings(app).desiredNightMode) // what the theme rows call
                shadowOf(Looper.getMainLooper()).idle() // the recreate, before the screen is closed
                assertEquals(theme, before, told)
                app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
                assertEquals(theme, mode, told)
            }
        }
    }

    /** The call does not exist there. */
    @Test @Config(sdk = [30]) fun android11StartsWithoutIt() {
        AppSettings(app).setTheme("dark")
        SettingsUtils.applyThemeSettings(app)
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())
    }

    private companion object {
        val Modes = listOf(
            "dark" to UiModeManager.MODE_NIGHT_YES,
            "light" to UiModeManager.MODE_NIGHT_NO,
            "automatic" to UiModeManager.MODE_NIGHT_AUTO, // for an app: as the phone
        )
    }
}
