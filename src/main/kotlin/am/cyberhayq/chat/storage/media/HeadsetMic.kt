package am.cyberhayq.chat.storage.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import eu.siacs.conversations.Config

/**
 * The Bluetooth headset microphone for voice messages, when it is chosen in the attachment
 * settings (public issue #11). The recording waits until the headset microphone is on, at most
 * [CONNECT_MILLIS], and otherwise uses the built-in microphone, so the first words are not lost.
 */
object HeadsetMic {
    const val PREFERENCE = "tatrak_voice_microphone"
    const val HEADSET = "headset"
    private const val CONNECT_MILLIS = 4_000L // AppRTCBluetoothManager's SCO timeout
    private const val SETTLE_MILLIS = 1_000L

    /** The last route started; an older one's late clean-up must not clear it. */
    private var latest: Route? = null

    fun interface Ready {
        /** [headset]: the headset microphone is on; false: record from the built-in one. */
        fun onReady(headset: Boolean)
    }

    /**
     * Starts switching to the headset microphone; [ready] then runs once on the main thread. Null
     * when there is nothing to wait for: the built-in microphone is chosen, no headset is the
     * audio route, or a call holds the audio. The caller releases the route on every way out.
     */
    @JvmStatic
    fun connect(context: Context, ready: Ready): Route? {
        val app = context.applicationContext
        if (!isEnabled(app)) return null
        val audio = app.getSystemService(AudioManager::class.java) ?: return null
        // a call keeps its own route; a watch or other hands-free-only device is not the media route (Signal's fix)
        if (audio.mode != AudioManager.MODE_NORMAL || !headsetIsAudioRoute(app)) return null
        return try {
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) CommunicationRoute.start(app, audio, ready)
            else ScoRoute.start(app, audio, ready))
                ?.also { latest = it }
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "voice: the headset microphone could not be switched on", e)
            null
        }
    }

    private fun isEnabled(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context).getString(PREFERENCE, null) == HEADSET

    /** Once recording has started, keep the initial route and respond to headset changes. */
    internal fun follow(context: Context, initial: Route?): (() -> Unit)? {
        val app = context.applicationContext
        val audio = app.getSystemService(AudioManager::class.java)
        val router = app.getSystemService(MediaRouter::class.java)
        if (!isEnabled(app) || audio == null || router == null) return initial?.let { it::release }
        val changes = RecordingRoute(app, audio, router, initial)
        try {
            changes.start()
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "voice: could not listen for headset changes", e)
            return initial?.let { it::release }
        }
        return changes::close
    }

    private fun headsetIsAudioRoute(context: Context): Boolean {
        val router = context.getSystemService(MediaRouter::class.java) ?: return false
        return router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO).deviceType ==
            MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH
    }

    private fun isHeadset(device: AudioDeviceInfo) =
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || device.type == AudioDeviceInfo.TYPE_BLE_HEADSET

    private class RecordingRoute(
        private val app: Context,
        private val audio: AudioManager,
        private val router: MediaRouter,
        initial: Route?,
    ) : AudioDeviceCallback() {
        private var route = initial?.takeUnless { it.released }
        private val initialTimedOut = initial?.released == true
        private var receivedInitialDevices = false
        private var closed = false
        private val mediaCallback = object : MediaRouter.SimpleCallback() {
            override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) {
                if (info.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) connectIfIdle()
            }
        }

        fun start() {
            router.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, mediaCallback)
            try {
                audio.registerAudioDeviceCallback(this, Handler(Looper.getMainLooper()))
            } catch (e: RuntimeException) {
                router.removeCallback(mediaCallback)
                throw e
            }
        }

        override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
            if (!receivedInitialDevices) {
                receivedInitialDevices = true
                // A headset can disappear between starting the recorder and registering the callback.
                val current = route
                if (current != null && addedDevices.none { it.id == current.deviceId }) disconnect(current)
                if (initialTimedOut) return
            }
            if (addedDevices.any(::isHeadset)) connectIfIdle()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) {
            val current = route ?: return
            if (removedDevices.any { it.id == current.deviceId }) disconnect(current)
        }

        private fun disconnect(current: Route) {
            route = null
            release(current)
        }

        private fun connectIfIdle() {
            if (closed || route != null) return
            route = connect(app) { ready -> if (!ready) route = null }
        }

        fun close() {
            closed = true
            try {
                try {
                    audio.unregisterAudioDeviceCallback(this)
                } finally {
                    router.removeCallback(mediaCallback)
                }
            } finally {
                route?.let(::release)
                route = null
            }
        }

        private fun release(route: Route) {
            try {
                route.release()
            } catch (e: RuntimeException) {
                Log.w(Config.LOGTAG, "voice: could not release the headset route", e)
            }
        }
    }

    /** A switch to the headset microphone; [release] turns it off, also while it is still waiting. */
    abstract class Route internal constructor(internal val deviceId: Int, private val ready: Ready) {
        private val handler = Handler(Looper.getMainLooper())
        private val timeout = Runnable { finish(false) }
        private var waiting = true
        internal var released = false
            private set

        internal fun waitAtMost() {
            handler.postDelayed(timeout, CONNECT_MILLIS)
        }

        internal fun finish(headset: Boolean) {
            if (!waiting) return
            stop()
            // A timed-out request must not change the microphone after we have fallen back.
            if (!headset) release()
            ready.onReady(headset)
        }

        fun release() {
            try {
                stop()
            } finally {
                if (!released) {
                    released = true
                    restore()
                }
            }
        }

        private fun stop() {
            if (!waiting) return
            waiting = false
            handler.removeCallbacksAndMessages(null)
            stopWaiting()
        }

        internal fun post(action: () -> Unit) = handler.post(action)

        internal fun postLater(action: () -> Unit) = handler.postDelayed(action, SETTLE_MILLIS)

        internal val isLatest get() = latest === this

        protected abstract fun stopWaiting()

        protected abstract fun restore()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private class CommunicationRoute(private val audio: AudioManager, private val device: AudioDeviceInfo, ready: Ready) :
        Route(device.id, ready) {
        private val listener = AudioManager.OnCommunicationDeviceChangedListener { if (it?.id == device.id) settled() }

        // a call that took the audio meanwhile owns this device now
        private fun settled() {
            if (audio.mode == AudioManager.MODE_NORMAL) finish(true)
        }

        override fun stopWaiting() = audio.removeOnCommunicationDeviceChangedListener(listener)

        override fun restore() {
            audio.clearCommunicationDevice()
            // Android 13 queues the set and drops a clear that arrives before it lands: look again
            postLater {
                if (isLatest && audio.mode == AudioManager.MODE_NORMAL && audio.communicationDevice?.id == device.id) {
                    audio.clearCommunicationDevice()
                }
            }
        }

        companion object {
            fun start(context: Context, audio: AudioManager, ready: Ready): Route? {
                val device = audio.availableCommunicationDevices.firstOrNull(::isHeadset) ?: return null
                val route = CommunicationRoute(audio, device, ready)
                audio.addOnCommunicationDeviceChangedListener(ContextCompat.getMainExecutor(context), route.listener)
                val set =
                    try {
                        audio.setCommunicationDevice(device)
                    } catch (e: RuntimeException) { // the headset went away since the lookup
                        audio.removeOnCommunicationDeviceChangedListener(route.listener)
                        throw e
                    }
                if (!set) {
                    audio.removeOnCommunicationDeviceChangedListener(route.listener)
                    return null
                }
                route.waitAtMost()
                // already the device: no change is reported
                route.post { if (audio.communicationDevice?.id == device.id) route.settled() }
                return route
            }
        }
    }

    private class ScoRoute(private val context: Context, private val audio: AudioManager, deviceId: Int, ready: Ready) :
        Route(deviceId, ready) {
        private val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // the sticky state counts too: SCO already on sends no new CONNECTED
                    val state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_ERROR)
                    if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED && audio.mode == AudioManager.MODE_NORMAL) {
                        finish(true)
                    }
                }
            }

        override fun stopWaiting() = context.unregisterReceiver(receiver)

        @Suppress("DEPRECATION")
        override fun restore() {
            audio.stopBluetoothSco()
            audio.isBluetoothScoOn = false
        }

        companion object {
            @Suppress("DEPRECATION")
            fun start(context: Context, audio: AudioManager, ready: Ready): Route? {
                if (!audio.isBluetoothScoAvailableOffCall) return null
                val device = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull(::isHeadset) ?: return null
                val route = ScoRoute(context, audio, device.id, ready)
                ContextCompat.registerReceiver(
                    context,
                    route.receiver,
                    IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                try {
                    audio.startBluetoothSco()
                    // Android 8 records from SCO only with the force-use set (AppRTCBluetoothManager does the same)
                    audio.isBluetoothScoOn = true
                } catch (e: RuntimeException) {
                    context.unregisterReceiver(route.receiver)
                    throw e
                }
                route.waitAtMost()
                return route
            }
        }
    }
}
