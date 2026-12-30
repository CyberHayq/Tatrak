package am.cyberhayq.chat.ui.choosecontact

import am.cyberhayq.chat.ui.chat.LetterAvatar
import am.cyberhayq.chat.ui.chatlist.inErrorColor
import am.cyberhayq.chat.ui.common.AVATAR_SIZE
import am.cyberhayq.chat.ui.common.AvatarRow
import am.cyberhayq.chat.ui.common.ChangeFade
import am.cyberhayq.chat.ui.common.ChangeVisibility
import am.cyberhayq.chat.ui.common.EmptyText
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.TopBarSearch
import am.cyberhayq.chat.ui.common.changeProgress
import am.cyberhayq.chat.ui.common.inertWhile
import am.cyberhayq.chat.ui.common.listBottom
import am.cyberhayq.chat.ui.theme.fabFill
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.UIHelper
import kotlin.math.roundToInt

@Immutable
data class ChooseContactEntry(
    /** Account uuid and address: one row per account's contact. */
    val key: String,
    /** The address the classic screen selects and returns. */
    val jid: String,
    val name: String,
    /** The address with look-alike characters marked. */
    val address: AnnotatedString,
)

/** A picked contact, as a chip under the top bar. */
@Immutable
data class ChosenContact(val jid: String, val name: String)

@Immutable
data class ChooseContactState(
    val title: String = "",
    /** EXTRA_SELECT_MULTIPLE: rows toggle a check mark, the FAB submits. */
    val multiple: Boolean = false,
    /** EXTRA_SHOW_ENTER_JID: the FAB opens the enter-address dialog while nothing is picked. */
    val showEnterJid: Boolean = false,
    /** The activity's `filterContacts` result, in its order. */
    val contacts: List<ChooseContactEntry> = emptyList(),
    /** In the order they were picked. */
    val selected: List<ChosenContact> = emptyList(),
    /** Set once the first list arrived, so the empty text doesn't flash at start. */
    val loaded: Boolean = false,
)

interface ChooseContactActions {
    fun back()

    fun search(needle: String)

    /** The keyboard's search key: the classic `onEditorAction` (single mode picks the only match). */
    fun searchDone()

    /** Single mode: returns this contact. */
    fun pick(key: String)

    /** Multi mode: adds or removes this address; [key] is the row it was picked from, so its chip shows that contact. */
    fun toggle(jid: String, key: String? = null)

    /** Multi mode: drops every pick, as the classic action mode did when it closed. */
    fun clearSelection()

    /** The classic FAB: submits the selection, or opens the enter-address dialog while it is empty. */
    fun fab()

    /** [key] is a row's key or a chip's address. */
    fun cachedAvatar(key: String, sizePx: Int): Bitmap?

    suspend fun avatar(key: String, sizePx: Int): Bitmap?
}

/** The contact chooser over ChooseContactActivity, after Telegram's GroupCreateActivity: chips of the picked contacts, check marks, a FAB. */
@Composable
fun ChooseContactScreen(state: ChooseContactState, actions: ChooseContactActions, initialSearch: String? = null) {
    var searching by rememberSaveable { mutableStateOf(initialSearch != null) }
    var needle by rememberSaveable { mutableStateOf(initialSearch.orEmpty()) }
    LaunchedEffect(actions) { actions.search(needle) }
    val setNeedle = { value: String ->
        needle = value
        actions.search(value)
    }
    val closeSearch = {
        searching = false
        setNeedle("")
    }
    // Back drops the picks first, as the classic action mode did; the search, composed later, closes before that
    val clearPicks = state.multiple && state.selected.isNotEmpty()
    BackHandler(enabled = clearPicks) { actions.clearSelection() }
    BackHandler(enabled = searching) { closeSearch() }
    val picked = remember(state.selected) { state.selected.mapTo(HashSet()) { it.jid } }
    val avatarPx = with(LocalDensity.current) { AVATAR_SIZE.dp.toPx().roundToInt() }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            TatrakScaffold(
                topBar = {
                    TatrakTopBar(
                        title = state.title,
                        subtitle =
                            if (state.multiple && state.selected.isNotEmpty())
                                pluralStringResource(R.plurals.tatrak_choose_contact_selected, state.selected.size, state.selected.size)
                            else null,
                        onBack = { if (searching) closeSearch() else if (clearPicks) actions.clearSelection() else actions.back() },
                        search =
                            if (!searching) null
                            else TopBarSearch(needle, stringResource(R.string.search_contacts), setNeedle, actions::searchDone),
                    ) {
                        if (!searching) {
                            IconButton(onClick = { searching = true }) {
                                Icon(painterResource(R.drawable.ic_search_24dp), stringResource(R.string.search))
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) { top ->
                Box(Modifier.fillMaxSize()) {
                    // measured before the list, which starts under them: it moves down as they grow in
                    var chipsPx by remember { mutableIntStateOf(0) }
                    Box(Modifier.zIndex(1f).padding(top = top).onSizeChanged { chipsPx = it.height }) {
                        ChangeVisibility(state.selected.takeIf { state.multiple && it.isNotEmpty() }) { Chips(it, actions) }
                    }
                    val checked = stringResource(R.string.tatrak_choose_contact_checked)
                    LazyColumn(
                        Modifier.layout { list, constraints ->
                            val placed = list.measure(constraints.offset(vertical = -chipsPx))
                            layout(placed.width, placed.height + chipsPx) { placed.place(0, chipsPx) }
                        }.fillMaxSize().listBottom().imePadding(),
                        // the last row stays clear of the FAB
                        contentPadding = PaddingValues(top = top, bottom = 88.dp),
                    ) {
                        items(state.contacts, key = { it.key }) { entry ->
                            val avatar by
                                produceState(actions.cachedAvatar(entry.key, avatarPx), entry.key, avatarPx) {
                                    value = actions.avatar(entry.key, avatarPx)
                                }
                            val isPicked = entry.jid in picked
                            AvatarRow(
                                name = entry.name,
                                subtitle = entry.address.inErrorColor(),
                                avatar = avatar,
                                onClick = {
                                    if (!state.multiple) {
                                        actions.pick(entry.key)
                                    } else {
                                        actions.toggle(entry.jid, entry.key)
                                        // as Telegram: a contact added from the search clears it for the next one
                                        if (!isPicked && needle.isNotEmpty()) setNeedle("")
                                    }
                                },
                                trailing = if (state.multiple) {{ Check(isPicked, checked) }} else null,
                            )
                        }
                        if (state.loaded && state.contacts.isEmpty()) {
                            item(key = "empty") {
                                EmptyText(
                                    stringResource(if (needle.isEmpty()) R.string.tatrak_choose_contact_empty else R.string.tatrak_new_chat_nothing_found)
                                )
                            }
                        }
                    }
                }
            }
            val submit = state.multiple && state.selected.isNotEmpty()
            val fab = submit || state.showEnterJid
            AnimatedVisibility(
                fab,
                Modifier.align(Alignment.BottomEnd),
                enter = fadeIn(tween(CHANGE_MS)) + scaleIn(tween(CHANGE_MS)),
                exit = fadeOut(tween(CHANGE_MS)) + scaleOut(tween(CHANGE_MS)),
            ) {
                FloatingActionButton(
                    onClick = actions::fab,
                    shape = CircleShape,
                    containerColor = fabFill(MaterialTheme.colorScheme.primary),
                    contentColor = Color.White,
                    modifier = Modifier.navigationBarsPadding().imePadding().padding(16.dp).inertWhile(!fab),
                ) {
                    // going away it keeps the arrow
                    ChangeFade(!submit && state.showEnterJid, CHANGE_MS) { enter ->
                        if (enter) Icon(painterResource(R.drawable.ic_person_add_24dp), stringResource(R.string.enter_contact))
                        else Icon(painterResource(R.drawable.ic_navigate_next_24dp), stringResource(R.string.next))
                    }
                }
            }
        }
    }
}

/** Telegram's `GroupCreateActivity`: its button, chips and check marks. */
private const val CHANGE_MS = 150

/** Telegram's round check at the end of a row; read by TalkBack as part of the row when set. */
@Composable
private fun Check(on: Boolean, description: String) {
    val primary = MaterialTheme.colorScheme.primary
    val filled = changeProgress(on, CHANGE_MS)
    Box(Modifier.size(24.dp).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = filled() }.background(primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_check_24dp), description.takeIf { on }, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

/** The picked contacts under the top bar, scrolling sideways; a tap on one removes it. */
@Composable
private fun Chips(selected: List<ChosenContact>, actions: ChooseContactActions) {
    val avatarPx = with(LocalDensity.current) { 32.dp.toPx().roundToInt() }
    val row = rememberLazyListState()
    val count = remember { intArrayOf(selected.size) }
    LaunchedEffect(selected.size) {
        // a new chip comes last, maybe out of sight
        if (selected.size > count[0]) row.animateScrollToItem(selected.lastIndex)
        count[0] = selected.size
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            items(selected, key = { it.jid }) { chip ->
                val avatar by
                    // keyed on the whole chip: its name changes once the service knows the contact, and the avatar is read again
                    produceState(actions.cachedAvatar(chip.jid, avatarPx), chip, avatarPx) {
                        value = actions.avatar(chip.jid, avatarPx)
                    }
                val remove = stringResource(R.string.tatrak_choose_contact_remove, chip.name)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.animateItem(tween(CHANGE_MS), tween(CHANGE_MS), tween(CHANGE_MS)).padding(end = 6.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) { actions.toggle(chip.jid) }
                            .padding(end = 8.dp),
                ) {
                    LetterAvatar(avatar, chip.name.take(1).uppercase(), remember(chip.name) { UIHelper.getColorForName(chip.name) }, 32.dp, 14.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(chip.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                    Spacer(Modifier.width(4.dp))
                    Icon(painterResource(R.drawable.ic_close_24dp), remove, modifier = Modifier.size(18.dp))
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
