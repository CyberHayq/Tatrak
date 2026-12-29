package eu.siacs.conversations.ui

import am.cyberhayq.chat.lock.PlannedAppLock
import am.cyberhayq.chat.lock.TestPin
import am.cyberhayq.chat.storage.JvmDurable
import android.content.Intent
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.services.CallIntegrationConnectionService
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.jingle.Media
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Step 2 of the app lock plan: "Try again" on the call screen, which itself shows over the lock, starts a new call. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class, LockedCallScreenTest.Calls::class],
)
class LockedCallScreenTest {

    @Implements(value = CallIntegrationConnectionService::class, isInAndroidSdk = false)
    class Calls {
        companion object {
            val placed = ArrayList<Jid>()

            @JvmStatic @Implementation
            fun placeCall(service: XmppConnectionService, account: Account, with: Jid, media: Set<Media>) { placed += with }
        }
    }

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val friend = Jid.of("friend@example.com")
    private lateinit var controller: ActivityController<ProposalScreenRacesTest.Screen>

    @Before fun start() {
        JvmDurable.install()
        Calls.placed.clear()
        val service = ReviewFlowsTest.TestService(app)
        val intent = Intent(app, ProposalScreenRacesTest.Screen::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(XmppActivity.EXTRA_ACCOUNT, service.a.jid.asBareJid().toString())
            .putExtra(RtpSessionActivity.EXTRA_WITH, friend.toString())
            .putExtra(RtpSessionActivity.EXTRA_PROPOSED_SESSION_ID, "ended")
            .putExtra(RtpSessionActivity.EXTRA_LAST_ACTION, RtpSessionActivity.ACTION_MAKE_VOICE_CALL)
        TestPin.locked(app)
        controller = Robolectric.buildActivity(ProposalScreenRacesTest.Screen::class.java, intent).create()
        controller.get().xmppConnectionService = service
        controller.start().resume()
        idle()
        while (shadowOf(app).nextStartedActivity != null) Unit
    }

    @After fun stop() {
        runCatching { controller.pause().stop().destroy() }
        TestPin.remove(app)
        JvmDurable.uninstall()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun tryAgain() {
        ReflectionHelpers.callInstanceMethod<Unit>(
            RtpSessionActivity::class.java, controller.get(), "retry", ClassParameter.from(View::class.java, View(app)))
        idle()
    }

    private fun openedScreen() = shadowOf(app).nextStartedActivity?.component?.className

    @Test fun tryAgainWhileLockedCallsOnceAndOnlyAfterUnlocking() {
        tryAgain()
        assertEquals("called while locked", emptyList<Jid>(), Calls.placed)
        assertEquals(PlannedAppLock.lockActivity.name, openedScreen())
        controller.pause().stop()
        TestPin.unlock()
        idle()
        // Android shows the chats then, not this screen: it is in a task of its own, and only the call brings it back
        assertEquals("called at the unlock", listOf(friend), Calls.placed)
        controller.start().resume()
        idle()
        assertEquals("only once", listOf(friend), Calls.placed)
    }

    @Test fun leavingTheLockScreenWithoutThePinCallsNobodyLater() {
        tryAgain()
        controller.pause().resume()
        idle()
        TestPin.unlock()
        controller.pause().resume()
        idle()
        assertEquals(emptyList<Jid>(), Calls.placed)
    }

    /** Home from the lock screen; the code comes later, for something else. */
    @Test fun leavingTheLockScreenForHomeCallsNobodyLater() {
        tryAgain()
        controller.pause()
        val lock = Robolectric.buildActivity(PlannedAppLock.lockActivity).create().start().resume()
        controller.stop()
        lock.pause().stop()
        idle()
        TestPin.unlock()
        idle()
        assertEquals("at the unlock", emptyList<Jid>(), Calls.placed)
        controller.start().resume()
        idle()
        assertEquals("at the return to the call screen", emptyList<Jid>(), Calls.placed)
        runCatching { lock.destroy() }
    }

    /** Turning the phone at the lock screen is not leaving it. */
    @Test fun turningThePhoneAtTheLockScreenKeepsTheCall() {
        tryAgain()
        controller.pause()
        val lock = Robolectric.buildActivity(PlannedAppLock.lockActivity).create().start().resume()
        controller.stop()
        lock.recreate()
        idle()
        TestPin.unlock()
        idle()
        assertEquals(listOf(friend), Calls.placed)
        runCatching { lock.pause().stop().destroy() }
    }

    @Test fun tryAgainUnlockedCallsAtOnce() {
        TestPin.unlock()
        tryAgain()
        assertEquals(listOf(friend), Calls.placed)
        assertNull(openedScreen())
    }
}
