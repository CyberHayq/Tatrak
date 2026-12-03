package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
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
class InlineRetryTest {
    @get:Rule val compose = createComposeRule()
    private val failed = MessageItem("failed-id", "Today", true, GroupPosition.SINGLE, MessageKind.TEXT,
        AnnotatedString("Please send this message"), "12:00", status = DeliveryStatus.FAILED,
        actions = MessageActions(canRetry = true))

    @Test fun renderedRetryUsesSameIdentityAndDisappearsWhenSending() {
        val item = mutableStateOf(failed)
        val calls = mutableListOf<String>()
        val actions = object : NoChatActions() {
            override fun retry(uuid: String) { calls += uuid; item.value = item.value.copy(status = DeliveryStatus.SENDING) }
        }
        compose.setContent { TatrakTheme(darkTheme = false) {
            MessageRow(item.value, false, actions, MutableStateFlow(VoicePlayback()),
                onMenu = { _, _ -> calls += "menu" }, onSelect = {}, onSwipeReply = {})
        } }
        compose.onNodeWithText("Send again").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/inline_retry.png")
        compose.onNodeWithText("Send again").performClick()
        assertEquals(listOf("failed-id"), calls)
        compose.onNodeWithText("Send again").assertDoesNotExist()
    }

    @Test fun selectionDisablesRetryWithoutMovingMessages() {
        val selecting = mutableStateOf(false)
        compose.setContent { TatrakTheme(darkTheme = false) {
            Bubble(failed, NoChatActions(), MutableStateFlow(VoicePlayback()), selecting = selecting.value, showInlineRetry = true)
        } }
        val height = compose.onRoot().fetchSemanticsNode().boundsInRoot.height
        compose.runOnIdle { selecting.value = true }
        compose.onNodeWithText("Send again").assertDoesNotExist()
        assertEquals(height, compose.onRoot().fetchSemanticsNode().boundsInRoot.height)
    }

    @Test fun retryRequiresAuthoritativeEligibilityAndFailedOutgoingState() {
        assertTrue(failed.hasInlineRetry)
        assertFalse(failed.copy(isOutgoing = false).hasInlineRetry)
        assertFalse(failed.copy(actions = MessageActions.NONE).hasInlineRetry)
        for (status in DeliveryStatus.entries.filter { it != DeliveryStatus.FAILED }) {
            assertFalse(status.name, failed.copy(status = status).hasInlineRetry)
        }
        assertFalse(failed.copy(kind = MessageKind.FILE, actions = MessageActions.NONE).hasInlineRetry)
    }
}
