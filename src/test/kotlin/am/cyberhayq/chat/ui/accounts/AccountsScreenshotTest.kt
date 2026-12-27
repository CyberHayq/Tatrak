package am.cyberhayq.chat.ui.accounts

import am.cyberhayq.chat.ui.theme.TatrakTheme
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.BarBlur
import android.app.Application
import android.graphics.Color
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.TopBarSearch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import kotlin.math.abs
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import com.github.takahirom.roborazzi.captureRoboImage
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
class AccountsScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private object NoActions : AccountsActions {
        override fun back() {}

        override fun open(key: String) {}

        override fun setEnabled(key: String, enabled: Boolean) {}

        override fun menu(key: String, item: AccountMenu) {}

        override fun action(action: AccountsAction) {}
    }

    private val state =
        AccountsState(
            accounts =
                listOf(
                    AccountEntry("1", "test@example.am", "Online", AccountStatus.CONNECTED, true),
                    AccountEntry("2", "test@example.org", "Disabled", AccountStatus.QUIET, false),
                    AccountEntry("3", "old@jabber.example", "Unauthorized", AccountStatus.ERROR, true),
                )
        )

    @Test
    fun list() {
        compose.setContent { TatrakTheme(darkTheme = false) { AccountsScreen(state, NoActions) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/accounts.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun listDark() {
        compose.setContent { TatrakTheme(darkTheme = true) { AccountsScreen(state, NoActions) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/accounts_dark.png")
    }

    /** Floating bars (Glass): the top bar in a capsule over the list; frosted with the rows scrolled under it. */
    @Test
    fun floatingLight() = floating(dark = false, BarBlur.OFF, "accounts_floating_light")

    @Test
    @Config(qualifiers = "+night")
    fun floatingDark() = floating(dark = true, BarBlur.OFF, "accounts_floating_dark")

    @Test
    fun floatingFrosted() = floating(dark = false, BarBlur.FROSTED, "accounts_floating_frosted", scrolled = true)

    /** The list pads for the floating bar: the first row starts below the bar's title, not under it at the top. */
    @Test
    fun floatingListStartsBelowTheBar() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) { AccountsScreen(state, NoActions) } }
        val title = compose.onNodeWithText(ApplicationProvider.getApplicationContext<Application>().getString(R.string.title_activity_manage_accounts)).getBoundsInRoot()
        val row = compose.onNodeWithText("test@example.am").getBoundsInRoot()
        assertTrue("row ${row.top} under the bar ${title.bottom}", row.top > title.bottom)
    }

    /** Telegram 13's header pieces: the back button's place as on its 46 dp glass; a page's title starts 70 dp from the side (owner, 2026-12-26). */
    @Test
    fun floatingHeaderPieces() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) { AccountsScreen(state, NoActions) } }
        val context = ApplicationProvider.getApplicationContext<Application>()
        val back = compose.onNodeWithContentDescription(context.getString(R.string.tatrak_chat_back)).getBoundsInRoot()
        val title = compose.onNodeWithText(context.getString(R.string.title_activity_manage_accounts)).getBoundsInRoot()
        // the button's centre on the 46 dp glass 6 dp from the side
        assertEquals(29f, ((back.left + back.right) / 2).value, 0.5f)
        assertEquals(70f, title.left.value, 1f)
    }

    /** The largest colour step down a column of the bar [at] this share of its width: a glass edge there, or only the soft fade. */
    private fun barEdge(search: TopBarSearch?, at: Float = 0.8f): Int {
        compose.setContent {
            TatrakTheme(darkTheme = true, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) {
                TatrakScaffold(topBar = { TatrakTopBar("Title", onBack = {}, search = search) }) { Box(Modifier.fillMaxSize()) }
            }
        }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val x = (image.width * at).toInt()
        return (1 until image.height / 6).maxOf { y ->
            val (a, b) = image.getPixel(x, y - 1) to image.getPixel(x, y)
            maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
        }
    }

    /** Floating bars: a page's name stands on the fade, without a capsule of its own (owner, 2026-12-26). */
    @Test
    fun floatingTitleHasNoCapsule() = barEdge(null).let { assertTrue("edge $it", it < 6) }

    @Test
    fun floatingSearchKeepsItsCapsule() = barEdge(TopBarSearch("", "Search", {}, {})).let { assertTrue("edge $it", it >= 6) }

    /** Between the back circle's edge and its arrow. The button of a page has no circle, beside the search field it has. */
    @Test
    fun floatingPageButtonHasNoCircle() = barEdge(null, at = 0.035f).let { assertTrue("edge $it", it < 6) }

    @Test
    fun floatingSearchButtonKeepsItsCircle() = barEdge(TopBarSearch("", "Search", {}, {}), at = 0.035f).let { assertTrue("edge $it", it >= 6) }

    /** The account chooser: the same rows without switches or the add row; a tap picks that account. */
    @Test
    fun chooser() {
        var picked: String? = null
        compose.setContent { TatrakTheme(darkTheme = false) { AccountChooserScreen("Choose account", state.accounts, null, { picked = it }) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/accounts_chooser.png")
        compose.onNodeWithText("test@example.org").performClick()
        assertEquals("2", picked)
    }

    private fun floating(dark: Boolean, blur: BarBlur, file: String, scrolled: Boolean = false) {
        compose.setContent {
            TatrakTheme(darkTheme = dark, style = TatrakStyle.GLASS, barBlur = blur) { AccountsScreen(if (scrolled) state.copy(accounts = (1..12).map { i -> state.accounts[i % 3].copy(key = "k$i") }) else state, NoActions) }
        }
        if (scrolled) {
            compose.onRoot().performTouchInput { swipeUp(startY = centerY + 300f, endY = centerY - 100f, durationMillis = 800) }
            compose.waitForIdle()
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$file.png")
    }
}
