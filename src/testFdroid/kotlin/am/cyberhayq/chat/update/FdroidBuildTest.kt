package am.cyberhayq.chat.update

import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.fragment.settings.SettingsHomeFragment
import eu.siacs.conversations.ui.fragment.settings.settingsSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** F-Droid updates the app itself: its build has no way to check for, download or install a release. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class FdroidBuildTest {

    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val packageInfo =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS)

    @Test
    fun cannotInstallPackages() = assertFalse(Manifest.permission.REQUEST_INSTALL_PACKAGES in packageInfo.requestedPermissions!!)

    /** The permissions the 'free' manifest adds are not lost with the install permission. */
    @Test
    fun keepsContactsAndMedia() {
        val permissions = packageInfo.requestedPermissions!!.toList()
        assertTrue(permissions.containsAll(listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)))
    }

    @Test
    fun hasNoUpdateScreen() =
        assertEquals(emptyList<String>(), (packageInfo.activities!!.toList() + packageInfo.receivers!!).map { it.name }.filter { ".update." in it })

    /** The settings row, and the page behind it: its id can also come from an intent. */
    @Test
    fun hasNoUpdatesInSettings() {
        assertFalse(settingsSections(context) {}.flatten().any { it.title == context.getString(R.string.tatrak_updates) })
        assertNull(SettingsHomeFragment.page(R.string.tatrak_updates))
    }

    /** Also when the check was on in the GitHub build this one was installed over. */
    @Test
    fun neverChecks() {
        prefs.edit().putBoolean(Updater.CHECK, true).commit()
        Updater.checkIfDue(context)
        assertFalse(prefs.contains("tatrak_update_checked_at"))
    }

    /** A release the GitHub build had found stays in the preferences after a switch to F-Droid. */
    @Test
    fun showsNoNoticeOfAStoredRelease() {
        prefs.edit().putString(Updater.RELEASE, Release("9.9.9", "", "${Updater.DOWNLOAD_PREFIX}x", 1).toJson()).commit()
        var pending: Release? = null
        compose.setContent {
            pending = rememberPendingRelease()
            TatrakTheme(darkTheme = false) { UpdateNotice() }
        }
        compose.onNodeWithText("Version 9.9.9 is available").assertDoesNotExist()
        // the chat list draws a header for it, empty or not
        assertNull(pending)
    }
}
