package am.cyberhayq.chat.ui.theme

import am.cyberhayq.chat.ui.chatlist.AllAccountsIcon
import am.cyberhayq.chat.ui.commands.CommandsButton
import am.cyberhayq.chat.ui.common.assertWhiteGlyph
import am.cyberhayq.chat.ui.common.center
import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Icons on an accent fill are white in both themes; a fill too light for white is darkened to 3:1 (owner, 2026-12-27). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class WhiteIconTest {

    @get:Rule val compose = createComposeRule()

    private var accent by mutableStateOf(Accent.BLUE)
    private var primary = Color.Unspecified

    private fun show(dark: Boolean, dynamic: Boolean = false) =
        compose.setContent {
            TatrakTheme(darkTheme = dark, accent = accent, dynamicColors = dynamic) {
                primary = MaterialTheme.colorScheme.primary
                Column {
                    Box(Modifier.testTag("all")) { AllAccountsIcon(48.dp) }
                    CommandsButton(expanded = false, onClick = {})
                    CommandsButton(expanded = true, onClick = {})
                }
            }
        }

    private fun check(what: String): List<Color> =
        listOf(
            compose.assertWhiteGlyph("$what, all accounts", compose.onNodeWithTag("all").center),
            compose.assertWhiteGlyph("$what, commands icon", compose.onNodeWithContentDescription("Commands", useUnmergedTree = true).center, 20.dp),
            compose.assertWhiteGlyph("$what, commands label", compose.onNodeWithText("Commands", useUnmergedTree = true).center, 20.dp),
        )

    private fun everyAccent(dark: Boolean) {
        show(dark)
        for (a in Accent.entries) {
            compose.runOnIdle { accent = a }
            compose.waitForIdle()
            check("${a.key} dark=$dark")
        }
    }

    @Test @Config(qualifiers = "+night") fun everyAccentAtNight() = everyAccent(dark = true)

    @Test fun everyAccentByDay() = everyAccent(dark = false)

    @Test
    @Config(qualifiers = "+night")
    fun wallpaperColoursAtNight() {
        show(dark = true, dynamic = true)
        check("wallpaper")
    }

    /** Nothing changes where white was readable already. */
    @Test
    fun aDarkEnoughFillStaysTheAccent() {
        show(dark = false)
        assertEquals(List(3) { primary }, check("blue by day"))
    }
}
