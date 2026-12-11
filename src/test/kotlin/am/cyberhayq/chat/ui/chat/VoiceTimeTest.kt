package am.cyberhayq.chat.ui.chat

import java.text.Bidi
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceTimeTest {
    /** Issue #23: the voice bubble shows "position / total" while playing, like the voice bar. */
    @Test
    fun showsPositionOverTotalWhilePlaying() {
        assertEquals("1:05", voiceTime(0, 65_000, playing = false))
        assertEquals(timePair("0:00", "1:05"), voiceTime(0, 65_000, playing = true))
        assertEquals(timePair("0:12", "1:05"), voiceTime(12_000, 65_000, playing = true))
        // paused midway
        assertEquals(timePair("0:12", "1:05"), voiceTime(12_000, 65_000, playing = false))
        assertEquals("0:12", voiceTime(12_000, 0, playing = true))
    }

    /** The position stays on the left in a right-to-left layout, with Latin and with Arabic-Indic digits. */
    @Test
    fun positionStaysLeftInRightToLeftText() {
        for ((position, total) in listOf("0:12" to "1:05", "٠:١٢" to "١:٠٥")) {
            val text = timePair(position, total)
            // a right-to-left layout: the paragraph direction comes from the text, RTL when it has no strong character
            val visual = visual(text, Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT).replace("‎", "")
            assertEquals("$position / $total", visual)
        }
    }

    private fun visual(text: String, flags: Int): String {
        val bidi = Bidi(text, flags)
        val levels = ByteArray(text.length) { bidi.getLevelAt(it).toByte() }
        val chars: Array<Any> = text.map { it as Any }.toTypedArray()
        Bidi.reorderVisually(levels, 0, chars, 0, chars.size)
        return chars.joinToString("")
    }
}
