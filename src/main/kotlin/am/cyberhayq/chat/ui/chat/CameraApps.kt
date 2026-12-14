package am.cyberhayq.chat.ui.chat

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import eu.siacs.conversations.R

object CameraApps {
    const val KEY = "tatrak_camera_app"
    private const val SYSTEM = ""

    @JvmStatic
    fun configure(context: Context, preference: ListPreference) {
        val manager = context.packageManager
        // Android 11+ filters the unscoped capture query to system cameras.
        val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.getInstalledApplications(0).filter { supportsCapture(manager, it.packageName) }
        } else {
            manager.queryIntentActivities(Intent(MediaStore.ACTION_IMAGE_CAPTURE), PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo?.takeIf { activity -> activity.exported }?.applicationInfo }
                .distinctBy { it.packageName }
        }
        val apps = candidates
            .map { app -> app.packageName to manager.getApplicationLabel(app).toString() }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })

        preference.entries = (listOf(context.getString(R.string.tatrak_camera_system)) + apps.map { it.second }).toTypedArray()
        preference.entryValues = (listOf(SYSTEM) + apps.map { it.first }).toTypedArray()
        preference.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance())
        if (preference.entry == null) preference.value = SYSTEM
    }

    @JvmStatic
    fun captureIntent(context: Context, output: Uri): Intent {
        val manager = context.packageManager
        val selected = PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, SYSTEM)
        val target = selected?.takeIf { it.isNotEmpty() && supportsCapture(manager, it) }
        return Intent(MediaStore.ACTION_IMAGE_CAPTURE).setPackage(target)
            .putExtra(MediaStore.EXTRA_OUTPUT, output)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun supportsCapture(manager: PackageManager, app: String): Boolean =
        manager.queryIntentActivities(Intent(MediaStore.ACTION_IMAGE_CAPTURE).setPackage(app), PackageManager.MATCH_DEFAULT_ONLY)
            .any { it.activityInfo?.exported == true }
}
