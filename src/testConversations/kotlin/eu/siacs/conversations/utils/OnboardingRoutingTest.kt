package eu.siacs.conversations.utils

import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.storage.DatabaseStorageActivity
import am.cyberhayq.chat.ui.onboarding.OnboardingTour
import am.cyberhayq.chat.ui.setup.SetupMode
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.base.Supplier
import eu.siacs.conversations.R
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.ui.ConversationsActivity
import eu.siacs.conversations.ui.EditAccountActivity
import eu.siacs.conversations.ui.MagicCreateActivity
import eu.siacs.conversations.ui.OnboardingActivity
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.SetupModeActivity
import eu.siacs.conversations.ui.WelcomeActivity
import eu.siacs.conversations.ui.fragment.settings.settingsSections
import eu.siacs.conversations.xmpp.Jid
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.util.ReflectionHelpers

/** Who sees the tour, and where it leads. The test app has no database, so it counts as having no account. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "w411dp-h891dp")
class OnboardingRoutingTest {

    @get:Rule val compose = createEmptyComposeRule()

    @Before
    fun storageIsOpen() {
        storage("READY")
        // an open database without accounts
        ReflectionHelpers.setField(context, "accountWithOptions", Supplier { emptyList<DatabaseBackend.AccountWithOptions>() })
    }

    @After fun storageAsItWas() = storage("STARTING")

    private fun storage(state: String) =
        ReflectionHelpers.setField(DatabaseStorage, "state", DatabaseStorage.State.valueOf(state))

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun route(state: SignupUtils.SetupState) = SignupUtils.getRedirectionIntent(context, state)

    private fun assertOpens(activity: Class<*>, intent: Intent, tour: OnboardingTour? = null) {
        assertEquals(activity.name, intent.component?.className)
        assertEquals(tour?.name, intent.getStringExtra(OnboardingTour.EXTRA))
    }

    @Test
    fun aFreshInstallSeesTheTourThenTheModeThenWelcome() {
        assertOpens(OnboardingActivity::class.java, route(SignupUtils.None()), OnboardingTour.NEW)
        OnboardingTour.markSeen(context)
        assertOpens(SetupModeActivity::class.java, route(SignupUtils.None()))
        SetupMode.EASY.apply(PreferenceManager.getDefaultSharedPreferences(context))
        assertOpens(WelcomeActivity::class.java, route(SignupUtils.None()))
    }

    @Test
    fun anExistingUserSeesTheShortTourOnce() {
        assertOpens(OnboardingActivity::class.java, route(SignupUtils.Done()), OnboardingTour.EXISTING)
        OnboardingTour.markSeen(context)
        assertOpens(ConversationsActivity::class.java, route(SignupUtils.Done()))
    }

    @Test
    fun anUnfinishedLoginAndAnInviteGoOnWithoutTheTour() {
        val account = DatabaseBackend.AccountWithOptions(Jid.of("anna@example.org"), 0)
        assertOpens(EditAccountActivity::class.java, route(SignupUtils.Pending(account)))
        val invite = SignupUtils.getTokenRegistrationIntent(context, Jid.of("example.org"), "token")
        assertOpens(MagicCreateActivity::class.java, invite)
    }

    @Test
    fun skipMarksTheTourSeenAndGoesOn() {
        val activity = open(OnboardingTour.NEW)
        compose.onNodeWithText(context.getString(R.string.skip)).performClick()
        compose.waitForIdle()
        assertTrue(OnboardingTour.isSeen(context))
        assertEquals(SetupModeActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
        assertTrue(activity.isFinishing)
    }

    /** Restored by Android before the database is open: the accounts are not known, so the tour must not lead on. */
    @Test
    fun theTourWaitsForTheStorage() {
        storage("STARTING")
        val activity = open(OnboardingTour.EXISTING)
        assertEquals(DatabaseStorageActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
        compose.onNodeWithText(context.getString(R.string.skip)).assertDoesNotExist()
        assertFalse(OnboardingTour.isSeen(context))
    }

    @Test
    fun backOnTheFirstPageLeavesTheTourForTheNextStart() {
        val activity = open(OnboardingTour.EXISTING)
        compose.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(activity.isFinishing)
        assertFalse(OnboardingTour.isSeen(context))
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun theSettingsRowOpensTheWholeTourAndLeavesThePreferenceAlone() {
        val title = context.getString(R.string.tatrak_onboarding)
        val host = Robolectric.buildActivity(SetupModeActivity::class.java).create().get()
        settingsSections(host) {}.flatten().single { it.title == title }.onClick()
        assertOpens(OnboardingActivity::class.java, shadowOf(host).nextStartedActivity, OnboardingTour.SETTINGS)

        val activity = open(OnboardingTour.SETTINGS)
        compose.onNodeWithText(context.getString(R.string.skip)).performClick()
        compose.waitForIdle()
        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertFalse(PreferenceManager.getDefaultSharedPreferences(context).contains(OnboardingTour.PREF))
    }

    private fun open(tour: OnboardingTour): OnboardingActivity =
        Robolectric.buildActivity(OnboardingActivity::class.java, OnboardingActivity.intent(context, tour)).setup().get()
}
