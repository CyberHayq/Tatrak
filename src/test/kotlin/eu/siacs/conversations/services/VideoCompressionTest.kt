package eu.siacs.conversations.services

import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaKeyTable
import am.cyberhayq.chat.storage.media.MediaProvider
import am.cyberhayq.chat.ui.chat.ChatSnapshot
import am.cyberhayq.chat.ui.chat.FormattedTextCache
import am.cyberhayq.chat.ui.chat.MentionTracker
import am.cyberhayq.chat.ui.chat.MessageItem
import am.cyberhayq.chat.ui.chat.SnapshotParams
import am.cyberhayq.chat.ui.chat.TextPalette
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.ListenableFuture
import com.otaliastudios.transcoder.Transcoder
import com.otaliastudios.transcoder.TranscoderListener
import com.otaliastudios.transcoder.TranscoderOptions
import eu.siacs.conversations.Conversations
import eu.siacs.conversations.R
import eu.siacs.conversations.crypto.axolotl.AxolotlService
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.utils.MimeUtils
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** A video is in the chat while it is compressed, before it is a message (issue #33). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = VideoCompressionTest.TestApp::class,
    sdk = [35],
    shadows = [VideoCompressionTest.FakeTranscoder::class, VideoCompressionTest.Store::class, VideoCompressionTest.NoAxolotlStore::class, VideoCompressionTest.NoPushRenewal::class, VideoCompressionTest.OnlyVideos::class],
)
class VideoCompressionTest {
    class TestApp : Conversations() {
        override fun onCreate() = Unit
    }

    @Implements(value = AxolotlService::class, isInAndroidSdk = false)
    class NoAxolotlStore {
        @Implementation fun __constructor__(account: Account, service: XmppConnectionService) = Unit
    }

    @Implements(value = UnifiedPushBroker::class, isInAndroidSdk = false)
    class NoPushRenewal {
        @Implementation fun __constructor__(service: XmppConnectionService) = Unit
    }

    /** The JVM's List.of refuses to look for null, which the app's build for Android allows. */
    @Implements(value = MimeUtils::class, isInAndroidSdk = false)
    class OnlyVideos {
        companion object {
            @JvmStatic @Implementation fun guessMimeTypeFromUri(context: Context, uri: Uri): String = "video/mp4"
        }
    }

    /** The library's thread and codecs: the test says how far a compression is. */
    class Job(val listener: TranscoderListener) : CompletableFuture<Void>() {
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = (!isDone && super.cancel(true)).also { if (it) listener.onTranscodeCanceled() }
    }

    @Implements(value = Transcoder::class, isInAndroidSdk = false)
    class FakeTranscoder {
        @Implementation fun transcode(options: TranscoderOptions): Future<Void> = Job(options.listener).also { jobs += it }

        companion object {
            val jobs = CopyOnWriteArrayList<Job>()
        }
    }

    /** The gallery: content URIs with a name and a size. */
    class Videos : ContentProvider() {
        private fun file(uri: Uri) = File(context!!.cacheDir, uri.lastPathSegment!!)

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?) =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>(file(uri).name, file(uri).length())) }

        override fun getType(uri: Uri) = "video/mp4"

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    class TestAccount : Account(Jid.of("alice@example.com"), "fixture") {
        override fun isOnlineAndConnected() = false
    }

    /** The rows written, without SQLCipher. */
    @Implements(value = DatabaseBackend::class, isInAndroidSdk = false)
    class Store {
        @Implementation fun createMessage(message: Message) {
            stored += message.uuid
        }

        @Implementation fun getIndividualMessage(uuid: String): Message? = known.firstOrNull { it.uuid == uuid }

        companion object {
            val stored = CopyOnWriteArrayList<String>()
            val known = CopyOnWriteArrayList<Message>()
            private val backend by lazy { DatabaseBackend.isolated(ApplicationProvider.getApplicationContext(), "unused", ByteArray(0)) }

            @JvmStatic @Implementation fun getInstance(context: Context): DatabaseBackend = backend
        }
    }

    class TestFiles(service: XmppConnectionService) : FileBackend(service) {
        @Volatile var full = false
        @Volatile var whileMeasured: (Message) -> Unit = {}

        override fun updateFileParams(message: Message) {
            whileMeasured(message)
            super.updateFileParams(message)
        }

        override fun copyFileToPrivateStorage(message: Message, uri: Uri, type: String?, chosenAsFile: Boolean) {
            if (full) throw ReflectionHelpers.callConstructor(FileCopyException::class.java, ClassParameter.from(Int::class.javaPrimitiveType, R.string.error_out_of_memory))
            super.copyFileToPrivateStorage(message, uri, type, chosenAsFile)
        }
    }

    class TestService(context: Context) : XmppConnectionService() {
        val account = TestAccount()
        val files: TestFiles

        init {
            attachBaseContext(context)
            account.xmppConnection = XmppConnection(account, this)
            databaseBackend = DatabaseBackend.isolated(context, "unused", ByteArray(0))
            files = TestFiles(this)
        }

        override fun getAccounts(): List<Account> = listOf(account)

        override fun getFileBackend(): FileBackend = files

        private val bitmaps = LruCache<String, Bitmap>(1_000_000)

        override fun getBitmapCache() = bitmaps

        @Volatile var refreshes = 0

        override fun updateConversationUi() {
            refreshes++
            super.updateConversationUi()
        }
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var service: TestService
    private lateinit var chat: Conversation
    private val jobs get() = FakeTranscoder.jobs
    private val attached = ArrayList<ListenableFuture<Void>>()

    @Before
    fun start() {
        JvmDurable.install()
        jobs.clear()
        Store.stored.clear()
        Store.known.clear()
        service = TestService(app)
        EncryptedMediaStore.install(
            EncryptedMediaStore(app.filesDir, app.cacheDir, object : EncryptedMediaStore.KeySource {
                override fun generation() = GENERATION

                override fun read() = MediaKeyTable.Keys(GENERATION, mapOf(GENERATION to ByteArray(32)))
            }, null),
        )
        File(app.filesDir, "attachments").mkdirs()
        Robolectric.setupContentProvider(Videos::class.java, "test.videos")
        chat = chat("friend@example.com")
    }

    @After
    fun stop() {
        // the queue of compressions outlives a test
        until("end of all") {
            jobs.forEach { it.cancel(true) }
            attached.all { it.isDone }
        }
        EncryptedMediaStore.install(null)
        JvmDurable.uninstall()
    }

    private fun chat(jid: String) =
        object : Conversation(jid, service.account, Jid.of(jid), MODE_SINGLE) {
            override fun getNextEncryption() = Message.ENCRYPTION_NONE
        }

    private fun video(name: String): Uri {
        File(app.cacheDir, "$name.mp4").writeBytes(ByteArray(SIZE))
        return Uri.parse("content://test.videos/$name.mp4")
    }

    private fun attach(name: String, to: Conversation = chat): ListenableFuture<Void> =
        service.attachFileToConversation(to, video(name), "video/mp4", false).also { attached += it }

    /** Waits for the attach threads; the listeners run on the main thread. */
    private fun until(what: String, met: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!met()) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("no $what", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun rows(of: Conversation = chat): List<MessageItem> =
        ChatSnapshot.build(app, service, of, SnapshotParams(TextPalette(0, 0, 0, 0, 0, 0), null, 48, true, 0, false, MentionTracker()), FormattedTextCache())
            .items.filterIsInstance<MessageItem>()

    private val temporary get() = File(app.cacheDir, "tatrak_transcode").listFiles().orEmpty().toList()

    private fun Job.finish(size: Int = SIZE / 10, file: File = temporary.single()) {
        file.writeBytes(ByteArray(size))
        listener.onTranscodeCompleted(Transcoder.SUCCESS_TRANSCODED)
        complete(null)
    }

    private fun assertCancelled(sent: ListenableFuture<Void>) {
        until("end") { sent.isDone }
        val failure = assertThrows(ExecutionException::class.java) { sent.get() }
        assertNull("no toast for one's own cancel", failure.cause?.message)
    }

    @Test
    fun theVideoIsInTheChatAtOnceAndItsPercentGrows() {
        attach("a")
        until("compression") { jobs.size == 1 }
        until("row") { rows().size == 1 }
        jobs[0].listener.onTranscodeProgress(0.4)
        assertEquals("Compressing 40%", rows().single().statusText)
        assertEquals(40, rows().single().run { media?.progress ?: file?.progress })
        jobs[0].listener.onTranscodeProgress(0.7)
        assertEquals("Compressing 70%", rows().single().statusText)
        assertTrue(rows().single().isOutgoing)
        assertEquals("not a message yet", 0, chat.countMessages())
        assertTrue(Store.stored.isEmpty())
    }

    @Test
    fun theCompressedVideoIsOneMessageInThePlaceOfItsRow() {
        val sent = attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        val row = rows().single().key
        // written while the video was compressed: below it before and after
        val later = Message(chat, "later", Message.ENCRYPTION_NONE).apply { setTime(System.currentTimeMillis() + 5_000) }
        service.sendMessage(later)
        assertEquals(listOf(later.uuid, row), rows().map { it.key })
        jobs[0].finish()
        until("sent") { sent.isDone }
        assertEquals(listOf(later.uuid, row), rows().map { it.key })
        assertEquals(listOf(later.uuid, row), Store.stored)
        assertNull(rows().last().statusText)
        assertEquals((SIZE / 10).toLong(), chat.findMessageWithUuid(row)!!.fileParams.size)
        assertTrue(temporary.isEmpty())
    }

    @Test
    fun aCancelledVideoIsNotSentAndLeavesNothing() {
        val sent = attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        jobs[0].listener.onTranscodeProgress(0.4)
        service.cancelVideoCompression(rows().single().key)
        assertTrue(rows().isEmpty())
        assertCancelled(sent)
        assertTrue(jobs[0].isCancelled)
        assertTrue(Store.stored.isEmpty())
        assertTrue(temporary.isEmpty())
        assertTrue(File(app.filesDir, "attachments").walk().none { it.isFile })
        assertTrue("the original stays", File(app.cacheDir, "a.mp4").exists())
    }

    @Test
    fun aFailedCompressionSendsTheOriginal() {
        val sent = attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        val row = rows().single().key
        jobs[0].listener.onTranscodeFailed(RuntimeException("no codec"))
        jobs[0].complete(null)
        until("sent") { sent.isDone }
        assertEquals(listOf(row), rows().map { it.key })
        assertEquals(SIZE.toLong(), chat.findMessageWithUuid(row)!!.fileParams.size)
    }

    @Test
    fun withoutSpaceTheRowGoesAndTheErrorIsReported() {
        val sent = attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        service.files.full = true
        jobs[0].finish()
        until("end") { sent.isDone }
        assertTrue(assertThrows(ExecutionException::class.java) { sent.get() }.cause is FileBackend.FileCopyException)
        assertTrue(rows().isEmpty())
        assertTrue(Store.stored.isEmpty())
    }

    @Test
    fun theRowIsOnlyInItsChatAndStillThereAfterComingBack() {
        attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        jobs[0].listener.onTranscodeProgress(0.4)
        assertTrue(rows(chat("other@example.com")).isEmpty())
        assertEquals("Compressing 40%", rows().single().statusText)
    }

    @Test
    fun severalVideosWaitForTheirTurnAndOneCancelLeavesTheOthers() {
        val sent = listOf("a", "b", "c").map(::attach)
        until("rows") { jobs.size == 1 && rows().size == 3 }
        val (c, b, a) = rows()
        jobs[0].listener.onTranscodeProgress(0.4)
        assertEquals(listOf("waiting…", "waiting…", "Compressing 40%"), rows().map { it.statusText })
        service.cancelVideoCompression(b.key)
        assertEquals(listOf(c.key, a.key), rows().map { it.key })
        jobs[0].finish()
        until("the third") { jobs.size == 2 }
        assertCancelled(sent[1])
        jobs[1].finish()
        until("sent") { sent[0].isDone && sent[2].isDone }
        assertEquals(listOf(c.key, a.key), rows().map { it.key })
        assertEquals(listOf(a.key, c.key), Store.stored)
    }

    @Test
    fun withoutNetworkTheCompressedVideoWaitsForSending() {
        // the account is offline in every test here
        val sent = attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        jobs[0].finish()
        until("sent") { sent.isDone }
        val message = chat.findMessageWithUuid(rows().single().key)!!
        assertEquals(Message.STATUS_WAITING, message.status)
        assertFalse(service.files.getFile(message).length() == 0L)
    }

    /** A forward uses the stored file of the first message: that file is not the forward's to delete. */
    @Test
    fun aCancelledForwardLeavesTheFileOfTheFirstMessage() {
        val sent = attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        // large enough to be compressed once more
        jobs[0].finish(SIZE - 1)
        until("sent") { sent.isDone }
        val first = chat.findMessageWithUuid(rows().single().key)!!
        val file = service.files.getFile(first)
        Store.known += first
        val shared = FileBackend.getUriForFile(app, file).buildUpon().appendQueryParameter("uuid", first.uuid).build()
        service.files.whileMeasured = { if (it.uuid != first.uuid) service.cancelVideoCompression(it.uuid) }
        val other = chat("other@example.com")
        Robolectric.buildContentProvider(MediaProvider::class.java).create(
            ProviderInfo().apply { authority = MediaProvider.authority(app); grantUriPermissions = true },
        )
        val forward = service.attachFileToConversation(other, shared, "video/mp4", false).also { attached += it }
        assertCancelled(forward)
        assertTrue(rows(other).isEmpty())
        assertTrue("the first message still has its video", file.exists())
    }

    /** One file of an album is ready, the next is compressed: the ready one has nothing left to cancel. */
    @Test
    fun aReadyVideoOfAnAlbumLosesItsCrossAtOnce() {
        val prepared = listOf("a", "b").map { service.prepareFileMessage(chat, video(it), "video/mp4", false) }
        until("rows") { jobs.size == 1 && rows().size == 2 }
        val a = rows().last().key
        val before = service.refreshes
        jobs[0].finish()
        until("the first") { prepared[0].isDone }
        assertTrue("the chat is told", service.refreshes > before)
        val ready = rows().last()
        assertEquals(a, ready.key)
        assertTrue("still not a message", ready.compressing)
        assertEquals("nothing runs, so no cross", -1, ready.run { media?.progress ?: file?.progress })
        jobs.last().cancel(true)
        until("the second") { jobs.forEach { it.cancel(true) }; prepared[1].isDone }
    }

    @Test
    fun aVideoOfARemovedAccountIsNotCompressedFurther() {
        val sent = attach("a")
        until("row") { jobs.size == 1 && rows().size == 1 }
        service.cancelVideoCompressions(service.account)
        assertCancelled(sent)
        assertTrue(Store.stored.isEmpty())
        assertTrue(File(app.filesDir, "attachments").walk().none { it.isFile })
    }

    /** Else the black stand-in would stay after the stored video can be read. */
    @Test
    fun thePictureOfAnUnreadableVideoIsNotKept() {
        val message = Message(chat, "", Message.ENCRYPTION_NONE)
        service.files.getVideoThumbnail(message, Uri.parse("content://test.videos/none.mp4"), 48)
        assertNull(service.bitmapCache.get(message.uuid))
    }

    private companion object {
        const val GENERATION = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"
        // above auto_accept_filesize, so it is compressed
        const val SIZE = 2_000_000
    }
}
