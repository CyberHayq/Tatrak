package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.common.assertTabsFillTheRow
import am.cyberhayq.chat.ui.calls.CallEntry
import am.cyberhayq.chat.ui.calls.CallsActions
import am.cyberhayq.chat.ui.calls.CallsScreen
import am.cyberhayq.chat.ui.calls.CallsState
import am.cyberhayq.chat.ui.microblog.BlogsScreen
import am.cyberhayq.chat.ui.newchat.NewChatActions
import am.cyberhayq.chat.ui.newchat.NewChatEntry
import am.cyberhayq.chat.ui.newchat.NewChatMenu
import am.cyberhayq.chat.ui.newchat.NewChatRow
import am.cyberhayq.chat.ui.newchat.NewChatScreen
import am.cyberhayq.chat.ui.newchat.NewChatState
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.os.Looper
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The dock's main tabs ([MainTabs]) as the chat list fragment wires them, with sample pages. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class MainTabsTest {

    @get:Rule val compose = createComposeRule()

    @Before
    fun useTheSavedCallsLayout() {
        DockItems.set(
            ApplicationProvider.getApplicationContext(),
            listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.PROFILE),
        )
    }

    private var back: OnBackPressedDispatcher? = null

    /** How often each page was composed from scratch. */
    private val composed = mutableMapOf<MainTab, Int>()
    // the host's selections from a swipe: the page docks select their own page, so they cannot tell
    private val swiped = mutableListOf<MainTab>()

    /** A dock item: clickable and selectable, unlike a page title of the same text. */
    private fun dockItem(label: String) =
        compose.onNode(hasText(label) and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))

    private fun show(style: TatrakStyle = TatrakStyle.GLASS, dark: Boolean = false, start: MainTab = MainTab.CHATS) {
        compose.setContent {
            TatrakTheme(darkTheme = dark, style = style, barBlur = BarBlur.OFF) {
                back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                Tabs(start)
            }
        }
    }

    @Test
    fun aTapSelectsTheTabAndBackReturnsToChats() {
        show()
        dockItem("Chats").assertIsSelected()
        dockItem("Calls").performClick()
        compose.waitForIdle()
        dockItem("Calls").assertIsSelected()
        dockItem("Chats").assertIsNotSelected()
        compose.onNodeWithText("Davit").assertIsDisplayed()
        compose.onNodeWithText("Saved Messages").assertDoesNotExist()
        compose.runOnIdle { back!!.onBackPressed() }
        compose.waitForIdle()
        dockItem("Chats").assertIsSelected()
        compose.onNodeWithText("Saved Messages").assertIsDisplayed()
        compose.onNodeWithText("Davit").assertDoesNotExist()
    }

    /** Telegram: the old and the new page side by side, the new one from the side of its tab; the dock stays put. */
    @Test
    fun midSwitchBothPagesShowSideBySide() {
        show()
        val dockTop = dockItem("Chats").getUnclippedBoundsInRoot().top
        compose.mainClock.autoAdvance = false
        dockItem("Calls").performClick()
        frames(6)
        val chats = compose.onNodeWithText("Saved Messages").getUnclippedBoundsInRoot()
        val calls = compose.onNodeWithText("Davit").getUnclippedBoundsInRoot()
        // Calls lies after Chats in the floating dock: it comes in from the right, Chats leaves to the left
        assertTrue("chats ${chats.left} calls ${calls.left}", chats.left < 0.dp && calls.left > chats.left)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/main_tabs_switching.png")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Saved Messages").assertDoesNotExist()
        assertEquals(dockTop, dockItem("Calls").getUnclippedBoundsInRoot().top)
    }

    /**
     * Telegram's swipe between the main tabs: on Chats it turns the folders first and goes on to Contacts only from the
     * last one; Calls goes back to Contacts from its own first tab (a swipe on to its other tabs is its pager's).
     */
    @Test
    fun aSwipeSwitchesToTheNeighbourTab() {
        show()
        var swipes = 0
        while (swipes < 6) {
            compose.onRoot().performTouchInput { swipeLeft() }
            compose.waitForIdle()
            swipes++
            if (compose.onAllNodesWithText("Bob").fetchSemanticsNodes().isNotEmpty()) break
        }
        // the three swipes before turn the built-in folders
        assertEquals(4, swipes)
        assertEquals(listOf(MainTab.CONTACTS), swiped)
        compose.onNodeWithText("Saved Messages").assertDoesNotExist()
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf(MainTab.CONTACTS, MainTab.CALLS), swiped)
        // from the second calls tab a swipe back is the calls pager's, from the first the main tabs'
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(listOf(MainTab.CONTACTS, MainTab.CALLS), swiped)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(listOf(MainTab.CONTACTS, MainTab.CALLS, MainTab.CONTACTS), swiped)
        dockItem("Contacts").assertIsSelected()
    }

    /** Blogs, as Calls: a swipe turns its own sections, and only one past the first or the last goes to the neighbour tab. */
    @Test
    fun aSwipeOnBlogsTurnsItsSectionsFirst() {
        DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.CALLS, MainTab.BLOGS, MainTab.PROFILE))
        show(start = MainTab.BLOGS)
        fun section(label: String) = compose.onNode(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        fun swipe(left: Boolean) {
            compose.onRoot().performTouchInput { if (left) swipeLeft() else swipeRight() }
            compose.waitForIdle()
        }
        section("Subscriptions").assertIsSelected()
        for (label in listOf("Contacts", "My blog")) {
            swipe(left = true)
            assertEquals("the swipe to $label left Blogs", emptyList<MainTab>(), swiped)
            section(label).assertIsSelected()
        }
        for (label in listOf("Contacts", "Subscriptions")) {
            swipe(left = false)
            assertEquals("the swipe back to $label left Blogs", emptyList<MainTab>(), swiped)
            section(label).assertIsSelected()
        }
        swipe(left = false)
        assertEquals("past the first section", listOf(MainTab.CALLS), swiped)
    }

    /** Android restores the page and the offset of a swipe it cut short, but not the finger that would finish it. */
    @Test
    fun aBlogsSwipeCutShortByARestartComesBackOnOneSection() {
        DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.CALLS, MainTab.BLOGS, MainTab.PROFILE))
        val restarts = StateRestorationTester(compose)
        restarts.setContent { TatrakTheme(style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) { Tabs(MainTab.BLOGS) } }
        fun left() = compose.onAllNodesWithText("Refresh posts").let { all ->
            List(all.fetchSemanticsNodes().size) { all[it].getUnclippedBoundsInRoot().left }
        }
        val open = left()
        compose.onRoot().performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(-width * 0.05f, 0f), delayMillis = 50) }
        }
        compose.waitForIdle()
        assertEquals("the held swipe does not show two sections", 2, left().size)
        restarts.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals("the sections stay between two pages", open, left())
    }

    @Test
    fun aSwipePastTheLastBlogsSectionGoesToTheNextTab() {
        DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.CALLS, MainTab.BLOGS, MainTab.PROFILE))
        show(start = MainTab.BLOGS)
        compose.onNodeWithText("My blog").performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals("a swipe back from the last section left Blogs", emptyList<MainTab>(), swiped)
        repeat(2) {
            compose.onRoot().performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        assertEquals(listOf(MainTab.PROFILE), swiped)
    }

    /** On a narrow phone with a large font no section name breaks onto a second line. */
    @Test
    fun theBlogsSectionNamesStayOnOneLine() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f)) {
                TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) {
                    Box(Modifier.width(320.dp)) { BlogsScreen({}) }
                }
            }
        }
        for (label in listOf("Subscriptions", "Contacts", "My blog")) {
            val layouts = mutableListOf<TextLayoutResult>()
            // the merged tree: the unmerged one also has the copy the row measures
            compose.onNodeWithText(label).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(label, 1, layouts.single().lineCount)
        }
    }

    /** A slow swipe under a third of the width springs back; the tab stays. */
    @Test
    fun aShortSwipeStaysOnTheTab() {
        show(start = MainTab.CONTACTS)
        val left = compose.onNodeWithText("Bob").getUnclippedBoundsInRoot().left
        slowDrag()
        assertTrue("the page follows the finger", compose.onNodeWithText("Bob").getUnclippedBoundsInRoot().left < left)
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(emptyList<MainTab>(), swiped)
        dockItem("Contacts").assertIsSelected()
        assertEquals(left, compose.onNodeWithText("Bob").getUnclippedBoundsInRoot().left)
        compose.onNodeWithText("Call 0").assertDoesNotExist()
    }

    /** Two pages slide: a tap on a third tab would swap one of them mid-way, so it is ignored (Telegram). */
    @Test
    fun aTapOnAThirdTabDuringTheSlideIsIgnored() {
        show()
        compose.mainClock.autoAdvance = false
        dockItem("Calls").performClick()
        frames(6)
        compose.onAllNodes(hasText("Contacts") and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).onLast().performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        dockItem("Calls").assertIsSelected()
        compose.onNodeWithText("Davit").assertIsDisplayed()
    }

    /** A tap on the swipe's own target while the pages spring back: the tap wins, not the spring back. */
    @Test
    fun aTapDuringTheSpringBackWins() {
        show(start = MainTab.CONTACTS)
        val home = left("Bob")
        slowDrag()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { up() }
        frames(3)
        var last = left("Bob")
        assertTrue("already back", last < home)
        // the dock held in place over the sliding pages, composed after them
        compose.onAllNodes(hasText("Calls") and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).onLast().performClick()
        repeat(10) {
            frames(1)
            val now = left("Bob")
            // the first frame may still belong to the spring back
            assertTrue("frame $it: jumped from $last to $now", now < home && (it == 0 || now <= last))
            last = now
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        dockItem("Calls").assertIsSelected()
        compose.onNodeWithText("Davit").assertIsDisplayed()
        compose.onNodeWithText("Bob").assertDoesNotExist()
    }

    @Test
    fun tappingTheCurrentTabCancelsAForwardSettle() {
        show(start = MainTab.CONTACTS)
        beginForwardSettle()
        compose.onAllNodes(hasText("Contacts") and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).onLast().performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(swiped.isEmpty())
        dockItem("Contacts").assertIsSelected()
    }

    @Test
    fun backOnChatsCancelsAForwardSettle() {
        show()
        repeat(3) {
            compose.onRoot().performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        beginForwardSettle()
        compose.runOnIdle {
            assertTrue(back!!.hasEnabledCallbacks())
            back!!.onBackPressed()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(swiped.isEmpty())
        dockItem("Chats").assertIsSelected()
    }

    /** The open tab is taken out of the bar: Chats, before it in the bar, still comes in from the left. */
    @Test
    fun chatsComesFromItsOwnSideWhenTheOpenTabIsRemoved() {
        var order by mutableStateOf(listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS))
        var tab by mutableStateOf(MainTab.CALLS)
        plainTabs({ tab }, { order }) { tab = it }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            order = order - MainTab.CALLS
            tab = MainTab.CHATS
        }
        frames(6)
        assertTrue("Chats at ${left("CHATS")}", left("CHATS") < 0.dp)
        assertTrue("Calls at ${left("CALLS")}", left("CALLS") > 0.dp)
        compose.mainClock.autoAdvance = true
    }

    /** Back during the slide turns it round from where the pages are. */
    @Test
    fun goingBackDuringTheSlideTurnsItRound() {
        var tab by mutableStateOf(MainTab.CHATS)
        plainTabs({ tab }, { listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS) }) { tab = it }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { tab = MainTab.CONTACTS }
        frames(6) // two of them prepare the page on its first visit
        val width = compose.onRoot().getUnclippedBoundsInRoot().width
        val before = left("CHATS")
        assertTrue("the slide has not begun: $before", before < 0.dp)
        compose.runOnIdle { tab = MainTab.CHATS }
        var last = before
        repeat(30) {
            frames(1)
            val now = left("CHATS")
            // two frames may still belong to the first slide, which takes the page no further than this by then
            assertTrue("jumped from $last to $now of $width", now > width * -0.9f)
            assertTrue("jumped from $last to $now", it < 2 || (now >= last && now <= 0.dp))
            if (it == 2) assertTrue("jumped from $before to $now", now < before + 200.dp)
            last = now
        }
        assertEquals(0.dp, last)
        compose.mainClock.autoAdvance = true
    }

    private val threeTabs = listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS)

    /** A third tab is chosen under a swipe: the pages go back first, then the tab slides in. */
    @Test
    fun aThirdTabWaitsForTheSwipeToGoBack() {
        var tab by mutableStateOf(MainTab.CHATS)
        plainTabs({ tab }, { threeTabs }, onSwipe = { swiped += it }) { tab = it }
        slowDrag(fraction = 0.44f)
        compose.mainClock.autoAdvance = false
        val held = left("CHATS")
        compose.runOnIdle {
            cancelSwipe()
            tab = MainTab.CALLS
        }
        assertSmooth("CHATS", 18, held)
        assertEquals("the dock shows the chosen tab", MainTab.CALLS, docked)
        assertSmooth("CHATS", 12)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0.dp, left("CALLS"))
        compose.onNodeWithText("CHATS").assertDoesNotExist()
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(0.dp, left("CALLS"))
        assertEquals(emptyList<MainTab>(), swiped)
    }

    /** The same after a tap: the second tab comes in whole before the third one follows. */
    @Test
    fun aThirdTabWaitsForTheSlideUnderWay() {
        var tab by mutableStateOf(MainTab.CHATS)
        plainTabs({ tab }, { threeTabs }) { tab = it }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { tab = MainTab.CONTACTS }
        frames(7) // two of them prepare the page on its first visit
        val sliding = left("CONTACTS")
        assertTrue("not under way: $sliding", sliding > 0.dp && sliding < compose.onRoot().getUnclippedBoundsInRoot().width)
        compose.runOnIdle { tab = MainTab.CALLS }
        assertSmooth("CONTACTS", 30, sliding)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0.dp, left("CALLS"))
        compose.onNodeWithText("CONTACTS").assertDoesNotExist()
    }

    /** A swipe that starts in the frames that prepare a chosen page on its first visit goes back, then the chosen page slides in. */
    @Test
    fun aSwipeDuringAFirstVisitGivesWayToTheChosenTab() {
        var tab by mutableStateOf(MainTab.CHATS)
        plainTabs({ tab }, { threeTabs }, onSwipe = { swiped += it }) { tab = it }
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(center) }
        compose.runOnIdle { tab = MainTab.CALLS }
        frames(1)
        compose.onRoot().performTouchInput { repeat(8) { moveBy(Offset(-width * 0.05f, 0f), delayMillis = 0) } }
        val held = left("CHATS")
        assertTrue("the swipe did not start: $held", held < 0.dp)
        assertSmooth("CHATS", 24, held)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0.dp, left("CALLS"))
        compose.onNodeWithText("CHATS").assertDoesNotExist()
        assertEquals(emptyList<MainTab>(), swiped)
    }

    /** The page under the finger is taken out of the bar: the open tab comes back, and the finger holds nothing any more. */
    @Test
    fun aHeldSwipeGoesBackWhenItsTargetLeavesTheBar() {
        var order by mutableStateOf(threeTabs)
        plainTabs({ MainTab.CHATS }, { order }, onSwipe = { swiped += it }) {}
        slowDrag(fraction = 0.44f)
        compose.mainClock.autoAdvance = false
        val held = left("CHATS")
        compose.runOnIdle { order = order - MainTab.CONTACTS }
        assertSmooth("CHATS", 30, held)
        assertEquals(0.dp, left("CHATS"))
        compose.mainClock.autoAdvance = true
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(0.dp, left("CHATS"))
        assertEquals(emptyList<MainTab>(), swiped)
    }

    @Test
    fun aForwardSettleGoesBackWhenItsTargetLeavesTheBar() {
        var order by mutableStateOf(threeTabs)
        plainTabs({ MainTab.CHATS }, { order }, onSwipe = { swiped += it }) {}
        beginForwardSettle()
        assertEquals(MainTab.CONTACTS, docked)
        val settling = left("CHATS")
        compose.runOnIdle { order = order - MainTab.CONTACTS }
        assertSmooth("CHATS", 1, settling)
        assertEquals("the dock shows a tab it no longer has", MainTab.CHATS, docked)
        assertSmooth("CHATS", 30)
        assertEquals(emptyList<MainTab>(), swiped)
        assertEquals(0.dp, left("CHATS"))
        compose.mainClock.autoAdvance = true
    }

    /** A fling back keeps the tab, also one that goes faster down than sideways. */
    @Test
    fun aSlantedFlingBackKeepsTheTab() {
        plainTabs({ MainTab.CHATS }, { threeTabs }, onSwipe = { swiped += it }) {}
        val screen = compose.onRoot().getUnclippedBoundsInRoot().width
        // the finger must not stand still before it lifts
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            down(Offset(width * 0.9f, height * 0.3f))
            repeat(13) { moveBy(Offset(-width * 0.05f, 0f), delayMillis = 50) }
            // 700 dp per second back and 900 down; the pages stay past the third that would switch
            repeat(8) { moveBy(Offset(11.2.dp.toPx(), 14.4.dp.toPx()), delayMillis = 16) }
        }
        assertTrue("at ${left("CHATS")}", left("CHATS") < screen * -0.34f)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(emptyList<MainTab>(), swiped)
        assertEquals(0.dp, left("CHATS"))
    }

    /** [n] frames in which [page], last at [start], never moves further at once than the first step of a whole slide (EaseOutQuint, 16 of 320 ms: 23 %). */
    private fun assertSmooth(page: String, n: Int, start: Dp = left(page)) {
        val limit = compose.onRoot().getUnclippedBoundsInRoot().width * 0.24f
        var last = start
        repeat(n) {
            frames(1)
            val now = left(page)
            assertTrue("frame $it: $page jumped from $last to $now", now - last <= limit && last - now <= limit)
            last = now
        }
    }

    private fun left(page: String) = compose.onNodeWithText(page).getUnclippedBoundsInRoot().left

    private var cancelSwipe = {}
    /** The tab the dock over the sliding pages showed last. */
    private var docked: MainTab? = null

    private fun plainTabs(tab: () -> MainTab, order: () -> List<MainTab>, onSwipe: ((MainTab) -> Unit)? = null, select: (MainTab) -> Unit) {
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                MainTabs(
                    tab(),
                    order(),
                    onBack = { select(MainTab.CHATS) },
                    dock = { selected, _, accept ->
                        docked = selected
                        cancelSwipe = { accept(MainTab.CHATS) }
                    },
                    onSwipe = onSwipe,
                ) { page ->
                    Box(Modifier.fillMaxSize()) { Text(page.name) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun beginForwardSettle() {
        slowDrag(fraction = 0.44f)
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { up() }
        frames(3)
    }

    private fun slowDrag(fraction: Float = 0.2f) {
        compose.onRoot().performTouchInput {
            down(center)
            repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(-width * fraction / 10f, 0f), delayMillis = 100) }
        }
        compose.waitForIdle()
    }

    /** Back to an earlier tab: the pages move the other way. */
    @Test
    fun anEarlierTabComesInFromTheLeft() {
        show(start = MainTab.CALLS)
        compose.mainClock.autoAdvance = false
        dockItem("Contacts").performClick()
        frames(6)
        val contacts = compose.onNodeWithText("Bob").getUnclippedBoundsInRoot()
        assertTrue("contacts ${contacts.left}", contacts.left < 0.dp)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun aTapOnTheCurrentTabScrollsItToTheTop() {
        show(start = MainTab.CALLS)
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 400f, endY = top + 200f, durationMillis = 300) }
        compose.waitForIdle()
        compose.onNodeWithText("Call 0").assertDoesNotExist()
        dockItem("Calls").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Call 0").assertIsDisplayed()
        dockItem("Calls").assertIsSelected()
    }

    /** A page keeps its state while another tab shows: the Contacts search is still open on return. */
    @Test
    fun aPageKeepsItsStateAcrossTabs() {
        show(start = MainTab.CONTACTS)
        compose.onNode(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Search"))).performClick()
        compose.waitForIdle()
        dockItem("Calls").performClick()
        compose.waitForIdle()
        dockItem("Contacts").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Search contacts").assertIsDisplayed()
        // Back closes the search first, then goes to Chats
        compose.runOnIdle { back!!.onBackPressed() }
        compose.waitForIdle()
        dockItem("Contacts").assertIsSelected()
        compose.runOnIdle { back!!.onBackPressed() }
        compose.waitForIdle()
        dockItem("Chats").assertIsSelected()
    }

    /** A page kept off screen neither takes Back (its open search) nor follows a tap on another tab, and is not composed anew on return. */
    @Test
    fun aHiddenPageStaysComposedButIdle() {
        show(start = MainTab.CALLS)
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 400f, endY = top + 200f, durationMillis = 300) }
        compose.waitForIdle()
        dockItem("Contacts").performClick()
        compose.waitForIdle()
        compose.onNode(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Search"))).performClick()
        compose.waitForIdle()
        // the tap on the current tab scrolls Contacts only, not the hidden Calls
        dockItem("Contacts").performClick()
        compose.waitForIdle()
        dockItem("Calls").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Call 0").assertDoesNotExist()
        // the hidden Contacts search does not take Back
        compose.runOnIdle { back!!.onBackPressed() }
        compose.waitForIdle()
        dockItem("Chats").assertIsSelected()
        dockItem("Calls").performClick()
        compose.waitForIdle()
        assertEquals(mapOf(MainTab.CHATS to 1, MainTab.CONTACTS to 1, MainTab.CALLS to 1), composed)
    }

    @Test
    fun floatingTabsLight() = tabs(TatrakStyle.GLASS, dark = false, "floating", listOf("Chats", "Contacts", "Calls"))

    @Test
    @Config(qualifiers = "+night")
    fun floatingTabsDark() = tabs(TatrakStyle.GLASS, dark = true, "floating", listOf("Chats", "Contacts", "Calls"))

    @Test
    fun slateTabsLight() = tabs(TatrakStyle.SLATE_SEA, dark = false, "slate", listOf("Chats", "Contacts", "Calls"))

    @Test
    @Config(qualifiers = "+night")
    fun slateTabsDark() = tabs(TatrakStyle.SLATE_SEA, dark = true, "slate", listOf("Chats", "Contacts", "Calls"))

    /** A Settings item of its own frees the classic bar's Profile slot: both show, nothing is hidden (owner, 2026-12-08). */
    @Test
    fun theClassicBarShowsProfileBesideASettingsItem() {
        DockItems.set(ApplicationProvider.getApplicationContext(), listOf(MainTab.CHATS, MainTab.SETTINGS, MainTab.PROFILE))
        show(TatrakStyle.SLATE_SEA)
        dockItem("Settings").assertIsDisplayed()
        dockItem("Profile").assertIsDisplayed()
    }

    @Test
    fun savedDockLayoutDisplaysTheBlogsDestination() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString(DockItems.KEY, "CHATS,BLOGS,PROFILE").apply()

        show(TatrakStyle.SLATE_SEA)

        dockItem("Blogs").assertIsDisplayed()
        dockItem("Blogs").performClick()
        compose.onNodeWithText("Subscriptions").assertIsSelected()
        compose.onNodeWithText("No posts from the authors you follow.").assertIsDisplayed()
        compose.assertTabsFillTheRow("Subscriptions", "My blog")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/blogs_docked.png")
        compose.onNodeWithText("My blog").performClick()
        compose.onNodeWithText("My blog").assertIsSelected()
        compose.runOnIdle { back!!.onBackPressed() }
        dockItem("Chats").assertIsSelected()
    }

    /** Five items without labels: Telegram's icon-only bar, the long press opening the item's menu. */
    @Test
    fun fiveItemsWithoutLabels() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        DockItems.set(context, listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.SAVED, MainTab.PROFILE))
        DockLabels.set(context, false)
        var editor = 0
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) {
                CompositionLocalProvider(LocalDockEditor provides { editor++ }) { Tabs(MainTab.CHATS) }
            }
        }
        // no text, TalkBack still reads the name
        compose.onNodeWithText("Saved messages").assertDoesNotExist()
        compose.onNodeWithContentDescription("Saved messages").assertIsDisplayed().performTouchInput { longClick() }
        compose.onNodeWithText("Remove from bar").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/main_tabs_five_icons_menu.png")
        compose.onNodeWithText("Remove from bar").performClick()
        compose.waitForIdle()
        assertEquals(listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.PROFILE), DockItems.parse(PreferenceManager.getDefaultSharedPreferences(context).getString(DockItems.KEY, null)))
        // Chats cannot go: the editor at once
        compose.onNodeWithContentDescription("Chats").performTouchInput { longClick() }
        assertEquals(1, editor)
    }

    /** The editor over the list: the bar's items with remove and drag handles, then what can be added. */
    @Test
    fun editorSheet() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.GLASS, barBlur = BarBlur.OFF) { DockEditorSheet(floating = true) {} } }
        compose.onNodeWithText("Bottom bar").assertIsDisplayed()
        compose.onNodeWithText("Media").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/dock_editor_sheet.png")
        compose.onAllNodesWithContentDescription("Add")[0].performClick()
        compose.waitForIdle()
        val stored = PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext()).getString(DockItems.KEY, null)
        assertEquals("CHATS,CONTACTS,CALLS,SETTINGS,PROFILE", stored)
        // TalkBack: the moves sit on the node that reads the name, only those possible from there
        fun moves(name: String) = compose.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Move down"), moves("Chats").map { it.label })
        compose.runOnIdle { moves("Contacts").first { it.label == "Move down" }.action() }
        compose.waitForIdle()
        assertEquals("CHATS,CALLS,CONTACTS,SETTINGS,PROFILE", PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext()).getString(DockItems.KEY, null))
    }

    /** The names agree with the bar: the classic one calls Profile Settings while it has no Settings item. */
    @Test
    fun theClassicBarsEditorCallsProfileSettings() {
        compose.setContent { TatrakTheme(darkTheme = false, style = TatrakStyle.SLATE_SEA, floatingBars = false) { DockEditorSheet(floating = false) {} } }
        compose.onNodeWithText("Bottom bar").assertIsDisplayed()
        compose.onNodeWithText("Profile").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h230dp-xxhdpi")
    fun dockEditorScrollsUpWhileDraggingInAShortWindow() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val order = listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.SETTINGS, MainTab.PROFILE)
        DockItems.set(app, order)
        compose.setContent { TatrakTheme(darkTheme = false, barBlur = BarBlur.OFF) { DockEditorSheet(floating = true) {} } }
        val profile = compose.onNodeWithText("Profile").performScrollTo()
        val sheetRoot = compose.onAllNodes(isRoot()).onLast()
        compose.mainClock.autoAdvance = false
        try {
            profile.performTouchInput { down(center) }
            frames(45)
            sheetRoot.performTouchInput { moveTo(Offset(centerX, 42.dp.toPx())) }
            frames(45)
            sheetRoot.performTouchInput { up() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle { assertEquals(listOf(MainTab.PROFILE) + order.dropLast(1), DockItems.get(app)) }
    }

    /** Holding a row at the edge without moving it is no drag: nothing scrolls and the order stays. */
    @Test
    @Config(qualifiers = "w411dp-h230dp-xxhdpi")
    fun dockEditorKeepsTheOrderWhenARowAtTheEdgeIsOnlyHeld() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val order = listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.SETTINGS, MainTab.PROFILE)
        DockItems.set(app, order)
        compose.setContent { TatrakTheme(darkTheme = false, barBlur = BarBlur.OFF) { DockEditorSheet(floating = true) {} } }
        compose.onNodeWithText("Activity").performScrollTo()
        val calls = compose.onNodeWithText("Calls").performScrollTo() // now the first row in view
        compose.mainClock.autoAdvance = false
        try {
            calls.performTouchInput { down(center) }
            frames(90)
            compose.onAllNodes(isRoot()).onLast().performTouchInput { up() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle { assertEquals(order, DockItems.get(app)) }
    }

    /** Each page of a dock style, in its order (Profile and Settings open a screen of their own); on the other tabs the dock is the same, only the selection moves. */
    private fun tabs(style: TatrakStyle, dark: Boolean, name: String, labels: List<String>) {
        show(style, dark)
        val dockTop = dockItem("Chats").getUnclippedBoundsInRoot().top
        for (label in labels) {
            dockItem(label).performClick()
            compose.waitForIdle()
            dockItem(label).assertIsSelected()
            assertEquals(label, dockTop, dockItem(label).getUnclippedBoundsInRoot().top)
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/main_tabs_${name}_${label.lowercase()}_${if (dark) "dark" else "light"}.png")
        }
    }

    /** Paused clock: the switch starts in an effect, which runs on the main looper. */
    private fun frames(n: Int) =
        repeat(n) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
        }

    @Composable
    private fun Tabs(start: MainTab) {
        var tab by remember { mutableStateOf(start) }
        var top by remember { mutableIntStateOf(0) }
        val select: (MainTab) -> Unit = { if (it == tab) top++ else tab = it }
        val dock = { selected: MainTab -> @Composable { backdrop: BarBackdrop? -> TabDock(selected, null, select, backdrop) } }
        MainTabs(
            tab,
            DockItems.remember(),
            onBack = { tab = MainTab.CHATS },
            dock = { selected, backdrop, accept ->
                TabDock(selected, null, { item ->
                    if (accept(item)) select(item)
                }, backdrop)
            },
            onSwipe = {
                swiped += it
                select(it)
            },
        ) { page ->
            remember { composed.merge(page, 1, Int::plus) }
            when (page) {
                MainTab.CHATS -> ChatListScreen(chats, NoListActions, onTab = select)
                MainTab.CONTACTS -> NewChatScreen(contacts, NoNewChat, contactsOnly = true, dock = dock(page), scrollToTop = top)
                MainTab.CALLS -> CallsScreen(calls, NoCalls, dock = dock(page), scrollToTop = top)
                MainTab.BLOGS -> BlogsScreen({ select(MainTab.CHATS) }, dock(page))
                else -> Unit
            }
        }
    }

    private val chats =
        ChatListState(
            loaded = true,
            chats =
                listOf("Saved Messages", "Ani", "Tatrak team").mapIndexed { i, title ->
                    ChatListItem(
                        uuid = "c$i",
                        title = title,
                        isGroup = i == 2,
                        preview = "Hello",
                        previewSender = null,
                        isDraft = false,
                        isServicePreview = false,
                        isTyping = false,
                        timestamp = System.currentTimeMillis() - i * 3_600_000L,
                        unreadCount = 0,
                        isMuted = false,
                        isPinned = false,
                        outgoingStatus = null,
                        isOnline = false,
                        isArchived = false,
                        avatar = null,
                        isSavedMessages = i == 0,
                    )
                },
        )

    private val contacts =
        NewChatState(
            rows = NewChatRow.entries,
            contacts = listOf(NewChatEntry("a", "Ani", AnnotatedString("online"), online = true), NewChatEntry("b", "Bob", AnnotatedString("bob@tatrak.am"))),
            loaded = true,
        )

    private val calls =
        CallsState(
            (0 until 20).map { i ->
                val name = if (i == 1) "Davit" else "Call $i"
                CallEntry("$i", "c$i", name, System.currentTimeMillis() - i * 3_600_000L, received = true, missed = false, icon = R.drawable.ic_call_received_24dp)
            },
            loaded = true,
        )

    private object NoCalls : CallsActions {
        override fun back() {}

        override fun openChat(chat: String) {}

        override fun call(chat: String, video: Boolean) {}
    }

    private object NoNewChat : NewChatActions {
        override fun back() {}

        override fun search(needle: String) {}

        override fun searchDone() {}

        override fun row(row: NewChatRow) {}

        override fun openContact(key: String) {}

        override fun openGroup(key: String) {}

        override fun contactMenu(key: String, item: NewChatMenu) {}

        override fun groupMenu(key: String, item: NewChatMenu) {}

        override fun toggleHideOffline() {}
    }
}
