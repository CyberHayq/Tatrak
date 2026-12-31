package am.cyberhayq.chat.ui.chatlist

import androidx.compose.ui.unit.TextUnit
import am.cyberhayq.chat.ui.accounts.AccountMark
import am.cyberhayq.chat.ui.accounts.LocalAccountMark
import am.cyberhayq.chat.ui.common.BAR_FADE_MS
import am.cyberhayq.chat.ui.common.ChangeFade
import am.cyberhayq.chat.ui.common.changeProgress
import am.cyberhayq.chat.ui.state.ReportComposition
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.LocalAvatarDotOffset
import am.cyberhayq.chat.ui.theme.LocalAvatarShape
import am.cyberhayq.chat.ui.theme.contentOn
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R

internal val AvatarSize = 54.dp
internal val RowHeight = 72.dp
internal val RowHorizontalPadding = 10.dp
internal val ArchiveIconSize = 26.dp
private val AvatarTextGap = 12.dp
private val DraftColor = Color(0xFFDD4B39)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatRow(
    chat: ChatListItem,
    time: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Telegram: a long press on the avatar previews the chat, anywhere else it selects the row. */
    onAvatarLongClick: (() -> Unit)? = null,
) {
    ReportComposition(chat.uuid)
    val mark = LocalAccountMark.current
    val colors = MaterialTheme.colorScheme
    val chatColors = TatrakTheme.chatColors
    val showsPresence = chat.isOnline && !selected && !chat.isSavedMessages
    RowFrame(
        selected = selected,
        avatarDescription = if (showsPresence) stringResource(presenceLabel(chat.isInApp)) else null,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        onAvatarLongClick = onAvatarLongClick,
        avatar = {
            Box {
                ChatAvatar(chat.avatar, showsPresence, AvatarSize, selected, chat.isSavedMessages, chat.isInApp)
                if (chat.account != null && mark.showsBadge) AccountBadge(chat.account.avatar, Modifier.align(Alignment.BottomStart))
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text(
                    chat.styledTitle?.inErrorColor() ?: AnnotatedString(chat.title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // ConversationAdapter's order: a running call, then muted, then mentions only
                val status =
                    when {
                        chat.ongoingCall -> R.drawable.ic_phone_in_talk_24dp to R.string.ongoing_call
                        chat.isMuted -> R.drawable.ic_volume_off_24dp to null
                        chat.mentionsOnly -> R.drawable.ic_notifications_none_24dp to R.string.notify_only_when_highlighted
                        else -> null
                    }
                status?.let { (icon, description) ->
                    Icon(
                        painterResource(icon),
                        contentDescription = description?.let { stringResource(it) },
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp).size(14.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // the badge is a picture only (the avatar's semantics are cleared): TalkBack hears the account from text
            val account = chat.account?.takeIf { mark != AccountMark.OFF }
            val accountLabel = account?.let { stringResource(R.string.tatrak_chat_account, it.name) }
            if (account != null && accountLabel != null && mark.showsName) {
                Text(
                    account.name,
                    fontSize = 13.sp,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 96.dp).padding(end = 6.dp).semantics { contentDescription = accountLabel },
                )
            }
            ChangeFade(chat.outgoingStatus, 150) { status -> if (status != null) OutgoingStatusIcon(status) }
            Text(
                time,
                fontSize = 13.sp,
                color = colors.onSurfaceVariant,
                // badge only: an empty-sized node never reaches Android's accessibility tree, so the time carries the account
                modifier =
                    if (accountLabel != null && !mark.showsName) Modifier.semantics { contentDescription = "$time, $accountLabel" }
                    else Modifier,
            )
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                previewText(chat, colors.primary),
                inlineContent = previewThumbnail(chat.previewThumbnail),
                fontSize = 15.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // the count of a chat just read stays on its badge while that goes
            val unread = remember { intArrayOf(0) }
            if (chat.unreadCount > 0) unread[0] = chat.unreadCount
            ChangeFade(if (chat.unreadCount > 0) RowMark.UNREAD else if (chat.isPinned) RowMark.PIN else null, BAR_FADE_MS) { mark ->
                when (mark) {
                    RowMark.UNREAD -> UnreadBadge(unread[0], if (chat.isMuted) chatColors.unreadBadgeMuted else chatColors.unreadBadge)
                    RowMark.PIN ->
                        Icon(
                            painterResource(R.drawable.tatrak_ic_pin_24dp),
                            contentDescription = null,
                            tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.padding(start = 8.dp).size(18.dp),
                        )
                    null -> {}
                }
            }
        }
    }
}

private enum class RowMark { UNREAD, PIN }

/**
 * The "Archive" entry at the top of the All tab. Long press offers Telegram's
 * "Hide above list" / "Pin in chat list" ([hidden] is the current state).
 */
@Composable
fun ArchiveRow(
    archived: List<ChatListItem>,
    hidden: Boolean,
    onClick: () -> Unit,
    onToggleHidden: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val label = stringResource(if (hidden) R.string.tatrak_archive_pin else R.string.tatrak_archive_hide)
    Box(modifier) {
        ArchiveRowFrame(archived, onClick) { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(label) },
                onClick = {
                    menu = false
                    onToggleHidden()
                },
            )
        }
    }
}

@Composable
private fun ArchiveRowFrame(archived: List<ChatListItem>, onClick: () -> Unit, onLongClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val chatColors = TatrakTheme.chatColors
    val unreadChats = archived.count { it.unreadCount > 0 }
    RowFrame(
        selected = false,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier,
        avatar = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(AvatarSize).background(chatColors.archiveAvatar, LocalAvatarShape.current),
            ) {
                Icon(
                    painterResource(R.drawable.ic_archive_24dp),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(ArchiveIconSize),
                )
            }
        },
    ) {
        Text(
            stringResource(R.string.tatrak_archive),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                archived.joinToString(", ") { it.title },
                fontSize = 15.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (unreadChats > 0) {
                UnreadBadge(unreadChats, chatColors.unreadBadgeMuted)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowFrame(
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier,
    onAvatarLongClick: (() -> Unit)? = null,
    /** Read with the row when the avatar has its own long press, which hides its contents from TalkBack. */
    avatarDescription: String? = null,
    avatar: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // shared with the avatar's own gesture, so the row ripples wherever the finger is
    val interaction = remember { MutableInteractionSource() }
    val previewLabel = stringResource(R.string.tatrak_chat_preview)
    val filled = changeProgress(selected, BAR_FADE_MS)
    Box(
        modifier
            .fillMaxWidth()
            .height(RowHeight)
            .drawBehind { drawRect(lerp(colors.surface, colors.surfaceVariant, filled())) }
            .combinedClickable(interaction, LocalIndication.current, onClick = onClick, onLongClick = onLongClick)
            .then(
                if (onAvatarLongClick == null) Modifier
                else Modifier.semantics { customActions = listOf(CustomAccessibilityAction(previewLabel) { onAvatarLongClick(); true }) }
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize().padding(horizontal = RowHorizontalPadding),
        ) {
            if (onAvatarLongClick == null) {
                avatar()
            } else {
                // TalkBack reaches the preview through the row's custom action, not a node of its own
                Box(Modifier.clearAndSetSemantics { avatarDescription?.let { contentDescription = it } }.combinedClickable(interaction, null, onClick = onClick, onLongClick = onAvatarLongClick)) { avatar() }
            }
            Spacer(Modifier.width(AvatarTextGap))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) { content() }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = colors.outlineVariant,
            modifier =
                Modifier.align(Alignment.BottomStart)
                    .padding(start = RowHorizontalPadding + AvatarSize + AvatarTextGap),
        )
    }
}

@Composable
private fun previewText(chat: ChatListItem, accent: Color): AnnotatedString =
    buildAnnotatedString {
        when {
            chat.isTyping ->
                withStyle(SpanStyle(color = accent)) { append(stringResource(R.string.tatrak_typing)) }
            chat.isDraft -> {
                withStyle(SpanStyle(color = DraftColor)) {
                    append(stringResource(R.string.tatrak_draft))
                    append(": ")
                }
                append(chat.preview)
            }
            else -> {
                chat.previewSender?.let {
                    withStyle(SpanStyle(color = accent)) {
                        append(it)
                        append(": ")
                    }
                }
                if (chat.previewThumbnail != null) {
                    appendInlineContent(ThumbnailId)
                    append(' ')
                }
                if (chat.isServicePreview) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(chat.preview) }
                } else {
                    append(chat.preview)
                }
            }
        }
    }

private const val ThumbnailId = "thumbnail"

/** The photo / video thumbnail of the last message as an inline square before the preview text. */
@Composable
private fun previewThumbnail(bitmap: Bitmap?): Map<String, InlineTextContent> {
    if (bitmap == null) return emptyMap()
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val side = PREVIEW_THUMBNAIL_DP.dp
    // sp for the placeholder, sized from dp so the square stays 20 dp at any font scale
    val sideSp = with(LocalDensity.current) { side.toSp() }
    return mapOf(
        ThumbnailId to
            InlineTextContent(Placeholder(sideSp, sideSp, PlaceholderVerticalAlign.TextCenter)) {
                Image(
                    image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(side).clip(RoundedCornerShape(3.dp)),
                )
            }
    )
}

@Composable
private fun OutgoingStatusIcon(status: OutgoingStatus) {
    val chatColors = TatrakTheme.chatColors
    val (icon, tint) =
        when (status) {
            OutgoingStatus.SENDING ->
                R.drawable.ic_schedule_24dp to MaterialTheme.colorScheme.onSurfaceVariant
            OutgoingStatus.SENT -> R.drawable.ic_done_24dp to chatColors.checkRead
            OutgoingStatus.DELIVERED ->
                R.drawable.ic_done_all_24dp to MaterialTheme.colorScheme.onSurfaceVariant
            OutgoingStatus.READ -> R.drawable.ic_done_all_24dp to chatColors.checkRead
            OutgoingStatus.FAILED -> R.drawable.ic_error_24dp to MaterialTheme.colorScheme.error
        }
    Icon(
        painterResource(icon),
        contentDescription = null,
        tint = tint,
        modifier = Modifier.padding(end = 4.dp).size(16.dp),
    )
}

@Composable
fun UnreadBadge(count: Int, color: Color, modifier: Modifier = Modifier.padding(start = 8.dp), size: Dp = 22.dp, fontSize: TextUnit = 13.sp) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .sizeIn(minWidth = size, minHeight = size)
                .background(color, CircleShape)
                .padding(horizontal = if (size < 22.dp) 5.dp else 6.dp),
    ) {
        Text(
            if (count > 999) "999+" else count.toString(),
            color = contentOn(color),
            fontSize = fontSize,
            // the default line is taller than the small badge
            lineHeight = if (size < 22.dp) fontSize else TextUnit.Unspecified,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** The account's avatar on the chat avatar's bottom-left corner; the bottom right holds the online dot and the selection check. */
@Composable
private fun AccountBadge(avatar: Bitmap?, modifier: Modifier) {
    val shape = LocalAvatarShape.current
    val dot = LocalAvatarDotOffset.current
    val ring = modifier.offset(-dot, dot).size(22.dp).border(2.dp, MaterialTheme.colorScheme.surface, shape).padding(2.dp)
    if (avatar != null) {
        val image = remember(avatar) { avatar.asImageBitmap() }
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = ring.clip(shape))
    } else {
        Box(ring.background(MaterialTheme.colorScheme.surfaceVariant, shape))
    }
}

@Composable
fun ChatAvatar(avatar: Bitmap?, online: Boolean, size: Dp, selected: Boolean = false, savedMessages: Boolean = false, inApp: Boolean = false) {
    val shape = LocalAvatarShape.current
    val dot = LocalAvatarDotOffset.current
    Box(Modifier.size(size)) {
        if (savedMessages) {
            // Telegram's fixed blue with a white bookmark: an accent-coloured circle turned the icon dark on light accents
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().background(Color(0xFF3E88F7), shape)) {
                Icon(
                    painterResource(R.drawable.tatrak_ic_bookmark_24dp),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.fillMaxSize(0.48f),
                )
            }
        } else if (avatar != null) {
            val image = remember(avatar) { avatar.asImageBitmap() }
            Image(
                image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape),
            )
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant, shape))
        }
        val ring = Modifier.offset(dot, dot).border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
        ChangeFade(if (selected) AvatarMark.CHECK else if (online) AvatarMark.ONLINE else null, BAR_FADE_MS, Modifier.fillMaxSize()) { mark ->
            when (mark) {
                AvatarMark.CHECK ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier.align(Alignment.BottomEnd)
                                .size(22.dp)
                                .then(ring)
                                .padding(2.dp)
                                .background(TatrakTheme.chatColors.online, CircleShape),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_done_24dp),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                AvatarMark.ONLINE ->
                    PresenceDot(inApp, TatrakTheme.chatColors.online, MaterialTheme.colorScheme.surface, Modifier.align(Alignment.BottomEnd))
                null -> {}
            }
        }
    }
}

private enum class AvatarMark { CHECK, ONLINE }

private fun presenceLabel(inApp: Boolean) = if (inApp) R.string.tatrak_presence_in_app else R.string.presence_online

/** Filled: the contact is in the app now; a muted dot: only online. [background] is what the avatar lies on. */
@Composable
fun PresenceDot(inApp: Boolean, color: Color, background: Color, modifier: Modifier = Modifier) {
    val dot = LocalAvatarDotOffset.current
    val description = stringResource(presenceLabel(inApp))
    Box(
        modifier.size(14.dp)
            .offset(dot, dot)
            .semantics { contentDescription = description }
            .border(2.dp, background, CircleShape)
            .padding(2.dp)
            .background(if (inApp) color else lerp(background, color, 0.5f), CircleShape)
    )
}
