package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

/** A tap on a call record reaches ChatScreen's onMenu, which calls back (ChatScreenshotTest.callRecordTap*). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CallRecordMenuTest {
    @get:Rule val compose = createComposeRule()
    private val record = MessageItem("call-id", "Today", false, GroupPosition.SINGLE, MessageKind.CALL,
        AnnotatedString(""), "11:20", call = CallInfo("Missed call", null, true, R.drawable.ic_call_missed_24db), actions = MessageActions.NONE)

    /** The snapshot gives a call record no other action ([MessageActions.NONE]): a tap still reaches onMenu, not in a group. */
    private fun tapRecord(isGroup: Boolean, selecting: Boolean = false): Int {
        var menus = 0
        compose.setContent { TatrakTheme(darkTheme = false) {
            MessageRow(record, isGroup, NoChatActions(), MutableStateFlow(VoicePlayback()),
                onMenu = { _, _ -> menus++ }, onSelect = {}, onSwipeReply = {}, selecting = selecting)
        } }
        compose.onNodeWithText("Missed call").performClick()
        return menus
    }

    @Test fun aTapOnTheRecordReachesOnMenu() = assertEquals(1, tapRecord(isGroup = false))

    @Test fun nothingOnAGroupsRecord() = assertEquals(0, tapRecord(isGroup = true))

    @Test fun nothingWhileSelecting() = assertEquals(0, tapRecord(isGroup = false, selecting = true))
}
