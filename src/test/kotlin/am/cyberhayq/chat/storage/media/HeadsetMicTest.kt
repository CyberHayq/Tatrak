package am.cyberhayq.chat.storage.media

import android.app.Application
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Looper
import androidx.preference.PreferenceManager
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class HeadsetMicTest {
    private val app = RuntimeEnvironment.getApplication()
    private val ready = mutableListOf<Boolean>()

    private inner class FakeRoute(private val failToStop: Boolean = false) : HeadsetMic.Route(1, { ready += it }) {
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
        assertNull(HeadsetMic.follow(app, null))
    }

    @Test fun activeRecordingFollowsHeadsetConnectDisconnectAndReconnect() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(HeadsetMic.PREFERENCE, HeadsetMic.HEADSET).commit()
        val audio = app.getSystemService(AudioManager::class.java)!!
        val devices = shadowOf(audio)
        val router = shadowOf(app.getSystemService(MediaRouter::class.java)!!)
        val headset = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()
        val stopFollowing = checkNotNull(HeadsetMic.follow(app, null))

        devices.addAvailableCommunicationDevice(headset, true)
        assertNull(audio.communicationDevice) // the headset must also be the media route
        router.addBluetoothRoute()
        idle(0)
        assertSame(headset, audio.communicationDevice)

        devices.removeAvailableCommunicationDevice(headset, true)
        assertNull(audio.communicationDevice)
        devices.addAvailableCommunicationDevice(headset, true)
        idle(0)
        assertSame(headset, audio.communicationDevice)

        stopFollowing()
        assertNull(audio.communicationDevice)
        devices.removeAvailableCommunicationDevice(headset, true)
        devices.addAvailableCommunicationDevice(headset, true)
        idle(5)
        assertNull(audio.communicationDevice)
    }

    @Test fun initialDeviceListDropsHeadsetLostWhileTheRecorderWasStarting() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString(HeadsetMic.PREFERENCE, HeadsetMic.HEADSET).commit()
        val initial = FakeRoute().apply { finish(true) }

        val stopFollowing = checkNotNull(HeadsetMic.follow(app, initial))
        assertEquals(1, initial.restored)
        stopFollowing()
        assertEquals(1, initial.restored)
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
