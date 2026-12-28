package am.cyberhayq.chat.ui.chat

import android.app.Application
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class SwipeMethodTest {
    @Test fun withoutAChoiceTheChatUsesSignal() = assertEquals(SwipeMethod.SIGNAL, SwipeMethod.of(null))

    @Test fun aChosenMethodStays() {
        assertEquals(SwipeMethod.TELEGRAM, SwipeMethod.of("telegram"))
        assertEquals(SwipeMethod.SIGNAL, SwipeMethod.of("signal"))
    }

    /** The settings screen shows the method the chat really uses before anything is chosen. */
    @Test fun theSettingsScreenShowsTheSameDefault() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val screen = PreferenceManager(context).inflateFromResource(context, R.xml.preferences_interface, null)
        assertEquals(SwipeMethod.of(null).key, screen.findPreference<ListPreference>(SwipeMethod.KEY)!!.value)
    }
}
