package eu.siacs.conversations.services

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.crypto.axolotl.AxolotlService
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.parser.MessageParser
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.xmpp.Jid
import im.conversations.android.xml.XmlElementReader
import im.conversations.android.xmpp.model.stanza.Message as Stanza
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** What notifications say about a received file that waits for the user, as one without TLS does. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "en-rUS",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class, DownloadOfferNoticeTest.NoMessageRows::class],
)
class DownloadOfferNoticeTest {
    /** Messages live in the chat only: SQLCipher does not run on the JVM. */
    @Implements(value = DatabaseBackend::class, isInAndroidSdk = false)
    class NoMessageRows {
        @Implementation fun createMessage(message: Message) = Unit
        @Implementation fun updateMessage(message: Message, includeBody: Boolean) = true
        @Implementation fun loadChildren(messages: List<Message>) = Unit
    }

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val friend = Jid.of("friend@example.com")
    private lateinit var service: ReviewFlowsTest.TestService
    private lateinit var chat: Conversation

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        service = ReviewFlowsTest.TestService(app)
        service.databaseBackend = DatabaseBackend.isolated(app, "unused", ByteArray(0))
        service.a.axolotl = object : AxolotlService(service.a, service) {
            override fun processPostponed() = Unit
        }
        service.notificationService.initializeChannels()
        chat = service.chat(service.a, friend)
        chat.contact.setOption(Contact.Options.IN_ROSTER) // trusted: the parser starts its downloads
        assertEquals(true, chat.contact.showInContactList())
    }

    private fun receive(id: String, inner: String) = MessageParser(service, service.a.xmppConnection).accept(
        XmlElementReader.read(
            "<message xmlns='jabber:client' type='chat' id='$id' from='$friend/phone' to='${service.a.jid.asBareJid()}'>$inner</message>",
            Stanza::class.java,
        ),
    )

    private fun stacked(): List<Message> {
        @Suppress("UNCHECKED_CAST")
        val stack = NotificationService::class.java.getDeclaredField("notifications").apply { isAccessible = true }
            .get(service.notificationService) as Map<String, List<Message>>
        return synchronized(stack) { stack.values.flatten() }
    }

    private fun buttons() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
        .filter { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        .flatMap { it.actions.orEmpty().map { action -> action.title.toString() } }

    @Test
    fun aNewFileWithoutTlsIsAnnouncedOnce() {
        receive("m1", "<body>$LINK</body><x xmlns='jabber:x:oob'><url>$LINK</url></x>")
        assertEquals(listOf(LINK), stacked().map { it.body })
        assertEquals(buttons().toString(), 1, buttons().count { it.startsWith("Download") })
    }

    /** With an announced size the message keeps url|size. */
    @Test
    fun aFileOfAKnownSizeHasTheDownloadButton() {
        val message = Message(chat, "$LINK|5000", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { setOob(true); markUnread() }
        chat.add(message)
        service.notificationService.push(message)
        assertEquals(buttons().toString(), 1, buttons().count { it.startsWith("Download") })
    }

    /** The announcement is the message (XEP-0447); its link comes in a stanza of its own. */
    @Test
    fun theLinkOfAnAnnouncedFileIsNoSecondMessage() {
        receive("m1", "<file-sharing xmlns='urn:xmpp:sfs:0' id='f1'><file xmlns='urn:xmpp:file:metadata:0'><name>a.jpg</name></file></file-sharing>")
        assertEquals("the announcement", 1, stacked().size)
        receive(
            "m2",
            "<attach-to xmlns='urn:xmpp:message-attaching:1' id='m1'/><sources xmlns='urn:xmpp:sfs:0' id='f1'>" +
                "<url-data xmlns='http://jabber.org/protocol/url-data' target='$LINK'/></sources>",
        )
        assertEquals("the link is there", LINK, stacked().first().fileParams.url)
        assertEquals(1, stacked().size)
    }

    /** Older history loads as read. */
    @Test
    fun anOldFileWithoutTlsIsNoNews() {
        val old = Message(chat, LINK, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply { setOob(true) }
        chat.add(old)
        assertEquals(true, old.isRead)
        service.httpConnectionManager.createNewDownloadConnection(old)
        assertEquals(emptyList<Message>(), stacked())
    }

    private companion object {
        const val LINK = "http://files.example/photo.jpg"
    }
}
