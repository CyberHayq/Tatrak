package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** A call record's menu offers an audio call back, or a return to the running call. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CallRecordMenuTest {
    @get:Rule val compose = createComposeRule()
    private val record = MessageItem("call-id", "Today", false, GroupPosition.SINGLE, MessageKind.CALL,
        AnnotatedString(""), "11:20", call = CallInfo("Missed call", null, true, R.drawable.ic_call_missed_24db),
        actions = MessageActions(canDelete = true))

    private fun show(item: MessageItem, canCall: Boolean, ongoing: Boolean): MutableList<String> {
        val calls = mutableListOf<String>()
        val actions = object : NoChatActions() {
            override fun call(video: Boolean) { calls += "call video=$video" }
            override fun returnToCall() { calls += "return" }
        }
        compose.setContent { TatrakTheme(darkTheme = false) {
            MessageMenu(item, false, actions, MutableStateFlow(VoicePlayback()), canCall = canCall, ongoingCall = ongoing) { calls += "dismiss" }
        } }
        return calls
    }

    @Test fun offersAudioCall() {
        val calls = show(record, canCall = true, ongoing = false)
        compose.onNodeWithText("Audio call").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/call_record_menu.png")
        compose.onNodeWithText("Audio call").performClick()
        assertEquals(listOf("dismiss", "call video=false"), calls)
    }

    @Test fun returnsToRunningCall() {
        val calls = show(record, canCall = true, ongoing = true)
        compose.onNodeWithText("Return to ongoing call").performClick()
        assertEquals(listOf("dismiss", "return"), calls)
    }

    @Test fun noCallWhereCallsAreNotPossible() {
        show(record, canCall = false, ongoing = false)
        compose.onNodeWithText("Audio call").assertDoesNotExist()
    }

    /** The snapshot gives a call record no other action ([MessageActions.NONE]): a tap still opens its menu, not in a group. */
    private fun tapRecord(isGroup: Boolean, selecting: Boolean = false): Int {
        var menus = 0
        compose.setContent { TatrakTheme(darkTheme = false) {
            MessageRow(record.copy(actions = MessageActions.NONE), isGroup, NoChatActions(), MutableStateFlow(VoicePlayback()),
                onMenu = { _, _ -> menus++ }, onSelect = {}, onSwipeReply = {}, selecting = selecting)
        } }
        compose.onNodeWithText("Missed call").performClick()
        return menus
    }

    @Test fun aTapOnTheRecordOpensItsMenu() = assertEquals(1, tapRecord(isGroup = false))

    @Test fun noMenuOnAGroupsRecord() = assertEquals(0, tapRecord(isGroup = true))

    @Test fun noMenuWhileSelecting() = assertEquals(0, tapRecord(isGroup = false, selecting = true))

    @Test fun noCallOnOtherMessages() {
        show(record.copy(kind = MessageKind.TEXT, call = null), canCall = true, ongoing = false)
        compose.onNodeWithText("Audio call").assertDoesNotExist()
    }
}
