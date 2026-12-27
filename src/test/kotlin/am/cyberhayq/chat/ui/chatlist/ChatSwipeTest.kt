package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.annotation.SuppressLint
import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.LayoutDirection
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** What a swipe on a chat in the list does (Interface settings, `tatrak_chat_swipe`): switch folders by default, else one action. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChatSwipeTest {

    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val calls = mutableListOf<String>()
    private val tabs = mutableListOf<MainTab>()

    private val actions =
        object : ChatListActions by NoListActions {
            override fun openChat(uuid: String) { calls += "open $uuid" }
            override fun setArchived(uuids: List<String>, archived: Boolean) { calls += "archive $uuids $archived" }
            override fun setPinned(uuids: List<String>, pinned: Boolean) { calls += "pin $uuids $pinned" }
            override fun setMuted(uuids: List<String>, till: Instant?) { calls += "mute $uuids ${till ?: "off"}" }
            override fun markRead(uuids: List<String>) { calls += "read $uuids" }
            override fun delete(uuids: List<String>) { calls += "delete $uuids" }
        }

    private fun chat(id: String, title: String, unread: Int = 0, pinned: Boolean = false, muted: Boolean = false, archived: Boolean = false, saved: Boolean = false, group: Boolean = false) =
        ChatListItem(
            ongoingCall = false, mentionsOnly = false, isSavedMessages = saved, previewMediaKey = null, previewThumbnail = null,
            uuid = id, title = title, isGroup = group, preview = "text", previewSender = null, isDraft = false, isServicePreview = false,
            isTyping = false, timestamp = System.currentTimeMillis(), unreadCount = unread, isMuted = muted, isPinned = pinned,
            outgoingStatus = null, isOnline = false, isInApp = false, isArchived = archived, avatar = null,
        )

    private val state =
        ChatListState(
            loaded = true,
            chats = listOf(
                chat("saved", "Saved Messages", pinned = true, saved = true),
                chat("ani", "Ani", unread = 2),
                chat("davit", "Davit", muted = true),
                chat("team", "Dev team", group = true),
            ),
            archived = listOf(chat("old", "Old project", archived = true)),
        )

    /** All, then "Work", which also holds the archived chat. */
    private val work =
        FolderSetup(
            order = listOf("work"),
            hidden = listOf(ChatFolder.UNREAD, ChatFolder.PERSONAL, ChatFolder.GROUPS),
            folders = listOf(ChatFolder("work", "Work", listOf("davit", "old"))),
        )

    private fun list(
        swipe: String?,
        folders: FolderSetup = work,
        rtl: Boolean = false,
        archiveOpen: Boolean = false,
        selection: List<String> = emptyList(),
        query: String? = null,
        menuLayout: Boolean = false,
    ) {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString("tatrak_chat_swipe", swipe).commit()
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                TatrakTheme(darkTheme = false, style = if (menuLayout) TatrakStyle.TELEGRAM else TatrakStyle.GLASS, floatingBars = !menuLayout, barBlur = BarBlur.OFF) {
                    ChatListScreen(state, actions, folders = folders, initialArchiveOpen = archiveOpen, initialSelection = selection, initialQuery = query)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun swipeRow(title: String) {
        compose.onNodeWithText(title).performTouchInput { swipeLeft() }
        compose.waitForIdle()
    }

    @Test fun swipeSwitchesFoldersByDefault() = foldersSwitch(null)

    @Test fun swipeSwitchesFoldersWhenChosen() = foldersSwitch("folders")

    @Test fun anUnknownStoredValueSwitchesFolders() = foldersSwitch("something newer")

    private fun foldersSwitch(stored: String?) {
        list(stored)
        swipeRow("Ani")
        compose.onNodeWithText("Work").assertIsSelected()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun archiveSwipeArchivesAndUndoBringsTheChatBack() {
        list("archive")
        swipeRow("Ani")
        assertEquals(listOf("archive [ani] true"), calls)
        compose.onNodeWithText("Work").assertIsNotSelected()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(listOf("archive [ani] true", "archive [ani] false"), calls)
    }

    @Test
    fun theSameSwipeInsideTheArchiveReturnsTheChat() {
        list("archive", archiveOpen = true)
        swipeRow("Old project")
        assertEquals(listOf("archive [old] false"), calls)
    }

    @Test
    fun anArchivedChatInAFolderIsReturnedToo() {
        list("archive")
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        swipeRow("Old project")
        assertEquals(listOf("archive [old] false"), calls)
    }

    @Test
    fun swipeBackStillLeavesTheArchive() {
        list("archive", archiveOpen = true)
        compose.onNodeWithText("Old project").performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Ani").assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun pinSwipePinsAndUnpins() {
        list("pin")
        swipeRow("Ani")
        swipeRow("Saved Messages")
        assertEquals(listOf("pin [ani] true", "pin [saved] false"), calls)
    }

    @Test
    fun readSwipeMarksOnlyAnUnreadChat() {
        list("read")
        swipeRow("Ani")
        swipeRow("Dev team")
        assertEquals(listOf("read [ani]"), calls)
    }

    @Test
    fun muteSwipeAsksForHowLongAndUnmutesAtOnce() {
        list("mute")
        swipeRow("Davit")
        assertEquals(listOf("mute [davit] off"), calls)
        swipeRow("Ani")
        assertEquals(1, calls.size)
        compose.onNodeWithText(app.getString(R.string.until_further_notice)).performClick()
        compose.waitForIdle()
        assertEquals("mute [ani] ${Instant.MAX}", calls.last())
    }

    @Test
    fun deleteSwipeAsksFirst() {
        list("delete")
        swipeRow("Ani")
        compose.onNodeWithText(app.getString(R.string.cancel)).performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText("Ani").assertIsDisplayed()
        swipeRow("Ani")
        compose.onNodeWithText(app.getString(R.string.tatrak_delete)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("delete [ani]"), calls)
    }

    @Test
    fun withAnActionFoldersAreSwitchedByTheirNamesOnly() {
        list("pin")
        swipeRow("Ani")
        compose.onNodeWithText("Work").assertIsNotSelected()
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Work").assertIsSelected()
        compose.onNodeWithText("Davit").performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Work").assertIsSelected()
        swipeRow("Davit")
        assertEquals(listOf("pin [ani] true", "pin [davit] true"), calls)
    }

    @Test
    fun aShortDragDoesNothing() {
        list("archive")
        compose.onNodeWithText("Ani").performTouchInput {
            swipe(center, center.copy(x = center.x - width * 0.15f), durationMillis = 800)
        }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        swipeRow("Ani")
        assertEquals(listOf("archive [ani] true"), calls)
    }

    @Test
    fun theRowFollowsTheFingerAndShowsTheAction() {
        for (action in listOf("archive", "delete")) {
            if (action == "archive") list(action)
            else PreferenceManager.getDefaultSharedPreferences(app).edit().putString("tatrak_chat_swipe", action).commit()
            compose.waitForIdle()
            compose.onNodeWithText("Ani").performTouchInput {
                down(center)
                repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(-width * 0.025f, 0f)) }
            }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_swipe_$action.png")
            compose.onNodeWithText("Ani").performTouchInput { cancel() }
            compose.waitForIdle()
        }
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun theHiddenArchiveDrawsNothingUnderAShortList() {
        list("folders")
        val row = compose.onNodeWithText("Dev team").fetchSemanticsNode().boundsInRoot
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val y = row.bottom.toInt() + 150
        assertEquals(pixels[pixels.width - 40, y], pixels[40, y])
    }

    @Test
    fun rightToLeftSwipesTheOtherWay() {
        list("archive", rtl = true)
        swipeRow("Ani")
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText("Ani").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(listOf("archive [ani] true"), calls)
    }

    @Test
    fun selectingChatsTurnsTheSwipeOff() {
        list("archive", selection = listOf("davit"))
        swipeRow("Ani")
        assertEquals(emptyList<String>(), calls)
        // nor does it count as a tap that selects the row
        compose.onAllNodesWithText("1").assertCountEquals(2) // the bar's count and All's unread badge
        compose.onNodeWithContentDescription("Cancel selection").performClick()
        compose.waitForIdle()
        swipeRow("Ani")
        assertEquals(listOf("archive [ani] true"), calls)
    }

    @Test
    fun searchKeepsTheSwipeOff() {
        list("archive", query = "")
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        swipeRow("Ani")
        assertEquals(emptyList<String>(), calls)
    }

    /** With no folder after All a swipe forward used to belong to the main tabs. */
    @Test
    fun theMainTabsLeaveTheSwipeToTheChat() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString("tatrak_chat_swipe", "archive").commit()
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, floatingBars = true, barBlur = BarBlur.OFF) {
                MainTabs(MainTab.CHATS, DockItems.DEFAULT, {}, { tab, backdrop, _ -> TabDock(tab, null, { tabs += it }, backdrop) }, onSwipe = { tabs += it }) {
                    ChatListScreen(state, actions, onTab = { tabs += it }, folders = FolderSetup(order = emptyList()))
                }
            }
        }
        compose.waitForIdle()
        swipeRow("Ani")
        assertEquals(listOf("archive [ani] true"), calls)
        assertTrue("the swipe also switched the main tab: $tabs", tabs.isEmpty())
    }

    @Test
    fun theSideMenuStillOpensWithTheOppositeSwipe() {
        list("archive", menuLayout = true)
        swipeRow("Ani")
        assertEquals(listOf("archive [ani] true"), calls)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        assertEquals(1, calls.size)
    }

    @SuppressLint("RestrictedApi")
    @Test
    fun theInterfaceSettingsOfferTheSixActions() {
        val screen = PreferenceManager(app).inflateFromResource(app, R.xml.preferences_interface, null)
        val setting = screen.findPreference<ListPreference>("tatrak_chat_swipe")
        assertNotNull("no swipe setting", setting)
        assertEquals(listOf("folders", "archive", "pin", "read", "mute", "delete"), setting!!.entryValues.map { it.toString() })
        assertEquals(6, setting.entries.size)
        assertEquals("folders", setting.value)
    }
}
