package am.cyberhayq.chat.update

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.fragment.settings.settingsSections
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The GitHub build keeps the updater that the F-Droid build leaves out (FdroidBuildTest). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class FreeBuildTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun keepsTheUpdater() {
        val permissions = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!
        assertTrue(Manifest.permission.REQUEST_INSTALL_PACKAGES in permissions)
        context.packageManager.getActivityInfo(ComponentName(context, UpdateActivity::class.java), 0)
        assertTrue(settingsSections(context) {}.flatten().any { it.title == context.getString(R.string.tatrak_updates) })
    }
}
