package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Plain text on a blog page takes the theme's text colour, in every style, light and dark. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class BlogTextColorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun emptyFeed() {
        assertReadable(RuntimeEnvironment.getApplication().getString(R.string.tatrak_blog_subscriptions_empty)) { BlogsScreen(onBack = {}) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blog_feed_empty_dark.png")
    }

    /** The list that an author's page shares with the feeds. */
    @Test fun noteInAListOfCards() = assertReadable("note") {
        BlogCards({ emptyList() }, null, Unit, null, 0.dp, header = { item { Text("note") } }, footer = {})
    }

    private fun assertReadable(text: String, content: @Composable () -> Unit) {
        var look by mutableStateOf(TatrakStyle.entries.first() to false)
        var expected = Color.Unspecified
        compose.setContent {
            key(look) {
                TatrakTheme(darkTheme = look.second, style = look.first) {
                    expected = MaterialTheme.colorScheme.onSurface
                    content()
                }
            }
        }
        val wrong = TatrakStyle.entries.flatMap { listOf(it to false, it to true) }.filter {
            look = it
            compose.waitForIdle()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get -> get(layouts) }
            layouts.single().layoutInput.style.color != expected
        }
        assertEquals("style to dark", emptyList<Pair<TatrakStyle, Boolean>>(), wrong)
    }
}
