package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.chat.ChatHeader
import am.cyberhayq.chat.ui.chat.NoVoiceBarActions
import am.cyberhayq.chat.ui.chat.VoiceBar
import am.cyberhayq.chat.ui.chat.VoiceBarState
import am.cyberhayq.chat.ui.chatlist.FloatingBottomBar
import am.cyberhayq.chat.ui.chatlist.FloatingSearchButton
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.chatlist.TatrakAppBar
import am.cyberhayq.chat.ui.media.MediaActions
import am.cyberhayq.chat.ui.media.MediaBrowserScreen
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.microblog.BlogsScreen
import am.cyberhayq.chat.ui.profile.ProfileActions
import am.cyberhayq.chat.ui.profile.ProfileScreen
import am.cyberhayq.chat.ui.profile.ProfileState
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** A glass pill over an even background has one shade: no line across it and no second outline inside it. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class FloatingPillTest {
    @get:Rule val compose = createComposeRule()

    @Test fun blogTabsHaveNoLineAcross() {
        show { BlogsScreen(onBack = {}) }
        assertNoLineAcrossTabs()
    }

    @Test fun mediaTabsHaveNoLineAcross() {
        show { MediaBrowserScreen(MediaState(loaded = true), none<MediaActions>()) }
        assertNoLineAcrossTabs()
    }

    @Test fun tabsPillHasOneOutline() = bars("tabs") { onNodeWithTag("tabs").fetchSemanticsNode().boundsInRoot }

    @Test fun headerPieceHasOneOutline() = bars("header") { onNodeWithTag("nav").fetchSemanticsNode().boundsInRoot.inset(1) }

    @Test fun voiceBarHasOneOutline() = bars("voice bar") {
        val play = onNodeWithContentDescription("Pause audio").fetchSemanticsNode().boundsInRoot
        Rect(px(7), play.top, play.right, play.bottom)
    }

    @Test fun bottomBarHasOneOutline() = bars("bottom bar") {
        val dock = onNode(hasText("Chats") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        Rect(px(16), dock.top, dock.right, dock.bottom)
    }

    @Test fun searchButtonHasOneOutline() = bars("search button") { onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot }

    @Test fun profileButtonHasOneOutline() {
        show { ProfileScreen(ProfileState(loaded = true, header = ChatHeader(title = "Ani")), none<ProfileActions>()) }
        assertOneOutline("profile button", compose.onNodeWithContentDescription("Back").fetchSemanticsNode().boundsInRoot.let { Rect(px(6), it.top, it.right, it.bottom) })
    }

    private fun px(dp: Int) = with(compose.density) { dp.dp.toPx() }

    private fun Rect.inset(dp: Int) = deflate(px(dp))

    private fun show(content: @Composable () -> Unit) =
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, floatingBars = true, barBlur = BarBlur.FROSTED, content = content) }

    /** Every kind of floating bar on one empty page. */
    private fun bars(name: String, bounds: androidx.compose.ui.test.junit4.ComposeContentTestRule.() -> Rect) {
        val playing = MutableStateFlow(VoiceBarState("chat", "voice", "Alice", true, 7_000, 19_000, 1f))
        show {
            TatrakScaffold(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                topBar = { TatrakAppBar({ Box(Modifier.size(48.dp).testTag("nav")) }, {}, TopAppBarDefaults.topAppBarColors()) },
                tabs = { Box(Modifier.fillMaxWidth().height(48.dp).testTag("tabs")) },
                underBar = { VoiceBar(playing, NoVoiceBarActions, it) },
                bottomBar = {
                    Column {
                        FloatingSearchButton({}, it)
                        // not the first tab: its highlight would sit in the pill's end
                        FloatingBottomBar(true, MainTab.PROFILE, null, {}, it)
                    }
                },
            ) { Box(Modifier.fillMaxSize()) }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/floating_pills.png")
        assertOneOutline(name, compose.bounds())
    }

    /** From the pill's left end inwards at mid height, past its own edge and before its content. */
    private fun assertOneOutline(name: String, pill: Rect) {
        val image = compose.onRoot().captureToImage().toPixelMap()
        val y = pill.center.y.toInt()
        val shades = ((pill.left + px(2)).toInt()..(pill.left + px(9)).toInt()).map { image[it, y].toArgb() shr 8 and 0xFF }
        assertTrue("shades in the end of the $name: $shades", shades.max() - shades.min() <= 2)
        // the pill's own shade does not fill its corner
        val corner = image[(pill.left + px(2)).toInt(), (pill.top + px(2)).toInt()].toArgb() shr 8 and 0xFF
        assertTrue("the $name has a square corner: $corner in ${shades.last()}", corner < shades.last() - 2)
    }

    /** Down the seam of the first two tabs, where there is no text and no mark of the selected tab. */
    private fun assertNoLineAcrossTabs() {
        compose.waitForIdle()
        val tab = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).fetchSemanticsNodes().first().boundsInRoot
        val image = compose.onRoot().captureToImage().toPixelMap()
        val shades = (tab.top.toInt() until tab.bottom.toInt()).map { image[tab.right.toInt(), it].toArgb() shr 8 and 0xFF }
        // the line is far darker than the shade the pill's own shadow leaves
        assertTrue("shades across the tabs: ${shades.distinct()}", shades.max() - shades.min() <= 12)
    }

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> none(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> null } as T
}
