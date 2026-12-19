package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.ui.fragment.settings.settingsSections
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The dock's own pages ([SettingsPage] and the rest) with the floating dock and the classic bar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DockPagesScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private val ani = AccountHeader("Ani", "ani@tatrak.am", null)

    /** Floating: Glass with its dock; classic: Slate Sea's bar, the one classic layout with tabs ([hasMainTabs]). */
    private fun show(floating: Boolean, dark: Boolean, page: @Composable (dock: @Composable (BarBackdrop?) -> Unit) -> Unit) {
        // floating: a dock with a Settings item of its own; classic: the default, where Profile stands for Settings
        if (floating) DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.CALLS, MainTab.SETTINGS, MainTab.PROFILE))
        compose.setContent {
            TatrakTheme(
                darkTheme = dark,
                style = if (floating) TatrakStyle.GLASS else TatrakStyle.SLATE_SEA,
                floatingBars = floating,
                barBlur = BarBlur.OFF,
            ) {
                // the classic bar's Profile is the Settings page while the bar has no Settings item
                val tab = if (floating) MainTab.SETTINGS else MainTab.PROFILE
                page { backdrop -> TabDock(tab, ani, {}, backdrop) }
            }
        }
    }

    @Composable
    private fun Settings(dock: @Composable (BarBackdrop?) -> Unit) {
        val context = LocalContext.current
        SettingsPage(ani, {}, { settingsSections(context) {} }, dock)
    }

    @Test
    fun settingsFloating() {
        show(floating = true, dark = false) { Settings(it) }
        compose.onNodeWithText("ani@tatrak.am").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_floating.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun settingsFloatingDark() {
        show(floating = true, dark = true) { Settings(it) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_floating_dark.png")
    }

    @Test
    fun settingsClassic() {
        show(floating = false, dark = false) { Settings(it) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_classic.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun settingsClassicDark() {
        show(floating = false, dark = true) { Settings(it) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_settings_classic_dark.png")
    }
}
