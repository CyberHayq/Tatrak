package am.cyberhayq.chat.ui.settings

import am.cyberhayq.chat.ui.common.center
import am.cyberhayq.chat.ui.common.assertWhiteGlyph
import am.cyberhayq.chat.ui.theme.Accent
import am.cyberhayq.chat.ui.theme.FloatingBars
import am.cyberhayq.chat.ui.theme.NightBackground
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Assert.assertEquals
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import am.cyberhayq.chat.ui.verifyKeyScreen
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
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
class SettingsScreenshotTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun settingsHome() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                SettingsHomeScreen(
                    AccountHeader("Ani", "ani@tatrak.am", null, 0xFFE17076.toInt()),
                    {},
                    listOf(
                        listOf(
                            SettingsRow(R.drawable.ic_palette_24dp, "Appearance", "Theme, accent colour, chat wallpaper", Color(0xFF3E88F7)) {},
                            SettingsRow(R.drawable.ic_touch_app_24dp, "Interface", "Theme, Colors, Screenshots, Input", Color(0xFF4AA6E0)) {},
                        ),
                        listOf(
                            SettingsRow(R.drawable.ic_notifications_24dp, "Notifications", "Grace period, Ringtone", Color(0xFFEB5545)) {},
                            SettingsRow(R.drawable.ic_security_24dp, "Security", "E2E Encryption", Color(0xFF5BB45B)) {},
                        ),
                    ),
                )
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/settings_home.png")
        compose.onRoot().verifyKeyScreen("settings_home")
    }

    /** The Appearance screen with fixed settings; [night] is the stored night background (shown only without dynamic colours). */
    @androidx.compose.runtime.Composable
    private fun Appearance(
        style: TatrakStyle,
        accent: Accent,
        dark: Boolean,
        night: NightBackground,
        wallpaper: String? = null,
        dynamicColorsAvailable: Boolean = true,
        dynamicColors: Boolean = false,
    ) {
        TatrakTheme(darkTheme = dark, style = style, accent = accent, dynamicColors = false, nightBackground = night) {
            AppearanceScreen(
                style = style,
                onStyle = {},
                themes = listOf("automatic" to "Automatic", "light" to "Light", "dark" to "Dark"),
                theme = if (dark) "dark" else "light",
                onTheme = {},
                dynamicColorsAvailable = dynamicColorsAvailable,
                dynamicColors = dynamicColors,
                onDynamicColors = {},
                nightBackground = night,
                onNightBackground = {},
                accent = accent,
                onAccent = {},
                wallpaper = wallpaper,
                onWallpaper = {},
                onWallpaperPhoto = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun appearanceDark() {
        compose.setContent { Appearance(TatrakStyle.TELEGRAM, Accent.BLUE, dark = true, NightBackground.BLUE_GREY, "preset:sunrise") }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_dark.png")
        compose.onRoot().verifyKeyScreen("appearance_dark")
    }

    @Test
    fun appearanceContactTimeDefaults() {
        compose.setContent { Appearance(TatrakStyle.TELEGRAM, Accent.BLUE, dark = false, NightBackground.BLUE_GREY) }
        compose.onNodeWithText("Show contact local time all day").performScrollTo().assertIsOff()
        compose.onNodeWithText("Night-time hint").performScrollTo().assertIsOn()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_contact_time.png")
    }

    /** Each night background in both styles; the style cards preview the chosen one. */
    @Test
    @Config(qualifiers = "+night")
    fun appearanceNightBackgrounds() {
        var style by mutableStateOf(TatrakStyle.TELEGRAM)
        var night by mutableStateOf(NightBackground.BLUE_GREY)
        compose.setContent { Appearance(style, if (style == TatrakStyle.SLATE_SEA) Accent.SEA else Accent.BLUE, dark = true, night) }
        for (option in TatrakStyle.entries) for (background in NightBackground.entries) {
            compose.runOnIdle { style = option; night = background }
            compose.waitForIdle()
            val prefix = when (option) {
                TatrakStyle.TELEGRAM -> "appearance"
                TatrakStyle.SLATE_SEA -> "appearance_slate"
                else -> "appearance_${option.key}"
            }
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/${prefix}_${background.key}_dark.png")
        }
    }

    @Test
    fun appearanceSlateLight() {
        // a stored night background changes nothing by day
        compose.setContent { Appearance(TatrakStyle.SLATE_SEA, Accent.SEA, dark = false, NightBackground.GRAPHITE) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_slate_light.png")
    }

    /**
     * Three style cards on a 360 dp phone; the Glass card stands for Tinted Glass (it shows the chosen accent) and the tint is
     * chosen under the cards.
     */
    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun appearanceStyleCardsNarrow() {
        var dark by mutableStateOf(false)
        compose.setContent { Appearance(TatrakStyle.TINTED, Accent.VIOLET, dark, NightBackground.BLUE_GREY) }
        for (night in listOf(false, true)) {
            compose.runOnIdle { dark = night }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_cards_360_${if (night) "dark" else "light"}.png")
        }
        // the Glass card is selected, and its tint under the cards
        compose.onNodeWithText("Glass").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Accent-tinted").assertIsSelected()
        compose.onNodeWithText("Warm").assertIsNotSelected()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_cards_360_scrolled.png")
    }

    /**
     * "Floating bars" under the style cards shows the value in effect: on for Glass while never set, off for Telegram.
     * "Blur under bars" (off / frosted / clear radio rows, frosted unless chosen) sits under it in the Glass styles, whose bars are
     * glass in either shape (API 35 here; hidden below 31).
     */
    @Test
    fun appearanceFloatingBarsSwitch() {
        var style by mutableStateOf(TatrakStyle.GLASS)
        var stored by mutableStateOf<Boolean?>(null)
        compose.setContent {
            TatrakTheme(darkTheme = false, style = style, dynamicColors = false) {
                AppearanceScreen(
                    style = style, onStyle = {}, themes = listOf("light" to "Light"), theme = "light", onTheme = {},
                    dynamicColorsAvailable = false, dynamicColors = false, onDynamicColors = {},
                    nightBackground = NightBackground.BLUE_GREY, onNightBackground = {}, accent = Accent.BLUE, onAccent = {},
                    wallpaper = null, onWallpaper = {}, onWallpaperPhoto = {},
                    floatingBars = FloatingBars.effective(style, stored),
                )
            }
        }
        compose.onNodeWithText("Floating bars").assertIsOn()
        compose.onNodeWithText("Blur under bars").assertExists()
        compose.onNodeWithText("Frosted", substring = true).assertIsSelected()
        compose.onNodeWithText("Clear, like Telegram").assertIsNotSelected()
        compose.onNodeWithText("Off").assertIsNotSelected()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_floating_light.png")
        compose.onNodeWithText("Neutral").assertIsSelected()
        // full-width glass bars blur too
        compose.runOnIdle { stored = false }
        compose.onNodeWithText("Floating bars").assertIsOff()
        for (mode in listOf("Off", "Clear, like Telegram")) compose.onNodeWithText(mode).assertExists()
        compose.onNodeWithText("Frosted", substring = true).assertIsSelected()
        compose.runOnIdle { stored = null; style = TatrakStyle.TELEGRAM }
        compose.onNodeWithText("Floating bars").assertIsOff()
        compose.onNodeWithText("Glass tint").assertDoesNotExist()
        compose.onNodeWithText("Blur under bars").assertDoesNotExist()
    }

    /** "Corners" (issue #20): the value at the slider's end; the preview bubbles follow it. */
    @Test
    fun appearanceCorners() {
        var corners by mutableStateOf(50)
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, dynamicColors = false, corners = corners) {
                AppearanceScreen(
                    style = TatrakStyle.TELEGRAM, onStyle = {}, themes = listOf("light" to "Light"), theme = "light", onTheme = {},
                    dynamicColorsAvailable = false, dynamicColors = false, onDynamicColors = {},
                    nightBackground = NightBackground.BLUE_GREY, onNightBackground = {}, accent = Accent.BLUE, onAccent = {},
                    wallpaper = null, onWallpaper = {}, onWallpaperPhoto = {},
                    corners = corners, onCorners = { corners = it },
                )
            }
        }
        compose.onNodeWithText("50%").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Messages and floating bars").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_corners_50.png")
        compose.onNodeWithContentDescription("Corners").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.runOnIdle { assertEquals(0, corners) }
        compose.onNodeWithText("0%").assertIsDisplayed()
    }

    /** "Read marks in groups": three options, avatars chosen by default. */
    @Test
    fun appearanceReadMarks() {
        compose.setContent { Appearance(TatrakStyle.TELEGRAM, Accent.BLUE, dark = false, NightBackground.BLUE_GREY) }
        compose.onNodeWithText("Only in the message menu").performScrollTo()
        compose.onNodeWithText("Avatars under the message").assertIsSelected()
        compose.onNodeWithText("Text under the message").assertIsNotSelected()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_read_marks.png")
    }

    @Test
    fun appearanceGoldLight() {
        compose.setContent { Appearance(TatrakStyle.TELEGRAM, Accent.GOLD, dark = false, NightBackground.BLUE_GREY, "preset:sunrise") }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_gold_light.png")
    }

    @Test
    fun appearanceHidesAccentOnlyWhileDynamicColorsAreActive() {
        var available by mutableStateOf(true)
        var dynamic by mutableStateOf(false)
        val resources = ApplicationProvider.getApplicationContext<Application>().resources
        val header = compose.onNodeWithText(resources.getString(R.string.tatrak_appearance_accent))
        val savedAccent = compose.onNodeWithContentDescription(resources.getString(R.string.tatrak_accent_gold))
        compose.setContent {
            Appearance(TatrakStyle.TELEGRAM, Accent.GOLD, dark = false, NightBackground.BLUE_GREY,
                dynamicColorsAvailable = available, dynamicColors = dynamic)
        }
        header.assertExists()
        savedAccent.assertIsSelected()

        compose.runOnIdle { dynamic = true }
        header.assertDoesNotExist()
        savedAccent.assertDoesNotExist()
        compose.onNodeWithText(resources.getString(R.string.tatrak_wallpaper)).performScrollTo()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_dynamic_colors.png")

        compose.runOnIdle { dynamic = false }
        header.assertExists()
        savedAccent.assertIsSelected()
        compose.runOnIdle { available = false; dynamic = true }
        header.assertExists()
        savedAccent.assertIsSelected()
    }

    @Test
    @Config(qualifiers = "+night")
    fun theChosenAccentsTickIsWhite() {
        var accent by mutableStateOf(Accent.BLUE)
        compose.setContent { Appearance(TatrakStyle.TELEGRAM, accent, dark = true, NightBackground.BLUE_GREY) }
        for (a in Accent.entries) {
            compose.runOnIdle { accent = a }
            val swatch = compose.onNodeWithContentDescription(ApplicationProvider.getApplicationContext<android.content.Context>().getString(a.label))
            swatch.performScrollTo()
            compose.waitForIdle()
            compose.assertWhiteGlyph("swatch ${a.key}", swatch.center, 20.dp)
        }
    }

    /** On a 360 dp phone every accent keeps a full 48 x 48 dp target (the row wraps), none overlapping, all on screen. */
    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun appearanceAccentRowNarrow() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        var dark by mutableStateOf(false)
        compose.setContent { Appearance(TatrakStyle.TELEGRAM, Accent.GOLD, dark, NightBackground.AMOLED) }
        for (night in listOf(false, true)) {
            compose.runOnIdle { dark = night }
            compose.onNodeWithContentDescription(context.getString(R.string.tatrak_accent_gold)).performScrollTo()
            val targets = Accent.entries.map { compose.onNodeWithContentDescription(context.getString(it.label)).getUnclippedBoundsInRoot() }
            val width = compose.onRoot().getUnclippedBoundsInRoot().right
            for ((i, t) in targets.withIndex()) {
                assertTrue("target ${Accent.entries[i]} below 48 dp: $t", t.right - t.left >= 48.dp && t.bottom - t.top >= 48.dp)
                assertTrue(t.left >= 0.dp && t.right <= width)
                for (other in targets.drop(i + 1)) {
                    assertTrue("targets overlap", t.right <= other.left || other.right <= t.left || t.bottom <= other.top || other.bottom <= t.top)
                }
            }
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/appearance_accents_360dp_${if (night) "dark" else "light"}.png")
        }
    }
}
