package eu.siacs.conversations.persistance

import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaKeyTable
import am.cyberhayq.chat.storage.media.SampleMedia
import am.cyberhayq.chat.storage.media.TemporaryMedia
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.Parcel
import android.provider.OpenableColumns
import androidx.preference.PreferenceManager
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.util.Attachment
import java.io.File
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

/** Which of the two switches decides about a photo or video that is sent without compression. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35])
class SentMetadataTest {
    /** What the pickers hand over: a content address with a name and a type. */
    private class Gallery : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = if (uri.lastPathSegment!!.endsWith(".mp4")) "video/mp4" else "image/jpeg"
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(uri.lastPathSegment)) }
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private val generation = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"
    private lateinit var service: XmppConnectionService
    private lateinit var store: EncryptedMediaStore
    private val attachments get() = File(service.filesDir, "attachments")

    @Before
    fun setUp() {
        JvmDurable.install()
        service = Robolectric.buildService(XmppConnectionService::class.java).get()
        store = EncryptedMediaStore(service.filesDir, service.cacheDir, object : EncryptedMediaStore.KeySource {
            override fun generation() = generation
            override fun read() = MediaKeyTable.Keys(generation, mapOf(generation to ByteArray(32)))
        })
        EncryptedMediaStore.install(store)
        attachments.mkdirs()
        ShadowContentResolver.registerProviderInternal("gallery", Gallery().apply { attachInfo(service, null) })
    }

    @After
    fun tearDown() {
        EncryptedMediaStore.install(null)
        JvmDurable.uninstall()
    }

    private fun file(name: String, bytes: ByteArray) = File(service.filesDir, name).apply { writeBytes(bytes) }

    private fun send(file: File, mime: String, chosenAsFile: Boolean): ByteArray {
        val conversation = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Conversational::class.java)) { _, _, _ -> null }
        val message = Message(conversation as Conversational, "", Message.ENCRYPTION_NONE, Message.STATUS_UNSEND)
        val uri = Uri.parse("content://gallery/${file.name}")
        var open = false
        shadowOf(service.contentResolver).registerInputStreamSupplier(uri) { // opened anew every time, but one at a time as some apps do
            if (open) throw java.io.IOException("one at a time")
            open = true
            object : java.io.FileInputStream(file) {
                override fun close() {
                    open = false
                    super.close()
                }
            }
        }
        service.fileBackend.copyFileToPrivateStorage(message, uri, mime, chosenAsFile)
        return store.inputStream(service.fileBackend.getFile(message)).use { it.readBytes() }
    }

    private fun switch(key: String, on: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(service).edit().putBoolean(key, on).commit()

    private fun tells(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1).contains(SampleMedia.SECRET)

    @Test
    fun byDefaultNeitherWayTellsAnything() {
        val photo = file("photo.jpg", SampleMedia.jpeg())
        val video = file("video.mp4", SampleMedia.mp4())
        for (chosenAsFile in listOf(false, true)) {
            assertFalse("photo, as a file: $chosenAsFile", tells(send(photo, "image/jpeg", chosenAsFile)))
            assertFalse("video, as a file: $chosenAsFile", tells(send(video, "video/mp4", chosenAsFile)))
        }
        assertTrue("the user's own file was changed", tells(photo.readBytes()))
    }

    @Test
    fun eachSwitchTurnsOffOnlyItsOwnWay() {
        val photo = file("photo.jpg", SampleMedia.jpeg())
        for ((key, chosenAsFile) in listOf("tatrak_remove_metadata_gallery" to false, "tatrak_remove_metadata_files" to true)) {
            switch(key, false)
            assertArrayEquals("$key: the original", photo.readBytes(), send(photo, "image/jpeg", chosenAsFile))
            assertFalse("$key: the other way", tells(send(photo, "image/jpeg", !chosenAsFile)))
            switch(key, true)
        }
    }

    @Test
    fun aDamagedPhotoIsNotSentUnlessTheSwitchIsOff() {
        val damaged = file("damaged.jpg", SampleMedia.jpeg().copyOf(300))
        assertThrows(FileBackend.FileCopyException::class.java) { send(damaged, "image/jpeg", true) }
        assertEquals("a part is left", 0, attachments.list()!!.size)
        switch("tatrak_remove_metadata_files", false)
        assertArrayEquals(damaged.readBytes(), send(damaged, "image/jpeg", true))
    }

    /** Its draft is encrypted at once, and that file itself is sent when photos are not compressed. */
    @Test
    fun aPhotoFromTheCameraTellsNothing() {
        fun taken() = store.inputStream(checkNotNull(TemporaryMedia.encryptCapture(service, file("IMG.jpg", SampleMedia.jpeg())))).use { it.readBytes() }
        assertFalse(tells(taken()))
        switch("tatrak_remove_metadata_gallery", false)
        assertArrayEquals(SampleMedia.jpeg(), taken())
    }

    /** A gallery video and a chosen file have the same type, so the way is kept with the attachment, also after a process death. */
    @Test
    fun anAttachmentRemembersThatItWasChosenAsAFile() {
        file("video.mp4", SampleMedia.mp4())
        val uri = Uri.parse("content://gallery/video.mp4")
        fun restored(attachment: Attachment): Attachment {
            val parcel = Parcel.obtain()
            try {
                attachment.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                return Attachment.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
        }
        assertTrue(restored(Attachment.ofChosenFile(service, uri).single()).isChosenAsFile)
        assertFalse(restored(Attachment.of(service, listOf(uri), "video/mp4").single()).isChosenAsFile)
    }
}
