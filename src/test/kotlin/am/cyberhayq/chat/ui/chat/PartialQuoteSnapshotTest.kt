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

/** A reply that quotes only a part of a message shows that part (issue #35), but never text the message does not hold. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class PartialQuoteSnapshotTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val conversation = object : Conversation(
        "c1", "Alice", null, "a1", Jid.of("alice@example.com"), 0, Conversation.STATUS_AVAILABLE,
        Conversational.MODE_SINGLE, Conversation.Attributes.parse(null),
    ) {
        override fun getNextEncryption() = Message.ENCRYPTION_NONE
    }.apply { account = Account(Jid.of("tester@example.com"), "secret") }

    /** The quote shown over a reply that sent [quote] of [parentBody]. */
    private fun shown(parentBody: String, quote: String, change: Message.() -> Unit = {}): String? {
        // our own message: a received one asks the roster for its sender's name, and there is no connection here
        val parent = Message(conversation, parentBody, Message.ENCRYPTION_NONE, Message.STATUS_SEND).apply {
            uuid = "parent"
            setTime(1_000L)
            change()
        }
        val fallback = quote.lines().joinToString("") { "> $it\n" }
        val reply = Message(conversation, fallback + "yes", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply {
            uuid = "reply"
            setTime(2_000L)
            replyTo = ReplyTo("parent", "tester@example.com", 0, fallback.codePointCount(0, fallback.length))
        }
        val params = SnapshotParams(TextPalette(0, 0, 0, 0, 0, 0), null, 48, true, 0, false, MentionTracker())
        return ChatSnapshot.items(context, XmppConnectionService(), conversation, params, listOf(parent, reply))
            .filterIsInstance<MessageItem>().single { it.key == "reply" }.reply?.text
    }

    private val lines = "first line\nmeet at the station at six\nlast line"

    @Test fun aQuotedLineIsShown() = assertEquals("meet at the station at six", shown(lines, "meet at the station at six"))

    @Test fun aQuotedWordOfTheFirstLineIsShown() = assertEquals("line", shown(lines, "line"))

    @Test fun aQuoteWithEmojiIsShown() = assertEquals("\uD83D\uDE00 at six", shown("hello\nbe there \uD83D\uDE00 at six", "\uD83D\uDE00 at six"))

    @Test fun aQuoteOfStyledTextIsShown() = assertEquals("the big station", shown("hello\nmeet at the *big* station", "the big station"))

    @Test fun theWholeMessageShowsItsFirstLine() = assertEquals("first line", shown(lines, lines))

    @Test fun aQuotedPartOfACaptionIsShown() = assertEquals("at dawn", shown("", "at dawn") { type = Message.TYPE_FILE; caption = "the lake at dawn" })

    /** Deleted after the reply was sent: the reply stays, its quote says so. */
    @Test fun aPartOfADeletedMessageIsGone() =
        assertEquals(context.getString(R.string.tatrak_message_deleted), shown(lines, "last line") { type = Message.TYPE_RETRACTED })

    @Test fun textTheMessageDoesNotHoldIsNotShown() = assertEquals("first line", shown(lines, "I owe you money"))
}
