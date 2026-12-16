package am.cyberhayq.chat.ui.chat

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import android.content.Context
import am.cyberhayq.chat.storage.media.MediaFile
import android.media.MediaPlayer
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.Immutable
import eu.siacs.conversations.Config
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class VoicePlayback(
    val uuid: String? = null,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
)

/**
 * Plays one audio attachment at a time; the bubble of [VoicePlayback.uuid] shows the progress.
 * [unavailable] is called when a file cannot be played or a read fails while playing; [onCompletion]
 * with the uuid of a message that played to its end; [onMoved] when a seek has landed (`MediaPlayer.seekTo` is
 * asynchronous and may land on an earlier sync point) and when a file is ready, its length known. A file is opened
 * and prepared on [io]; meanwhile the state already says playing (or paused, after a second tap). [newPlayer] is replaced by a fake in tests. [context] is the
 * application context: every player it creates keeps the CPU awake while playing (screen off, step 2).
 */
class VoicePlayer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onCompletion: (String) -> Unit,
    private val unavailable: () -> Unit,
    private val onMoved: () -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val newPlayer: () -> MediaPlayer = ::MediaPlayer,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    private var speed = 1f
    private var ticking = true

    private val mutableState = MutableStateFlow(VoicePlayback())
    val state: StateFlow<VoicePlayback> = mutableState.asStateFlow()

    private var player: MediaPlayer? = null
    /** Being opened and prepared by [load], which also releases it; never together with [player]. */
    private var loading: MediaPlayer? = null

    private var media: MediaFile? = null
    private var ticker: Job? = null

    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

    // called on the main looper; a call or another player takes over, we stop
    private val focusListener =
        AudioManager.OnAudioFocusChangeListener { change ->
            // speech is not ducked by the system (setWillPauseWhenDucked): a duck request pauses too
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> pause()
            }
        }

    private val focusRequest: AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusListener)
            .setWillPauseWhenDucked(true)
            .build()

    private fun requestFocus(): Boolean =
        audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun abandonFocus() {
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    /**
     * Plays, pauses or resumes [uuid], or switches to it. False when it could not start: focus denied,
     * or the player refused (then [unavailable] was called too). A file that turns out not to play calls [unavailable] later.
     */
    fun toggle(uuid: String, file: File): Boolean {
        val current = player
        if (current != null && mutableState.value.uuid == uuid) {
            if (current.isPlaying) {
                pause()
                return true
            }
            if (!requestFocus()) return false
            if (!begin(current)) return false
            startTicker(current)
            return true
        }
        if (loading != null && mutableState.value.uuid == uuid) {
            if (mutableState.value.playing) pause()
            else if (requestFocus()) mutableState.value = mutableState.value.copy(playing = true)
            else return false
            return true
        }
        release()
        if (!requestFocus()) return false
        val next =
            newPlayer().apply {
                setAudioAttributes(attributes)
                setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            }
        loading = next
        mutableState.value = VoicePlayback(uuid, true)
        scope.launch { load(next, uuid, file) }
        return loading === next || player === next
    }

    // off the main thread: the file is decrypted while it is opened and prepared
    private suspend fun load(next: MediaPlayer, uuid: String, file: File) {
        var opened: MediaFile? = null
        val failure =
            withContext(io) {
                try {
                    val clip = EncryptedMediaStore.get().open(file) // through the media store, as every reader of attachments
                    opened = clip
                    next.setDataSource(clip.dataSource())
                    next.prepare()
                    null
                } catch (e: IOException) {
                    e
                } catch (e: IllegalStateException) {
                    e
                }
            }
        val clip = opened
        // released or switched meanwhile: release() leaves a loading player to this, a prepare() may still run in it
        val current = loading === next
        if (failure != null || clip == null || !current) {
            if (current) release()
            next.release()
            clip?.close()
            if (!current) return
            Log.w(Config.LOGTAG, "unable to play a voice message: ${failure?.javaClass?.simpleName}") // the message names the stored file
            unavailable()
            return
        }
        next.setOnCompletionListener {
            // the platform may report a file damaged in the middle as a normal end
            if (clip.failed) { release(); unavailable(); return@setOnCompletionListener }
            ticker?.cancel()
            abandonFocus()
            mutableState.value = VoicePlayback(uuid, false, 0, it.duration)
            onCompletion(uuid)
        }
        next.setOnSeekCompleteListener {
            if (player !== it) return@setOnSeekCompleteListener
            publish(it, playing = it.isPlaying) // where it landed
            onMoved()
        }
        next.setOnErrorListener { _, _, _ -> release(); unavailable(); true } // a read that failed after prepare(): stop, do not go on polling
        loading = null
        media = clip
        player = next
        // paused while it was loading: it waits for the next tap
        if (!mutableState.value.playing) publish(next, playing = false)
        else if (begin(next)) startTicker(next)
        else return
        onMoved()
    }

    /** Applied at once while playing; otherwise kept for the next resume or start. */
    fun setSpeed(speed: Float) {
        this.speed = speed
        val current = player ?: return
        // a non-zero speed starts a paused, prepared or completed player: only touch a playing one
        if (!current.isPlaying) return
        // a refused speed keeps playing at the old one
        try {
            current.playbackParams = current.playbackParams.setSpeed(speed)
        } catch (e: IllegalStateException) {
            Log.w(Config.LOGTAG, "voice speed refused: ${e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            Log.w(Config.LOGTAG, "voice speed refused: ${e.javaClass.simpleName}")
        }
        publish(current, playing = current.isPlaying) // the position at the change, for the media session
    }

    // setPlaybackParams with a non-zero speed starts the player at that speed; start() then only takes the wake lock
    // of setWakeMode, which the platform acquires in start() alone. False when the player refused (a state or
    // parameters it does not take): then released and [unavailable] called
    private fun begin(current: MediaPlayer): Boolean {
        try {
            current.playbackParams = current.playbackParams.setSpeed(speed)
            current.start()
            return true
        } catch (e: IllegalStateException) {
            Log.w(Config.LOGTAG, "unable to play a voice message: ${e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            Log.w(Config.LOGTAG, "unable to play a voice message: ${e.javaClass.simpleName}")
        }
        release()
        unavailable()
        return false
    }

    fun pause() {
        if (loading != null && mutableState.value.playing) {
            mutableState.value = mutableState.value.copy(playing = false) // load() then does not start it
            abandonFocus()
        }
        val current = player ?: return
        if (current.isPlaying) {
            current.pause()
            ticker?.cancel()
            publish(current, playing = false)
            abandonFocus()
        }
    }

    /** Jumps within the loaded clip; ignored for any other bubble. */
    fun seek(uuid: String, fraction: Float) {
        val current = player ?: return
        seekTo(uuid, (fraction.coerceIn(0f, 1f) * current.duration).toLong())
    }

    /** Jumps to [ms], clamped to the clip; ignored for any other message. The bubble follows at once, [onMoved] on landing. */
    fun seekTo(uuid: String, ms: Long) {
        val current = player ?: return
        if (mutableState.value.uuid != uuid) return
        current.seekTo(ms.coerceIn(0L, current.duration.coerceAtLeast(0).toLong()).toInt())
        publish(current, playing = current.isPlaying)
    }

    /** The 100 ms progress updates; off while no screen shows them (the position is still published on each change). */
    fun setTicking(on: Boolean) {
        ticking = on
        val current = player ?: return
        if (!on) ticker?.cancel() else if (current.isPlaying) startTicker(current)
    }

    fun release() {
        ticker?.cancel()
        if (player != null || loading != null) abandonFocus() // also after an error, when the player no longer counts as playing
        player?.release()
        player = null
        loading = null
        media?.close()
        media = null
        mutableState.value = VoicePlayback()
    }

    private fun startTicker(current: MediaPlayer) {
        ticker?.cancel()
        publish(current, playing = current.isPlaying)
        if (!ticking) return
        ticker =
            scope.launch {
                while (isActive && player === current) {
                    delay(100)
                    publish(current, playing = current.isPlaying)
                }
            }
    }

    private fun publish(current: MediaPlayer, playing: Boolean) {
        mutableState.value =
            mutableState.value.copy(
                playing = playing,
                positionMs = current.currentPosition,
                durationMs = current.duration,
            )
    }
}
