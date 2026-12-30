package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.common.CheckMark
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.withFrameNanos
import am.cyberhayq.chat.ui.common.AvatarRow
import am.cyberhayq.chat.ui.common.EmptyText
import am.cyberhayq.chat.ui.common.SectionTitle
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.TopBarSearch
import am.cyberhayq.chat.ui.common.reorderShift
import am.cyberhayq.chat.ui.theme.TatrakTheme
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import eu.siacs.conversations.R
import kotlin.math.abs

interface ChatFoldersActions {
    /** Applies [change] to the stored folders. */
    fun save(change: (FolderSetup) -> FolderSetup)

    /** The editor of [folder] ([ChatFoldersScreen]'s `startFolder`), as a screen of its own. */
    fun open(folder: String) {}

    fun close()
}

/** A new folder in [ChatFoldersScreen]'s editor (folder ids are never empty). */
private const val NEW = ""

/**
 * Settings → Chat folders (issue #14): the tabs in order, reordered by a long press and drag, the
 * recommended (hidden) built-ins; or the folder editor with its chat picker: [startFolder] opens
 * that folder's, [startChats] a new folder with those chats picked. [chats] is every chat, archived included.
 */
@Composable
fun ChatFoldersScreen(
    setup: FolderSetup,
    chats: List<ChatListItem>,
    actions: ChatFoldersActions,
    startFolder: String? = null,
    startChats: List<String>? = null,
    initialPicker: Boolean = false,
) {
    val byUuid = remember(chats) { chats.associateBy { it.uuid } }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        val id = startFolder ?: startChats?.let { NEW }
        val original = id?.let(setup::folder)
        if (id == null) {
            FolderList(setup, byUuid, actions, onOpen = actions::open)
        } else if (id != NEW && original == null) {
            // deleted meanwhile (from the tab menu, another window)
            LaunchedEffect(id) { actions.close() }
        } else {
            key(id) {
                FolderEditor(
                    original = original,
                    initialChats = startChats.orEmpty(),
                    byUuid = byUuid,
                    chats = chats,
                    initialPicker = initialPicker,
                    onSave = { folder ->
                        // a folder deleted meanwhile (tab menu, another window) is not brought back
                        actions.save { if (original != null && it.folder(id) == null) it else it.saved(folder) }
                        actions.close()
                    },
                    onDelete = {
                        actions.save { it.deleted(id) }
                        actions.close()
                    },
                    onClose = actions::close,
                )
            }
        }
    }
}

private val FolderRowHeight = 64.dp

@Composable
private fun FolderList(setup: FolderSetup, byUuid: Map<String, ChatListItem>, actions: ChatFoldersActions, onOpen: (String) -> Unit) {
    val current by rememberUpdatedState(setup)
    // the order while a finger drags a row; saved when it lets go
    var order by remember { mutableStateOf(emptyList<String>()) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    // the row's laid-out height: layout rounds dp to whole pixels
    val rowPx = with(density) { FolderRowHeight.roundToPx().toFloat() }
    val scroll = rememberScrollState()
    // the finger and the visible part of the list, in window pixels, for scrolling at the edges
    var fingerY by remember { mutableFloatStateOf(0f) }
    var moved by remember { mutableStateOf(false) } // a row that is only held does not scroll the list
    var rows by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var view by remember { mutableStateOf(Rect.Zero) }
    // moves the dragged row a place for every half row it is away from its own (a fast move crosses several)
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
    TatrakScaffold(
        topBar = { TatrakTopBar(stringResource(R.string.tatrak_folders), onBack = actions::close) },
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
    ) { top ->
        val topPx = with(density) { top.toPx() }
        // a finger held near the top or bottom scrolls the list, the dragged row staying under it
        LaunchedEffect(dragged != null) {
            while (dragged != null) {
                val step =
                    when {
                        !moved -> 0f
                        fingerY < view.top + topPx + rowPx -> -rowPx / 8
                        fingerY > view.bottom - rowPx -> rowPx / 8
                        else -> 0f
                    }
                if (step != 0f) {
                    offset += scroll.scrollBy(step)
                    follow()
                }
                withFrameNanos {}
            }
        }
        Column(
            Modifier.fillMaxSize()
                .onGloballyPositioned { view = it.boundsInWindow() }
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(top = top)
        ) {
            SectionTitle(stringResource(R.string.tatrak_folders_mine))
            FolderRow(stringResource(R.string.tatrak_tab_all), stringResource(R.string.tatrak_folder_all_chats))
            // the gesture sits on the column, not the rows: a row that moves under the finger would lose its drag
            Column(
                Modifier.onGloballyPositioned { rows = it }
                    .pointerInput(rowPx) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { at ->
                                order = current.order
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
                                if (dragged != null && order != current.order) actions.save { it.reordered(order) }
                                dragged = null
                            },
                            // a cancelled drag leaves the order as it was
                            onDragCancel = { dragged = null },
                        )
                    }
            ) {
                (if (dragged != null) order else setup.order).forEachIndexed { index, id ->
                    key(id) {
                        val folder = setup.folder(id) ?: ChatFolder(id)
                        val moving = dragged == id
                        val shift = reorderShift(index, rowPx, moving) { offset }
                        FolderRow(
                            title = folder.label(),
                            subtitle =
                                if (folder.builtIn) builtInHint(id)
                                else folder.chats.count { it in byUuid }.let { pluralStringResource(R.plurals.tatrak_folder_chat_count, it, it) },
                            onClick = if (folder.builtIn) null else ({ onOpen(id) }),
                            modifier =
                                Modifier.zIndex(if (moving) 1f else 0f).graphicsLayer {
                                    translationY = shift()
                                    shadowElevation = if (moving) 8.dp.toPx() else 0f
                                },
                        ) {
                            if (folder.builtIn) {
                                IconButton(onClick = { actions.save { it.hide(id) } }) {
                                    Icon(painterResource(R.drawable.ic_visibility_off), stringResource(R.string.tatrak_folder_hide), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(
                                painterResource(R.drawable.tatrak_ic_drag_handle_24dp),
                                stringResource(R.string.tatrak_folder_reorder),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }
            FolderRow(
                stringResource(R.string.tatrak_folder_create),
                null,
                icon = R.drawable.ic_add_24dp,
                accent = true,
                onClick = { onOpen(NEW) },
            )
            Text(
                stringResource(R.string.tatrak_folders_hint),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            if (setup.hidden.isNotEmpty()) {
                SectionTitle(stringResource(R.string.tatrak_folders_recommended))
                setup.hidden.forEach { id ->
                    FolderRow(ChatFolder(id).label(), builtInHint(id)) {
                        TextButton(onClick = { actions.save { it.restore(id) } }) { Text(stringResource(R.string.add)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun builtInHint(id: String): String =
    stringResource(
        when (id) {
            ChatFolder.PERSONAL -> R.string.tatrak_folder_personal_hint
            ChatFolder.GROUPS -> R.string.tatrak_folder_groups_hint
            else -> R.string.tatrak_folder_unread_hint
        }
    )

@Composable
private fun FolderRow(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    icon: Int = R.drawable.ic_folder_open_24dp,
    accent: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    // the divider is inside the height: the drag in FolderList counts rows by FolderRowHeight
    Column(modifier.height(FolderRowHeight).background(MaterialTheme.colorScheme.surface)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier =
                Modifier.fillMaxWidth()
                    .weight(1f)
                    .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
                    .padding(start = 16.dp, end = 4.dp),
        ) {
            Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = 16.sp,
                    color = if (accent) tint else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            trailing?.invoke()
        }
        HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun FolderEditor(
    original: ChatFolder?,
    initialChats: List<String>,
    byUuid: Map<String, ChatListItem>,
    chats: List<ChatListItem>,
    initialPicker: Boolean,
    onSave: (ChatFolder) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    // gone chats (another account's, removed) are kept here unseen and dropped when saved
    var picked by rememberSaveable { mutableStateOf(original?.chats ?: initialChats) }
    var picking by rememberSaveable { mutableStateOf(initialPicker) }
    var askDiscard by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val changed = name.trim() != original?.name.orEmpty() || picked != (original?.chats ?: initialChats)
    // Telegram's checkDoneButton: a name within the limit, a chat that still exists, and for an existing folder a change
    val canSave = ChatFolder.nameFits(name) && picked.any { it in byUuid } && (original == null || changed)
    fun save() = onSave(ChatFolder(original?.id ?: ChatFolder.newId(), name.trim(), picked))

    BackHandler(enabled = !picking && changed) { askDiscard = true }
    if (picking) {
        ChatPicker(chats, picked, onToggle = { uuid -> picked = if (uuid in picked) picked - uuid else picked + uuid }) { picking = false }
        return
    }
    val bar = TatrakTheme.chatColors
    TatrakScaffold(
        topBar = {
            TatrakTopBar(
                stringResource(if (original == null) R.string.tatrak_folder_new else R.string.tatrak_folder_edit),
                onBack = { if (changed) askDiscard = true else onClose() },
            ) {
                TextButton(
                    onClick = ::save,
                    enabled = canSave,
                    colors = ButtonDefaults.textButtonColors(contentColor = bar.onTopBar, disabledContentColor = bar.onTopBarMuted),
                ) {
                    Text(stringResource(R.string.save), fontSize = 16.sp)
                }
            }
        },
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
    ) { top ->
        val shown = picked.mapNotNull(byUuid::get)
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(top = top)) {
            item(key = "name") {
                val length = name.trim().let { it.codePointCount(0, it.length) }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.replace('\n', ' ') },
                    label = { Text(stringResource(R.string.tatrak_folder_name)) },
                    singleLine = true,
                    isError = length > ChatFolder.MAX_NAME,
                    supportingText = { Text("$length/${ChatFolder.MAX_NAME}") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item(key = "title") { SectionTitle(stringResource(R.string.tatrak_folder_chats)) }
            item(key = "add") {
                FolderRow(stringResource(R.string.tatrak_folder_add_chats), null, icon = R.drawable.ic_add_24dp, accent = true, onClick = { picking = true })
            }
            items(shown, key = { it.uuid }) { chat ->
                AvatarRow(
                    name = chat.title,
                    subtitle = if (chat.isArchived) AnnotatedString(stringResource(R.string.tatrak_folder_archived)) else AnnotatedString(""),
                    avatar = chat.avatar,
                    onClick = {},
                    trailing = {
                        IconButton(onClick = { picked = picked - chat.uuid }) {
                            Icon(painterResource(R.drawable.ic_close_24dp), stringResource(R.string.tatrak_remove), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
            if (original != null) {
                item(key = "delete") {
                    TextButton(
                        onClick = { askDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Text(stringResource(R.string.tatrak_folder_delete), fontSize = 16.sp)
                    }
                }
            }
        }
    }
    if (askDiscard) {
        // Telegram's checkDiscard: save or drop the changes
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.tatrak_folder_unsaved)) },
            text = { Text(stringResource(R.string.tatrak_folder_unsaved_text)) },
            confirmButton = {
                if (canSave) {
                    TextButton(onClick = {
                        askDiscard = false
                        save()
                    }) { Text(stringResource(R.string.save)) }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    askDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.tatrak_folder_discard)) }
            },
        )
    }
    if (askDelete && original != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.tatrak_folder_delete_title, original.name)) },
            text = { Text(stringResource(R.string.tatrak_folder_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.tatrak_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Every chat, archived included, with check marks and a search; changes go straight to the editor. */
@Composable
private fun ChatPicker(chats: List<ChatListItem>, picked: List<String>, onToggle: (String) -> Unit, onDone: () -> Unit) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var needle by rememberSaveable { mutableStateOf("") }
    val shown =
        remember(chats, needle) {
            val n = needle.trim()
            if (n.isEmpty()) chats else chats.filter { it.title.contains(n, ignoreCase = true) }
        }
    fun back() {
        if (searching) {
            searching = false
            needle = ""
        } else {
            onDone()
        }
    }
    BackHandler(onBack = ::back)
    TatrakScaffold(
        topBar = {
            TatrakTopBar(
                title = stringResource(R.string.tatrak_folder_add_chats),
                onBack = ::back,
                search = if (searching) TopBarSearch(needle, stringResource(R.string.search), { needle = it }) else null,
            ) {
                if (!searching) {
                    IconButton(onClick = { searching = true }) {
                        Icon(painterResource(R.drawable.ic_search_24dp), stringResource(R.string.search))
                    }
                }
                IconButton(onClick = onDone) { Icon(painterResource(R.drawable.ic_check_24dp), stringResource(R.string.done)) }
            }
        },
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
    ) { top ->
        if (shown.isEmpty()) {
            EmptyText(stringResource(R.string.tatrak_nothing_found), Modifier.padding(top = top))
        }
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(top = top)) {
            items(shown, key = { it.uuid }) { chat ->
                val checked = chat.uuid in picked
                AvatarRow(
                    name = chat.title,
                    subtitle = if (chat.isArchived) AnnotatedString(stringResource(R.string.tatrak_folder_archived)) else AnnotatedString(""),
                    avatar = chat.avatar,
                    onClick = { onToggle(chat.uuid) },
                    trailing = { CheckMark(checked) },
                )
            }
        }
    }
}
