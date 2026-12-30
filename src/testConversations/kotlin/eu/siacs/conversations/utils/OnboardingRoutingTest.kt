package eu.siacs.conversations.utils

import am.cyberhayq.chat.storage.DatabaseStorage
import am.cyberhayq.chat.storage.DatabaseStorageActivity
import am.cyberhayq.chat.ui.onboarding.OnboardingTour
import am.cyberhayq.chat.ui.setup.SetupMode
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Looper
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.common.base.Supplier
import eu.siacs.conversations.AppSettings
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
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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
import org.robolectric.annotation.GraphicsMode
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

    @After
    fun asItWas() {
        storage("STARTING")
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_UNSPECIFIED)
    }

    private val preferences get() = PreferenceManager.getDefaultSharedPreferences(context)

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

    /** The tour as it was before the choices left only its own key. */
    @Test
    fun whoSawTheOldTourSeesTheChoicesOnce() {
        preferences.edit().putBoolean(OnboardingTour.PREF, true).commit()
        assertOpens(OnboardingActivity::class.java, route(SignupUtils.Done()), OnboardingTour.CHOICES)
        // without an account the setup goes on; the choices come with the first login
        assertOpens(SetupModeActivity::class.java, route(SignupUtils.None()))
        open(OnboardingTour.CHOICES)
        compose.onNodeWithText(context.getString(R.string.skip)).performClick()
        compose.waitForIdle()
        assertOpens(ConversationsActivity::class.java, route(SignupUtils.Done()))
    }

    /** Night builds the screen anew: the tour stays on its page, and the scene rests instead of playing again. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun afterNightIsChosenTheTourStaysOnThePageAndRests() {
        ActivityScenario.launch<OnboardingActivity>(OnboardingActivity.intent(context, OnboardingTour.EXISTING)).use { tour ->
            compose.onNodeWithText(context.getString(R.string.next)).performClick()
            compose.waitForIdle()
            var before: OnboardingActivity? = null
            tour.onActivity { before = it }
            compose.onNodeWithText(context.getString(R.string.pref_theme_dark)).performScrollTo()
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false // from here on, so that a scene that plays again is caught half way
            compose.onNodeWithText(context.getString(R.string.pref_theme_dark)).performClick()
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)) // the old theme's picture is gone
            tour.onActivity {
                assertNotSame(before, it)
                assertEquals(Configuration.UI_MODE_NIGHT_YES, it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            }
            assertEquals("dark", preferences.getString(AppSettings.THEME, null))
            compose.mainClock.advanceTimeBy(100)
            compose.onNodeWithText(context.getString(R.string.tatrak_onboarding_looks_title)).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.pref_theme_dark)).assertIsSelected()
            // the scene alone: the tapped chip below it keeps a trace of its ripple
            val end = with(compose.density) { compose.onNodeWithText(context.getString(R.string.tatrak_onboarding_looks_title)).getUnclippedBoundsInRoot().top.roundToPx() }
            fun scene() = compose.onRoot().captureToImage().asAndroidBitmap().let { android.graphics.Bitmap.createBitmap(it, 0, 0, it.width, end) }
            val early = scene()
            early.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, java.io.File("build/outputs/roborazzi/tour_rests_after_night.png").outputStream())
            compose.mainClock.advanceTimeBy(5000)
            assertTrue("the scene plays again", early.sameAs(scene()))
            // and it rests on the last frame: played once more by a tap, it ends just like that
            compose.onNodeWithText(context.getString(R.string.pref_theme_dark)).performClick()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(800)
            val half = scene()
            assertFalse("a tap plays nothing", early.sameAs(half))
            compose.mainClock.advanceTimeBy(5000)
            assertTrue("it rested on another frame", early.sameAs(scene()))
        }
    }

    /** Android ends the process half way: the page and what was chosen are there again. */
    @Test
    fun theTourComesBackAfterTheProcessDied() {
        val first = Robolectric.buildActivity(OnboardingActivity::class.java, OnboardingActivity.intent(context, OnboardingTour.CHOICES)).setup()
        compose.onNodeWithText(context.getString(R.string.next)).performClick()
        val telegram = context.resources.getStringArray(R.array.tatrak_swipe_method_entries)[0]
        compose.onNodeWithText(telegram).performScrollTo().performClick()
        compose.waitForIdle()
        val state = Bundle()
        first.saveInstanceState(state).pause().stop().destroy()
        assertFalse(OnboardingTour.isSeen(context))
        Robolectric.buildActivity(OnboardingActivity::class.java, OnboardingActivity.intent(context, OnboardingTour.CHOICES)).setup(state)
        compose.onNodeWithText(context.getString(R.string.tatrak_onboarding_reply_title)).assertIsDisplayed()
        compose.onNodeWithText(telegram).performScrollTo().assertIsSelected()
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

    /** Leaving the tour writes its two marks and touches no setting; from the settings, nothing at all. */
    @Test
    fun leavingTheTourWritesOnlyItsMarks() {
        preferences.edit().putString(AppSettings.THEME, "light").putString("tatrak_swipe_method", "telegram").commit()
        for (tour in OnboardingTour.entries) for (label in listOf(R.string.skip, null)) {
            preferences.edit().remove(OnboardingTour.PREF).remove(OnboardingTour.PREF_CHOICES).commit()
            val before = HashMap(preferences.all)
            val controller = Robolectric.buildActivity(OnboardingActivity::class.java, OnboardingActivity.intent(context, tour)).setup()
            val activity = controller.get()
            if (label == null) {
                repeat(tour.pages.size - 1) {
                    compose.onNodeWithText(context.getString(R.string.next)).performClick()
                    compose.waitForIdle()
                }
                compose.onNodeWithText(context.getString(if (tour == OnboardingTour.NEW) R.string.tatrak_onboarding_start else R.string.done)).performClick()
            } else {
                compose.onNodeWithText(context.getString(label)).performClick()
            }
            compose.waitForIdle()
            assertTrue("$tour", activity.isFinishing)
            val marks = if (tour == OnboardingTour.SETTINGS) emptyMap() else mapOf(OnboardingTour.PREF to true, OnboardingTour.PREF_CHOICES to true)
            assertEquals("$tour", before + marks, HashMap(preferences.all))
            controller.pause().stop().destroy()
        }
    }

    /** The process died with a choice made; Android restores the tour before the database is open. */
    @Test
    fun aRestoredTourWaitsForTheStorageAndKeepsTheChoice() {
        preferences.edit().putBoolean(OnboardingTour.PREF, true).commit()
        val first = Robolectric.buildActivity(OnboardingActivity::class.java, OnboardingActivity.intent(context, OnboardingTour.CHOICES)).setup()
        compose.onNodeWithText(context.getString(R.string.next)).performClick()
        compose.onNodeWithText(context.resources.getStringArray(R.array.tatrak_swipe_method_entries)[0]).performScrollTo().performClick()
        compose.waitForIdle()
        val state = Bundle()
        first.saveInstanceState(state).pause().stop().destroy()
        storage("STARTING")
        val restored = Robolectric.buildActivity(OnboardingActivity::class.java, OnboardingActivity.intent(context, OnboardingTour.CHOICES)).setup(state).get()
        assertEquals(DatabaseStorageActivity::class.java.name, shadowOf(restored).nextStartedActivity.component?.className)
        storage("READY")
        assertOpens(OnboardingActivity::class.java, route(SignupUtils.Done()), OnboardingTour.CHOICES)
        assertEquals("telegram", preferences.getString("tatrak_swipe_method", null))
    }
}
