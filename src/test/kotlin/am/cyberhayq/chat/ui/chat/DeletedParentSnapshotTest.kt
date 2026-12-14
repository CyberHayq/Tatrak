package am.cyberhayq.chat.ui.chat

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.ReplyTo
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Tatrak: a reply to a deleted message says so, also when that message is not loaded. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class DeletedParentSnapshotTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val conversation = object : Conversation(
        "c1", "Alice", null, "a1", Jid.of("alice@example.com"), 0, Conversation.STATUS_AVAILABLE,
        Conversational.MODE_SINGLE, Conversation.Attributes.parse(null),
    ) {
        override fun getNextEncryption() = Message.ENCRYPTION_NONE
    }.apply { account = Account(Jid.of("tester@example.com"), "secret") }

    private fun header(message: Message): String? {
        val params = SnapshotParams(TextPalette(0, 0, 0, 0, 0, 0), null, 48, true, 0, false, MentionTracker())
        return ChatSnapshot.items(context, XmppConnectionService(), conversation, params, listOf(message))
            .filterIsInstance<MessageItem>().single().reply?.text
    }

    @Test
    fun replyToAMessageThatIsNotLoaded() {
        val reply = Message(conversation, "> secret\nyes", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
        reply.setTime(1_000L)
        reply.replyTo = ReplyTo("parent", "alice@example.com", 0, 9)
        assertEquals("secret", header(reply))
        reply.forgetQuote(setOf("parent"))
        assertEquals(context.getString(R.string.tatrak_message_deleted), header(reply))
    }
}
