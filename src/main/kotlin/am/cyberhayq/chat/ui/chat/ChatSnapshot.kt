package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.ui.participants.isKnownContact
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chatlist.chatTitle
import am.cyberhayq.chat.ui.chatlist.styledChatTitle
import am.cyberhayq.chat.ui.chatlist.ChatListSnapshot
import am.cyberhayq.chat.ui.chatlist.hasThumbnail
import am.cyberhayq.chat.ui.profile.ProfileTimeZone

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateFormat
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import com.google.common.base.Objects
import eu.siacs.conversations.Config
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.entities.Reaction
import eu.siacs.conversations.entities.ReadByMarker
import eu.siacs.conversations.entities.ReplyTo
import eu.siacs.conversations.entities.RtpSessionStatus
import eu.siacs.conversations.entities.Transferable
import eu.siacs.conversations.ui.util.ConversationMenuConfigurator
import eu.siacs.conversations.ui.SubscriptionRequests
import eu.siacs.conversations.http.HttpDownloadConnection
import eu.siacs.conversations.xmpp.manager.BlockingManager
import eu.siacs.conversations.xmpp.manager.LastActivityManager
import eu.siacs.conversations.xmpp.manager.EntityTimeManager
import eu.siacs.conversations.xmpp.manager.MessageArchiveManager
import im.conversations.android.xmpp.model.stanza.Presence
import im.conversations.android.xmpp.model.state.Paused
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.SpannedString
import android.text.TextUtils
import android.text.style.StyleSpan
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import android.content.pm.PackageManager
import eu.siacs.conversations.utils.GeoHelper
import de.gultsch.common.Linkify
import com.google.common.collect.Iterables
import com.google.common.collect.ImmutableList
import androidx.annotation.StringRes
import eu.siacs.conversations.services.AttachFileToConversationRunnable
import eu.siacs.conversations.services.NotificationService
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.utils.CryptoHelper
import eu.siacs.conversations.utils.MessageUtils
import eu.siacs.conversations.utils.TimeFrameUtils
import eu.siacs.conversations.utils.UIHelper
import eu.siacs.conversations.xmpp.jingle.JingleFileTransferConnection
import eu.siacs.conversations.xmpp.manager.ChatStateManager
import eu.siacs.conversations.services.QuickConversationsService
import im.conversations.android.xmpp.model.idle.LastUserInteraction
import im.conversations.android.xmpp.model.reactions.Restrictions
import im.conversations.android.xmpp.model.state.Composing
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Position of a bubble in a run of merged messages, in reading (chronological) order. */
enum class GroupPosition {
    SINGLE,
    FIRST,
    MIDDLE,
    LAST;

    val isStart: Boolean
        get() = this == SINGLE || this == FIRST

    /** The bottom bubble of a group carries the tail, the avatar and the larger gap below. */
    val isEnd: Boolean
        get() = this == SINGLE || this == LAST
}

enum class MessageKind {
    TEXT,
    EMOJI,
    /** Placeholder text: undecryptable, PGP, deleted file, … rendered in italics. */
    INFO,
    IMAGE,
    /** A small webp/png picture, drawn without a bubble like Telegram's stickers. */
    STICKER,
    AUDIO,
    FILE,
    LOCATION,
    CALL,
    /** A message that is only a sticker-pack link: a card with the host and an "Add" button. */
    STICKER_PACK,
}

enum class DeliveryStatus {
    NONE,
    SENDING,
    SENT,
    DELIVERED,
    READ,
    FAILED,
    CANCELLED,
    OFFERED,
}

enum class Security {
    NONE,
    ENCRYPTED,
    VERIFIED,
}

internal fun messageSecurity(parts: List<Pair<Int, FingerprintStatus?>>): Security =
    parts.minOf { (encryption, trust) ->
        when {
            encryption == Message.ENCRYPTION_NONE -> Security.NONE
            trust?.isVerified == true -> Security.VERIFIED
            else -> Security.ENCRYPTED
        }
    }

enum class FileState {
    /** Offered by the peer, not downloaded yet. */
    REMOTE,
    /** A link that may be a file; size unknown until checked. */
    CHECK_SIZE,
    DOWNLOADING,
    UPLOADING,
    LOCAL,
}

/**
 * [reactors]: who reacted, shown instead of [count] ([chipShowsReactors]); empty shows the count. [avatarsPending]: a cached-only
 * snapshot lacks one of their avatars.
 */
@Immutable
data class ReactionChip(
    val emoji: String,
    val count: Int,
    val mine: Boolean,
    val reactors: List<Reader> = emptyList(),
    val avatarsPending: Boolean = false,
)

@Immutable
data class MediaInfo(val width: Int, val height: Int, val isVideo: Boolean, val progress: Int = -1)

@Immutable
data class FileInfo(
    val title: String,
    val subtitle: String?,
    val state: FileState,
    /** 0..100 while transferring, -1 otherwise. */
    val progress: Int = -1,
)

@Immutable
data class CallInfo(
    val title: String,
    val duration: String?,
    val missed: Boolean,
    @param:DrawableRes val icon: Int,
)

@Immutable
data class MessageActions(
    val canReply: Boolean = false,
    val canCopy: Boolean = false,
    val canEdit: Boolean = false,
    val canRetry: Boolean = false,
    val canShare: Boolean = false,
    val canReact: Boolean = false,
    val canRemoveReaction: Boolean = false,
    val canDownload: Boolean = false,
    val canSave: Boolean = false,
    val canCancel: Boolean = false,
    /** "Delete": always possible locally; [ChatSnapshot.canRetract] adds "for everyone". */
    val canDelete: Boolean = false,
    val canViewHistory: Boolean = false,
    val canShowError: Boolean = false,
    val canOpenWith: Boolean = false,
    val canDeleteFile: Boolean = false,
    val canCopyUrl: Boolean = false,
    /** Label of "copy link" by the scheme of the first link in the text; null = no link. */
    @param:StringRes val copyLinkLabel: Int? = null,
) {
    val any: Boolean
        get() =
            canReply || canCopy || canEdit || canRetry || canShare || canReact || canDownload ||
                canSave || canCancel || canDelete || canViewHistory || canShowError || canOpenWith ||
                canDeleteFile || canCopyUrl || copyLinkLabel != null

    companion object {
        val NONE = MessageActions()
    }
}

sealed interface ChatItem {
    val key: String
    val contentType: Int
    /** Date of the item, shown in the floating date chip while scrolling. */
    val day: String
}

@Immutable
data class MessageItem(
    override val key: String,
    override val day: String,
    val isOutgoing: Boolean,
    val position: GroupPosition,
    val kind: MessageKind,
    val text: AnnotatedString,
    val time: String,
    /** Replaces [time] while sending a file or after a known failure ("File too large"). */
    val statusText: String? = null,
    val status: DeliveryStatus = DeliveryStatus.NONE,
    val security: Security = Security.NONE,
    val edited: Boolean = false,
    /** Group chats: name above the first bubble of a run of received messages. */
    val senderName: String? = null,
    val senderColor: Int = 0,
    /** Public channels: the sender is in the user's contacts; anyone else may take the same name. */
    val senderIsContact: Boolean = false,
    /** Group chats: avatar next to the last bubble of a run of received messages. */
    val showAvatar: Boolean = false,
    val avatar: Bitmap? = null,
    val avatarLetter: String = "",
    /** Non-null for received messages that fail the trust check of the classic screen. */
    val trustWarning: String? = null,
    /**
     * Somebody asked to delete this encrypted message without proving to be the author; it is
     * kept (see ModerationManager.handleUserRetraction) and the bubble says so.
     */
    val retractUnverified: Boolean = false,
    val reactions: List<ReactionChip> = emptyList(),
    /** Who reacted, as the "who reacted" sheet lists them; a rename or a swap that keeps the chips equal still changes the item. */
    val reactors: List<ReactorRow> = emptyList(),
    val media: MediaInfo? = null,
    val file: FileInfo? = null,
    val call: CallInfo? = null,
    val audioDurationMs: Int = 0,
    val actions: MessageActions = MessageActions.NONE,
    /** Tatrak: a video that is compressed before it is a message (XmppConnectionService.compressingVideos). */
    val compressing: Boolean = false,
    /** XEP-0461: the answered message above the content. */
    val reply: ReplyHeader? = null,
    /** Tatrak: text under the attachment (Message.CAPTION), whatever state the attachment is in. */
    val caption: AnnotatedString? = null,
    /**
     * Tatrak: a message with further files (XEP-0447): each file's own item (its uuid as key, [media]
     * or [file]), the message's own file first; empty otherwise.
     */
    val files: List<MessageItem> = emptyList(),
    /**
     * Tatrak: epoch ms when this device stored a received message (Message.TIME_RECEIVED); null for
     * own messages and when unknown. Raw so only the open menu formats it, with [sentAt] beside it.
     */
    val receivedAt: Long? = null,
    /** Message.getTimeSent when [receivedAt] is known; 0 when the menu shows no times. */
    val sentAt: Long = 0L,
    /** Tatrak: the key line of the long-press menu; null for call records. */
    val encryptionKey: KeyInfo? = null,
    val albumKeys: List<KeyInfo> = emptyList(),
    /** Tatrak, private groups: who has read this own message or a later one (their read markers). */
    val readBy: List<String> = emptyList(),
    /** Tatrak, [ReadMarks.MENU]: avatars of the first three of [readBy] for the menu line; empty in the other modes. */
    val readByAvatars: List<Bitmap?> = emptyList(),
) : ChatItem {
    override val contentType: Int
        get() = kind.ordinal * 2 + if (isOutgoing) 1 else 0
}

/**
 * How a message was encrypted, for the long-press menu: the method (CryptoHelper.encryptionTypeToText),
 * the OMEMO key's trust and its fingerprint as two lines of four 8-digit groups.
 */
@Immutable
data class KeyInfo(@StringRes val method: Int, @StringRes val trust: Int? = null, val fingerprint: String? = null)

/** The menu's trust word for an OMEMO key; [own]: the key of this device. */
@StringRes
internal fun keyTrustLabel(status: FingerprintStatus?, own: Boolean): Int =
    when {
        own -> R.string.tatrak_chat_key_this_device
        status == null -> R.string.tatrak_chat_key_unknown
        status.isVerified -> R.string.tatrak_chat_key_verified
        status.isCompromised -> R.string.tatrak_chat_key_compromised
        status.isTrusted -> R.string.tatrak_chat_key_trusted
        else -> R.string.tatrak_chat_key_untrusted
    }

/** An OMEMO fingerprint ("05" + 64 hex digits) as two lines of four 8-digit groups. */
internal fun fingerprintLines(fingerprint: String): String =
    // "05" is the key type byte, left out as the classic key screens do
    fingerprint.substring(2).chunked(8).chunked(4).joinToString("\n") { it.joinToString(" ") }

/**
 * [targetKey] is null when the answered message isn't loaded or no longer exists (a tap then looks for it in
 * older history, [ChatActions.openReply]); [thumbnail]: its picture is
 * drawn beside the text (see [hasReplyThumbnail]).
 */
@Immutable
data class ReplyHeader(
    val name: String,
    val text: String,
    val color: Int,
    val targetKey: String?,
    val thumbnail: Boolean = false,
)

@Immutable
data class DateItem(override val key: String, override val day: String) : ChatItem {
    override val contentType: Int
        get() = 100
}

@Immutable
data class UnreadItem(override val key: String, override val day: String, val count: Int) :
    ChatItem {
    override val contentType: Int
        get() = 101
}

@Immutable
data class ServiceItem(
    override val key: String,
    override val day: String,
    val text: AnnotatedString,
    /** MessageAdapter's status icon: paused notifications, the contact's night time. */
    @DrawableRes val icon: Int = 0,
    /** MessageAdapter's avatar on a read row: the reader, or the readers combined. */
    val avatar: Bitmap? = null,
) : ChatItem {
    constructor(key: String, day: String, text: String) : this(key, day, AnnotatedString(text))

    override val contentType: Int
        get() = 102
}

/** A reader on an avatar row or in the menu line; [avatar] is null until the full pass (cached avatars only). */
@Immutable
data class Reader(val name: String, val avatar: Bitmap?)

/**
 * Tatrak, [ReadMarks.AVATARS]: the read row as avatars, the same readers as the text row would name;
 * [description] is that row's sentence, for TalkBack.
 */
@Immutable
data class ReadersItem(
    override val key: String,
    override val day: String,
    val readers: List<Reader>,
    val description: String,
) : ChatItem {
    override val contentType: Int
        get() = 104
}

/** The classic "Load more messages" row: asks the server archive again (after Clear history, or an empty chat). */
@Immutable
data class LoadMoreItem(override val day: String) : ChatItem {
    override val key: String
        get() = "load-more"

    override val contentType: Int
        get() = 103
}

@Immutable
data class ChatHeader(
    val title: String = "",
    val subtitle: String? = null,
    /** Typing / online: subtitle drawn in the accent color. */
    val subtitleActive: Boolean = false,
    /** The chat's account, shown before the subtitle while more than one account exists, so a reply goes from the right one. */
    val account: String? = null,
    val avatar: Bitmap? = null,
    val isGroup: Boolean = false,
    val isMuted: Boolean = false,
    val isPinned: Boolean = false,
    val isOnline: Boolean = false,
    /** The contact has their app open now; [isOnline] alone means only connected. */
    val isInApp: Boolean = false,
    /** One-to-one chat: the call button (the classic screen shows it for every such chat). */
    val canCall: Boolean = false,
    val canVideo: Boolean = false,
    /** A call with this contact is running: the button returns to it. */
    val ongoingCall: Boolean = false,
    /** Null when blocking is not available (group, or the server lacks it). */
    val isBlocked: Boolean? = null,
    /** [title] with look-alike characters marked, when the title is a stranger's address. */
    val styledTitle: AnnotatedString? = null,
)

/** The classic snackbar of ConversationFragment.updateSnackBar: its text and button, if any. */
enum class ChatBanner(@StringRes val text: Int, @StringRes val button: Int? = null) {
    ACCOUNT_DISABLED(R.string.this_account_is_disabled, R.string.enable),
    ACCOUNT_LOGGED_OUT(R.string.this_account_is_logged_out, R.string.log_in),
    BLOCKED(R.string.contact_blocked, R.string.unblock),
    ADD_BACK(R.string.contact_added_you, R.string.add_back),
    ALLOW_SUBSCRIPTION(R.string.contact_asks_for_presence_subscription, R.string.allow),
    CONNECTING(R.string.tatrak_connecting),
    // a group not joined while the account is online, by MucOptions.Error
    NICK_IN_USE(R.string.nick_in_use, R.string.edit),
    JOINING(R.string.joining_conference),
    SERVER_NOT_FOUND_RETRY(R.string.remote_server_not_found, R.string.try_again),
    SERVER_NOT_FOUND_LEAVE(R.string.remote_server_not_found, R.string.leave),
    SERVER_TIMEOUT_RETRY(R.string.remote_server_timeout, R.string.try_again),
    SERVER_TIMEOUT_LEAVE(R.string.remote_server_timeout, R.string.leave),
    PASSWORD_REQUIRED(R.string.conference_requires_password, R.string.enter_password),
    BANNED(R.string.conference_banned, R.string.leave),
    MEMBERS_ONLY(R.string.conference_members_only, R.string.leave),
    RESOURCE_CONSTRAINT(R.string.conference_resource_constraint, R.string.try_again),
    KICKED(R.string.conference_kicked, R.string.join),
    TECHNICAL_PROBLEMS(R.string.conference_technical_problems, R.string.try_again),
    UNKNOWN_ERROR(R.string.conference_unknown_error, R.string.try_again),
    INVALID_NICK(R.string.invalid_muc_nick, R.string.edit),
    SHUTDOWN(R.string.conference_shutdown, R.string.try_again),
    DESTROYED(R.string.conference_destroyed, R.string.leave),
    NON_ANONYMOUS(R.string.tatrak_chat_non_anonymous_room_warning, R.string.join),
    PGP_PENDING(R.string.openpgp_messages_found, R.string.decrypt),
    /** The button opens [BlockMenu]. */
    STRANGER(R.string.received_message_from_stranger, R.string.block),
}

/**
 * ConversationFragment.showBlockSubmenu: the stranger banner's Block button, and a long press on
 * Add back / Allow. "Block entire domain" is always there; [blockContact] for an address with a
 * local part; [reject] (stopPresenceUpdatesTo) for a pending request from someone not a stranger.
 */
@Immutable
data class BlockMenu(val blockContact: Boolean, val reject: Boolean)

@Immutable
data class EditPreview(val uuid: String, val text: String)

@Immutable
data class ComposerInfo(
    val canWrite: Boolean = true,
    /** OpenPGP is selected for this chat; sending is left to the classic screen. */
    val requiresClassic: Boolean = false,
    val hint: String = "",
    val editing: EditPreview? = null,
    /** The chat's next encryption when the classic menu shows its choice; null when it is hidden. */
    val encryption: Int? = null,
    /** A group we take part in: "@" offers the participants. */
    val mentions: Boolean = false,
    /** The build may read phone contacts: the attach menu offers Contact, as ConversationFragment does. */
    val contacts: Boolean = false,
    /**
     * The chat allows scheduling (plaintext or OMEMO, writable, no edit); the composer adds its own conditions (text,
     * no reply, attachments, recording or private message) before the send button offers it.
     */
    val canSchedule: Boolean = false,
)

@Immutable
data class ChatState(
    val loaded: Boolean = false,
    val conversationUuid: String? = null,
    /** Changes whenever another conversation is bound; resets the initial scroll. */
    val generation: Int = 0,
    val header: ChatHeader = ChatHeader(),
    /** Newest first, for a reverse-layout list. */
    val items: List<ChatItem> = emptyList(),
    val unreadCount: Int = 0,
    val banner: ChatBanner? = null,
    /** Non-null for the banners that have the classic block menu. */
    val blockMenu: BlockMenu? = null,
    val composer: ComposerInfo = ComposerInfo(),
    /** This chat's own wallpaper spec; null follows the app-wide setting. */
    val wallpaper: String? = null,
    /** Received messages that mention our nick and were unread here, oldest first ([MentionTracker]). */
    val mentions: List<String> = emptyList(),
    /** The open composer's reply target if its thumbnail is available in this snapshot. */
    val replyThumbnailUuid: String? = null,
    val contactZone: ZoneId? = null,
    /** This chat's scheduled messages in due order, from the dispatcher's memory. */
    val scheduled: List<ScheduledStore.Row> = emptyList(),
)

/** Inputs of [ChatSnapshot.build] that come from the UI rather than the service. */
data class SnapshotParams(
    val palette: TextPalette,
    val unreadAnchorUuid: String?,
    val avatarSize: Int,
    val avatarsCachedOnly: Boolean,
    val generation: Int,
    val showLastSeen: Boolean,
    /** The bound chat's pending mentions. */
    val mentions: MentionTracker,
    /** The chat-list preview: nothing is asked of the contact or their server (entity time, last activity). */
    val preview: Boolean = false,
    val replyUuid: String? = null,
    val readMarks: ReadMarks = ReadMarks.AVATARS,
)

/** Formatted bodies keyed by message uuid, body and colors; formatting is the costly part. */
class FormattedTextCache(private val size: Int = 1024) {
    private val cache = LruCache<String, AnnotatedString>(size)

    fun prepare(messageCount: Int) {
        cache.resize(maxOf(size, messageCount))
    }

    fun getOrPut(key: String, create: () -> AnnotatedString): AnnotatedString =
        cache.get(key) ?: create().also { cache.put(key, it) }
}

object ChatSnapshot {

    /** The conditions ModerationManager.retract checks before sending. */
    fun canRetract(conversation: Conversation, message: Message): Boolean =
        !message.isDeleted &&
            message.type != Message.TYPE_RETRACTED &&
            (message.status == Message.STATUS_SEND ||
                message.status == Message.STATUS_SEND_RECEIVED ||
                message.status == Message.STATUS_SEND_DISPLAYED) &&
            (conversation.mode != Conversational.MODE_MULTI ||
                message.isPrivateMessage ||
                (conversation.mucOptions.occupantId() &&
                    conversation.mucOptions.participating() &&
                    message.serverMsgId != null))

    /** The message items of [messages] as [build] makes them, without the header (it needs the running service). */
    @androidx.annotation.VisibleForTesting
    internal fun items(
        context: Context,
        service: XmppConnectionService,
        conversation: Conversation,
        params: SnapshotParams,
        messages: List<Message>,
    ): List<ChatItem> {
        val carried = carriedMarkers(messages)
        return Builder(context, service, conversation, params, FormattedTextCache()).items(messages.filter { it.type != Message.TYPE_HIDDEN }, carried)
    }

    /**
     * Tatrak: a hidden ("delete for me") message's read markers, by the uuid of the visible message before it: its
     * readers have read that one too, and the walk never sees the hidden one.
     */
    internal fun carriedMarkers(messages: List<Message>): Map<String, Set<ReadByMarker>> {
        val carried = HashMap<String, Set<ReadByMarker>>()
        var pending: HashSet<ReadByMarker>? = null
        for (i in messages.indices.reversed()) {
            val message = messages[i]
            if (message.type == Message.TYPE_HIDDEN) {
                if (message.readByMarkers.isNotEmpty()) (pending ?: HashSet<ReadByMarker>().also { pending = it }) += message.readByMarkers
            } else if (pending != null) {
                carried[message.uuid] = pending
                pending = null
            }
        }
        return carried
    }

    fun build(
        context: Context,
        service: XmppConnectionService,
        conversation: Conversation,
        params: SnapshotParams,
        textCache: FormattedTextCache,
    ): ChatState {
        val compressing = service.compressingVideos.map { it.message }.filter { it.conversation === conversation } // before the messages: it is in one of them
        val messages = ArrayList<Message>()
        conversation.populateWithMessages(messages)
        val sent = if (compressing.isEmpty()) emptySet() else messages.flatMapTo(HashSet()) { m -> m.children.map { it.uuid } + m.uuid }
        val rows = compressing.filter { it.uuid !in sent }
        for (video in rows) messages.add(messages.indexOfLast { it.timeSent <= video.timeSent } + 1, video)
        val carried = carriedMarkers(messages)
        messages.removeAll { it.type == Message.TYPE_HIDDEN }
        textCache.prepare(messages.size)
        val builder = Builder(context, service, conversation, params, textCache, rows)
        val banner = banner(conversation)
        val contactZone = if (!params.preview && ContactLocalTime.always(context)) ContactLocalTime.zone(service, conversation) else null
        val showNight = !params.preview && contactZone == null && ContactLocalTime.night(context)
        return ChatState(
            loaded = true,
            conversationUuid = conversation.uuid,
            generation = params.generation,
            header =
                header(context, service, conversation, params.avatarSize, params.avatarsCachedOnly, params.showLastSeen, query = !params.preview),
            items = withStatusRows(context, service, conversation, builder.items(messages, carried), query = showNight),
            contactZone = contactZone,
            unreadCount = conversation.unreadCount(),
            banner = banner,
            blockMenu = if (banner == ChatBanner.STRANGER || banner == ChatBanner.ADD_BACK || banner == ChatBanner.ALLOW_SUBSCRIPTION) blockMenu(conversation) else null,
            composer = composer(context, conversation),
            wallpaper = conversation.tatrakWallpaper,
            mentions = builder.mentions(messages),
            replyThumbnailUuid = params.replyUuid?.takeIf { uuid ->
                messages.firstOrNull { it.uuid == uuid }?.let(::hasReplyThumbnail) == true
            },
            scheduled = if (params.preview) emptyList() else scheduledFor(service, conversation.uuid),
        )
    }

    /** Also the profile's header. */
    internal fun header(
        context: Context,
        service: XmppConnectionService,
        conversation: Conversation,
        avatarSize: Int,
        cachedOnly: Boolean,
        showLastSeen: Boolean,
        /** False: no XEP-0012 query for an offline contact's last activity. */
        query: Boolean = true,
    ): ChatHeader {
        val isGroup = conversation.mode == Conversational.MODE_MULTI
        // read once, so the subtitle and the dot cannot disagree
        val online = !isGroup && ChatListSnapshot.isOnline(conversation.contact)
        val inApp = online && ChatListSnapshot.isInApp(conversation.contact, showLastSeen)
        var active = false
        val subtitle: String? =
            if (isGroup) {
                val mucOptions = conversation.mucOptions
                val count = mucOptions.userCount
                // the classic screen's typing row (ConversationFragment.updateStatusMessages); "stopped typing" is left out as in one-to-one chats
                val typing = mucOptions.getUsersWithChatState(5).takeIf { it.chatState == Composing::class.java }?.users.orEmpty()
                active = typing.isNotEmpty()
                when {
                    typing.size == 1 -> context.getString(R.string.contact_is_typing, typing[0].displayName)
                    typing.size > 1 -> context.getString(R.string.contacts_are_typing, UIHelper.concatNames(typing))
                    mucOptions.isPrivateAndNonAnonymous || count < 1 -> null
                    else -> context.resources.getQuantityString(R.plurals.x_participants, count, count)
                }
            } else if (isTyping(conversation)) {
                active = true
                context.getString(R.string.tatrak_typing)
            } else if (showLastSeen) {
                val contact = conversation.contact
                val account = contact.account
                var interaction = if (online) contact.lastUserInteraction else LastUserInteraction.none()
                val connection = account.xmppConnection
                if (interaction is LastUserInteraction.None && query && connection != null && contact.presences.isEmpty()) {
                    // offline: ask the contact's server (XEP-0012), cached; nothing if it can't tell
                    connection.getManager(LastActivityManager::class.java)
                        .lastSeen(contact)
                        ?.let { interaction = LastUserInteraction.idle(it) }
                }
                active = inApp || interaction is LastUserInteraction.Online
                val idle = interaction as? LastUserInteraction.Idle
                when {
                    inApp -> context.getString(R.string.tatrak_presence_in_app)
                    online && idle != null ->
                        context.getString(R.string.tatrak_presence_online_idle, UIHelper.readableTimeDifferenceFull(context, idle.since.toEpochMilli()))
                    online -> context.getString(R.string.presence_online)
                    else -> UIHelper.lastUserInteraction(context, interaction)
                }
            } else {
                null
            }
        val mutedTill = conversation.mutedTill
        val name = conversation.name
        return ChatHeader(
            title = chatTitle(context, conversation, name),
            styledTitle = styledChatTitle(context, conversation, name),
            subtitle = subtitle,
            subtitleActive = active,
            // as the chat list's rows: only while it shows several accounts' chats ("All accounts")
            account = if (service.accounts.size > 1 && AccountFilter.selected(service) == null) ChatListSnapshot.accountLabel(conversation.account, service.accounts) else null,
            avatar =
                service.avatarService.get(conversation, avatarSize, cachedOnly),
            isGroup = isGroup,
            isOnline = online,
            isInApp = inApp,
            isMuted = mutedTill != null && mutedTill.isAfter(Instant.now()),
            isPinned = conversation.isPinnedOnTop,
            canCall = !isGroup,
            canVideo = !isGroup && context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY),
            ongoingCall = !isGroup && ChatListSnapshot.hasOngoingCall(conversation),
            isBlocked =
                if (!isGroup &&
                    conversation.account.xmppConnection?.getManager(BlockingManager::class.java)?.hasFeature() == true
                ) {
                    conversation.isBlocked
                } else {
                    null
                },
        )
    }

    private fun isTyping(conversation: Conversation): Boolean {
        val connection = conversation.account.xmppConnection ?: return false
        return connection.getManager(ChatStateManager::class.java).getIncoming(conversation.address) ==
            Composing::class.java
    }

    /** ConversationFragment.updateSnackBar in its order, then [ChatBanner.CONNECTING] where the classic screen shows nothing. */
    @androidx.annotation.VisibleForTesting
    internal fun banner(conversation: Conversation): ChatBanner? {
        if (conversation.status == Conversation.STATUS_ARCHIVED) return null
        val account = conversation.account
        val connection = account.xmppConnection
        val contact = if (conversation.mode == Conversational.MODE_SINGLE) conversation.contact else null
        return when (account.status) {
            Account.State.DISABLED -> ChatBanner.ACCOUNT_DISABLED
            Account.State.LOGGED_OUT -> ChatBanner.ACCOUNT_LOGGED_OUT
            else ->
                subscriptionBanner(
                    conversation.isBlocked,
                    SubscriptionRequests.isActive(contact),
                    contact?.showInRoster() == true,
                )
        }
            ?: laterBanner(
                conversation.mode == Conversational.MODE_MULTI && !conversation.mucOptions.online() && account.status == Account.State.ONLINE,
                { mucBanner(conversation.mucOptions.error, conversation.receivedMessagesCount() > 0) },
                // hasPendingPgpIntent reads the connection's decryption service
                { connection != null && account.hasPendingPgpIntent(conversation) },
                {
                    connection?.getManager(BlockingManager::class.java)?.hasFeature() == true &&
                        conversation.countMessages() != 0 &&
                        !conversation.isBlocked &&
                        conversation.isWithStranger
                },
                { account.isOnlineAndConnected },
            )
    }

    internal fun blockMenu(conversation: Conversation): BlockMenu? {
        if (conversation.mode != Conversational.MODE_SINGLE) return null
        return BlockMenu(
            blockContact = conversation.address.local != null,
            reject = !conversation.isWithStranger && SubscriptionRequests.isActive(conversation.contact),
        )
    }

    /** ConversationFragment.updateStatusMessages: "Load more messages" above the oldest item, the contact's status row below the newest. */
    private fun withStatusRows(context: Context, service: XmppConnectionService, conversation: Conversation, items: List<ChatItem>, query: Boolean): List<ChatItem> {
        val status = contactStatus(context, service, conversation, items.firstOrNull()?.day.orEmpty(), query)
        val loadMore = showLoadMore(conversation)
        if (status == null && !loadMore) return items
        val all = ArrayList<ChatItem>(items.size + 2)
        status?.let { all += it }
        all += items
        if (loadMore) all += LoadMoreItem(items.lastOrNull()?.day.orEmpty())
        return all
    }

    /** ConversationFragment.showLoadMoreMessages. */
    internal fun showLoadMore(conversation: Conversation): Boolean {
        val connection = conversation.account.xmppConnection ?: return false
        val archive = connection.getManager(MessageArchiveManager::class.java)
        val mamSupport =
            if (conversation.mode == Conversational.MODE_SINGLE) archive.hasFeature() else conversation.mucOptions.mamSupport()
        return loadMoreRow(
            mamSupport && !conversation.contact.isBlocked,
            conversation.lastClearHistory?.timestamp(),
            conversation.countMessages() == 0 && conversation.messagesLoaded.get() && conversation.hasMessagesLeftOnServer(),
        ) { archive.queryInProgress(conversation) }
    }

    /** The one-to-one part of ConversationFragment.updateStatusMessages without the typing rows (the header shows typing). */
    private fun contactStatus(context: Context, service: XmppConnectionService, conversation: Conversation, day: String, query: Boolean): ServiceItem? {
        if (conversation.mode != Conversational.MODE_SINGLE) return null
        val connection = conversation.account.xmppConnection ?: return null
        val state = connection.getManager(ChatStateManager::class.java).getIncoming(conversation.address)
        if (state == Composing::class.java || state == Paused::class.java) return null
        return contactStatusRow(
            context,
            conversation.name,
            conversation.contact.shownStatus == Presence.Availability.DND,
            if (query) ProfileTimeZone.contactTime(service, conversation) else null,
            EntityTimeManager.noRecentMessages(conversation),
            day,
        )
    }

    private fun composer(context: Context, conversation: Conversation): ComposerInfo {
        val isGroup = conversation.mode == Conversational.MODE_MULTI
        val participating = !isGroup || conversation.mucOptions.participating()
        val correcting = conversation.correctingMessage
        // a group private message's hint is the composer's (ChatViewModel.privateTo), not this background snapshot's
        val hint =
            when {
                correcting != null -> context.getString(R.string.send_corrected_message)
                !participating -> context.getString(R.string.you_are_not_participating)
                else -> UIHelper.getMessageHint(context, conversation)
            }
        return ComposerInfo(
            canWrite = participating,
            requiresClassic = conversation.nextEncryption == Message.ENCRYPTION_PGP,
            hint = hint,
            encryption =
                conversation.nextEncryption.takeIf {
                    ConversationMenuConfigurator.isEncryptionMenuVisible(conversation)
                },
            editing = correcting?.let { EditPreview(it.uuid, UIHelper.shorten(it.bodyWithoutReplyFallback).toString()) },
            mentions = isGroup && participating,
            contacts = QuickConversationsService.isContactListIntegration(context),
            canSchedule =
                participating && correcting == null &&
                    (conversation.nextEncryption == Message.ENCRYPTION_NONE || conversation.nextEncryption == Message.ENCRYPTION_AXOLOTL),
        )
    }

    /**
     * [Message.isValidInSession] for every message of [messages] (the conversation's list, oldest
     * first) in two passes. Calling it per message walks the neighbours each time, which is
     * quadratic over long runs of received messages (~0.5 s for 3000 messages, benchmark build).
     */
    internal fun validInSession(messages: List<Message>, nextEncryption: Int): BooleanArray {
        fun own(message: Message) = !message.isCarbon && message.status != Message.STATUS_RECEIVED
        val past = IntArray(messages.size)
        var last = Message.ENCRYPTION_NONE
        for (i in messages.indices) {
            past[i] = last
            if (own(messages[i])) last = messages[i].encryption
        }
        val valid = BooleanArray(messages.size)
        var next = nextEncryption
        for (i in messages.indices.reversed()) {
            val pastEncryption = cleanedEncryption(past[i])
            val futureEncryption = cleanedEncryption(next)
            val inUnencryptedSession =
                pastEncryption == Message.ENCRYPTION_NONE ||
                    futureEncryption == Message.ENCRYPTION_NONE ||
                    pastEncryption != futureEncryption
            valid[i] = inUnencryptedSession || cleanedEncryption(messages[i].encryption) == pastEncryption
            if (own(messages[i])) next = messages[i].encryption
        }
        return valid
    }

    /**
     * Reply targets of one snapshot: [Conversation.findMessageWithServerMsgId] and
     * [Conversation.findMessageWithUuidOrRemoteId] (without filters) as maps over the copied list,
     * keeping their first-match order; each call of those walks the whole list under its lock.
     */
    internal class MessageIndex(messages: List<Message>) {
        private val byServerId = HashMap<String, Message>()
        private val byUuidOrRemoteId = HashMap<String, Message>()

        init {
            for (message in messages) {
                message.serverMsgId?.let { byServerId.putIfAbsent(it, message) }
                byUuidOrRemoteId.putIfAbsent(message.uuid, message)
                message.remoteMsgId?.let { byUuidOrRemoteId.putIfAbsent(it, message) }
            }
        }

        fun withServerMsgId(id: String): Message? = byServerId[id]

        fun withUuidOrRemoteId(id: String): Message? = byUuidOrRemoteId[id]
    }

    /** Message.getCleanedEncryption, which is private. */
    private fun cleanedEncryption(encryption: Int) =
        when (encryption) {
            Message.ENCRYPTION_DECRYPTED, Message.ENCRYPTION_DECRYPTION_FAILED -> Message.ENCRYPTION_PGP
            Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE, Message.ENCRYPTION_AXOLOTL_FAILED ->
                Message.ENCRYPTION_AXOLOTL
            else -> encryption
        }

    private class Builder(
        private val context: Context,
        private val service: XmppConnectionService,
        private val conversation: Conversation,
        private val params: SnapshotParams,
        private val textCache: FormattedTextCache,
        /** Videos shown before they are messages; there is nothing to do with one but to cancel it. */
        private val compressing: List<Message> = emptyList(),
    ) {
        private val isGroup = conversation.mode == Conversational.MODE_MULTI
        private val zone = ZoneId.systemDefault()
        private val locale: Locale = context.resources.configuration.locales[0]
        private val timeFormat =
            DateTimeFormatter.ofPattern(
                if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a",
                locale,
            )
        private val dayMonth = DateTimeFormatter.ofPattern("d MMMM", locale)
        private val fullDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
        private val today = LocalDate.now(zone)
        private val dayLabels = HashMap<LocalDate, String>()
        private val avatars = HashMap<String, Bitmap?>()
        private val you by lazy { context.getString(R.string.tatrak_you) }
        private val linkStyles =
            TextLinkStyles(style = SpanStyle(color = Color(params.palette.link)))
        private val linkStylesOutgoing =
            TextLinkStyles(style = SpanStyle(color = Color(params.palette.linkOutgoing)))
        private val highlightNick =
            if (isGroup) {
                conversation.mucOptions.actualNick?.let {
                    NotificationService.generateNickHighlightPattern(it)
                }
            } else {
                null
            }

        fun mentions(messages: List<Message>): List<String> = params.mentions.update(messages, highlightNick)

        /** Set by [items] before any reply is resolved. */
        private var index = MessageIndex(emptyList())

        /**
         * Set by [items]: "… have read up to this point" rows (text and readers) by message index, readers of own
         * messages by uuid, and in [ReadMarks.MENU] the first three readers' avatars by uuid.
         */
        private var readRows: Map<Int, Pair<String, List<MucOptions.User>>> = emptyMap()
        private var readers: Map<String, List<String>> = emptyMap()
        private var readerAvatars: Map<String, List<Bitmap?>> = emptyMap()
        /** Own messages some member's marker covers, resolved to a current user or not (a reader who left read it too). */
        private var readByAnyone: Set<String> = emptySet()

        fun items(messages: List<Message>, carried: Map<String, Set<ReadByMarker>> = emptyMap()): List<ChatItem> {
            index = MessageIndex(messages)
            readMarks(messages, carried)
            val items = ArrayList<ChatItem>(messages.size + 8)
            val anchor = params.unreadAnchorUuid
            val anchorIndex = if (anchor == null) -1 else messages.indexOfFirst { it.uuid == anchor }
            val days = messages.map { Instant.ofEpochMilli(it.timeSent).atZone(zone).toLocalDate() }
            val validInSession = validInSession(messages, conversation.nextEncryption)
            for (i in messages.indices) {
                val message = messages[i]
                val date = days[i]
                val day = dayLabel(date)
                val newDay = i == 0 || days[i - 1] != date
                if (newDay) {
                    items += DateItem("date-$date", day)
                }
                if (i == anchorIndex) {
                    val count = (i until messages.size).count {
                        messages[it].status == Message.STATUS_RECEIVED
                    }
                    if (count > 0) items += UnreadItem("unread", day, count)
                }
                if (message.type == Message.TYPE_STATUS) {
                    items += ServiceItem(message.uuid, day, message.body.orEmpty())
                    continue
                }
                val mergeTop =
                    !newDay && i != anchorIndex && i - 1 !in readRows && merge(messages[i - 1], message)
                val mergeBottom =
                    i + 1 < messages.size &&
                        days[i + 1] == date &&
                        i + 1 != anchorIndex &&
                        i !in readRows &&
                        merge(message, messages[i + 1])
                val position =
                    when {
                        mergeTop && mergeBottom -> GroupPosition.MIDDLE
                        mergeTop -> GroupPosition.LAST
                        mergeBottom -> GroupPosition.FIRST
                        else -> GroupPosition.SINGLE
                    }
                items += toItem(message, day, position, validInSession[i])
                readRows[i]?.let { (text, shown) -> items += readRow("read-${message.uuid}", day, text, shown) }
            }
            items.reverse()
            return items
        }

        /**
         * The walk of ConversationFragment.updateStatusMessages over group read markers, newest
         * first: a row under the message where a member's marker first shows (members who wrote
         * later are left out, as there), and for every own message all members whose marker is on
         * it or a later one.
         */
        private fun readMarks(messages: List<Message>, carried: Map<String, Set<ReadByMarker>>) {
            readRows = emptyMap()
            readers = emptyMap()
            readerAvatars = emptyMap()
            readByAnyone = emptySet()
            if (!isGroup) return
            val mucOptions = conversation.mucOptions
            if (!mucOptions.isPrivateAndNonAnonymous) return
            val allUsers = mucOptions.users
            // Telegram's way: no rows, the menu line shows the readers
            val menu = params.readMarks == ReadMarks.MENU
            val rows = HashMap<Int, Pair<String, List<MucOptions.User>>>()
            val byUuid = HashMap<String, List<String>>()
            val avatarsByUuid = HashMap<String, List<Bitmap?>>()
            val read = HashSet<String>()
            var avatarsSoFar = emptyList<Bitmap?>()
            val added = HashSet<ReadByMarker>() // markers in a row below and senders below
            val seen = HashSet<ReadByMarker>() // markers only
            val names = ArrayList<String>()
            var readersSoFar = emptyList<String>() // one copy per new reader, shared by the messages above it
            var everyone = false
            for (i in messages.indices.reversed()) {
                val message = messages[i]
                val markers = carried[message.uuid]?.let { message.readByMarkers + it } ?: message.readByMarkers
                for (marker in markers) {
                    if (!ReadByMarker.contains(marker, seen)) {
                        seen += marker
                        mucOptions.getUser(marker)?.let {
                            names += it.displayName
                            if (menu && avatarsSoFar.size < MaxReaderAvatars) avatarsSoFar = avatarsSoFar + userAvatar(it)
                        }
                    }
                }
                if (readersSoFar.size != names.size) readersSoFar = names.toList()
                // sent messages only: a failed or waiting one was not read; a private one reached one member,
                // so later public markers say nothing about it
                val sent =
                    message.status == Message.STATUS_SEND ||
                        message.status == Message.STATUS_SEND_RECEIVED ||
                        message.status == Message.STATUS_SEND_DISPLAYED
                val own = sent && message.type != Message.TYPE_STATUS && !message.isPrivateMessage
                if (own && seen.isNotEmpty()) read += message.uuid
                if (own && readersSoFar.isNotEmpty()) {
                    byUuid[message.uuid] = readersSoFar
                    if (menu) avatarsByUuid[message.uuid] = avatarsSoFar
                }
                if (everyone || menu) continue
                val shown = ArrayList<MucOptions.User>()
                for (marker in markers) {
                    if (!ReadByMarker.contains(marker, added)) {
                        added += marker
                        mucOptions.getUser(marker)?.let { shown += it }
                    }
                }
                val sender = ReadByMarker.from(message)
                val size = shown.size
                when {
                    size == 1 -> context.getString(R.string.contact_has_read_up_to_this_point, shown[0].displayName)
                    size in 2..4 -> context.getString(R.string.contacts_have_read_up_to_this_point, UIHelper.concatNames(shown))
                    size > 4 && ReadByMarker.allUsersRepresented(allUsers, markers, sender) ->
                        context.getString(R.string.everyone_has_read_up_to_this_point)
                    size > 4 ->
                        context.getString(R.string.contacts_and_n_more_have_read_up_to_this_point, UIHelper.concatNames(shown, 3), size - 3)
                    else -> null
                }?.let { rows[i] = it to shown }
                added += sender
                everyone = ReadByMarker.allUsersRepresented(allUsers, added)
            }
            readRows = rows
            readers = byUuid
            readerAvatars = avatarsByUuid
            readByAnyone = read
        }

        private fun readRow(key: String, day: String, text: String, shown: List<MucOptions.User>): ChatItem =
            if (params.readMarks == ReadMarks.AVATARS) {
                // resolved with every snapshot (a new avatar or name shows at once); past the stacked ones only
                // what the cache holds, for the sheet: a long list does not decode avatars nobody sees in the row
                ReadersItem(key, day, shown.mapIndexed { i, user -> Reader(user.displayName, userAvatar(user, cachedOnly = i >= MaxReaderAvatars)) }, text)
            } else {
                ServiceItem(key, day, AnnotatedString(text), avatar = readAvatar(shown))
            }

        /** One reader's own avatar: the user as resolved, so name and avatar are the same occupant. */
        private fun userAvatar(user: MucOptions.User, cachedOnly: Boolean = false): Bitmap? =
            service.avatarService.get(user, params.avatarSize, cachedOnly || params.avatarsCachedOnly)

        /**
         * The avatar MessageAdapter draws for the classic read row, from the same kind of status message
         * (its body plays no part); for one user, that user's avatar.
         */
        private fun readAvatar(shown: List<MucOptions.User>): Bitmap? {
            val status = Message.createStatusMessage(conversation, "")
            if (shown.size == 1) {
                status.counterpart = shown[0].fullJid
                status.trueCounterpart = shown[0].realJid
            } else {
                status.counterparts = shown
            }
            return service.avatarService.get(status, params.avatarSize, params.avatarsCachedOnly)
        }

        private fun dayLabel(date: LocalDate): String =
            dayLabels.getOrPut(date) {
                when {
                    date == today -> context.getString(R.string.today)
                    date == today.minusDays(1) -> context.getString(R.string.yesterday)
                    date.year == today.year -> dayMonth.format(date)
                    else -> fullDate.format(date)
                }
            }

        private fun toItem(
            message: Message,
            day: String,
            position: GroupPosition,
            validInSession: Boolean,
        ): MessageItem {
            val outgoing = message.status != Message.STATUS_RECEIVED
            val encryption = message.encryption
            val omemo = encryption == Message.ENCRYPTION_AXOLOTL
            val children = message.children
            val parts = if (omemo) listOf(message) + children else listOf(message)
            val fingerprints = parts.map { it.fingerprint }.distinct()
            val trusts = if (omemo) fingerprints.associateWith {
                it?.let { fingerprint -> conversation.account.axolotlService?.getFingerprintTrust(fingerprint) }
            } else emptyMap()
            val allTrusted = !omemo || parts.all { trusts[it.fingerprint]?.isTrusted == true }
            val trustWarning =
                if (encryption in 8..10) context.getString(R.string.tatrak_backup_pq_history)
                else if (!outgoing && message.type != Message.TYPE_RTP_SESSION && message.type != Message.TYPE_RETRACTED) {
                    // same condition as MessageAdapter.render(…, BubbleMessageItemViewHolder)
                    val inValidSession = validInSession && allTrusted
                    when {
                        inValidSession -> null
                        omemo && !allTrusted -> context.getString(R.string.not_trusted)
                        else -> context.getString(CryptoHelper.encryptionTypeToText(encryption))
                    }
                } else {
                    null
                }
            val showSender = isGroup && !outgoing && position.isStart
            val showAvatar = isGroup && !outgoing && position.isEnd
            val name = if (showSender || showAvatar) UIHelper.getMessageDisplayName(message) else null
            val receivedAt = if (outgoing) null else message.timeReceived
            // one copy for rows, chips and avatars: message.reactions may be replaced while we read it
            val reactionList = ImmutableList.copyOf(message.reactions)
            // built with every snapshot, not when the sheet opens (monocles #484 was about views): only map lookups
            val reactors = if (reactionList.isEmpty()) emptyList() else reactorRows(message, you, reactionList)
            val base =
                MessageItem(
                    key = message.uuid,
                    day = day,
                    isOutgoing = outgoing,
                    position = position,
                    kind = MessageKind.TEXT,
                    text = EMPTY,
                    time =
                        timeFormat.format(Instant.ofEpochMilli(message.timeSent).atZone(zone)),
                    statusText = statusText(message),
                    status =
                        when {
                            // Tatrak, groups: read once any member has read it (Telegram, Signal); DisplayedManager waits for all
                            message.uuid in readByAnyone -> DeliveryStatus.READ
                            outgoing -> deliveryStatus(message)
                            else -> DeliveryStatus.NONE
                        },
                    security = messageSecurity(parts.map { it.encryption to trusts[it.fingerprint] }),
                    edited = showsEdited(message),
                    senderName = if (showSender) name else null,
                    senderColor = if (name != null) UIHelper.getColorForName(name) else 0,
                    // in a private group nearly everyone is a contact
                    senderIsContact =
                        showSender && !conversation.mucOptions.isPrivateAndNonAnonymous &&
                            conversation.mucOptions.getUserOrStub(message).isKnownContact,
                    showAvatar = showAvatar,
                    avatar = if (showAvatar) avatar(message) else null,
                    avatarLetter = name?.firstOrNull()?.uppercase() ?: "",
                    trustWarning = trustWarning,
                    retractUnverified = parts.any { it.retractAttempt != 0L },
                    reactions = reactions(message, reactionList, reactors),
                    reactors = reactors,
                    actions = if (message in compressing) MessageActions.NONE else actions(message),
                    compressing = message in compressing,
                    reply = replyHeader(message),
                    receivedAt = receivedAt,
                    sentAt = if (receivedAt != null) message.timeSent else 0L,
                    encryptionKey = if (message.type == Message.TYPE_RTP_SESSION) null else keyInfo(message, trusts[message.fingerprint]),
                    albumKeys = if (fingerprints.size > 1) parts.map { keyInfo(it, trusts[it.fingerprint]) } else emptyList(),
                    readBy = readers[message.uuid].orEmpty(),
                    readByAvatars = readerAvatars[message.uuid].orEmpty(),
                )
            // Tatrak: after content(), so no attachment state (deleted, downloading, cancelled) hides it
            val caption = message.caption
            val item = content(message, base).let {
                if (caption.isNullOrBlank() || message.type == Message.TYPE_RETRACTED || message.type == Message.TYPE_HIDDEN) it
                else it.copy(caption = text(message, outgoing, caption))
            }
            if (children.isEmpty() || message.type == Message.TYPE_RETRACTED || message.type == Message.TYPE_HIDDEN) return item
            val files = listOf(filePart(message, base)) + children.map { filePart(it, base.copy(key = it.uuid, actions = actions(it))) }
            return item.copy(
                kind = if (files.any { it.media != null }) MessageKind.IMAGE else MessageKind.FILE,
                text = EMPTY,
                media = null,
                file = null,
                files = files,
                // the menu acts on the whole message; each file's own actions are a tap on it
                actions =
                    base.actions.copy(
                        canDelete = true,
                        canDownload = false,
                        canSave = false,
                        canCancel = false,
                        canOpenWith = false,
                        canDeleteFile = false,
                        canCopyUrl = false,
                        canShare = false,
                    ),
            )
        }

        /** One file of a message with further files: a tile or a file row, never text or a voice player. */
        private fun filePart(message: Message, base: MessageItem): MessageItem {
            val part = content(message, base)
            // a PDF has a preview size too, but only photos and videos are tiles (design: files are rows)
            val visual = message.mimeType?.let { it.startsWith("image/") || it.startsWith("video/") } != false
            if ((part.media != null && visual) || part.file != null) return part
            val title = message.fileName ?: UIHelper.getFileDescriptionString(context, message)
            val subtitle = part.text.text.ifEmpty { null } ?: message.fileParams.size?.let { UIHelper.filesizeToString(it) }
            if (!message.isDeleted) return part.copy(kind = MessageKind.FILE, text = EMPTY, media = null, file = FileInfo(title, subtitle, FileState.LOCAL))
            // a file gone from the device downloads again from its source; without one the row takes no tap (INFO)
            val remote = message.hasFileOnRemoteHost()
            return part.copy(
                kind = if (remote) MessageKind.FILE else MessageKind.INFO,
                text = EMPTY,
                media = null,
                file = FileInfo(title, subtitle, if (remote) FileState.REMOTE else FileState.LOCAL),
            )
        }

        /** The branch order of MessageAdapter.render, so every message lands in the same kind. */
        private fun content(message: Message, base: MessageItem): MessageItem {
            if (message.type == Message.TYPE_RETRACTED) {
                return info(base, context.getString(R.string.tatrak_message_deleted))
            }
            if (message.isAwaitingSource) {
                // an announced file (XEP-0447) whose source has not come yet: nothing to open or download
                val title = message.fileName ?: UIHelper.getFileDescriptionString(context, message)
                val waiting = context.getString(R.string.tatrak_file_waiting_for_sender)
                return info(base, context.getString(R.string.tatrak_file_waiting_for_sender_named, title))
                    .copy(file = FileInfo(title, waiting, FileState.LOCAL))
            }
            if (message.encryption == Message.ENCRYPTION_IMPORTED_PQ_UNAVAILABLE ||
                message.encryption == Message.ENCRYPTION_IMPORTED_PQ_FAILED) {
                return info(base, context.getString(R.string.tatrak_backup_pq_unavailable))
            }
            if (message.type == Message.TYPE_RTP_SESSION) {
                return base.copy(kind = MessageKind.CALL, call = call(message, base.isOutgoing))
            }
            val transferable = message.transferable
            val transferStatus = transferable?.status
            val unInitiatedButKnownSize = MessageUtils.unInitiatedButKnownSize(message)
            val encryption = message.encryption
            if (
                unInitiatedButKnownSize ||
                    message.isDeleted ||
                    (transferable != null && transferStatus != Transferable.STATUS_UPLOADING)
            ) {
                val description = UIHelper.getFileDescriptionString(context, message)
                // the name its sender announced (XEP-0446), else the kind of file
                val title = message.fileName ?: description
                val size = message.fileParams.size?.let { UIHelper.filesizeToString(it) }
                return when {
                    unInitiatedButKnownSize || transferStatus == Transferable.STATUS_OFFER ->
                        base.copy(
                            kind = MessageKind.FILE,
                            file = FileInfo(title, size, FileState.REMOTE),
                        )
                    transferStatus == Transferable.STATUS_OFFER_CHECK_FILESIZE ->
                        base.copy(
                            kind = MessageKind.FILE,
                            file =
                                FileInfo(
                                    title,
                                    context.getString(R.string.check_x_filesize, description),
                                    FileState.CHECK_SIZE,
                                ),
                        )
                    transferStatus == Transferable.STATUS_DOWNLOADING ||
                        transferStatus == Transferable.STATUS_CHECKING ->
                        base.copy(
                            kind = MessageKind.FILE,
                            file =
                                FileInfo(
                                    title,
                                    UIHelper.getMessagePreview(context, message).first.toString(),
                                    FileState.DOWNLOADING,
                                    transferable.progress,
                                ),
                        )
                    else -> info(base, UIHelper.getMessagePreview(context, message).first)
                }
            }
            if (
                message.isFileOrImage &&
                    encryption != Message.ENCRYPTION_PGP &&
                    encryption != Message.ENCRYPTION_DECRYPTION_FAILED
            ) {
                val params = message.fileParams
                val uploading = transferStatus == Transferable.STATUS_UPLOADING
                val progress = if (uploading) transferable.progress else -1
                return when {
                    params.width > 0 && params.height > 0 ->
                        base.copy(
                            kind = if (isSticker(message, params)) MessageKind.STICKER else MessageKind.IMAGE,
                            media =
                                MediaInfo(
                                    params.width,
                                    params.height,
                                    message.mimeType?.startsWith("video/") == true,
                                    progress,
                                ),
                        )
                    isVoice(message) ->
                        base.copy(kind = MessageKind.AUDIO, audioDurationMs = params.runtime)
                    else ->
                        base.copy(
                            kind = MessageKind.FILE,
                            file =
                                FileInfo(
                                    message.fileName ?: UIHelper.getFileDescriptionString(context, message),
                                    params.size?.let { UIHelper.filesizeToString(it) },
                                    if (uploading) FileState.UPLOADING else FileState.LOCAL,
                                    progress,
                                ),
                        )
                }
            }
            val account = conversation.account
            return when (encryption) {
                Message.ENCRYPTION_PGP ->
                    info(
                        base,
                        context.getString(
                            if (account.isPgpDecryptionServiceConnected) {
                                if (!account.hasPendingPgpIntent(conversation)) {
                                    R.string.message_decrypting
                                } else {
                                    R.string.pgp_message
                                }
                            } else {
                                R.string.install_openkeychain
                            }
                        ),
                    )
                Message.ENCRYPTION_DECRYPTION_FAILED ->
                    info(base, context.getString(R.string.decryption_failed))
                Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE ->
                    info(base, context.getString(R.string.not_encrypted_for_this_device))
                Message.ENCRYPTION_AXOLOTL_FAILED ->
                    info(base, context.getString(R.string.omemo_decryption_failed))
                else ->
                    when {
                        message.isGeoUri -> base.copy(kind = MessageKind.LOCATION)
                        message.bodyIsOnlyEmojis() && message.type != Message.TYPE_PRIVATE ->
                            base.copy(
                                kind = MessageKind.EMOJI,
                                text = AnnotatedString(message.body.trim()),
                            )
                        message.treatAsDownloadable() -> {
                            val description = UIHelper.getFileDescriptionString(context, message)
                            val host = runCatching { URI(message.body).host }.getOrNull()
                            base.copy(
                                kind = MessageKind.FILE,
                                file =
                                    FileInfo(
                                        message.fileName ?: description,
                                        if (host != null) {
                                            context.getString(
                                                R.string.check_x_filesize_on_host,
                                                description,
                                                host,
                                            )
                                        } else {
                                            context.getString(R.string.check_x_filesize, description)
                                        },
                                        FileState.CHECK_SIZE,
                                    ),
                            )
                        }
                        else -> {
                            val pack = StickerStore.packLink(message.body)
                            if (pack != null) {
                                base.copy(kind = MessageKind.STICKER_PACK, text = AnnotatedString(pack.toString()))
                            } else {
                                base.copy(kind = MessageKind.TEXT, text = text(message, base.isOutgoing))
                            }
                        }
                    }
            }
        }

        /** Looked up in this conversation only, the way the reference was made. */
        private fun replyHeader(message: Message): ReplyHeader? {
            val reply = message.replyTo ?: return null
            val parent =
                if (isGroup && !message.isPrivateMessage) {
                    index.withServerMsgId(reply.id)
                } else {
                    index.withUuidOrRemoteId(reply.id)
                }
            if (parent == null) {
                // the quote the sender put in the body is all we know
                // reply@to is peer text: an invalid JID's accessors throw AssertionError
                val name =
                    reply.to?.let { Jid.Invalid.getNullForInvalid(Jid.ofOrInvalid(it)) }
                        ?.let { it.resource ?: it.local }
                return ReplyHeader(
                    name ?: context.getString(R.string.tatrak_reply),
                    if (reply.parentDeleted) context.getString(R.string.tatrak_message_deleted) else fallbackQuote(message, reply),
                    0,
                    null,
                )
            }
            val name = UIHelper.getMessageDisplayName(parent)
            val text =
                if (isAttachment(parent) || parent.isGeoUri || parent.encryption == Message.ENCRYPTION_PGP ||
                    parent.type == Message.TYPE_RETRACTED || parent.type == Message.TYPE_HIDDEN) {
                    UIHelper.getMessagePreview(context, parent).first.toString()
                } else {
                    parent.bodyWithoutReplyFallback
                }
            val held =
                when {
                    parent.type == Message.TYPE_RETRACTED || parent.type == Message.TYPE_HIDDEN ||
                        parent.encryption == Message.ENCRYPTION_PGP || parent.isGeoUri -> null
                    isAttachment(parent) -> parent.caption
                    else -> text
                }
            return ReplyHeader(
                name,
                held?.let { quotedPart(message, reply, it) } ?: text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
                UIHelper.getColorForName(name),
                parent.uuid,
                hasReplyThumbnail(parent),
            )
        }

        private fun info(base: MessageItem, text: CharSequence) =
            base.copy(kind = MessageKind.INFO, text = AnnotatedString(text.toString()))

        private fun text(
            message: Message,
            outgoing: Boolean,
            source: String? = message.bodyWithoutReplyFallback,
        ): AnnotatedString {
            val body = source ?: return EMPTY
            if (body.isBlank()) return EMPTY
            val palette = params.palette
            val isPrivate = message.isPrivateMessage
            val highlight = if (!outgoing) highlightNick else null
            val meNick =
                if (message.hasMeCommand()) UIHelper.getMessageDisplayName(message) else null
            val privateTo = if (isPrivate && outgoing) message.counterpart?.resource else null
            // resolved before the lookup: the key follows the language it is in
            val privateMarker =
                if (!isPrivate) {
                    null
                } else if (!outgoing) {
                    context.getString(R.string.private_message)
                } else {
                    context.getString(R.string.private_message_to, privateTo ?: "")
                }
            val key =
                // the whole body, not its hash: an edit to a colliding text must not show the old one
                "${message.uuid}|$outgoing|${palette.hashCode()}|$privateMarker|" +
                    "${highlight?.pattern()}|$meNick|${message.isUnstyled}|$body"
            return textCache.getOrPut(key) {
                MessageFormatter.format(
                        body,
                        if (outgoing) palette.textOutgoing else palette.textIncoming,
                        if (outgoing) palette.secondaryOutgoing else palette.secondaryIncoming,
                        meNick = meNick,
                        privateMarker = privateMarker,
                        highlightNick = highlight,
                        unstyled = message.isUnstyled,
                    )
                    .toAnnotatedString(if (outgoing) linkStylesOutgoing else linkStyles)
            }
        }

        private fun call(message: Message, outgoing: Boolean): CallInfo {
            val status = RtpSessionStatus.of(message.body)
            val received = !outgoing
            val missed = received && !status.successful && status.duration <= 0
            val title =
                context.getString(
                    when {
                        !received -> R.string.outgoing_call
                        missed -> R.string.missed_call
                        else -> R.string.incoming_call
                    }
                )
            return CallInfo(
                title = title,
                duration =
                    if (status.duration > 0) TimeFrameUtils.resolve(context, status.duration) else null,
                missed = missed,
                icon = RtpSessionStatus.getDrawable(received, status.successful),
            )
        }

        private fun statusText(message: Message): String? =
            when (message.status) {
                Message.STATUS_SEND_FAILED -> {
                    val parts = message.errorMessage.orEmpty().split("\u001f", limit = 2)
                    if (parts.size == 2 && parts[0] == "file-too-large") {
                        context.getString(R.string.file_too_large)
                    } else {
                        null
                    }
                }
                Message.STATUS_UNSEND ->
                    message.transferable?.let {
                        when {
                            it !is AttachFileToConversationRunnable -> context.getString(R.string.sending_file, it.progress)
                            it.isWaiting -> context.getString(R.string.waiting)
                            else -> context.getString(R.string.tatrak_compressing_video, it.progress)
                        }
                    }
                else -> null
            }

        private fun deliveryStatus(message: Message): DeliveryStatus =
            when (message.status) {
                Message.STATUS_WAITING,
                Message.STATUS_UNSEND -> DeliveryStatus.SENDING
                Message.STATUS_SEND -> DeliveryStatus.SENT
                Message.STATUS_SEND_RECEIVED ->
                    if ((isGroup && !message.isPrivateMessage) || conversation.contact.isSelf) DeliveryStatus.SENT
                    else DeliveryStatus.DELIVERED
                Message.STATUS_SEND_DISPLAYED -> DeliveryStatus.READ
                Message.STATUS_SEND_FAILED ->
                    if (Message.ERROR_MESSAGE_CANCELLED == message.errorMessage) {
                        DeliveryStatus.CANCELLED
                    } else {
                        DeliveryStatus.FAILED
                    }
                Message.STATUS_OFFERED -> DeliveryStatus.OFFERED
                else -> DeliveryStatus.NONE
            }

        private val ownFingerprint by lazy { conversation.account.axolotlService?.ownFingerprint }

        /** [axolotl]: the trust looked up for an ENCRYPTION_AXOLOTL message (maybe null), reused here. */
        private fun keyInfo(message: Message, axolotl: FingerprintStatus?): KeyInfo {
            val method = CryptoHelper.encryptionTypeToText(message.encryption)
            val fingerprint = message.fingerprint
            if (method != R.string.encryption_choice_omemo || fingerprint == null || fingerprint.length <= 2) {
                return KeyInfo(method)
            }
            // looked up already for ENCRYPTION_AXOLOTL (a null is not cached, so not again); a message
            // that failed to decrypt can still name its key
            val status =
                if (message.encryption == Message.ENCRYPTION_AXOLOTL) axolotl
                else conversation.account.axolotlService?.getFingerprintTrust(fingerprint)
            val trust = keyTrustLabel(status, own = fingerprint == ownFingerprint)
            return KeyInfo(method, trust, fingerprintLines(fingerprint))
        }

        private fun reactions(message: Message, reactions: List<Reaction>, rows: List<ReactorRow>): List<ReactionChip> {
            if (reactions.isEmpty()) return emptyList()
            val aggregated = Reaction.aggregated(reactions)
            val showReactors = chipShowsReactors(message, rows.size)
            return aggregated.reactions.map { (emoji, count) ->
                val chip = ReactionChip(emoji, count, aggregated.ourReactions.contains(emoji))
                if (!showReactors) return@map chip
                // the chip's key is the normalized emoji, as the rows'
                val shown = rows.filter { it.emoji == emoji }.take(MaxReaderAvatars)
                var pending = false
                val reactors =
                    shown.map { row ->
                        val owner = reactorAvatarOwner(message, row.who, reactions)
                        val avatar = owner?.let { service.avatarService.get(it, params.avatarSize, params.avatarsCachedOnly) }
                        if (owner != null && avatar == null) pending = true
                        Reader(row.name, avatar)
                    }
                chip.copy(reactors = reactors, avatarsPending = pending)
            }
        }

        private fun avatar(message: Message): Bitmap? {
            val key = "${message.occupantId}|${message.counterpart}|${message.trueCounterpart}"
            return avatars.getOrPut(key) {
                service.avatarService.get(message, params.avatarSize, params.avatarsCachedOnly)
            }
        }

        /** Visibility rules of ConversationFragment.populateContextMenu for the ported items. */
        private fun actions(message: Message): MessageActions {
            if (message.type == Message.TYPE_RETRACTED) return MessageActions(canDelete = true)
            if (
                message.type == Message.TYPE_STATUS ||
                    message.type == Message.TYPE_RTP_SESSION ||
                    message.encryption == Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE ||
                    message.encryption == Message.ENCRYPTION_AXOLOTL_FAILED ||
                    message.encryption == Message.ENCRYPTION_IMPORTED_PQ_UNAVAILABLE ||
                    message.encryption == Message.ENCRYPTION_IMPORTED_PQ_FAILED
            ) {
                return MessageActions.NONE
            }
            val transferable = message.transferable
            if (
                message.status == Message.STATUS_RECEIVED &&
                    transferable != null &&
                    (transferable.status == Transferable.STATUS_CANCELLED ||
                        transferable.status == Transferable.STATUS_FAILED)
            ) {
                return MessageActions.NONE
            }
            val deleted = message.isDeleted
            val encrypted =
                message.encryption == Message.ENCRYPTION_DECRYPTION_FAILED ||
                    message.encryption == Message.ENCRYPTION_PGP
            val receiving =
                message.status == Message.STATUS_RECEIVED &&
                    (transferable is JingleFileTransferConnection ||
                        transferable is HttpDownloadConnection)
            val unInitiatedButKnownSize = MessageUtils.unInitiatedButKnownSize(message)
            val showError =
                message.status == Message.STATUS_SEND_FAILED &&
                    message.errorMessage != null &&
                    Message.ERROR_MESSAGE_CANCELLED != message.errorMessage
            val singleOrOccupantId =
                !isGroup ||
                    (conversation.mucOptions.occupantId() &&
                        conversation.mucOptions.participating())
            val reactionBase =
                message.status != Message.STATUS_SEND_FAILED && !deleted && singleOrOccupantId
            val reactionsRemaining =
                message.status == Message.STATUS_SEND_FAILED ||
                    !isGroup ||
                    Restrictions.reactionsPerUserRemaining(message)
            val textual =
                !message.isFileOrImage &&
                    !encrypted &&
                    !message.isGeoUri &&
                    !message.treatAsDownloadable() &&
                    !unInitiatedButKnownSize &&
                    transferable == null
            // ConversationFragment.populateContextMenu: cancelable / save_file
            val cancelable =
                (transferable != null && !deleted) ||
                    (message.status == Message.STATUS_WAITING ||
                        message.status == Message.STATUS_UNSEND ||
                        message.status == Message.STATUS_OFFERED) && message.needsUploading()
            val path = message.relativeFilePath
            val mime = if (message.isFileOrImage) message.mimeType else null
            val firstUri = if (textual) Iterables.getFirst(Linkify.getLinks(message.body), null) else null
            return MessageActions(
                canDelete = true,
                canViewHistory = message.hasEditHistory(),
                canShowError = showError,
                canOpenWith =
                    (message.isGeoUri && GeoHelper.isResolveUniversalUri(context, message)) ||
                        (mime != null && mime.startsWith("audio/")),
                canDeleteFile = message.isFileOrImage && !deleted && !cancelable && path != null,
                canCopyUrl =
                    message.encryption == Message.ENCRYPTION_NONE &&
                        (message.hasFileOnRemoteHost() ||
                            message.treatAsDownloadable() ||
                            unInitiatedButKnownSize ||
                            transferable is HttpDownloadConnection),
                copyLinkLabel =
                    firstUri?.let {
                        when (it.scheme) {
                            "xmpp" -> R.string.copy_jabber_id
                            "http", "https", "gemini" -> R.string.copy_link
                            "geo" -> R.string.copy_geo_uri
                            "tel" -> R.string.copy_telephone_number
                            "mailto" -> R.string.copy_email_address
                            else -> R.string.copy_URI
                        }
                    },
                canReply =
                    !showError &&
                        !encrypted &&
                        // a private message is answered privately (to its sender or recipient): only with that full JID
                        !(message.isPrivateMessage && message.counterpart?.isFullJid != true) &&
                        if (isAttachment(message)) {
                            // a quote alone ("> image") would say nothing without the reference
                            replyId(message, isGroup) != null
                        } else {
                            textual && !message.body.isNullOrBlank()
                        },
                canCopy = textual,
                canEdit =
                    !showError &&
                        message.status != Message.STATUS_RECEIVED &&
                        message.acceptMessageCorrection() &&
                        singleOrOccupantId,
                canRetry = message.status == Message.STATUS_SEND_FAILED,
                canShare =
                    (message.isFileOrImage && !deleted && !receiving) ||
                        (message.type == Message.TYPE_TEXT &&
                            !message.treatAsDownloadable() &&
                            !unInitiatedButKnownSize &&
                            transferable == null),
                canReact = reactionBase && reactionsRemaining,
                canRemoveReaction = reactionBase,
                canDownload = message.isFileOrImage && deleted && message.hasFileOnRemoteHost(),
                canSave =
                    message.isFileOrImage && !deleted && !cancelable && path != null &&
                        !path.sharedStorage(),
                canCancel = cancelable,
            )
        }
    }

    /** Copy of MessageAdapter.merge: same direction, encryption, sender and within the window. */
    fun merge(a: Message, b: Message): Boolean {
        if (a is Message.MessageVersion || b is Message.MessageVersion) return false
        if (viewType(a) != viewType(b)) return false
        val receivedA = a.status == Message.STATUS_RECEIVED
        val receivedB = b.status == Message.STATUS_RECEIVED
        if (receivedA != receivedB) return false
        if (
            homogenizedEncryption(a.encryption) != homogenizedEncryption(b.encryption) ||
                !Objects.equal(a.fingerprint, b.fingerprint)
        ) {
            return false
        }
        if (
            a.conversation.mode == Conversation.MODE_MULTI && a.status == Message.STATUS_RECEIVED
        ) {
            val occupantIdA = a.occupantId
            val occupantIdB = b.occupantId
            if (occupantIdA != null && occupantIdB != null && occupantIdA != occupantIdB) {
                return false
            }
            val counterpartA = a.counterpart
            if (counterpartA == null || counterpartA != b.counterpart) return false
        }
        return b.timeSent - a.timeSent <= Config.MESSAGE_MERGE_WINDOW
    }

    private fun viewType(message: Message): Int =
        when {
            message.type == Message.TYPE_STATUS -> 0
            message.type == Message.TYPE_RTP_SESSION -> 1
            message.status <= Message.STATUS_RECEIVED -> 2
            else -> 3
        }

    private fun homogenizedEncryption(encryption: Int): Int =
        when (encryption) {
            Message.ENCRYPTION_AXOLOTL,
            Message.ENCRYPTION_AXOLOTL_FAILED,
            Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE -> Message.ENCRYPTION_AXOLOTL
            Message.ENCRYPTION_PGP,
            Message.ENCRYPTION_DECRYPTED,
            Message.ENCRYPTION_DECRYPTION_FAILED -> Message.ENCRYPTION_PGP
            else -> encryption
        }

    private val EMPTY = AnnotatedString("")
}

/** A file, image or file offered for download: its body is the file URL, for OMEMO with the key. */
internal fun isAttachment(message: Message): Boolean =
    message.isFileOrImage || message.treatAsDownloadable() || MessageUtils.unInitiatedButKnownSize(message)

/** A reply to [message] shows its picture: a local image or video, not a sticker (Telegram shows none for those). */
internal fun hasReplyThumbnail(message: Message): Boolean {
    val params = message.fileParams
    return ChatListSnapshot.previewIsFileDescription(message) &&
        hasThumbnail(message.mimeType, params.width, params.height) &&
        !isSticker(message, params)
}

/** What a reply quotes of [message]: an attachment by its kind ("image"), never by its URL. */
internal fun replyQuote(context: Context, message: Message): String =
    if (isAttachment(message)) {
        UIHelper.getFileDescriptionString(context, message)
    } else {
        MessageUtils.prepareQuote(message)
    }

/**
 * XEP-0461 id of [parent]: the room's stanza-id in channels, the message id otherwise (the rule
 * ReactionManager uses); null when there is none yet.
 */
internal fun replyId(parent: Message, group: Boolean): String? =
    if (group && !parent.isPrivateMessage) parent.serverMsgId else parent.messageId

/**
 * The first line of the part of a message that [message] quotes; null when it quotes all of [held], the text of that message,
 * or words [held] does not have: the quote is the sender's own text and could claim anything.
 */
internal fun quotedPart(message: Message, reply: ReplyTo, held: String): String? {
    val body = message.body ?: return null
    // styling marks are not in the selected text, and quoting changes spaces and ">"
    fun String.bare() = filterNot { it.isWhitespace() || it in ">*_~`" }
    val quote = body.removeSuffix(reply.stripFallback(body)).bare()
    val whole = held.bare()
    return if (quote.isEmpty() || quote == whole || quote !in whole) null else fallbackQuote(message, reply)
}

/** The first quoted line of the XEP-0428 fallback, without its "> " markers. */
internal fun fallbackQuote(message: Message, reply: ReplyTo): String {
    val body = message.body ?: return ""
    val quote = body.removeSuffix(reply.stripFallback(body)).ifEmpty { return "" }
    return quote.lineSequence()
        .map { it.trimStart('>', ' ') }
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
}

/**
 * Stickers (Telegram, Cheogram packs, our own [StickerStore]) are webp at most 512 px; nothing in
 * the stanza says "sticker" when it travels as an ordinary (possibly OMEMO) file, so the shape
 * of the file is the signal. png is not: a small png is a photo or screenshot and keeps its bubble.
 * A caption makes it a photo too.
 */
internal fun isSticker(message: Message, params: Message.FileParams): Boolean {
    val mime = message.mimeType ?: return false
    return mime == "image/webp" &&
        message.caption.isNullOrBlank() &&
        params.width in 1..StickerMaxPx &&
        params.height in 1..StickerMaxPx
}

/** A retracted message keeps its edit ids on purpose, but its placeholder is not "edited". */
internal fun showsEdited(message: Message): Boolean =
    message.edited() && message.type != Message.TYPE_RETRACTED && message.type != Message.TYPE_HIDDEN

/** The classic snackbar's blocked / add-back / allow cases. */
internal fun subscriptionBanner(blocked: Boolean, pendingRequest: Boolean, inRoster: Boolean): ChatBanner? =
    when {
        blocked -> ChatBanner.BLOCKED
        !pendingRequest -> null
        !inRoster -> ChatBanner.ADD_BACK
        else -> ChatBanner.ALLOW_SUBSCRIPTION
    }

/** The rest of ConversationFragment.updateSnackBar, in its order; each check runs only when reached. */
internal fun laterBanner(
    groupOffline: Boolean,
    groupError: () -> ChatBanner?,
    pgpPending: () -> Boolean,
    stranger: () -> Boolean,
    connected: () -> Boolean,
): ChatBanner? =
    when {
        groupOffline -> groupError()
        pgpPending() -> ChatBanner.PGP_PENDING
        stranger() -> ChatBanner.STRANGER
        // Tatrak: where the classic screen shows nothing while offline
        !connected() -> ChatBanner.CONNECTING
        else -> null
    }

/** ConversationFragment.updateSnackBar for a group not joined while the account is online. */
internal fun mucBanner(error: MucOptions.Error, receivedMessages: Boolean): ChatBanner? =
    when (error) {
        MucOptions.Error.NICK_IN_USE -> ChatBanner.NICK_IN_USE
        MucOptions.Error.NO_RESPONSE -> ChatBanner.JOINING
        MucOptions.Error.SERVER_NOT_FOUND ->
            if (receivedMessages) ChatBanner.SERVER_NOT_FOUND_RETRY else ChatBanner.SERVER_NOT_FOUND_LEAVE
        MucOptions.Error.REMOTE_SERVER_TIMEOUT ->
            if (receivedMessages) ChatBanner.SERVER_TIMEOUT_RETRY else ChatBanner.SERVER_TIMEOUT_LEAVE
        MucOptions.Error.PASSWORD_REQUIRED -> ChatBanner.PASSWORD_REQUIRED
        MucOptions.Error.BANNED -> ChatBanner.BANNED
        MucOptions.Error.MEMBERS_ONLY -> ChatBanner.MEMBERS_ONLY
        MucOptions.Error.RESOURCE_CONSTRAINT -> ChatBanner.RESOURCE_CONSTRAINT
        MucOptions.Error.KICKED -> ChatBanner.KICKED
        MucOptions.Error.TECHNICAL_PROBLEMS -> ChatBanner.TECHNICAL_PROBLEMS
        MucOptions.Error.UNKNOWN -> ChatBanner.UNKNOWN_ERROR
        MucOptions.Error.INVALID_NICK -> ChatBanner.INVALID_NICK
        MucOptions.Error.SHUTDOWN -> ChatBanner.SHUTDOWN
        MucOptions.Error.DESTROYED -> ChatBanner.DESTROYED
        MucOptions.Error.NON_ANONYMOUS -> ChatBanner.NON_ANONYMOUS
        MucOptions.Error.NONE -> null
    }

/** ConversationFragment.showLoadMoreMessages; [queryInProgress] is asked last, as there. */
internal fun loadMoreRow(mam: Boolean, lastClearHistory: Long?, emptyWithHistoryLeft: Boolean, queryInProgress: () -> Boolean): Boolean =
    mam && ((lastClearHistory != null && lastClearHistory != 0L) || (emptyWithHistoryLeft && !queryInProgress()))

/** MessageAdapter's DND and local-time rows under ConversationFragment.updateStatusMessages's conditions. */
internal fun contactStatusRow(
    context: Context,
    name: CharSequence,
    dnd: Boolean,
    contactTime: ZonedDateTime?,
    noRecentMessages: Boolean,
    day: String = "",
): ServiceItem? =
    when {
        dnd && noRecentMessages ->
            ServiceItem(
                "contact-status",
                day,
                AnnotatedString(context.getString(R.string.contact_has_paused_their_notifications, name)),
                R.drawable.ic_notifications_paused_24dp,
            )
        contactTime != null &&
            EntityTimeManager.isDifferentTimeZone(contactTime) &&
            EntityTimeManager.isNightTime(contactTime) &&
            noRecentMessages -> {
            // the time is taken when shown and set in bold, as MessageAdapter does
            val time = SpannableString(Instant.now().atZone(contactTime.offset).toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString())
            time.setSpan(StyleSpan(Typeface.BOLD), 0, time.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val text = SpannedString(TextUtils.expandTemplate(context.getString(R.string.its_time_for_contact), time, name))
            ServiceItem("contact-status", day, text.toAnnotatedString(), R.drawable.ic_schedule_24dp)
        }
        else -> null
    }

internal const val StickerMaxPx = 512

/** Avatars an avatar read row or the menu line stacks before "+N". */
internal const val MaxReaderAvatars = 3

/** A loaded message of this chat or one of its further files (XEP-0447), by uuid: a file tile acts on its own uuid. */
fun Conversation.findMessageOrChild(uuid: String): Message? =
    findMessageWithUuid(uuid)
        ?: ArrayList<Message>().also(::populateWithMessages).firstNotNullOfOrNull { m -> m.children.firstOrNull { it.uuid == uuid } }
