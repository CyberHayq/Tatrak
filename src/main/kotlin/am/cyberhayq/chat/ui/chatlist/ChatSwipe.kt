package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.iconFill
import am.cyberhayq.chat.ui.theme.rememberStringPreference
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What a swipe on a chat in the list does (left, or right in a right-to-left language), picked in the Interface settings.
 * With an action chosen the folders are switched by their names only.
 */
enum class ChatSwipe(val key: String) {
    FOLDERS("folders"),
    ARCHIVE("archive"),
    PIN("pin"),
    READ("read"),
    MUTE("mute"),
    DELETE("delete");

    @DrawableRes
    internal fun icon(chat: ChatListItem): Int =
        when (this) {
            FOLDERS -> R.drawable.ic_folder_open_24dp
            ARCHIVE -> if (chat.isArchived) R.drawable.ic_unarchive_24dp else R.drawable.ic_archive_24dp
            PIN -> R.drawable.tatrak_ic_pin_24dp
            READ -> R.drawable.ic_mark_chat_read_24dp
            MUTE -> if (chat.isMuted) R.drawable.ic_notifications_24dp else R.drawable.ic_notifications_off_24dp
            DELETE -> R.drawable.ic_delete_24dp
        }

    companion object {
        const val KEY = "tatrak_chat_swipe"

        fun of(key: String?): ChatSwipe = entries.firstOrNull { it.key == key } ?: FOLDERS

        @Composable fun remember(): ChatSwipe = of(rememberStringPreference(KEY))
    }
}

// Telegram's numbers (21f7d10): DialogsActivity.SwipeController, ItemTouchHelper, DialogsItemAnimator
private const val SWIPE_FRACTION = 0.45f
/** In pixels, not dp, as in Telegram. */
private const val SWIPE_FLING_PX_PER_SECOND = 3500f
private const val LEAVE_MS = 120
private const val RETURN_MS = 200
private const val LIST_CHANGE_MS = 180
/** key_dialogSwipeRemove; the night theme's own error colour is a light pink. */
private val NightRemove = Color(0xFFE56555)
/** Ours: how long a row that has left waits for the list to drop it, before it comes back. */
private const val STILL_THERE_MS = 1000L

/** Android's AccelerateDecelerateInterpolator and DecelerateInterpolator. */
private val AccelerateDecelerate = Easing { (cos((it + 1) * PI) / 2 + 0.5).toFloat() }
private val Decelerate = Easing { 1f - (1f - it) * (1f - it) }

/** How a chat list row moves, appears and goes when the list changes. */
@Composable
internal fun LazyItemScope.listChange(): Modifier =
    Modifier.animateItem(tween(LIST_CHANGE_MS, easing = Decelerate), tween(LIST_CHANGE_MS, easing = Decelerate), tween(LIST_CHANGE_MS, easing = Decelerate))

/** The colour under the row. */
@Composable
internal fun swipeFill(swipe: ChatSwipe): Color {
    val scheme = MaterialTheme.colorScheme
    return iconFill(
        when {
            swipe != ChatSwipe.DELETE -> scheme.primary
            scheme.background.luminance() < 0.5f -> NightRemove
            else -> scheme.error
        }
    )
}

/**
 * [row] follows the finger and uncovers the action's icon. Released past [SWIPE_FRACTION] of the width, or flung, it calls
 * [onSwipe] and slides back; for the archive it first slides out, and comes back only if the chat stays in this list.
 */
@Composable
internal fun SwipeableRow(
    chat: ChatListItem,
    swipe: ChatSwipe,
    enabled: Boolean,
    onSwipe: () -> Unit,
    modifier: Modifier,
    row: @Composable (Modifier) -> Unit,
) {
    if (swipe == ChatSwipe.FOLDERS) {
        row(modifier)
        return
    }
    // a drag towards the end of the line opens the menu or leaves the archive, so the action is the other way
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    var width by remember { mutableIntStateOf(1) }
    // how far the row has moved, in pixels, never negative
    var shift by remember { mutableFloatStateOf(0f) }
    // the finger's whole way, which [shift] shows within the row
    val pulled = remember { floatArrayOf(0f) }
    val settling = remember { arrayOfNulls<Job>(1) }
    // sliding out or gone: the row takes no more drags until it is back
    var leaving by remember { mutableStateOf(false) }
    val moved by remember { derivedStateOf { shift > 0f } }
    fun move(to: Float) {
        val before = shift > width * SWIPE_FRACTION
        shift = to.coerceIn(0f, width.toFloat())
        if (before != shift > width * SWIPE_FRACTION) haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
    }
    suspend fun comeBack() {
        animate(shift, 0f, animationSpec = tween(RETURN_MS, easing = AccelerateDecelerate)) { value, _ -> shift = value }
        pulled[0] = 0f
        leaving = false
    }
    fun settle() {
        settling[0] = scope.launch { comeBack() }
    }
    fun leave() {
        leaving = true
        settling[0] = scope.launch {
            try {
                animate(shift, width.toFloat(), animationSpec = tween(LEAVE_MS, easing = AccelerateDecelerate)) { value, _ -> move(value) }
            } finally {
                onSwipe() // also when the row is gone from the screen meanwhile: the finger has already decided
            }
            delay(STILL_THERE_MS)
            comeBack()
        }
    }
    // archived or returned, yet still in this list (a folder holds both)
    val archivedAtFirst = remember { booleanArrayOf(chat.isArchived) }
    LaunchedEffect(chat.isArchived) {
        if (archivedAtFirst[0] == chat.isArchived) return@LaunchedEffect
        archivedAtFirst[0] = chat.isArchived
        if (leaving) {
            settling[0]?.cancel()
            settle()
        }
    }
    val fill = swipeFill(swipe)
    Box(
        modifier
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .claimHorizontalDrag(
                // the other way and while selecting too, where nothing moves: left alone, it would end as a tap that opens the chat
                canClaim = { true },
                onStart = {
                    if (!leaving) {
                        settling[0]?.cancel()
                        pulled[0] = shift
                    }
                },
                onDrag = { dx ->
                    if (enabled && !leaving) {
                        pulled[0] += dx * sign
                        move(pulled[0])
                    }
                },
                onEnd = end@{ velocity, _ ->
                    if (leaving) return@end
                    val acts = enabled && shift > 0f &&
                        (shift > width * SWIPE_FRACTION || velocity * sign * density >= SWIPE_FLING_PX_PER_SECOND)
                    if (acts && swipe == ChatSwipe.ARCHIVE) {
                        leave()
                        return@end
                    }
                    if (acts) onSwipe()
                    settle()
                },
                onCancel = { if (!leaving) settle() },
                // as in Telegram's list of chats
                flingAcross = true,
            )
            // only the uncovered strip: rows may be see-through
            .drawBehind { if (shift > 0f) drawRect(fill, Offset(if (sign < 0f) size.width - shift else 0f, 0f), Size(shift, size.height)) }
    ) {
        if (moved) {
            // only a picture: TalkBack reaches the same actions by a long press (the selection bar)
            Icon(
                painterResource(swipe.icon(chat)),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.align(Alignment.CenterEnd).padding(horizontal = 24.dp).graphicsLayer { alpha = (shift / 72.dp.toPx()).coerceAtMost(1f) },
            )
        }
        row(Modifier.graphicsLayer { translationX = shift * sign })
    }
}
