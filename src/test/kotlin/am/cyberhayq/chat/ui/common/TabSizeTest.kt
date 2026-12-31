package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.calls.CallsActions
import am.cyberhayq.chat.ui.calls.CallsScreen
import am.cyberhayq.chat.ui.calls.CallsState
import am.cyberhayq.chat.ui.chatlist.ActivityFeedScreen
import am.cyberhayq.chat.ui.chatlist.ChatListScreen
import am.cyberhayq.chat.ui.chatlist.ChatListState
import am.cyberhayq.chat.ui.chatlist.NoListActions
import am.cyberhayq.chat.ui.media.MediaActions
import am.cyberhayq.chat.ui.media.MediaBrowserScreen
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.microblog.BlogsScreen
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import com.github.takahirom.roborazzi.captureRoboImage
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The tabs of every screen have the size of the chat list's (owner, 2026-12-31). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class TabSizeTest {
    @get:Rule val compose = createComposeRule()

    private val screens: Map<String, @Composable () -> Unit> = mapOf(
        "chats" to { ChatListScreen(ChatListState(), NoListActions) },
        "activity" to { ActivityFeedScreen(emptyList(), loaded = true, onBack = {}, onAccount = {}) },
        "calls" to { CallsScreen(CallsState(loaded = true), none<CallsActions>()) },
        "blogs" to { BlogsScreen(onBack = {}) },
        "media" to { MediaBrowserScreen(MediaState(loaded = true), none<MediaActions>()) },
    )

    @Test fun floating() = sameSize(TatrakStyle.GLASS, true)

    @Test fun classic() = sameSize(TatrakStyle.TELEGRAM, false)

    private fun sameSize(style: TatrakStyle, floating: Boolean) {
        var shown by mutableStateOf("chats")
        compose.setContent { TatrakTheme(darkTheme = false, style = style, floatingBars = floating) { key(shown) { screens.getValue(shown)() } } }
        val sizes = screens.keys.associateWith {
            shown = it
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/tab_size_${if (floating) "floating" else "classic"}_$it.png")
            size()
        }
        assertEquals(sizes.toString(), setOf(sizes.getValue("chats")), sizes.values.toSet())
    }

    /** The first tab's height, and its title's height and font size. */
    private fun size(): String {
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        // the dock's items have the role too, further down
        val first = compose.onAllNodes(tab).fetchSemanticsNodes().minBy { it.boundsInRoot.top }
        val text = compose.onAllNodes(hasAnyAncestor(tab) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().minBy { it.boundsInRoot.top }
        val layout = mutableListOf<TextLayoutResult>()
        text.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layout)
        val font = layout.single().layoutInput.style.fontSize
        return "tab ${first.boundsInRoot.height} px, title ${text.boundsInRoot.height} px, $font"
    }

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> none(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> null } as T
}
