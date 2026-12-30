package am.cyberhayq.chat.lock

import am.cyberhayq.chat.storage.JvmDurable
import android.content.DialogInterface
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.fragment.settings.LockSettingsFragment
import eu.siacs.conversations.ui.util.SettingsUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** The settings page of the lock: every way through it, on a real lock file. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "w411dp-h891dp", shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class LockSettingsTest {

    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private lateinit var screen: ActivityController<SettingsActivity>

    @Before fun start() {
        JvmDurable.install()
        SettingsUtils.applyThemeSettings(app)
        AppLock.start(app)
        openPage()
    }

    @After fun stop() {
        screen.close()
        AppLock.turnOff()
        JvmDurable.uninstall()
    }

    private fun openPage() {
        screen = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        screen.get().supportFragmentManager.beginTransaction().replace(R.id.fragment_container, LockSettingsFragment()).commitNow()
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        if (aScreenIsOpen()) compose.waitForIdle()
    }

    private fun type(code: String) = code.forEach { compose.onNode(hasText("$it") and hasClickAction()).performClick() }

    /** Codes are hashed on another thread. */
    private fun waitForText(id: Int) {
        val end = System.nanoTime() + 15_000_000_000
        while (compose.onAllNodes(hasText(app.getString(id))).fetchSemanticsNodes().isEmpty()) {
            check(System.nanoTime() < end) { "not shown: ${app.getString(id)}" }
            Thread.sleep(10)
            idle()
        }
    }

    private fun tap(id: Int) = compose.onNodeWithText(app.getString(id)).performClick()

    private fun set(code: String) {
        tap(R.string.tatrak_lock_digits6)
        type(code)
        waitForText(R.string.tatrak_lock_repeat)
        type(code)
        waitForText(R.string.tatrak_lock_turn_off)
    }

    @Test fun setsAPinAfterItWasRepeatedRight() {
        tap(R.string.tatrak_lock_digits6)
        type("482615")
        waitForText(R.string.tatrak_lock_repeat)
        type("482616")
        waitForText(R.string.tatrak_lock_mismatch)
        assertNull("saved without a match", AppLock.kind)
        type("482615")
        waitForText(R.string.tatrak_lock_repeat)
        type("482615")
        waitForText(R.string.tatrak_lock_turn_off)
        assertEquals("digits6", AppLock.kind)
        assertEquals(Attempt.RIGHT, AppLock.tryCode("482615"))
    }

    @Test fun aShortOwnCodeIsRefusedBeforeTheRepeat() {
        tap(R.string.tatrak_lock_own)
        compose.onNode(hasSetTextAction()).performTextInput("abc12")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitForText(R.string.tatrak_lock_own_summary)
        assertNull(AppLock.kind)
        compose.onNode(hasSetTextAction()).performTextInput("horse7battery")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitForText(R.string.tatrak_lock_repeat)
    }

    /** The keyboard follows the focus; Robolectric does not show it. */
    private fun assertFieldHasTheFocus(where: String) {
        idle()
        assertTrue("$where: no view has the focus", screen.get().window.decorView.findFocus() != null)
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test fun theFieldOfAnOwnCodeHasTheFocus() {
        tap(R.string.tatrak_lock_own)
        assertFieldHasTheFocus("a new code")
        for (step in listOf(R.string.tatrak_lock_repeat, R.string.tatrak_lock_turn_off)) {
            compose.onNode(hasSetTextAction()).performTextInput("horse7battery")
            compose.onNode(hasSetTextAction()).performImeAction()
            waitForText(step)
        }
        screen.close()
        openPage()
        assertFieldHasTheFocus("the current code")
    }

    @Test @Config(qualifiers = "+night") fun theRowsAreReadableInTheDarkTheme() {
        set("482615")
        for (id in listOf(R.string.tatrak_lock_change, R.string.tatrak_lock_turn_off)) {
            val image = compose.onNodeWithText(app.getString(id), useUnmergedTree = true).captureToImage().toPixelMap()
            val brightest = (0 until image.height).maxOf { y -> (0 until image.width).maxOf { x -> image[x, y].luminance() } }
            assertTrue("${app.getString(id)}: $brightest", brightest > .5f)
        }
    }

    @Test fun asksForTheCurrentPinBeforeItIsChangedOrTurnedOff() {
        set("482615")
        screen.close()
        openPage()
        compose.onNodeWithText(app.getString(R.string.tatrak_lock_turn_off)).assertDoesNotExist()
        type("482616")
        idle()
        compose.onNodeWithText(app.getString(R.string.tatrak_lock_turn_off)).assertDoesNotExist()
        waitForText(R.string.tatrak_lock_enter_pin)
        Thread.sleep(1500) // the wrong attempt is over
        idle()
        type("482615")
        waitForText(R.string.tatrak_lock_turn_off)
        tap(R.string.tatrak_lock_turn_off)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        waitForText(R.string.tatrak_lock_digits4)
        assertNull(AppLock.kind)
    }

    private fun comeBack() {
        screen.pause().stop()
        idle()
        screen.restart().resume()
        idle()
    }

    private fun assertAsksForThePin() {
        waitForText(R.string.tatrak_lock_enter_pin)
        compose.onNodeWithText(app.getString(R.string.tatrak_lock_turn_off)).assertDoesNotExist()
    }

    @Test fun asksForThePinAgainAfterTheAppWasLeft() {
        set("482615")
        comeBack()
        assertAsksForThePin()
        type("482615")
        waitForText(R.string.tatrak_lock_change)
        tap(R.string.tatrak_lock_change)
        comeBack()
        assertAsksForThePin()
        type("482615")
        waitForText(R.string.tatrak_lock_change)
        tap(R.string.tatrak_lock_change)
        tap(R.string.tatrak_lock_digits6)
        comeBack()
        assertAsksForThePin()
    }

    @Test fun aQuestionToTurnTheLockOffDoesNotStayOpenWhenTheAppIsLeft() {
        set("482615")
        tap(R.string.tatrak_lock_turn_off)
        val question = ShadowDialog.getLatestDialog()
        comeBack()
        assertFalse("still open", question.isShowing)
        assertAsksForThePin()
        assertEquals("digits6", AppLock.kind)
    }
}
