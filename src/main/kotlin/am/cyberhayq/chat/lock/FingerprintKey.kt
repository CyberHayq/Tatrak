package am.cyberhayq.chat.lock

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import eu.siacs.conversations.Config
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator

/**
 * The Keystore key of the fingerprint unlock: a strong biometric opens it for one use, and Android makes it invalid when
 * a finger or a face is added. It protects no data; a cipher of it that finishes proves the touch. The calls to the
 * Keystore take their time and may throw anything: off the main thread.
 */
internal object FingerprintKey {
    private const val ALIAS = "tatrak-app-lock"

    /** What the phone says about its strong biometrics, one of the codes of BiometricManager. */
    fun sensor(context: Context): Int = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> manager(context)?.canAuthenticate(BIOMETRIC_STRONG)
        Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> @Suppress("DEPRECATION") manager(context)?.canAuthenticate()
        // Android 9 tells only as the key is made whether a finger is saved
        Build.VERSION.SDK_INT == Build.VERSION_CODES.P && context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ->
            BiometricManager.BIOMETRIC_SUCCESS
        else -> null
    } ?: BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE

    private fun manager(context: Context) = context.getSystemService(BiometricManager::class.java)

    /** Whether it makes sense to ask for a finger; the prompt itself tells of a sensor that is busy or blocked. */
    fun usable(context: Context) =
        sensor(context).let { it != BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE && it != BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED }

    /** The text for this phone: Android does not tell which of the two is saved. */
    fun text(context: Context, fingerprint: Int, orFace: Int) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && context.packageManager.hasSystemFeature(PackageManager.FEATURE_FACE)) orFace else fingerprint

    /** Replaces an older one. Throws also when no finger is saved in the phone. */
    fun make() {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec.build())
            generateKey()
        }
    }

    fun delete(): Boolean = try {
        keyStore().deleteEntry(ALIAS)
        true
    } catch (e: Exception) {
        Log.w(Config.LOGTAG, "fingerprint key not deleted", e)
        false
    }

    /** For one touch; null when there is no key. */
    fun cipher(): Cipher? {
        val key = keyStore().getKey(ALIAS, null) ?: return null
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
}
