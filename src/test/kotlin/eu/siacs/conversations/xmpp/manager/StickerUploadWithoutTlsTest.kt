package eu.siacs.conversations.xmpp.manager

import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaKeyTable
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import eu.siacs.conversations.services.MemorizingTrustManager
import eu.siacs.conversations.ui.ReviewFlowsTest
import im.conversations.android.xmpp.model.upload.purpose.Purpose
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from

/** Sticker packs are HTTPS only, their upload included: nothing goes out when the server names an address without TLS. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class StickerUploadWithoutTlsTest {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).apply { soTimeout = 700 }
    private lateinit var service: ReviewFlowsTest.TestService
    private lateinit var file: File

    @Before
    fun start() {
        val app = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
        JvmDurable.install()
        EncryptedMediaStore.install(EncryptedMediaStore(app.filesDir, app.cacheDir, object : EncryptedMediaStore.KeySource {
            override fun generation() = GENERATION
            override fun read() = MediaKeyTable.Keys(GENERATION, mapOf(GENERATION to ByteArray(32)))
        }, null))
        service = ReviewFlowsTest.TestService(app)
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        service.memorizingTrustManager = MemorizingTrustManager(app, trust.trustManagers[0] as X509TrustManager)
        file = File(app.cacheDir, "pack.json").apply { writeText("[]") }
    }

    @After
    fun stop() {
        server.close()
        EncryptedMediaStore.install(null)
        JvmDurable.uninstall()
    }

    private companion object {
        const val GENERATION = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"
    }

    /** Whether the upload to [put], to be fetched from [get], reaches the server, and how it fails. */
    private fun upload(put: String, get: String): Pair<Boolean, Throwable?> {
        val slot = ReflectionHelpers.callConstructor(
            HttpUploadManager.Slot::class.java,
            from(HttpUrl::class.java, put.toHttpUrl()), from(HttpUrl::class.java, get.toHttpUrl()), from(Headers::class.java, Headers.headersOf()),
        )
        val manager = object : HttpUploadManager(service, service.a.xmppConnection) {
            override fun request(filename: String, mime: String, size: Long, purpose: Purpose?) = Futures.immediateFuture(slot)
        }
        val upload = manager.uploadSticker(file, "application/json")
        val reached = try { server.accept().close(); true } catch (e: SocketTimeoutException) { false }
        return reached to runCatching { upload.get(5, TimeUnit.SECONDS) }.exceptionOrNull()?.cause
    }

    private fun assertRefused(upload: Pair<Boolean, Throwable?>) {
        assertEquals("sent", false, upload.first)
        assertEquals(HttpUploadManager.WithoutTls::class.java, upload.second?.javaClass)
    }

    private val port get() = server.localPort

    @Test
    fun nothingIsSentToAnAddressWithoutTls() = assertRefused(upload("http://127.0.0.1:$port/pack.json", "https://files.example/pack.json"))

    /** Others would get a link that they do not open as a pack. */
    @Test
    fun nothingIsSentWhenTheLinkIsWithoutTls() = assertRefused(upload("https://127.0.0.1:$port/pack.json", "http://files.example/pack.json"))

    @Test
    fun withTlsTheUploadStarts() =
        assertEquals(true, upload("https://127.0.0.1:$port/pack.json", "https://files.example/pack.json").first)
}
