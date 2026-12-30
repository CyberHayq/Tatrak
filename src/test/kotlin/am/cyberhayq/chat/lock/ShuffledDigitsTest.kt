package am.cyberhayq.chat.lock

import am.cyberhayq.chat.storage.JvmDurable
import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.fragment.settings.LockSettingsFragment
import eu.siacs.conversations.ui.util.SettingsUtils
import java.io.File
import java.time.Duration
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowToast

/** The digits of the PIN keypad in random places: the switch, and the keypad on a real lock file. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class ShuffledDigitsTest {

    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private lateinit var durable: JvmDurable
    private val controllers = ArrayList<ActivityController<out Activity>>()

    @Before fun start() {
        durable = JvmDurable.install()
        SettingsUtils.applyThemeSettings(app)
    }

    @After fun stop() {
        controllers.forEach { runCatching { it.close() } }
        idle()
        TestPin.remove(app)
        JvmDurable.uninstall()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        if (aScreenIsOpen()) compose.waitForIdle()
    }

    /** Codes are hashed on another thread. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000
        idle()
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("not in 15 s: $what")
            Thread.sleep(10)
            idle()
        }
    }

    private fun there(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun there(id: Int) = there(hasText(app.getString(id)))

    /** By name, so that this compiles before it exists. */
    private val title: String
        get() = app.resources.getIdentifier("tatrak_lock_shuffle", "string", app.packageName)
            .also { if (it == 0) throw AssertionError("not implemented: tatrak_lock_shuffle") }.let(app::getString)

    private fun switch() = compose.onNode(hasText(title) and isToggleable())
    private fun saved() = JSONObject(File(app.noBackupFilesDir, "tatrak-app-lock").readText().substringAfter("\n"))

    private fun key(name: String) = hasClickAction() and (hasText(name) or hasContentDescription(name))
    private fun type(code: String) = code.forEach { compose.onNode(key("$it")).performClick() }
    private fun place(name: String): Rect = compose.onNode(key(name)).fetchSemanticsNode().boundsInRoot
    private val delete get() = app.getString(R.string.tatrak_lock_delete)

    /** The digits as one reads them, row by row; a missing or doubled one fails in [place]. */
    private fun order(): String = ('0'..'9').map { "$it" to place("$it") }
        .sortedWith(compareBy({ it.second.top }, { it.second.left })).joinToString("") { it.first }

    private fun openLock(): ActivityController<out Activity> =
        Robolectric.buildActivity(PlannedAppLock.lockActivity).also { controllers += it }.setup().also { idle() }

    private fun leaveAndReturn(lock: ActivityController<out Activity>) {
        lock.pause().stop()
        idle()
        lock.restart().resume()
        idle()
    }

    private fun assertOpens(lock: ActivityController<out Activity>) {
        waitFor("the lock closes") { lock.get().isFinishing }
        assertFalse(AppLock.locked())
    }

    // --- the keypad

    /** Every lock file written before the switch existed is one without the field. */
    @Test fun aLockFileFromBeforeOpensWithTheUsualKeypad() {
        TestPin.locked(app, FIELD to null)
        assertFalse("not a file of the earlier version", saved().has(FIELD))
        val lock = openLock()
        assertEquals(USUAL, order())
        type(TestPin.CODE)
        assertOpens(lock)
    }

    @Test fun theDigitsMoveAndEachKeyTypesWhatItShows() {
        TestPin.locked(app)
        val usual = openLock()
        val slots = ('0'..'9').map { place("$it") }.toSet()
        val deletes = place(delete)
        usual.close()
        controllers.clear()
        TestPin.locked(app, FIELD to true)
        val lock = openLock()
        assertNotEquals(USUAL, order())
        assertEquals("the same ten places", slots, ('0'..'9').map { place("$it") }.toSet())
        assertEquals("delete stays", deletes, place(delete))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/lock_shuffled.png")
        type(TestPin.CODE)
        assertOpens(lock)
    }

    @Test fun theOrderStaysAfterAWrongPinAndAPause() {
        val tries = JSONObject().put("tries", 3).put("mistakes", 3).put("pauseSeconds", 0).put("pauseStartMs", 0).put("bootCount", 0)
        TestPin.locked(app, FIELD to true, "pin" to tries)
        openLock()
        val order = order()
        assertNotEquals(USUAL, order)
        type("48")
        assertEquals("while typing", order, order())
        type("0000")
        waitFor("the wrong PIN counted") { saved().getJSONObject("pin").getInt("mistakes") == 4 }
        waitFor("the entry is empty again") { there(hasContentDescription("0/6")) }
        assertEquals("after a wrong PIN", order, order())
        type("000000")
        waitFor("the pause") { !there(key("1")) }
        ShadowSystemClock.advanceBy(Duration.ofSeconds(31))
        waitFor("the keys") { compose.mainClock.advanceTimeBy(200); there(key("1")) }
        compose.mainClock.advanceTimeBy(1000)
        idle()
        assertEquals("after the pause", order, order())
    }

    /** The keys go while the phone asks for a finger. */
    @Test fun theOrderStaysAfterThePromptOfThePhone() {
        TestPin.locked(app, FIELD to true)
        var asking by mutableStateOf(false)
        val lock = openLock()
        (lock.get() as ComponentActivity).setContent { LockScreen(asking = asking) }
        idle()
        val order = order()
        assertNotEquals(USUAL, order)
        asking = true
        waitFor("the keys go") { compose.mainClock.advanceTimeBy(200); !there(key("1")) }
        asking = false
        waitFor("the keys return") { compose.mainClock.advanceTimeBy(200); there(key("1")) }
        compose.mainClock.advanceTimeBy(1000)
        idle()
        assertEquals(order, order())
    }

    @Test fun eachAppearanceHasItsOwnOrder() {
        TestPin.locked(app, FIELD to true)
        val lock = openLock()
        val orders = arrayListOf(order())
        repeat(3) { leaveAndReturn(lock); orders += order() }
        lock.close()
        controllers.clear()
        PlannedAppLock.start(app)
        openLock()
        orders += order()
        assertEquals("$orders", 5, orders.toSet().size)
    }

    /** The letters belong to the usual places of the digits. */
    @Test fun theLettersUnderTheDigitsGo() {
        fun inkUnderTheDigit(digit: String): Int {
            val image = compose.onNode(key(digit)).captureToImage().toPixelMap()
            val dp = image.height / 60f
            val band = (image.height / 2 + 10 * dp).toInt()..(image.height / 2 + 18 * dp).toInt()
            val background = image[image.width / 2, (image.height / 2 + 22 * dp).toInt()]
            return band.sumOf { y -> ((image.width / 2 - 12 * dp).toInt()..(image.width / 2 + 12 * dp).toInt()).count { x -> image[x, y] != background } }
        }
        TestPin.locked(app)
        val usual = openLock()
        for (digit in listOf("2", "7", "9")) assertTrue("the test does not see the letters of $digit", inkUnderTheDigit(digit) > 0)
        usual.close()
        controllers.clear()
        TestPin.locked(app, FIELD to true)
        openLock()
        for (digit in '0'..'9') {
            assertEquals("under $digit", 0, inkUnderTheDigit("$digit"))
            val node = compose.onNode(key("$digit")).fetchSemanticsNode()
            assertEquals("TalkBack reads", listOf("$digit"), node.config[androidx.compose.ui.semantics.SemanticsProperties.Text].map { it.text })
        }
    }

    // --- the settings

    private fun openSettings(): ActivityController<SettingsActivity> {
        val screen = Robolectric.buildActivity(SettingsActivity::class.java).also { controllers += it }.setup()
        screen.get().supportFragmentManager.beginTransaction().replace(R.id.fragment_container, LockSettingsFragment()).commitNow()
        idle()
        return screen
    }

    /** The page behind the current PIN. */
    private fun openMenu(code: String = TestPin.CODE): ActivityController<SettingsActivity> {
        assertEquals("RIGHT", PlannedAppLock.tryCode(code))
        val screen = openSettings()
        type(code)
        waitFor("the menu") { there(R.string.tatrak_lock_change) }
        return screen
    }

    private fun tap(id: Int) = compose.onNode(hasText(app.getString(id))).performClick()

    /** Off at first, saved, and still there after a restart and with another PIN. */
    @Test fun theSwitchIsKept() {
        TestPin.locked(app)
        val screen = openMenu()
        switch().assertIsOff().performClick()
        waitFor("saved") { saved().optBoolean(FIELD) }
        switch().assertIsOn()
        tap(R.string.tatrak_lock_change)
        tap(R.string.tatrak_lock_digits6)
        assertEquals("a new PIN is chosen on the usual keypad", USUAL, order())
        type(OTHER)
        waitFor("repeat") { there(R.string.tatrak_lock_repeat) }
        assertEquals("and repeated on it", USUAL, order())
        type(OTHER)
        waitFor("the menu") { there(R.string.tatrak_lock_turn_off) }
        switch().assertIsOn()
        screen.close()
        controllers.clear()
        PlannedAppLock.start(app)
        val lock = openLock()
        assertNotEquals(USUAL, order())
        type(OTHER)
        assertOpens(lock)
        lock.close()
        controllers.clear()
        openMenu(OTHER)
        switch().assertIsOn().performClick()
        waitFor("saved") { !saved().getBoolean(FIELD) }
        switch().assertIsOff()
    }

    @Test fun aSwitchThatCouldNotBeSavedShowsWhatHolds() {
        TestPin.locked(app)
        openMenu()
        durable.stopBefore = "sync"
        switch().performClick()
        waitFor("said") { ShadowToast.getTextOfLatestToast() == app.getString(R.string.tatrak_lock_not_saved) }
        switch().assertIsOff()
        durable.stopBefore = null
        switch().performClick()
        waitFor("saved") { saved().optBoolean(FIELD) }
        switch().assertIsOn()
        durable.stopBefore = "sync"
        ShadowToast.reset()
        switch().performClick()
        waitFor("said again") { ShadowToast.getTextOfLatestToast() == app.getString(R.string.tatrak_lock_not_saved) }
        switch().assertIsOn()
    }

    /** It is typed on the phone's own keyboard. */
    @Test fun anOwnCodeHasNoSwitchAndItsUsualField() {
        val file = PlannedLockFile(PlannedLockFile.folder(app), { SystemClock.elapsedRealtime() }, { 1 })
        assertTrue(file.setCode("own", OWN))
        PlannedAppLock.start(app)
        assertEquals("RIGHT", PlannedAppLock.tryCode(OWN))
        openSettings()
        compose.onNode(hasSetTextAction()).performTextInput(OWN)
        compose.onNode(hasSetTextAction()).performImeAction()
        waitFor("the menu") { there(R.string.tatrak_lock_change) }
        assertFalse("a switch for an own code", there(hasText(title)))
        assertFalse("a menu left open in another window saves it", AppLock.setShuffleDigits(true))
        assertFalse(saved().optBoolean(FIELD))
    }

    private companion object {
        const val FIELD = "shuffleDigits"
        const val USUAL = "1234567890"
        const val OTHER = "159370"
        const val OWN = "horse7battery"
    }
}
