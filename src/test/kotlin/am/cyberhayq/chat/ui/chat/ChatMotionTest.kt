package am.cyberhayq.chat.ui.chat

import kotlin.math.abs
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.SemanticsMatcher
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** What changes in a chat moves or fades there: checked half way, at the end, and that what leaves is dead to touches. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChatMotionTest {
    @get:Rule val compose = createComposeRule()

    private val hello = message("m1", "Hello there")

    private fun message(key: String, text: String, reactions: List<ReactionChip> = emptyList()) =
        MessageItem(
            key, "Today", false, GroupPosition.SINGLE, MessageKind.TEXT, AnnotatedString(text), "12:00",
            reactions = reactions, actions = MessageActions(canCopy = true, canReply = true, canReact = true, canRemoveReaction = true),
        )

    private fun row(item: () -> MessageItem) =
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                MessageRow(item(), false, NoChatActions(), MutableStateFlow(VoicePlayback()), onMenu = { _, _ -> }, onSelect = {}, onSwipeReply = {})
            }
        }

    private fun height(): Dp = compose.onRoot().getUnclippedBoundsInRoot().let { it.bottom - it.top }

    /** The first reaction makes room for itself instead of jumping in, and the last one gives it back. */
    @Test
    fun aReactionGrowsInAndShrinksOut() {
        var item by mutableStateOf(hello)
        row { item }
        val plain = height()
        compose.mainClock.autoAdvance = false
        item = message("m1", "Hello there", listOf(ReactionChip("🔥", 1, true)))
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80)
        val half = height()
        compose.mainClock.advanceTimeBy(2_000)
        val full = height()
        assertTrue("$plain < $half < $full", plain < half && half < full)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_reaction.png")
        item = hello
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80)
        assertTrue("${height()} in $plain..$full", height() > plain && height() < full)
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(plain, height())
        compose.onNodeWithText("🔥", useUnmergedTree = true).assertDoesNotExist()
    }

    /** A row that comes with its reactions (scrolled to) shows them at once. */
    @Test
    fun reactionsOfANewRowDoNotMove() {
        compose.mainClock.autoAdvance = false
        row { message("m1", "Hello there", listOf(ReactionChip("🔥", 1, true))) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        val first = height()
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(first, height())
    }

    private var reply by mutableStateOf<ReplyPreview?>(null)
    private var back: OnBackPressedDispatcher? = null

    private fun chat(copied: MutableList<String> = mutableListOf()) {
        val state = ChatState(conversationUuid = "c1", header = ChatHeader(title = "Ani"), items = listOf(hello), loaded = true)
        val actions = object : NoChatActions() {
            override fun copyMessages(uuids: List<String>) { copied += uuids }
        }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) {
                back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                ChatScreen(
                    state = state, input = TextFieldValue(), onInputChange = {}, reply = reply, actions = actions,
                    voice = MutableStateFlow(VoicePlayback()), recording = MutableStateFlow(VoiceRecording()),
                )
            }
        }
    }

    private fun left() = compose.onNodeWithText("Hello there", useUnmergedTree = true).getUnclippedBoundsInRoot().left

    /** Selection mode moves the bubble aside for its check mark and brings it back. */
    @Test
    fun selectionMovesTheBubble() {
        chat()
        val plain = left()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Hello there").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80)
        val half = left()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_selection_half.png")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        val full = left()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_selection.png")
        assertTrue("$plain < $half < $full", plain < half && half < full)
        compose.onNodeWithContentDescription("Cancel selection").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(plain, left())
    }

    /** A second tap on the selection bar's button while the bar fades out does nothing. */
    @Test
    fun theLeavingSelectionBarTakesNoTaps() {
        val copied = mutableListOf<String>()
        chat(copied)
        compose.onNodeWithText("Hello there").performTouchInput { longClick() }
        compose.waitForIdle()
        val copy = compose.onNodeWithContentDescription("Copy").assertHasClickAction().fetchSemanticsNode().boundsInRoot.center
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(copy); up() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        compose.onRoot().performTouchInput { down(copy); up() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("m1"), copied)
        compose.onNodeWithContentDescription("Copy").assertDoesNotExist()
    }

    /** The reply panel closes gradually, the messages coming down with it. */
    @Test
    fun theReplyPanelCloses() {
        chat()
        fun top() = compose.onNodeWithText("Hello there", useUnmergedTree = true).getUnclippedBoundsInRoot().top
        val plain = top()
        reply = ReplyPreview("m1", "Ani", "What is it?", 0)
        compose.waitForIdle()
        val open = top()
        compose.mainClock.autoAdvance = false
        reply = null
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80)
        val half = top()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_reply_closing.png")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        assertTrue("$open < $half < $plain", open < half && half < plain)
        assertEquals(plain, top())
    }

    /** The message menu fades out after Back; TalkBack and a second tap do not reach it meanwhile, and Back is not the menu's any more. */
    @Test
    fun theMenuFadesOut() {
        val copied = mutableListOf<String>()
        chat(copied)
        compose.onNodeWithText("Hello there").performClick()
        compose.waitForIdle()
        val copy = compose.onNodeWithText("Copy").assertExists().fetchSemanticsNode().boundsInRoot.center
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { back!!.onBackPressed() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("Copy").assertDoesNotExist()
        // the copy of the bubble is still drawn over the row's own
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_menu_closing.png")
        val scrim = { compose.onRoot().captureToImage().toPixelMap()[2, 2] }
        val fading = scrim()
        assertTrue(compose.runOnUiThread { !back!!.hasEnabledCallbacks() })
        compose.onRoot().performTouchInput { down(copy); up() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(emptyList<String>(), copied)
        assertTrue("$fading", fading != scrim())
        compose.onAllNodesWithText("Hello there", useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(1, it.size) }
    }

    private fun picture(progress: Int) =
        MessageItem("m1", "Today", false, GroupPosition.SINGLE, MessageKind.IMAGE, AnnotatedString(""), "12:00", media = MediaInfo(400, 300, false, progress))

    /** A finished transfer: its ring fades out over the picture instead of vanishing. */
    @Test
    fun theTransferRingFadesOut() {
        var item by mutableStateOf(picture(80))
        row { item }
        val ring = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        val at = compose.onNode(ring, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        // inside the ring, on its dark disc
        fun pixel() = compose.onRoot().captureToImage().toPixelMap()[at.x.toInt(), at.y.toInt()]
        val shown = pixel()
        compose.mainClock.autoAdvance = false
        item = picture(-1)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        val half = pixel()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_transfer_fading.png")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        val gone = pixel()
        assertTrue("$shown, $half, $gone", half != shown && half != gone && shown != gone)
        compose.onNode(ring, useUnmergedTree = true).assertDoesNotExist()
    }

    /** A tap on a quote scrolls to its message, which ends up in the middle of the list. */
    @Test
    fun aQuoteScrollsToItsMessage() {
        val items = (0 until 60).map { message("m$it", "Message $it").copy(reply = if (it == 0) ReplyHeader("Ani", "The quote", 0, "m40") else null) }
        compose.setContent {
            TatrakTheme(darkTheme = false, style = TatrakStyle.TELEGRAM) {
                ChatScreen(
                    state = ChatState(conversationUuid = "c1", header = ChatHeader(title = "Ani"), items = items, loaded = true),
                    input = TextFieldValue(), onInputChange = {}, reply = null, actions = NoChatActions(),
                    voice = MutableStateFlow(VoicePlayback()), recording = MutableStateFlow(VoiceRecording()),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Message 25").assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("The quote", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        // it goes past the messages between; a jump would not show them
        var passed = false
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            passed = passed || compose.onAllNodesWithText("Message 25", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(passed)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(5_000)
        val row = compose.onNodeWithText("Message 40", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val middle = ((row.top + row.bottom) / 2).value
        val height = height().value
        assertTrue("$middle of $height", middle in height * 0.4f..height * 0.6f)
    }

    /** The voice bar keeps its last line while it closes. */
    @Test
    fun theVoiceBarCloses() {
        val bar = MutableStateFlow<VoiceBarState?>(VoiceBarState("c1", "v1", "Ani", true, 7_000, 19_000, 1f))
        compose.setContent { TatrakTheme(darkTheme = false) { Column { VoiceBar(bar, NoVoiceBarActions); Box(Modifier.size(10.dp).testTag("below")) } } }
        fun top() = compose.onNodeWithTag("below").getUnclippedBoundsInRoot().top
        val open = top()
        compose.mainClock.autoAdvance = false
        bar.value = null
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        assertTrue("${top()} of $open", top() > 0.dp && top() < open)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/motion_voice_bar_closing.png")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0.dp, top())
    }

    /** Of the pixels around [at] (within 21 dp, on the dark disc), how many are white: the arc, not its tinted track. */
    private fun arc(at: Offset): Int {
        val map = compose.onRoot().captureToImage().toPixelMap()
        val reach = 21 * map.width / 411
        var count = 0
        for (x in -reach..reach) for (y in -reach..reach) {
            if (x * x + y * y > reach * reach) continue
            val pixel = map[(at.x.toInt() + x).coerceIn(0, map.width - 1), (at.y.toInt() + y).coerceIn(0, map.height - 1)]
            // the track is tinted, the arc is not
            if (pixel.green > 0.6f && abs(pixel.blue - pixel.green) < 0.02f) count++
        }
        return count
    }

    /** The arc fades with its disc: a transfer that ends must not empty it first. */
    @Test
    fun theArcFadesWithItsRing() {
        var item by mutableStateOf(picture(80))
        row { item }
        val ring = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        val at = compose.onNode(ring, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val full = arc(at)
        compose.mainClock.autoAdvance = false
        item = picture(-1)
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val leaving = arc(at)
        assertTrue("$leaving of $full", full > 0 && leaving > full / 2)
    }

    /** The bubble goes with the finger and uncovers the arrow behind it, in both directions of writing. */
    @Test
    fun theSwipedMessageFollowsTheFinger() {
        var current by mutableStateOf(SwipeMethod.SIGNAL)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction, LocalSwipeMethod provides current) {
                TatrakTheme(darkTheme = false) {
                    MessageRow(hello.copy(actions = MessageActions(canReply = true)), false, NoChatActions(), MutableStateFlow(VoicePlayback()), onMenu = { _, _ -> }, onSelect = {}, onSwipeReply = {})
                }
            }
        }
        for (method in SwipeMethod.entries) for (writing in LayoutDirection.entries) {
            compose.runOnIdle {
                current = method
                direction = writing
            }
            compose.waitForIdle()
            val rest = left()
            val at = compose.onNodeWithText("Hello there", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            compose.onRoot().performTouchInput {
                down(at)
                repeat(8) { moveBy(Offset(20f * density * method.direction, 0f), 16) }
            }
            val moved = (left() - rest) * method.direction
            assertTrue("$method $writing moved by $moved", moved > 30.dp)
            compose.onRoot().performTouchInput { up() }
            compose.waitForIdle()
        }
    }
}
