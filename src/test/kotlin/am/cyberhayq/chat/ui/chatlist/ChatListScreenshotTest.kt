package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.common.TAB_INDICATOR_TAG
import org.junit.Assert.assertNotEquals
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.test.assertIsFocused
import am.cyberhayq.chat.ui.common.assertWhiteGlyph
import am.cyberhayq.chat.ui.common.assertOneSelectionBar
import androidx.compose.ui.test.hasSetTextAction
import am.cyberhayq.chat.ui.media.MediaTab
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.media.MediaItem
import am.cyberhayq.chat.activity.ActivityStore
import androidx.compose.ui.platform.LocalView
import android.view.View
import am.cyberhayq.chat.ui.sideNavigationBar
import am.cyberhayq.chat.ui.assertNoTextUnderSideBar
import am.cyberhayq.chat.ui.accounts.AccountMark
import am.cyberhayq.chat.ui.accounts.ChatAccount
import am.cyberhayq.chat.ui.accounts.LocalAccountMark
import am.cyberhayq.chat.ui.search.SearchResult
import am.cyberhayq.chat.ui.search.SearchState
import am.cyberhayq.chat.ui.theme.Accent
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.LocalBarBlur
import am.cyberhayq.chat.ui.theme.NightBackground
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.glassBackdrop
import am.cyberhayq.chat.ui.theme.rememberBarBackdrop
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import eu.siacs.conversations.R
import org.robolectric.RuntimeEnvironment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import am.cyberhayq.chat.ui.verifyKeyScreen
import androidx.compose.ui.test.isDisplayed
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the chat list on the JVM so the UI can be checked without a device.
 * Images land in build/outputs/roborazzi.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChatListScreenshotTest {

    @get:Rule val compose = createComposeRule()

    @Test fun accountFailureOpensAffectedAccountTelegram() = connectionStatus(TatrakStyle.TELEGRAM, "connection_telegram")
    @Test fun accountFailureOpensAffectedAccountGlass() = connectionStatus(TatrakStyle.GLASS, "connection_glass")
    @Test fun accountFailureOpensAffectedAccountSlate() = connectionStatus(TatrakStyle.SLATE_SEA, "connection_slate")

    private fun connectionStatus(style: TatrakStyle, image: String) {
        var opened: String? = null
        val actions = object : ChatListActions by NoListActions {
            override fun openAccount(uuid: String) { opened = uuid }
        }
        val state = ChatListState(loaded = true, connecting = true, connections = listOf(
            AccountConnection("second", "me@two.example", eu.siacs.conversations.entities.Account.State.UNAUTHORIZED),
        ))
        compose.setContent { TatrakTheme(darkTheme = false, style = style) { ChatListScreen(state, actions) } }
        compose.onNodeWithText("Connecting…").assertIsDisplayed()
        compose.onNodeWithText("me@two.example: Unauthorized").assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("second", opened)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$image.png")
    }

    @Test
    fun activityShowsAccountProblemsOutsideTheChatFilter() {
        var showActivity by mutableStateOf(false)
        var openedAccount: String? = null
        val actions = object : ChatListActions by NoListActions {
            override fun openAccount(uuid: String) { openedAccount = uuid }
        }
        val state = ChatListState(
            loaded = true,
            selectedAccount = "first",
            connections = listOf(AccountConnection("second", "me@two.example", eu.siacs.conversations.entities.Account.State.UNAUTHORIZED)),
        )
        compose.setContent {
            TatrakTheme(darkTheme = true, style = TatrakStyle.GLASS, floatingBars = true, barBlur = BarBlur.OFF) {
                if (showActivity) {
                    ActivityFeedScreen(state.connections, state.loaded, { showActivity = false }, actions::openAccount)
                } else {
                    // with a bottom bar Activity is on the Profile page
                    ProfilePage(
                        null, null, {}, {}, {},
                        menu = menuSections(actions, DockItems.DEFAULT, onArchive = null, canInvite = false, onOpenActivity = { showActivity = true }, blogUnread = 0),
                    )
                }
            }
        }
        val error = compose.onNodeWithText("me@two.example: Unauthorized")
        error.assertDoesNotExist()
        compose.onNodeWithText("Activity").performClick()
        error.assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/activity_feed_account_problem.png")
        error.performClick()
        assertEquals("second", openedAccount)
        compose.onNodeWithContentDescription("Back").performClick()
        error.assertDoesNotExist()
    }

    @Test
    fun activityFiltersPendingInvitationsAndContactRequests() {
        val room = eu.siacs.conversations.xmpp.Jid.of("group@conference.example")
        val inviter = eu.siacs.conversations.xmpp.Jid.of("anna@example.org")
        val sender = eu.siacs.conversations.xmpp.Jid.of("bob@example.org")
        val liveSender = eu.siacs.conversations.xmpp.Jid.of("mira@example.org")
        val invite = ActivityStore.Entry("i", "first", room, true, inviter, room, null, 2)
        val request = ActivityStore.Entry("r", "first", sender, false, sender, null, "Hello", 1)
        val liveRequest = ActivityStore.Entry("live", "first", liveSender, false, liveSender, null, null, 3)
        var entries by mutableStateOf(listOf(
            ActivityItem(invite, "owner@example.org", null, canAct = true),
            ActivityItem(request, "owner@example.org", null, canAct = false),
            ActivityItem(liveRequest, "", null, canAct = true, inRoster = true),
        ))
        var accepted: ActivityStore.Entry? = null
        var rejected: ActivityStore.Entry? = null
        var dismissed: ActivityStore.Entry? = null
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ActivityFeedScreen(
                    listOf(AccountConnection("other", "me@two.example", eu.siacs.conversations.entities.Account.State.UNAUTHORIZED)),
                    loaded = true, onBack = {}, onAccount = {}, entries = entries,
                    onAccept = { accepted = it }, onReject = { rejected = it },
                    onDismiss = { entry ->
                        dismissed = entry
                        entries = entries.filterNot { it.entry == entry }
                    },
                )
            }
        }
        compose.onNodeWithText("Group invitation").assertIsDisplayed()
        compose.onNodeWithText("Waiting for the server to confirm the request").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/activity_feed_pending.png")
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.onNodeWithText("Invitations").assertIsSelected()
        compose.onNodeWithText("Contact request").assertDoesNotExist()
        compose.onNodeWithText("Join").performClick()
        compose.onNodeWithText("Dismiss").performClick()
        assertEquals(invite, accepted)
        assertEquals(invite, dismissed)
        assertEquals(null, rejected)
        compose.onNodeWithText("Contact requests").performClick()
        compose.onNodeWithText("Group invitation").assertDoesNotExist()
        compose.onNodeWithText("Waiting for the server to confirm the request").assertIsDisplayed()
        compose.onNodeWithText("Add back").assertIsNotEnabled()
        compose.onNodeWithText("Dismiss").assertIsEnabled().performClick()
        assertEquals(request, dismissed)
        assertEquals(null, rejected)
        compose.onNodeWithText("Waiting for the server to confirm the request").assertDoesNotExist()
        compose.onNodeWithText("Allow").assertIsEnabled()
        compose.onNodeWithText("Reject request").assertIsEnabled().performClick()
        assertEquals(liveRequest, rejected)
        compose.onNodeWithText("Account problems").performClick()
        compose.onNodeWithText("Contact request").assertDoesNotExist()
        compose.onNodeWithText("me@two.example: Unauthorized").assertIsDisplayed()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onNodeWithText("Contact requests").assertIsSelected()
        compose.onNodeWithText("Allow").assertIsDisplayed()
    }

    @Test
    fun chatListLight() = capture(darkTheme = false, "chat_list_light")

    @Test
    @Config(qualifiers = "+night")
    fun chatListDark() = capture(darkTheme = true, "chat_list_dark")

    @Test
    fun chatListDrawerLight() = drawer(darkTheme = false, Accent.BLUE, "chat_list_drawer_light")

    @Test
    @Config(qualifiers = "+night")
    fun chatListDrawerAmoledDark() = drawer(darkTheme = true, Accent.RED, "chat_list_drawer_amoled_dark", NightBackground.AMOLED)

    @Test
    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun chatListDrawerNarrow() = drawer(darkTheme = false, Accent.BLUE, "chat_list_drawer_narrow")

    @Test
    @Config(qualifiers = "w800dp-h1000dp-xxhdpi")
    fun chatListDrawerWide() = drawer(darkTheme = false, Accent.BLUE, "chat_list_drawer_wide")

    /** A landscape phone: with every item shown the drawer scrolls, so Settings stays reachable. */
    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xxhdpi")
    fun shortDrawerScrollsToSettings() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        compose.runOnIdle { NewChatFab.set(app, false) }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = false) {
                ChatListDrawer(AccountHeader("Test", "test@example.am", null), NoListActions, onArchive = {}, canInvite = true) {}
            }
        }
        compose.onNodeWithText("Settings").assertIsNotDisplayed()
        compose.onNodeWithText("Settings").performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_drawer_short_scrolled.png")
        compose.runOnIdle { NewChatFab.set(app, true) }
    }

    private fun drawer(darkTheme: Boolean, accent: Accent, name: String, night: NightBackground = NightBackground.BLUE_GREY) {
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme, accent = accent, dynamicColors = false, nightBackground = night) {
                ChatListDrawer(AccountHeader("Test", "test@example.am", null), NoListActions, canInvite = true) {}
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** "Invite to server" shows only when an account can invite, and calls the classic picker. */
    @Test
    fun drawerInviteToServer() {
        var invited = 0
        val actions = object : ChatListActions by NoListActions { override fun inviteToServer() { invited++ } }
        var canInvite by mutableStateOf(false)
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListDrawer(null, actions, canInvite = canInvite) {} } }
        compose.onNodeWithText("Invite to server").assertDoesNotExist()
        canInvite = true
        compose.onNodeWithText("Invite to server").performClick()
        assertEquals(1, invited)
    }

    /** Issue #6: Saved messages is always in the drawer and closes it on the way to the chat. */
    @Test
    fun drawerSavedMessages() {
        var opened = 0
        var closed = 0
        val actions = object : ChatListActions by NoListActions { override fun openSavedMessages() { opened++ } }
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListDrawer(null, actions, canInvite = false) { closed++ } } }
        compose.onNodeWithText("Saved messages").assertHasClickAction().performClick()
        assertEquals(1, opened)
        assertEquals(1, closed)
    }

    @Test
    fun chatListEmpty() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(ChatListState(loaded = true), NoListActions)
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_empty.png")
    }

    /** A phone on its side with three-button navigation: the times ran under the bar (found 2026-12-14). */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun chatListClearOfSideNavigationBar() {
        var floating by mutableStateOf(false)
        var style by mutableStateOf(TatrakStyle.TELEGRAM)
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            TatrakTheme(darkTheme = false, style = style, floatingBars = floating) { ChatListScreen(sampleState(), NoListActions) }
        }
        for ((s, f) in listOf(TatrakStyle.TELEGRAM to false, TatrakStyle.TELEGRAM to true, TatrakStyle.GLASS to false, TatrakStyle.GLASS to true)) {
            compose.runOnIdle { style = s; floating = f }
            compose.runOnIdle { sideNavigationBar(view) }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_side_bar_${s.name.lowercase()}_$f.png")
            compose.assertNoTextUnderSideBar("$s floating=$f")
        }
    }

    @Test
    fun chatListSelection() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(sampleState(), NoListActions, initialSelection = listOf("chat-3", "chat-4"))
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_selection.png")
    }

    @Test
    fun chatListArchive() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(sampleState(), NoListActions, initialArchiveOpen = true)
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive.png")
    }

    // ---- hidden archive and the drawer by swipe ----

    @Test
    fun drawerStaysOpenAfterRecreate() {
        val restore = StateRestorationTester(compose)
        var drawer: DrawerController? = null
        restore.setContent { drawer = rememberDrawerController() }
        compose.runOnIdle { drawer!!.open() }
        compose.waitForIdle()
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertEquals(1f, drawer!!.progress) }
    }

    @Test
    fun gestureDecisions() {
        assertTrue(drawerOpensOnRelease(0.4f, 0f, wasOpen = false))
        assertFalse(drawerOpensOnRelease(0.3f, 0f, wasOpen = false))
        assertTrue(drawerOpensOnRelease(0.1f, 600f, wasOpen = false)) // fling opens
        assertTrue(drawerOpensOnRelease(0.7f, 0f, wasOpen = true)) // stays open
        assertFalse(drawerOpensOnRelease(0.6f, 0f, wasOpen = true))
        assertFalse(drawerOpensOnRelease(0.9f, -600f, wasOpen = true)) // fling back closes
        assertTrue(archiveShowsOnRelease(170, 200))
        assertFalse(archiveShowsOnRelease(169, 200))
        assertFalse(archiveShowsOnRelease(0, 0))
        assertEquals(0.45f, archivePullShare(0, 200), 0.001f)
        assertEquals(0.2f, archivePullShare(200, 200), 0.001f)
        assertEquals(0.45f, archivePullShare(10, 0), 0.001f)
        // Telegram drops the fraction per event: 8 px at the start follows 3 px, not 3.6; a tiny move still 1 px
        assertEquals(3f, archivePullFollow(8f, 0, 200), 0f)
        assertEquals(1f, archivePullFollow(2f, 100, 200), 0f)
        assertEquals(0.5f, archivePullFollow(0.5f, 0, 200), 0f)
    }

    /** While pulled into view the row is covered by the foreground; past the threshold it says "Release". */
    @Test
    fun pullForegroundCoversTheRowWhileDragging() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions) } }
        val list = compose.onNodeWithText("Saved Messages")
        list.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)); moveBy(androidx.compose.ui.geometry.Offset(0f, 200f)) }
        compose.onNodeWithText("Swipe down to see archive").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive_pull_half.png")
        // the row resists (about 2.5 rows of finger travel) and must have been coming in for 200 ms
        list.performTouchInput { advanceEventTime(ARCHIVE_MIN_PULL_MS); moveBy(androidx.compose.ui.geometry.Offset(0f, 800f)) }
        compose.onNodeWithText("Release to see archive").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive_pull_release.png")
        // released: the foreground shrinks onto the avatar (Telegram's out animation), then the real row shows
        compose.mainClock.autoAdvance = false
        list.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(120)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive_morph.png")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Release to see archive").assertDoesNotExist()
        compose.onNodeWithText("Archive").assertIsDisplayed()
        compose.onNodeWithText("Old project").assertDoesNotExist()
    }

    /** The archive drops in instead of replacing the list at once. */
    @Test
    fun theArchiveSlidesIn() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions) } }
        fullPull()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Archive").performClick()
        compose.mainClock.advanceTimeBy(180)
        // part-way: the list is gone, the archive is dropping in and fading in
        compose.onNodeWithText("Old project").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive_opening.png")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Saved Messages").assertDoesNotExist()
        compose.onNodeWithText("Old project").assertIsDisplayed()
    }

    /** A slow pull with the row 85% in view leaves it there (Telegram); the archive opens only on a tap. */
    private fun fullPull() {
        compose.onNodeWithText("Saved Messages").performTouchInput { swipeDown(startY = top + 10f, endY = top + 1800f, durationMillis = 600) }
        compose.waitForIdle()
    }

    /** Released with less than 85% of the row in view: it slides back out (Telegram). */
    @Test
    fun aPartialPullHidesTheRowAgain() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState(), NoListActions) } }
        compose.onNodeWithText("Saved Messages").performTouchInput {
            down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)); moveBy(androidx.compose.ui.geometry.Offset(0f, 200f))
            advanceEventTime(ARCHIVE_MIN_PULL_MS); up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
        compose.onNodeWithText("Swipe down to see archive").assertIsNotDisplayed()
        compose.onNodeWithText("Old project").assertDoesNotExist()
    }

    /** The first archiving tells where the hidden archive is (Telegram's archive hint); later ones do not. */
    @Test
    fun theFirstArchivingShowsTheArchiveHintOnce() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions) } }
        val hint = "Swipe the list down from the top to see the archive."
        fun archiveFirstChat() {
            compose.onNodeWithText("Saved Messages").performTouchInput { longClick() }
            compose.onNodeWithContentDescription("Archive").performClick()
            compose.waitForIdle()
        }
        archiveFirstChat()
        compose.onNodeWithText(hint, substring = true).assertExists()
        archiveFirstChat()
        compose.onNodeWithText("Chat archived", substring = true).assertExists()
        compose.onNodeWithText(hint, substring = true).assertDoesNotExist()
    }

    /** Pulled in quickly, held still past 200 ms, released: the row stays and the release still ticks once. */
    @Test
    fun aHeldPullTicksOnRelease() {
        var ticks = 0
        val haptics = object : androidx.compose.ui.hapticfeedback.HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) { ticks++ }
        }
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides haptics) {
                    ChatListScreen(sampleState(), NoListActions)
                }
            }
        }
        compose.onNodeWithText("Saved Messages").performTouchInput {
            down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)); moveBy(androidx.compose.ui.geometry.Offset(0f, 1200f))
            advanceEventTime(ARCHIVE_MIN_PULL_MS + 50); up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Archive").assertIsDisplayed()
        assertEquals(1, ticks)
    }

    /** A quick jerk pulls the whole row in but under 200 ms: the row slides back out (Telegram's minPullingTime). */
    @Test
    fun aQuickFullPullHidesTheRowAgain() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState(), NoListActions) } }
        compose.onNodeWithText("Saved Messages").performTouchInput {
            down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)); moveBy(androidx.compose.ui.geometry.Offset(0f, 1200f)); moveBy(androidx.compose.ui.geometry.Offset(0f, 10f)); up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Old project").assertDoesNotExist()
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
    }

    @Test
    fun aShortPullHidesTheRowAgain() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState(), NoListActions) } }
        compose.onNodeWithText("Saved Messages").performTouchInput { swipeDown(startY = centerY, endY = centerY + 50f) }
        compose.waitForIdle()
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
    }

    private fun pinArchive() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        setArchiveHidden(app, false)
    }

    @Test
    fun archiveRowIsHiddenUntilPulledAndPinnedOnRequest() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState(), NoListActions) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive_hidden.png")
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
        compose.onNodeWithText("Saved Messages").assertIsDisplayed()
    }

    @Test
    fun pinnedArchiveRowShowsAtTheTop() {
        pinArchive()
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions) } }
        compose.onNodeWithText("Archive").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive_pinned.png")
    }

    @Test
    fun emptyArchiveHasNoRow() {
        pinArchive()
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState().copy(archived = emptyList()), NoListActions) } }
        compose.onNodeWithText("Archive").assertDoesNotExist()
    }

    @Test
    fun longPressOnTheArchiveRowOffersToHideIt() {
        pinArchive()
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions) } }
        compose.onNodeWithText("Archive").performTouchInput { longClick() }
        compose.onNodeWithText("Hide above list").assertExists().performClick()
        compose.waitForIdle()
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        assertTrue(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(app).getBoolean(ARCHIVE_HIDDEN_KEY, false)
        )
    }

    @Test
    fun aFullPullShowsTheRowAndATapOpensTheArchive() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState(), NoListActions) } }
        fullPull()
        compose.onNodeWithText("Old project").assertDoesNotExist()
        compose.onNodeWithText("Archive").assertIsDisplayed()
        compose.onNodeWithText("Swipe down to see archive").assertDoesNotExist()
        compose.onNodeWithText("Release to see archive").assertDoesNotExist()
        compose.onNodeWithText("Archive").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Old project").assertExists()
        // back in the list, the row is hidden again (Telegram)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Saved Messages").assertIsDisplayed()
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
    }

    /** A drag that starts lower down stops at the first chat: no accidental archive (owner, 2026-11-06). */
    @Test
    fun aDragFromLowerDownStopsAtTheFirstChat() {
        val sample = sampleState()
        val long = sample.copy(chats = (0 until 4).flatMap { n -> sample.chats.map { it.copy(uuid = "${it.uuid}-$n", title = "${it.title} $n") } })
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(long, NoListActions) } }
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 100f, endY = top + 1000f, durationMillis = 1500) }
        compose.waitForIdle()
        compose.onNodeWithText(long.chats.first().title).assertIsNotDisplayed()
        compose.onRoot().performTouchInput { swipeDown(startY = top + 600f, endY = bottom - 10f, durationMillis = 1500) }
        compose.waitForIdle()
        compose.onNodeWithText("Old project").assertDoesNotExist()
        compose.onNodeWithText(long.chats.first().title).assertIsDisplayed()
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
        // a fresh pull from the top still shows the row
        compose.onRoot().performTouchInput { swipeDown(startY = top + 600f, endY = bottom - 10f, durationMillis = 600) }
        compose.waitForIdle()
        compose.onNodeWithText("Archive").assertIsDisplayed()
        compose.onNodeWithText("Old project").assertDoesNotExist()
    }

    /** A chat that gets a message moves to the top and shows there, not just above the screen. */
    @Test
    fun aChatMovingToTheTopIsShown() {
        // longer than the screen: in a short list the end gap clamps the scroll and hides the bug
        val sample = sampleState()
        val base = sample.copy(chats = (0 until 4).flatMap { n -> sample.chats.map { it.copy(uuid = "${it.uuid}-$n", title = "${it.title} $n") } })
        var state by mutableStateOf(base)
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(state, NoListActions) } }
        compose.waitForIdle()
        val moved = base.chats.last()
        state = base.copy(chats = listOf(moved) + base.chats.dropLast(1))
        compose.waitForIdle()
        compose.onNodeWithText(moved.title).assertIsDisplayed()
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
    }

    /** The list comes back from the search scrolled as it was left. */
    @Test
    fun theListKeepsItsScrollBehindTheSearch() {
        var back: androidx.activity.OnBackPressedDispatcher? = null
        val sample = sampleState()
        val long = sample.copy(chats = (0 until 4).flatMap { n -> sample.chats.map { it.copy(uuid = "${it.uuid}-$n", title = "${it.title} $n") } })
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) {
                back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                ChatListScreen(long, NoListActions)
            }
        }
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 100f, endY = top + 1000f, durationMillis = 1500) }
        compose.waitForIdle()
        val chat = compose.onNodeWithText(long.chats[9].title)
        val top = chat.getUnclippedBoundsInRoot().top
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertExists()
        compose.runOnIdle { back!!.onBackPressed() }
        compose.waitForIdle()
        assertEquals(top, chat.getUnclippedBoundsInRoot().top)
        assertTrue(chat.isDisplayed())
    }

    /** Scrolled to the very end, where the room for the buttons is part of the way: the search leaves the list there too. */
    @Test fun theEndOfAFloatingListStaysBehindTheSearch() = theEndStays(TatrakStyle.TELEGRAM, floating = true)

    @Test fun theEndOfASlateListStaysBehindTheSearch() = theEndStays(TatrakStyle.SLATE_SEA, floating = false)

    @Test fun theEndOfAClassicListStaysBehindTheSearch() = theEndStays(TatrakStyle.TELEGRAM, floating = false)

    private fun theEndStays(style: TatrakStyle, floating: Boolean) {
        var back: androidx.activity.OnBackPressedDispatcher? = null
        val long = longState().copy(archived = emptyList())
        compose.setContent {
            TatrakTheme(darkTheme = false, style = style, floatingBars = floating) {
                back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                ChatListScreen(long, NoListActions)
            }
        }
        repeat(4) { compose.onRoot().performTouchInput { swipeUp(startY = bottom - 400f, endY = top + 600f, durationMillis = 200) } }
        compose.waitForIdle()
        val last = compose.onNodeWithText(long.chats.last().title)
        val top = last.getUnclippedBoundsInRoot().top
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.runOnIdle { back!!.onBackPressed() }
        compose.waitForIdle()
        assertEquals(top, last.getUnclippedBoundsInRoot().top)
    }

    /** The search's tabs are taller than the folders': the list glides to its place as they fade, it does not jump at the end. */
    @Test
    fun theListGlidesBackAsTheFloatingSearchCloses() {
        var back: androidx.activity.OnBackPressedDispatcher? = null
        val long = longState().copy(archived = emptyList())
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = true) {
                back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                ChatListScreen(long, NoListActions)
            }
        }
        val first = compose.onNodeWithText(long.chats.first().title)
        fun top() = first.getUnclippedBoundsInRoot().top.value
        val rest = top()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { back!!.onBackPressed() }
        val tops = List(30) { compose.mainClock.advanceTimeBy(16); top() }
        assertEquals(rest, tops.last(), 0.5f)
        val step = tops.zipWithNext { a, b -> kotlin.math.abs(a - b) }.max()
        assertTrue("jumps by $step dp: $tops", step < 5f)
    }

    /** The search fades in over the leaving list instead of replacing it at once. */
    @Test fun theSearchFadesOverTheList() = searchFades(floating = false)

    @Test fun theSearchFadesOverAFloatingList() = searchFades(floating = true)

    private fun searchFades(floating: Boolean) {
        val long = longState().copy(archived = emptyList())
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = floating) { ChatListScreen(long, NoListActions) } }
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 400f, endY = top + 600f, durationMillis = 200) }
        compose.waitForIdle()
        fun rows() = compose.onRoot().captureToImage().toPixelMap().let { map -> (map.height / 3 until map.height * 2 / 3 step 3).map { map[map.width / 12, it] } }
        val list = rows()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        val between = rows()
        compose.mainClock.advanceTimeBy(1_000)
        val results = rows()
        assertNotEquals(list, results)
        assertNotEquals("the list is gone at once", results, between)
    }

    /** New chat slides away when a chat is held; a tap on it on its way out opens nothing. */
    @Test fun theLeavingNewChatButtonTakesNoTaps() = newChatLeaves(floating = false)

    @Test fun theLeavingFloatingNewChatButtonTakesNoTaps() = newChatLeaves(floating = true)

    private fun newChatLeaves(floating: Boolean) {
        var opened = 0
        val actions = object : ChatListActions by NoListActions {
            override fun newChat() { opened++ }
        }
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = floating) { ChatListScreen(sampleState(), actions) } }
        val button = compose.onNodeWithContentDescription("New chat").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { click(button) }
        assertEquals(1, opened)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(sampleState().chats[1].title).performTouchInput { longClick(durationMillis = viewConfiguration.longPressTimeoutMillis + 1) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().performTouchInput { down(button); up() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, opened)
    }

    /** Closed, the search forgets its words; opened again while it still fades, it takes the keyboard anew. */
    @Test
    fun aClosedSearchForgetsAndAQuickReopenTakesTheKeyboard() {
        var back: androidx.activity.OnBackPressedDispatcher? = null
        val saved = SaveableStateRegistry(null) { true }
        fun kept() = compose.runOnIdle { "secret words" in saved.performSave().toString() }
        // out of touch mode Android hands a lost focus straight back
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        compose.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides saved) {
                TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) {
                    back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                    ChatListScreen(sampleState(), NoListActions)
                }
            }
        }
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("secret words")
        assertTrue(kept())
        compose.runOnIdle { back!!.onBackPressed() }
        compose.mainClock.advanceTimeBy(1_000)
        assertFalse("kept after the close", kept())
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("secret words")
        compose.runOnIdle { back!!.onBackPressed() }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(80)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNodeWithText("secret words").assertDoesNotExist()
    }

    /** The last chat's row fades out before the empty screen takes its place. */
    @Test
    fun theLastChatFadesOut() {
        var state by mutableStateOf(sampleState().let { it.copy(chats = it.chats.take(1), archived = emptyList()) })
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(state, NoListActions) } }
        val title = compose.onNodeWithText(state.chats.single().title, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        fun drawn(): Boolean {
            val map = compose.onRoot().captureToImage().toPixelMap()
            val y = title.center.y.toInt()
            return (title.left.toInt() until title.right.toInt()).any { map[it, y] != map[map.width - 1, y] }
        }
        assertTrue(drawn())
        compose.mainClock.autoAdvance = false
        state = state.copy(chats = emptyList())
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_last_chat_leaving.png")
        // out of reach for a tap and TalkBack already, but still drawn
        assertTrue(drawn())
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        assertFalse(drawn())
    }

    /** The search fades out with its text and results; meanwhile only the list's own bar is there for a tap or TalkBack. */
    @Test
    fun theClosedSearchFadesOut() {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState(), NoListActions, initialQuery = "Ani") }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.mainClock.advanceTimeBy(80)
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Search").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_search_closing.png")
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.autoAdvance = true
        // opened again, the search starts empty
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasText("Ani")).assertDoesNotExist()
    }

    /** The unread badge of a chat just read fades out instead of vanishing. */
    @Test
    fun aReadChatsBadgeFades() {
        var state by mutableStateOf(sampleState())
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(state, NoListActions) } }
        compose.waitForIdle()
        val unread = state.chats.first { it.unreadCount > 0 }
        val count = compose.onAllNodesWithText(unread.unreadCount.toString(), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        // on the pill, beside the digits
        fun pixel() = compose.onRoot().captureToImage().toPixelMap()[(count.left - 6f).toInt(), count.center.y.toInt()]
        val badge = pixel()
        compose.mainClock.autoAdvance = false
        state = state.copy(chats = state.chats.map { it.copy(unreadCount = 0, isPinned = false) })
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        val half = pixel()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_badge_fading.png")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        val gone = pixel()
        assertTrue("$badge, $half, $gone", half != badge && half != gone && badge != gone)
    }

    /** Every chat archived: the row stays in sight instead of a blank list. */
    @Test
    fun everyChatArchivedKeepsTheArchiveRowInSight() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState().copy(chats = emptyList()), NoListActions) } }
        compose.onNodeWithText("Archive").assertIsDisplayed()
    }

    /** Fewer chats than fit on screen: the list still scrolls far enough to keep the row hidden. */
    @Test
    fun hiddenArchiveStaysHiddenInAShortList() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState().let { it.copy(chats = it.chats.take(3)) }, NoListActions) } }
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_archive_hidden_short.png")
        fullPull()
        compose.onNodeWithText("Archive").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Old project").assertExists()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Archive").assertIsNotDisplayed()
    }

    @Test
    fun swipeRightOpensTheDrawerOnTheFirstTabOnly() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = false) { ChatListScreen(sampleState(), NoListActions) } }
        compose.onNodeWithText("Settings").assertDoesNotExist()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_drawer_by_swipe.png")
        compose.onRoot().performTouchInput { swipeLeft(startX = right - 20f, endX = 20f) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertDoesNotExist()
        compose.onNodeWithText("Personal").performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertDoesNotExist()
    }

    /** A long press on the avatar opens the chat preview; moving the same finger right afterwards must not open the menu. */
    @Test
    fun swipeAfterAvatarLongPressKeepsTheDrawerClosed() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = false) { ChatListScreen(sampleState(), NoListActions) } }
        val row = compose.onNodeWithText("Saved Messages").fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            down(Offset(30.dp.toPx(), row.center.y))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveBy(Offset(40f, 0f)) }
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertDoesNotExist()
    }

    @Test
    fun swipeRightInTheArchiveGoesBack() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions, initialArchiveOpen = true) } }
        compose.onNodeWithText("Old project").assertExists()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Saved Messages").assertExists()
        compose.onNodeWithText("Settings").assertDoesNotExist()
    }

    /** Telegram's search: the chat named like the text, then the messages that contain it. */
    @Test
    fun chatListSearchMessages() {
        val now = System.currentTimeMillis()
        val messages =
            SearchState(
                results =
                    listOf(
                        SearchResult("m1", "Ani", "", "Meeting with the dev team moved to 11", now - 600_000L),
                        SearchResult("m2", "Family", "Mom: ", "Is the dev team coming for dinner?", now - 86_400_000L * 3),
                        SearchResult("m3", "Gor", "", "DEV builds are on the server", now - 86_400_000L * 50),
                    ),
                terms = listOf("dev"),
                searched = true,
            )
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(sampleState(), NoListActions, messages = messages, initialQuery = "dev")
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_search_messages.png")
    }

    /** The search's file tabs: loaded when first shown, then by name; a tap opens the file, the first tab has the chats again. */
    @Test
    fun searchFiles() = searchFiles(TatrakStyle.TELEGRAM, false)

    @Test
    fun searchFilesFloating() = searchFiles(TatrakStyle.GLASS, true)

    private fun searchFiles(style: TatrakStyle, floating: Boolean) {
        val files =
            listOf(
                MediaItem("m1", MediaTab.MEDIA, "IMG_1.jpg", "", R.drawable.ic_image_48dp),
                MediaItem("f1", MediaTab.FILES, "Report.pdf", "1.2 MB · 30.10.26 · Ani", R.drawable.ic_description_48dp),
                MediaItem("f2", MediaTab.FILES, "photos.zip", "34 MB · 12.10.26 · Gor", R.drawable.ic_archive_48dp),
            )
        var media by mutableStateOf(MediaState())
        val opened = mutableListOf<String>()
        val actions =
            object : ChatListActions by NoListActions {
                override fun loadSearchMedia() {
                    media = MediaState(files, loaded = true)
                }

                override fun openSearchMedia(key: String) {
                    opened += key
                }
            }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = style, floatingBars = floating) {
                ChatListScreen(sampleState(), actions, initialQuery = "", media = media)
            }
        }
        assertFalse(media.loaded)
        compose.onNodeWithText("Files").performClick()
        compose.onNodeWithText("photos.zip").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_search_files_${if (floating) "floating" else "classic"}.png")
        compose.onNode(hasSetTextAction()).performTextReplacement("report")
        compose.onNodeWithText("photos.zip").assertDoesNotExist()
        compose.onNodeWithText("Report.pdf").performClick()
        assertEquals(listOf("f1"), opened)
        compose.onNode(hasSetTextAction()).performTextReplacement("zzz")
        compose.onNodeWithText("Nothing found").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("Ani")
        compose.onNodeWithText("Chats").performClick()
        compose.onNodeWithText("Nothing found").assertDoesNotExist()
        // the row: "Ani" is in the search field too
        compose.onNode(hasText("Ani") and hasClickAction() and !hasSetTextAction()).assertIsDisplayed()
    }

    /** The selection bar's archive and delete are for chats: a file tab ends the selection. */
    @Test
    fun aFileTabEndsTheSelection() {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(sampleState(), NoListActions, initialQuery = "", media = MediaState(loaded = true))
            }
        }
        compose.onNode(hasText("Ani") and hasClickAction()).performTouchInput { longClick() }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Files").performClick()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    /** Clearing the text shows the newest file again, not the one the text had left on top. */
    @Test
    fun searchFilesStartAtTheTopAfterAnotherText() {
        val files = (1..40).map { MediaItem("f$it", MediaTab.FILES, "file $it.pdf", "", R.drawable.ic_description_48dp) }
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(sampleState(), NoListActions, initialQuery = "", media = MediaState(files, loaded = true))
            }
        }
        compose.onNodeWithText("Files").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("30")
        compose.onNodeWithText("file 30.pdf").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.onNodeWithText("file 1.pdf").assertIsDisplayed()
    }

    /** A folder opens as a screen of its own, so a swipe back returns to the list. */
    @Test
    fun folderOpensItsOwnScreen() {
        val opened = mutableListOf<String>()
        val actions =
            object : ChatFoldersActions by NoFolderActions {
                override fun open(folder: String) {
                    opened += folder
                }
            }
        compose.setContent { TatrakTheme(darkTheme = false) { ChatFoldersScreen(folders, allChats(), actions) } }
        compose.onNodeWithText("Work").performClick()
        assertEquals(listOf("work"), opened)
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatListSearchNothingDark() {
        compose.setContent {
            TatrakTheme(darkTheme = true) {
                ChatListScreen(sampleState(), NoListActions, messages = SearchState(terms = listOf("zzz"), searched = true), initialQuery = "zzz")
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_search_nothing_dark.png")
    }

    @Test
    fun searchEmptyStateWaitsForCurrentQuery() {
        var messages by mutableStateOf(SearchState(terms = listOf("old"), searched = true))
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(sampleState(), NoListActions, messages = messages, initialQuery = "zzz")
            }
        }
        compose.onNodeWithText("Nothing found").assertDoesNotExist()
        compose.runOnIdle { messages = SearchState(terms = listOf("zzz"), searched = false) }
        compose.onNodeWithText("Nothing found").assertDoesNotExist()
        compose.runOnIdle { messages = SearchState(terms = listOf("zzz"), searched = true) }
        compose.onNodeWithText("Nothing found").assertExists()
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatListVioletDark() = capture(darkTheme = true, "chat_list_violet_dark", Accent.VIOLET)

    @Test
    fun chatListAccentsAndNights() {
        var accent by mutableStateOf(Accent.BLUE)
        var style by mutableStateOf(TatrakStyle.TELEGRAM)
        var dark by mutableStateOf(false)
        var night by mutableStateOf(NightBackground.BLUE_GREY)
        compose.setContent {
            TatrakTheme(darkTheme = dark, style = style, accent = accent, nightBackground = night) {
                ChatListScreen(sampleState(), NoListActions)
            }
        }
        // every accent by day and under each night background (Telegram style)
        for (option in Accent.entries) for (mode in listOf(null) + NightBackground.entries) {
            compose.runOnIdle { accent = option; dark = mode != null; night = mode ?: NightBackground.BLUE_GREY }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_accent_${option.key}_${mode?.key ?: "day"}.png")
        }
        // Slate and Sea under the graphite and AMOLED nights (its blue-grey night is chat_list_slate_dark)
        for (mode in listOf(NightBackground.GRAPHITE, NightBackground.AMOLED)) {
            compose.runOnIdle { style = TatrakStyle.SLATE_SEA; accent = Accent.SEA; dark = true; night = mode }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_slate_${mode.key}_dark.png")
        }
        // the dock's selected item in a light accent by day (link colour, fitted to the bar)
        compose.runOnIdle { style = TatrakStyle.SLATE_SEA; accent = Accent.GOLD; dark = false }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_slate_gold_day.png")
    }

    /** Glass, Warm Glass and Tinted Glass (violet) by day and under the blue-grey night (each style's own night set). */
    @Test
    fun chatListGlassStyles() {
        var style by mutableStateOf(TatrakStyle.GLASS)
        var dark by mutableStateOf(false)
        compose.setContent {
            TatrakTheme(darkTheme = dark, style = style, accent = if (style == TatrakStyle.TINTED) Accent.VIOLET else Accent.BLUE, nightBackground = NightBackground.BLUE_GREY, barBlur = BarBlur.OFF) {
                ChatListScreen(sampleState(), NoListActions)
            }
        }
        for (option in listOf(TatrakStyle.GLASS, TatrakStyle.WARM, TatrakStyle.TINTED)) for (night in listOf(false, true)) {
            compose.runOnIdle { style = option; dark = night }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_${option.key}_${if (night) "dark" else "light"}.png")
        }
    }

    /** "New chat button" off in Appearance: no compose button in the Telegram, Slate and Sea or floating bars layout. */
    @Test
    fun newChatButtonCanBeHidden() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        var style by mutableStateOf(TatrakStyle.TELEGRAM)
        var floating by mutableStateOf(false)
        compose.setContent {
            TatrakTheme(darkTheme = false, style = style, accent = Accent.BLUE, dynamicColors = false, floatingBars = floating, barBlur = BarBlur.OFF) {
                ChatListScreen(sampleState(), NoListActions)
            }
        }
        for ((option, float) in listOf(TatrakStyle.TELEGRAM to false, TatrakStyle.SLATE_SEA to false, TatrakStyle.GLASS to true)) {
            compose.runOnIdle { style = option; floating = float; NewChatFab.set(app, true) }
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("New chat").assertCountEquals(1)
            compose.runOnIdle { NewChatFab.set(app, false) }
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("New chat").assertCountEquals(0)
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_no_fab_${option.key}.png")
        }
    }

    /** Slate and Sea: the list runs to the dock beside the compose button (no empty strip), and its last chat scrolls clear of it. */
    @Test
    fun slateListReachesTheDockUnderTheNewChatButton() {
        val state = sampleState()
        val many = state.copy(chats = (0 until 30).map { state.chats.last().copy(uuid = "many$it", title = "Chat $it") })
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.SLATE_SEA, accent = Accent.SEA, barBlur = BarBlur.OFF) { ChatListScreen(many, NoListActions) }
        }
        val list = compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Chat ", substring = true)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        val button = compose.onNodeWithContentDescription("New chat").fetchSemanticsNode().boundsInRoot
        assertTrue("the list ends above the button", list.fetchSemanticsNode().boundsInRoot.bottom > button.bottom)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_slate_many.png")
        list.performScrollToNode(hasText("Chat 29"))
        list.performTouchInput { swipeUp() }
        compose.waitForIdle()
        val last = compose.onNodeWithText("Chat 29", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the last chat is under the button", last.bottom < button.top)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_slate_many_end.png")
    }

    /** No chats and the button hidden: the hint points to the menu's New chat, not to a pencil that is not there. */
    @Test
    fun emptyListHintFollowsTheNewChatButton() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = false) { ChatListScreen(sampleState().copy(chats = emptyList(), archived = emptyList()), NoListActions) }
        }
        compose.onNodeWithText("Tap the pencil button to start a new chat").assertIsDisplayed()
        compose.runOnIdle { NewChatFab.set(app, false) }
        compose.onNodeWithText("Choose New chat in the menu to start a chat").assertIsDisplayed()
    }

    /** With a bottom bar there is no menu to choose New chat in. */
    @Test
    fun emptyListWithABottomBarDoesNotPointToTheMenu() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        compose.runOnIdle { NewChatFab.set(app, false) }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, floatingBars = true, barBlur = BarBlur.OFF) {
                ChatListScreen(sampleState().copy(chats = emptyList(), archived = emptyList()), NoListActions)
            }
        }
        compose.onNodeWithText("New chat", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Choose New chat in the menu to start a chat").assertDoesNotExist()
        compose.runOnIdle { NewChatFab.set(app, true) }
    }

    /**
     * The drawer's Contacts only where the dock has no Contacts tab (Telegram's style without floating bars); its New chat
     * only with the new chat button hidden, so groups and channels stay reachable in every layout.
     */
    @Test
    fun drawerContactsAndNewChatFollowTheLayout() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val calls = mutableListOf<String>()
        val actions =
            object : ChatListActions by NoListActions {
                override fun newChat() { calls += "new" }
                override fun openContacts() { calls += "contacts" }
            }
        var style by mutableStateOf(TatrakStyle.TELEGRAM)
        var floating by mutableStateOf(false)
        compose.runOnIdle { NewChatFab.set(app, true) }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = style, floatingBars = floating) {
                // a bottom bar takes the menu's place: the entries are on its Profile page
                if (hasMainTabs()) ProfilePage(null, null, {}, {}, {}, menu = menuSections(actions, DockItems.DEFAULT, null, false, null, 0))
                else ChatListDrawer(null, actions, canInvite = false) {}
            }
        }
        compose.onNodeWithText("Contacts").performClick()
        compose.onNodeWithText("New chat").assertDoesNotExist()
        for ((option, float) in listOf(TatrakStyle.SLATE_SEA to false, TatrakStyle.GLASS to true, TatrakStyle.TELEGRAM to true)) {
            compose.runOnIdle { style = option; floating = float }
            compose.onNodeWithText("Contacts").assertDoesNotExist()
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_profile_menu.png")
        compose.runOnIdle { NewChatFab.set(app, false) }
        compose.onNodeWithText("New chat").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_profile_menu_no_fab.png")
        compose.runOnIdle { style = TatrakStyle.TELEGRAM; floating = false }
        compose.onNodeWithText("Contacts").assertIsDisplayed()
        compose.onNodeWithText("New chat").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_drawer_no_fab.png")
        compose.runOnIdle { NewChatFab.set(app, true) }
        assertEquals(listOf("contacts", "new"), calls)
    }

    @Test
    fun drawerShowsBlogsWithOrWithoutTheConfiguredDock() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val preferences = androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
        val key = DockItems.KEY
        var floating by mutableStateOf(false)
        var opened = 0
        var closed = 0
        val actions = object : ChatListActions by NoListActions {
            override fun openBlogs() { opened++ }
        }
        compose.runOnIdle { preferences.edit().putString(key, "CHATS,BLOGS,PROFILE").apply() }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = floating) {
                ChatListDrawer(null, actions, canInvite = false) { closed++ }
            }
        }

        compose.onNodeWithText("Blogs").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blogs_drawer.png")
        compose.onNodeWithText("Blogs").performClick()
        compose.runOnIdle { floating = true }
        compose.onNodeWithText("Blogs").assertIsDisplayed().performClick()
        assertEquals(2, opened)
        assertEquals(2, closed)
    }

    // ---- account switcher ----

    @Test
    fun accountSwitcherLight() = accountSwitcher(darkTheme = false, "account_switcher_light")

    @Test
    @Config(qualifiers = "+night")
    fun accountSwitcherDark() = accountSwitcher(darkTheme = true, "account_switcher_dark")

    /** A long press on the floating bar's Profile opens it over the list; a pick reports the account and closes it. */
    private fun accountSwitcher(darkTheme: Boolean, name: String) {
        var anchor by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
        var chosen: String? = "none"
        val accounts =
            listOf(
                AccountChoice("a", "Test", letterAvatar("Test", 0xFF5CAFFA.toInt()), 3),
                AccountChoice("b", "Work account with a rather long name", letterAvatar("Work", 0xFFE57A3C.toInt()), 0),
            )
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme, style = TatrakStyle.GLASS, accent = Accent.BLUE, dynamicColors = false, floatingBars = true, barBlur = BarBlur.OFF) {
                androidx.compose.runtime.CompositionLocalProvider(LocalAccountSwitcher provides { anchor = it }) {
                    androidx.compose.foundation.layout.Box {
                        ChatListScreen(sampleState(), NoListActions)
                        AccountSwitcher(anchor, accounts, "a", MainTab.CHATS, sampleState().account?.avatar, { anchor = null }, {}, { chosen = it })
                    }
                }
            }
        }
        compose.onNodeWithText("Profile").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("All accounts").assertIsDisplayed()
        compose.onNodeWithText("Add account").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        compose.onNodeWithText("Work account with a rather long name").performClick()
        compose.waitForIdle()
        assertEquals("b", chosen)
        compose.onNodeWithText("All accounts").assertDoesNotExist()
    }

    @Test
    fun accountSwitcherDisabledLight() = accountSwitcherDisabled(darkTheme = false, "account_switcher_disabled_light")

    @Test
    @Config(qualifiers = "+night")
    fun accountSwitcherDisabledDark() = accountSwitcherDisabled(darkTheme = true, "account_switcher_disabled_dark")

    /** One enabled and one disabled account: both listed, "All accounts" too, the disabled one muted and pickable. */
    private fun accountSwitcherDisabled(darkTheme: Boolean, name: String) {
        var chosen: String? = "none"
        val accounts =
            listOf(
                AccountChoice("a", "Test", letterAvatar("Test", 0xFF5CAFFA.toInt()), 3),
                AccountChoice("b", "Work", letterAvatar("Work", 0xFFE57A3C.toInt()), 1, disabled = true),
            )
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme, style = TatrakStyle.GLASS, accent = Accent.BLUE, dynamicColors = false, floatingBars = true, barBlur = BarBlur.OFF) {
                AccountSwitcher(androidx.compose.ui.geometry.Rect(800f, 2400f, 1100f, 2550f), accounts, null, MainTab.CHATS, null, {}, {}, { chosen = it })
            }
        }
        compose.onNodeWithText("All accounts").assertIsDisplayed()
        compose.onNodeWithText("Test").assertIsDisplayed()
        // TalkBack reads the row as one: its name and "Disabled"
        compose.onNode(hasText("Work") and hasText("Disabled")).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        compose.onNodeWithText("Work").performClick()
        assertEquals("b", chosen)
    }

    /** A disabled account's name (`onSurfaceVariant` on the menu's `surfaceContainer`) is readable in every style, day and night. */
    @Test
    fun accountSwitcherMutedNameContrast() {
        val pairs = ArrayList<Triple<String, androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color>>()
        compose.setContent {
            for (style in TatrakStyle.entries) for (accent in Accent.entries) for (night in listOf(null) + am.cyberhayq.chat.ui.theme.NightBackground.entries) {
                TatrakTheme(darkTheme = night != null, style = style, accent = accent, dynamicColors = false, nightBackground = night ?: am.cyberhayq.chat.ui.theme.NightBackground.entries[0], barBlur = BarBlur.OFF) {
                    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
                    pairs += Triple("$style/$accent/$night", scheme.onSurfaceVariant, scheme.surfaceContainer)
                }
            }
        }
        compose.waitForIdle()
        assertTrue(pairs.isNotEmpty())
        val low = pairs.filter { (_, text, back) -> androidx.core.graphics.ColorUtils.calculateContrast(text.toArgb(), back.toArgb()) < 4.5 }
        assertTrue("below 4.5:1: ${low.map { it.first }}", low.isEmpty())
    }

    /** More accounts than fit above the dock (landscape, a short window): the rows scroll inside the menu. */
    @Test
    fun accountSwitcherScrollsItsRows() {
        val accounts = (1..12).map { AccountChoice("$it", "Account $it", null, 0, disabled = it % 2 == 0) }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) {
                AccountSwitcher(androidx.compose.ui.geometry.Rect(800f, 900f, 1100f, 1050f), accounts, null, MainTab.CHATS, null, {}, {}, {})
            }
        }
        compose.onNodeWithText("Add account").assertIsDisplayed()
        compose.onNodeWithText("Account 12").assertIsNotDisplayed().performScrollTo().assertIsDisplayed()
    }

    /** One account: nothing to filter, so no "All accounts". */
    @Test
    fun accountSwitcherOneAccount() {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) {
                AccountSwitcher(androidx.compose.ui.geometry.Rect(800f, 2400f, 1100f, 2550f), listOf(AccountChoice("a", "Test", null, 0)), null, MainTab.CHATS, null, {}, {}, {})
            }
        }
        compose.onNodeWithText("Add account").assertIsDisplayed()
        compose.onNodeWithText("Test").assertIsSelected()
        compose.onNodeWithText("All accounts").assertDoesNotExist()
    }

    // ---- account switcher: one gesture ----

    private val many = (1..12).map { AccountChoice("$it", "Account $it", null, 0) }
    private val slid = ArrayList<String?>()
    private val slide = SwitcherSlide()
    private val tabs = ArrayList<MainTab>()
    private var added = 0
    private lateinit var back: androidx.activity.OnBackPressedDispatcher
    private var switcherAnchor by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)

    /** The dock inside the main tabs (their sideways swipe too) and the switcher over them, as ChatListFragment wires them. */
    private fun slideHost(accounts: List<AccountChoice>, rtl: Boolean = false) {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, accent = Accent.BLUE, dynamicColors = false, floatingBars = true, barBlur = BarBlur.OFF) {
                CompositionLocalProvider(
                    LocalAccountSwitcher provides { switcherAnchor = it },
                    LocalSwitcherSlide provides slide,
                    androidx.compose.ui.platform.LocalLayoutDirection provides
                        if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
                ) {
                    back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                    Box {
                        MainTabs(MainTab.CHATS, DockItems.DEFAULT, {}, { tab, backdrop, _ -> TabDock(tab, null, { tabs += it }, backdrop) }, onSwipe = { tabs += it }) {
                            // no folders after All: with them a swipe forward is theirs, and the main tabs would never take it
                            ChatListScreen(
                                sampleState(), NoListActions, onTab = { tabs += it },
                                folders = FolderSetup(order = emptyList()),
                            )
                        }
                        AccountSwitcher(switcherAnchor, accounts, "1", MainTab.CHATS, null, { switcherAnchor = null }, { added++ }, { slid += it })
                    }
                }
            }
        }
    }

    private fun profile() = compose.onAllNodesWithText("Profile")[0]

    private fun middle(text: String): Offset = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.center

    private fun holdProfile(): Offset {
        val at = profile().fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithText("Add account").assertIsDisplayed()
        return at
    }

    private fun slideTo(at: Offset) {
        compose.onRoot().performTouchInput { moveTo(at) }
        compose.waitForIdle()
    }

    private fun lift() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    private fun menuOpen() = switcherAnchor != null

    @Test
    fun accountSwitcherSlideSelects() {
        slideHost(many.take(3))
        holdProfile()
        slideTo(middle("Account 3"))
        slideTo(middle("Account 2"))
        assertTrue(slid.isEmpty())
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/account_switcher_slide.png")
        lift()
        assertEquals(listOf<String?>("2"), slid)
        assertFalse(menuOpen())
        assertTrue("the slide also switched the tab: $tabs", tabs.isEmpty())
    }

    @Test
    fun accountSwitcherSlideToAllAndAddInRtl() {
        slideHost(many.take(2), rtl = true)
        holdProfile()
        slideTo(middle("All accounts"))
        lift()
        assertEquals(listOf<String?>(null), slid)
        holdProfile()
        slideTo(middle("Add account"))
        lift()
        assertEquals(1, added)
        assertEquals(1, slid.size)
        assertFalse(menuOpen())
    }

    /** "Hold, release, then tap" as before, with the finger still or wandering over the item. */
    @Test
    fun accountSwitcherReleaseOnTheItemKeepsTheMenu() {
        slideHost(many.take(2))
        val at = holdProfile()
        slideTo(at + Offset(10f, 5f))
        lift()
        assertTrue(menuOpen())
        compose.onNodeWithText("Account 2").performClick()
        compose.waitForIdle()
        assertEquals(listOf<String?>("2"), slid)
        assertFalse(menuOpen())
        assertTrue(tabs.isEmpty())
    }

    /** Telegram's `releaseHover`: no row under the finger, nothing happens. */
    @Test
    fun accountSwitcherReleaseOutsideKeepsTheMenu() {
        slideHost(many.take(2))
        holdProfile()
        slideTo(middle("Account 2"))
        slideTo(Offset(20f, 600f))
        assertTrue(slide.over == null)
        lift()
        assertTrue(menuOpen())
        assertTrue(slid.isEmpty())
        assertTrue(tabs.isEmpty())
    }

    @Test
    fun accountSwitcherCancelledSlideKeepsTheMenu() {
        slideHost(many.take(2))
        holdProfile()
        slideTo(middle("Account 2"))
        assertTrue(slide.over != null)
        compose.onRoot().performTouchInput { cancel() }
        compose.waitForIdle()
        assertTrue("a cancelled slide left its row highlighted", slide.over == null)
        assertTrue(menuOpen())
        assertTrue(slid.isEmpty())
    }

    /** The menu closed under the finger (Back): lifting over the fading rows picks nothing. */
    @Test
    fun accountSwitcherClosedDuringTheSlide() {
        slideHost(many.take(2))
        holdProfile()
        val row = middle("Account 2")
        slideTo(row)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { switcherAnchor = null }
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithText("Account 2").assertExists()
        compose.onRoot().performTouchInput { moveTo(row + Offset(3f, 0f)); up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(slid.isEmpty())
    }

    /** Rows scrolled out above the list lie under "Add account" and the gap: only what shows is picked. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun accountSwitcherSlideSkipsScrolledOutRows() {
        slideHost(many)
        holdProfile()
        compose.onNodeWithText("Account 12").performScrollTo()
        compose.waitForIdle()
        val add = middle("Add account")
        val hidden = many.filter { compose.onNodeWithText(it.name).fetchSemanticsNode().let { n -> n.positionInRoot.y < add.y && n.boundsInRoot.isEmpty } }
        assertTrue("no row is scrolled out", hidden.isNotEmpty())
        slideTo(add)
        lift()
        assertEquals(1, added)
        assertTrue(slid.isEmpty())
        // the last row shows now
        holdProfile()
        compose.onNodeWithText("Account 12").performScrollTo()
        slideTo(middle("Account 12"))
        lift()
        assertEquals(listOf<String?>("12"), slid)
    }

    /** Back, and the finger lifts before the next frame. */
    @Test
    fun accountSwitcherLiftRightAfterBack() {
        slideHost(many.take(2))
        holdProfile()
        slideTo(middle("Account 2"))
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            back.onBackPressed()
            slide.release()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(slid.isEmpty())
        assertFalse(menuOpen())
        lift()
    }

    /** The list grows under a still finger: lifting picks the account that is highlighted, not the one now under the finger. */
    @Test
    fun accountSwitcherListChangesUnderTheFinger() {
        val accounts = mutableStateListOf(*many.drop(1).take(3).toTypedArray())
        slideHost(accounts)
        holdProfile()
        slideTo(middle("Account 3"))
        compose.runOnUiThread { accounts.add(0, many[0]) }
        compose.waitForIdle()
        lift()
        assertEquals(listOf<String?>("3"), slid)
    }

    /** The highlighted account is removed meanwhile: nothing is picked. */
    @Test
    fun accountSwitcherHighlightedAccountGoes() {
        val accounts = mutableStateListOf(*many.take(3).toTypedArray())
        slideHost(accounts)
        holdProfile()
        slideTo(middle("Account 2"))
        compose.runOnUiThread { accounts.removeAt(1) }
        compose.waitForIdle()
        lift()
        assertTrue(slid.isEmpty())
        assertTrue(menuOpen())
    }

    /** A firm press opens the menu before the long press timeout: the tabs' swipe must not take the finger then. */
    @Test
    fun accountSwitcherOpenedEarlyKeepsTheFinger() {
        slideHost(many.take(2))
        val item = profile().fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(item.center) }
        compose.runOnUiThread { switcherAnchor = item }
        compose.mainClock.advanceTimeBy(200)
        compose.onRoot().performTouchInput { repeat(6) { moveBy(Offset(-100f, 0f)) } }
        compose.mainClock.advanceTimeBy(32)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("the slide switched the tab: $tabs", tabs.isEmpty())
        assertTrue(menuOpen())
    }

    /** Only the finger that opened the menu slides; another one on the screen neither moves nor ends it. */
    @Test
    fun accountSwitcherSlideIgnoresASecondFinger() {
        slideHost(many.take(3))
        holdProfile()
        slideTo(middle("Account 2"))
        val other = middle("Account 3")
        compose.onRoot().performTouchInput { down(1, other); moveBy(1, Offset(0f, 400f)); up(1) }
        compose.waitForIdle()
        assertTrue(slid.isEmpty())
        lift()
        assertEquals(listOf<String?>("2"), slid)
    }

    /** One account: lifting on its row only closes the menu, as a tap. */
    @Test
    fun accountSwitcherSlideOneAccount() {
        slideHost(many.take(1))
        holdProfile()
        slideTo(middle("Account 1"))
        lift()
        assertTrue(slid.isEmpty())
        assertFalse(menuOpen())
    }

    @Test
    fun accountSwitcherPlainTapOpensProfile() {
        slideHost(many.take(2))
        profile().performTouchInput { click() } // a real touch: performClick would go past the pointer handlers
        compose.waitForIdle()
        assertEquals(listOf(MainTab.PROFILE), tabs)
        assertFalse(menuOpen())
    }

    // ---- floating bars ----

    /** Under "All accounts" the dock's Profile shows the switcher's "All accounts" icon, not the first account's avatar. */
    @Test
    fun chatListFloatingAllAccounts() {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, accent = Accent.BLUE, dynamicColors = false, floatingBars = true, barBlur = BarBlur.OFF) {
                val state = sampleState()
                ChatListScreen(state.copy(account = state.account?.copy(all = true)), NoListActions)
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_all_accounts.png")
    }

    /** Floating bars in the styles that default to the fixed bars (the setting wins over the style). */
    @Test
    fun chatListFloatingTelegramAndSlate() {
        var style by mutableStateOf(TatrakStyle.TELEGRAM)
        compose.setContent {
            TatrakTheme(darkTheme = false, style = style, accent = if (style == TatrakStyle.SLATE_SEA) Accent.SEA else Accent.BLUE, floatingBars = true, barBlur = BarBlur.OFF) {
                ChatListScreen(sampleState(), NoListActions)
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_telegram_light.png")
        compose.runOnIdle { style = TatrakStyle.SLATE_SEA }
        compose.waitForIdle()
        // Slate's own dock and search pill give way to the floating bar
        compose.onNodeWithText("Search chats").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_slate_light.png")
    }

    private fun longState(): ChatListState {
        val sample = sampleState()
        return sample.copy(chats = (0 until 3).flatMap { n -> sample.chats.map { it.copy(uuid = "${it.uuid}-$n", title = "${it.title} $n") } })
    }

    /** The app name in the floating header stands on the list's background, with no glass piece of its own (owner, 2026-12-16). */
    @Test
    fun floatingAppNameHasNoGlass() {
        // dark: there a glass piece differs from the background (in light Telegram both are white)
        compose.setContent {
            TatrakTheme(darkTheme = true, style = TatrakStyle.TELEGRAM, floatingBars = true, barBlur = BarBlur.OFF) { ChatListScreen(sampleState(), NoListActions) }
        }
        val title = compose.onNodeWithText("Tatrak").fetchSemanticsNode().boundsInRoot
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        assertEquals(pixels[pixels.width / 2, 0], pixels[pixels.width / 2, title.center.y.toInt()])
    }

    /** Selecting: the close button, the count and the actions share one bar. */
    @Test
    fun floatingSelectionIsOneBar() {
        compose.setContent {
            TatrakTheme(darkTheme = true, style = TatrakStyle.TELEGRAM, floatingBars = true, barBlur = BarBlur.OFF) {
                ChatListScreen(sampleState(), NoListActions, initialSelection = listOf("chat-3", "chat-4"))
            }
        }
        compose.assertOneSelectionBar("Cancel selection", "Pin")
    }

    /** Rows under both bars fade out; the first and last rows clear the bars; the snackbar sits above the bottom bar and the FAB. */
    @Test
    fun floatingBarsPadAndFadeTheList() {
        val long = longState()
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) { ChatListScreen(long, NoListActions) } }
        val barBottom = compose.onNodeWithText("All").getUnclippedBoundsInRoot().bottom
        assertTrue(compose.onNodeWithText(long.chats.first().title).getUnclippedBoundsInRoot().top >= barBottom)
        compose.onRoot().performTouchInput { swipeUp(startY = centerY + 300f, endY = centerY - 100f, durationMillis = 800) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_scrolled.png")
        // the end of the list: the last row stops above the FAB and the bottom bar
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 400f, endY = top + 200f, durationMillis = 300) }
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 400f, endY = top + 200f, durationMillis = 300) }
        compose.waitForIdle()
        val fabTop = compose.onNodeWithContentDescription("New chat").getUnclippedBoundsInRoot().top
        assertTrue(compose.onNodeWithText(long.chats.last().title).getUnclippedBoundsInRoot().bottom <= fabTop)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_end.png")
        compose.onNodeWithText(long.chats.last().title).performTouchInput { longClick() }
        compose.waitForIdle()
        // selecting: the selection bar in the pill, the bottom bar and the FAB gone
        compose.onNodeWithText("Chats").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_selection.png")
        compose.onNodeWithContentDescription("Archive").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_snackbar.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatListFloatingAmoledDark() {
        compose.setContent {
            TatrakTheme(darkTheme = true, style = TatrakStyle.GLASS, nightBackground = NightBackground.AMOLED, barBlur = BarBlur.OFF) { ChatListScreen(longState(), NoListActions) }
        }
        compose.onRoot().performTouchInput { swipeUp(startY = centerY + 300f, endY = centerY - 100f, durationMillis = 800) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_amoled_dark.png")
    }

    /**
     * Blur under bars (API 31+), frosted (the default): at the top the hidden archive row stays invisible under the top pill;
     * scrolled, rows run under both pills and show through them blurred; the round search button blurs too; selection keeps it.
     */
    @Test
    @Config(sdk = [35])
    fun chatListFloatingFrosted() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.FROSTED) { ChatListScreen(longState(), NoListActions) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_frosted_top.png")
        scrollUnderBothBars()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_frosted_light.png")
        compose.onNodeWithText(longState().chats[6].title).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_frosted_selection.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "+night")
    fun chatListFloatingFrostedDark() = blurred(BarBlur.FROSTED, dark = true, "chat_list_floating_frosted_dark")

    @Test
    fun glassRimLightsTheTopAndShadesTheBottom() {
        var mode by mutableStateOf(BarBlur.FROSTED)
        val fill = Color(0xFF808080)
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, floatingBars = true, barBlur = mode) {
                Box(Modifier.size(80.dp, 40.dp).testTag("glass")
                    .glassBackdrop(rememberBarBackdrop(), CircleShape).background(fill, CircleShape))
            }
        }
        val pill = compose.onNodeWithTag("glass")
        val frosted = pill.captureToImage().toPixelMap()
        val centerX = frosted.width / 2
        assertTrue(frosted[centerX, 0].red > fill.red)
        assertTrue(frosted[centerX, frosted.height - 1].red < fill.red)
        assertEquals(fill, frosted[centerX, frosted.height / 2])
        assertEquals(fill, frosted[1, frosted.height / 2])

        compose.runOnIdle { mode = BarBlur.OFF }
        val off = pill.captureToImage().toPixelMap()
        assertEquals(fill, off[centerX, 0])
        assertEquals(fill, off[centerX, off.height - 1])
    }

    /**
     * Glass with floating bars off: the classic full-width bar and folder tabs, glass; at the top the hidden archive row stays
     * invisible under it, scrolled the rows run under it and show through it blurred (frosted).
     */
    @Test
    @Config(sdk = [35])
    fun chatListGlassBarsFrosted() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, floatingBars = false, barBlur = BarBlur.FROSTED) { ChatListScreen(longState(), NoListActions) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_glass_bars_frosted_top.png")
        scrollUnderBothBars()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_glass_bars_frosted_light.png")
    }

    /** Telegram with floating bars off: the classic opaque bar, the list below it, as before the glass bars. */
    @Test
    @Config(sdk = [35])
    fun chatListTelegramClassicBarsStayOpaque() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM, floatingBars = false, barBlur = BarBlur.FROSTED) { ChatListScreen(longState(), NoListActions) } }
        scrollUnderBothBars()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_telegram_classic_bars.png")
    }

    /** Clear (Telegram's thin glass, every pill at 0.72). */
    @Test
    @Config(sdk = [35])
    fun chatListFloatingClear() = blurred(BarBlur.CLEAR, dark = false, "chat_list_floating_clear_light")

    @Test
    @Config(sdk = [35], qualifiers = "+night")
    fun chatListFloatingClearDark() = blurred(BarBlur.CLEAR, dark = true, "chat_list_floating_clear_dark")

    private fun blurred(mode: BarBlur, dark: Boolean, name: String) {
        compose.setContent { TatrakTheme(darkTheme = dark, style = TatrakStyle.GLASS, barBlur = mode) { ChatListScreen(longState(), NoListActions) } }
        scrollUnderBothBars()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun scrollUnderBothBars() {
        compose.onRoot().performTouchInput { swipeUp(startY = centerY + 300f, endY = centerY - 100f, durationMillis = 800) }
        compose.waitForIdle()
    }

    /** Below API 31 the stored "Blur under bars" (on by default) is not in effect: the step 3 translucent bars and fade. */
    @Test
    @Config(sdk = [30])
    fun chatListFloatingNoBlurBelowApi31() {
        var blur = BarBlur.FROSTED
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS) {
                blur = LocalBarBlur.current
                ChatListScreen(longState(), NoListActions)
            }
        }
        assertEquals(BarBlur.OFF, blur)
        compose.onRoot().performTouchInput { swipeUp(startY = centerY + 300f, endY = centerY - 100f, durationMillis = 800) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_blur_api30.png")
    }

    /** TalkBack tells the filled dot from the ring, with and without the avatar's own long press. */
    @Test
    fun rowsSayWhoIsInTheAppAndWhoIsOnline() {
        var twoPane by mutableStateOf(false)
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                ChatListScreen(sampleState(), NoListActions, canPreview = !twoPane)
            }
        }
        for (pane in listOf(false, true)) {
            twoPane = pane
            compose.waitForIdle()
            compose.onNode(hasText("Ani") and hasContentDescription("In the app")).assertExists()
            compose.onNode(hasText("Davit") and hasContentDescription("Online")).assertExists()
        }
    }

    /** Telegram: a long press on the avatar previews the chat, elsewhere on the row it selects; while selecting the avatar toggles too. */
    @Test
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    fun avatarLongPressPreviewsTheChat() {
        val previewed = mutableListOf<String>()
        val actions = object : ChatListActions by NoListActions { override fun previewChat(uuid: String) { previewed += uuid } }
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), actions) } }
        val ani = compose.onNodeWithText("Ani")
        fun longPressAvatar() = ani.performTouchInput { longClick(androidx.compose.ui.geometry.Offset(37.dp.toPx(), centerY)) }
        longPressAvatar()
        compose.waitForIdle()
        assertEquals(listOf("chat-3"), previewed)
        compose.onNodeWithContentDescription("Archive").assertDoesNotExist()
        ani.performTouchInput { longClick(center) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Archive").assertExists()
        // while selecting there is no "Preview chat" action: it would toggle the row under that name
        assertTrue((ani.fetchSemanticsNode().config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.CustomActions) { null } ?: emptyList()).none { it.label == "Preview chat" })
        longPressAvatar()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Archive").assertDoesNotExist()
        assertEquals(listOf("chat-3"), previewed)
        // TalkBack: the avatar is no node of its own, the row carries the action
        ani.performCustomAccessibilityActionWithLabel("Preview chat")
        assertEquals(listOf("chat-3", "chat-3"), previewed)
    }

    /** Two panes: no preview beside the open chat (Telegram: none on tablets); the avatar's long press selects the row. */
    @Test
    fun twoPanesHaveNoPreview() {
        val previewed = mutableListOf<String>()
        val actions = object : ChatListActions by NoListActions { override fun previewChat(uuid: String) { previewed += uuid } }
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), actions, canPreview = false) } }
        val ani = compose.onNodeWithText("Ani")
        assertTrue((ani.fetchSemanticsNode().config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.CustomActions) { null } ?: emptyList()).none { it.label == "Preview chat" })
        ani.performTouchInput { longClick(androidx.compose.ui.geometry.Offset(37.dp.toPx(), centerY)) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Archive").assertExists()
        assertTrue(previewed.isEmpty())
    }

    /** Each tab is a 48 dp button with its label; Chats is selected; the other tabs go to [MainTabs], the FAB starts a chat. */
    @Test
    fun floatingBottomBarSwitchesTabs() {
        val calls = mutableListOf<String>()
        val actions =
            object : ChatListActions by NoListActions {
                override fun newChat() { calls += "new" }
            }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) {
                ChatListScreen(sampleState(), actions, onTab = { calls += it.name })
            }
        }
        compose.onNodeWithText("Chats").assertIsSelected()
        for (label in listOf("Chats", "Contacts", "Blogs", "Profile")) {
            val b = compose.onNodeWithText(label).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).getUnclippedBoundsInRoot()
            assertTrue(label, b.bottom - b.top >= 48.dp && b.right - b.left >= 48.dp)
        }
        compose.onNodeWithText("Profile").assertIsNotSelected()
        // Chats itself only scrolls the list to the top
        compose.onNodeWithText("Chats").performClick()
        compose.onNodeWithText("Contacts").performClick()
        compose.onNodeWithText("Blogs").performClick()
        compose.onNodeWithText("Profile").performClick()
        compose.onNodeWithContentDescription("New chat").performClick()
        assertEquals(listOf("CONTACTS", "BLOGS", "PROFILE", "new"), calls)
        // the plain top bar keeps the menu; search moved to the bottom bar
        compose.onAllNodesWithContentDescription("Search").assertCountEquals(1)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Contacts").assertDoesNotExist() // "Chats" is a search tab too
        compose.onNodeWithContentDescription("New chat").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_search.png")
    }

    /** "Search at the top": the search button leaves its place above the bottom bar for the top bar; the tab pill keeps its width. */
    @Test
    fun floatingSearchCanSitAtTheTop() = searchOnTop(TatrakStyle.GLASS, "chat_list_floating_search_on_top")

    /** Slate with floating bars hides its own top search; the setting must still bring one back. */
    @Test
    fun floatingSearchCanSitAtTheTopOverSlate() = searchOnTop(TatrakStyle.SLATE_SEA, "chat_list_floating_search_on_top_slate")

    @Test
    fun slateSearchStaysAtTheTopWhenFloatingBarsAreTurnedOff() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        var floating by mutableStateOf(true)
        SearchOnTop.set(app, true)
        try {
            compose.setContent {
                TatrakTheme(darkTheme = false, style = TatrakStyle.SLATE_SEA, accent = Accent.SEA, floatingBars = floating, barBlur = BarBlur.OFF) {
                    ChatListScreen(sampleState(), NoListActions)
                }
            }
            compose.runOnIdle { floating = false }
            val height = compose.onRoot().getUnclippedBoundsInRoot().bottom
            compose.onAllNodesWithContentDescription("Search").assertCountEquals(1)
            assertTrue(compose.onNodeWithContentDescription("Search").getUnclippedBoundsInRoot().bottom < height / 2)
            compose.onNodeWithContentDescription("Search").performClick()
            compose.onNodeWithContentDescription("Close search").assertExists()
        } finally {
            SearchOnTop.set(app, false)
        }
    }

    private fun searchOnTop(style: TatrakStyle, name: String) {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        compose.setContent {
            val accent = if (style == TatrakStyle.SLATE_SEA) Accent.SEA else Accent.BLUE
            TatrakTheme(darkTheme = false, style = style, accent = accent, floatingBars = true, barBlur = BarBlur.OFF) {
                ChatListScreen(sampleState(), NoListActions)
            }
        }
        val height = compose.onRoot().getUnclippedBoundsInRoot().bottom
        val pillEnd = compose.onNodeWithText("Profile").getUnclippedBoundsInRoot().right
        assertTrue(compose.onNodeWithContentDescription("Search").getUnclippedBoundsInRoot().top > height / 2)
        compose.runOnIdle { SearchOnTop.set(app, true) }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Search").assertCountEquals(1)
        assertTrue(compose.onNodeWithContentDescription("Search").getUnclippedBoundsInRoot().bottom < height / 2)
        assertEquals(pillEnd, compose.onNodeWithText("Profile").getUnclippedBoundsInRoot().right)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        compose.runOnIdle { SearchOnTop.set(app, false) }
    }

    /** Pull-to-archive and swipe back, and no menu by swipe, with the list running under the bars. */
    @Test
    fun floatingBarsKeepTheGestures() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) { ChatListScreen(sampleState(), NoListActions) } }
        // the list's top padding: where the first chat starts, just below the top bar
        val barBottom = compose.onNodeWithText("Saved Messages").getUnclippedBoundsInRoot().top
        assertTrue(barBottom >= compose.onNodeWithText("All").getUnclippedBoundsInRoot().bottom)
        // hidden: the row waits under the top bar, faded out
        assertTrue(compose.onNodeWithText("Archive").getUnclippedBoundsInRoot().bottom <= barBottom)
        fullPull()
        assertTrue(compose.onNodeWithText("Archive").getUnclippedBoundsInRoot().top >= barBottom)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_archive_pulled.png")
        compose.onNodeWithText("Archive").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Old project").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_archive.png")
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Old project").assertDoesNotExist()
        assertTrue(compose.onNodeWithText("Archive").getUnclippedBoundsInRoot().bottom <= barBottom)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        // no side menu with a bottom bar: the list stays
        compose.onNodeWithText("Settings").assertDoesNotExist()
        compose.onNodeWithText("Saved Messages").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+night")
    fun chatListSlateDark() = capture(darkTheme = true, "chat_list_slate_dark", Accent.SEA, TatrakStyle.SLATE_SEA)

    @Test
    fun chatListSlateLight() = capture(darkTheme = false, "chat_list_slate_light", Accent.SEA, TatrakStyle.SLATE_SEA)

    /** Slate and Sea: the dock is hidden while selecting (design_phase2.md item 1). */
    @Test
    fun chatListSlateSelection() {
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.SLATE_SEA, accent = Accent.SEA) {
                ChatListScreen(sampleState(), NoListActions, initialSelection = listOf("chat-3", "chat-4"))
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_slate_selection.png")
    }

    @Test
    fun dockShowsOnlyOnTheList() {
        assertTrue(dockVisible(searching = false, showArchive = false, selectionMode = false))
        assertFalse(dockVisible(searching = true, showArchive = false, selectionMode = false))
        assertFalse(dockVisible(searching = false, showArchive = true, selectionMode = false))
        assertFalse(dockVisible(searching = false, showArchive = false, selectionMode = true))
    }

    private fun capture(darkTheme: Boolean, name: String, accent: Accent = Accent.BLUE, style: TatrakStyle = TatrakStyle.TELEGRAM) {
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme, style = style, accent = accent, barBlur = BarBlur.OFF) { ChatListScreen(sampleState(), NoListActions) }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        compose.onRoot().verifyKeyScreen(name)
    }

    /** "Corners" (issue #20) on the floating header, tabs, search button and FAB. */
    @Test
    fun chatListFloatingCorners() {
        var corners by mutableStateOf(0)
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, floatingBars = true, barBlur = BarBlur.OFF, corners = corners) { ChatListScreen(sampleState(), NoListActions) }
        }
        for (c in listOf(0, 50)) {
            compose.runOnIdle { corners = c }
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_list_floating_corners_$c.png")
        }
    }

    @Test
    fun chatListAccountBadge() = captureAccounts(AccountMark.BADGE, false, "chat_list_account_badge")

    @Test
    @Config(qualifiers = "+night")
    fun chatListAccountBothDark() = captureAccounts(AccountMark.BOTH, true, "chat_list_account_both_dark")

    @Test
    fun chatListAccountBothSquare() = captureAccounts(AccountMark.BOTH, false, "chat_list_account_both_square", TatrakStyle.SLATE_SEA)

    private fun captureAccounts(mark: AccountMark, darkTheme: Boolean, name: String, style: TatrakStyle = TatrakStyle.TELEGRAM) {
        compose.setContent {
            TatrakTheme(darkTheme = darkTheme, style = style, barBlur = BarBlur.OFF) {
                CompositionLocalProvider(LocalAccountMark provides mark) { ChatListScreen(accountsState(), NoListActions) }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** The badge is a picture only, so TalkBack hears the account from the row; "Don't show" hides it from both. */
    @Test
    fun theRowNamesItsAccountForTalkBack() {
        var mark by mutableStateOf(AccountMark.BADGE)
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAccountMark provides mark) { ChatListScreen(accountsState(), NoListActions) }
            }
        }
        compose.onNode(hasText("Ani") and hasContentDescription("Account: Work", substring = true)).assertExists()
        compose.onNode(hasText("Dev team") and hasContentDescription("Account: Home", substring = true)).assertExists()
        compose.onNodeWithText("Work").assertDoesNotExist()
        assertHasArea("Account: Work")
        mark = AccountMark.NAME
        compose.onNode(hasText("Ani") and hasText("Work")).assertExists()
        assertHasArea("Account: Work")
        mark = AccountMark.OFF
        compose.onAllNodes(hasContentDescription("Account: Work")).assertCountEquals(0)
        compose.onNodeWithText("Work").assertDoesNotExist()
    }

    /** Compose leaves a node with an empty area out of Android's accessibility tree, so TalkBack would never hear it. */
    private fun assertHasArea(description: String) {
        val nodes = compose.onAllNodes(hasContentDescription(description, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.forEach { assertTrue("$description has no area", it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f) }
    }

    @Test
    fun unknownAccountMarkIsTheBadge() {
        assertEquals(AccountMark.BADGE, AccountMark.of(null))
        assertEquals(AccountMark.BADGE, AccountMark.of("color"))
        assertEquals(AccountMark.BOTH, AccountMark.of("both"))
    }

    /** [sampleState] under "All accounts" with two accounts: the even chats are Home's, the odd ones Work's. */
    private fun accountsState(): ChatListState {
        val home = ChatAccount("a-home", "Home", letterAvatar("H", 0xFF7BC862.toInt()))
        val work = ChatAccount("a-work", "Work", letterAvatar("W", 0xFFEE7AAE.toInt()))
        val state = sampleState()
        return state.copy(
            account = state.account?.copy(all = true),
            chats = state.chats.mapIndexed { i, chat -> chat.copy(account = if (i % 2 == 0) home else work) },
        )
    }

    /** The question stays over a rotation, and waits for the list when the process was restarted. */
    @Test
    fun deleteDialogStaysAfterRecreate() {
        val deleted = mutableListOf<List<String>>()
        val actions =
            object : ChatListActions by NoListActions {
                override fun delete(uuids: List<String>) {
                    deleted += uuids
                }
            }
        val restore = StateRestorationTester(compose)
        var state by mutableStateOf(sampleState())
        restore.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(state, actions) } }
        compose.onNodeWithText("Ani").performTouchInput { longClick(center) }
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Delete chat").performClick()
        compose.waitForIdle()
        state = state.copy(chats = emptyList())
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Delete chat with", substring = true).assertDoesNotExist()
        state = sampleState()
        compose.waitForIdle()
        compose.onNodeWithText("Delete chat with Ani?").assertIsDisplayed()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(listOf(listOf("chat-3")), deleted)
    }

    @Test
    fun folderDeleteDialogStaysAfterRecreate() {
        val restore = StateRestorationTester(compose)
        restore.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions, folders = folders) } }
        compose.onNodeWithText("Work").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    /** "Delete chat" names the chat and says what happens; a group's leaves it; Cancel deletes nothing. */
    @Test
    fun deleteDialogSaysWhatHappens() {
        val deleted = mutableListOf<List<String>>()
        val actions =
            object : ChatListActions by NoListActions {
                override fun delete(uuids: List<String>) {
                    deleted += uuids
                }
            }
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), actions) } }
        fun ask() {
            compose.onNodeWithContentDescription("More").performClick()
            compose.onNodeWithText("Delete chat").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Ani").performTouchInput { longClick(center) }
        ask()
        compose.onNodeWithText("Delete chat with Ani?").assertIsDisplayed()
        compose.onNodeWithText("Ani is not told", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<List<String>>(), deleted)
        ask()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(listOf(listOf("chat-3")), deleted)
        compose.onNodeWithText("Dev team").performTouchInput { longClick(center) }
        ask()
        compose.onNodeWithText("Leave Dev team?").assertIsDisplayed()
        compose.onNodeWithText("its members see that", substring = true).assertIsDisplayed()
        captureScreenRoboImage("build/outputs/roborazzi/chat_list_leave_group_dialog.png")
        compose.onNodeWithText("Leave").performClick()
        compose.waitForIdle()
        assertEquals(listOf("chat-4"), deleted.last())
    }

    // ---- chat folders (issue #14) ----

    /** Own folders between the built-ins; Unread hidden; Trips is empty. "Work" holds the archived "Old project". */
    private val folders =
        FolderSetup(
            order = listOf(ChatFolder.PERSONAL, "work", "home", ChatFolder.GROUPS, "trips"),
            hidden = listOf(ChatFolder.UNREAD),
            folders =
                listOf(
                    ChatFolder("work", "Work", listOf("chat-4", "chat-8", "chat-0")),
                    ChatFolder("home", "Home", listOf("chat-6", "chat-10")),
                    ChatFolder("trips", "Trips"),
                ),
        )

    private fun folderList(dark: Boolean, folders: FolderSetup = this.folders, selection: List<String> = emptyList()) =
        compose.setContent {
            TatrakTheme(darkTheme = dark) { ChatListScreen(sampleState(), NoListActions, initialSelection = selection, folders = folders) }
        }

    private fun folderTabs(dark: Boolean, name: String) {
        folderList(dark)
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Work").assertIsSelected()
        compose.onNodeWithText("Old project").assertExists()
        compose.onNodeWithText("Ani").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** Few folders share the row's width, as in Telegram, instead of hugging the left edge. */
    private fun fewFolderTabs(style: TatrakStyle, name: String) {
        val few = FolderSetup(order = listOf("work"), hidden = listOf(ChatFolder.UNREAD, ChatFolder.PERSONAL, ChatFolder.GROUPS), folders = folders.folders.take(1))
        compose.setContent {
            TatrakTheme(darkTheme = false, style = style) { ChatListScreen(sampleState(), NoListActions, folders = few) }
        }
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val left = compose.onNodeWithText("All").fetchSemanticsNode().boundsInRoot.left - root.left
        val right = root.right - compose.onNodeWithText("Work").fetchSemanticsNode().boundsInRoot.right
        // the same margin on both sides, give or take a rounding pixel per tab: the tabs fill the row
        assertTrue("left $left px, right $right px", kotlin.math.abs(left - right) <= 3)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun fewFolderTabs() = fewFolderTabs(TatrakStyle.TELEGRAM, "chat_folders_tabs_few")

    @Test fun fewFolderTabsFloating() = fewFolderTabs(TatrakStyle.GLASS, "chat_folders_tabs_few_floating")

    /** The built-in folders with three counts fit a 380 dp screen (owner's phone, 2026-12-31: "All" was cut off at the edge). */
    @Test
    @Config(qualifiers = "w380dp-h800dp-xxhdpi")
    fun theBuiltInFoldersWithCountsFit() {
        val sample = sampleState()
        val group = sample.chats.first { it.isGroup }.uuid
        val state = sample.copy(chats = sample.chats.map { it.copy(unreadCount = if (it.uuid == group) 30 else 0) })
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS) {
                ChatListScreen(state, NoListActions, folders = FolderSetup(order = listOf(ChatFolder.GROUPS, ChatFolder.UNREAD, ChatFolder.PERSONAL)))
            }
        }
        compose.onNodeWithText("Unread").performClick()
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val left = compose.onNodeWithText("All").fetchSemanticsNode().boundsInRoot.left - root.left
        val right = root.right - compose.onNodeWithText("Personal").fetchSemanticsNode().boundsInRoot.right
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/chat_folders_tabs_counts_fit.png")
        assertTrue("left $left px, right $right px", kotlin.math.abs(left - right) <= 4)
    }

    @Test fun folderTabsLight() = folderTabs(false, "chat_folders_tabs_light")

    @Test
    @Config(qualifiers = "+night")
    fun folderTabsDark() = folderTabs(true, "chat_folders_tabs_dark")

    private fun folderTabMenu(dark: Boolean, name: String) {
        folderList(dark)
        compose.onNodeWithText("Work").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Edit").assertExists()
        compose.onNodeWithText("Reorder").assertExists()
        compose.onNodeWithText("Delete").assertExists()
        compose.onNodeWithText("Hide").assertDoesNotExist()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun folderTabMenuLight() = folderTabMenu(false, "chat_folders_tab_menu_light")

    @Test
    @Config(qualifiers = "+night")
    fun folderTabMenuDark() = folderTabMenu(true, "chat_folders_tab_menu_dark")

    @Test
    fun builtInTabMenuHidesInsteadOfEditing() {
        folderList(false)
        compose.onNodeWithText("Personal").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Hide").assertExists()
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertDoesNotExist()
    }

    private fun emptyFolder(dark: Boolean, name: String) {
        folderList(dark)
        // a semantics click draws no press ripple: the ripple's phase varies from run to run and would fail the key-screen reference
        compose.onNodeWithText("Trips").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("No chats in this folder").assertExists()
        compose.onNodeWithText("Add chats").assertHasClickAction()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        compose.onRoot().verifyKeyScreen(name)
    }

    @Test fun emptyFolderLight() = emptyFolder(false, "chat_folders_empty_light")

    @Test
    @Config(qualifiers = "+night")
    fun emptyFolderDark() = emptyFolder(true, "chat_folders_empty_dark")

    /** Deleting the open folder shows the tab before it, not whatever slid into its place. */
    @Test
    fun deletingTheOpenFolderSelectsTheTabBeforeIt() {
        var setup by mutableStateOf(folders)
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions, folders = setup) } }
        compose.onNodeWithText("Home").performClick()
        compose.waitForIdle()
        compose.runOnIdle { setup = setup.deleted("home") }
        compose.waitForIdle()
        compose.onNodeWithText("Work").assertIsSelected()
        compose.onNodeWithText("Old project").assertExists()
        // reordering keeps the open tab
        compose.runOnIdle { setup = setup.moved(1, 0) }
        compose.waitForIdle()
        compose.onNodeWithText("Work").assertIsSelected()
    }

    /** A folder created while the list is shown adds a tab (the pager's key once read past the old tabs and crashed). */
    @Test
    fun creatingAFolderAddsATab() {
        var setup by mutableStateOf(folders)
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions, folders = setup) } }
        compose.waitForIdle()
        compose.runOnIdle { setup = setup.saved(ChatFolder("trips2", "Weekend", listOf("chat-4"))) }
        compose.waitForIdle()
        compose.onNodeWithText("Weekend").performScrollTo().assertExists()
    }

    /** The indicator lies under the selected tab, edge to edge, after a tap and after a swipe. */
    @Test
    fun indicatorSitsUnderTheSelectedTab() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions, folders = folders) } }
        fun check(tab: String) {
            compose.waitForIdle()
            val under = compose.onNodeWithText(tab).getUnclippedBoundsInRoot()
            val line = compose.onNodeWithTag(TAB_INDICATOR_TAG, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals(under.left.value, line.left.value, 1f)
            assertEquals(under.right.value, line.right.value, 1f)
        }
        compose.onNodeWithText("Work").performClick()
        check("Work")
        compose.onNodeWithText("Old project").performTouchInput { swipeLeft() }
        check("Home")
    }

    /** "All" alone gets no tab bar; a second tab brings it back. */
    @Test
    fun aLoneAllTabHidesTheTabBar() {
        val alone = ChatFolder.BUILT_INS.fold(FolderSetup.parse(null)) { s, id -> s.hide(id) }
        var setup by mutableStateOf(alone)
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions, folders = setup) } }
        compose.waitForIdle()
        compose.onNodeWithText("All").assertDoesNotExist()
        compose.runOnIdle { setup = setup.restore(ChatFolder.UNREAD) }
        compose.waitForIdle()
        compose.onNodeWithText("All").assertExists()
    }

    /** A swipe selects the tab the pager comes to rest on. */
    @Test
    fun swipingSelectsTheNextTab() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatListScreen(sampleState(), NoListActions, folders = folders) } }
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Old project").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("Home").assertIsSelected()
        compose.onNodeWithText("Work").assertIsNotSelected()
    }

    /** On All, a right swipe on the scrolled tab row scrolls it back; only at the row's start does it open the menu (Telegram). */
    @Test
    fun swipeRightOnTheScrolledTabRowScrollsItBack() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) { ChatListScreen(sampleState(), NoListActions, folders = folders) } }
        fun allLeft() = compose.onNodeWithText("All").getUnclippedBoundsInRoot().left.value
        val start = allLeft()
        val y = compose.onNodeWithText("All").fetchSemanticsNode().boundsInRoot.center.y
        compose.onRoot().performTouchInput { swipe(Offset(right - 20f, y), Offset(20f, y)) }
        compose.waitForIdle()
        assertTrue("the row scrolls to its end", allLeft() < start)
        compose.onRoot().performTouchInput { swipe(Offset(20f, y), Offset(right - 20f, y)) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertDoesNotExist()
        assertEquals(start, allLeft(), 1f)
        compose.onRoot().performTouchInput { swipe(Offset(20f, y), Offset(right - 20f, y)) }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertExists()
    }

    private fun addToFolder(dark: Boolean, name: String) {
        folderList(dark, selection = listOf("chat-4", "chat-8"))
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Add to folder").performClick()
        compose.waitForIdle()
        // [0] is the tab, [1] the menu's row
        compose.onAllNodesWithText("Work")[1].assertIsSelected()
        compose.onAllNodesWithText("Home")[1].assertIsNotSelected()
        compose.onNodeWithText("Create folder").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun addToFolderLight() = addToFolder(false, "chat_folders_add_to_light")

    @Test
    @Config(qualifiers = "+night")
    fun addToFolderDark() = addToFolder(true, "chat_folders_add_to_dark")

    private fun allChats() = sampleState().let { it.chats + it.archived }

    private fun folderScreen(dark: Boolean, name: String, folder: String? = null, chats: List<String>? = null, picker: Boolean = false) {
        compose.setContent {
            TatrakTheme(darkTheme = dark) { ChatFoldersScreen(folders, allChats(), NoFolderActions, folder, chats, picker) }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun folderSettingsLight() = folderScreen(false, "chat_folders_settings_light")

    @Test
    @Config(qualifiers = "+night")
    fun folderSettingsDark() = folderScreen(true, "chat_folders_settings_dark")

    @Test fun folderEditorLight() = folderScreen(false, "chat_folders_editor_light", folder = "work")

    @Test
    @Config(qualifiers = "+night")
    fun folderEditorDark() = folderScreen(true, "chat_folders_editor_dark", folder = "work")

    @Test fun folderPickerLight() = folderScreen(false, "chat_folders_picker_light", folder = "work", picker = true)

    @Test
    @Config(qualifiers = "+night")
    fun folderPickerDark() = folderScreen(true, "chat_folders_picker_dark", folder = "work", picker = true)

    @Test
    @Config(qualifiers = "+night")
    fun folderPickerCheckIsWhiteAtNight() {
        folderScreen(true, "chat_folders_picker_dark", folder = "work", picker = true)
        val row = compose.onNodeWithText("Dev team").fetchSemanticsNode().boundsInRoot
        val box = androidx.compose.ui.geometry.Offset(row.right - with(compose.density) { 28.dp.toPx() }, row.center.y)
        compose.assertWhiteGlyph("picker", box, 14.dp)
    }

    /** Holding a folder at the edge without moving it is no drag: the list does not run away under the finger. */
    @Test
    @Config(qualifiers = "w411dp-h260dp-xxhdpi")
    fun aFolderAtTheEdgeThatIsOnlyHeldStaysInItsPlace() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatFoldersScreen(folders, allChats(), NoFolderActions) } }
        val home = compose.onNodeWithText("Home").performScrollTo() // now the last row in view
        val work = compose.onNodeWithText("Work")
        val place = work.getUnclippedBoundsInRoot()
        compose.mainClock.autoAdvance = false
        try {
            home.performTouchInput { down(center) }
            // frame by frame: the scrolling starts in an effect, which runs on the main looper
            repeat(90) {
                compose.mainClock.advanceTimeByFrame()
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertEquals(place, work.getUnclippedBoundsInRoot())
            compose.onRoot().performTouchInput { cancel() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    /** Save waits for a change to an existing folder, and for a name and a chat in a new one. */
    @Test
    fun folderSaveIsEnabledOnlyWhenItCanSave() {
        val saved = mutableListOf<FolderSetup>()
        val actions =
            object : ChatFoldersActions {
                override fun save(change: (FolderSetup) -> FolderSetup) {
                    saved += change(folders)
                }

                override fun close() = Unit
            }
        compose.setContent { TatrakTheme(darkTheme = false) { ChatFoldersScreen(folders, allChats(), actions, startFolder = "work") } }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Work").performTextReplacement("Office")
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithText("Office").performTextReplacement("A name too long")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("A name too long").performTextReplacement("Office")
        compose.onNodeWithText("Save").performClick()
        assertEquals("Office", saved.single().folder("work")!!.name)
        assertEquals(folders.order, saved.single().order)
    }

    @Test
    fun newFolderNeedsANameAndAChat() {
        compose.setContent { TatrakTheme(darkTheme = false) { ChatFoldersScreen(folders, allChats(), NoFolderActions, startChats = listOf("chat-3")) } }
        compose.onNodeWithText("New folder").assertExists()
        compose.onNodeWithText("Ani").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Folder name").performTextReplacement("Friends")
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithContentDescription("Remove").performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    private fun sampleState(): ChatListState {
        val now = System.currentTimeMillis()
        val minute = 60_000L
        val day = 24 * 60 * minute
        var index = 0
        fun chat(
            title: String,
            preview: String,
            ago: Long,
            color: Int,
            sender: String? = null,
            unread: Int = 0,
            muted: Boolean = false,
            pinned: Boolean = false,
            status: OutgoingStatus? = null,
            online: Boolean = false,
            typing: Boolean = false,
            draft: Boolean = false,
            group: Boolean = false,
            archived: Boolean = false,
            saved: Boolean = false,
            thumbnail: Bitmap? = null,
            call: Boolean = false,
            inApp: Boolean = false,
            mentionsOnly: Boolean = false,
        ) =
            ChatListItem(
                ongoingCall = call,
                mentionsOnly = mentionsOnly,
                isSavedMessages = saved,
                previewMediaKey = thumbnail?.let { "m-$index" },
                previewThumbnail = thumbnail,
                uuid = "chat-${index++}",
                title = title,
                isGroup = group,
                preview = preview,
                previewSender = sender,
                isDraft = draft,
                isServicePreview = false,
                isTyping = typing,
                timestamp = now - ago,
                unreadCount = unread,
                isMuted = muted,
                isPinned = pinned,
                outgoingStatus = status,
                isOnline = online,
                isInApp = inApp,
                isArchived = archived,
                avatar = letterAvatar(title, color),
            )
        return ChatListState(
            loaded = true,
            archived =
                listOf(
                    chat("Old project", "Let's close this", 30 * day, 0xFFFAA774.toInt(), unread = 1, archived = true),
                    chat("Newsletter", "Weekly digest #42", 5 * day, 0xFF6EC9CB.toInt(), muted = true, archived = true, group = true, sender = "Bot"),
                ),
            account = AccountHeader("Test", "test@example.am", letterAvatar("Test", 0xFF5CAFFA.toInt())),
            chats =
                listOf(
                    chat("Saved Messages", "Ideas for the fork", 3 * minute, 0xFF65AADD.toInt(), pinned = true, status = OutgoingStatus.READ, saved = true),
                    chat("Ani", "See you tomorrow at 10?", 12 * minute, 0xFFE17076.toInt(), unread = 2, online = true, inApp = true),
                    chat("Dev team", "pushed the new build", 40 * minute, 0xFF7BC862.toInt(), sender = "Aram", unread = 14, group = true, mentionsOnly = true),
                    chat("Davit", "", 2 * 60 * minute, 0xFFFAA774.toInt(), typing = true, online = true),
                    chat("Family", "image", day + 3 * 60 * minute, 0xFFA695E7.toInt(), sender = "Mom", unread = 3, muted = true, group = true, thumbnail = thumbnail(video = false)),
                    chat("Lilit", "Thanks, got it!", 2 * day, 0xFF6EC9CB.toInt(), status = OutgoingStatus.DELIVERED, call = true),
                    chat("Karen", "the meeting notes", 3 * day, 0xFFEE7AAE.toInt(), draft = true),
                    chat("XMPP Armenia", "Prosody 13 is out", 12 * day, 0xFF65AADD.toInt(), sender = "Narek", muted = true, group = true),
                    chat("Sona", "video", 40 * day, 0xFFE17076.toInt(), status = OutgoingStatus.READ, thumbnail = thumbnail(video = true)),
                    chat("Gor", "audio, 0:12", 400 * day, 0xFF7BC862.toInt()),
                ),
        )
    }

    /**
     * A generated picture in the shape FileBackend.getPreviewForUri returns: a square at the
     * preview size, a video with the same play_video_white overlay at 0.75 of the side.
     */
    private fun thumbnail(video: Boolean): Bitmap {
        val size = 60
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(if (video) 0xFF2E4057.toInt() else 0xFF7EC8E3.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = if (video) 0xFF4F6D7A.toInt() else 0xFFF6D55C.toInt()
        canvas.drawCircle(size * 0.7f, size * 0.3f, size * 0.18f, paint)
        paint.color = 0xFF3CAEA3.toInt()
        canvas.drawRect(0f, size * 0.65f, size.toFloat(), size.toFloat(), paint)
        if (video) {
            val overlay =
                BitmapFactory.decodeResource(RuntimeEnvironment.getApplication().resources, R.drawable.play_video_white)
            val side = size * 0.75f
            val left = (size - side) / 2f
            canvas.drawBitmap(overlay, null, RectF(left, left, left + side - 1, left + side - 1), paint)
        }
        return bitmap
    }

    private fun letterAvatar(name: String, color: Int): Bitmap {
        val size = 162
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(color)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = 0xFFFFFFFF.toInt()
                textSize = size * 0.42f
                textAlign = Paint.Align.CENTER
            }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(name.take(1).uppercase(), size / 2f, y, paint)
        return bitmap
    }
}

private object NoFolderActions : ChatFoldersActions {
    override fun save(change: (FolderSetup) -> FolderSetup) = Unit

    override fun close() = Unit
}

internal object NoListActions : ChatListActions {
    override fun openChat(uuid: String) = Unit

    override fun newChat() = Unit

    override fun openContacts() = Unit

    override fun manageAccounts() = Unit

    override fun scanQrCode() = Unit

    override fun openSettings() = Unit

    override fun setArchived(uuids: List<String>, archived: Boolean) = Unit

    override fun setPinned(uuids: List<String>, pinned: Boolean) = Unit

    override fun setMuted(uuids: List<String>, till: java.time.Instant?) = Unit

    override fun markRead(uuids: List<String>) = Unit

    override fun delete(uuids: List<String>) = Unit
}
