package am.cyberhayq.chat.ui.chat

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.Transferable
import eu.siacs.conversations.entities.TransferablePlaceholder
import eu.siacs.conversations.services.XmppConnectionService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Tatrak: a caption shows under its attachment in every state of the attachment. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class CaptionSnapshotTest {

    // without a connection there is no roster, so the chat's encryption is given here
    private val conversation = object : Conversation(
        "c1", "Alice", null, "a1", eu.siacs.conversations.xmpp.Jid.of("alice@example.com"), 0, Conversation.STATUS_AVAILABLE,
        Conversational.MODE_SINGLE, Conversation.Attributes.parse(null),
    ) {
        override fun getNextEncryption() = Message.ENCRYPTION_NONE
    }.apply { account = eu.siacs.conversations.entities.Account(eu.siacs.conversations.xmpp.Jid.of("tester@example.com"), "secret") }

    private fun attachment(uuid: String, caption: String? = "look at this", status: Int = Message.STATUS_RECEIVED): Message =
        Message(conversation, "https://up.example.com/$uuid.jpg|1000|640|480", Message.ENCRYPTION_NONE, status).apply {
            this.uuid = uuid
            type = Message.TYPE_IMAGE
            this.caption = caption
        }

    private fun items(vararg messages: Message): Map<String, MessageItem> {
        val params = SnapshotParams(TextPalette(0, 0, 0, 0, 0, 0), null, 48, true, 0, false, MentionTracker())
        return ChatSnapshot.items(ApplicationProvider.getApplicationContext(), XmppConnectionService(), conversation, params, messages.toList())
            .filterIsInstance<MessageItem>().associateBy { it.key }
    }

    @Test
    fun captionShowsInEveryAttachmentState() {
        val shown = attachment("shown")
        // the local file is gone
        val missing = attachment("missing").apply { isDeleted = true }
        val downloading = attachment("downloading").apply {
            type = Message.TYPE_TEXT // HttpDownloadConnection.init, until the download ends
            setOob(true)
            transferable = TransferablePlaceholder(Transferable.STATUS_DOWNLOADING)
        }
        val cancelled = attachment("cancelled").apply {
            type = Message.TYPE_TEXT
            setOob(true)
            transferable = TransferablePlaceholder(Transferable.STATUS_CANCELLED)
        }
        val failed = attachment("failed").apply {
            type = Message.TYPE_TEXT
            setOob(true)
            transferable = TransferablePlaceholder(Transferable.STATUS_FAILED)
        }
        val plain = attachment("plain", caption = null)
        val items = items(shown, missing, downloading, cancelled, failed, plain)
        for (key in listOf("shown", "missing", "downloading", "cancelled", "failed")) {
            assertEquals(key, "look at this", items.getValue(key).caption?.text)
        }
        assertEquals(MessageKind.IMAGE, items.getValue("shown").kind)
        assertNull(items.getValue("plain").caption)
    }

    @Test
    fun aPdfWithAPreviewIsAFileRowInAnAlbum() {
        val pdf = Message(conversation, "https://up.example.com/doc.pdf|2000|595|842", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply {
            uuid = "pdf"
            type = Message.TYPE_FILE
            // downloaded: the type comes from the stored file's name
            setRelativeFilePath(Message.StorageLocation(java.io.File("doc.pdf"), false))
        }
        val album = attachment("album").apply { setChildren(listOf(pdf)) }
        val files = items(album).getValue("album").files
        assertNotNull(files[0].media)
        assertNull(files[1].media)
        assertNotNull(files[1].file)
    }

    @Test
    fun anAnnouncedFileWaitsForItsSenderWithoutATap() {
        // XEP-0447 example 7: the announce named the file, its source has not come yet
        val pending = Message(conversation, "", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply {
            uuid = "pending"
            sfsId = "f2"
            fileName = "contract.pdf"
        }
        val album = attachment("album", caption = null).apply { setChildren(listOf(pending)) }
        val row = items(album).getValue("album").files[1]
        assertEquals(MessageKind.INFO, row.kind)
        assertEquals("contract.pdf", row.file?.title)
        assertEquals("Waiting for the sender", row.file?.subtitle)
        // alone it reads as a line of text
        assertEquals("contract.pdf: waiting for the sender", items(pending).getValue("pending").text.text)
    }

    @Test
    fun anErasedAttachmentShowsNoCaption() {
        val retracted = attachment("retracted").apply { eraseContent() }
        assertNull(items(retracted).getValue("retracted").caption)
    }

    @Test
    fun aReplyToAnInvalidJidFallsBackToTheReplyLabel() {
        fun reply(uuid: String, to: String) =
            Message(conversation, "> quoted\nanswer", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply {
                this.uuid = uuid
                replyTo = eu.siacs.conversations.entities.ReplyTo("missing-parent", to, 0, 9)
            }
        val result = items(reply("invalid", "@@@"), reply("valid", "room@conference.example.com/Bob"))
        assertEquals("Reply", result.getValue("invalid").reply?.name)
        assertEquals("quoted", result.getValue("invalid").reply?.text)
        assertEquals("Bob", result.getValue("valid").reply?.name)
    }

    @Test
    fun inlineRetryUsesSnapshotEligibilityAndOnlySafeFailureText() {
        val failed = Message(conversation, "hello", Message.ENCRYPTION_NONE, Message.STATUS_SEND_FAILED).apply {
            uuid = "failed"
            errorMessage = "private-server-detail"
        }
        val cancelled = attachment("cancelled", status = Message.STATUS_SEND_FAILED).apply {
            errorMessage = Message.ERROR_MESSAGE_CANCELLED
        }
        val pending = attachment("pending", status = Message.STATUS_WAITING)
        val incoming = attachment("incoming")
        val unsupported = attachment("unsupported", status = Message.STATUS_SEND_FAILED).apply { eraseContent() }
        val tooLarge = attachment("large", status = Message.STATUS_SEND_FAILED).apply {
            errorMessage = "file-too-large\u001fprivate-server-detail"
        }
        val result = items(failed, cancelled, pending, incoming, unsupported, tooLarge)
        org.junit.Assert.assertTrue(result.getValue("failed").hasInlineRetry)
        assertNull(result.getValue("failed").statusText)
        for (key in listOf("cancelled", "pending", "incoming", "unsupported")) {
            org.junit.Assert.assertFalse(key, result.getValue(key).hasInlineRetry)
        }
        assertEquals(ApplicationProvider.getApplicationContext<Application>().getString(eu.siacs.conversations.R.string.file_too_large),
            result.getValue("large").statusText)
    }
}
