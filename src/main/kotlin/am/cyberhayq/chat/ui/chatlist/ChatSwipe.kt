package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.rememberStringPreference
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R
import kotlinx.coroutines.Job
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

/** [row] follows the finger and uncovers the action's icon; released past a third of the width, or flung, it calls [onSwipe] and slides back. */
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
    var width by remember { mutableIntStateOf(1) }
    // how far the row has moved, in pixels, never negative
    var shift by remember { mutableFloatStateOf(0f) }
    val settling = remember { arrayOfNulls<Job>(1) }
    val moved by remember { derivedStateOf { shift > 0f } }
    fun settle() {
        settling[0] = scope.launch { animate(shift, 0f) { value, _ -> shift = value } }
    }
    val fill = if (swipe == ChatSwipe.DELETE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val tint = if (swipe == ChatSwipe.DELETE) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
    Box(
        modifier
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .claimHorizontalDrag(
                // the other way and while selecting too, where nothing moves: left alone, it would end as a tap that opens the chat
                canClaim = { true },
                onStart = { settling[0]?.cancel() },
                onDrag = drag@{ dx ->
                    if (!enabled) return@drag
                    val before = drawerOpensOnRelease(shift / width, 0f, false)
                    shift = (shift + dx * sign).coerceIn(0f, width.toFloat())
                    if (!before && drawerOpensOnRelease(shift / width, 0f, false)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                onEnd = { velocity, _ ->
                    if (enabled && shift > 0f && drawerOpensOnRelease(shift / width, velocity * sign, false)) onSwipe()
                    settle()
                },
                onCancel = ::settle,
            )
            // only the uncovered strip: rows may be see-through
            .drawBehind { if (shift > 0f) drawRect(fill, Offset(if (sign < 0f) size.width - shift else 0f, 0f), Size(shift, size.height)) }
    ) {
        if (moved) {
            // only a picture: TalkBack reaches the same actions by a long press (the selection bar)
            Icon(
                painterResource(swipe.icon(chat)),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.align(Alignment.CenterEnd).padding(horizontal = 24.dp).graphicsLayer { alpha = (shift / 72.dp.toPx()).coerceAtMost(1f) },
            )
        }
        row(Modifier.graphicsLayer { translationX = shift * sign })
    }
}
