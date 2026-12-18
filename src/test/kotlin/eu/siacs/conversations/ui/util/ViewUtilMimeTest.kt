package eu.siacs.conversations.ui.util

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** Issue #30: a video stored without a known extension still opens in the app's own viewer. */
class ViewUtilMimeTest {

    @Test
    fun theStoredExtensionWinsWithoutLookingUpTheName() {
        assertEquals("video/mp4", ViewUtil.mimeOf(File("tatrak_1_abc.mp4")) { fail("no lookup"); "clip.mkv" })
    }

    @Test
    fun aFileWithoutExtensionTakesTheAnnouncedName() {
        assertEquals("video/x-matroska", ViewUtil.mimeOf(File("tatrak_1_abc")) { "Holiday clip.MKV" })
        assertEquals("video/mp4", ViewUtil.mimeOf(File("tatrak_1_abc.bin")) { "clip.mp4" })
    }

    @Test
    fun theNameIsAFileNameNotAUrl() {
        assertEquals("video/mp4", ViewUtil.mimeOf(File("tatrak_1_abc")) { "Holiday #1.mp4" })
        assertEquals("video/mp4", ViewUtil.mimeOf(File("tatrak_1_abc")) { "What?.mp4" })
        assertEquals(null, ViewUtil.mimeOf(File("tatrak_1_abc")) { "clip.mp4#part" })
    }

    @Test
    fun anEncryptedNameIsNotAVideo() {
        assertEquals("application/pgp-signature", ViewUtil.mimeOf(File("tatrak_1_abc")) { "clip.mp4.pgp" })
    }

    @Test
    fun noNameKeepsTheUnknownType() {
        assertEquals("", ViewUtil.mimeOf(File("tatrak_1_abc")) { null })
        assertEquals(null, ViewUtil.mimeOf(File("tatrak_1_abc")) { "clip" })
    }

    @Test
    fun vobIsVideo() {
        assertEquals("video/mpeg", ViewUtil.mimeOf(File("tatrak_1_abc.VOB"), null))
    }
}
