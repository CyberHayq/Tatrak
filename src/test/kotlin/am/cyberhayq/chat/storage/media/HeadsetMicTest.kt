package am.cyberhayq.chat.storage.media

import android.app.Application
import android.os.Looper
import androidx.preference.PreferenceManager
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class HeadsetMicTest {
    private val app = RuntimeEnvironment.getApplication()
    private val ready = mutableListOf<Boolean>()

    private inner class FakeRoute(private val failToStop: Boolean = false) : HeadsetMic.Route({ ready += it }) {
        var stoppedWaiting = 0
        var restored = 0

        override fun stopWaiting() {
            stoppedWaiting++
            if (failToStop) throw IllegalArgumentException("receiver not registered")
        }

        override fun restore() {
            restored++
        }
    }

    private fun idle(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test fun builtInMicrophoneNeedsNoRoute() {
        assertNull(HeadsetMic.connect(app) { ready += it })
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(HeadsetMic.PREFERENCE, "builtin").commit()
        assertNull(HeadsetMic.connect(app) { ready += it })
    }

    @Test fun connectedHeadsetIsReadyOnceAndKeptUntilReleased() {
        val route = FakeRoute().apply { waitAtMost() }
        route.finish(true)
        route.finish(true)
        idle(5) // the timeout no longer fires
        assertEquals(listOf(true), ready)
        assertEquals(0, route.restored)
        route.release()
        route.release()
        assertEquals(1, route.stoppedWaiting)
        assertEquals(1, route.restored)
    }

    @Test fun timeoutFallsBackToTheBuiltInMicrophone() {
        val route = FakeRoute().apply { waitAtMost() }
        idle(3)
        assertEquals(emptyList<Boolean>(), ready)
        idle(2)
        assertEquals(listOf(false), ready)
        // switched off at once: a late headset would change the microphone mid-recording
        assertEquals(1, route.restored)
        route.finish(true)
        route.release()
        assertEquals(listOf(false), ready)
        assertEquals(1, route.restored)
    }

    @Test fun releaseWhileWaitingNeverReportsReady() {
        val route = FakeRoute().apply { waitAtMost() }
        route.release()
        idle(5)
        route.finish(true)
        assertEquals(emptyList<Boolean>(), ready)
        assertEquals(1, route.stoppedWaiting)
        assertEquals(1, route.restored)
    }

    @Test fun aFailedStopStillRestoresTheMicrophone() {
        val route = FakeRoute(failToStop = true).apply { waitAtMost() }
        assertThrows(IllegalArgumentException::class.java) { route.release() }
        assertEquals(1, route.restored)
        route.release()
        assertEquals(1, route.restored)
    }
}
