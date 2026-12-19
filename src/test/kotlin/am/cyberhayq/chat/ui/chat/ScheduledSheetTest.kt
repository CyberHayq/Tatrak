package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.scheduled.NoAxolotlStore
import am.cyberhayq.chat.scheduled.NoPushRenewal
import am.cyberhayq.chat.scheduled.OpenPlatformDatabase
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.scheduled.ScheduledDispatcher
import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.scheduled.TestApp
import am.cyberhayq.chat.scheduled.TestService
import am.cyberhayq.chat.storage.media.supportDatabase
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The scheduled panel and sheet over a real store and dispatcher. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp-xxhdpi",
    shadows = [NoAxolotlStore::class, NoPushRenewal::class, OpenPlatformDatabase::class, PlatformDatabase::class],
)
class ScheduledSheetTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sqlite = SQLiteDatabase.create(null).also { ScheduledStore.createTable(supportDatabase(it)) }
    private val service = TestService(app, sqlite)
    private lateinit var dispatcher: ScheduledDispatcher
    private val chat by lazy { service.chat("ani@example.com") }
    private var rows by mutableStateOf<List<ScheduledStore.Row>>(emptyList())

    @Before fun setUp() {
        service.restoredFromDatabaseLatch.countDown()
        dispatcher = service.dispatcher().also { ScheduledDispatcher.instance = it }
    }

    @After fun close() {
        ScheduledDispatcher.instance = null
        sqlite.close()
    }

    /** What the chat screen's snapshot reads after each change. */
    private fun reload() {
        rows = scheduledFor(service, chat.uuid)
    }

    private fun show(actions: ChatActions) {
        reload()
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatScreen(
                    state = ChatState(loaded = true, conversationUuid = chat.uuid, composer = ComposerInfo(hint = "Send message", canSchedule = true), scheduled = rows),
                    input = TextFieldValue(),
                    onInputChange = {},
                    reply = null,
                    actions = actions,
                    voice = MutableStateFlow(VoicePlayback()),
                    recording = MutableStateFlow(VoiceRecording()),
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun deletingTheLastRowHidesPanelAndSheet() {
        dispatcher.schedule(chat, "Happy birthday", System.currentTimeMillis() + 3_600_000).get()
        show(
            object : NoChatActions() {
                override fun deleteScheduled(row: ScheduledStore.Row) {
                    assertTrue(dispatcher.delete(row.uuid, row.state, row.reason).get())
                    reload()
                }
            }
        )
        compose.onNodeWithText("1 scheduled message").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Scheduled messages").assertExists()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Scheduled messages").assertDoesNotExist()
        compose.onNodeWithText("1 scheduled message").assertDoesNotExist()
        assertTrue(ScheduledStore { supportDatabase(sqlite) }.apply { load() }.forConversation(chat.uuid).isEmpty())
    }

    @Test
    fun sendNowTwiceSendsOnce() {
        dispatcher.schedule(chat, "Happy birthday", System.currentTimeMillis() + 3_600_000).get()
        val results = ArrayList<Boolean>()
        var seen: ScheduledStore.Row? = null
        show(
            object : NoChatActions() {
                override fun sendScheduledNow(row: ScheduledStore.Row) {
                    seen = row
                    results += dispatcher.sendNow(row.uuid, row.state, row.reason).get()
                    reload()
                }
            }
        )
        compose.onNodeWithText("1 scheduled message").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Send now").performClick()
        compose.waitForIdle()
        // a second tap on the row as it was shown (a double tap, or a sheet that had not updated yet)
        val row = seen!!
        results += dispatcher.sendNow(row.uuid, row.state, row.reason).get()
        assertEquals(listOf(true, false), results)
        assertEquals(listOf("Happy birthday"), service.sent.map { it.body })
        compose.onNodeWithText("1 scheduled message").assertDoesNotExist()
        assertFalse(rows.any { it.uuid == row.uuid })
    }
}
