package am.cyberhayq.chat.storage.media

import android.app.Application
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** What a photo or video sent as it is still tells after the copy, and that its picture stays the same. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35])
class MediaMetadataTest {
    private fun copy(bytes: ByteArray) = ByteArrayOutputStream().also { MediaMetadata.copy({ bytes.inputStream() }, it) }.toByteArray()

    private fun ByteArray.text() = String(this, Charsets.ISO_8859_1)
    private fun ByteArray.holds(part: ByteArray) = text().contains(part.text())

    private fun assertNothingTold(bytes: ByteArray) =
        assertFalse("still told: ...${bytes.text().substringAfter(SampleMedia.SECRET).take(30)}", bytes.text().contains(SampleMedia.SECRET))

    private fun assertSamePicture(before: ByteArray, after: ByteArray) {
        fun pixels(bytes: ByteArray) =
            checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)).let { p ->
                IntArray(p.width * p.height).also { p.getPixels(it, 0, p.width, 0, 0, p.width, p.height) }
            }
        assertArrayEquals("the picture changed", pixels(before), pixels(after))
    }

    private fun assertNoExif(bytes: ByteArray) =
        ExifInterface(bytes.inputStream()).run {
            assertNull("the place", latLong)
            assertNull("the phone", getAttribute(ExifInterface.TAG_MODEL))
            assertNull("the time", getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        }

    private fun orientation(bytes: ByteArray) = ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)

    @Test
    fun aPhotoKeepsItsPictureTurnAndColoursOnly() {
        val photo = SampleMedia.jpeg()
        val sent = copy(photo)
        assertNothingTold(sent)
        assertNoExif(sent)
        assertEquals("the turn", ExifInterface.ORIENTATION_ROTATE_90, orientation(sent))
        assertTrue("the colour profile", sent.holds(SampleMedia.icc))
        assertSamePicture(photo, sent)
    }

    @Test
    fun theVideoInsideAMotionPhotoIsNotSent() {
        val sent = copy(SampleMedia.motionPhoto())
        assertNothingTold(sent)
        assertFalse(sent.holds(SampleMedia.videoSamples))
        assertSamePicture(SampleMedia.jpeg(), sent)
    }

    @Test
    fun aPngAndAWebpTellNothing() {
        for (picture in listOf(SampleMedia.png(), SampleMedia.webp())) {
            val sent = copy(picture)
            assertNothingTold(sent)
            assertNoExif(sent)
            assertSamePicture(picture, sent)
        }
    }

    /** Its turn is in the picture's own properties, not in EXIF; the places of all parts must stay. */
    @Test
    fun aHeicTellsNothingAndItsPictureStaysInPlace() {
        val photo = SampleMedia.heic()
        val sent = copy(photo)
        assertNothingTold(sent)
        assertEquals(photo.text().indexOf(SampleMedia.heicImage.text()), sent.text().indexOf(SampleMedia.heicImage.text()))
        assertFalse("the EXIF", sent.holds("MM\u0000*".toByteArray()) || sent.holds("II*\u0000".toByteArray()))
        assertFalse("the video of a motion photo", sent.holds(SampleMedia.videoSamples))
    }

    @Test
    fun aVideoTellsNoPlacePhoneOrTimeAndPlaysTheSame() {
        for (video in listOf(SampleMedia.mp4(), SampleMedia.mp4(headerFirst = true), SampleMedia.mp4(wide = true))) {
            val sent = copy(video)
            assertNothingTold(sent)
            assertFalse("the places' track", sent.holds("camm".toByteArray()))
            assertFalse("a part of a place", sent.text().contains("044.51"))
            for (header in listOf("mvhd", "tkhd", "mdhd")) {
                val times = ByteBuffer.wrap(sent, sent.text().indexOf(header) + 8, 8)
                assertEquals("$header is dated", 0L, times.getLong())
            }
            assertEquals("samples moved", video.text().indexOf(SampleMedia.videoSamples.text()), sent.text().indexOf(SampleMedia.videoSamples.text()))
            assertTrue("the turn", sent.holds(SampleMedia.matrix))
            assertTrue("the picture's track", sent.holds("avc1".toByteArray()))
        }
    }

    /** Some phones write bytes of their own behind the last box, which are no box. */
    @Test
    fun whatAPhoneAddsBehindAVideoIsErased() {
        for (tail in listOf("\u0000\u0000\u0000\u0003abcd", "SEFTabcd", "\u0000\u0000\u0000\u0000abcd", "\u0000\u0000\u0000\u0001abcd\u007F" + "\u00FF".repeat(7))) {
            val video = SampleMedia.mp4() + (tail + SampleMedia.SECRET).toByteArray(Charsets.ISO_8859_1)
            val sent = copy(video)
            assertNothingTold(sent)
            assertEquals(video.size, sent.size)
        }
    }

    @Test
    fun aWebmTellsNothingAndPlaysTheSame() {
        for (video in listOf(SampleMedia.webm(), SampleMedia.webm(sizesKnown = false))) {
            val sent = copy(video)
            assertNothingTold(sent)
            assertFalse("the date", sent.holds(ByteArray(8) { 3 }))
            assertEquals("frames moved", video.text().indexOf(SampleMedia.webmFrames.text()), sent.text().indexOf(SampleMedia.webmFrames.text()))
        }
    }

    /** Guards: documents, music and unknown files go byte for byte. */
    @Test
    fun otherFilesAreNotTouched() {
        for (start in listOf("%PDF-1.7\n", "PK\u0003\u0004", "ID3\u0004", "OggS", "GIF89a", "the wide world", "", "\u00FF")) {
            val file = (start + "/Author (${SampleMedia.SECRET})").toByteArray(Charsets.ISO_8859_1)
            assertArrayEquals(start, file, copy(file))
        }
        assertArrayEquals(ByteArray(0), copy(ByteArray(0)))
        val music = SampleMedia.box("ftyp", "M4A ".toByteArray(), SampleMedia.int(0)) + SampleMedia.box("free", SampleMedia.PLACE.toByteArray())
        assertArrayEquals("m4a", music, copy(music))
    }

    /** A second view is a photo of its own, which must not go missing without a word; a gain map or a preview may. */
    @Test
    fun aPhotoOfSeveralViewsIsRefusedNotCut() {
        assertThrows(MediaMetadata.DamagedMediaException::class.java) { copy(SampleMedia.twoPictures(0x020002)) }
        for (type in listOf(0, 0x010001)) assertSamePicture(SampleMedia.jpeg(), copy(SampleMedia.twoPictures(type)))
    }

    /** Broken off between two boxes, before the list of its tracks: nobody knows what is in it. */
    @Test
    fun aVideoWithoutItsHeaderIsRefused() {
        val video = SampleMedia.mp4()
        assertThrows(MediaMetadata.DamagedMediaException::class.java) { copy(video.copyOf(video.text().indexOf("moov") - 4)) }
    }

    @Test
    fun aTextWithTheNameOfABoxIsNoVideo() {
        for (text in listOf("The moov atom contains movie information.", "The mdat atom contains sample data.", "The ftyp box comes first.", "The wide atom")) {
            assertArrayEquals(text, text.toByteArray(), copy(text.toByteArray()))
        }
        val old = SampleMedia.mp4().let { it.copyOfRange(it.text().indexOf("mdat") - 4, it.size) }
        assertThrows("an old video without a brand is still one", AssertionError::class.java) { assertArrayEquals(old, copy(old)) }
    }

    /** Some apps that share a file give one stream at a time, and a cloud may load the file again for each. */
    @Test
    fun aFileIsOpenedOnceOrTwiceAndNeverTwiceAtATime() {
        val opened = listOf("%PDF-1.7 text".toByteArray(), SampleMedia.jpeg(), SampleMedia.png(), SampleMedia.webp(), SampleMedia.mp4(), SampleMedia.webm()).map { file ->
            var times = 0
            var open = false
            MediaMetadata.copy({
                if (open) throw IOException("one at a time")
                open = true
                times++
                object : java.io.ByteArrayInputStream(file) {
                    override fun close() { open = false }
                }
            }, ByteArrayOutputStream())
            assertFalse("left open", open)
            times
        }
        assertEquals(listOf(1, 1, 1, 1, 2, 2), opened)
    }

    @Test
    fun aDamagedPhotoOrVideoIsRefused() {
        for (file in listOf(SampleMedia.jpeg(), SampleMedia.png(), SampleMedia.webp(), SampleMedia.heic(), SampleMedia.mp4(headerFirst = true))) {
            assertThrows(file.text().take(12), IOException::class.java) { copy(file.copyOf(120)) }
        }
    }
}
