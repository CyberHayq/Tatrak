package eu.siacs.conversations.ui.fragment.settings

import android.app.Application
import android.app.Notification
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.activity.SettingsActivity
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The page `SettingsActivity.EXTRA_PAGE` names: the extra comes from outside the app too (the activity is exported). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SettingsStartPageTest {

    /** The service binds only when [bind] says so. */
    class Host : SettingsActivity() {
        override fun connectToBackend() = Unit

        fun bind() = onBackendConnected()

        fun page() = supportFragmentManager.run {
            executePendingTransactions()
            findFragmentById(R.id.fragment_container)
        }
    }

    private fun launch(intent: Intent) =
        Robolectric.buildActivity(Host::class.java, intent.setClass(ApplicationProvider.getApplicationContext(), Host::class.java)).setup().get()

    @Test
    fun aRowTitleNamesItsPage() {
        assertTrue(SettingsHomeFragment.page(R.string.notifications) is NotificationsSettingsFragment)
        assertTrue(SettingsHomeFragment.page(R.string.tatrak_appearance) is AppearanceFragment)
    }

    @Test
    fun anUnknownValueNamesNoPage() {
        assertNull(SettingsHomeFragment.page(0))
        assertNull(SettingsHomeFragment.page(R.string.action_settings))
    }

    /** Its preferences call the service on a change: the page comes once the service is bound. */
    @Test
    fun theNamedPageOpensFirstOnceTheServiceIsBound() {
        val settings = launch(Intent().putExtra(SettingsActivity.EXTRA_PAGE, R.string.pref_presence_settings))
        assertNull(settings.page())
        settings.bind()
        assertTrue(settings.page() is AvailabilitySettingsFragment)
        assertTrue(settings.supportFragmentManager.backStackEntryCount == 0)
    }

    @Test
    fun anUnknownValueOpensTheSettingsHome() {
        assertTrue(launch(Intent().putExtra(SettingsActivity.EXTRA_PAGE, R.string.action_settings)).page() is SettingsHomeFragment)
    }

    /** The system's notification settings link wins over the extra, as before. */
    @Test
    fun theNotificationCategoryWinsOverTheExtra() {
        val intent = Intent().addCategory(Notification.INTENT_CATEGORY_NOTIFICATION_PREFERENCES).putExtra(SettingsActivity.EXTRA_PAGE, R.string.pref_presence_settings)
        assertTrue(launch(intent).page() is NotificationsSettingsFragment)
    }
}
