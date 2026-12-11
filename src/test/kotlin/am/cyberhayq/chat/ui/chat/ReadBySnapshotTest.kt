package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.chatlist.ChatListSnapshot
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.entities.ReadByMarker
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import im.conversations.android.xmpp.model.muc.Affiliation
import im.conversations.android.xmpp.model.muc.Role
import im.conversations.android.xmpp.model.reactions.Restrictions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Tatrak: group read markers give the classic screen's "… has read up to this point" rows and the info sheet's readers. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class ReadBySnapshotTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val room = Jid.of("room@muc.example.com")

    private fun group(private: Boolean): Pair<Conversation, MucOptions> {
        lateinit var options: MucOptions
        val conversation = object : Conversation(
            "g1", "Room", null, "a1", room, 0, Conversation.STATUS_AVAILABLE,
            Conversational.MODE_MULTI, Conversation.Attributes.parse(null),
        ) {
            override fun getNextEncryption() = Message.ENCRYPTION_NONE
            override fun getMucOptions() = options
            override fun getBookmark() = null // needs the connection
        }.apply { account = Account(Jid.of("tester@example.com"), "secret") }
        // the room's features (service discovery) and the members' contacts (roster) need the connection
        options = object : MucOptions(conversation) {
            override fun isPrivateAndNonAnonymous() = private
            override fun getFeatures() = emptyList<String>()
            override fun hasFeature(feature: String) = false
            override fun getReactionsRestrictions() = Restrictions(null, null)
        }
        for (nick in listOf("Anya", "Boris", "Vika")) {
            val user = object : MucOptions.User(options, room.withResource(nick), Jid.of("${nick.lowercase()}@example.com"), null, Role.PARTICIPANT, Affiliation.MEMBER, emptySet()) {
                override fun getContact() = null
            }
            options.updateUser(user)
        }
        return conversation to options
    }

    private fun marker(nick: String) = ReadByMarker(null, room.withResource(nick), Jid.of("${nick.lowercase()}@example.com"))

    private fun message(conversation: Conversation, uuid: String, status: Int, vararg readBy: String, from: String? = null) =
        Message(conversation, "hello", Message.ENCRYPTION_NONE, status).apply {
            this.uuid = uuid
            setTime(1_000L)
            if (from != null) {
                counterpart = room.withResource(from)
                trueCounterpart = Jid.of("${from.lowercase()}@example.com")
            }
            readBy.forEach { addReadByMarker(marker(it)) }
        }

    /** [ReadMarks.TEXT] unless [mode] says otherwise: the classic rows the first tests check. */
    private fun items(conversation: Conversation, vararg messages: Message, mode: ReadMarks = ReadMarks.TEXT): List<ChatItem> {
        val params = SnapshotParams(TextPalette(0, 0, 0, 0, 0, 0), null, 48, true, 0, false, MentionTracker(), readMarks = mode)
        return ChatSnapshot.items(context, XmppConnectionService(), conversation, params, messages.toList())
    }

    @Test
    fun rowsAndReadersFollowTheMarkers() {
        val (conversation, _) = group(private = true)
        val items =
            items(
                conversation,
                message(conversation, "m1", Message.STATUS_SEND_RECEIVED, "Anya", "Vika"),
                message(conversation, "m2", Message.STATUS_SEND_RECEIVED, "Boris"),
                // Vika wrote later: the classic screen leaves her out of the row above, the sheet keeps her
                message(conversation, "m3", Message.STATUS_RECEIVED, from = "Vika"),
            )
        // newest first, each row right below its message
        assertEquals(listOf("m3", "read-m2", "m2", "read-m1", "m1"), items.filter { it !is DateItem }.map { it.key })
        val rows = items.filterIsInstance<ServiceItem>().associate { it.key to it.text.text }
        assertEquals("Boris has read up to this point", rows["read-m2"])
        assertEquals("Anya has read up to this point", rows["read-m1"])
        val messages = items.filterIsInstance<MessageItem>().associateBy { it.key }
        assertEquals(listOf("Boris"), messages.getValue("m2").readBy)
        assertEquals(setOf("Boris", "Anya", "Vika"), messages.getValue("m1").readBy.toSet())
        assertEquals(emptyList<String>(), messages.getValue("m3").readBy)
        // a row splits the bubble run
        assertEquals(GroupPosition.SINGLE, messages.getValue("m2").position)
        // read as soon as one member has read it, though the server-side status still says received
        assertEquals(DeliveryStatus.READ, messages.getValue("m1").status)
        assertEquals(DeliveryStatus.READ, messages.getValue("m2").status)
        assertEquals(emptyList<Bitmap?>(), messages.getValue("m1").readByAvatars)
    }

    private fun threeMessages(conversation: Conversation) =
        arrayOf(
            message(conversation, "m1", Message.STATUS_SEND_RECEIVED, "Anya", "Vika"),
            message(conversation, "m2", Message.STATUS_SEND_RECEIVED, "Boris"),
            message(conversation, "m3", Message.STATUS_RECEIVED, from = "Vika"),
        )

    /** The avatar rows stand where the text rows stood, with the same readers and the text as their description. */
    @Test
    fun avatarRowsReplaceTheTextRows() {
        val (conversation, _) = group(private = true)
        val items = items(conversation, *threeMessages(conversation), mode = ReadMarks.AVATARS)
        assertEquals(listOf("m3", "read-m2", "m2", "read-m1", "m1"), items.filter { it !is DateItem }.map { it.key })
        assertEquals(emptyList<ServiceItem>(), items.filterIsInstance<ServiceItem>())
        val rows = items.filterIsInstance<ReadersItem>().associateBy { it.key }
        assertEquals(listOf("Boris"), rows.getValue("read-m2").readers.map { it.name })
        assertEquals("Boris has read up to this point", rows.getValue("read-m2").description)
        assertEquals(listOf("Anya"), rows.getValue("read-m1").readers.map { it.name })
        val messages = items.filterIsInstance<MessageItem>().associateBy { it.key }
        assertEquals(GroupPosition.SINGLE, messages.getValue("m2").position)
        assertEquals(DeliveryStatus.READ, messages.getValue("m1").status)
    }

    /** No rows in the timeline; own read messages carry up to three readers' avatars for the menu line. */
    @Test
    fun menuModeHasNoRows() {
        val (conversation, _) = group(private = true)
        val items = items(conversation, *threeMessages(conversation), mode = ReadMarks.MENU)
        assertEquals(listOf("m3", "m2", "m1"), items.filter { it !is DateItem }.map { it.key })
        val messages = items.filterIsInstance<MessageItem>().associateBy { it.key }
        assertEquals(listOf("Boris", "Anya", "Vika"), messages.getValue("m1").readBy)
        assertEquals(3, messages.getValue("m1").readByAvatars.size)
        assertEquals(1, messages.getValue("m2").readByAvatars.size)
        assertEquals(emptyList<Bitmap?>(), messages.getValue("m3").readByAvatars)
        assertEquals(DeliveryStatus.READ, messages.getValue("m2").status)
        // no row between them: the two own messages stay one bubble run
        assertTrue(messages.getValue("m2").position != GroupPosition.SINGLE)
    }

    /** A private message to one member and a failed send get no readers from later public markers. */
    @Test
    fun privateMessageHasNoReaders() {
        val (conversation, _) = group(private = true)
        val items =
            items(
                conversation,
                message(conversation, "p1", Message.STATUS_SEND).apply { type = Message.TYPE_PRIVATE },
                // a failed send is not read either
                message(conversation, "f1", Message.STATUS_SEND_FAILED),
                message(conversation, "m1", Message.STATUS_SEND_RECEIVED, "Anya"),
            )
        val messages = items.filterIsInstance<MessageItem>().associateBy { it.key }
        assertEquals(emptyList<String>(), messages.getValue("p1").readBy)
        assertEquals(emptyList<String>(), messages.getValue("f1").readBy)
        assertEquals(listOf("Anya"), messages.getValue("m1").readBy)
        // no reader, no read check
        assertEquals(DeliveryStatus.SENT, messages.getValue("p1").status)
        assertEquals(DeliveryStatus.FAILED, messages.getValue("f1").status)
    }

    @Test
    fun nothingInAnAnonymousOrPublicGroup() {
        val (conversation, _) = group(private = false)
        val items = items(conversation, message(conversation, "m1", Message.STATUS_SEND_RECEIVED, "Anya"))
        assertEquals(emptyList<ServiceItem>(), items.filterIsInstance<ServiceItem>())
        assertEquals(emptyList<String>(), (items.first { it.key == "m1" } as MessageItem).readBy)
    }

    /** The chat list's check agrees with the chat's: read once one member has read the last message. */
    @Test
    fun chatListCheckIsReadOnceAnyMemberRead() {
        val (conversation, _) = group(private = true)
        assertTrue(ChatListSnapshot.readByAnyMember(conversation, message(conversation, "m1", Message.STATUS_SEND_RECEIVED, "Anya")))
        assertFalse(ChatListSnapshot.readByAnyMember(conversation, message(conversation, "m2", Message.STATUS_SEND_RECEIVED)))
        // a member who has left read it all the same
        assertTrue(ChatListSnapshot.readByAnyMember(conversation, message(conversation, "m3", Message.STATUS_SEND, "Gor")))
        val private = message(conversation, "p1", Message.STATUS_SEND, "Anya").apply { type = Message.TYPE_PRIVATE }
        assertFalse(ChatListSnapshot.readByAnyMember(conversation, private))
        val (open, _) = group(private = false)
        assertFalse(ChatListSnapshot.readByAnyMember(open, message(open, "m4", Message.STATUS_SEND_RECEIVED, "Anya")))
    }

    /** A reader who has left, and markers on a message hidden with "delete for me", still mark own messages read. */
    @Test
    fun readSurvivesALeftReaderAndAHiddenMessage() {
        val (conversation, _) = group(private = true)
        val left = items(conversation, message(conversation, "m1", Message.STATUS_SEND_RECEIVED, "Gor"))
        val m1 = left.filterIsInstance<MessageItem>().single()
        assertEquals(DeliveryStatus.READ, m1.status)
        // no name to show for her
        assertEquals(emptyList<String>(), m1.readBy)
        val a = message(conversation, "a", Message.STATUS_SEND_RECEIVED)
        val b = message(conversation, "b", Message.STATUS_SEND_RECEIVED, "Anya").apply { type = Message.TYPE_HIDDEN }
        val items = items(conversation, a, b)
        assertEquals(listOf("read-a", "a"), items.filter { it !is DateItem }.map { it.key })
        val shown = items.filterIsInstance<MessageItem>().single()
        assertEquals(DeliveryStatus.READ, shown.status)
        assertEquals(listOf("Anya"), shown.readBy)
        // the chat list's last visible message is a; the marker sits on the hidden b after it
        conversation.add(a)
        conversation.add(b)
        assertTrue(ChatListSnapshot.readByAnyMember(conversation, a))
    }

    /** A read row whose avatar was not cached asks for the full pass even when nothing else is missing. */
    @Test
    fun readRowWithoutAvatarAsksForTheFullPass() {
        val avatar = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        val header = ChatHeader("Room", "", avatar = avatar)
        val read = ServiceItem("read-m1", "Today", "Anya has read up to this point")
        assertTrue(missingAvatar(ChatState(header = header, items = listOf(read))))
        assertFalse(missingAvatar(ChatState(header = header, items = listOf(read.copy(avatar = avatar)))))
        // other service rows have no avatar
        assertFalse(missingAvatar(ChatState(header = header, items = listOf(ServiceItem("s1", "Today", "Narek joined")))))
        // avatar rows and the menu line: each reader's avatar
        val row = ReadersItem("read-m1", "Today", listOf(Reader("Anya", avatar), Reader("Boris", null)), "Anya and Boris have read up to this point")
        assertTrue(missingAvatar(ChatState(header = header, items = listOf(row))))
        assertFalse(missingAvatar(ChatState(header = header, items = listOf(row.copy(readers = listOf(Reader("Anya", avatar)))))))
        val (conversation, _) = group(private = true)
        val message = items(conversation, message(conversation, "m1", Message.STATUS_SEND_RECEIVED, "Anya")).filterIsInstance<MessageItem>().single()
        assertTrue(missingAvatar(ChatState(header = header, items = listOf(message.copy(readByAvatars = listOf(null))))))
        assertFalse(missingAvatar(ChatState(header = header, items = listOf(message.copy(readByAvatars = listOf(avatar))))))
    }
}
