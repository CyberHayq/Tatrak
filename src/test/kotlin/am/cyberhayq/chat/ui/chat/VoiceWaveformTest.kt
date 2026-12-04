package am.cyberhayq.chat.ui.chat

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Telegram's scale for the voice bubble's bars (issue #13). */
class VoiceWaveformTest {
    private fun bars(peaks: IntArray) = waveformBars(peaks, IntArray(peaks.size) { 1 })

    @Test fun noPeaksGiveNoBars() = assertEquals(0, bars(IntArray(0)).size)

    @Test fun anyLengthGivesAHundredBars() {
        assertEquals(VoiceWaveform.BARS, bars(intArrayOf(1000, 2000, 3000)).size)
        assertEquals(VoiceWaveform.BARS, bars(IntArray(12_345) { it }).size)
    }

    @Test fun aQuietFileIsNotStretched() {
        // under the 2500 floor: 1000 × 31 / 2500
        assertTrue(bars(IntArray(500) { 1000 }).all { it.toInt() == 12 })
    }

    @Test fun aSpikeIsClippedAndSilenceStaysAtTheBottom() {
        val bars = bars(IntArray(1000) { if (it in 500 until 510) 30_000 else 100 })
        assertEquals(VoiceWaveform.MAX, bars[50].toInt())
        assertEquals(1, bars[0].toInt()) // 100 × 31 / 2500
    }

    @Test fun barsFollowTheTimeline() {
        // only the second half is loud: no bar of the first half may show it
        val bars = bars(IntArray(400) { if (it >= 200) 20_000 else 0 })
        assertArrayEquals(ByteArray(50), bars.copyOf(50))
        assertTrue(bars.copyOfRange(50, 100).all { it.toInt() == VoiceWaveform.MAX })
    }

    @Test fun barsFollowSamplesNotBuffers() {
        // a long quiet buffer, then a short loud one: the loud quarter is at the end, with no gap
        val bars = waveformBars(intArrayOf(0, 20_000), intArrayOf(3000, 1000))
        assertArrayEquals(ByteArray(75), bars.copyOf(75))
        assertTrue(bars.copyOfRange(75, 100).all { it.toInt() == VoiceWaveform.MAX })
        // three buffers spread over all hundred bars
        assertTrue(waveformBars(intArrayOf(5000, 5000, 5000), intArrayOf(1, 1, 1)).all { it > 0 })
    }
}
