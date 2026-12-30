package am.cyberhayq.chat.lock

import am.cyberhayq.chat.storage.JvmDurable
import android.Manifest
import android.app.Activity
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.fragment.settings.LockSettingsFragment
import eu.siacs.conversations.ui.util.SettingsUtils
import java.io.File
import java.security.AlgorithmParameters
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.time.Duration
import java.util.Collections
import java.util.Date
import java.util.concurrent.Executor
import javax.crypto.CipherSpi
import javax.crypto.IllegalBlockSizeException
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock

/**
 * The fingerprint on the real lock screen and settings page. Only the phone is played: its sensor and prompt, and a
 * Keystore whose key works once for each touch and becomes invalid when a finger is added.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "w411dp-h891dp",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, FingerprintTest.Prompt::class, FingerprintTest.Sensor::class],
)
class FingerprintTest {

    // --- the phone

    /** Each prompt Tatrak has shown, with what Android would do to it. */
    @Implements(value = BiometricPrompt::class, minSdk = 28)
    class Prompt {
        class Shown(
            val prompt: BiometricPrompt, val crypto: BiometricPrompt.CryptoObject?, val cancel: CancellationSignal,
            private val executor: Executor, private val callback: BiometricPrompt.AuthenticationCallback,
        ) {
            /** A saved finger. [late]: Android had sent it before it heard of the cancelling. */
            fun touch(late: Boolean = false) {
                assertTrue("cancelled", late || !cancel.isCanceled)
                if (!late) authorize()
                val constructor = BiometricPrompt.AuthenticationResult::class.java.declaredConstructors.first()
                constructor.isAccessible = true
                val args = constructor.parameterTypes.map { type ->
                    when {
                        type == BiometricPrompt.CryptoObject::class.java -> crypto
                        type.isPrimitive -> 2 // a biometric; the user's id before Android 11
                        else -> null
                    }
                }
                executor.execute { callback.onAuthenticationSucceeded(constructor.newInstance(*args.toTypedArray()) as BiometricPrompt.AuthenticationResult) }
            }

            /** As the phone does for a finger: only the cipher of this very prompt may finish. */
            fun authorize() { Keys.touched = crypto!!.cipher!!.iv }

            /** "Use PIN" on the prompt. */
            fun usePin() {
                val button = org.robolectric.util.ReflectionHelpers.getField<Any>(prompt, "mNegativeButtonInfo")
                val listener = org.robolectric.util.ReflectionHelpers.getField<DialogInterface.OnClickListener>(button, "listener")
                executor.execute { listener.onClick(null, DialogInterface.BUTTON_NEGATIVE) }
            }

            fun wrongFinger() = executor.execute { callback.onAuthenticationFailed() }
            fun error(code: Int, text: String) = executor.execute { callback.onAuthenticationError(code, text) }
        }

        @RealObject lateinit var prompt: BiometricPrompt

        @Implementation
        fun authenticate(crypto: BiometricPrompt.CryptoObject, cancel: CancellationSignal, executor: Executor, callback: BiometricPrompt.AuthenticationCallback) {
            shown += Shown(prompt, crypto, cancel, executor, callback)
        }

        @Implementation
        fun authenticate(cancel: CancellationSignal, executor: Executor, callback: BiometricPrompt.AuthenticationCallback) {
            shown += Shown(prompt, null, cancel, executor, callback)
        }

        companion object { val shown = ArrayList<Shown>() }
    }

    @Implements(value = BiometricManager::class, minSdk = 29)
    class Sensor {
        @Implementation(minSdk = 29) fun canAuthenticate() = answer
        @Implementation(minSdk = 30) fun canAuthenticate(kinds: Int): Int {
            assertEquals("only strong ones", BiometricManager.Authenticators.BIOMETRIC_STRONG, kinds)
            return answer
        }

        companion object { var answer = BiometricManager.BIOMETRIC_SUCCESS }
    }

    private class PhoneKey : SecretKey {
        var invalid = false
        override fun getAlgorithm() = "AES"
        override fun getFormat(): String? = null
        override fun getEncoded(): ByteArray? = null
    }

    private object Keys {
        val saved = HashMap<String, PhoneKey>()
        val asked = ArrayList<KeyGenParameterSpec>()
        /** The IV of the one cipher that may finish. */
        var touched: ByteArray? = null
        val ciphers = java.util.concurrent.atomic.AtomicInteger()
        /** Ciphers asked to finish, allowed or not. */
        val finished = java.util.concurrent.atomic.AtomicInteger()
        var fails = false
        /** A slow Keystore answers when it opens. */
        @Volatile var gate: java.util.concurrent.CountDownLatch? = null

        fun reset() { saved.clear(); asked.clear(); touched = null; finished.set(0); fails = false; gate?.countDown(); gate = null }
        fun invalidate() = saved.values.forEach { it.invalid = true }
    }

    private class PhoneKeyStore : KeyStoreSpi() {
        private fun working() { if (Keys.fails) throw java.security.UnrecoverableKeyException("the test's broken Keystore") }
        override fun engineGetKey(alias: String, password: CharArray?): Key? { Keys.gate?.await(); working(); return Keys.saved[alias] }
        override fun engineGetEntry(alias: String, parameter: KeyStore.ProtectionParameter?): KeyStore.Entry? {
            working()
            return Keys.saved[alias]?.let { KeyStore.SecretKeyEntry(it) }
        }
        override fun engineDeleteEntry(alias: String) { Keys.saved.remove(alias) }
        override fun engineContainsAlias(alias: String) = alias in Keys.saved
        override fun engineIsKeyEntry(alias: String) = alias in Keys.saved
        override fun engineAliases() = Collections.enumeration(Keys.saved.keys)
        override fun engineSize() = Keys.saved.size
        override fun engineLoad(stream: java.io.InputStream?, password: CharArray?) = Unit
        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String): Certificate? = null
        override fun engineGetCreationDate(alias: String) = Date(0)
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) = throw UnsupportedOperationException()
        override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) = throw UnsupportedOperationException()
        override fun engineSetCertificateEntry(alias: String, certificate: Certificate) = throw UnsupportedOperationException()
        override fun engineIsCertificateEntry(alias: String) = false
        override fun engineGetCertificateAlias(certificate: Certificate): String? = null
        override fun engineStore(stream: java.io.OutputStream, password: CharArray?) = Unit
    }

    private class PhoneKeyGenerator : KeyGeneratorSpi() {
        private lateinit var spec: KeyGenParameterSpec
        override fun engineInit(random: SecureRandom?) = throw UnsupportedOperationException()
        override fun engineInit(size: Int, random: SecureRandom?) = throw UnsupportedOperationException()
        override fun engineInit(params: AlgorithmParameterSpec, random: SecureRandom?) { spec = params as KeyGenParameterSpec }
        override fun engineGenerateKey(): SecretKey {
            if (Keys.fails) throw java.security.ProviderException("the test's broken Keystore")
            Keys.asked += spec
            return PhoneKey().also { Keys.saved[spec.keystoreAlias] = it }
        }
    }

    private class PhoneCipher : CipherSpi() {
        private val iv = java.nio.ByteBuffer.allocate(12).putInt(Keys.ciphers.incrementAndGet()).array()
        override fun engineInit(mode: Int, key: Key, random: SecureRandom?) {
            if ((key as PhoneKey).invalid) throw KeyPermanentlyInvalidatedException()
        }
        override fun engineInit(mode: Int, key: Key, spec: AlgorithmParameterSpec?, random: SecureRandom?) = engineInit(mode, key, random)
        override fun engineInit(mode: Int, key: Key, params: AlgorithmParameters?, random: SecureRandom?) = engineInit(mode, key, random)
        /** As the real one: once for each touch. */
        override fun engineDoFinal(input: ByteArray?, offset: Int, length: Int): ByteArray {
            Keys.finished.incrementAndGet()
            if (!iv.contentEquals(Keys.touched)) throw IllegalBlockSizeException("not authenticated")
            Keys.touched = null
            return ByteArray(length + 16)
        }
        override fun engineDoFinal(input: ByteArray?, offset: Int, length: Int, output: ByteArray, at: Int) = engineDoFinal(input, offset, length).size
        override fun engineUpdate(input: ByteArray, offset: Int, length: Int) = ByteArray(0)
        override fun engineUpdate(input: ByteArray, offset: Int, length: Int, output: ByteArray, at: Int) = 0
        override fun engineSetMode(mode: String) = Unit
        override fun engineSetPadding(padding: String) = Unit
        override fun engineGetBlockSize() = 16
        override fun engineGetOutputSize(length: Int) = length + 16
        override fun engineGetIV() = iv.clone()
        override fun engineGetParameters(): AlgorithmParameters? = null
    }

    private class Phone(name: String) : Provider(name, 1.0, "the test's Keystore") {
        fun service(type: String, algorithm: String, create: () -> Any) =
            putService(object : Service(this, type, algorithm, "am.cyberhayq.chat.lock.Phone", null, null) {
                override fun newInstance(parameter: Any?) = create()
                override fun supportsParameter(parameter: Any?) = parameter is PhoneKey
            })
    }

    // --- helpers

    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val controllers = ArrayList<ActivityController<out Activity>>()

    @Before fun start() {
        JvmDurable.install()
        SettingsUtils.applyThemeSettings(app)
        // two of them, as in Android: the ciphers come before every other provider, the rest after
        Security.insertProviderAt(Phone(CIPHERS).apply { service("Cipher", "AES/GCM/NoPadding") { PhoneCipher() } }, 1)
        Security.addProvider(Phone("AndroidKeyStore").apply {
            service("KeyStore", "AndroidKeyStore") { PhoneKeyStore() }
            service("KeyGenerator", "AES") { PhoneKeyGenerator() }
        })
        Sensor.answer = BiometricManager.BIOMETRIC_SUCCESS
        hardware(PackageManager.FEATURE_FINGERPRINT, true)
    }

    @After fun stop() {
        controllers.forEach { runCatching { it.close() } }
        idle()
        TestPin.remove(app)
        Security.removeProvider("AndroidKeyStore")
        Security.removeProvider(CIPHERS)
        Keys.reset()
        Prompt.shown.clear()
        JvmDurable.uninstall()
    }

    private fun hardware(feature: String, there: Boolean) = shadowOf(app.packageManager).setSystemFeature(feature, there)

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        if (aScreenIsOpen()) compose.waitForIdle()
    }

    /** For work on another thread; real time, because the clock of the test stands still. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000
        idle()
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("not in 15 s: $what")
            Thread.sleep(10)
            idle()
        }
    }

    /** What another thread might still do is done after this. */
    private fun settle() = repeat(20) { Thread.sleep(10); idle() }

    /** A planned text, by name, so that this compiles before it exists. */
    private fun text(name: String): String {
        val id = app.resources.getIdentifier("tatrak_lock_$name", "string", app.packageName)
        if (id == 0) throw AssertionError("not implemented: tatrak_lock_$name")
        return app.getString(id)
    }

    private fun there(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun button() = hasContentDescription(text("use_fingerprint")) and hasClickAction()

    private val file get() = File(app.noBackupFilesDir, "tatrak-app-lock")
    private fun saved() = JSONObject(file.readText().substringAfter("\n"))
    private fun fingerprint() = saved().getString("fingerprint")

    /** A PIN with the fingerprint turned on earlier, its key in the phone, and a new process: locked. */
    private fun locked(vararg fields: Pair<String, Any>) {
        Keys.saved[KEY] = PhoneKey()
        TestPin.locked(app, "fingerprint" to "on", *fields)
    }

    private fun openLock(): ActivityController<out Activity> =
        Robolectric.buildActivity(PlannedAppLock.lockActivity).also { controllers += it }.setup().also { idle() }

    private fun leave(screen: ActivityController<out Activity>) { screen.pause().stop(); idle() }

    /** The prompt that opens by itself with the lock screen. */
    private fun prompt(number: Int = 1): Prompt.Shown {
        waitFor("prompt number $number, shown: ${Prompt.shown.size}") { Prompt.shown.size >= number }
        settle()
        assertEquals("prompts", number, Prompt.shown.size)
        return Prompt.shown.last()
    }

    private fun assertNoPrompt() {
        settle()
        assertEquals("prompts", 0, Prompt.shown.size)
    }

    private fun assertOpens(lock: ActivityController<out Activity>) {
        waitFor("the lock closes") { lock.get().isFinishing }
        assertFalse(AppLock.locked())
    }

    private fun assertStaysLocked(lock: ActivityController<out Activity>) {
        settle()
        assertTrue("unlocked", AppLock.locked())
        assertFalse("closed", lock.get().isFinishing)
    }

    private fun type(code: String) = code.forEach { compose.onNode(hasText("$it") and hasClickAction()).performClick() }

    private fun dialog() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } as AlertDialog?
    private fun AlertDialog.message() = findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString()
    private fun AlertDialog.press(button: Int) { getButton(button).performClick(); idle() }

    /** The PIN after the phone's fingerprints have changed, up to the question. */
    private fun question(): Pair<ActivityController<out Activity>, AlertDialog> {
        val lock = openLock()
        waitFor("the reason") { there(hasText(text("fingerprints_changed"))) }
        type(TestPin.CODE)
        waitFor("the question") { dialog() != null }
        assertEquals(text("fingerprints_question"), dialog()!!.message())
        return lock to dialog()!!
    }

    private fun lockAgain() {
        controllers.forEach { runCatching { it.close() } }
        controllers.clear()
        idle()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        idle()
        assertTrue(AppLock.locked())
    }

    // --- unlocking

    @Test @Config(sdk = [28, 29, 30, 35]) fun aFingerOpensTatrak() {
        locked()
        val lock = openLock()
        val prompt = prompt()
        assertTrue(AppLock.locked())
        assertNotNull("bound to the key", prompt.crypto?.cipher)
        if (Build.VERSION.SDK_INT >= 30) assertStrongOnly(prompt.prompt)
        prompt.touch()
        assertOpens(lock)
    }

    @RequiresApi(30)
    private fun assertStrongOnly(prompt: BiometricPrompt) {
        assertEquals("no screen code of the phone, no weak face", BiometricManager.Authenticators.BIOMETRIC_STRONG, prompt.allowedAuthenticators)
        assertTrue("a tap after a face", prompt.isConfirmationRequired)
    }

    @Test fun eachTimeAFreshCipherAndTheSameKey() {
        locked()
        val key = Keys.saved[KEY]
        val lock = openLock()
        val first = prompt()
        first.touch()
        assertOpens(lock)
        lockAgain()
        val next = openLock()
        val second = prompt(2)
        assertNotSame(first.crypto!!.cipher, second.crypto!!.cipher)
        second.touch()
        assertOpens(next)
        assertEquals("a key was made without asking", key, Keys.saved[KEY])
    }

    /** The phone says yes but the key was not opened by a finger. */
    @Test fun aSuccessWithoutAFinishedCipherDoesNotCount() {
        locked()
        val lock = openLock()
        prompt().touch(late = true)
        waitFor("the cipher is asked") { Keys.finished.get() == 1 }
        assertStaysLocked(lock)
        type(TestPin.CODE)
        assertOpens(lock)
    }

    @Test fun leavingCancelsThePromptAndALateSuccessIsIgnored() {
        locked()
        val lock = openLock()
        val prompt = prompt()
        leave(lock)
        assertTrue("not cancelled", prompt.cancel.isCanceled)
        prompt.authorize()
        prompt.touch(late = true)
        assertStaysLocked(lock)
        assertEquals("the key was used after leaving", 0, Keys.finished.get())
        lock.restart().resume()
        prompt(2).touch()
        assertOpens(lock)
    }

    @Test fun aFingerOpensDuringAPauseAndClearsTheCounters() {
        val pause = JSONObject().put("tries", 7).put("mistakes", 7).put("pauseSeconds", 600).put("pauseStartMs", 1).put("bootCount", 1)
        locked("pin" to pause)
        android.provider.Settings.Global.putInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 1)
        val lock = openLock()
        waitFor("the pause") { AppLock.pinPauseShownMs > 0 }
        assertTrue("no button in the pause", there(button()))
        prompt().touch()
        assertOpens(lock)
        assertEquals(0, saved().getJSONObject("pin").getInt("tries"))
        assertEquals(0, saved().getJSONObject("pin").getInt("mistakes"))
        assertEquals(0, saved().getJSONObject("pin").getInt("pauseSeconds"))
    }

    // --- movement: Telegram, PasscodeView.showPin at 21f7d10, 320 ms

    private fun key(digit: Int) = hasText("$digit") and hasClickAction()
    private fun pauseText() = hasText(app.getString(R.string.tatrak_lock_pause, "|").substringBefore("|"), substring = true)

    /** 100 ms into a movement that [start] brings about; the clock of the screen stands before and after. */
    private fun midway(what: String, start: () -> Unit, begun: () -> Boolean) {
        compose.mainClock.autoAdvance = false
        start()
        waitFor(what, begun)
        settle()
        compose.mainClock.advanceTimeBy(100)
        idle()
    }

    private fun toTheEnd() {
        compose.mainClock.autoAdvance = true
        settle()
    }

    @Test fun theKeysFadeUnderThePromptAndTakeNoTouch() {
        locked()
        val gate = java.util.concurrent.CountDownLatch(1)
        Keys.gate = gate
        openLock()
        midway("the prompt", { gate.countDown() }) { Prompt.shown.size == 1 }
        assertTrue("gone at once", there(key(1)))
        compose.onNode(key(1)).performClick()
        toTheEnd()
        assertTrue("a fading key was typed", there(hasContentDescription("0/6")))
        assertFalse("still there", there(key(1)))
    }

    private fun keysReturnAfter(end: (Prompt.Shown) -> Unit) {
        locked()
        val lock = openLock()
        val prompt = prompt()
        assertFalse("did not go", there(key(1)))
        end(prompt)
        settle()
        type(TestPin.CODE)
        assertOpens(lock)
    }

    @Test @Config(sdk = [28, 35]) fun theKeysReturnAfterUsePin() = keysReturnAfter { it.usePin() }

    @Test fun theKeysReturnAfterCancelling() = keysReturnAfter { it.error(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "cancelled") }

    @Test fun theKeysReturnAfterAnError() = keysReturnAfter { it.error(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT, "Too many attempts") }

    /** The prompt stays open for another try, and the right finger would open Tatrak through the keys. */
    @Test fun theKeysStayAwayAfterAWrongFingerUntilThePromptGoes() = keysReturnAfter {
        it.wrongFinger()
        settle()
        assertFalse("back under the prompt", there(key(1)))
        it.usePin()
    }

    @Test fun theKeysAndThePauseChangePlacesGradually() {
        TestPin.locked(app, "pin" to JSONObject().put("tries", 4).put("mistakes", 4).put("pauseSeconds", 0).put("pauseStartMs", 0).put("bootCount", 1))
        openLock()
        type("48261")
        midway("the pause", { compose.onNode(key(6)).performClick(); compose.mainClock.advanceTimeByFrame() }) { AppLock.pinPauseShownMs > 0 }
        assertTrue("the keys went at once", there(key(1)))
        assertTrue("no pause", there(pauseText()))
        toTheEnd()
        assertFalse("keys in the pause", there(key(1)))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(31))
        compose.mainClock.advanceTimeBy(200)
        waitFor("the keys") { there(key(1)) && !there(pauseText()) }
    }

    @Test fun theButtonGivesWayToTheReasonAndTheKeysStayInPlace() {
        locked()
        Keys.invalidate()
        val gate = java.util.concurrent.CountDownLatch(1)
        Keys.gate = gate
        openLock()
        fun place() = compose.onNode(key(5)).fetchSemanticsNode().boundsInRoot
        val before = place()
        midway("the change", { gate.countDown() }) { fingerprint() == "question" }
        assertTrue("the button went at once", there(button()))
        assertTrue("no reason", there(hasText(text("fingerprints_changed"))))
        assertEquals(before, place())
        toTheEnd()
        assertFalse(there(button()))
        assertEquals(before, place())
    }

    private fun keyboard(lock: ActivityController<out Activity>, height: Int) {
        compose.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                lock.get().window.decorView,
                WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height)).build(),
            )
        }
        idle()
    }

    /** The phone hides the keyboard under its prompt and brings it back a moment after it. */
    @Test fun theFieldOfAnOwnCodeStaysInPlaceUnderThePrompt() {
        locked("kind" to "own")
        val lock = openLock()
        prompt().usePin()
        settle()
        fun place() = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val low = place()
        keyboard(lock, 300)
        settle()
        val over = place()
        assertTrue("the test's keyboard moves nothing: $low, $over", over.top < low.top)
        compose.onNode(button()).performClick()
        val second = prompt(2)
        keyboard(lock, 0)
        assertEquals("under the prompt", over, place())
        second.usePin()
        compose.mainClock.autoAdvance = false
        settle()
        assertEquals("the prompt is gone, the keyboard not back yet", over, place())
        keyboard(lock, 150)
        assertEquals("on its way", over, place())
        keyboard(lock, 300)
        compose.mainClock.advanceTimeBy(3000)
        idle()
        assertEquals("back", over, place())
        keyboard(lock, 0)
        compose.mainClock.advanceTimeBy(1000)
        idle()
        assertEquals("the user closes the keyboard", low, place())
    }

    /** As with a keyboard that is plugged in. */
    @Test fun theFieldOfAnOwnCodeWaitsForNoKeyboardThatStaysAway() {
        locked("kind" to "own")
        val lock = openLock()
        prompt().usePin()
        settle()
        fun place() = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val low = place()
        keyboard(lock, 300)
        settle()
        compose.onNode(button()).performClick()
        val second = prompt(2)
        keyboard(lock, 0)
        second.usePin()
        waitFor("the field goes down") { compose.mainClock.advanceTimeBy(200); place() == low }
    }

    /** In a low window the lock above the field takes part in its place. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-xxhdpi") fun theFieldOfAnOwnCodeMovesGraduallyInALowWindow() {
        locked("kind" to "own")
        val lock = openLock()
        prompt().usePin()
        settle()
        fun top() = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot.top
        val low = top()
        keyboard(lock, 300)
        settle()
        val over = top()
        assertTrue("the test's keyboard moves nothing: $low, $over", over < low)
        compose.mainClock.autoAdvance = false
        keyboard(lock, 0)
        compose.mainClock.advanceTimeBy(48)
        idle()
        assertTrue("jumped: $over, ${top()}, $low", top() < low - 30)
        compose.mainClock.advanceTimeBy(1000)
        idle()
        assertEquals("in the end", low, top())
    }

    /** The place of the lock grows from nothing; the lock itself is whole all the time. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-xxhdpi") fun theLockOverAnOwnCodeIsNotCutWhileItComes() {
        locked("kind" to "own")
        val lock = openLock()
        prompt().usePin()
        settle()
        /** Rows of the picture above the title. */
        fun height(): Int {
            val image = compose.onRoot().captureToImage().toPixelMap()
            val title = compose.onNode(hasText(app.getString(R.string.tatrak_lock_enter_own))).fetchSemanticsNode().boundsInRoot.top.toInt()
            val middle = image.width / 2 - 90..image.width / 2 + 90
            val rows = (0 until title).filter { y -> middle.any { x -> image[x, y] != image[5, y] } }
            return if (rows.isEmpty()) 0 else rows.last() - rows.first() + 1
        }
        val whole = height()
        assertTrue("the test does not see the lock: $whole", whole > 120)
        keyboard(lock, 300)
        settle()
        assertEquals("gone over the keyboard", 0, height())
        compose.mainClock.autoAdvance = false
        keyboard(lock, 0)
        val heights = List(12) {
            compose.mainClock.advanceTimeBy(16)
            idle()
            height()
        }
        val seen = heights.dropWhile { it == 0 } // it fades in from nothing
        assertTrue("seen too late: $heights", seen.size >= 9)
        assertTrue("cut, $whole when whole: $heights", seen.all { it in whole - 6..whole + 6 })
    }

    // --- when it does not work

    @Test fun noPromptOverTatrakAfterAFastPin() {
        locked()
        val gate = java.util.concurrent.CountDownLatch(1)
        Keys.gate = gate
        val lock = openLock()
        type(TestPin.CODE)
        assertOpens(lock)
        gate.countDown()
        settle()
        assertEquals("prompts", 0, Prompt.shown.size)
    }

    @Test fun theReasonIsThereDuringAPauseToo() {
        val pause = JSONObject().put("tries", 7).put("mistakes", 7).put("pauseSeconds", 600).put("pauseStartMs", 1).put("bootCount", 1)
        locked("pin" to pause)
        android.provider.Settings.Global.putInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 1)
        Keys.invalidate()
        openLock()
        waitFor("the pause") { AppLock.pinPauseShownMs > 0 }
        waitFor("the reason") { there(hasText(text("fingerprints_changed"))) }
    }

    @Test fun theButtonBringsACancelledPromptBack() {
        locked()
        val lock = openLock()
        prompt().error(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "cancelled by the user")
        settle()
        assertEquals("came back by itself", 1, Prompt.shown.size)
        assertFalse("a message for the user's own choice", there(hasText("cancelled by the user")))
        compose.onNode(button()).assertIsDisplayed().performClick()
        prompt(2).touch()
        assertOpens(lock)
    }

    /** Molly #110: with the sensor blocked its lock went away. */
    @Test fun aThemeChangeDoesNotBringADismissedPromptBack() {
        locked("fingerprint" to "on")
        val lock = openLock()
        prompt().usePin()
        idle()
        lock.recreate()
        settle()
        assertEquals("prompts", 1, Prompt.shown.size)
        assertTrue("the button", there(button()))
        leave(lock)
        lock.start().resume()
        prompt(2) // the next visit
    }

    @Test fun aThemeChangeKeepsAnOpenPrompt() {
        locked("fingerprint" to "on")
        val lock = openLock()
        prompt()
        lock.recreate()
        prompt(2).touch()
        assertOpens(lock)
    }

    @Test fun tooManyWrongFingersLeaveThePinAndTheSetting() {
        locked()
        val lock = openLock()
        val prompt = prompt()
        repeat(5) { prompt.wrongFinger() }
        Sensor.answer = BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE
        prompt.error(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT, "Too many attempts")
        waitFor("the phone's reason") { there(hasText("Too many attempts")) }
        assertStaysLocked(lock)
        PlannedAppLock.start(app)
        assertTrue("open after a restart", AppLock.locked())
        assertEquals("on", fingerprint())
        assertEquals("a wrong finger counts as a wrong PIN", 0, saved().getJSONObject("pin").getInt("tries"))
        assertNotNull("the key", Keys.saved[KEY])
    }

    @Test fun noFingerOrScreenLockOnThePhoneLeavesThePin() {
        locked()
        openLock()
        prompt()
        lockAgainAfterRestart()
        Sensor.answer = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
        val lock = openLock()
        settle()
        assertEquals("prompts", 1, Prompt.shown.size)
        assertFalse(there(button()))
        type(TestPin.CODE)
        assertOpens(lock)
    }

    private fun lockAgainAfterRestart() {
        controllers.forEach { runCatching { it.close() } }
        controllers.clear()
        idle()
        PlannedAppLock.start(app)
    }

    @Test fun aLostKeyTurnsTheFingerprintOffAndIsNotMadeAgain() {
        locked()
        Keys.saved.clear()
        val lock = openLock()
        waitFor("turned off") { fingerprint() == "off" }
        assertNoPrompt()
        assertFalse(there(button()))
        type(TestPin.CODE)
        assertOpens(lock)
        assertTrue("made silently", Keys.saved.isEmpty())
        assertNull("a question for something else", dialog())
    }

    @Test fun aBrokenKeystoreLeavesThePin() {
        locked()
        Keys.fails = true
        val lock = openLock()
        waitFor("turned off") { fingerprint() == "off" }
        assertNoPrompt()
        type(TestPin.CODE)
        assertOpens(lock)
    }

    // --- the phone's fingerprints have changed

    @Test fun changedFingerprintsAskForThePinAndSayWhy() {
        locked()
        Keys.invalidate()
        val lock = openLock()
        waitFor("the reason") { there(hasText(text("fingerprints_changed"))) }
        assertNoPrompt()
        assertFalse(there(button()))
        type("482616")
        waitFor("counted") { saved().getJSONObject("pin").getInt("mistakes") == 1 }
        settle()
        assertTrue("the reason goes only with the right PIN", there(hasText(text("fingerprints_changed"))))
        assertNull("asked before the right PIN", dialog())
        assertStaysLocked(lock)
        assertEquals("question", fingerprint())
    }

    @Test fun acceptingMakesANewKeyThatWorks() {
        locked()
        Keys.invalidate()
        val old = Keys.saved[KEY]
        val (lock, question) = question()
        assertFalse("closed before the answer", lock.get().isFinishing)
        question.press(DialogInterface.BUTTON_POSITIVE)
        assertOpens(lock)
        assertEquals("on", fingerprint())
        assertNotSame(old, Keys.saved[KEY])
        lockAgain()
        val next = openLock()
        prompt().touch()
        assertOpens(next)
    }

    @Test fun decliningTurnsItOffAndGivesTheAdvice() {
        locked()
        Keys.invalidate()
        val (lock, question) = question()
        question.press(DialogInterface.BUTTON_NEGATIVE)
        waitFor("turned off") { fingerprint() == "off" }
        assertTrue("the key stays", Keys.saved.isEmpty())
        waitFor("the advice") { dialog()?.message() == text("fingerprints_advice") }
        dialog()!!.press(DialogInterface.BUTTON_POSITIVE)
        assertOpens(lock)
        lockAgain()
        openLock()
        assertNoPrompt()
        assertFalse(there(hasText(text("fingerprints_changed"))))
    }

    @Test fun closingTheQuestionOpensTatrakAndItReturnsAfterARestart() {
        locked()
        Keys.invalidate()
        val (lock, question) = question()
        question.cancel()
        assertOpens(lock)
        assertEquals("question", fingerprint())
        lockAgainAfterRestart()
        question()
        assertEquals("prompts", 0, Prompt.shown.size)
    }

    /** Home while it asks: no window may leak, and Tatrak is open until the auto-lock time ends. */
    @Test fun leavingWhileItAsksIsNoAnswer() {
        locked()
        Keys.invalidate()
        val (lock, question) = question()
        leave(lock)
        assertFalse("still open", question.isShowing)
        assertTrue("the lock stays over an open Tatrak", lock.get().isFinishing)
        assertEquals("question", fingerprint())
    }

    // --- the settings

    private fun openSettings(): ActivityController<SettingsActivity> {
        val screen = Robolectric.buildActivity(SettingsActivity::class.java).also { controllers += it }.setup()
        screen.get().supportFragmentManager.beginTransaction().replace(R.id.fragment_container, LockSettingsFragment()).commitNow()
        idle()
        return screen
    }

    /** The page behind the current PIN. */
    private fun openMenu() {
        PlannedAppLock.start(app)
        TestPin.unlock()
        openSettings()
        type(TestPin.CODE)
        waitFor("the menu") { there(hasText(app.getString(R.string.tatrak_lock_change))) }
    }

    @Test fun theSettingsWarnBeforeItIsTurnedOn() {
        TestPin.locked(app)
        openMenu()
        compose.onNode(hasText(text("fingerprint"))).performClick()
        idle()
        assertEquals(text("fingerprint_warning"), dialog()!!.message())
        dialog()!!.cancel()
        settle()
        assertEquals("off", fingerprint())
        assertTrue("a key without a yes", Keys.saved.isEmpty())
        compose.onNode(hasText(text("fingerprint"))).performClick()
        idle()
        dialog()!!.press(DialogInterface.BUTTON_POSITIVE)
        waitFor("turned on") { fingerprint() == "on" }
        val key = Keys.asked.single()
        assertEquals(KEY, key.keystoreAlias)
        assertTrue("a finger for every use", key.isUserAuthenticationRequired)
        assertTrue("invalid with a new finger", key.isInvalidatedByBiometricEnrollment)
        assertTrue("no time after a touch", key.userAuthenticationValidityDurationSeconds <= 0)
        assertEquals("strong only", 2 /* KeyProperties.AUTH_BIOMETRIC_STRONG */, key.userAuthenticationType)
        lockAgain()
        val lock = openLock()
        prompt().touch()
        assertOpens(lock)
    }

    @Test fun turningItOffDeletesTheKey() {
        locked()
        openMenu()
        compose.onNode(hasText(text("fingerprint"))).performClick()
        waitFor("turned off") { fingerprint() == "off" }
        assertTrue(Keys.saved.isEmpty())
    }

    @Test fun turningItOnWithABrokenKeystoreSaysSo() {
        TestPin.locked(app)
        openMenu()
        Keys.fails = true
        compose.onNode(hasText(text("fingerprint"))).performClick()
        idle()
        dialog()!!.press(DialogInterface.BUTTON_POSITIVE)
        waitFor("said") { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == text("fingerprint_failed") }
        assertEquals("off", fingerprint())
    }

    @Test fun withNoFingerSavedTheSettingSaysWhatToDo() {
        TestPin.locked(app)
        Sensor.answer = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
        openMenu()
        compose.onNode(hasText(text("fingerprint"))).performClick()
        waitFor("said") { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == text("fingerprint_none") }
        assertNull(dialog())
        assertEquals("off", fingerprint())
    }

    /** The PIN protects the lock itself, so a finger is not enough for this page. */
    @Test fun theSettingsAskForThePinAndTakeNoFinger() {
        locked()
        val lock = openLock()
        prompt().touch()
        waitFor("open") { !AppLock.locked() }
        openSettings()
        lock.pause().stop().destroy() // as Android does; its button would be found below
        settle()
        assertTrue("asks for the PIN", there(hasText(app.getString(R.string.tatrak_lock_enter_pin))))
        assertFalse("the menu without the PIN", there(hasText(app.getString(R.string.tatrak_lock_change))))
        assertEquals("prompts", 1, Prompt.shown.size)
        assertFalse(there(button()))
        type(TestPin.CODE)
        waitFor("the menu") { there(hasText(app.getString(R.string.tatrak_lock_change))) }
    }

    @Test fun turningTheLockOffEndsTheFingerprintToo() {
        locked()
        assertTrue(PlannedAppLock.turnOff())
        waitFor("the key goes") { Keys.saved.isEmpty() }
        assertTrue(PlannedAppLock.setCode("digits6", TestPin.CODE))
        assertEquals("off", fingerprint())
    }

    @Test fun itIsCalledFingerprintOrFaceWithFaceHardware() {
        TestPin.locked(app)
        hardware(PackageManager.FEATURE_FACE, true)
        openMenu()
        assertTrue(there(hasText(text("fingerprint_or_face"))))
        assertFalse(there(hasText(text("fingerprint"))))
        compose.onNode(hasText(text("fingerprint_or_face"))).performClick()
        idle()
        assertEquals(text("fingerprint_or_face_warning"), dialog()!!.message())
    }

    @Test fun noSettingWithoutAStrongSensor() {
        TestPin.locked(app)
        openMenu()
        assertTrue(there(hasText(text("fingerprint"))))
        controllers.forEach { it.close() }
        controllers.clear()
        Sensor.answer = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
        openMenu()
        assertFalse(there(hasText(text("fingerprint"))))
    }

    @Test @Config(sdk = [26, 28]) fun android8HasThePinOnly() {
        TestPin.locked(app)
        openMenu()
        assertEquals(Build.VERSION.SDK_INT >= 28, there(hasText(text("fingerprint"))))
        lockAgainAfterRestart()
        TestPin.locked(app, "fingerprint" to "on") // a file no Android 8 writes
        val lock = openLock()
        type(TestPin.CODE)
        assertOpens(lock)
    }

    @Test fun thePermissionIsAskedFor() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!
        assertTrue(Manifest.permission.USE_BIOMETRIC in asked)
    }

    /** An own code has no keypad, so its button has another place. */
    @Test fun anOwnCodeHasTheButtonToo() {
        val file = PlannedLockFile(PlannedLockFile.folder(app), { android.os.SystemClock.elapsedRealtime() }, { 1 })
        locked()
        assertTrue(file.setCode("own", "horse7battery"))
        val json = saved().put("fingerprint", "on")
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(json.toString().toByteArray())
        this.file.writeText(hash.joinToString("") { "%02x".format(it) } + "\n" + json)
        PlannedAppLock.start(app)
        val lock = openLock()
        val prompt = prompt()
        assertTrue("the field went", there(androidx.compose.ui.test.hasSetTextAction()))
        prompt.error(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "cancelled")
        idle()
        compose.onNode(button()).assertIsDisplayed().performClick()
        prompt(2).touch()
        assertOpens(lock)
    }

    private companion object {
        const val KEY = "tatrak-app-lock"
        const val CIPHERS = "AndroidKeyStoreBCWorkaround"
    }
}
