package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.chat.LetterAvatar
import am.cyberhayq.chat.ui.chatlist.ClassicBars
import am.cyberhayq.chat.ui.chatlist.FloatingTopBar
import am.cyberhayq.chat.ui.chatlist.TatrakAppBar
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.StatusBarIcons
import am.cyberhayq.chat.ui.theme.backdropSource
import am.cyberhayq.chat.ui.theme.clipUnderTopBar
import am.cyberhayq.chat.ui.theme.fadeUnderBars
import am.cyberhayq.chat.ui.theme.rememberBarBackdrop
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.UIHelper

/**
 * Shared pieces of the Telegram-style list screens of stage 7 (new chat, message search, media,
 * accounts, share target): one top bar, section headers and the avatar row.
 */

/** A search field that replaces the title while [TatrakTopBar] is searching. */
@Immutable
data class TopBarSearch(
    val needle: String,
    val hint: String,
    val onNeedle: (String) -> Unit,
    val onDone: () -> Unit = {},
    val focusRequest: Int? = null,
)

/** One overflow-menu entry. */
@Immutable
data class MenuEntry(
    val label: String,
    val checked: Boolean? = null,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * The top bar in the chat colours. With [search] set, the title becomes a focused search field;
 * [menu] goes into a three-dot overflow after [actions]. No [onBack]: no back button (a main tab).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TatrakTopBar(
    title: String,
    /** Null hides the back arrow (the classic screen's up navigation turned off). */
    onBack: (() -> Unit)?,
    search: TopBarSearch? = null,
    menu: List<MenuEntry> = emptyList(),
    @DrawableRes navigationIcon: Int = R.drawable.ic_arrow_back_24dp,
    /** A smaller second line under [title] (the contact chooser's selected count). */
    subtitle: String? = null,
    /** A bar for the selected items instead of a page's title: one glass bar. */
    selection: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val bar = TatrakTheme.chatColors
    val onBar = bar.onTopBar
    StatusBarIcons(dark = bar.topBar.luminance() > 0.5f)
    TatrakAppBar(
        // a page's name and buttons stand plain; the search field and a selection have their glass
        glass = search != null || selection,
        selection = selection,
        // landscape: keep the actions clear of a side navigation bar or cutout
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = bar.topBar,
                titleContentColor = onBar,
                navigationIconContentColor = onBar,
                actionIconContentColor = onBar,
            ),
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(navigationIcon), stringResource(R.string.tatrak_chat_back))
                }
            }
        },
        title = {
            if (search != null) {
                BarSearchField(search)
            } else if (subtitle != null) {
                Column {
                    Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, color = bar.onTopBarMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        actions = {
            actions()
            if (menu.isNotEmpty()) OverflowMenu(menu)
        },
    )
}

/**
 * A screen with [topBar] (and [tabs] under it) over [content]. With floating bars on, they float in the chat list's pills
 * ([FloatingTopBar]) and the content runs under them, fading into them (blurred under them with "Blur under bars"); [content]
 * gets their height to pad its list's top with. [floatingTop] draws the floating top slot itself instead (its own pills over
 * the backdrop). Glass bars ([LocalGlassBars]): bar, tabs and [underBar] stay full width in one glass strip ([ClassicBars])
 * and the content runs under it, shown through it unfaded. Off: bar, tabs and content in a column as before, [content] gets
 * 0 dp. A [bottomBar] (the chat list's
 * dock on a main tab) sits under the content, or floats over it like the top bar; [LocalBottomBar] tells the content.
 * [underBar] (the voice mini bar) sits under the bar and its tabs, or under the floating pills; it gets the backdrop.
 */
@Composable
fun TatrakScaffold(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    tabs: (@Composable () -> Unit)? = null,
    floatingTop: (@Composable (BarBackdrop?) -> Unit)? = null,
    bottomBar: (@Composable (BarBackdrop?) -> Unit)? = null,
    underBar: (@Composable (BarBackdrop?) -> Unit)? = null,
    content: @Composable ColumnScope.(top: Dp) -> Unit,
) {
    val floating = LocalFloatingBars.current
    if (!floating && !LocalGlassBars.current) {
        Column(modifier) {
            topBar()
            tabs?.invoke()
            underBar?.invoke(null)
            if (bottomBar == null) {
                content(0.dp)
            } else {
                // the bar below takes the navigation bar
                Column(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))) {
                    CompositionLocalProvider(LocalBottomBar provides 0.dp) { content(0.dp) }
                }
                bottomBar(null)
            }
        }
        return
    }
    val backdrop = rememberBarBackdrop()
    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (floating) Column {
                if (floatingTop != null) floatingTop(backdrop) else FloatingTopBar(backdrop, tabs, topBar)
                underBar?.invoke(backdrop)
            } else ClassicBars(backdrop) {
                topBar()
                tabs?.invoke()
                underBar?.invoke(backdrop)
            }
        },
        bottomBar = { bottomBar?.invoke(backdrop) },
    ) { bars ->
        Column(Modifier.fillMaxSize().then(if (floating) Modifier.fadeUnderBars(bars) else Modifier.clipUnderTopBar(bars.calculateTopPadding())).backdropSource(backdrop)) {
            CompositionLocalProvider(LocalBottomBar provides if (bottomBar == null) null else bars.calculateBottomPadding()) {
                content(bars.calculateTopPadding())
            }
        }
    }
}

/**
 * Inside a [TatrakScaffold] with a bottom bar: how far the content's list pads its end for it (the navigation bar
 * included); null without one, when the list pads for the navigation bar itself.
 */
val LocalBottomBar = staticCompositionLocalOf<Dp?> { null }

/** A list's padding in a [TatrakScaffold]: [top] for its floating top bar, and its bottom bar if any (see [listBottom]). */
@Composable
fun listPadding(top: Dp): PaddingValues = PaddingValues(top = top, bottom = LocalBottomBar.current ?: 0.dp)

/** The navigation bar padding a list in a [TatrakScaffold] takes, unless a bottom bar takes it ([listPadding]). */
@Composable
fun Modifier.listBottom(): Modifier = if (LocalBottomBar.current == null) navigationBarsPadding() else sideInsets()

/** Keeps content clear of a side navigation bar (three buttons on a phone on its side) and of a cutout at the side. */
@Composable
fun Modifier.sideInsets(): Modifier =
    windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))

/** Scrolls [list] to its top each time [signal] changes (a tap on the current main tab), not when first composed. */
@Composable
fun ScrollToTopOn(signal: Int, list: LazyListState) {
    var seen by remember { mutableIntStateOf(signal) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(signal) {
        if (signal != seen) {
            seen = signal
            // a page kept composed off screen (MainTabs, lifecycle CREATED) ignores a tap on another tab
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) list.animateScrollToItem(0)
        }
    }
}

/** The search field of a top bar's title: [TatrakTopBar]'s, and the chat list's in the floating header. */
@Composable
internal fun BarSearchField(search: TopBarSearch, onBar: Color = TatrakTheme.chatColors.onTopBar, muted: Color = TatrakTheme.chatColors.onTopBarMuted) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(search.focusRequest) { focus.requestFocus() }
    Box(contentAlignment = Alignment.CenterStart) {
        if (search.needle.isEmpty()) {
            Text(search.hint, color = muted, fontSize = 18.sp, maxLines = 1)
        }
        BasicTextField(
            value = search.needle,
            onValueChange = search.onNeedle,
            singleLine = true,
            textStyle = TextStyle(color = onBar, fontSize = 18.sp),
            cursorBrush = SolidColor(onBar),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search.onDone() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}

@Composable
private fun OverflowMenu(menu: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.tatrak_ic_more_vert_24dp), stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            menu.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.label) },
                    trailingIcon =
                        if (entry.checked == true) {
                            { Icon(painterResource(R.drawable.ic_check_24dp), null) }
                        } else {
                            null
                        },
                    enabled = entry.enabled,
                    onClick = {
                        open = false
                        entry.onClick()
                    },
                )
            }
        }
    }
}

@Composable
fun SectionTitle(title: String) {
    Text(
        title,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier =
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** A centred grey line for empty lists and "nothing found". */
@Composable
fun EmptyText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 15.sp,
        modifier = modifier.fillMaxWidth().padding(24.dp),
    )
}

/**
 * [content] with a dropdown of [MenuEntry]s under it; [content] gets `show`, which opens it with the
 * given entries (none: nothing opens). [AvatarRow]'s menu, and the group sender's in the chat.
 */
@Composable
fun EntryMenuBox(modifier: Modifier = Modifier, content: @Composable (show: (List<MenuEntry>) -> Unit) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf(emptyList<MenuEntry>()) }
    // a menu opened over the keyboard is placed for the shorter window and stays there once the
    // keyboard goes (a long one ends at the window top), so the keyboard goes first
    var menuPending by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val show: (List<MenuEntry>) -> Unit =
        remember(keyboard, ime, density) {
            { list ->
                if (list.isNotEmpty()) {
                    entries = list
                    if (ime.getBottom(density) > 0) {
                        keyboard?.hide()
                        menuPending = true
                    } else {
                        menuOpen = true
                    }
                }
            }
        }
    LaunchedEffect(menuPending) {
        if (!menuPending) return@LaunchedEffect
        withTimeoutOrNull(1000) { snapshotFlow { ime.getBottom(density) == 0 }.first { it } }
        menuPending = false
        menuOpen = true
    }
    Box(modifier) {
        content(show)
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            entries.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    enabled = item.enabled,
                    onClick = {
                        menuOpen = false
                        item.onClick()
                    },
                )
            }
        }
    }
}

/**
 * Avatar, name and one subtitle line, with an optional [trailing] slot and a long-press menu.
 * [subtitleAccent] paints the subtitle in the primary colour (online, connected). [menuOnLongPress]
 * builds the menu at the long press instead of [menu], for menus too costly to work out per row.
 * [onLongClick] runs an action at the long press instead of a menu; [longClickLabel] names it for TalkBack.
 * [menuOnTap] swaps tap and long press: a tap opens the menu, a long press runs [onClick]; [onClickLabel]
 * tells TalkBack what the tap does.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AvatarRow(
    name: String,
    subtitle: AnnotatedString,
    avatar: Bitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitleColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    menu: List<MenuEntry> = emptyList(),
    subtitleLines: Int = 1,
    trailing: (@Composable () -> Unit)? = null,
    topEnd: String? = null,
    /** Right after the name; a long name is cut before it. */
    nameEnd: (@Composable () -> Unit)? = null,
    menuOnLongPress: (() -> List<MenuEntry>)? = null,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    menuOnTap: Boolean = false,
    onClickLabel: String? = null,
    /** Drawn over the avatar. */
    badge: (@Composable BoxScope.() -> Unit)? = null,
) {
    EntryMenuBox(modifier) { show ->
        val openMenu =
            when {
                menuOnLongPress != null -> ({ show(menuOnLongPress()) })
                menu.isNotEmpty() -> ({ show(menu) })
                else -> null
            }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.fillMaxWidth()
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = onClickLabel,
                        onLongClickLabel = longClickLabel,
                        onClick = if (menuOnTap && openMenu != null) openMenu else onClick,
                        onLongClick =
                            when {
                                menuOnTap -> onClick
                                onLongClick != null -> onLongClick
                                else -> openMenu
                            },
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Box {
                LetterAvatar(
                    avatar,
                    name.take(1).uppercase(),
                    remember(name) { UIHelper.getColorForName(name) },
                    AVATAR_SIZE.dp,
                    18.sp,
                )
                badge?.invoke(this)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name,
                            fontSize = 16.sp,
                            fontWeight = if (topEnd != null) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        nameEnd?.invoke()
                    }
                    if (topEnd != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(topEnd, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                // no empty line under the name: it centres on the avatar instead
                if (subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        fontSize = 14.sp,
                        maxLines = subtitleLines,
                        overflow = TextOverflow.Ellipsis,
                        color = subtitleColor,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
    }
    HorizontalDivider(Modifier.padding(start = (16 + AVATAR_SIZE + 14).dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/** Avatar size of [AvatarRow] in dp; also the pixel size the hosts load avatars at. */
const val AVATAR_SIZE = 44
