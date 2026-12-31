package am.cyberhayq.chat.ui.viewer

import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaKeyTable
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC
import android.net.Uri
import android.util.LruCache
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.xmpp.Jid
import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, shadows = [VideoThumbnailTest.Retriever::class])
class VideoThumbnailTest {
    private lateinit var service: XmppConnectionService
    private lateinit var file: File

    private class Probe {
        val requests = mutableListOf<String>()
        var releases = 0
        var source: MediaDataSource? = null
        var rejectSource = false
        var full: () -> Bitmap? = { frame(640, 360) }
        /** The frame at any other time than 0; the first one while null. */
        var later: (() -> Bitmap?)? = null
    }

    private companion object {
        var probe = Probe()

        fun frame(w: Int, h: Int, color: Int = Color.BLUE) = Bitmap.createBitmap(IntArray(w * h) { color }, w, h, Bitmap.Config.ARGB_8888)

        /** Black but for lit windows on a twentieth of the picture. */
        fun night() = Bitmap.createBitmap(IntArray(640 * 360) { if (it % 640 < 32) Color.YELLOW else Color.BLACK }, 640, 360, Bitmap.Config.ARGB_8888)
    }

    // Leave the source open as a decoder that rejects it before taking ownership would.
    @Implements(MediaMetadataRetriever::class)
    class Retriever {
        @Implementation fun setDataSource(context: Context, uri: Uri) {
            if (probe.rejectSource) throw IllegalArgumentException()
        }

        @Implementation fun setDataSource(source: MediaDataSource) {
            probe.source = source
            if (probe.rejectSource) throw IllegalArgumentException()
        }

        @Implementation fun getFrameAtTime(time: Long, option: Int): Bitmap? {
            probe.requests += "full($time,$option)"
            return (probe.later?.takeIf { time > 0 } ?: probe.full)()
        }

        @Implementation(minSdk = 27)
        fun getScaledFrameAtTime(time: Long, option: Int, w: Int, h: Int): Bitmap? {
            probe.requests += "scaled($time,$option,${w}x$h)"
            return null
        }

        @Implementation fun release() { probe.releases++ }
    }

    @Before fun start() {
        service = Robolectric.buildService(XmppConnectionService::class.java).get()
        ReflectionHelpers.setField(service, "mBitmapCache", LruCache<String, Bitmap>(4))
        JvmDurable.install()
        val store = EncryptedMediaStore(service.filesDir, service.cacheDir, object : EncryptedMediaStore.KeySource {
            override fun generation() = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"
            override fun read() = MediaKeyTable.Keys(generation(), mapOf(generation() to ByteArray(32)))
        })
        EncryptedMediaStore.install(store)
        file = store.createAttachment(store.attachmentFile("clip.mp4")).run {
            outputStream.write(1)
            commit()
        }
    }

    @After fun stop() {
        probe.source?.close()
        probe = Probe()
        EncryptedMediaStore.install(null)
        JvmDurable.uninstall()
    }

    private fun square() = service.fileBackend.getPreviewForUri(
        Attachment.of(Uri.parse("content://test/clip"), "video/mp4").single(), 90, false)

    private fun thumbnail(): Bitmap {
        val account = Account(Jid.of("me@example.com"), "test")
        val chat = Conversation("chat", account, Jid.of("friend@example.com"), Conversation.MODE_SINGLE)
        val message = Message(chat, "", Message.ENCRYPTION_NONE)
        message.relativeFilePath = Message.StorageLocation(file, false)
        return service.fileBackend.getThumbnail(message, 160, false)
    }

    private fun viewer() = (ViewerImages.decode(file, "video/mp4", 160) as ViewerImage.Still?)?.bitmap

    private fun assertReleased() {
        val expected = if (probe.rejectSource) emptyList() else listOf("full(0,$OPTION_CLOSEST_SYNC)")
        assertEquals(expected, probe.requests)
        assertEquals(1, probe.releases)
    }

    private fun assertClosed() {
        assertReleased()
        val source = checkNotNull(probe.source)
        assertThrows(IOException::class.java) { source.readAt(0, ByteArray(1), 0, 1) }
    }

    private fun assertPreview(bitmap: Bitmap, w: Int, h: Int, background: Int = Color.BLUE) {
        assertEquals(w to h, bitmap.width to bitmap.height)
        assertTrue(bitmap.isMutable)
        assertEquals(background, bitmap.getPixel(0, 0))
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        assertTrue("play overlay", pixels.any { it != background })
    }

    @Test fun uriCropsPortraitFrameToSquare() {
        probe.full = { frame(360, 640) }
        assertPreview(square(), 90, 90)
        assertReleased()
    }

    @Test fun messageFitsLongEdgeAndOverlaysImmutableFrame() {
        assertPreview(thumbnail(), 160, 90)
        assertClosed()
    }

    @Test fun smallImmutableMessageFrameIsNotEnlargedForOverlay() {
        probe.full = { frame(80, 45) }
        assertPreview(thumbnail(), 80, 45)
        assertClosed()
    }

    @Test @Config(sdk = [27]) fun viewerFitsPortraitFrame() {
        probe.full = { frame(360, 640) }
        val bitmap = viewer()!!
        assertEquals(90 to 160, bitmap.width to bitmap.height)
        assertClosed()
    }

    @Test @Config(sdk = [26]) fun legacyViewerFitsFullFrame() {
        val bitmap = viewer()!!
        assertEquals(160 to 90, bitmap.width to bitmap.height)
        assertClosed()
    }

    @Test fun rejectedUriShowsBlackPreview() {
        probe.rejectSource = true
        assertPreview(square(), 90, 90, Color.BLACK)
        assertReleased()
    }

    @Test fun uriDecodeExceptionShowsBlackPreview() {
        probe.full = { throw IllegalStateException() }
        assertPreview(square(), 90, 90, Color.BLACK)
        assertReleased()
    }

    @Test fun nullUriFrameShowsBlackPreview() {
        probe.full = { null }
        assertPreview(square(), 90, 90, Color.BLACK)
        assertReleased()
    }

    @Test fun rejectedMessageSourceShowsBlackPreview() {
        probe.rejectSource = true
        assertPreview(thumbnail(), 160, 160, Color.BLACK)
        assertClosed()
    }

    @Test fun messageDecodeExceptionShowsBlackPreview() {
        probe.full = { throw IllegalStateException() }
        assertPreview(thumbnail(), 160, 160, Color.BLACK)
        assertClosed()
    }

    @Test fun nullMessageFrameShowsBlackPreview() {
        probe.full = { null }
        assertPreview(thumbnail(), 160, 160, Color.BLACK)
        assertClosed()
    }

    @Test fun rejectedViewerSourceReturnsNull() {
        probe.rejectSource = true
        assertNull(viewer())
        assertClosed()
    }

    @Test fun viewerDecodeExceptionReturnsNull() {
        probe.full = { throw IllegalStateException() }
        assertNull(viewer())
        assertClosed()
    }

    @Test fun nullViewerFrameReturnsNull() {
        probe.full = { null }
        assertNull(viewer())
        assertClosed()
    }

    // issue #30: a black first frame says nothing about the video
    private val atOneSecond = listOf("full(0,$OPTION_CLOSEST_SYNC)", "full(1000000,$OPTION_CLOSEST_SYNC)")

    @Test fun aBlackStartShowsTheFrameAtOneSecondInTheChat() {
        probe.full = { frame(640, 360, Color.BLACK) }
        probe.later = { frame(640, 360) }
        assertPreview(thumbnail(), 160, 90)
        assertEquals(atOneSecond, probe.requests)
        assertEquals(1, probe.releases)
    }

    @Test fun aBlackStartShowsTheFrameAtOneSecondInTheViewer() {
        probe.full = { frame(640, 360, Color.BLACK) }
        probe.later = { frame(640, 360) }
        assertEquals(Color.BLUE, viewer()!!.getPixel(0, 0))
    }

    @Test fun aBlackStartShowsTheFrameAtOneSecondInTheSquarePreview() {
        probe.full = { frame(640, 360, Color.BLACK) }
        probe.later = { frame(640, 360) }
        assertPreview(square(), 90, 90)
    }

    @Test fun aNearlyBlackStartCountsAsBlack() {
        probe.full = { frame(640, 360, Color.rgb(12, 12, 12)) }
        probe.later = { frame(640, 360) }
        assertEquals(Color.BLUE, viewer()!!.getPixel(0, 0))
    }

    @Test fun aNightSceneKeepsItsFirstFrame() {
        probe.full = { night() }
        probe.later = { frame(640, 360) }
        assertEquals(Color.YELLOW, viewer()!!.getPixel(0, 0))
        assertReleased()
    }

    @Test fun aVideoDarkThroughoutKeepsItsFirstFrame() {
        probe.full = { frame(640, 360, Color.rgb(12, 12, 12)) }
        probe.later = { frame(640, 360, Color.BLACK) }
        assertEquals(Color.rgb(12, 12, 12), viewer()!!.getPixel(0, 0))
    }

    @Test fun aBlackVideoShorterThanASecondKeepsItsFirstFrame() {
        probe.full = { frame(640, 360, Color.BLACK) }
        probe.later = { null }
        val bitmap = viewer()!!
        assertEquals(160 to 90, bitmap.width to bitmap.height)
    }

    @Test fun aFailureAtOneSecondKeepsTheFirstFrame() {
        probe.full = { frame(640, 360, Color.BLACK) }
        probe.later = { throw IllegalStateException() }
        val bitmap = viewer()!!
        assertEquals(160 to 90, bitmap.width to bitmap.height)
    }
}
