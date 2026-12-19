package eu.siacs.conversations.ui.fragment.settings

import android.app.Application
import eu.siacs.conversations.R
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The page `SettingsActivity.EXTRA_PAGE` names: the extra comes from outside the app too (the activity is exported). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SettingsStartPageTest {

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
}
