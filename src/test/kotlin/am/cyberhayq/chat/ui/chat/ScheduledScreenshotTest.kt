package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.scheduled.ScheduledStore.BlockReason
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import eu.siacs.conversations.entities.Message
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.ConscryptMode

/** Scheduled messages in the chat: the send button's menu, the picker, the panel and the sheet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScheduledScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val zone = TimeZone.getDefault()

    @Before fun yerevan() = TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yerevan"))

    @After fun restore() = TimeZone.setDefault(zone)

    private fun row(uuid: String, body: String, due: String, state: Int = ScheduledStore.PENDING, reason: Int = 0) =
        ScheduledStore.Row(
            uuid, "c1", 0, "ani@example.am", body, Message.ENCRYPTION_AXOLOTL,
            LocalDateTime.parse(due).atZone(ZoneId.of("Asia/Yerevan")).toInstant().toEpochMilli(), 0, 0, 0, state, reason,
        )

    // the year shows (not this one), so the pictures stay the same until then
    private val rows =
        listOf(
            row("r1", "Happy birthday! 🎉 Have a wonderful day", "2030-03-14T09:00"),
            row("r2", "Don't forget the board games tonight", "2030-03-14T18:30", ScheduledStore.BLOCKED, BlockReason.TRUST_NEEDED),
        )

    private fun chat(scheduled: List<ScheduledStore.Row> = emptyList()) =
        ChatState(
            loaded = true,
            conversationUuid = "c1",
            header = ChatHeader("Ani", "online", subtitleActive = true, isOnline = true),
            items = emptyList(),
            composer = ComposerInfo(hint = "Send encrypted message", canSchedule = true),
            scheduled = scheduled,
        )

    private fun screen(
        state: ChatState,
        input: String = "",
        pick: SchedulePick? = null,
        actions: ChatActions = ChatScreenshotTest.FakeActions,
    ) {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatScreen(
                    state = state,
                    input = TextFieldValue(input),
                    onInputChange = {},
                    reply = null,
                    actions = actions,
                    voice = MutableStateFlow(VoicePlayback()),
                    recording = MutableStateFlow(VoiceRecording()),
                    schedulePick = pick,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun sendButtonLongPressOffersSchedule() {
        var asked = 0
        val actions = object : ChatActions by ChatScreenshotTest.FakeActions {
            override fun scheduleMessage() { asked++ }
        }
        screen(chat(), input = "Lunch at one?", actions = actions)
        compose.onNodeWithContentDescription("Send").performTouchInput { longClick() }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/chat_schedule_menu.png")
        compose.onNodeWithText("Schedule message").performClick()
        compose.waitForIdle()
        assertEquals(1, asked)
    }

    @Test
    fun noMenuWithoutScheduling() {
        // a chat that cannot schedule (OpenPGP, editing, a group we left): the long press does nothing
        screen(chat().copy(composer = ComposerInfo(hint = "Send message")), input = "Lunch at one?")
        compose.onNodeWithContentDescription("Send").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Schedule message").assertDoesNotExist()
    }

    @Test
    fun pickerTimeStepWithNotes() {
        // no exact alarms: the "a few minutes late" note with its setting
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val tomorrow = LocalDate.now(ZoneId.of("Asia/Yerevan")).plusDays(1).atTime(9, 0).atZone(ZoneId.of("Asia/Yerevan"))
        screen(chat(), input = "Lunch at one?", pick = SchedulePick(tomorrow.toInstant().toEpochMilli(), "c1"))
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Times are in Yerevan time, GMT+4.").assertExists()
        compose.onNodeWithText("May be sent a few minutes late.").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/chat_schedule_picker_time.png")
    }

    @Test
    fun panelAboveComposer() {
        screen(chat(rows))
        compose.onNodeWithText("2 scheduled, 1 not sent").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_scheduled_panel.png")
    }

    @Test
    fun panelShowsTheNextRowThatGoesOutNotABlockedOne() {
        val blocked = row("b", "Yesterday's", "2030-03-13T09:00", ScheduledStore.BLOCKED, BlockReason.ENCRYPTION_CHANGED)
        val pending = row("p", "Tomorrow's", "2030-03-15T10:00")
        screen(chat(listOf(blocked, pending)))
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val locale = context.resources.configuration.locales[0]
        compose.onNodeWithText(scheduledTime(context, locale, pending.due)).assertExists()
        compose.onNodeWithText(scheduledTime(context, locale, blocked.due)).assertDoesNotExist()
    }

    @Test
    fun panelWithEveryRowBlockedSaysWhy() {
        screen(chat(listOf(row("b", "Yesterday's", "2030-03-13T09:00", ScheduledStore.BLOCKED, BlockReason.ENCRYPTION_CHANGED))))
        compose.onNodeWithText("Not sent: the chat's encryption changed.").assertExists()
        compose.onNodeWithText("1 scheduled message not sent").assertExists()
    }

    @Test
    fun sheetWithBlockedRow() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { ScheduledSheetContent(rows, ChatScreenshotTest.FakeActions) }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Not sent: a new key needs your decision.").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_scheduled_sheet.png")
    }
}
