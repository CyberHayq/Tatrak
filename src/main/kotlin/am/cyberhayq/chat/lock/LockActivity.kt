package am.cyberhayq.chat.lock

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import eu.siacs.conversations.R
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lies over the locked screens and is closed by [AppLock]. Not a BaseActivity: it needs no service and no storage, and
 * works in every state of both.
 */
class LockActivity : AppCompatActivity() {
    /** Each time it is left the entry starts anew: a code sent before that may have found it locked again. */
    private var visit by mutableIntStateOf(0)

    /** Whether the button that brings the prompt back is there. */
    private var finger by mutableStateOf(false)
    /** Why there is no fingerprint now, or what the phone said about it. */
    private var note by mutableStateOf<String?>(null)
    /** It opens by itself once a visit; another theme or a rotation is the same visit. */
    private var prompted = false
    private var asking: Job? = null
    private var prompt: CancellationSignal? = null
    /** Whether the prompt has the screen; the keys make room for it until it goes. */
    private var asks by mutableStateOf(false)
    private var question: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prompted = savedInstanceState?.getBoolean(PROMPTED) == true
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, R.anim.tatrak_lock_exit)
        // back leaves Tatrak, the locked screens below stay
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContent {
            TatrakTheme {
                key(visit) {
                    LockScreen(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
                        note = note,
                        asking = asks,
                        onFinger = if (finger) ::askFinger else null,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val usable = AppLock.fingerprint != "off" && FingerprintKey.usable(this)
        finger = usable && AppLock.fingerprint == "on"
        note = if (usable) changed() else null
    }

    override fun onResume() {
        super.onResume()
        if (finger && !prompted && !isFinishing) askFinger()
        prompted = true
    }

    override fun onStop() {
        super.onStop()
        visit++
        asking?.cancel()
        prompt?.cancel()
        prompt = null
        prompted = isChangingConfigurations && prompted && !asks // an open prompt comes back
        asks = false
        question?.let { // no answer: it is asked again after the next code
            it.dismiss()
            answered()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(PROMPTED, isChangingConfigurations && prompted) // after onStop since Android 9, which has the first prompt
    }

    private fun changed() =
        if (AppLock.fingerprint != "question") null
        else text(R.string.tatrak_lock_fingerprints_changed, R.string.tatrak_lock_fingerprints_or_faces_changed)

    private fun text(@StringRes fingerprint: Int, @StringRes orFace: Int) = getString(FingerprintKey.text(this, fingerprint, orFace))

    private fun askFinger() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        asking?.cancel()
        asking = lifecycleScope.launch {
            val cipher = withContext(Dispatchers.IO) { AppLock.fingerprintCipher() }
            finger = cipher != null
            note = changed()
            if (cipher != null && !isFinishing) showPrompt(cipher) // the PIN may have been faster
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun showPrompt(cipher: Cipher) {
        prompt?.cancel()
        val signal = CancellationSignal().also { prompt = it }
        val code = if (AppLock.kind == "own") R.string.tatrak_lock_use_own else R.string.tatrak_lock_use_pin
        val builder = BiometricPrompt.Builder(this).setTitle(getString(R.string.tatrak_lock_unlock))
            .setNegativeButton(getString(code), mainExecutor) { _, _ -> if (!signal.isCanceled) asks = false }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (signal.isCanceled) return // sent before Android heard of it
                lifecycleScope.launch {
                    val counts = withContext(Dispatchers.IO) { AppLock.fingerprintCounts(cipher) }
                    if (signal.isCanceled) return@launch
                    if (counts) AppLock.openedByFinger() else asks = false
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                if (signal.isCanceled) return
                asks = false
                val chosen = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                if (!chosen) note = errString?.toString()
            }
        }
        builder.build().authenticate(BiometricPrompt.CryptoObject(cipher), signal, mainExecutor, callback)
        asks = true
    }

    /** False: not now. After it [AppLock.closeLocks] is called again, whatever the answer. */
    fun askAboutFingerprints(): Boolean {
        if (isFinishing || !FingerprintKey.usable(this)) return false
        if (question != null) return true
        question = MaterialAlertDialogBuilder(this)
            .setMessage(text(R.string.tatrak_lock_fingerprints_question, R.string.tatrak_lock_fingerprints_or_faces_question))
            .setPositiveButton(R.string.tatrak_lock_fingerprints_yes) { _, _ -> accept() }
            .setNegativeButton(R.string.tatrak_lock_fingerprints_no) { _, _ -> refuse() }
            .setOnCancelListener { answered() }
            .show()
        return true
    }

    private fun accept() {
        lifecycleScope.launch {
            if (!withContext(Dispatchers.IO + NonCancellable) { AppLock.turnFingerprintOn() }) {
                Toast.makeText(this@LockActivity, R.string.tatrak_lock_fingerprint_failed, Toast.LENGTH_LONG).show()
            }
            answered()
        }
    }

    private fun refuse() {
        lifecycleScope.launch(Dispatchers.IO + NonCancellable) { AppLock.turnFingerprintOff() } // the answer counts also when Tatrak is left at once
        question = MaterialAlertDialogBuilder(this)
            .setMessage(text(R.string.tatrak_lock_fingerprints_advice, R.string.tatrak_lock_fingerprints_or_faces_advice))
            .setPositiveButton(R.string.ok, null)
            .setOnDismissListener { answered() }
            .show()
    }

    private fun answered() {
        question = null
        AppLock.closeLocks()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, R.anim.tatrak_lock_exit)
    }

    private companion object {
        const val PROMPTED = "prompted"
    }
}
