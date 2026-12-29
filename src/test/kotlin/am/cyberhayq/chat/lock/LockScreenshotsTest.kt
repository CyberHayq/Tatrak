package am.cyberhayq.chat.lock

import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.ui.verifyKeyScreen
import android.app.Activity
import android.os.SystemClock
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.ui.ReviewFlowsTest
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** The real lock screen on a real lock file. In every picture each key lies inside the window and has a label. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LockScreenshotsTest {

    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val durable = JvmDurable.install()
    private var lock: ActivityController<out Activity>? = null

    @After fun stop() {
        lock?.close()
        File(app.noBackupFilesDir, "tatrak-app-lock").delete()
        runCatching { PlannedAppLock.start(app) }
        ReflectionHelpers.setStaticField(DatabaseStorage::class.java, "state", DatabaseStorage.State.STARTING)
        JvmDurable.uninstall()
    }

    private fun show(kind: String, code: String, wrong: Int = 0) {
        ReflectionHelpers.setStaticField(DatabaseStorage::class.java, "state", DatabaseStorage.State.READY)
        assertTrue(PlannedLockFile(PlannedLockFile.folder(app), { SystemClock.elapsedRealtime() }, { 1 }).setCode(kind, code))
        PlannedAppLock.start(app)
        repeat(wrong) { assertEquals("WRONG", PlannedAppLock.tryCode(code.reversed())) }
        lock = Robolectric.buildActivity(PlannedAppLock.lockActivity).setup()
        compose.waitForIdle()
    }

    private fun capture(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    private fun assertInWindow(key: SemanticsNodeInteraction) {
        val window = compose.onNode(isRoot()).fetchSemanticsNode().size
        val node = key.fetchSemanticsNode()
        val at = node.positionInRoot
        assertTrue("$at ${node.size} in $window", at.x >= 0 && at.y >= 0 &&
            at.x + node.size.width <= window.width && at.y + node.size.height <= window.height)
    }

    private fun assertKeysInWindow() {
        val id = app.resources.getIdentifier("tatrak_lock_delete", "string", app.packageName)
        if (id == 0) throw AssertionError("not implemented: R.string.tatrak_lock_delete")
        for (name in ('0'..'9').map { it.toString() } + app.getString(id)) {
            assertInWindow(compose.onNode((hasText(name) or hasContentDescription(name)) and hasClickAction()))
        }
    }

    private fun keypad(name: String, kind: String = "digits6", code: String = "482615") {
        show(kind, code)
        capture(name)
        assertKeysInWindow()
    }

    private fun keyScreen(name: String) {
        keypad(name)
        compose.onRoot().verifyKeyScreen(name)
    }

    @Test fun sixDigits() = keyScreen("lock_digits6")

    @Test @Config(qualifiers = "+night") fun sixDigitsDark() = keyScreen("lock_digits6_dark")

    @Test fun fourDigits() = keypad("lock_digits4", "digits4", "4826")

    @Test @Config(qualifiers = "+night") fun fourDigitsDark() = keypad("lock_digits4_dark", "digits4", "4826")

    @Test fun ownCode() = ownCode("lock_own")

    @Test @Config(qualifiers = "+night") fun ownCodeDark() = ownCode("lock_own_dark")

    private fun ownCode(name: String) {
        show("own", "horse7battery")
        capture(name)
        assertInWindow(compose.onNode(hasSetTextAction()))
    }

    @Test fun pause() = pause("lock_pause")

    @Test @Config(qualifiers = "+night") fun pauseDark() = pause("lock_pause_dark")

    private fun pause(name: String) {
        show("digits6", "482615", wrong = 5)
        capture(name)
        assertNotEquals("no pause", "RIGHT", PlannedAppLock.tryCode("482615"))
    }

    @Test @Config(qualifiers = "+w320dp-h480dp") fun smallWindow() = keypad("lock_small")

    @Test fun largeFont() {
        RuntimeEnvironment.setFontScale(2f)
        keypad("lock_large_font")
    }

    @Test @Config(qualifiers = "+w320dp-h480dp") fun ownCodeInASmallWindow() = ownCode("lock_own_small")
}
