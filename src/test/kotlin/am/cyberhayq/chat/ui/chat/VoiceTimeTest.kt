package am.cyberhayq.chat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceTimeTest {
    /** Issue #23: the voice bubble shows "position / total" while playing, like the voice bar. */
    @Test
    fun showsPositionOverTotalWhilePlaying() {
        assertEquals("1:05", voiceTime(0, 65_000))
        assertEquals("0:12 / 1:05", voiceTime(12_000, 65_000))
        assertEquals("0:12", voiceTime(12_000, 0))
    }
}
