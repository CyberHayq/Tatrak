package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.common.inertWhile
import android.content.Context
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Reaction
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow

/**
 * The key of the message whose long-press menu is open. Its row hides the bubble (the menu draws
 * it in its place), read in a graphics layer so no row recomposes when the menu opens.
 */
internal val LocalMenuMessage = staticCompositionLocalOf<State<String?>> { mutableStateOf(null) }

/**
 * Long-press overlay: the message stays where it was in the list ([anchor], in this overlay's
 * coordinates, which fill the chat screen) and the actions and quick reactions go around it, above or below, wherever there
 * is room, the reactions always lowest, near the thumb (see [MenuPlacement]). Only when neither side has room (a very long message, or one
 * mostly scrolled off) the message moves, animated, and scrolls inside if still too tall.
 * Without an [anchor] the message is centred.
 */
@Composable
fun MessageMenu(
    item: MessageItem,
    isGroup: Boolean,
    actions: ChatActions,
    voice: StateFlow<VoicePlayback>,
    anchor: Rect? = null,
    onMoreReactions: (String) -> Unit = {},
    onInfo: (String) -> Unit = {},
    appear: Animatable<Float, AnimationVector1D> = rememberAppear(),
    closing: Boolean = false,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = !closing, onBack = onDismiss)
    fun run(action: (String) -> Unit): () -> Unit = {
        onDismiss()
        action(item.key)
    }
    val insets = WindowInsets.safeDrawing
    val pop = Modifier.popIn(appear, TransformOrigin(if (item.isOutgoing) 1f else 0f, 0.5f))
    val hasStrip = item.actions.canReact || item.actions.canRemoveReaction
    Layout(
        contents =
            listOf(
                { if (hasStrip) ReactionStrip(item, actions, onMoreReactions, onDismiss, pop) },
                {
                    // closing, the row's own bubble is back under this copy, which fades into it
                    Box(
                        Modifier.graphicsLayer { alpha = if (closing) appear.value else 1f }.verticalScroll(rememberScrollState()),
                        propagateMinConstraints = true,
                    ) {
                        Bubble(item, actions, voice)
                        // over the bubble's own taps (a photo, a link): as in Telegram, a tap on the message only closes the menu
                        Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { onDismiss() } })
                    }
                },
                { MenuActions(item, actions, ::run, onInfo, pop) },
                // beside the lists, not around them: a clickable parent would take over their scrolling for TalkBack
                { Spacer(Modifier.menuScrim(appear, closing, onDismiss)) },
            ),
        modifier = Modifier.inertWhile(closing).fillMaxSize(),
    ) { (stripMeasurables, bubbleMeasurables, actionMeasurables, scrimMeasurables), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = 8.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        val top = insets.getTop(this) + margin
        val bottom = height - insets.getBottom(this) - margin
        val loose = Constraints(maxWidth = (width - 2 * margin).coerceAtLeast(0), maxHeight = (bottom - top).coerceAtLeast(0))
        // in a very low window the reactions scroll too, so one action always fits
        val stripMax = (loose.maxHeight - 2 * gap - 48.dp.roundToPx()).coerceAtLeast(0)
        val strip = stripMeasurables.firstOrNull()?.measure(loose.copy(maxHeight = stripMax))
        val stripSpace = strip?.let { it.height + gap } ?: 0
        // in a low window the actions scroll in what the reactions leave
        val menu = actionMeasurables.first().measure(loose.copy(maxHeight = (loose.maxHeight - stripSpace - gap).coerceAtLeast(0)))
        val menuSpace = menu.height + gap
        val anchored = anchor != null && anchor.width > 0f
        val bubbleWidth =
            if (anchored) anchor!!.width.roundToInt()
            else ((width - 2 * margin) * if (isGroup && !item.isOutgoing) 0.86f else 0.9f).roundToInt()
        // decided from the anchor before measuring: an unmoved bubble keeps its full height
        val placement =
            if (anchored) {
                MenuPlacement.of(
                    bubbleTop = anchor!!.top.roundToInt(),
                    bubbleHeight = anchor.height.roundToInt(),
                    strip = stripSpace,
                    menu = menuSpace,
                    top = top,
                    bottom = bottom,
                )
            } else {
                null
            }
        val bubbleRoom = (bottom - top - stripSpace - menuSpace).coerceAtLeast(0)
        val bubble =
            bubbleMeasurables.first().measure(
                Constraints(
                    minWidth = if (anchored) bubbleWidth else 0,
                    maxWidth = bubbleWidth,
                    // the inner scroll needs a finite bound; an unmoved bubble gets at least its own height
                    maxHeight = if (placement != null) maxOf(height, anchor!!.height.roundToInt()) else bubbleRoom,
                )
            )
        val total = stripSpace + bubble.height + menuSpace
        val scrim = scrimMeasurables.first().measure(constraints)
        layout(width, height) {
            scrim.place(0, 0, zIndex = -1f)
            val bubbleX =
                when {
                    anchored -> anchor!!.left.roundToInt()
                    item.isOutgoing -> width - margin - bubble.width
                    else -> margin
                }
            val anchorY = if (anchored) anchor!!.top.roundToInt() else null
            fun sideX(w: Int): Int {
                val x = if (item.isOutgoing) bubbleX + bubble.width - w else bubbleX
                return x.coerceIn(margin, (width - margin - w).coerceAtLeast(margin))
            }
            if (placement != null && anchorY != null) {
                // the message stays; reactions and actions go where there is room
                val y = anchorY
                val below = y + bubble.height + gap
                when (placement) {
                    MenuPlacement.BELOW -> {
                        menu.place(sideX(menu.width), below)
                        strip?.place(sideX(strip.width), below + menuSpace)
                    }
                    MenuPlacement.ABOVE -> {
                        strip?.place(sideX(strip.width), y - stripSpace)
                        menu.place(sideX(menu.width), y - stripSpace - menuSpace)
                    }
                    MenuPlacement.SWAPPED -> {
                        menu.place(sideX(menu.width), y - menuSpace)
                        strip?.place(sideX(strip.width), below)
                    }
                }
                bubble.place(bubbleX, y)
            } else {
                // no room on either side: move the message as little as needed
                val fromY = anchorY ?: ((top + bottom - total) / 2)
                val toY = fromY.coerceIn(top, (bottom - total).coerceAtLeast(top))
                val y = (fromY + (toY - fromY) * appear.value).roundToInt()
                bubble.place(bubbleX, y)
                menu.place(sideX(menu.width), y + bubble.height + gap)
                strip?.place(sideX(strip.width), y + bubble.height + gap + menuSpace)
            }
        }
    }
}

/**
 * Draws the menu of [value], and after it is null the last one until it has faded out: [content] gets the way in or out and
 * whether it is closing. Telegram's `ActionBarPopupWindow` takes 150 ms to go (dismissAnimationDuration).
 */
@Composable
internal fun <T : Any> MenuHost(value: T?, content: @Composable (T, Animatable<Float, AnimationVector1D>, Boolean) -> Unit) {
    val appear = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(value) }
    if (value != null) shown = value
    LaunchedEffect(value != null) {
        if (value != null) {
            appear.animateTo(1f, tween(AppearMillis, easing = EaseOutQuint))
        } else {
            appear.animateTo(0f, tween(DismissMillis))
            shown = null
        }
    }
    shown?.let { content(it, appear, value == null) }
}

@Composable
private fun rememberAppear(): Animatable<Float, AnimationVector1D> {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(AppearMillis, easing = EaseOutQuint)) }
    return appear
}

private fun Modifier.popIn(appear: Animatable<Float, AnimationVector1D>, origin: TransformOrigin) =
    graphicsLayer {
        alpha = appear.value
        val scale = 0.85f + 0.15f * appear.value
        scaleX = scale
        scaleY = scale
        transformOrigin = origin
    }

/** Dims the whole screen and takes every touch on it: a tap only closes the menu. */
@Composable
private fun Modifier.menuScrim(appear: Animatable<Float, AnimationVector1D>, closing: Boolean, onDismiss: () -> Unit): Modifier {
    // a finished swipe back would only close the menu and, below API 34, leave the chat where the finger let it go
    BlockSwipeBack(!closing)
    return fillMaxSize()
        .drawBehind { drawRect(Color.Black.copy(alpha = 0.4f * appear.value)) }
        .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClickLabel = stringResource(R.string.cancel),
            onClick = onDismiss,
        )
}

/** The send button's long-press menu: the button reports itself here, and the chat screen draws [SendMenu] over everything. */
@Stable
class SendMenuState {
    var open by mutableStateOf(false)
    /** The button's 48 dp touch target. The same object is reported again after each move, hence the policy. */
    var button by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
}

/**
 * The send button's long-press menu, over the dimmed chat: just above the button, their end edges aligned. Drawn in the
 * chat's own window, so the text field keeps focus and an open keyboard stays up. [anchor] is the button in this
 * overlay's coordinates, read while placing: the menu follows the button when the keyboard moves it.
 */
@Composable
fun SendMenu(
    anchor: () -> Rect,
    onSchedule: () -> Unit,
    appear: Animatable<Float, AnimationVector1D> = rememberAppear(),
    closing: Boolean = false,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = !closing, onBack = onDismiss)
    val swipeBack = LocalSwipeBack.current
    DisposableEffect(swipeBack, closing) {
        swipeBack?.backBeforeKeyboard = !closing
        onDispose { swipeBack?.backBeforeKeyboard = false }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val insets = WindowInsets.safeDrawing
    Layout(
        content = {
            // behind the menu, not around it: a tap on the menu's own padding does not close it
            Spacer(Modifier.menuScrim(appear, closing, onDismiss))
            MenuSurface(Modifier.popIn(appear, TransformOrigin(if (rtl) 0f else 1f, 1f)).width(IntrinsicSize.Max)) {
                MenuEntry(R.drawable.ic_schedule_24dp, R.string.tatrak_scheduled_menu) {
                    onDismiss()
                    onSchedule()
                }
            }
        },
        modifier = Modifier.fillMaxSize().inertWhile(closing),
    ) { (scrimMeasurable, menuMeasurable), constraints ->
        val scrim = scrimMeasurable.measure(constraints)
        val menu = menuMeasurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            scrim.place(0, 0)
            val button = anchor()
            val x = if (rtl) button.left.roundToInt() else button.right.roundToInt() - menu.width
            val y = button.top.roundToInt() - SendMenuGap.roundToPx() - menu.height
            menu.place(
                x.coerceIn(0, constraints.maxWidth - menu.width),
                y.coerceAtLeast(insets.getTop(this@Layout)),
            )
        }
    }
}

/** Telegram's: 2 dp above the button plus the 8 dp of shadow around its popup (ChatActivityEnterView.onSendLongClick). */
private val SendMenuGap = 10.dp

/** Where the actions and reactions go around an unmoved message; the reactions are always the lower of the two. */
internal enum class MenuPlacement {
    /** Actions, then reactions, below the message: the usual case. */
    BELOW,
    /** Message near the bottom: actions, then reactions, above it. */
    ABOVE,
    /** Actions above, reactions below. */
    SWAPPED;

    companion object {
        /**
         * Pixel sizes include the gap to the message. Null when no side has room and the message
         * has to move.
         */
        fun of(bubbleTop: Int, bubbleHeight: Int, strip: Int, menu: Int, top: Int, bottom: Int): MenuPlacement? {
            val above = bubbleTop - top
            val below = bottom - (bubbleTop + bubbleHeight)
            return when {
                strip + menu <= below -> BELOW
                menu <= above && strip <= below -> SWAPPED
                strip + menu <= above -> ABOVE
                else -> null
            }
        }
    }
}

@Composable
private fun MenuSurface(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        // scrolls when a long list does not fit a small window
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp), content = content)
    }
}

@Composable
private fun MenuActions(
    item: MessageItem,
    actions: ChatActions,
    run: ((String) -> Unit) -> () -> Unit,
    onInfo: (String) -> Unit,
    modifier: Modifier,
) {
    MenuSurface(modifier.widthIn(min = 200.dp, max = 260.dp).padding(horizontal = TailWidth)) {
        val can = item.actions
        // only filled in ReadMarks.MENU, on own sent messages someone has read
        if (item.readByAvatars.isNotEmpty()) {
            ReadByEntry(item, run(onInfo))
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (can.canReply) MenuEntry(R.drawable.ic_reply_24dp, R.string.reply, run(actions::reply))
        if (can.canCopy) MenuEntry(R.drawable.tatrak_chat_ic_copy_24dp, R.string.copy_to_clipboard, run(actions::copy))
        if (can.canEdit) MenuEntry(R.drawable.ic_edit_24dp, R.string.correct_message, run(actions::edit))
        if (can.canRetry) MenuEntry(R.drawable.ic_replay_24dp, R.string.send_again, run(actions::retry))
        if (can.canDownload) MenuEntry(R.drawable.ic_download_24dp, R.string.tatrak_chat_download, run(actions::download))
        can.copyLinkLabel?.let { MenuEntry(R.drawable.tatrak_chat_ic_copy_24dp, it, run(actions::copyLink)) }
        if (can.canCopyUrl) MenuEntry(R.drawable.tatrak_chat_ic_copy_24dp, R.string.copy_original_url, run(actions::copyUrl))
        if (can.canViewHistory) MenuEntry(R.drawable.ic_schedule_24dp, R.string.view_edit_history, run(actions::viewEditHistory))
        if (can.canShowError) MenuEntry(R.drawable.ic_error_24dp, R.string.show_error_message, run(actions::showError))
        if (can.canOpenWith) MenuEntry(R.drawable.ic_open_with_24dp, R.string.open_with, run(actions::openWith))
        if (can.canShare) {
            MenuEntry(R.drawable.tatrak_chat_ic_forward_24dp, R.string.tatrak_chat_forward, run(actions::forward))
            MenuEntry(R.drawable.ic_share_24dp, R.string.share, run(actions::share))
        }
        if (item.kind == MessageKind.STICKER) MenuEntry(R.drawable.ic_add_24dp, R.string.tatrak_sticker_add_mine, run(actions::addSticker))
        if (can.canSave) MenuEntry(R.drawable.ic_save_24dp, R.string.save, run(actions::saveFile))
        if (can.canDeleteFile) MenuEntry(R.drawable.ic_delete_24dp, R.string.delete_file_dialog, run(actions::deleteFile))
        if (can.canDelete) MenuEntry(R.drawable.ic_delete_24dp, R.string.delete, run(actions::delete))
        if (can.canCancel) MenuEntry(R.drawable.ic_close_24dp, R.string.cancel_transmission, run(actions::cancelTransfer))
        if (item.receivedAt != null || item.encryptionKey != null) MenuEntry(R.drawable.tatrak_chat_ic_info_24dp, R.string.tatrak_chat_message_info, run(onInfo))
    }
}

private const val AppearMillis = 250
private const val DismissMillis = 150

@Composable
private fun ReactionStrip(item: MessageItem, actions: ChatActions, onMore: (String) -> Unit, onDismiss: () -> Unit, modifier: Modifier) {
    val mine = remember(item.reactions) { item.reactions.filter { it.mine }.map { it.emoji }.toSet() }
    val frequent = FrequentReactions.remember()
    @Composable
    fun Cell(emoji: String) {
        val selected = emoji in mine
        val enabled = if (selected) item.actions.canRemoveReaction else item.actions.canReact
        Box(
            Modifier.size(40.dp)
                .clip(CircleShape)
                .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
                .clickable(enabled = enabled) {
                    onDismiss()
                    actions.toggleReaction(item.key, emoji)
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(emoji, fontSize = 24.sp)
        }
    }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        modifier = modifier.padding(horizontal = TailWidth),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                for (emoji in Reaction.SUGGESTIONS) Cell(emoji)
                if (item.actions.canReact) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable {
                            onDismiss()
                            onMore(item.key)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_add_24dp),
                            contentDescription = stringResource(R.string.tatrak_chat_more_reactions),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // Telegram's "frequently used": FrequentReactions, counted in ChatFragment
            if (frequent.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { for (emoji in frequent) Cell(emoji) }
            }
        }
    }
}

/** [ReadMarks.MENU]: "Read by N" (or the one reader's name) and their avatars; opens Message info. */
@Composable
private fun ReadByEntry(item: MessageItem, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.tatrak_read_marks_show), onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_visibility_24dp),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(18.dp))
        Text(
            item.readBy.singleOrNull() ?: stringResource(R.string.tatrak_read_marks_read_by_count, item.readBy.size),
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        val readers = remember(item.readBy, item.readByAvatars) { item.readByAvatars.mapIndexed { i, avatar -> Reader(item.readBy[i], avatar) } }
        // decorative: a letter avatar's initial would join the spoken name
        StackedAvatars(readers, 22.dp, Modifier.clearAndSetSemantics {})
    }
}

@Composable
private fun MenuEntry(icon: Int, label: Int, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(18.dp))
        Text(stringResource(label), fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * Date and time with seconds in the device locale and 12/24-hour setting; the year only when it
 * is not the current one.
 */
internal fun receiptTime(context: Context, locale: Locale, epochMs: Long): String {
    val zone = ZoneId.systemDefault()
    val year = if (Instant.ofEpochMilli(epochMs).atZone(zone).year == LocalDate.now(zone).year) "" else "y"
    val time = if (DateFormat.is24HourFormat(context)) "Hmmss" else "hmmssa"
    // SimpleDateFormat: it takes every symbol the ICU skeleton lookup may return
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "${year}dMMM$time"), locale).format(Date(epochMs))
}
