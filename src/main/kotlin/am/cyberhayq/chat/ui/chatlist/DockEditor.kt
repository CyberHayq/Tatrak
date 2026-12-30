package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.common.reorderShift
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import eu.siacs.conversations.R
import kotlin.math.abs

/** The list edits behind [DockEditorSheet], kept apart for tests. */
internal object DockEdits {
    /** [tab] goes before a trailing Profile. */
    fun added(stored: List<MainTab>, tab: MainTab): List<MainTab> {
        val at = if (stored.lastOrNull() == MainTab.PROFILE) stored.lastIndex else stored.size
        return stored.toMutableList().apply { add(at, tab) }
    }
}

/** Opens [DockEditorSheet] from a long press on the dock; null: no editor (tests, the account switcher). */
internal val LocalDockEditor = staticCompositionLocalOf<(() -> Unit)?> { null }

private val EditorRowHeight = 56.dp

/**
 * Settings → Appearance → Bottom bar, and a dock item's long press: the dock's items ([DockItems]) in order, reordered by a
 * long press and drag as the folder list, removed and added with a tap; Chats and Profile stay. [floating] picks the
 * bar stored: the classic one calls Profile Settings while the list has no Settings ([profileIsSettings]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DockEditorSheet(floating: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val stored = DockItems.remember()
    val current by rememberUpdatedState(stored)
    val settings = profileIsSettings(floating, stored)
    val save = { items: List<MainTab> -> DockItems.set(context, items) }
    // the order while a finger drags a row; saved when it lets go
    var order by remember { mutableStateOf(emptyList<MainTab>()) }
    var dragged by remember { mutableStateOf<MainTab?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    var moved by remember { mutableStateOf(false) } // a row that is only held does not scroll the list
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var rows by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val scroll = rememberScrollState()
    val rowPx = with(LocalDensity.current) { EditorRowHeight.roundToPx().toFloat() }
    // ChatFoldersScreen's: a place for every half row the dragged one is away from its own
    fun follow() {
        val id = dragged ?: return
        while (true) {
            val at = order.indexOf(id)
            if (offset > rowPx / 2 && at < order.lastIndex) {
                order = order.toMutableList().apply { add(at + 1, removeAt(at)) }
                offset -= rowPx
            } else if (offset < -rowPx / 2 && at > 0) {
                order = order.toMutableList().apply { add(at - 1, removeAt(at)) }
                offset += rowPx
            } else return
        }
    }
    fun move(tab: MainTab, by: Int): Boolean {
        val at = stored.indexOf(tab)
        if (at + by !in stored.indices) return false
        save(current.toMutableList().apply { add(at + by, removeAt(at)) })
        return true
    }
    LaunchedEffect(dragged != null) {
        while (true) {
            val tab = dragged ?: break
            if (moved && viewport.height > 0f) {
                val edge = minOf(rowPx, viewport.height / 3f)
                val step = when {
                    fingerY < viewport.top + edge && tab != order.firstOrNull() -> -rowPx / 8
                    fingerY > viewport.bottom - edge && tab != order.lastOrNull() -> rowPx / 8
                    else -> 0f
                }
                if (step != 0f) {
                    // Moving the contents away from the finger requires the same translation on the row.
                    offset += scroll.scrollBy(step)
                    follow()
                }
            }
            withFrameNanos {}
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // all the items and the switch are taller than a small landscape screen
        Column(Modifier.onGloballyPositioned { viewport = it.boundsInWindow() }.verticalScroll(scroll)) {
            Text(
                stringResource(R.string.tatrak_dock_editor),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            val labels = DockLabels.remember()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth()
                        .toggleable(labels, role = Role.Switch) { DockLabels.set(context, it) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(stringResource(R.string.tatrak_dock_labels), fontSize = 16.sp, modifier = Modifier.weight(1f))
                Switch(checked = labels, onCheckedChange = null)
            }
            SectionLabel(R.string.tatrak_dock_in_bar)
            val up = stringResource(R.string.tatrak_dock_move_up)
            val down = stringResource(R.string.tatrak_dock_move_down)
            // the gesture sits on the column, not the rows: a row that moves under the finger would lose its drag
            Column(
                Modifier.onGloballyPositioned { rows = it }.pointerInput(rowPx) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { at ->
                            order = current
                            dragged = order.getOrNull((at.y / rowPx).toInt())
                            offset = 0f
                            moved = false
                            fingerY = rows?.localToWindow(at)?.y ?: 0f
                        },
                        onDrag = { change, amount ->
                            if (dragged == null) return@detectDragGesturesAfterLongPress
                            change.consume()
                            offset += amount.y
                            if (abs(offset) > viewConfiguration.touchSlop) moved = true
                            fingerY = rows?.localToWindow(change.position)?.y ?: fingerY
                            follow()
                        },
                        onDragEnd = {
                            if (dragged != null && order != current) save(order)
                            dragged = null
                        },
                        // a cancelled drag leaves the order as it was
                        onDragCancel = { dragged = null },
                    )
                }
            ) {
                (if (dragged != null) order else stored).forEachIndexed { index, tab ->
                    key(tab) {
                        val moving = dragged == tab
                        val shift = reorderShift(index, rowPx, moving) { offset }
                        ItemRow(
                            tab,
                            settings,
                            Modifier.zIndex(if (moving) 1f else 0f)
                                .graphicsLayer {
                                    translationY = shift()
                                    shadowElevation = if (moving) 8.dp.toPx() else 0f
                                }
                                // TalkBack cannot drag: the moves that exist from here, on the row TalkBack reads
                                .semantics {
                                    val at = stored.indexOf(tab)
                                    customActions =
                                        listOfNotNull(
                                            if (at > 0) CustomAccessibilityAction(up) { move(tab, -1) } else null,
                                            if (at < stored.lastIndex) CustomAccessibilityAction(down) { move(tab, 1) } else null,
                                        )
                                },
                        ) {
                            if (tab !in DockItems.FIXED) {
                                IconButton(onClick = { save(current - tab) }) {
                                    Icon(painterResource(R.drawable.ic_close_24dp), stringResource(R.string.tatrak_dock_remove), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(
                                painterResource(R.drawable.tatrak_ic_drag_handle_24dp),
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }
            val more = DockItems.AVAILABLE.filter { it !in stored }
            if (more.isNotEmpty()) {
                SectionLabel(R.string.tatrak_dock_more)
                val full = stored.size >= DockItems.MAX
                more.forEach { tab ->
                    ItemRow(tab, settings) {
                        IconButton(onClick = { save(DockEdits.added(current, tab)) }, enabled = !full) {
                            Icon(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.add))
                        }
                    }
                }
                if (full) Hint(R.string.tatrak_dock_full)
            }
            Hint(R.string.tatrak_dock_hint)
        }
    }
}

@Composable
private fun SectionLabel(label: Int) =
    Text(
        stringResource(label),
        color = MaterialTheme.colorScheme.primary,
        fontSize = 14.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
    )

@Composable
private fun Hint(text: Int) =
    Text(
        stringResource(text),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )

@Composable
private fun ItemRow(tab: MainTab, profileIsSettings: Boolean, modifier: Modifier = Modifier, end: @Composable () -> Unit) {
    val (icon, label) = dockIcon(tab, profileIsSettings)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // one node with the name (and the move actions); the buttons stay nodes of their own
        modifier = modifier.semantics(mergeDescendants = true) {}.fillMaxWidth().height(EditorRowHeight).padding(start = 20.dp, end = 4.dp),
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Text(stringResource(label), fontSize = 16.sp, modifier = Modifier.weight(1f).padding(start = 20.dp))
        end()
    }
}
