package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.ui.common.CheckMark
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.key
import android.graphics.Bitmap
import am.cyberhayq.chat.ui.media.PagerTabs
import am.cyberhayq.chat.ui.media.MediaTab
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.media.MediaList
import am.cyberhayq.chat.ui.common.EmptyText
import am.cyberhayq.chat.update.UpdateNotice
import am.cyberhayq.chat.update.rememberPendingRelease
import am.cyberhayq.chat.ui.chat.NoVoiceBar
import am.cyberhayq.chat.ui.chat.NoVoiceBarActions
import am.cyberhayq.chat.ui.chat.VoiceBar
import am.cyberhayq.chat.ui.chat.VoiceBarActions
import am.cyberhayq.chat.ui.chat.VoiceBarState
import am.cyberhayq.chat.ui.common.BAR_FADE_MS
import am.cyberhayq.chat.ui.common.inertWhile
import am.cyberhayq.chat.ui.common.BarFade
import am.cyberhayq.chat.ui.common.SizedBarFade
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import am.cyberhayq.chat.ui.common.sideInsets
import am.cyberhayq.chat.ui.common.SectionTitle
import am.cyberhayq.chat.ui.common.deleteChatText
import am.cyberhayq.chat.ui.common.deleteChatTitle
import am.cyberhayq.chat.ui.search.SearchResultRow
import am.cyberhayq.chat.ui.search.SearchState
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.theme.barShape
import androidx.compose.ui.graphics.Shape
import am.cyberhayq.chat.ui.theme.LocalTatrakStyle
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.LocalBarBlur
import am.cyberhayq.chat.ui.common.BarSearchField
import am.cyberhayq.chat.ui.common.ChangeFade
import am.cyberhayq.chat.ui.common.ChangeVisibility
import am.cyberhayq.chat.ui.common.TopBarSearch
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import am.cyberhayq.chat.ui.theme.clipUnderTopBar
import am.cyberhayq.chat.ui.theme.rememberPreference
import am.cyberhayq.chat.ui.theme.backdropSource
import am.cyberhayq.chat.ui.theme.fadeUnderBars
import am.cyberhayq.chat.ui.theme.rememberBarBackdrop
import androidx.compose.animation.AnimatedVisibility
import am.cyberhayq.chat.ui.theme.StatusBarIcons
import am.cyberhayq.chat.ui.theme.contentOn
import am.cyberhayq.chat.ui.theme.fabFill
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.integerArrayResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.preference.PreferenceManager
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.FtsUtils
import eu.siacs.conversations.utils.TimeFrameUtils
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

interface ChatListActions {
    fun openChat(uuid: String)

    fun newChat()

    fun openContacts()

    fun manageAccounts()

    fun openAccount(uuid: String) = manageAccounts()

    fun scanQrCode()

    /** The classic QR menu's "Invite to server" (shown when [ChatListScreen]'s canInvite is set). */
    fun inviteToServer() {}

    fun openSettings()

    /** Drawer button: light <-> dark (a fixed choice, not "automatic"). */
    fun toggleNightMode() {}

    /** The call list ([eu.siacs.conversations.ui.CallsActivity]). */
    fun openCalls() {}

    /** Media of all chats ([eu.siacs.conversations.ui.MediaBrowserActivity] without a chat). */
    fun openMedia() {}

    fun openBlogs() {}

    /** The self-chat of the filtered account, created if needed (issue #6). */
    fun openSavedMessages() {}

    fun setArchived(uuids: List<String>, archived: Boolean)

    fun setPinned(uuids: List<String>, pinned: Boolean)

    /** [till] null unmutes, [Instant.MAX] mutes until further notice. */
    fun setMuted(uuids: List<String>, till: Instant?)

    fun markRead(uuids: List<String>)

    /** Conversations' "end conversation": closes the chat and leaves group chats. */
    fun delete(uuids: List<String>)

    /** The scheduled messages of these chats, for the delete dialog's "Also delete N scheduled messages". */
    fun scheduledCount(uuids: List<String>): Int = 0

    /** That checkbox ticked: their scheduled messages go too, after [delete]. */
    fun deleteScheduled(uuids: List<String>) {}

    /**
     * Full-text search over the messages of all chats (debounced by the screen); blank stops it.
     * Results come back through the `messages` parameter of [ChatListScreen].
     */
    fun searchMessages(text: String) {}

    /** A found message: opens its chat scrolled to it. */
    fun openMessage(key: String) {}

    /** Loads the files of the search's Media, Files and Audio tabs; the result comes as the screen's `media`. */
    fun loadSearchMedia() {}

    fun openSearchMedia(key: String) {}

    suspend fun searchMediaThumbnail(key: String, sizePx: Int): Bitmap? = null

    fun cachedSearchMediaThumbnail(key: String, sizePx: Int): Bitmap? = null

    /** Long press on a chat's avatar: Telegram's preview, which leaves the chat unread. */
    fun previewChat(uuid: String) {}

    /** Stores the folder tabs as the screen changed them ([ChatFolders.write]). */
    fun saveFolders(change: (FolderSetup) -> FolderSetup) {}

    /** The folder screens: [folder] opens its editor, [chats] a new folder with them picked, neither the folder list. */
    fun editFolders(folder: String? = null, chats: List<String> = emptyList()) {}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    state: ChatListState,
    actions: ChatListActions,
    initialSelection: List<String> = emptyList(),
    initialArchiveOpen: Boolean = false,
    messages: SearchState = SearchState(),
    initialQuery: String? = null,
    /** An enabled account's server can create invites (AccountPickerDialog.EasyInvite). */
    canInvite: Boolean = false,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    /** A dock's tab other than Chats ([MainTabs]); Chats itself scrolls the list to the top. */
    onTab: (MainTab) -> Unit = {},
    /** The avatar's long press previews the chat; without it (two panes) it selects the row like the rest of it. */
    canPreview: Boolean = true,
    /** The voice mini bar under the top bar (the default shows none). */
    voiceBar: StateFlow<VoiceBarState?> = NoVoiceBar,
    voiceBarActions: VoiceBarActions = NoVoiceBarActions,
    /** The folder tabs (issue #14); the stored ones by default. */
    folders: FolderSetup = ChatFolders.remember(),
    onOpenActivity: (() -> Unit)? = null,
    /** The files for the search's Media, Files and Audio tabs. */
    media: MediaState = MediaState(),
    /** Unread blog posts, on the dock's and the drawer's Blogs. */
    blogUnread: Int = 0,
    /** Whether the archive is shown; the Profile page opens it too. */
    archiveOpen: MutableState<Boolean> = rememberSaveable { mutableStateOf(initialArchiveOpen) },
    /** The user left the archive: Back, its arrow or the swipe. */
    onArchiveClosed: () -> Unit = {},
) {
    // with a bottom bar the menu's entries are on its Profile page ([menuSections])
    val hasMenu = !hasMainTabs()
    val drawer = rememberDrawerController()
    val connections = remember(state.connections, state.selectedAccount) {
        state.connections.filter { state.selectedAccount == null || it.uuid == state.selectedAccount }
    }
    // Telegram's findScrollingChild: a drag that starts on the tab row scrolls the row back before it may open the menu
    val tabScroll = rememberScrollState()
    val onTabs = remember { booleanArrayOf(false) }
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(initialQuery != null) }
    var query by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var searchRun by rememberSaveable { mutableStateOf(0) }
    // the query and the results stay while the closed search fades out
    val openSearch = {
        query = ""
        searchRun++
        searching = true
    }
    val focusManager = LocalFocusManager.current
    val closeSearch = {
        searching = false
        focusManager.clearFocus()
    }
    var showArchive by archiveOpen
    val closeArchive = {
        showArchive = false
        onArchiveClosed()
    }
    var selection by rememberSaveable { mutableStateOf(initialSelection) }
    var muteDialog by remember { mutableStateOf<List<String>?>(null) }
    var deleteDialog by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var folderDelete by rememberSaveable { mutableStateOf<String?>(null) }
    // the tab is kept by id, never by position: tabs come and go and move (Telegram's index bugs)
    val folderTabs = folders.tabs
    val tabIds = remember(folderTabs) { folderTabs.map { it.id } }
    var selectedTab by rememberSaveable { mutableStateOf(ChatFolder.ALL) }
    // the tabs the pager's pages stand for; behind tabIds until the pager has moved to the shown tab
    var pagerTabs by remember { mutableStateOf(tabIds) }
    // a deleted or hidden tab hands over to the one before it in this very frame
    val shownTab = FolderSetup.selectAfter(pagerTabs, tabIds, selectedTab)
    val shownIndex = tabIds.indexOf(shownTab).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = shownIndex) { tabIds.size }
    val currentTabIds by rememberUpdatedState(tabIds)
    // the pager's key and pages read the tabs from here: the Scaffold content is a subcomposition,
    // so its own captured list lags the page count by a frame (Index 1 out of bounds on a new folder)
    val currentTabs by rememberUpdatedState(folderTabs)
    LaunchedEffect(tabIds) {
        selectedTab = shownTab
        try {
            if (pagerState.currentPage != shownIndex) pagerState.scrollToPage(shownIndex)
        } finally {
            // also when a finger holding the pager refuses the jump: the page it lets go on is then the tab
            if (tabIds == currentTabIds) pagerTabs = tabIds
        }
    }
    // the page the pager comes to rest on is the tab (a swipe, a fling, a tap's animation), but only
    // once its pages match the tabs: a page moved by the tabs changing is not a choice
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to pagerTabs }.collect { (page, tabs) ->
            if (tabs == currentTabIds) tabs.getOrNull(page)?.let { selectedTab = it }
        }
    }
    val chatColors = TatrakTheme.chatColors
    val context = LocalContext.current
    val slate = LocalTatrakStyle.current == TatrakStyle.SLATE_SEA
    // floating bars replace the Telegram and Slate bars (Slate's dock included) when on, in any style
    val floating = LocalFloatingBars.current
    // Glass with floating bars off: the classic bars, glass, over the list running under them
    val glass = LocalGlassBars.current
    val fab = NewChatFab.remember()
    val searchOnTop = SearchOnTop.remember()
    var scrollToTop by remember { mutableIntStateOf(0) }

    StatusBarIcons(dark = chatColors.topBar.luminance() > 0.5f)

    val all = remember(state.chats, state.archived) { state.chats + state.archived }
    val byUuid = remember(all) { all.associateBy { it.uuid } }
    // chats can disappear while selected (archived elsewhere, deleted); drop them silently
    val selected = remember(selection, byUuid) { selection.filter { it in byUuid } }
    val selectionMode = selected.isNotEmpty()

    fun clearSelection() {
        selection = emptyList()
    }

    fun toggle(uuid: String) {
        selection = if (uuid in selection) selection - uuid else selection + uuid
    }

    fun archive(uuids: List<String>, archived: Boolean) {
        actions.setArchived(uuids, archived)
        clearSelection()
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (archived) {
                showArchiveUndo(context, snackbar, actions, uuids, showHint = true)
            } else {
                snackbar.showSnackbar(context.getString(R.string.tatrak_unarchived))
            }
        }
    }

    // derived: reading the drag progress here would recompose the whole screen on every frame
    val drawerOpen by remember(drawer) { derivedStateOf { drawer.isOpen } }
    BackHandler(enabled = drawerOpen) { drawer.close() }
    BackHandler(enabled = selectionMode) { clearSelection() }
    BackHandler(enabled = searching && !selectionMode) { closeSearch() }
    BackHandler(enabled = showArchive && !searching && !selectionMode) { closeArchive() }

    // messages are searched once typing pauses, like Telegram; closing the search stops it
    LaunchedEffect(searching, query) {
        val text = if (searching) query.trim() else ""
        if (text.isNotEmpty()) delay(SEARCH_DEBOUNCE_MS)
        actions.searchMessages(text)
    }

    val lastResults = remember { arrayOf(messages to media) }
    if (searching) lastResults[0] = messages to media
    val (shownMessages, shownMedia) = lastResults[0]
    LaunchedEffect(searching) {
        if (searching) return@LaunchedEffect
        delay(BAR_FADE_MS + 100L)
        lastResults[0] = SearchState() to MediaState()
        query = ""
    }

    // Telegram's SearchViewPager: the chats and messages, then the files by type; a search opens on the first page
    val searchPager = key(searchRun) { rememberPagerState { 1 + MediaTab.entries.size } }
    val onFiles = searching && state.loaded && searchPager.currentPage > 0
    // on resume too: files may have come or gone meanwhile (the list stays started under the translucent viewer)
    LifecycleResumeEffect(onFiles, state.selectedAccount) {
        if (onFiles) actions.loadSearchMedia()
        onPauseOrDispose {}
    }
    // the selection bar acts on chats, which the file tabs do not show
    LaunchedEffect(onFiles) { if (onFiles) clearSelection() }

    // created once: new lambdas on every snapshot would make every visible row recompose
    val currentSelectionMode by rememberUpdatedState(selectionMode)
    val currentActions by rememberUpdatedState(actions)
    val swipe = ChatSwipe.remember()
    val onSwipe by rememberUpdatedState<(ChatListItem) -> Unit> { chat ->
        val uuid = listOf(chat.uuid)
        when (swipe) {
            ChatSwipe.FOLDERS -> Unit
            ChatSwipe.ARCHIVE -> archive(uuid, !chat.isArchived)
            ChatSwipe.PIN -> actions.setPinned(uuid, !chat.isPinned)
            ChatSwipe.READ -> if (chat.unreadCount > 0) actions.markRead(uuid)
            ChatSwipe.MUTE -> if (chat.isMuted) actions.setMuted(uuid, null) else muteDialog = uuid
            ChatSwipe.DELETE -> deleteDialog = uuid
        }
    }
    val rowCallbacks = remember(canPreview) {
        RowCallbacks(
            onClick = { uuid -> if (currentSelectionMode) toggle(uuid) else currentActions.openChat(uuid) },
            onLongClick = { uuid -> toggle(uuid) },
            onAvatarLongClick = if (canPreview) { uuid -> currentActions.previewChat(uuid) } else null,
            onSwipe = { onSwipe(it) },
        )
    }
    val openArchive = remember { { showArchive = true } }
    val archiveHidden = rememberArchiveHidden()
    val currentArchiveHidden by rememberUpdatedState(archiveHidden)
    val toggleArchiveHidden = remember { { setArchiveHidden(context, !currentArchiveHidden) } }

    // Telegram's DialogsActivity.canParentTabsSlide: on to the next main tab from the last folder only; back is the menu's and the folders'
    // with an action on the chats' swipe it is theirs
    SwipeGate { forward ->
        forward && swipe == ChatSwipe.FOLDERS && state.loaded && !searching && !showArchive && !selectionMode && !drawer.isOpen &&
            !pagerState.canScrollForward && !(onTabs[0] && tabScroll.canScrollForward)
    }
    // left-to-right on the All tab opens the menu, if there is one; other tabs keep it for the pager (previous tab)
    DrawerHost(
        controller = drawer,
        canOpenByDrag = {
            hasMenu && state.loaded && !searching && !showArchive && !selectionMode && pagerState.currentPage == 0 &&
                !(onTabs[0] && tabScroll.canScrollBackward)
        },
        drawerContent = {
            ChatListDrawer(
                state.account,
                actions,
                onArchive = if (state.archived.isEmpty()) null else openArchive,
                canInvite = canInvite,
                onOpenActivity = onOpenActivity,
                blogUnread = blogUnread,
            ) { drawer.close() }
        },
    ) {
        // the folders leave the composition for the search and the archive; their pages come back scrolled as they were
        val folderPages = rememberSaveableStateHolder()
        // into the archive and back: the whole screen moves
        AnimatedContent(
            targetState = showArchive,
            transitionSpec = { archiveTransition(targetState) },
            label = "archive",
        ) { inArchive ->
            val dock = dockVisible(searching, inArchive, selectionMode)
            // one per screen of the archive transition: both lists are drawn while it runs
            val backdrop = rememberBarBackdrop()
            val lastSelected = remember { arrayOf(emptyList<ChatListItem>()) }
            if (selectionMode) lastSelected[0] = selected.mapNotNull(byUuid::get)
            val shownSelected = lastSelected[0]
            val bars = @Composable {
                BarFade(if (selectionMode) ListBar.SELECTION else if (searching) ListBar.SEARCH else ListBar.LIST) { bar -> when {
                    bar == ListBar.SELECTION ->
                        SelectionTopBar(
                            selected = shownSelected,
                            onClose = ::clearSelection,
                            onPin = { pinned ->
                                actions.setPinned(selected, pinned)
                                clearSelection()
                            },
                            onMute = { muted ->
                                if (muted) {
                                    muteDialog = selected
                                } else {
                                    actions.setMuted(selected, null)
                                    clearSelection()
                                }
                            },
                            onArchive = { archived -> archive(selected, archived) },
                            onMarkRead = {
                                actions.markRead(selected)
                                clearSelection()
                            },
                            onDelete = { deleteDialog = selected },
                            folders = folders.folders,
                            onToggleFolder = { id -> actions.saveFolders { it.toggled(id, selected) } },
                            onCreateFolder = {
                                actions.editFolders(chats = selected)
                                clearSelection()
                            },
                        )
                    bar == ListBar.SEARCH ->
                        // one opened while the last still fades out takes the keyboard too
                        key(searchRun) { SearchTopBar(
                            query = query,
                            onQueryChange = { query = it },
                            onClose = closeSearch,
                        ) }
                    inArchive ->
                        PlainTopBar(
                            title = stringResource(R.string.tatrak_archive),
                            navigationIcon = R.drawable.ic_arrow_back_24dp,
                            navigationLabel = stringResource(R.string.tatrak_close_search),
                            onNavigation = { closeArchive() },
                            onSearch = openSearch,
                        )
                    else ->
                        PlainTopBar(
                            title =
                                stringResource(
                                    if (state.connecting) R.string.tatrak_connecting else R.string.app_name
                                ),
                            navigationIcon = R.drawable.tatrak_ic_menu_24dp,
                            navigationLabel = stringResource(R.string.tatrak_open_menu),
                            onNavigation = if (hasMenu) ({ drawer.open() }) else null,
                            onSearch = openSearch,
                            // floating (also over Slate): the search button sits in the bottom bar, unless "Search at the top"
                            showSearch = !floating || searchOnTop,
                        )
                } }
            }
            // "All" alone is no choice: no tab bar until there is a second tab, and no empty floating pill
            val oneTab = folderTabs.size < 2
            // always called: behind the condition it made Compose build the whole screen anew when a search opened, without a fade
            val release = rememberPendingRelease()
            val tabs: (@Composable () -> Unit)? =
                if (!searching && (inArchive || (oneTab && release == null))) null
                else {
                    { SizedBarFade(searching) { inSearch -> if (inSearch) {
                        PagerTabs(
                            listOf(R.string.tatrak_search_section_chats) + MediaTab.entries.map { it.label },
                            searchPager,
                            chatColors.topBar.copy(alpha = if (floating || glass) 0f else 1f),
                            chatColors.onTopBarMuted,
                        ) {}
                    } else if (!inArchive) {
                        Column {
                            if (!oneTab) FolderTabs(
                                tabs = folderTabs,
                                chats = state.chats,
                                archived = state.archived,
                                selectedIndex = shownIndex,
                                pagerState = pagerState,
                                onSelect = { index ->
                                    selectedTab = tabIds[index]
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                },
                                onEdit = { actions.editFolders(folder = it.id) },
                                onHide = { folder -> actions.saveFolders { it.hide(folder.id) } },
                                onDelete = { folderDelete = it.id },
                                onSettings = { actions.editFolders() },
                                // floating: clear of the tab pill's round ends
                                edgePadding = if (floating) 16.dp else 8.dp,
                                floating = floating,
                                scrollState = tabScroll,
                                touched = onTabs,
                            )
                            UpdateNotice()
                        }
                    } } }
                }
            val activityLink: @Composable () -> Unit = {
                val pending = state.activity.size.takeIf { onOpenActivity != null && it > 0 && !searching && !inArchive && !selectionMode }
                ChangeVisibility(pending) { count ->
                    TextButton({ onOpenActivity?.invoke() }, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).sideInsets()) {
                        Text(stringResource(R.string.tatrak_activity_pending, count))
                    }
                }
            }
            Scaffold(
                contentWindowInsets = WindowInsets(0),
                // Slate and Sea and floating bars: the bottom bar carries the navigation bar inset, and the snackbar sits above it
                snackbarHost = {
                    SnackbarHost(
                        snackbar,
                        if ((slate || floating) && dock) Modifier else Modifier.navigationBarsPadding(),
                    )
                },
                bottomBar = {
                    val tab: (MainTab) -> Unit = { if (it == MainTab.CHATS) scrollToTop++ else onTab(it) }
                    if (floating) {
                        FloatingBottomBar(dock, MainTab.CHATS, state.account, tab, backdrop, blogUnread)
                    } else if (slate) {
                        ChatListBottomBar(
                            visible = dock,
                            selected = MainTab.CHATS,
                            onTab = tab,
                            blogUnread = blogUnread,
                        )
                    }
                },
                topBar = {
                    if (floating) {
                        Column {
                            FloatingTopBar(backdrop, tabs, bars)
                            // over the list here; the fixed bar below brings its own background
                            AccountConnections(connections, actions::openAccount, Modifier.background(MaterialTheme.colorScheme.surface).sideInsets())
                            activityLink()
                            // kept in search, selection and the archive, as Telegram's player bar
                            VoiceBar(voiceBar, voiceBarActions, backdrop)
                        }
                    } else {
                        ClassicBars(backdrop) {
                            bars()
                            AccountConnections(connections, actions::openAccount)
                            activityLink()
                            tabs?.invoke()
                            VoiceBar(voiceBar, voiceBarActions)
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                },
                floatingActionButton = {
                    if (floating && (fab || !searchOnTop)) {
                        // above the bottom bar, following it in and out
                        AnimatedVisibility(dock, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
                            // clear of a side navigation bar or cutout, as the bottom pill is; Telegram 13's 48 dp buttons, 20 dp from the side
                            Column(
                                Modifier.inertWhile(!dock).windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.End)).padding(end = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                if (fab) NewChatButton(actions::newChat, Modifier.size(48.dp), barShape())
                                if (!searchOnTop) FloatingSearchButton(openSearch, backdrop)
                            }
                        }
                    } else if (fab) {
                        // Slate and Sea: over the list, above the dock (which carries the navigation bar inset)
                        AnimatedVisibility(dock, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
                            NewChatButton(actions::newChat, Modifier.inertWhile(!dock).then(if (slate) Modifier.sideInsets().size(48.dp) else Modifier.navigationBarsPadding()))
                        }
                    }
                },
            ) { padding ->
                // floating: the content runs under the bars, which the lists pad for (FAB included) and fade into; glass: under
                // the top bar, which shows it through, with the classic list's end
                val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                // a bottom bar coming back is measured after the list is composed: with less room at its end the list would lose its scroll
                val barRoom = remember(nav) { arrayOf(0.dp) }
                barRoom[0] = maxOf(barRoom[0], padding.calculateBottomPadding())
                val pad =
                    if (glass) PaddingValues(top = padding.calculateTopPadding(), bottom = nav + ClassicListEnd)
                    else if (!floating) null
                    else PaddingValues(
                        top = padding.calculateTopPadding(),
                        bottom = maxOf(if (dock) barRoom[0] else padding.calculateBottomPadding(), nav) + if (dock) FabClearance * ((if (fab) 1 else 0) + (if (searchOnTop) 0 else 1)) else 0.dp,
                    )
                val listModifier = if (pad != null) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(padding)
                // the list fading out behind the search keeps its room: with less at its end it would lose its scroll
                val listRoom = remember { arrayOf(pad to listModifier) }
                if (!searching) listRoom[0] = pad to listModifier
                val (listPad, listPlace) = listRoom[0]
                Box(
                    // with blur the bars draw the content under them themselves (unfaded: the source is inside the fade)
                    (if (floating) Modifier.fillMaxSize().fadeUnderBars(padding).backdropSource(backdrop)
                    else if (glass) Modifier.fillMaxSize().clipUnderTopBar(padding.calculateTopPadding()).backdropSource(backdrop)
                    else Modifier).sideInsets()
                ) {
                    BarFade(searching, Modifier.fillMaxSize()) { inSearch -> when {
                        !state.loaded -> Box(listModifier)
                        inSearch -> {
                            val found =
                                remember(all, query) {
                                    if (query.isBlank()) all else all.filter { it.title.contains(query.trim(), true) }
                                }
                            // no new chat button over the results: their usual end
                            val resultsPad = if (glass) PaddingValues(top = padding.calculateTopPadding(), bottom = nav + SearchResultsEnd) else pad
                            HorizontalPager(searchPager, listModifier) { page ->
                                if (page > 0) {
                                    SearchFiles(MediaTab.entries[page - 1], shownMedia, query.trim(), actions, resultsPad ?: PaddingValues(bottom = nav + SearchResultsEnd))
                                } else if (query.isBlank()) {
                                    ChatList(found, null, rowCallbacks, selected, Modifier.fillMaxSize(), EmptyKind.NOTHING_FOUND, dock = if (slate) false else null, pad = pad)
                                } else {
                                    SearchResults(found, shownMessages, query, rowCallbacks, selected, actions::openMessage, Modifier.fillMaxSize(), resultsPad)
                                }
                            }
                        }
                        inArchive -> {
                            // Telegram's swipe back; unlike the menu it does not follow the finger
                            val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
                            val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
                            ChatList(
                                state.archived,
                                null,
                                rowCallbacks,
                                selected,
                                listPlace.claimHorizontalDrag(
                                    canClaim = { dx -> dx * sign > 0f && !selectionMode },
                                    onEnd = { velocity, dx ->
                                        if (drawerOpensOnRelease(dx * sign / widthPx, velocity * sign, false)) closeArchive()
                                    },
                                ),
                                EmptyKind.ARCHIVE,
                                dock = if (slate) false else null,
                                pad = listPad,
                                swipe = swipe,
                            )
                        }
                        else -> folderPages.SaveableStateProvider("folders") {
                            HorizontalPager(
                                state = pagerState,
                                // only the page on screen is composed; the neighbour doubled every list update
                                beyondViewportPageCount = 0,
                                key = { currentTabs[it].id },
                                modifier = listPlace,
                                userScrollEnabled = swipe == ChatSwipe.FOLDERS,
                            ) { page ->
                                val folder = currentTabs[page]
                                val chats = remember(state.chats, state.archived, folder) { folder.chatsIn(state.chats, state.archived) }
                                val archive =
                                    state.archived.takeIf { folder.id == ChatFolder.ALL && it.isNotEmpty() }
                                ChatList(
                                    chats = chats,
                                    archive = archive?.let { ArchiveEntry(it, archiveHidden, openArchive, toggleArchiveHidden) },
                                    callbacks = rowCallbacks,
                                    selected = selected,
                                    modifier = Modifier.fillMaxSize(),
                                    empty = EmptyKind.NO_CHATS,
                                    scrollToTop = scrollToTop,
                                    dock = if (slate) dockVisible(false, inArchive, selectionMode) else null,
                                    pad = listPad,
                                    swipe = swipe,
                                    onAddChats = if (folder.builtIn) null else ({ actions.editFolders(folder = folder.id) }),
                                )
                            }
                        }
                    } }
                }
            }
        }
    }

    muteDialog?.let { uuids ->
        MuteDialog(
            onPick = { till ->
                actions.setMuted(uuids, till)
                muteDialog = null
                clearSelection()
            },
            onDismiss = { muteDialog = null },
        )
    }
    folders.folders.firstOrNull { it.id == folderDelete }?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderDelete = null },
            title = { Text(stringResource(R.string.tatrak_folder_delete_title, folder.name)) },
            text = { Text(stringResource(R.string.tatrak_folder_delete_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.saveFolders { it.deleted(folder.id) }
                        folderDelete = null
                    }
                ) {
                    Text(stringResource(R.string.tatrak_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { folderDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    // restored before the list has loaded: shown once its chats are known
    deleteDialog?.takeIf { uuids -> uuids.any { it in byUuid } }?.let { uuids ->
        val one = uuids.singleOrNull()?.let(byUuid::get)
        val scheduled = remember(uuids) { actions.scheduledCount(uuids) }
        var alsoScheduled by rememberSaveable(uuids) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { deleteDialog = null },
            title = {
                Text(
                    if (one != null) {
                        deleteChatTitle(context, one.title, one.isGroup)
                    } else {
                        stringResource(R.string.tatrak_delete_chats_title, uuids.size)
                    }
                )
            },
            text = {
                Column {
                    Text(
                        if (one != null) {
                            deleteChatText(context, one.title, one.isGroup)
                        } else {
                            stringResource(R.string.tatrak_delete_chats_explained)
                        }
                    )
                    if (scheduled > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier.fillMaxWidth().padding(top = 12.dp).toggleable(alsoScheduled, role = Role.Checkbox) { alsoScheduled = it },
                        ) {
                            CheckMark(alsoScheduled)
                            Spacer(Modifier.width(12.dp))
                            Text(pluralStringResource(R.plurals.tatrak_scheduled_also_delete, scheduled, scheduled))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.delete(uuids)
                        if (alsoScheduled && scheduled > 0) actions.deleteScheduled(uuids)
                        deleteDialog = null
                        clearSelection()
                    }
                ) {
                    Text(
                        stringResource(if (one?.isGroup == true) R.string.leave else R.string.tatrak_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialog = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Stable
private class RowCallbacks(
    val onClick: (String) -> Unit,
    val onLongClick: (String) -> Unit,
    val onAvatarLongClick: ((String) -> Unit)?,
    val onSwipe: (ChatListItem) -> Unit,
)

// a data class with the remembered opener, so an unchanged archive lets ChatList skip
private data class ArchiveEntry(
    val chats: List<ChatListItem>,
    val hidden: Boolean,
    val open: () -> Unit,
    val toggleHidden: () -> Unit,
)

private enum class EmptyKind {
    NO_CHATS,
    ARCHIVE,
    NOTHING_FOUND,
}

@Composable
private fun ChatList(
    chats: List<ChatListItem>,
    archive: ArchiveEntry?,
    callbacks: RowCallbacks,
    selected: List<String>,
    modifier: Modifier,
    empty: EmptyKind,
    scrollToTop: Int = 0,
    /** Slate and Sea: whether the dock is shown (the Scaffold already reserves its height, the list pads for the new chat button); null = the Telegram padding. */
    dock: Boolean? = null,
    /** Floating bars: the list runs under them and pads for them; replaces [dock]. */
    pad: PaddingValues? = null,
    /** What a swipe on a chat does; [ChatSwipe.FOLDERS] leaves it to the pager. */
    swipe: ChatSwipe = ChatSwipe.FOLDERS,
    /** An own folder: its empty state is [EmptyFolder] with this button. */
    onAddChats: (() -> Unit)? = null,
) {
    val nothing = chats.isEmpty() && archive == null
    // the last rows stay drawn while the empty screen fades in over them
    val last = remember { arrayOf(chats to archive) }
    if (!nothing) last[0] = chats to archive
    val (shownChats, shownArchive) = last[0]
    BarFade(nothing, Modifier.fillMaxSize()) { none ->
        val padded = if (pad == null) modifier else modifier.padding(pad)
        if (!none) FilledChatList(shownChats, shownArchive, callbacks, selected, modifier, scrollToTop, dock, pad, swipe)
        else if (onAddChats != null) EmptyFolder(onAddChats, padded)
        else EmptyChatList(empty, padded)
    }
}

/** [ChatList] with chats in it; the parameters are its. */
@Composable
private fun FilledChatList(
    chats: List<ChatListItem>,
    archive: ArchiveEntry?,
    callbacks: RowCallbacks,
    selected: List<String>,
    modifier: Modifier,
    scrollToTop: Int,
    dock: Boolean?,
    pad: PaddingValues?,
    swipe: ChatSwipe,
) {
    val formatter = rememberChatTimeFormatter()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // hidden: the row is item 0 but the list starts scrolled past it, so a pull brings it into view by
    // plain scrolling, covered by the pull foreground until a release shows it (ArchiveReveal)
    // with no chat outside the archive the row stays in sight, or the screen would be blank
    val hiddenArchive = archive != null && archive.hidden && chats.isNotEmpty()
    val blurred = pad != null && LocalBarBlur.current != BarBlur.OFF
    val rowPx = with(LocalDensity.current) { RowHeight.roundToPx() }
    val listState = rememberLazyListState(initialFirstVisibleItemScrollOffset = if (hiddenArchive) rowPx else 0)
    val reveal = remember(listState) { ArchiveReveal(listState) }
    val scope = rememberCoroutineScope()
    // Compose keeps the first visible chat in place, so a chat moving to the top would land above the
    // screen; at the top of the list it is shown instead, as in Telegram
    val firstChat = chats.firstOrNull()?.uuid
    val shownFirst = remember { arrayOfNulls<String>(1) }
    SideEffect {
        val top = if (hiddenArchive && !reveal.revealed) 1 else 0
        if (shownFirst[0] == null) {
            // back from the archive or the search: a row that was pulled into view is hidden again
            if (hiddenArchive && listState.firstVisibleItemIndex == 0) listState.requestScrollToItem(0, rowPx)
        } else if (shownFirst[0] != firstChat &&
            listState.firstVisibleItemIndex == top && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(top)
        }
        shownFirst[0] = firstChat
    }
    var seen by remember { mutableIntStateOf(scrollToTop) }
    LaunchedEffect(scrollToTop) {
        if (scrollToTop != seen) {
            seen = scrollToTop
            listState.animateScrollToItem(if (hiddenArchive) 1 else 0)
        }
    }
    LaunchedEffect(listState, hiddenArchive) {
        if (!hiddenArchive) return@LaunchedEffect
        // a revealed row is hidden again once it scrolls out of view (Telegram)
        launch { snapshotFlow { listState.firstVisibleItemIndex > 0 }.filter { it }.collect { reveal.revealed = false } }
        // an unrevealed row never stays in view at rest (a release is handled by ArchiveReveal.onPreFling);
        // a list that cannot scroll further would retry this animation forever
        snapshotFlow { listState.isScrollInProgress }.filter { !it }.collect {
            if (!reveal.revealed && listState.firstVisibleItemIndex == 0 && listState.canScrollForward) {
                listState.animateScrollToItem(1)
            }
        }
    }
    val archiveLabel = stringResource(R.string.tatrak_archive)
    val fab = NewChatFab.remember()
    val contentBottom = when (dock) { null -> bottom + ClassicListEnd; true -> if (fab) FabClearance else 0.dp; false -> bottom }
    val contentPadding = pad ?: PaddingValues(bottom = contentBottom)
    BoxWithConstraints(
        modifier
            .then(if (hiddenArchive) Modifier.archivePull(reveal) else Modifier)
            // TalkBack: the hidden row is not on screen, so the archive is also an action of the list
            .then(
                if (archive == null) Modifier
                else Modifier.semantics { customActions = listOf(CustomAccessibilityAction(archiveLabel) { archive.open(); true }) }
            )
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            if (archive != null) {
                item(key = "archive", contentType = "archive") {
                    // blur under bars: the hidden row waits under the top bar, which would show it blurred; it shows once pulled
                    val hide = if (hiddenArchive && blurred) Modifier.graphicsLayer { alpha = if (reveal.revealed || reveal.pullProgress > 0f) 1f else 0f } else Modifier
                    Box(listChange().then(hide)) {
                        ArchiveRow(
                            archive.chats,
                            archive.hidden,
                            archive.open,
                            {
                                archive.toggleHidden()
                                // pinned -> hidden: slide the row away, as Telegram does
                                if (!archive.hidden) scope.launch { listState.animateScrollToItem(1) }
                            },
                        )
                        // its circles are wider than the row: unclipped they show below a short list
                        if (hiddenArchive) ArchivePullForeground(reveal, Modifier.matchParentSize().clipToBounds())
                    }
                }
            }
            items(chats, key = { it.uuid }, contentType = { "chat" }) { chat ->
                SwipeableRow(chat, swipe, enabled = selected.isEmpty(), { callbacks.onSwipe(chat) }, listChange()) { row ->
                    ChatRow(
                        chat = chat,
                        time = formatter.format(chat.timestamp),
                        selected = chat.uuid in selected,
                        onClick = { callbacks.onClick(chat.uuid) },
                        onLongClick = { callbacks.onLongClick(chat.uuid) },
                        modifier = row,
                        // while selecting, the avatar is part of the row: its long press toggles, no preview action
                        onAvatarLongClick = if (selected.isEmpty()) callbacks.onAvatarLongClick?.let { preview -> { preview(chat.uuid) } } else null,
                    )
                }
            }
            // Telegram's end gap: a list shorter than the screen must still scroll the hidden row out of view
            if (hiddenArchive) {
                item(key = "gap", contentType = "gap") {
                    // in pixels: rows are measured in whole pixels, a dp sum comes up short at some densities
                    val gap = constraints.maxHeight - rowPx * chats.size -
                        with(LocalDensity.current) { (contentPadding.calculateTopPadding() + contentPadding.calculateBottomPadding()).roundToPx() }
                    Spacer(Modifier.height(with(LocalDensity.current) { gap.coerceAtLeast(0).toDp() }))
                }
            }
        }
    }
}

/**
 * Not a chat's side slide: the archive drops in from a little above and fades in as the list fades out
 * moving down, continuing the pull that opens it; going back reverses it (440 ms). A full-height drop
 * would bring the archive's empty lower part in first.
 */
private fun archiveTransition(entering: Boolean): ContentTransform {
    // the leaving screen is gone before the coming one shows and moves, so the two lists never overlap
    val gone = 90
    val dir = if (entering) 1 else -1
    val out = slideOutVertically(tween(350, easing = EaseOutQuint)) { it * dir / 8 } + fadeOut(tween(gone))
    val into = slideInVertically(tween(350, gone, EaseOutQuint)) { -it * dir / 8 } + fadeIn(tween(220, gone))
    return into togetherWith out
}

/**
 * Telegram's chat list search: matching chats on top, then the messages of all chats that contain
 * the text. Message results of an older text stay until the new ones arrive.
 */
@Composable
private fun SearchResults(
    chats: List<ChatListItem>,
    messages: SearchState,
    query: String,
    callbacks: RowCallbacks,
    selected: List<String>,
    onMessage: (String) -> Unit,
    modifier: Modifier,
    pad: PaddingValues? = null,
) {
    if (chats.isEmpty() && messages.results.isEmpty()) {
        // nothing matched the name; say so only once the message search has answered too
        if (messages.searched && messages.terms == FtsUtils.parse(query.trim())) {
            EmptyChatList(EmptyKind.NOTHING_FOUND, if (pad == null) modifier else modifier.padding(pad))
        } else {
            Box(modifier)
        }
        return
    }
    val formatter = rememberChatTimeFormatter()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(modifier = modifier, contentPadding = pad ?: PaddingValues(bottom = bottom + SearchResultsEnd)) {
        if (chats.isNotEmpty() && messages.results.isNotEmpty()) {
            item(key = "chats-title", contentType = "title") {
                Box(listChange()) { SectionTitle(stringResource(R.string.tatrak_search_section_chats)) }
            }
        }
        items(chats, key = { it.uuid }, contentType = { "chat" }) { chat ->
            ChatRow(
                chat = chat,
                time = formatter.format(chat.timestamp),
                selected = chat.uuid in selected,
                onClick = { callbacks.onClick(chat.uuid) },
                onLongClick = { callbacks.onLongClick(chat.uuid) },
                modifier = listChange(),
                onAvatarLongClick = if (selected.isEmpty()) callbacks.onAvatarLongClick?.let { preview -> { preview(chat.uuid) } } else null,
            )
        }
        if (messages.results.isNotEmpty()) {
            item(key = "messages-title", contentType = "title") {
                Box(listChange()) { SectionTitle(stringResource(R.string.tatrak_search_section_messages)) }
            }
            // keyed apart from the chats: a message uuid could equal a chat uuid only by accident
            items(messages.results, key = { "m:" + it.key }, contentType = { "message" }) { result ->
                SearchResultRow(result, messages.terms, formatter.format(result.timestamp), onMessage, null, listChange())
            }
        }
    }
}

/** The search's page of [tab]'s files: those with [query] in their name, or all of them without one, as in Telegram. */
@Composable
private fun SearchFiles(tab: MediaTab, media: MediaState, query: String, actions: ChatListActions, pad: PaddingValues) {
    val shown = remember(media.items, tab, query) { media.items.filter { it.tab == tab && it.name.contains(query, true) } }
    if (media.loaded && shown.isEmpty()) {
        EmptyText(stringResource(if (query.isEmpty()) R.string.tatrak_media_empty else R.string.tatrak_nothing_found), Modifier.fillMaxSize().padding(pad))
    } else {
        // a lazy list holds on to its first visible row: without the key the rows a shorter text brings back above it stay out of view
        key(query) { MediaList(tab, shown, actions::searchMediaThumbnail, actions::cachedSearchMediaThumbnail, actions::openSearchMedia, pad = pad) }
    }
}

private const val SEARCH_DEBOUNCE_MS = 300L

/** "New chat button" in Appearance: the chat list's compose button (Slate and Sea's beside the search), on by default. */
/** "Search at the top" in Appearance, with floating bars: the chat list's search in the top bar instead of the bottom bar's round button. */
object SearchOnTop {
    const val KEY = "tatrak_search_on_top"

    fun set(context: Context, on: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY, on).apply()

    @Composable fun remember(): Boolean = rememberPreference(KEY) { it.getBoolean(KEY, false) }
}

object NewChatFab {
    const val KEY = "tatrak_new_chat_fab"

    fun isOn(context: Context): Boolean = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, true)

    fun set(context: Context, on: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY, on).apply()

    @Composable fun remember(): Boolean = rememberPreference(KEY) { it.getBoolean(KEY, true) }
}

/** Floating bars, Slate and Sea: room under the last row for each round button above the bottom bar (48 dp and 16 dp spacing). */
private val FabClearance = 64.dp

/** The Telegram list's end padding over the navigation bar: clear of the new chat button. */
private val ClassicListEnd = 88.dp

/** The search results' end padding over the navigation bar. */
private val SearchResultsEnd = 16.dp

@Composable
internal fun NewChatButton(onClick: () -> Unit, modifier: Modifier, shape: Shape = CircleShape) {
    FloatingActionButton(
        onClick = onClick,
        shape = shape,
        containerColor = fabFill(MaterialTheme.colorScheme.primary),
        contentColor = Color.White,
        modifier = modifier,
    ) {
        Icon(
            painterResource(R.drawable.ic_edit_24dp),
            contentDescription = stringResource(R.string.tatrak_new_chat),
        )
    }
}

/** The folder tab row's indicator line, for tests. */
internal const val FOLDER_TAB_INDICATOR_TAG = "tatrak_folder_tab_indicator"

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTabs(
    tabs: List<ChatFolder>,
    chats: List<ChatListItem>,
    archived: List<ChatListItem>,
    selectedIndex: Int,
    pagerState: PagerState,
    onSelect: (Int) -> Unit,
    onEdit: (ChatFolder) -> Unit,
    onHide: (ChatFolder) -> Unit,
    onDelete: (ChatFolder) -> Unit,
    onSettings: () -> Unit,
    edgePadding: Dp,
    floating: Boolean,
    scrollState: ScrollState,
    /** [0] is true while a finger that went down on the row is held. */
    touched: BooleanArray,
) {
    val chatColors = TatrakTheme.chatColors
    val accent = MaterialTheme.colorScheme.primary
    var menuFor by remember { mutableStateOf<String?>(null) }
    val optionsLabel = stringResource(R.string.tatrak_folder_options)
    // the indicator and the active title follow the finger, like Telegram's tabs, not the settled page
    val position = { (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, (tabs.size - 1).toFloat()) }
    val activeIndex by remember(pagerState, tabs.size) { derivedStateOf { position().roundToInt() } }
    val unread = remember(chats, archived, tabs) { tabs.map { it.badgeCount(chats, archived) } }

    @Composable
    fun Label(index: Int, active: Boolean, modifier: Modifier = Modifier) =
        Row(
            verticalAlignment = Alignment.CenterVertically,
            // Telegram's 24 dp per tab (TAB_PADDING_WIDTH); floating: a pill near its 36 dp (FILTER_TABS_HEIGHT) with 14 sp
            // titles, the 22 dp badge setting the height and 3 dp clear of the 3 dp indicator (owner, 2026-12-08: they touched)
            modifier = modifier.padding(horizontal = 12.dp, vertical = if (floating) 6.dp else 12.dp),
        ) {
            Text(
                tabs[index].label(),
                color = animateColorAsState(if (active) accent else chatColors.onTopBarMuted, tween(BAR_FADE_MS), label = "title").value,
                fontSize = if (floating) 14.sp else 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            // kept while the badge leaves
            val count = remember(tabs[index].id) { intArrayOf(0) }
            if (unread[index] > 0) count[0] = unread[index]
            val shownCount = count[0]
            val badge by animateColorAsState(if (active) accent else chatColors.unreadBadgeMuted, tween(BAR_FADE_MS), label = "badge")
            AnimatedVisibility(
                unread[index] > 0,
                enter = fadeIn(tween(BAR_FADE_MS)) + expandHorizontally(tween(BAR_FADE_MS)),
                exit = fadeOut(tween(BAR_FADE_MS)) + shrinkHorizontally(tween(BAR_FADE_MS)),
            ) {
                UnreadBadge(shownCount, badge, Modifier.padding(start = 6.dp))
            }
        }

    /** The row, each tab widened by [extra] px around its label. */
    @Composable
    fun Tabs(extra: Int) =
        PrimaryScrollableTabRow(
            selectedTabIndex = selectedIndex,
            scrollState = scrollState,
            containerColor = chatColors.topBar,
            contentColor = accent,
            edgePadding = edgePadding,
            minTabWidth = 0.dp,
            divider = {},
            indicator = {
                Box(
                    Modifier.tabIndicatorLayout { measurable, constraints, positions ->
                        if (positions.isEmpty()) return@tabIndicatorLayout layout(0, 0) {}
                        val at = position().coerceAtMost((positions.size - 1).toFloat())
                        val from = positions[at.toInt()]
                        val to = positions.getOrElse(at.toInt() + 1) { from }
                        val fraction = at - at.toInt()
                        // under the label, not the extra width, like Telegram's
                        val width = lerp(from.width, to.width, fraction).roundToPx() - extra
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        // Material3 1.4 sizes this box to the selected tab's content and places it at
                        // max(0, (that tab's width - box width) / 2): take that offset back out
                        val selected = positions[selectedIndex.coerceIn(positions.indices)]
                        val rowX = maxOf(0, (selected.width.roundToPx() - constraints.maxWidth) / 2)
                        layout(constraints.maxWidth, placeable.height) {
                            placeable.placeRelative(lerp(from.left, to.left, fraction).roundToPx() + extra / 2 - rowX, 0)
                        }
                    }
                        .testTag(FOLDER_TAB_INDICATOR_TAG)
                        .height(3.dp)
                        .background(accent, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                )
            },
        ) {
            tabs.forEachIndexed { index, folder ->
                // material's Tab has no long press: the same column, selectable, with one
                Box(propagateMinConstraints = true) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier =
                            Modifier.fillMaxWidth()
                                .semantics { this.selected = index == selectedIndex }
                                .combinedClickable(
                                    role = Role.Tab,
                                    onLongClickLabel = optionsLabel,
                                    onClick = { onSelect(index) },
                                    onLongClick = { if (folder.id == ChatFolder.ALL) onSettings() else menuFor = folder.id },
                                ),
                    ) {
                        Label(
                            index,
                            active = index == activeIndex,
                            Modifier.layout { measurable, c ->
                                val p = measurable.measure(c)
                                layout(p.width + extra, p.height) { p.place(extra / 2, 0) }
                            },
                        )
                    }
                    DropdownMenu(expanded = menuFor == folder.id, onDismissRequest = { menuFor = null }) {
                        fun close(action: () -> Unit): () -> Unit = {
                            menuFor = null
                            action()
                        }
                        if (folder.builtIn) {
                            MenuItem(R.string.tatrak_folder_hide, R.drawable.ic_visibility_off, onClick = close { onHide(folder) })
                        } else {
                            MenuItem(R.string.edit, R.drawable.ic_edit_24dp, onClick = close { onEdit(folder) })
                        }
                        MenuItem(R.string.tatrak_folder_reorder, R.drawable.tatrak_ic_drag_handle_24dp, onClick = close(onSettings))
                        if (!folder.builtIn) {
                            MenuItem(R.string.tatrak_delete, R.drawable.ic_delete_24dp, danger = true, onClick = close { onDelete(folder) })
                        }
                    }
                }
            }
        }

    // Telegram's FilterTabsView: tabs that fit share the leftover width equally, so few folders fill the row; too many scroll
    SubcomposeLayout(
        // before the menu's and the main tabs' drags decide (they read [touched])
        Modifier.trackTouch(touched)
    ) { constraints ->
        val natural = subcompose("natural") { tabs.indices.forEach { Label(it, active = false, Modifier.clearAndSetSemantics {}) } }.sumOf { it.maxIntrinsicWidth(constraints.maxHeight) }
        val free = if (constraints.hasBoundedWidth) constraints.maxWidth - 2 * edgePadding.roundToPx() - natural else 0
        val extra = (free / tabs.size).coerceAtLeast(0)
        val row = subcompose("row") { Tabs(extra) }.map { it.measure(constraints) }
        layout(row.maxOf { it.width }, row.maxOf { it.height }) { row.forEach { it.place(0, 0) } }
    }
}

@Composable
internal fun MenuItem(label: Int, icon: Int, danger: Boolean = false, onClick: () -> Unit) =
    MenuItem(stringResource(label), icon, danger, onClick = onClick)

/** A menu line; [checked] adds the trailing check mark of a toggled entry. */
@Composable
internal fun MenuItem(label: String, icon: Int, danger: Boolean = false, checked: Boolean? = null, onClick: () -> Unit) {
    val error = MaterialTheme.colorScheme.error
    DropdownMenuItem(
        text = { Text(label, color = if (danger) error else Color.Unspecified, maxLines = 1) },
        leadingIcon = { Icon(painterResource(icon), null, tint = if (danger) error else LocalContentColor.current) },
        trailingIcon =
            if (checked == true) {
                { Icon(painterResource(R.drawable.ic_check_24dp), null, tint = MaterialTheme.colorScheme.primary) }
            } else {
                null
            },
        modifier = if (checked == null) Modifier else Modifier.semantics { this.selected = checked },
        onClick = onClick,
    )
}

/** An own folder with no chat (all left it, or deleted): Telegram's empty folder with its button. */
@Composable
private fun EmptyFolder(onAdd: () -> Unit, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(32.dp),
    ) {
        Text(
            stringResource(R.string.tatrak_folder_empty),
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(12.dp))
        androidx.compose.material3.Button(onClick = onAdd) { Text(stringResource(R.string.tatrak_folder_add_chats)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlainTopBar(
    title: String,
    navigationIcon: Int,
    navigationLabel: String,
    /** Null: no button, the title starts at the edge. */
    onNavigation: (() -> Unit)?,
    onSearch: () -> Unit,
    showSearch: Boolean = true,
) {
    TatrakAppBar(
        glass = false,
        colors = topBarColors(),
        navigationIcon = {
            if (onNavigation != null) {
                IconButton(onClick = onNavigation) {
                    Icon(painterResource(navigationIcon), contentDescription = navigationLabel)
                }
            }
        },
        title = { Text(title, fontWeight = FontWeight.Medium, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        actions = {
            if (showSearch) {
                IconButton(onClick = onSearch) {
                    Icon(
                        painterResource(R.drawable.ic_search_24dp),
                        contentDescription = stringResource(R.string.search),
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopBar(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    val onBar = TatrakTheme.chatColors.onTopBar
    TatrakAppBar(
        colors = topBarColors(),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back_24dp),
                    contentDescription = stringResource(R.string.tatrak_close_search),
                )
            }
        },
        title = {
            // the floating header's 46 dp pill: the M3 field is 56 dp tall, the bars' plain field fits
            if (LocalHeaderPills.current != null) {
                BarSearchField(TopBarSearch(query, stringResource(R.string.search), onQueryChange))
            } else {
                val focusRequester = remember { FocusRequester() }
                TextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    colors =
                        TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = onBar,
                            unfocusedTextColor = onBar,
                            cursorColor = MaterialTheme.colorScheme.primary,
                            focusedPlaceholderColor = TatrakTheme.chatColors.onTopBarMuted,
                            unfocusedPlaceholderColor = TatrakTheme.chatColors.onTopBarMuted,
                        ),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
            }
        },
    )
}

private enum class ListBar { SELECTION, SEARCH, LIST }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    selected: List<ChatListItem>,
    onClose: () -> Unit,
    onPin: (Boolean) -> Unit,
    onMute: (Boolean) -> Unit,
    onArchive: (Boolean) -> Unit,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit,
    folders: List<ChatFolder> = emptyList(),
    onToggleFolder: (String) -> Unit = {},
    onCreateFolder: () -> Unit = {},
) {
    val allPinned = selected.all { it.isPinned }
    val allMuted = selected.all { it.isMuted }
    val allArchived = selected.all { it.isArchived }
    var menu by remember { mutableStateOf(false) }
    // "Add to folder" turns the menu into the folder list, as Telegram's submenu
    var folderMenu by remember { mutableStateOf(false) }
    TatrakAppBar(
        selection = true,
        colors = topBarColors(),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(
                    painterResource(R.drawable.ic_close_24dp),
                    contentDescription = stringResource(R.string.tatrak_close_selection),
                )
            }
        },
        title = { ChangeFade(selected.size, 150) { Text(it.toString(), fontWeight = FontWeight.Medium, fontSize = barTitleSize(20.sp)) } },
        actions = {
            IconButton(onClick = { onPin(!allPinned) }) {
                Icon(
                    painterResource(R.drawable.tatrak_ic_pin_24dp),
                    contentDescription = stringResource(if (allPinned) R.string.tatrak_unpin else R.string.tatrak_pin),
                )
            }
            IconButton(onClick = { onMute(!allMuted) }) {
                Icon(
                    painterResource(
                        if (allMuted) R.drawable.ic_notifications_24dp else R.drawable.ic_notifications_off_24dp
                    ),
                    contentDescription = stringResource(if (allMuted) R.string.tatrak_unmute else R.string.tatrak_mute),
                )
            }
            IconButton(onClick = { onArchive(!allArchived) }) {
                Icon(
                    painterResource(if (allArchived) R.drawable.ic_unarchive_24dp else R.drawable.ic_archive_24dp),
                    contentDescription =
                        stringResource(if (allArchived) R.string.tatrak_unarchive else R.string.tatrak_archive),
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(R.drawable.tatrak_ic_more_vert_24dp),
                        contentDescription = stringResource(R.string.tatrak_more),
                    )
                }
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = {
                        menu = false
                        folderMenu = false
                    },
                ) {
                    if (folderMenu) {
                        val uuids = selected.map { it.uuid }
                        // a tap adds the chats, or takes them out when the folder holds them all; the menu stays for the next folder
                        folders.forEach { folder ->
                            MenuItem(folder.name, R.drawable.ic_folder_open_24dp, checked = folder.chats.containsAll(uuids)) {
                                onToggleFolder(folder.id)
                            }
                        }
                        MenuItem(R.string.tatrak_folder_create, R.drawable.ic_add_24dp) {
                            menu = false
                            folderMenu = false
                            onCreateFolder()
                        }
                    } else {
                        MenuItem(R.string.mark_as_read, R.drawable.ic_mark_chat_read_24dp) {
                            menu = false
                            onMarkRead()
                        }
                        MenuItem(R.string.tatrak_folder_add_to, R.drawable.ic_folder_open_24dp) { folderMenu = true }
                        MenuItem(R.string.tatrak_delete_chat, R.drawable.ic_delete_24dp, danger = true) {
                            menu = false
                            onDelete()
                        }
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun topBarColors() =
    TatrakTheme.chatColors.let {
        TopAppBarDefaults.topAppBarColors(
            containerColor = it.topBar,
            titleContentColor = it.onTopBar,
            navigationIconContentColor = it.onTopBar,
            actionIconContentColor = it.onTopBar,
        )
    }

@Composable
private fun MuteDialog(onPick: (Instant) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val durations = integerArrayResource(R.array.mute_options_durations)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.disable_notifications)) },
        text = {
            Column {
                durations.forEach { seconds ->
                    val label =
                        if (seconds == -1) {
                            stringResource(R.string.until_further_notice)
                        } else {
                            TimeFrameUtils.resolve(context, 1000L * seconds)
                        }
                    Text(
                        label,
                        fontSize = 16.sp,
                        modifier =
                            Modifier.fillMaxWidth()
                                .clickable {
                                    onPick(
                                        if (seconds == -1) {
                                            Instant.MAX
                                        } else {
                                            Instant.now().plus(Duration.ofSeconds(seconds.toLong()))
                                        }
                                    )
                                }
                                .padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun EmptyChatList(kind: EmptyKind, modifier: Modifier) {
    val (title, hint) =
        when (kind) {
            EmptyKind.NO_CHATS ->
                R.string.tatrak_no_chats to
                    when {
                        NewChatFab.remember() -> R.string.tatrak_no_chats_hint
                        !hasMainTabs() -> R.string.tatrak_no_chats_hint_menu
                        // the classic bar's Profile is called Settings
                        profileIsSettings(LocalFloatingBars.current, DockItems.remember()) -> R.string.tatrak_no_chats_hint_settings
                        else -> R.string.tatrak_no_chats_hint_profile
                    }
            EmptyKind.ARCHIVE -> R.string.tatrak_archive_empty to R.string.tatrak_archive_empty_hint
            EmptyKind.NOTHING_FOUND -> R.string.tatrak_nothing_found to null
        }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.fillMaxSize().padding(32.dp),
    ) {
        Text(
            stringResource(title),
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (hint != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(hint),
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ChatListDrawer(
    account: AccountHeader?,
    actions: ChatListActions,
    onArchive: (() -> Unit)? = null,
    canInvite: Boolean = false,
    onOpenActivity: (() -> Unit)? = null,
    blogUnread: Int = 0,
    close: () -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val header = TatrakTheme.chatColors.drawerHeader
    val drawerWidth = drawerWidth(LocalConfiguration.current.screenWidthDp.dp)
    ModalDrawerSheet(modifier = Modifier.width(drawerWidth), drawerShape = RectangleShape, windowInsets = WindowInsets(0)) {
        // scrolls when a short window (landscape, small tablet) cannot fit every item above the version
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(
                Modifier.fillMaxWidth()
                    // the theme's own colour, darker towards the bottom right
                    .background(Brush.linearGradient(listOf(header, lerp(header, Color.Black, 0.35f))))
                    .statusBarsPadding()
            ) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)) {
                    ChatAvatar(account?.avatar, online = false, size = 56.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(account?.name.orEmpty(), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Text(account?.address.orEmpty(), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1)
                }
                // day / night in one tap, as in Telegram's drawer
                IconButton(onClick = actions::toggleNightMode, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    Icon(
                        painterResource(if (dark) R.drawable.tatrak_ic_light_mode_24dp else R.drawable.ic_dark_mode_24dp),
                        contentDescription = stringResource(R.string.tatrak_drawer_toggle_theme),
                        tint = Color.White,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            // shown only without a bottom bar, so nothing is docked
            menuSections(actions, emptyList(), onArchive, canInvite, onOpenActivity, blogUnread).forEachIndexed { index, rows ->
                if (index > 0) DrawerDivider()
                for (row in rows) {
                    DrawerItem(row.icon, row.title, row.badge) {
                        close()
                        row.onClick()
                    }
                }
            }
        }
        Text(
            appVersion(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).navigationBarsPadding().padding(bottom = 12.dp),
        )
    }
}

@Composable
private fun DrawerDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

@Composable
private fun DrawerItem(icon: Int, label: String, badge: Int = 0, onClick: () -> Unit) {
    NavigationDrawerItem(
        icon = { Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        label = { Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium) },
        badge = if (badge > 0) ({ UnreadBadge(badge, TatrakTheme.chatColors.unreadBadge, Modifier) }) else null,
        selected = false,
        onClick = onClick,
        shape = RectangleShape,
        colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent),
    )
}

/** The archive action in Chats and the Undo shown after archiving from a conversation. */
internal suspend fun showArchiveUndo(
    context: Context,
    snackbar: SnackbarHostState,
    actions: ChatListActions,
    uuids: List<String>,
    showHint: Boolean,
) {
    val done =
        if (uuids.size == 1) context.getString(R.string.tatrak_archived_one)
        else context.getString(R.string.tatrak_archived_many, uuids.size)
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    val hint = showHint && prefs.getBoolean(ARCHIVE_HIDDEN_KEY, true) &&
        !prefs.getBoolean(ARCHIVE_HINT_SHOWN_KEY, false)
    if (hint) prefs.edit().putBoolean(ARCHIVE_HINT_SHOWN_KEY, true).apply()
    val message = if (hint) done + "\n" + context.getString(R.string.tatrak_archive_hint) else done
    val result = snackbar.showSnackbar(
        message,
        context.getString(R.string.tatrak_undo),
        duration = SnackbarDuration.Long,
    )
    if (result == SnackbarResult.ActionPerformed) actions.setArchived(uuids, false)
}
