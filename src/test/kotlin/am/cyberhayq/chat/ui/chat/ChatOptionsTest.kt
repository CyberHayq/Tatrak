package am.cyberhayq.chat.ui.chat

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class ChatOptionsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun allDayAndNightTimePreferencesAreIndependent() {
        assertFalse(ContactLocalTime.always(context))
        assertTrue(ContactLocalTime.night(context))

        ContactLocalTime.set(context, ContactLocalTime.ALWAYS, true)
        assertTrue(ContactLocalTime.always(context))
        assertTrue(ContactLocalTime.night(context))

        ContactLocalTime.set(context, ContactLocalTime.NIGHT, false)
        assertTrue(ContactLocalTime.always(context))
        assertFalse(ContactLocalTime.night(context))
    }

    @Test
    @Config(sdk = [29, 35])
    fun selectedCameraReceivesTheOutputGrantAndMissingAppFallsBackToSystem() {
        val output = Uri.parse("content://tatrak.test/capture.jpg")
        assertNull(CameraApps.captureIntent(context, output).`package`)

        val packageName = "net.sourceforge.opencamera"
        val manager = shadowOf(context.packageManager)
        val query = Intent(MediaStore.ACTION_IMAGE_CAPTURE).setPackage(packageName)
        manager.installPackage(PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = ApplicationInfo().apply {
                this.packageName = packageName
                nonLocalizedLabel = "Open Camera"
                enabled = true
            }
        })
        val capture = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                name = "Capture"
                this.packageName = packageName
                applicationInfo = context.packageManager.getApplicationInfo(packageName, 0)
                exported = true
            }
        }
        manager.addResolveInfoForIntent(query, capture)
        manager.addResolveInfoForIntent(Intent(MediaStore.ACTION_IMAGE_CAPTURE), capture)
        val preference = ListPreference(context)
        CameraApps.configure(context, preference)
        val openCameraIndex = preference.findIndexOfValue(packageName)
        assertTrue(openCameraIndex > 0)
        assertEquals("Open Camera", preference.entries[openCameraIndex].toString())
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(CameraApps.KEY, packageName).apply()

        val intent = CameraApps.captureIntent(context, output)
        assertEquals(packageName, intent.`package`)
        @Suppress("DEPRECATION")
        assertEquals(output, intent.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT))
        assertEquals(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)

        manager.removeResolveInfosForIntent(query, packageName)
        assertNull(CameraApps.captureIntent(context, output).`package`)
    }
}
