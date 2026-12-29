package eu.siacs.conversations.ui.fragment.settings

import android.os.Looper
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** What notifications show is one choice; until the user makes it, the page shows what the switch before it said. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "en-rUS", shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class NotificationContentSettingTest {

    private val activity by lazy { Robolectric.buildActivity(SettingsActivity::class.java).setup().get() }
    private val stored get() = PreferenceManager.getDefaultSharedPreferences(activity)

    private fun choice(): ListPreference {
        val page = NotificationsSettingsFragment()
        activity.supportFragmentManager.beginTransaction().replace(R.id.fragment_container, page).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return page.findPreference(AppSettings.NOTIFICATION_CONTENT)!!
    }

    @Test
    fun withoutAChoiceTheOldSwitchIsShownAndNothingIsStored() {
        assertEquals("all", choice().value)
        stored.edit().putBoolean(AppSettings.HIDE_NOTIFICATION_TEXT, true).commit()
        val choice = choice()
        assertEquals("name", choice.value)
        assertTrue(choice.summary.toString(), choice.summary.toString().startsWith("Name only."))
        assertFalse(stored.contains(AppSettings.NOTIFICATION_CONTENT))
    }

    @Test
    fun aChoiceIsStored() {
        choice().value = "none"
        assertEquals("none", stored.getString(AppSettings.NOTIFICATION_CONTENT, null))
        assertEquals("none", choice().value)
    }
}
