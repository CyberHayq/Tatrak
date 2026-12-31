package eu.siacs.conversations.ui

import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaKeyTable
import android.Manifest
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.Transferable
import eu.siacs.conversations.http.HttpConnectionManager
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.services.DownloadOfferNoticeTest
import eu.siacs.conversations.services.MemorizingTrustManager
import eu.siacs.conversations.services.NotificationService
import eu.siacs.conversations.xmpp.Jid
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog

/** A tap on a received file whose link has no TLS asks before anything is fetched. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, SavedMessagesFlowsTest.NoPush::class, DownloadOfferNoticeTest.NoMessageRows::class],
)
class DownloadWithoutTlsTest {
    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).apply { soTimeout = 700 }

    @Before
    fun start() {
        val app = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val service = ReviewFlowsTest.TestService(app)
        ReviewFlowsTest.Host.service = service
        service.databaseBackend = DatabaseBackend.isolated(app, "unused", ByteArray(0))
        JvmDurable.install()
        EncryptedMediaStore.install(EncryptedMediaStore(app.filesDir, app.cacheDir, object : EncryptedMediaStore.KeySource {
            override fun generation() = GENERATION
            override fun read() = MediaKeyTable.Keys(GENERATION, mapOf(GENERATION to ByteArray(32)))
        }, null))
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        service.memorizingTrustManager = MemorizingTrustManager(app, trust.trustManagers[0] as X509TrustManager)
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
    }

    @After
    fun stop() {
        try {
            server.close()
            shadowOf(Looper.getMainLooper()).idle()
            controller.close()
        } finally {
            ReviewFlowsTest.Host.service = null
            EncryptedMediaStore.install(null)
            JvmDurable.uninstall()
        }
    }

    private companion object {
        const val GENERATION = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Whether something connects to the file's server. */
    private fun fetched() = try { server.accept().close(); true } catch (e: java.net.SocketTimeoutException) { false }

    private fun message() = checkNotNull(ReviewFlowsTest.Host.service).chats.single().findMessageWithFileAndUuid(uuid)

    private lateinit var uuid: String

    private fun question() = ShadowDialog.getLatestDialog() as AlertDialog?

    /** Opens the chat with one received file at [url] and taps it. */
    private fun tap(url: String): () -> Unit {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        val chat = service.chat(service.a, Jid.of("friend@example.com"))
        val message = Message(chat, url, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { setOob(true) }
        chat.add(message)
        uuid = message.uuid
        controller.get().switchToConversation(chat)
        val fragments = controller.get().supportFragmentManager
        fragments.executePendingTransactions()
        idle()
        return { (fragments.findFragmentById(R.id.main_fragment) as ChatFragment).download(message.uuid); idle() }
    }

    @Test
    fun aFileWithoutTlsIsFetchedOnlyAfterYes() {
        val download = tap("http://127.0.0.1:${server.localPort}/photo.jpg")
        download()
        assertNotNull("no question", question())
        question()!!.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertNull("a download after a no", message().transferable)
        assertEquals("fetched after a no", false, fetched())
        download()
        question()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals("asked for after a yes", "HEAD /photo.jpg HTTP/1.1", server.accept().use { it.getInputStream().bufferedReader().readLine() })
    }

    /** As the parser starts it. The offer comes from the message itself, so it is there after a restart too. */
    @Test
    fun aFileWithoutTlsIsNotFetchedByItself() {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        val chat = service.chat(service.a, Jid.of("friend@example.com"))
        fun received(url: String) = Message(chat, url, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { setOob(true) }
        val message = received("http://127.0.0.1:${server.localPort}/photo.jpg")
        service.httpConnectionManager.createNewDownloadConnection(message)
        assertEquals(false, fetched())
        assertNull(message.transferable)
        assertEquals(true, message.treatAsDownloadable())
        service.httpConnectionManager.createNewDownloadConnection(received("https://127.0.0.1:${server.localPort}/photo.jpg"))
        assertEquals("with TLS", true, fetched())
    }

    /** The user knows the message: a server that answers late and names a big file makes no news of it. */
    @Test
    fun aBigFileTheUserAskedForIsNoNews() {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        val chat = service.chat(service.a, Jid.of("friend@example.com"))
        chat.contact.setOption(Contact.Options.IN_ROSTER)
        val message = Message(chat, "http://127.0.0.1:${server.localPort}/photo.jpg", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
            .apply { setOob(true) }
        chat.add(message)
        service.httpConnectionManager.createNewDownloadConnection(message, true)
        server.accept().use {
            it.getInputStream().bufferedReader().run { while (readLine().isNotEmpty()) Unit }
            it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1048576\r\n\r\n".toByteArray())
        }
        untilQuiet(3000) { idle() }
        assertEquals("the chat offers it", Transferable.STATUS_OFFER, message.transferable?.status)
        val stack = NotificationService::class.java.getDeclaredField("notifications").apply { isAccessible = true }
            .get(service.notificationService) as Map<*, *>
        assertEquals(emptyMap<Any, Any>(), stack)
    }

    /** Tor protects the way to an onion host; an unreadable link is the downloader's to refuse. */
    @Test
    fun onlyALinkWithoutTlsNeedsTheQuestion() {
        val service = checkNotNull(ReviewFlowsTest.Host.service)
        val chat = service.chat(service.a, Jid.of("friend@example.com"))
        fun without(url: String) = HttpConnectionManager.withoutTls(
            Message(chat, url, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { setOob(true) },
        )
        assertEquals(true, without("http://files.example/a.jpg"))
        assertEquals(true, without("http://files.example/a.jpg|5000"))
        assertEquals(false, without("https://files.example/a.jpg"))
        assertEquals(false, without("http://abc.onion/a.jpg"))
        assertEquals(false, without("not a url"))
    }

    @Test
    fun aFileWithTlsIsFetchedWithoutAQuestion() {
        tap("https://127.0.0.1:${server.localPort}/photo.jpg")()
        assertNull(question())
        assertEquals(true, fetched())
    }
}
