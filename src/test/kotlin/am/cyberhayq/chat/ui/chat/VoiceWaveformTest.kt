package am.cyberhayq.chat.ui.chat

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Telegram's scale for the voice bubble's bars (issue #13). */
class VoiceWaveformTest {
    @Test fun noPeaksGiveNoBars() = assertEquals(0, waveformBars(IntArray(0)).size)

    @Test fun anyLengthGivesAHundredBars() {
        assertEquals(VoiceWaveform.BARS, waveformBars(intArrayOf(1000, 2000, 3000)).size)
        assertEquals(VoiceWaveform.BARS, waveformBars(IntArray(12_345) { it }).size)
    }

    @Test fun aQuietFileIsNotStretched() {
        // under the 2500 floor: 1000 × 31 / 2500
        assertTrue(waveformBars(IntArray(500) { 1000 }).all { it.toInt() == 12 })
    }

    @Test fun aSpikeIsClippedAndSilenceStaysAtTheBottom() {
        val bars = waveformBars(IntArray(1000) { if (it in 500 until 510) 30_000 else 100 })
        assertEquals(VoiceWaveform.MAX, bars[50].toInt())
        assertEquals(1, bars[0].toInt()) // 100 × 31 / 2500
    }

    @Test fun barsFollowTheTimeline() {
        // only the second half is loud: no bar of the first half may show it
        val bars = waveformBars(IntArray(400) { if (it >= 200) 20_000 else 0 })
        assertArrayEquals(ByteArray(50), bars.copyOf(50))
        assertTrue(bars.copyOfRange(50, 100).all { it.toInt() == VoiceWaveform.MAX })
    }
}
