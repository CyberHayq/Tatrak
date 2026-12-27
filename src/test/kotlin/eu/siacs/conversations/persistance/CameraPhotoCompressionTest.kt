package eu.siacs.conversations.persistance

import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaArea
import am.cyberhayq.chat.storage.media.MediaKeyTable
import am.cyberhayq.chat.storage.media.TemporaryMedia
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.services.XmppConnectionService
import java.io.File
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** A photo taken from the chat waits encrypted in the store; sending compresses it like a gallery photo. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35])
class CameraPhotoCompressionTest {
    private val generation = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"
    private lateinit var durable: JvmDurable
    private lateinit var service: XmppConnectionService
    private lateinit var store: EncryptedMediaStore

    @Before
    fun setUp() {
        durable = JvmDurable.install()
        service = Robolectric.buildService(XmppConnectionService::class.java).get()
        store = EncryptedMediaStore(service.filesDir, service.cacheDir, object : EncryptedMediaStore.KeySource {
            override fun generation() = generation
            override fun read() = MediaKeyTable.Keys(generation, mapOf(generation to ByteArray(32)))
        })
        EncryptedMediaStore.install(store)
        File(service.filesDir, "attachments").mkdirs()
    }

    @After
    fun tearDown() {
        EncryptedMediaStore.install(null)
        JvmDurable.uninstall()
    }

    /** What the camera app writes: a sideways picture with its orientation and place. */
    private fun capture(): File {
        val file = File(service.cacheDir, "Camera/capture.jpg").apply { parentFile!!.mkdirs() }
        val picture = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, "${ExifInterface.ORIENTATION_ROTATE_90}")
            setLatLong(40.18, 44.51)
        }.saveAttributes()
        return file
    }

    private fun draft(): File = checkNotNull(TemporaryMedia.encryptCapture(service, capture()))

    private fun message(): Message {
        val conversation = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Conversational::class.java)) { _, _, _ -> null }
        return Message(conversation as Conversational, "", Message.ENCRYPTION_NONE, Message.STATUS_UNSEND)
    }

    private fun send(source: File): File {
        val message = message()
        service.fileBackend.copyImageToPrivateStorage(message, Uri.fromFile(source))
        return service.fileBackend.getFile(message)
    }

    private fun assertSentLikeAGalleryPhoto(sent: File) {
        assertTrue("not encrypted", store.isEncrypted(sent))
        val bytes = store.inputStream(sent).use { it.readBytes() }
        val picture = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        assertEquals("size and orientation", 1440 to 1920, picture.width to picture.height)
        assertNull("the place is sent", ExifInterface(bytes.inputStream()).latLong)
    }

    @Test
    fun aPhotoFromTheCameraIsCompressedAndSentWithoutItsPlace() {
        assertSentLikeAGalleryPhoto(send(draft()))
    }

    @Test
    fun theDraftIsReplacedByANewFileAndDeleted() {
        val draft = draft()
        val sent = send(draft)
        assertNotEquals("written over the draft", draft.name, sent.name)
        assertTrue(sent.exists())
        assertFalse("the draft is left", draft.exists())
    }

    @Test
    fun aFailedWriteKeepsTheDraft() {
        val draft = draft()
        durable.stopBefore = "rename"
        assertThrows(FileBackend.FileCopyException::class.java) { send(draft) }
        durable.stopBefore = null
        assertTrue("the photo is lost", draft.exists())
        assertSentLikeAGalleryPhoto(send(draft)) // Send again
    }

    /** A long screenshot that was drawn on waits in the store too; compressed to 1920 it could not be read. */
    @Test
    fun aVeryLongStoredPictureIsRecognised() {
        fun stored(width: Int, height: Int): Uri {
            val writer = store.createAttachment(store.attachmentFile("picture.jpg"))
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, writer.outputStream)
            return Uri.fromFile(writer.commit())
        }
        assertFalse(service.fileBackend.unusualBounds(stored(300, 400)))
        assertTrue(service.fileBackend.unusualBounds(stored(300, 3000)))
    }

    /** Only an unsent draft goes with its compressed copy, never a file the store keeps for something else. */
    @Test
    fun aStickerIsNeverDeleted() {
        val writer = store.create(MediaArea.STICKERS, "pack/one.webp")
        Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            .compress(Bitmap.CompressFormat.JPEG, 90, writer.outputStream)
        val sticker = writer.commit()
        send(sticker)
        assertTrue(sticker.exists())
    }

    /** Guards what works today: a capture that could not be encrypted, and a picture that is sent as a file. */
    @Test
    fun aPlainCaptureIsStillCompressedAndDeleted() {
        val plain = capture()
        assertSentLikeAGalleryPhoto(send(plain))
        assertFalse(plain.exists())
    }

    @Test
    fun aTransparentPictureIsStillLeftForSendingAsAFile() {
        val writer = store.createAttachment(store.attachmentFile("drawing.png"))
        Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, writer.outputStream)
        val picture = writer.commit()
        assertThrows(FileBackend.ImageCompressionException::class.java) { send(picture) }
        assertTrue(picture.exists())
    }
}
