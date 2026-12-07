package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.storage.media.HeadsetMic
import am.cyberhayq.chat.storage.media.VoiceStream
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [startedAt] is [SystemClock.elapsedRealtime] when recording began; [plainFile]: the recording
 * goes through a plain file, the timer shows the open-lock mark; [connecting]: the headset
 * microphone is being switched on and nothing is recorded yet.
 */
@Immutable
data class VoiceRecording(
    val active: Boolean = false,
    val startedAt: Long = 0L,
    val plainFile: Boolean = false,
    val connecting: Boolean = false,
)

/** [VoiceStream], the recorder RecordingActivity uses too, driven by the composer's hold-to-record gesture. */
class VoiceRecorder(private val context: Context) {

    private val mutableState = MutableStateFlow(VoiceRecording())
    val state: StateFlow<VoiceRecording> = mutableState.asStateFlow()

    private var session: VoiceStream.Session? = null
    private var headset: HeadsetMic.Route? = null

    /**
     * False when the recorder did not start. While the headset microphone is switched on it is
     * [VoiceRecording.connecting]; a recorder that then fails to start calls [onFailed] instead.
     */
    fun start(onFailed: () -> Unit): Boolean {
        if (session != null || headset != null) return true
        val route =
            HeadsetMic.connect(context) {
                if (!record()) {
                    stop(keep = false)
                    onFailed()
                }
            } ?: return record()
        headset = route
        mutableState.value = VoiceRecording(active = true, connecting = true)
        return true
    }

    private fun record(): Boolean {
        val next = VoiceStream.start(context, headset) ?: return false
        headset = null
        session = next
        mutableState.value = VoiceRecording(true, SystemClock.elapsedRealtime(), next.plainFile)
        return true
    }

    /**
     * Stops recording. With [keep] the published store file is handed to [onFile] on the main
     * thread, or null when the recording was lost; otherwise it is dropped.
     */
    fun stop(keep: Boolean, onFile: (File?) -> Unit = {}) {
        val current = session
        val route = headset
        if (current == null && route == null) return
        session = null
        headset = null
        mutableState.value = VoiceRecording()
        try {
            current?.stop(keep)
        } finally {
            route?.release()
        }
        // stopped while the headset was connecting: nothing was recorded
        if (current == null || !keep) return
        // a thread, not the screen's scope: a note sent just before the screen closes still arrives
        thread(name = "tatrak-voice-wait") {
            val file = current.await()
            ContextCompat.getMainExecutor(context).execute { onFile(file) }
        }
    }
}
