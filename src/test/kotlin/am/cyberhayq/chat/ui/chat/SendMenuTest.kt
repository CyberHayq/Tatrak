package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureScreenRoboImage
import eu.siacs.conversations.entities.Message
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The send button's long-press menu: just above the button, over the dimmed chat, with the keyboard left alone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SendMenuTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var window: WindowView
    private lateinit var swipeBack: SwipeBackLayout
    private var sent = 0
    private var left = 0
    private var back: () -> Unit = {}

    /**
     * Robolectric's visible frame is always the whole display. A phone's leaves out the status bar and the keyboard, and
     * that frame is what a popup is placed in.
     */
    private class WindowView(context: Context) : FrameLayout(context) {
        var ime = 0

        override fun getWindowVisibleDisplayFrame(out: Rect) {
            val metrics = resources.displayMetrics
            out.set(0, STATUS_BAR, metrics.widthPixels, metrics.heightPixels - ime)
        }
    }

    private fun show(
        input: String = "Lunch at one?",
        floating: Boolean = true,
        dark: Boolean = false,
        rtl: Boolean = false,
        scheduled: List<ScheduledStore.Row> = emptyList(),
    ) {
        val actions = object : ChatActions by ChatScreenshotTest.FakeActions {
            override fun send() { sent++ }
        }
        val state =
            ChatState(
                loaded = true,
                conversationUuid = "c1",
                header = ChatHeader("Ani", "online", subtitleActive = true, isOnline = true),
                items = emptyList(),
                composer = ComposerInfo(hint = "Send encrypted message", canSchedule = true),
                scheduled = scheduled,
            )
        compose.setContent {
            val activity = LocalContext.current as Activity
            window = remember { WindowView(activity).also { activity.addContentView(it, FrameLayout.LayoutParams(0, 0)) } }
            swipeBack = remember { SwipeBackLayout(activity as ComponentActivity) }
            val dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            back = dispatcher::onBackPressed
            // the host's Back, which leaves the chat
            BackHandler { left++ }
            CompositionLocalProvider(
                LocalView provides window,
                LocalSwipeBack provides swipeBack,
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TatrakTheme(
                    darkTheme = dark,
                    style = if (floating) TatrakStyle.GLASS else TatrakStyle.TELEGRAM,
                    floatingBars = floating,
                ) {
                    ChatScreen(
                        state = state,
                        input = TextFieldValue(input),
                        onInputChange = {},
                        reply = null,
                        actions = actions,
                        voice = MutableStateFlow(VoicePlayback()),
                        recording = MutableStateFlow(VoiceRecording()),
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun keyboard(height: Int) {
        compose.runOnUiThread {
            window.ime = height
            ViewCompat.dispatchApplyWindowInsets(
                window,
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
                    .build(),
            )
        }
        compose.waitForIdle()
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription("Send").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText(ENTRY).assertExists()
    }

    private val SemanticsNode.onScreen get() = androidx.compose.ui.geometry.Rect(positionOnScreen, Offset(positionOnScreen.x + size.width, positionOnScreen.y + size.height))

    /** The 48 dp touch target: the node is the 40 dp circle in its middle. */
    private fun sendButton() = compose.onNodeWithContentDescription("Send").fetchSemanticsNode().onScreen.inflate(4 * DENSITY)

    /** The menu's visible surface, not only its entry: Material marks a surface as a container. */
    @Suppress("DEPRECATION")
    private fun menu() =
        generateSequence(compose.onNodeWithText(ENTRY).fetchSemanticsNode()) { it.parent }
            .first { it.config.getOrNull(SemanticsProperties.IsContainer) == true }
            .onScreen

    /** In dp, from the menu's bottom edge to the top of the [sendButton]. */
    private fun gap() = (sendButton().top - menu().bottom) / DENSITY

    /** The chat's own window: the wallpaper at a point no bar, bubble or menu covers. */
    private fun wallpaper(): Color = compose.onAllNodes(isRoot())[0].captureToImage().asPixel(30, 900)

    private fun androidx.compose.ui.graphics.ImageBitmap.asPixel(x: Int, y: Int): Color {
        val pixel = IntArray(1)
        readPixels(pixel, x, y, 1, 1)
        return Color(pixel[0])
    }

    private fun assertDimmed(before: Color, now: Color) {
        val expected = listOf(before.red, before.green, before.blue).map { it * (1 - DIM) }
        listOf(now.red, now.green, now.blue).zip(expected).forEach { (is_, want) -> assertEquals("the chat under the menu", want, is_, 0.01f) }
    }

    @Test
    fun justAboveTheSendButton() {
        show()
        keyboard(0)
        openMenu()
        assertEquals(GAP, gap(), 0.5f)
    }

    @Test
    fun justAboveTheSendButtonWithTheKeyboardOpen() {
        show()
        val closed = sendButton().top
        keyboard(KEYBOARD)
        assertEquals("the keyboard lifts the composer", closed - KEYBOARD, sendButton().top, 1f)
        openMenu()
        assertEquals(GAP, gap(), 0.5f)
    }

    @Test
    fun justAboveTheSendButtonInTheClassicComposer() {
        show(floating = false)
        keyboard(KEYBOARD)
        openMenu()
        assertEquals(GAP, gap(), 0.5f)
    }

    @Test
    fun justAboveTheSendButtonWithATallDraft() {
        show(input = (1..6).joinToString("\n") { "Line $it" })
        keyboard(KEYBOARD)
        openMenu()
        assertEquals(GAP, gap(), 0.5f)
    }

    @Test
    fun justAboveTheSendButtonUnderTheScheduledPanel() {
        val row = ScheduledStore.Row("r1", "c1", 0, "ani@example.am", "Happy birthday!", Message.ENCRYPTION_AXOLOTL, 1_899_694_800_000, 0, 0, 0, ScheduledStore.PENDING, 0)
        show(scheduled = listOf(row))
        keyboard(KEYBOARD)
        openMenu()
        assertEquals(GAP, gap(), 0.5f)
    }

    /** Passes with the popup too: the end edge stays the button's. */
    @Test
    fun endsAtTheButtonsEdge() {
        show()
        openMenu()
        assertEquals(sendButton().right, menu().right, 1f)
    }

    /** Passes with the popup too: mirrored, the button is at the left. */
    @Test
    fun endsAtTheButtonsEdgeInRightToLeft() {
        show(rtl = true)
        openMenu()
        assertEquals(sendButton().left, menu().left, 1f)
    }

    @Test
    fun dimsTheChatWhileOpen() {
        show()
        val before = wallpaper()
        openMenu()
        captureScreenRoboImage("build/outputs/roborazzi/chat_send_menu_glass.png")
        assertDimmed(before, wallpaper())
        compose.onAllNodes(isRoot())[0].performTouchInput { click(Offset(30f, 900f)) }
        compose.waitForIdle()
        compose.onNodeWithText(ENTRY).assertDoesNotExist()
        assertEquals("the dim goes with the menu", before, wallpaper())
    }

    @Test
    @Config(qualifiers = "+night")
    fun dimsTheChatInTheDarkClassicStyle() {
        show(floating = false, dark = true)
        val before = wallpaper()
        openMenu()
        captureScreenRoboImage("build/outputs/roborazzi/chat_send_menu_classic_dark.png")
        assertDimmed(before, wallpaper())
    }

    @Test
    fun tapOutsideOnlyClosesTheMenu() {
        show()
        openMenu()
        // the button under the dim: the tap closes the menu and sends nothing
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitForIdle()
        assertEquals("sent by the tap that closes the menu", 0, sent)
        compose.onNodeWithText(ENTRY).assertDoesNotExist()
    }

    @Test
    fun backClosesTheMenuNotTheChat() {
        show()
        openMenu()
        compose.runOnUiThread { back() }
        compose.waitForIdle()
        assertEquals("Back left the chat with the menu open", 0, left)
        compose.onNodeWithText(ENTRY).assertDoesNotExist()
    }

    /** Below Android 14 a finished swipe back with the menu open would leave the chat shifted: Back only closes the menu. */
    @Test
    fun noSwipeBackWhileOpen() {
        show()
        fun blocked() = swipeBack.exclusions.values.any { it.contains(500, 900) }
        assertEquals("before", false, blocked())
        openMenu()
        assertEquals("with the menu", true, blocked())
        compose.runOnUiThread { back() }
        compose.waitForIdle()
        assertEquals("after", false, blocked())
    }

    /** Passes with the popup too (57cbbb86b): the menu takes no focus, which is what would hide the keyboard. */
    @Test
    fun leavesTheKeyboardAlone() {
        show()
        compose.onNode(hasSetTextAction()).performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        openMenu()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        val focusable =
            WindowInspector.getGlobalWindowViews().count {
                (it.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0
            }
        assertEquals("windows that can take the focus", 1, focusable)
    }

    private companion object {
        const val ENTRY = "Schedule message"
        const val DENSITY = 3f
        const val STATUS_BAR = 72 // 24 dp
        const val KEYBOARD = 900 // 300 dp

        /**
         * Telegram's send popup: 2 dp above the button (ChatActivityEnterView.onSendLongClick) plus the 8 dp of shadow
         * around its background.
         */
        const val GAP = 10f

        /** The message menu's scrim ([MessageMenu]). */
        const val DIM = 0.4f
    }
}
