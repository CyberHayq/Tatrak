package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import eu.siacs.conversations.R
import org.junit.Assert.assertEquals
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
class PostScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun pickerRequiresSelectionBeforeOpen() {
        val readers = listOf(
            PostViewModel.Reader("work", "work@example.com"),
            PostViewModel.Reader("home", "home@example.com"),
        )
        var confirmed: String? = null
        compose.setContent {
            var selected by remember { mutableStateOf<PostViewModel.Reader?>(null) }
            TatrakTheme(darkTheme = false) {
                PostScreen(
                    publisher = "writer@example.com",
                    state = PostViewModel.State(PostViewModel.Phase.Confirm, readers, selected),
                    onSelect = { id -> selected = readers.single { it.uuid == id } },
                    onOpen = { confirmed = selected?.uuid },
                    onRetry = {},
                    onClose = {},
                )
            }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val open = compose.onNodeWithText(context.getString(R.string.tatrak_blog_open))
        open.assertIsNotEnabled()
        compose.onNodeWithText("home@example.com").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_post_account_picker.png")
        open.performClick()
        compose.runOnIdle { assertEquals("home", confirmed) }
    }

    @Test
    fun rendersTitleAndBodyAsText() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                PostScreen(
                    publisher = "writer@example.com",
                    state = PostViewModel.State(
                        phase = PostViewModel.Phase.Result,
                        selected = PostViewModel.Reader("home", "home@example.com"),
                        result = PostResult.Content("A walk by the river", "The trail was shaded in the afternoon."),
                    ),
                    onSelect = {},
                    onOpen = {},
                    onRetry = {},
                    onClose = {},
                )
            }
        }
        compose.onNodeWithText("A walk by the river").assertIsDisplayed()
        compose.onNodeWithText("The trail was shaded in the afternoon.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_post_text.png")
    }

    @Test
    fun theBellShowsAndChangesTheAlertsChoice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val picked = mutableListOf<Boolean?>()
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                PostScreen(
                    publisher = "writer@example.com",
                    state = PostViewModel.State(
                        phase = PostViewModel.Phase.Result,
                        selected = PostViewModel.Reader("home", "home@example.com"),
                        result = PostResult.Content("A walk by the river", "The trail was shaded in the afternoon."),
                    ),
                    onSelect = {},
                    onOpen = {},
                    onRetry = {},
                    onClose = {},
                    following = true,
                    alerts = false,
                    onAlerts = { picked += it },
                )
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.tatrak_blog_alerts_author)).performClick()
        compose.onNodeWithText(context.getString(R.string.tatrak_blog_alerts_off)).assertIsSelected()
        captureScreenRoboImage("build/outputs/roborazzi/blog_post_alerts_menu.png")
        compose.onNodeWithText(context.getString(R.string.tatrak_blog_alerts_global)).assertIsNotSelected().performClick()
        compose.runOnIdle { assertEquals(listOf<Boolean?>(null), picked) }
    }

    /** Opened from the feed, the post's stored text is there before the server answers. */
    @Test
    fun theStoredCopyIsReadWhileLoading() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                PostScreen(
                    publisher = "writer@example.com",
                    state = PostViewModel.State(
                        phase = PostViewModel.Phase.Loading,
                        selected = PostViewModel.Reader("home", "home@example.com"),
                        copy = PostResult.Content("A walk by the river", "The trail was shaded in the afternoon."),
                    ),
                    onSelect = {},
                    onOpen = {},
                    onRetry = {},
                    onClose = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("The trail was shaded in the afternoon.").assertIsDisplayed()
    }
}
