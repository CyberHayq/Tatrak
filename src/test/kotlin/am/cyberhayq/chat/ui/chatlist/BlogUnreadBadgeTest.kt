package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Read markers plan, test 17: the unread post count on the Blogs entries, with their screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class BlogUnreadBadgeTest {
    @get:Rule val compose = createComposeRule()

    @Before
    fun dockWithBlogs() {
        DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.BLOGS, MainTab.PROFILE))
    }

    @Test
    fun theFloatingDocksBlogsItemShowsTheCount() = assertDockBadge(floating = true)

    @Test
    fun theClassicDocksBlogsItemShowsTheCount() = assertDockBadge(floating = false)

    @Test
    fun theDrawersBlogsEntryShowsTheCount() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListDrawer(null, NoListActions, blogUnread = 3) {} } }

        assertEquals(listOf("3"), extraTexts(DRAWER_BLOGS))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_unread_drawer.png")
    }

    @Test
    fun noCountShowsNoBadge() {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF, floatingBars = true) {
                TabDock(MainTab.CHATS, null, {}, null, blogUnread = 0)
                ChatListDrawer(null, NoListActions, blogUnread = 0) {}
            }
        }

        assertEquals(emptyList<String>(), extraTexts(DOCK_BLOGS))
        assertEquals(emptyList<String>(), extraTexts(DRAWER_BLOGS))
    }

    private fun assertDockBadge(floating: Boolean) {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF, floatingBars = floating) { TabDock(MainTab.CHATS, null, {}, null, blogUnread = 3) }
        }

        assertEquals(listOf("3"), extraTexts(DOCK_BLOGS))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_unread_dock_${if (floating) "floating" else "classic"}.png")
    }

    /** The texts of the merged node [matcher] finds besides its "Blogs" label: the badge. */
    private fun extraTexts(matcher: SemanticsMatcher): List<String> =
        compose.onNode(matcher).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty()
            .map { it.text }.filter { it != "Blogs" }

    private companion object {
        /** The dock item is a button; the drawer's NavigationDrawerItem is a tab. */
        val DOCK_BLOGS = hasText("Blogs") and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        val DRAWER_BLOGS = hasText("Blogs") and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    }
}
