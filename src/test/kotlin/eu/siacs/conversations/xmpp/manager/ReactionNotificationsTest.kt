package eu.siacs.conversations.xmpp.manager

import am.cyberhayq.chat.notifications.ReactionNotifications
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.crypto.axolotl.AxolotlService
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.entities.Reaction
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.services.NotificationService
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.xmpp.CallStreamRacesTest
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.mam.MamReference
import im.conversations.android.xmpp.model.reactions.Reactions
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import im.conversations.android.xmpp.model.reactions.Reaction as ReactionElement
import im.conversations.android.xmpp.model.stanza.Message as Stanza

/**
 * Reactions to the user's own messages. One-to-one reactions go through the real `ReactionManager` and catch-ups end
 * through `MessageArchiveManager`; group reactions, whose path needs a joined room with occupant ids, are handed to
 * [ReactionNotifications] as `ReactionManager` hands them (old reactions still on the message). In this package so the
 * tests can build archive queries.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [30], qualifiers = "en-rUS", shadows = [ReviewFlowsTest.NoAxolotlStore::class, CallStreamRacesTest.NoMessageWrites::class])
class ReactionNotificationsTest {

    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private lateinit var service: ReviewFlowsTest.TestService
    private val connection get() = service.a.xmppConnection
    private val friend = Jid.of("friend@example.com")
    private val room = Jid.of("room@conference.example.com")

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        service = ReviewFlowsTest.TestService(app)
        service.databaseBackend = DatabaseBackend.isolated(app, "unused", ByteArray(0))
        service.a.axolotl = object : AxolotlService(service.a, service) {
            override fun processPostponed() = Unit
        }
    }

    private fun message(chat: Conversation, body: String, status: Int = Message.STATUS_SEND_RECEIVED) =
        Message(chat, body, Message.ENCRYPTION_NONE, status).also(chat::add)

    /** A one-to-one reaction stanza through `ReactionManager`, as `MessageParser` passes it on. */
    private fun react(target: Message, vararg emoji: String, who: Jid = friend, query: MessageArchiveManager.Query? = null) {
        val packet = Stanza().apply {
            type = Stanza.Type.CHAT
            from = who
            addExtension(Reactions.to(target.uuid)).apply { emoji.forEach { addExtension(ReactionElement(it)) } }
        }
        connection.getManager(ReactionManager::class.java).processReactions(packet, target.conversation.address, query)
    }

    /** A group reaction, handed over as `ReactionManager` does. */
    private fun reactInGroup(target: Message, reactions: List<Reaction>) {
        ReactionNotifications.onReactions(service, target, reactions, null)
        target.reactions = reactions
    }

    private fun anna(emoji: String = "👍", trueJid: Jid? = Jid.of("anna@example.com"), occupantId: String = "occupant-anna") =
        listOf(Reaction(emoji, true, room.withResource("anna"), trueJid, occupantId))

    private fun catchUp(chat: Conversation): MessageArchiveManager.Query {
        val query = MessageArchiveManager.Query(chat, MamReference(0), System.currentTimeMillis(), true)
        @Suppress("UNCHECKED_CAST")
        val queries = MessageArchiveManager::class.java.getDeclaredField("queries").apply { isAccessible = true }
            .get(connection.getManager(MessageArchiveManager::class.java)) as HashSet<MessageArchiveManager.Query>
        synchronized(queries) { queries += query }
        return query
    }

    /** Ends the catch-up the way a lost connection does: through `MessageArchiveManager`'s completion. */
    private fun finish(chat: Conversation) = connection.getManager(MessageArchiveManager::class.java).kill(chat)

    private fun chats() = shadowOf(manager).allNotifications.filter { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }

    /** The texts in the chats' notifications (not the summary). */
    private fun shown(): List<String> = chats().flatMap { n ->
        NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.map { it.text.toString() }
    }

    /** The reply and mark-read intents of the chats' notifications. */
    private fun actionIntents() = chats().flatMap { it.actions.orEmpty().toList() }
        .map { shadowOf(it.actionIntent).savedIntent }
        .filter { it.action == XmppConnectionService.ACTION_MARK_AS_READ || it.action == XmppConnectionService.ACTION_REPLY_TO_CONVERSATION }

    /** The messages on the notification service's stack. */
    private fun stacked(): List<Message> {
        @Suppress("UNCHECKED_CAST")
        val stack = NotificationService::class.java.getDeclaredField("notifications").apply { isAccessible = true }
            .get(service.notificationService) as Map<String, List<Message>>
        return synchronized(stack) { stack.values.flatten() }
    }

    private fun setSelfOccupantId(group: Conversation, occupantId: String) {
        val options = group.mucOptions
        val self = options.self
        val constructor = MucOptions.Self::class.java.declaredConstructors.single().apply { isAccessible = true }
        val replaced = constructor.newInstance(options, self.fullJid, self.realJid, occupantId, self.role, self.affiliation, emptySet<Any>(), true)
        MucOptions::class.java.getDeclaredField("self").apply { isAccessible = true }.set(options, replaced)
    }

    @Test
    fun reactionToOwnMessageNotifiesWithTheStartOfIt() {
        val chat = service.chat(service.a, friend)
        react(message(chat, "Let us meet tomorrow at the old station by the river"), "👍")
        assertEquals(listOf("👍 to your message \"Let us meet tomorrow at the old sta…\""), shown())
    }

    @Test
    fun reactionToTheirMessageOrFromMyOtherDeviceIsSilent() {
        val chat = service.chat(service.a, friend)
        react(message(chat, "theirs", Message.STATUS_RECEIVED), "👍")
        react(message(chat, "mine"), "👍", who = service.a.jid.withResource("phone"))
        assertEquals(emptyList<String>(), shown())
    }

    @Test
    fun mutedChatSwitchOffAndBlockedSenderAreSilent() {
        val muted = service.chat(service.a, friend)
        muted.setMutedTill(Instant.now().plusSeconds(3600))
        react(message(muted, "mine"), "👍")
        muted.setMutedTill(Instant.EPOCH)
        val blocking = connection.getManager(BlockingManager::class.java)
        @Suppress("UNCHECKED_CAST")
        val blocklist = BlockingManager::class.java.getDeclaredField("blocklist").apply { isAccessible = true }.get(blocking) as HashSet<Jid>
        blocklist += friend
        react(message(muted, "blocked"), "👍")
        react(message(muted, "blocked in a catch-up"), "👍", query = catchUp(muted))
        finish(muted)
        blocklist.clear()
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean(AppSettings.REACTION_NOTIFICATIONS, false).commit()
        react(message(muted, "switched off"), "👍")
        assertEquals(emptyList<String>(), shown())
    }

    @Test
    fun historyPagingIsSilent() {
        val chat = service.chat(service.a, friend)
        react(message(chat, "paged"), "👍", query = MessageArchiveManager.Query(chat, MamReference(0), 0, false))
        assertEquals(emptyList<String>(), shown())
    }

    @Test
    fun catchUpPublishesTheNetChangeOnceAtItsEnd() {
        val chat = service.chat(service.a, friend)
        val changed = message(chat, "changed")
        val withdrawn = message(chat, "withdrawn")
        val replayed = message(chat, "replayed")
        react(replayed, "🔥")
        val query = catchUp(chat)
        react(changed, "👍", query = query)
        react(changed, "❤️", query = query)
        react(withdrawn, "😂", query = query)
        react(withdrawn, query = query)
        react(replayed, "🔥", query = query) // already notified live: a replay is not new
        val live = "🔥 to your message \"replayed\""
        assertEquals("nothing new before the end", listOf(live), shown())
        finish(chat)
        assertEquals(listOf(live, "❤️ to your message \"changed\""), shown())
    }

    @Test
    fun removalClearsReplacementUpdatesDuplicateIsIgnored() {
        // another chat keeps the group summary up, so the chat's own notification must go by itself
        val other = Jid.of("other@example.com")
        react(message(service.chat(service.a, other), "elsewhere"), "🔥", who = other)
        val elsewhere = "🔥 to your message \"elsewhere\""
        val chat = service.chat(service.a, friend)
        val mine = message(chat, "mine")
        react(mine, "👍")
        react(mine, "👍") // the same stanza again (stream resumption)
        assertEquals(setOf(elsewhere, "👍 to your message \"mine\""), shown().toSet())
        assertEquals(2, shown().size)
        react(mine, "❤️")
        assertEquals(setOf(elsewhere, "❤️ to your message \"mine\""), shown().toSet())
        react(mine, "❤️", "👍")
        react(mine, "👍")
        assertEquals(setOf(elsewhere, "👍 to your message \"mine\""), shown().toSet())
        react(mine)
        assertEquals(listOf(elsewhere), shown())
    }

    @Test
    fun removedMessageTakesItsReactionNotifications() {
        val chat = service.chat(service.a, friend)
        val mine = message(chat, "mine")
        react(mine, "👍")
        service.notificationService.clear(mine) // as moderation and deletion do
        assertEquals(emptyList<String>(), shown())
    }

    @Test
    fun groupWithMentionsOnlyStillNotifies() {
        val group = service.chat(service.a, room, muc = true)
        assertEquals("fixture: only mentions notify", false, group.alwaysNotify())
        reactInGroup(message(group, "mine"), anna())
        assertEquals(listOf("👍 to your message \"mine\""), shown())
    }

    @Test
    fun groupReactionThatMayBeOurOwnIsSilent() {
        val group = service.chat(service.a, room, muc = true)
        // before our own presence an occupant id alone cannot tell our other device from someone else
        reactInGroup(message(group, "unknown self"), anna(trueJid = null))
        reactInGroup(message(group, "own address"), anna(trueJid = service.a.jid.asBareJid()))
        setSelfOccupantId(group, "occupant-me")
        reactInGroup(message(group, "own occupant id"), anna(trueJid = null, occupantId = "occupant-me"))
        assertEquals(emptyList<String>(), shown())
        reactInGroup(message(group, "someone else"), anna(trueJid = null))
        assertEquals(listOf("👍 to your message \"someone else\""), shown())
    }

    @Test
    fun replyAndMarkReadAnchorOnTheLastRealMessage() {
        val group = service.chat(service.a, room, muc = true)
        reactInGroup(message(group, "mine"), anna())
        assertEquals("reactions alone: no reply, no mark-read", emptyList<String>(), actionIntents().map { it.action })
        val private = Message(group, "psst", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).apply {
            type = Message.TYPE_PRIVATE
            counterpart = room.withResource("bob")
        }
        group.add(private)
        service.notificationService.push(private)
        reactInGroup(message(group, "second"), anna("❤️", occupantId = "occupant-carol", trueJid = Jid.of("carol@example.com")))
        val intents = actionIntents()
        assertTrue("mark-read is back", intents.any { it.action == XmppConnectionService.ACTION_MARK_AS_READ })
        val anchors = intents.filter { it.action == XmppConnectionService.ACTION_REPLY_TO_CONVERSATION }.map { it.getStringExtra("last_message_uuid") }
        assertTrue("reply is back", anchors.isNotEmpty())
        assertEquals(listOf(private.uuid), anchors.distinct())
    }

    @Test
    fun oldestOfManyIsClearedNotLeftStale() {
        val chat = service.chat(service.a, friend)
        val first = message(chat, "first")
        react(first, "👍")
        repeat(200) { react(message(chat, "next $it"), "👍") }
        // past the tracked number the oldest is cleared, so none stays up that could no longer be taken back
        assertEquals(listOf("👍 to your message \"next 0\""), stacked().map { it.body }.filter { "first" in it || "\"next 0\"" in it })
    }
}
