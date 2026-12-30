package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.common.sideInsets
import am.cyberhayq.chat.ui.common.inertWhile
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.LocalChatColors
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.barShape
import am.cyberhayq.chat.ui.theme.glassBackdrop
import am.cyberhayq.chat.ui.theme.outerShadow
import am.cyberhayq.chat.ui.theme.barAlpha
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import am.cyberhayq.chat.ui.theme.LocalTatrakStyle
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOutQuad
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarColors
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R

/** The Slate and Sea bottom bar shows only while the list itself is on screen (not searching, in the archive or selecting). */
internal fun dockVisible(searching: Boolean, showArchive: Boolean, selectionMode: Boolean): Boolean =
    !searching && !showArchive && !selectionMode

/**
 * Slate and Sea bottom bar: the main tabs ([MainTabs]: a tap on the current one scrolls it to the top). It extends under
 * the navigation bar.
 */
@Composable
internal fun ChatListBottomBar(
    visible: Boolean,
    selected: MainTab,
    onTab: (MainTab) -> Unit,
    blogUnread: Int = 0,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
    ) {
        val bar = TatrakTheme.chatColors.topBar
        val sides = WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .inertWhile(!visible)
                    .pageDock()
                    .background(bar)
                    .windowInsetsPadding(sides.union(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)))
                    .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            DockItems.remember().forEach { TabItem(it, selected, onTab, floating = false, avatar = null, blogUnread = blogUnread) }
        }
    }
}

/** Floating bars: the top pill's gap under the status bar (Telegram 13's header glass, 5 dp under it). */
internal val FloatingTopMargin = 5.dp

/**
 * The floating bars' fill: the bar colour at [barAlpha] (lower over the [backdrop] blurred, per its mode, when blur is on);
 * opaque outside the Glass styles (owner, 2026-12-14: their floating bars are not glass).
 */
@Composable
internal fun floatingBar(backdrop: BarBackdrop?): Color {
    val colors = TatrakTheme.chatColors
    val scheme = MaterialTheme.colorScheme
    if (!LocalTatrakStyle.current.isGlass) return colors.topBar
    return colors.topBar.copy(alpha = remember(colors, scheme, backdrop) { barAlpha(colors, scheme.primary, scheme.background, backdrop?.mode ?: BarBlur.OFF) })
}

/**
 * The classic full-width bars' [content] in a column over the bar colour; with [LocalGlassBars] over glass instead: the bar
 * colour at [barAlpha] ([floatingBar]) over the content blurred from [backdrop], without the pills' rim (Telegram's blurred
 * action bar draws blur and colour only). The bars inside go transparent over it, as in [FloatingTopBar].
 */
@Composable
internal fun ClassicBars(backdrop: BarBackdrop?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = TatrakTheme.chatColors
    if (!LocalGlassBars.current) {
        Column(modifier.background(colors.topBar).sideInsets(), content = content)
        return
    }
    // the bar takes the touches over its whole area: the rows under it are not tappable
    Column(modifier.pointerInput(Unit) {}.glassBackdrop(backdrop, RectangleShape, rim = false).background(floatingBar(backdrop)).sideInsets()) {
        CompositionLocalProvider(LocalChatColors provides colors.copy(topBar = colors.topBar.copy(alpha = 0f))) { content() }
    }
}

/**
 * Floating bars (any style with the setting on): the screen's own top bar as Telegram 13's header, its pieces (back or
 * menu button, title, actions) each in a glass pill of its own ([TatrakAppBar]), and its [tabs], if any, in a capsule under
 * it, as Telegram 13 draws its folder tabs. The margins, the gaps and the status bar area take touches too: rows faded out
 * under them are not tappable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FloatingTopBar(
    backdrop: BarBackdrop? = null,
    tabs: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = TatrakTheme.chatColors
    val fill = floatingBar(backdrop)
    val pills = remember(fill, backdrop) { HeaderPills(fill, backdrop) }
    // the bars inside go transparent over the pills' fill; the hue stays, so their status bar icons still follow it
    val clear = colors.copy(topBar = colors.topBar.copy(alpha = 0f))
    // consumes the insets, so the TopAppBar inside does not add the status bar again; the pieces' glass sits PieceInset
    // inside their touch targets, so the margins are that much smaller
    Column(Modifier.fillMaxWidth().pointerInput(Unit) {}.windowInsetsPadding(TopAppBarDefaults.windowInsets).padding(top = FloatingTopMargin - PieceInset)) {
        // Telegram: header glass 6 dp from the sides, folder tabs 10.67 dp and 7 dp under it (as the chat's pinned bar)
        Box(Modifier.padding(horizontal = 6.dp - PieceInset)) {
            CompositionLocalProvider(LocalChatColors provides clear, LocalHeaderPills provides pills, content = content)
        }
        if (tabs != null) {
            val bar = barShape()
            // 4 dp above and below: the tab indicator stays clear of the round ends
            Box(Modifier.padding(start = 11.dp, end = 11.dp, top = 7.dp - PieceInset).outerShadow(3.dp, bar).clip(bar).glassBackdrop(backdrop, bar).background(fill).padding(vertical = 4.dp)) {
                CompositionLocalProvider(LocalChatColors provides clear, content = tabs)
            }
        }
    }
}

/** Inside [FloatingTopBar]: the fill and backdrop of the header's glass pieces. Null elsewhere: the bars stay TopAppBars. */
internal class HeaderPills(val fill: Color, val backdrop: BarBackdrop?)

internal val LocalHeaderPills = staticCompositionLocalOf<HeaderPills?> { null }

/** A bar's title size: Telegram 13's 17 sp in the floating header's title pill, else the bar's own [plain] size. */
@Composable
internal fun barTitleSize(plain: TextUnit): TextUnit = if (LocalHeaderPills.current != null) HeaderTitleSize else plain

/** Telegram 13's header title in glass mode (`ActionBar.java`: 17 sp). */
private val HeaderTitleSize = 17.sp

/** Telegram's header glass is 46 dp tall; ours sits this much inside a 48 dp touch target on every side. */
internal val PieceInset = 1.dp

/**
 * The top bar of the list and chat screens: an M3 [TopAppBar] (unchanged outside floating bars) or, inside
 * [FloatingTopBar], Telegram 13's glass header: the [navigationIcon] in a circle, the [title] in a capsule filling the
 * room between, and the
 * [actions] in a capsule; a piece with nothing in it (no actions) is left out with its gap. A page ([glass] false) has
 * its name and buttons plain on the fade instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TatrakAppBar(
    navigationIcon: @Composable () -> Unit,
    title: @Composable () -> Unit,
    colors: TopAppBarColors,
    actions: @Composable RowScope.() -> Unit = {},
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    /** The title pads itself (the chat's avatar row) instead of the 18 dp inset. */
    ownTitlePadding: Boolean = false,
    /** False: a page's floating header, no glass and a larger title (owner, 2026-12-26); the rows fade out under it. */
    glass: Boolean = true,
    /** The selected items' bar: its close button, count and actions share one glass bar (owner, 2026-12-26). */
    selection: Boolean = false,
) {
    val pills = LocalHeaderPills.current
    if (pills == null) {
        TopAppBar(title = title, navigationIcon = navigationIcon, actions = actions, windowInsets = windowInsets, colors = colors)
        return
    }
    val gap = 6.dp - PieceInset * 2
    val pieces = glass && !selection
    // Telegram: the title 18 dp in from its glass; the chat's avatar row pads itself
    val titlePad = if (ownTitlePadding) 0.dp else if (pieces) 18.dp else 12.dp
    CompositionLocalProvider(
        LocalContentColor provides TatrakTheme.chatColors.onTopBar,
        // 22 sp lines: Telegram's chat subtitle starts 22 dp under its title, and both fit the 46 dp glass
        LocalTextStyle provides MaterialTheme.typography.titleLarge.copy(fontSize = if (glass) HeaderTitleSize else 20.sp, lineHeight = if (glass) 22.sp else 24.sp),
    ) {
        if (selection) HeaderPiece(pills, modifier = Modifier.fillMaxWidth().windowInsetsPadding(windowInsets)) {}
        Layout(
            contents =
                listOf(
                    { HeaderPiece(pills, pieces) { navigationIcon() } },
                    {
                        HeaderPiece(pills, pieces) {
                            Box(Modifier.padding(PieceInset).clip(barShape()).padding(horizontal = titlePad), contentAlignment = Alignment.CenterStart) { title() }
                        }
                    },
                    { HeaderPiece(pills, pieces) { Row(verticalAlignment = Alignment.CenterVertically, content = actions) } },
                ),
            modifier = Modifier.fillMaxWidth().windowInsetsPadding(windowInsets),
        ) { (nav, middle, end), constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val back = nav.first().measure(loose)
            val menu = end.first().measure(loose)
            val left = if (back.width > 0) back.width + gap.roundToPx() else 0
            val right = if (menu.width > 0) menu.width + gap.roundToPx() else 0
            val room = (constraints.maxWidth - left - right).coerceAtLeast(0)
            val head = middle.first().measure(loose.copy(minWidth = room, maxWidth = room))
            val height = maxOf(back.height, head.height, menu.height)
            layout(constraints.maxWidth, height) {
                back.placeRelative(0, (height - back.height) / 2)
                head.placeRelative(left, (height - head.height) / 2)
                menu.placeRelative(constraints.maxWidth - menu.width, (height - menu.height) / 2)
            }
        }
    }
}

/** One glass piece of the floating header: 46 dp of glass inside a 48 dp touch target, as tall as its content. */
@Composable
private fun HeaderPiece(pills: HeaderPills, glass: Boolean = true, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = barShape()
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        // empty (no actions): zero wide, so it draws nothing
        if (glass) Box(Modifier.matchParentSize().padding(PieceInset).outerShadow(3.dp, shape).clip(shape).glassBackdrop(pills.backdrop, shape).background(pills.fill))
        content()
    }
}

/**
 * Floating bars' bottom bar, as in Telegram 13: a pill with the main tabs ([DockItems]; [MainTabs]: a tap on the current
 * one scrolls it to the top), the whole width on every tab. Chats' search button sits above it, under the compose
 * button ([ChatListScreen]). Profile shows the drawer's account.
 */
@Composable
internal fun FloatingBottomBar(
    visible: Boolean,
    selected: MainTab,
    account: AccountHeader?,
    onTab: (MainTab) -> Unit,
    backdrop: BarBackdrop? = null,
    blogUnread: Int = 0,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
    ) {
        val bar = floatingBar(backdrop)
        val shape = barShape()
        val sides = WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)
        Row(
            Modifier.fillMaxWidth()
                .inertWhile(!visible)
                .pointerInput(Unit) {}
                .windowInsetsPadding(sides.union(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)))
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .pageDock()
                .outerShadow(3.dp, shape)
                .clip(shape)
                .glassBackdrop(backdrop, shape)
                .background(bar)
                .padding(4.dp)
        ) {
            DockItems.remember().forEach { TabItem(it, selected, onTab, floating = true, avatar = account?.avatar, all = account?.all == true, blogUnread = blogUnread) }
        }
    }
}

/** Chats' round glass search button over the floating bar, under the compose button (owner, 2026-12-08). */
@Composable
internal fun FloatingSearchButton(onClick: () -> Unit, backdrop: BarBackdrop?, modifier: Modifier = Modifier) {
    val shape = barShape()
    Surface(
        onClick = onClick,
        shape = shape,
        color = floatingBar(backdrop),
        contentColor = TatrakTheme.chatColors.onTopBar,
        modifier = modifier.size(48.dp).outerShadow(3.dp, shape).glassBackdrop(backdrop, shape),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_search_24dp), stringResource(R.string.search)) }
    }
}

/**
 * The dock of a main tab other than Chats (whose dock also carries the search and the compose button): the floating
 * bar or Slate and Sea's, as the chat list shows it.
 */
@Composable
internal fun TabDock(selected: MainTab, account: AccountHeader?, onTab: (MainTab) -> Unit, backdrop: BarBackdrop?, blogUnread: Int = 0) {
    if (LocalFloatingBars.current) FloatingBottomBar(true, selected, account, onTab, backdrop = backdrop, blogUnread = blogUnread)
    else ChatListBottomBar(true, selected, onTab, blogUnread)
}

/** A dock item's icon and name; Profile can stand for Settings ([profileIsSettings]). */
internal fun dockIcon(tab: MainTab, profileIsSettings: Boolean): Pair<Int, Int> =
    when (tab) {
        MainTab.CHATS -> R.drawable.ic_chat_24dp to R.string.tatrak_dock_chats
        MainTab.CONTACTS -> R.drawable.ic_contacts_24dp to R.string.contacts
        MainTab.CALLS -> R.drawable.ic_call_24dp to R.string.tatrak_calls
        MainTab.PROFILE -> if (profileIsSettings) R.drawable.ic_settings_24dp to R.string.action_settings else R.drawable.ic_person_24dp to R.string.tatrak_tab_profile
        MainTab.SETTINGS -> R.drawable.ic_settings_24dp to R.string.action_settings
        MainTab.SAVED -> R.drawable.tatrak_ic_bookmark_24dp to R.string.tatrak_saved_messages
        MainTab.MEDIA -> R.drawable.ic_image_24dp to R.string.tatrak_media_tab_media
        MainTab.BLOGS -> R.drawable.ic_description_24dp to R.string.tatrak_blogs
        MainTab.ACTIVITY -> R.drawable.ic_notifications_none_24dp to R.string.tatrak_activity_tab
    }

@Composable
internal fun RowScope.TabItem(
    tab: MainTab,
    selected: MainTab,
    onTab: (MainTab) -> Unit,
    floating: Boolean,
    avatar: Bitmap?,
    all: Boolean = false,
    /** Unread blog posts ([MainTab.BLOGS]'s badge). */
    blogUnread: Int = 0,
) {
    val items = DockItems.remember()
    val (icon, label) = dockIcon(tab, profileIsSettings(floating, items))
    // Telegram: a long press on the floating bar's Profile opens the account switcher
    val switcher = if (floating && tab == MainTab.PROFILE) LocalAccountSwitcher.current else null
    // any other item's: Telegram's "Hide tab" menu, here with the bar's editor; Chats and Profile cannot go, so the editor at once
    val editor = LocalDockEditor.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val onLongClick: ((Rect) -> Unit)? =
        switcher ?: editor?.let { open -> { _: Rect -> if (tab in DockItems.FIXED) open() else menu = true } }
    DockItem(
        icon,
        stringResource(label),
        selected = tab == selected,
        onClick = { onTab(tab) },
        avatar = if (tab == MainTab.PROFILE) avatar else null,
        all = all && tab == MainTab.PROFILE,
        capsule = floating,
        onLongClick = onLongClick,
        longClickLabel = stringResource(if (switcher != null) R.string.tatrak_switch_account else R.string.tatrak_dock_customize),
        slide = if (switcher != null) LocalSwitcherSlide.current else null,
        badge = when (tab) {
            MainTab.BLOGS -> blogUnread
            MainTab.ACTIVITY -> LocalActivityCount.current
            else -> 0
        },
    ) {
        if (editor != null) DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            MenuItem(R.string.tatrak_dock_remove, R.drawable.ic_close_24dp) {
                menu = false
                DockItems.set(context, items - tab)
            }
            MenuItem(R.string.tatrak_dock_customize, R.drawable.ic_edit_24dp) {
                menu = false
                editor()
            }
        }
    }
}

/**
 * Passes the finger that opens the switcher on to its menu ([SwitcherSlide]); [origin]: the item's place in the root. It only
 * watches, in the Initial pass: the long press under it consumes the rest of the gesture, so nothing else reacts to the slide.
 */
private fun Modifier.slideToMenu(slide: SwitcherSlide, origin: () -> Offset): Modifier =
    pointerInput(slide) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // the switcher's own copy of the item: taps as before
            if (slide.open) return@awaitEachGesture
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                // consumed this early: a cancelled touch (Compose's synthetic up), or a swipe took the finger
                if (change == null || change.isConsumed) {
                    slide.move(null)
                    break
                }
                if (change.pressed) slide.move(origin() + change.position)
                else {
                    slide.release()
                    break
                }
            }
        }
    }

/** Pending invitations and contact requests ([MainTab.ACTIVITY]'s badge), the number of the chat list's "Activity · N". */
internal val LocalActivityCount = compositionLocalOf { 0 }

/** Opens the account switcher over the dock's Profile item, given the item's bounds in the root; null: no switcher. */
internal val LocalAccountSwitcher = staticCompositionLocalOf<((Rect) -> Unit)?> { null }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.DockItem(
    icon: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    avatar: Bitmap? = null,
    all: Boolean = false,
    capsule: Boolean = false,
    onLongClick: ((Rect) -> Unit)? = null,
    longClickLabel: String? = null,
    slide: SwitcherSlide? = null,
    badge: Int = 0,
    /** Shown over the item: its long press menu. */
    menu: @Composable () -> Unit = {},
) {
    val labels = DockLabels.remember()
    // read only in the long press, so moving recomposes nothing
    var bounds by remember { mutableStateOf(Rect.Zero) }
    // link: the accent fitted to read on the bar (gen_accents.py); primary is only 3:1 there for light accents
    val link = TatrakTheme.chatColors.link
    // Telegram's GlassTabView: 320 ms, decelerating
    val fade = tween<Color>(TAB_SWITCH_MS, easing = EaseOutQuad)
    val color by animateColorAsState(if (selected) link else TatrakTheme.chatColors.onTopBarMuted, fade, "tab")
    // [capsule] (floating bar): Telegram 13's selection, a capsule over the whole tab, icon and label; Slate: round the icon
    val mark by animateColorAsState(link.copy(alpha = if (selected) 0.14f else 0f), fade, "tab mark")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier.weight(1f)
                .then(if (capsule) Modifier.clip(barShape()).background(mark) else Modifier.clip(RoundedCornerShape(16.dp)))
                .then(if (onLongClick != null) Modifier.onGloballyPositioned { bounds = it.boundsInRoot() } else Modifier)
                .then(if (slide != null) Modifier.slideToMenu(slide) { bounds.topLeft } else Modifier)
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClick,
                    onLongClickLabel = if (onLongClick != null) longClickLabel else null,
                    onLongClick = onLongClick?.let { { it(bounds) } },
                )
                .semantics {
                    this.selected = selected
                    if (!labels) contentDescription = label
                }
                .padding(vertical = 4.dp),
    ) {
        // [capsule]: Telegram 13's 48 dp tab in its 56 dp bar (MAIN_TABS_HEIGHT), the 12 sp label from 28 dp down
        Box {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.height(if (capsule) 24.dp else 30.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(if (capsule) Color.Transparent else mark)
                        // the floating bar's selection is the whole tab: no room taken from five narrow tabs
                        .padding(horizontal = if (capsule) 0.dp else 18.dp),
            ) {
                if (all) AllAccountsIcon(24.dp)
                else if (avatar != null) ChatAvatar(avatar, online = false, size = 24.dp) else Icon(painterResource(icon), null, tint = color, modifier = Modifier.size(if (capsule) 24.dp else 22.dp))
            }
            // centred on the icon's top end in both bars (the icon is centred in its mark)
            if (badge > 0) UnreadBadge(badge, TatrakTheme.chatColors.unreadBadge, Modifier.align(Alignment.TopCenter).offset(x = 12.dp, y = (-4).dp))
        }
        // a label too long for a narrow tab shrinks down to 9 sp before it is cut
        val size = if (capsule) 12.sp else 11.sp
        if (labels) {
            Text(
                label,
                color = color,
                fontSize = size,
                lineHeight = if (capsule) 16.sp else TextUnit.Unspecified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = size, stepSize = 0.5.sp),
                // Telegram's GlassTabView: 8 dp each side, so the capsule's round ends do not cut a long label
                modifier = if (capsule) Modifier.padding(horizontal = 8.dp) else Modifier,
            )
        }
        menu()
    }
}
