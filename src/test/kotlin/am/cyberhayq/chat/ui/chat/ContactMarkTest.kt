package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.participants.NoParticipantsActions
import am.cyberhayq.chat.ui.participants.Participant
import am.cyberhayq.chat.ui.participants.ParticipantsScreen
import am.cyberhayq.chat.ui.participants.ParticipantsState
import am.cyberhayq.chat.ui.participants.isKnownContact
import am.cyberhayq.chat.ui.theme.TatrakTheme
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import im.conversations.android.xmpp.model.muc.Affiliation
import im.conversations.android.xmpp.model.muc.Role
import im.conversations.android.xmpp.model.reactions.Restrictions
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The mark beside a group participant who is in the user's contacts: anyone else may take the same name. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ContactMarkTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val mark = "In your contacts"
    private val room = Jid.of("room@muc.example.com")
    private val account = Account(Jid.of("tester@example.com"), "secret")

    private fun contact(jid: String, vararg options: Int) =
        Contact(Jid.of(jid)).apply {
            account = this@ContactMarkTest.account
            serverName = "Alice"
            options.forEach(::setOption)
        }

    private fun MucOptions.add(nick: String, contact: Contact?) =
        object : MucOptions.User(this, room.withResource(nick), contact?.address, null, Role.PARTICIPANT, Affiliation.NONE, emptySet()) {
            override fun getContact() = contact // the roster needs the connection
        }.also(::updateUser)

    private fun group(private: Boolean): Pair<Conversation, MucOptions> {
        lateinit var options: MucOptions
        val conversation = object : Conversation(
            "g1", "Room", null, "a1", room, 0, Conversation.STATUS_AVAILABLE,
            Conversational.MODE_MULTI, Conversation.Attributes.parse(null),
        ) {
            override fun getNextEncryption() = Message.ENCRYPTION_NONE
            override fun getMucOptions() = options
            override fun getBookmark() = null
        }.apply { account = this@ContactMarkTest.account }
        options = object : MucOptions(conversation) {
            override fun isPrivateAndNonAnonymous() = private
            override fun getFeatures() = emptyList<String>()
            override fun hasFeature(feature: String) = false
            override fun getReactionsRestrictions() = Restrictions(null, null)
        }
        // the contact Alice writes as Bob; a stranger took the name Alice
        options.add("Bob", contact("alice@example.com", Contact.Options.IN_ROSTER))
        options.add("Alice", null)
        return conversation to options
    }

    private fun items(conversation: Conversation, vararg from: String): List<MessageItem> {
        val messages = from.mapIndexed { i, nick ->
            Message(conversation, "hello", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply {
                uuid = "m$i"
                setTime(1_000L + i)
                counterpart = room.withResource(nick)
            }
        }
        val params = SnapshotParams(TextPalette(0, 0, 0, 0, 0, 0), null, 48, true, 0, false, MentionTracker())
        return ChatSnapshot.items(context, XmppConnectionService(), conversation, params, messages).filterIsInstance<MessageItem>().sortedBy { it.key }
    }

    @Test
    fun inAPublicChannelOnlyTheContactIsMarkedNotAStrangerOfTheSameName() {
        val (conversation, _) = group(private = false)
        val (contact, stranger) = items(conversation, "Bob", "Alice")
        assertEquals(listOf("Alice", "Alice"), listOf(contact.senderName, stranger.senderName))
        assertTrue("the contact", contact.senderIsContact)
        assertFalse("the stranger", stranger.senderIsContact)
    }

    @Test
    fun aPrivateGroupHasNoMarksInTheChat() {
        val (conversation, _) = group(private = true)
        assertFalse(items(conversation, "Bob").single().senderIsContact)
    }

    @Test
    fun onlySomebodyOnTheContactListIsKnown() {
        val (_, options) = group(private = false)
        fun known(jid: String, vararg flags: Int) = options.add("N", contact(jid, *flags)).isKnownContact
        assertTrue(known("carol@example.com", Contact.Options.IN_ROSTER))
        assertFalse("not on the list", known("carol@example.com"))
        assertFalse("being deleted", known("carol@example.com", Contact.Options.IN_ROSTER, Contact.Options.DIRTY_DELETE))
        assertFalse("the user", known("tester@example.com", Contact.Options.IN_ROSTER))
        assertFalse("a hidden address", options.add("N", null).isKnownContact)
    }

    /** Drawn after the name, spoken with it, and not pushed out by a long name. */
    @Test
    fun theBubbleShowsAndSpeaksTheMark() {
        val item = MessageItem("m", "Today", false, GroupPosition.SINGLE, MessageKind.TEXT, AnnotatedString("Hello"), "12:00",
            senderName = "Alice ".repeat(20).trim(), senderColor = 0xFF1565C0.toInt(), senderIsContact = true)
        compose.setContent {
            TatrakTheme(darkTheme = false) {
                MessageRow(item, false, NoChatActions(), MutableStateFlow(VoicePlayback()), onMenu = { _, _ -> }, onSelect = {}, onSwipeReply = {})
            }
        }
        compose.onNodeWithContentDescription(mark, substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/contact_mark_long_name.png")
    }

    @Test
    fun theParticipantListMarksContacts() {
        val people = listOf(
            Participant("a", "Alice", "alice@example.com", R.string.member, isContact = true),
            Participant("b", "Alice", "", R.string.participant),
            Participant("c", "Bartholomew ".repeat(6).trim(), "b@example.com", R.string.admin, isContact = true),
        )
        compose.setContent { TatrakTheme(darkTheme = false) { ParticipantsScreen(ParticipantsState(people, loaded = true), NoParticipantsActions()) } }
        compose.onAllNodesWithContentDescription(mark, useUnmergedTree = true).assertCountEquals(2)
        compose.onAllNodesWithContentDescription(mark, useUnmergedTree = true)[1].assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/participants_contact_mark.png")
    }
}
