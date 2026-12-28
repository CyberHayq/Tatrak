package eu.siacs.conversations.ui

import am.cyberhayq.chat.storage.DatabaseStorage
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import de.gultsch.common.MiniUri
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.EasyOnboardingInvite
import eu.siacs.conversations.xmpp.Jid
import java.time.Duration
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.util.ReflectionHelpers

/** "Invite to server" closes by the swipe the other screens have. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [30, 35], qualifiers = "w411dp-h891dp")
class InviteSwipeBackTest {

    class Host : EasyOnboardingInviteActivity() {
        override fun connectToBackend() = Unit
    }

    @Before fun storageIsOpen() = storage("READY")

    @After fun storageAsItWas() = storage("STARTING")

    private fun storage(state: String) =
        ReflectionHelpers.setField(DatabaseStorage, "state", DatabaseStorage.State.valueOf(state))

    /** No network: the server's answer never comes, and the screen must still close. */
    @Test fun aSwipeClosesItWhileItLoads() = swipe(null, distance = 0.6f, closes = true)

    @Test fun aSwipeOverTheInviteClosesIt() = swipe(invite(), distance = 0.6f, closes = true)

    @Test fun aShortSlowDragLeavesItOpen() = swipe(invite(), distance = 0.2f, closes = false)

    private fun invite() = Bundle().apply {
        val uri = MiniUri.tryParse("xmpp:example.com?register;preauth=token") as MiniUri.Xmpp
        putParcelable("invite", EasyOnboardingInvite(Jid.ofDomain("example.com"), uri, "https://example.com/invite/token".toHttpUrl()))
    }

    private fun swipe(state: Bundle?, distance: Float, closes: Boolean) {
        val controller = Robolectric.buildActivity(Host::class.java).run { if (state == null) setup() else setup(state) }
        val activity = controller.get()
        try {
            frames()
            val shown = if (state == null) R.id.in_progress else R.id.invite
            assertEquals(View.VISIBLE, activity.findViewById<View>(shown).visibility)
            val width = activity.window.decorView.width
            send(activity, MotionEvent.ACTION_DOWN, width * 0.2f)
            for (step in 1..30) send(activity, MotionEvent.ACTION_MOVE, width * (0.2f + distance * step / 30))
            send(activity, MotionEvent.ACTION_UP, width * (0.2f + distance))
            frames()
            assertEquals("closed by the swipe", closes, activity.isFinishing)
            assertNull("the swipe pressed Share", shadowOf(activity).nextStartedActivity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private var time = 0L

    /** 50 ms apart, so no fling: only the distance counts. */
    private fun send(activity: Host, action: Int, x: Float) {
        time = maxOf(time, SystemClock.uptimeMillis()) + 50
        val event = MotionEvent.obtain(time, time, action, x, activity.window.decorView.height * 0.5f, 0)
        activity.window.callback.dispatchTouchEvent(event)
        event.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
    }

    private fun frames() = repeat(64) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
}
