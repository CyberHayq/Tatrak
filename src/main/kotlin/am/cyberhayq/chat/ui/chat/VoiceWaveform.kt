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
 * that could not be decoded, so it is not tried again until the app restarts.
 */
object VoiceWaveform {
    const val BARS = 100
    const val MAX = 31 // Telegram's 5-bit range
    private val cache = LruCache<String, ByteArray>(256)

    fun cached(uuid: String): ByteArray? = cache.get(uuid)

    suspend fun load(uuid: String, file: File): ByteArray =
        cache.get(uuid)
            ?: withContext(mediaDecodeDispatcher) {
                val peaks =
                    try {
                        peaks(file)
                    } catch (e: CancellationException) {
                        throw e // an IllegalStateException too: a scrolled-away bubble is not a broken file
                    } catch (e: IOException) {
                        null
                    } catch (e: IllegalStateException) {
                        null // MediaCodec.CodecException
                    } catch (e: IllegalArgumentException) {
                        null
                    }
                waveformBars(peaks ?: IntArray(0)).also { cache.put(uuid, it) }
            }

    /** The peak of each decoded PCM buffer, in order; null when the file has no audio or fails its tag. */
    private suspend fun peaks(file: File): IntArray? {
        val media = EncryptedMediaStore.get().open(file)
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
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            var out = IntArray(1024)
            var count = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            while (idle < 100) { // a decoder that never signals the end gives up after ~1 s of silence
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val i = decoder.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = decoder.dequeueOutputBuffer(info, 10_000)
                if (o < 0) {
                    if (inputDone) idle++
                    continue
                }
                idle = 0
                if (info.size > 0) {
                    // 16-bit PCM, the decoder default; position and limit already frame the valid data
                    val pcm = decoder.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    var peak = 0
                    while (pcm.hasRemaining()) peak = max(peak, abs(pcm.get().toInt()))
                    if (count == out.size) out = out.copyOf(count * 2)
                    out[count++] = peak
                }
                decoder.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return if (media.failed) null else out.copyOf(count)
        } finally {
            codec?.run {
                try { stop() } catch (e: IllegalStateException) {}
                release()
            }
            extractor.release()
            media.close()
        }
    }
}

/**
 * [VoiceWaveform.BARS] bars of 0..[VoiceWaveform.MAX] from per-buffer [peaks]; Telegram's scale
 * (`audio.c` getWaveform): the cap is 1.8 × the mean bar, never below 2500, so a quiet file is not
 * stretched to full height and loud spikes are clipped. Empty for no peaks.
 */
internal fun waveformBars(peaks: IntArray): ByteArray {
    if (peaks.isEmpty()) return ByteArray(0)
    val n = peaks.size
    val bars =
        IntArray(VoiceWaveform.BARS) { b ->
            val from = b * n / VoiceWaveform.BARS
            val to = max((b + 1) * n / VoiceWaveform.BARS, from + 1)
            (from until to).maxOf { peaks[it] }
        }
    val cap = max(2500f, bars.average().toFloat() * 1.8f)
    return ByteArray(VoiceWaveform.BARS) { min(VoiceWaveform.MAX.toFloat(), bars[it] * VoiceWaveform.MAX / cap).toInt().toByte() }
}
