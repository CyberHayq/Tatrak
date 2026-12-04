package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.ui.media.mediaDecodeDispatcher
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * The bars of a voice bubble, computed on the receiving side from the stored file (as Signal does:
 * XMPP carries no waveform). Kept in memory only, keyed by message uuid; an empty array marks a file
 * that could not be decoded, so it is not tried again until the app restarts (a transient codec
 * failure is not kept, so the bubble tries again when it is shown next).
 */
object VoiceWaveform {
    const val BARS = 100
    const val MAX = 31 // Telegram's 5-bit range
    // shortcut: longer audio keeps the plain bar, so one file cannot hold a shared decode worker for
    // long; raise it once decoding is measured on a slow phone
    private const val LIMIT_US = 10 * 60 * 1_000_000L
    private val cache = LruCache<String, ByteArray>(256)

    fun cached(uuid: String): ByteArray? = cache.get(uuid)

    suspend fun load(uuid: String, file: File): ByteArray =
        cache.get(uuid)
            ?: withContext(mediaDecodeDispatcher) {
                cache.get(uuid)?.let { return@withContext it } // another bubble of the same message finished first
                val decoded =
                    try {
                        decode(file)
                    } catch (e: CancellationException) {
                        throw e // an IllegalStateException too: a scrolled-away bubble is not a broken file
                    } catch (e: MediaCodec.CodecException) {
                        if (e.isTransient || e.isRecoverable) return@withContext ByteArray(0) // not kept: try again later
                        null
                    } catch (e: IOException) {
                        null
                    } catch (e: IllegalStateException) {
                        null
                    } catch (e: IllegalArgumentException) {
                        null
                    }
                currentCoroutineContext().ensureActive() // an error raised by the cancellation itself is not kept
                (decoded?.let { (peaks, samples) -> waveformBars(peaks, samples) } ?: ByteArray(0)).also { cache.put(uuid, it) }
            }

    /**
     * The peak and the sample count of each decoded PCM buffer, in order; null when the file has no
     * audio, fails its tag, runs past [LIMIT_US] or the decoder stalls before the end.
     */
    private suspend fun decode(file: File): Pair<IntArray, IntArray>? =
        EncryptedMediaStore.get().open(file).use { media ->
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(media.dataSource())
                val track =
                    (0 until extractor.trackCount).firstOrNull {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                    } ?: return null
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > LIMIT_US) return null
                val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec = decoder
                decoder.configure(format, null, null, 0)
                decoder.start()
                var peaks = IntArray(1024)
                var samples = IntArray(1024)
                var count = 0
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var ended = false
                var idle = 0
                while (idle < 100) { // ~2 s without any buffer moving: the decoder stalled
                    currentCoroutineContext().ensureActive()
                    var moved = false
                    if (!inputDone) {
                        val i = decoder.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            moved = true
                            val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val partial = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0
                                decoder.queueInputBuffer(i, 0, size, extractor.sampleTime, if (partial) MediaCodec.BUFFER_FLAG_PARTIAL_FRAME else 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = decoder.dequeueOutputBuffer(info, 10_000)
                    if (o < 0) {
                        idle = if (moved) 0 else idle + 1
                        continue
                    }
                    idle = 0
                    if (info.presentationTimeUs > LIMIT_US) return null
                    if (info.size > 0) {
                        // 16-bit PCM, the decoder default; position and limit already frame the valid data
                        val pcm = decoder.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                        var peak = 0
                        val n = pcm.remaining()
                        while (pcm.hasRemaining()) peak = max(peak, abs(pcm.get().toInt()))
                        if (count == peaks.size) {
                            peaks = peaks.copyOf(count * 2)
                            samples = samples.copyOf(count * 2)
                        }
                        peaks[count] = peak
                        samples[count++] = n
                    }
                    decoder.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        ended = true
                        break
                    }
                }
                if (!ended || media.failed) null else peaks.copyOf(count) to samples.copyOf(count)
            } finally {
                try {
                    codec?.run {
                        try { stop() } catch (e: IllegalStateException) {}
                        release()
                    }
                } finally {
                    extractor.release()
                }
            }
        }
}

/**
 * [VoiceWaveform.BARS] bars of 0..[VoiceWaveform.MAX] from per-buffer [peaks], each buffer spread over
 * the bars its [samples] cover, so bars follow time whatever the decoder's buffer sizes; Telegram's
 * scale (`audio.c` getWaveform): the cap is 1.8 × the mean bar truncated, never below 2500, so a quiet
 * file is not stretched to full height and loud spikes are clipped. Empty for no samples.
 */
internal fun waveformBars(peaks: IntArray, samples: IntArray): ByteArray {
    val total = samples.sumOf { it.toLong() }
    if (total == 0L) return ByteArray(0)
    val bars = IntArray(VoiceWaveform.BARS)
    var position = 0L
    for (i in peaks.indices) {
        if (samples[i] == 0) continue
        val first = (position * VoiceWaveform.BARS / total).toInt()
        position += samples[i]
        val last = ((position * VoiceWaveform.BARS + total - 1) / total - 1).toInt() // every bar whose span it touches
        for (b in first..last) bars[b] = max(bars[b], peaks[i])
    }
    val cap = max(2500, (bars.average() * 1.8).toInt())
    return ByteArray(VoiceWaveform.BARS) { min(VoiceWaveform.MAX, bars[it] * VoiceWaveform.MAX / cap).toByte() }
}
