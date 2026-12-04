package am.cyberhayq.chat.ui.chat

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The bubble column's width ([widestChild]). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class BubbleWidthTest {
    @get:Rule val compose = createComposeRule()

    /** `width(IntrinsicSize.Max)` threw here ("Can't represent a width of 434176"); the bubble's clamp wraps the line instead. */
    @Test
    fun aVeryLongLineFitsTheBubble() {
        compose.setContent {
            Box(Modifier.widthIn(max = 300.dp)) { Column(Modifier.widestChild()) { Text("W".repeat(4096), fontSize = 40.sp, modifier = Modifier.testTag("long")) } }
        }
        compose.onNodeWithTag("long").assertWidthIsEqualTo(300.dp)
    }
}
