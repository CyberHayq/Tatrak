package am.cyberhayq.chat.notifications

import am.cyberhayq.chat.ui.settings.languageContext
import android.util.Log
import androidx.core.app.LocaleManagerCompat
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.Reaction
import eu.siacs.conversations.services.NotificationService
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.utils.UIHelper
import eu.siacs.conversations.xmpp.manager.BlockingManager
import eu.siacs.conversations.xmpp.manager.MessageArchiveManager
import java.lang.ref.WeakReference

/**
 * Notifications for reactions to the user's own messages, as Telegram shows them ("👍 to your message "…"").
 *
 * Each one is a [Notice]: a message that exists only in the notification (never stored), sent from the reactor through
 * the regular message path of [eu.siacs.conversations.services.NotificationService], so mute, the open chat, the grace
 * period and the catch-up backlog apply as for messages; the chat list and the unread count stay as they are.
 */
object ReactionNotifications {

    private const val QUOTE_LENGTH = 35
    private const val TRACKED = 200

    /** A reaction notification. Never a reply or mark-read anchor: it is not in the chat (see [lastRealMessage]). */
    class Notice internal constructor(
        conversation: Conversation,
        body: String,
        val targetUuid: String,
        @Volatile var emoji: Set<String>,
    ) : Message(conversation, body, ENCRYPTION_NONE, STATUS_RECEIVED)

    /**
     * The notification per target message and reactor. Weak, so one the user dismissed (the service's stack let it go)
     * drops out by itself; past [TRACKED] the oldest are cleared from the stack too.
     */
    private val shown = LinkedHashMap<String, WeakReference<Notice>>()

    /** A reconnect catch-up's targets: their reactions before it, and the latest seen; published at its end. */
    private class Batch(val account: Account, val targets: LinkedHashMap<String, Pending> = LinkedHashMap())

    private class Pending(val before: List<Reaction>, var target: Message, var after: Collection<Reaction>)

    /**
     * By the catch-up query's chat (none for the account's own archive) and end, which its pages keep.
     * shortcut: two accounts whose account-wide catch-ups end in the same millisecond share a batch, published at the
     * first one's end; give the hook the account if that ever matters.
     */
    private val catchUps = HashMap<String, Batch>()

    private fun batchKey(query: MessageArchiveManager.Query) = (query.conversation?.uuid ?: "") + '\u0000' + query.end

    /**
     * Called by `ReactionManager` with [target]'s reactions still the old ones and [reactions] the new set. Live
     * stanzas and the reconnect catch-up notify, like messages; other archive queries (history paging) stay silent.
     */
    @JvmStatic
    fun onReactions(
        service: XmppConnectionService,
        target: Message,
        reactions: Collection<Reaction>,
        query: MessageArchiveManager.Query?,
    ) {
        if (query != null && !query.isCatchup) return
        if (query != null) {
            // the net change is published when the catch-up ends: replays and chains of changes alert once at most
            val account = target.conversation.account
            synchronized(catchUps) {
                val batch = catchUps.getOrPut(batchKey(query)) { Batch(account) }
                val pending = batch.targets.getOrPut(target.uuid) { Pending(target.reactions.toList(), target, reactions) }
                pending.target = target
                pending.after = reactions
            }
            return
        }
        // a notification must never break storing the reaction
        try {
            update(service, target, target.reactions, reactions, catchUp = false)
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "could not notify about a reaction", e)
        }
    }

    /**
     * Called by `MessageArchiveManager` when a query ends or is killed: a catch-up's net changes go through the backlog,
     * and the backlog is finished here when they were all it brought (it is finished only for real messages).
     */
    @JvmStatic
    fun finishCatchup(service: XmppConnectionService, query: MessageArchiveManager.Query) {
        if (!query.isCatchup) return
        val batch = synchronized(catchUps) { catchUps.remove(batchKey(query)) } ?: return
        try {
            var pushed = false
            for (pending in batch.targets.values) {
                pushed = update(service, pending.target, pending.before, pending.after, catchUp = true) || pushed
            }
            if (pushed) service.notificationService.finishBacklog(true, batch.account)
        } catch (e: RuntimeException) {
            Log.w(Config.LOGTAG, "could not notify about reactions after the catch-up", e)
        }
    }

    /** Called by [NotificationService.clear]: a message that was removed takes the reaction notifications quoting it. */
    @JvmStatic
    fun onCleared(notifications: NotificationService, message: Message) {
        if (message is Notice) return
        val gone = synchronized(shown) {
            val iterator = shown.values.iterator()
            buildList {
                while (iterator.hasNext()) {
                    val notice = iterator.next().get()
                    if (notice == null || notice.targetUuid == message.uuid) iterator.remove()
                    if (notice?.targetUuid == message.uuid) add(notice)
                }
            }
        }
        gone.forEach { notifications.clear(it) }
    }

    /** Whether [message] is a reaction notification: it passes the "only when mentioned" rule of group chats. */
    @JvmStatic
    fun isReaction(message: Message): Boolean = message is Notice

    /** The last real message of a chat's notification, the anchor of reply and mark-read; none when all are reactions. */
    @JvmStatic
    fun lastRealMessage(messages: List<Message>): Message? = messages.lastOrNull { it !is Notice }

    /** Applies the change from [before] to [after] on [target]; whether a notification was pushed. */
    internal fun update(
        service: XmppConnectionService,
        target: Message,
        before: Collection<Reaction>,
        after: Collection<Reaction>,
        catchUp: Boolean,
    ): Boolean {
        val conversation = target.conversation as? Conversation ?: return false
        if (target.status == Message.STATUS_RECEIVED || target.isDeleted || target.type in IGNORED_TYPES) return false
        var pushed = false
        val old = byReactor(conversation, before)
        val new = byReactor(conversation, after)
        val notifications = service.notificationService
        for (reactor in old.keys + new.keys) {
            val was = old[reactor]?.keys.orEmpty()
            val now = new[reactor].orEmpty()
            if (was == now.keys) continue
            val key = target.uuid + '\u0000' + reactor
            val previous = synchronized(shown) { shown[key]?.get() }
            if (previous != null && previous.emoji == now.keys) continue
            when {
                now.isEmpty() -> previous?.let { forget(key, it); notifications.clear(it) }
                !was.containsAll(now.keys) -> {
                    previous?.let { forget(key, it); notifications.clear(it) }
                    if (!mayNotify(service, conversation, now.values.first())) continue
                    val notice = notice(service, conversation, target, now)
                    remember(service, key, notice)
                    try {
                        if (catchUp) notifications.pushFromBacklog(notice) else notifications.push(notice)
                        pushed = true
                    } catch (e: RuntimeException) {
                        forget(key, notice)
                        throw e
                    }
                }
                previous != null -> {
                    // only some taken back: the text follows without a sound
                    val body = text(service, target, now.keys)
                    notifications.updateNotification {
                        previous.body = body
                        previous.emoji = now.keys
                    }
                }
            }
        }
        return pushed
    }

    private val IGNORED_TYPES = setOf(Message.TYPE_STATUS, Message.TYPE_RTP_SESSION, Message.TYPE_RETRACTED, Message.TYPE_HIDDEN)

    /**
     * Received reactions by reactor, as `Reaction` merges them: occupant id in group chats, the full address in a
     * group's private chat (the bare one is the room), else the bare address.
     */
    private fun byReactor(conversation: Conversation, reactions: Collection<Reaction>): Map<String, Map<String, Reaction>> =
        reactions.filter { it.received }
            .groupBy {
                it.occupantId
                    ?: if (conversation.mode == Conversational.MODE_MULTI) it.from.toString() else it.from.asBareJid().toString()
            }
            .mapValues { (_, list) -> list.associateBy { it.normalizedReaction() } }

    /** The switch, a muted chat, a blocked sender and a group reaction that may be our own stay silent. */
    private fun mayNotify(service: XmppConnectionService, conversation: Conversation, reaction: Reaction): Boolean {
        if (!AppSettings(service).isReactionNotifications || conversation.isMuted) return false
        val blocking = conversation.account.xmppConnection.getManager(BlockingManager::class.java)
        if (blocking.isBlocked(reaction.from) || reaction.trueJid?.let(blocking::isBlocked) == true) return false
        if (conversation.mode != Conversational.MODE_MULTI) return true
        if (reaction.trueJid?.asBareJid() == conversation.account.jid.asBareJid()) return false
        val ownOccupantId = conversation.mucOptions.self?.occupantId
        if (ownOccupantId != null) return reaction.occupantId != ownOccupantId
        // before our own presence in the room an occupant id cannot tell another device of ours from someone else
        return reaction.trueJid != null
    }

    private fun remember(service: XmppConnectionService, key: String, notice: Notice) {
        val evicted = ArrayList<Notice>()
        synchronized(shown) {
            shown.values.removeAll { it.get() == null }
            shown[key] = WeakReference(notice)
            val iterator = shown.values.iterator()
            while (shown.size > TRACKED) {
                iterator.next().get()?.let(evicted::add)
                iterator.remove()
            }
        }
        // a notification that could no longer be updated or taken back does not stay up
        evicted.forEach { service.notificationService.clear(it) }
    }

    private fun forget(key: String, notice: Notice) {
        synchronized(shown) { if (shown[key]?.get() === notice) shown.remove(key) }
    }

    private fun notice(
        service: XmppConnectionService,
        conversation: Conversation,
        target: Message,
        reactions: Map<String, Reaction>,
    ): Notice {
        val reactor = reactions.values.first()
        return Notice(conversation, text(service, target, reactions.keys), target.uuid, reactions.keys).apply {
            setCounterpart(reactor.from)
            setTrueCounterpart(reactor.trueJid)
            setOccupantId(reactor.occupantId)
        }
    }

    private fun text(service: XmppConnectionService, target: Message, emoji: Set<String>): String {
        // notification texts follow the in-app language, as NotificationService's own
        val context = languageContext(service, LocaleManagerCompat.getApplicationLocales(service))
        val preview = UIHelper.getMessagePreview(context, target, ' ').first.toString()
        val quote = if (preview.length > QUOTE_LENGTH) preview.take(QUOTE_LENGTH).trimEnd() + "…" else preview
        return context.getString(R.string.tatrak_reaction_to_your_message, emoji.joinToString(""), quote)
    }
}
