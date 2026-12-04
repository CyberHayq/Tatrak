package am.cyberhayq.chat.ui.chat

import androidx.compose.runtime.Immutable
import com.google.common.collect.ImmutableList
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.entities.Reaction
import eu.siacs.conversations.services.AvatarService
import eu.siacs.conversations.utils.UIHelper

/** One row of the "who reacted" sheet. [who] identifies the reactor for avatar and menu lookups. */
@Immutable
data class ReactorRow(
    val who: String,
    val name: String,
    /** Normalized (VS16), as the chips' emoji. */
    val emoji: String,
    val mine: Boolean,
    /** Another member of a group: the row opens the participant menu. */
    val tappable: Boolean,
    val color: Int,
    val letter: String,
)

/** The reactor's id: "self" for own, "peer" in a one-to-one chat, else occupant-id, real JID or occupant JID. */
internal fun reactorWho(reaction: Reaction, inGroup: Boolean): String =
    when {
        !reaction.received -> "self"
        !inGroup -> "peer"
        else -> reaction.occupantId ?: reaction.trueJid?.asBareJid()?.toString() ?: reaction.from.toString()
    }

/**
 * Rows in the order of [reactions], one per (who, normalized emoji); [you] names own rows. [reactions]: a copy of
 * message.reactions, which may be replaced while we read it.
 */
internal fun reactorRows(message: Message, you: String, reactions: List<Reaction> = ImmutableList.copyOf(message.reactions)): List<ReactorRow> {
    val conversation = message.conversation as? Conversation ?: return emptyList()
    val multi = conversation.mode == Conversational.MODE_MULTI
    val inGroup = multi && !message.isPrivateMessage
    return reactions
        .map { r ->
            val name =
                when {
                    !r.received -> you
                    // a private message stores only room/nick: the nick then, not whoever holds it now
                    multi && message.isPrivateMessage ->
                        r.from?.resource?.takeIf { it.isNotEmpty() } ?: conversation.mucOptions.getUserOrStub(r).displayName
                    multi -> conversation.mucOptions.getUserOrStub(r).displayName
                    else -> conversation.contact.displayName
                }
            ReactorRow(
                who = reactorWho(r, inGroup),
                name = name,
                emoji = r.normalizedReaction(),
                mine = !r.received,
                tappable = inGroup && r.received,
                color = UIHelper.getColorForName(name),
                letter = name.firstOrNull()?.uppercase() ?: "",
            )
        }
        .distinctBy { it.who to it.emoji }
}

/**
 * Whose avatar [who]'s row shows: the account, the contact or the room user; null for the letter avatar. The reaction names
 * only room/nick, which may be someone else now: a private message's reactor is the received message's own sender when it is
 * known by more than the nick.
 */
internal fun reactorAvatarOwner(message: Message, who: String, reactions: Collection<Reaction> = message.reactions): AvatarService.Avatar? {
    val c = message.conversation as? Conversation ?: return null
    return when {
        who == "self" -> c.account
        c.mode == Conversational.MODE_MULTI && message.isPrivateMessage ->
            c.mucOptions.getUserOrStub(message).takeIf { privateReactorHasMessageAvatar(message) && hasOwnAvatar(it) }
        c.mode != Conversational.MODE_MULTI -> c.contact
        else -> {
            val reaction = reactions.firstOrNull { reactorWho(it, true) == who } ?: return null
            c.mucOptions.getUserOrStub(reaction).takeIf(::hasOwnAvatar)
        }
    }
}

/**
 * Telegram (ReactionsLayoutInBubble): a chip shows who reacted instead of the count always in a one-to-one chat, in a group
 * while the message has at most three reactions in all; [rows] counts each (person, emoji) once, as the chips show them.
 */
internal fun chipShowsReactors(message: Message, rows: Int): Boolean =
    !(message.conversation.mode == Conversational.MODE_MULTI && !message.isPrivateMessage) || rows <= 3

/**
 * A received group private message names its sender by more than room/nick (occupant id or real JID), so its avatar is that
 * person's; without either AvatarService falls back to whoever holds the nick now.
 */
internal fun privateReactorHasMessageAvatar(message: Message): Boolean =
    message.status == Message.STATUS_RECEIVED && (message.occupantId != null || message.trueCounterpart != null)

/** A Stub (someone who left) without a real JID has nothing that tells it apart from whoever holds the nick now, so it gets the letter. */
internal fun hasOwnAvatar(user: MucOptions.User): Boolean = user !is MucOptions.Stub || user.realJid != null

/** null (All) first, then each emoji of [chipOrder] that has rows, with its row count; empty for a single emoji. */
internal fun reactorTabs(rows: List<ReactorRow>, chipOrder: List<String>): List<Pair<String?, Int>> {
    val counts = rows.groupingBy { it.emoji }.eachCount()
    if (counts.size <= 1) return emptyList()
    return listOf<Pair<String?, Int>>(null to rows.size) + chipOrder.mapNotNull { e -> counts[e]?.let { e to it } }
}
