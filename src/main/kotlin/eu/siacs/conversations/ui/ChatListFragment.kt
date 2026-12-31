package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.scheduled.ScheduledDispatcher
import am.cyberhayq.chat.ui.chat.scheduledFor
import am.cyberhayq.chat.activity.ActivityStore
import am.cyberhayq.chat.ui.common.confirmAction
import am.cyberhayq.chat.ui.accounts.AccountMark
import am.cyberhayq.chat.ui.accounts.LocalAccountMark
import am.cyberhayq.chat.ui.chat.ChatPreview
import am.cyberhayq.chat.ui.chat.ScrollAnchor
import am.cyberhayq.chat.ui.chat.ChatViewModel
import am.cyberhayq.chat.ui.chat.NoChatActions
import am.cyberhayq.chat.ui.chat.NoVoiceBar
import am.cyberhayq.chat.ui.chat.VoiceSession
import am.cyberhayq.chat.ui.chat.currentTextPalette
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.calls.CallsScreen
import am.cyberhayq.chat.ui.chatlist.AccountSwitcher
import am.cyberhayq.chat.ui.chatlist.ActivityFeedScreen
import am.cyberhayq.chat.ui.chatlist.LocalAccountSwitcher
import am.cyberhayq.chat.ui.chatlist.LocalSwitcherSlide
import am.cyberhayq.chat.ui.chatlist.SwitcherSlide
import am.cyberhayq.chat.ui.chatlist.LocalActivityCount
import am.cyberhayq.chat.ui.chatlist.LocalDockEditor
import am.cyberhayq.chat.ui.chatlist.DockEditorSheet
import am.cyberhayq.chat.ui.chatlist.DockItems
import am.cyberhayq.chat.ui.theme.BarBlur
import am.cyberhayq.chat.ui.theme.LocalBarBlur
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import am.cyberhayq.chat.ui.chatlist.ChatListActions
import am.cyberhayq.chat.ui.chatlist.ChatFolders
import am.cyberhayq.chat.ui.chatlist.ChatFoldersActivity
import am.cyberhayq.chat.ui.chatlist.FolderSetup
import am.cyberhayq.chat.ui.chatlist.MainTab
import am.cyberhayq.chat.ui.chatlist.MainTabs
import am.cyberhayq.chat.ui.chatlist.hasMainTabs
import am.cyberhayq.chat.ui.chatlist.menuSections
import am.cyberhayq.chat.ui.settings.SettingsRow
import am.cyberhayq.chat.ui.settings.SettingsSearchTarget
import am.cyberhayq.chat.ui.chatlist.TabDock
import am.cyberhayq.chat.ui.chatlist.profileIsSettings
import am.cyberhayq.chat.ui.chatlist.ProfilePage
import am.cyberhayq.chat.ui.chatlist.SettingsPage
import am.cyberhayq.chat.ui.media.MediaActions
import am.cyberhayq.chat.ui.media.MediaBrowserScreen
import am.cyberhayq.chat.ui.media.MediaState
import am.cyberhayq.chat.ui.microblog.BlogsScreen
import am.cyberhayq.chat.ui.microblog.ContactsFeedInput
import androidx.compose.runtime.key
import androidx.lifecycle.compose.LifecycleResumeEffect
import am.cyberhayq.chat.ui.chatlist.ChatListState
import eu.siacs.conversations.ui.fragment.settings.settingsSearchIndex
import eu.siacs.conversations.ui.fragment.settings.settingsSections
import am.cyberhayq.chat.ui.chatlist.showArchiveUndo
import am.cyberhayq.chat.ui.newchat.NewChatScreen
import am.cyberhayq.chat.ui.settings.appLanguageContext
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import am.cyberhayq.chat.ui.chat.PreviewCovered
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import am.cyberhayq.chat.ui.chatlist.ChatListScreen
import am.cyberhayq.chat.ui.chatlist.ChatListViewModel
import am.cyberhayq.chat.ui.chatlist.SavedMessages
import am.cyberhayq.chat.ui.common.BarFade
import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.update.Updater
import android.animation.Animator
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.xmpp.manager.MultiUserChatManager
import eu.siacs.conversations.entities.Conversational
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.entities.MucOptions
import eu.siacs.conversations.services.MessageSearchTask
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.activity.SettingsActivity
import eu.siacs.conversations.ui.interfaces.OnConversationArchived
import eu.siacs.conversations.ui.interfaces.OnConversationSelected
import eu.siacs.conversations.ui.widget.AccountPickerDialog
import eu.siacs.conversations.utils.FtsUtils
import eu.siacs.conversations.utils.AccountUtils
import java.time.Instant

/**
 * Hosts the Compose chat list inside [ConversationsActivity] in place of
 * [ConversationsOverviewFragment], so navigation, two-pane layout and intents keep working.
 *
 * Lives in this package because [XmppFragment.refresh] is package-private.
 */
class ChatListFragment : XmppFragment(), ChatListActions {

    private val viewModel by lazy { ViewModelProvider(this)[ChatListViewModel::class.java] }

    /** Message results of the inline search, in the shape of [SearchActivity]'s global search. */
    private val messageResults by lazy {
        MessageSearchResults(appLanguageContext(requireContext()), lifecycleScope, { xmppConnectionService }, true)
    }
    private val searchMedia by lazy { SearchMedia(lifecycleScope) }
    private data class SearchRequest(
        val service: XmppConnectionService,
        val terms: List<String>,
        val accountUuid: String?,
    )
    private var searchTerms = emptyList<String>()
    private var currentSearch: SearchRequest? = null
    private var canInvite by mutableStateOf(false)
    private val snackbar = SnackbarHostState()

    /** The chat shown by [ChatPreview]; its model only reads, it never marks anything read. */
    private val previewModel by lazy { ViewModelProvider(this)["preview", ChatViewModel::class.java].also { it.preview = true } }
    private var previewing by mutableStateOf<Conversation?>(null)
    private val handOffs = PreviewHandOffs(this, R.id.main_fragment) { previewing = null }
    /** The card's tap until its pulse ends ([ChatPreview] onExpand to onOpen). */
    private var handOff: PreviewHandOff? = null
    private val previewActions =
        object : NoChatActions() {
            override suspend fun loadThumbnail(uuid: String, sizePx: Int): Bitmap? {
                val service = xmppConnectionService ?: return null
                val c = previewModel.conversation ?: return null
                return loadMessageThumbnail(service, c, uuid, sizePx)
            }

            override fun cachedThumbnail(uuid: String): Bitmap? = xmppConnectionService?.bitmapCache?.get(uuid)
        }

    /** The selected main tab, or Blogs opened from the drawer without a dock. */
    private var tab by mutableStateOf(MainTab.CHATS)
    private var blogContacts by mutableStateOf<ContactsFeedInput?>(null)
    // The Blogs badge's accounts; never equal, so each refresh recounts after a block list change (not snapshot state).
    private var blogAccounts by mutableStateOf(emptyList<String>(), neverEqualPolicy())
    /** A tap on the current tab other than Chats: its list scrolls to the top. */
    private var scrollToTop by mutableIntStateOf(0)
    // the other tabs: made in onCreate, where a fragment may register the call permission request
    private lateinit var callList: CallList
    private lateinit var contactsTab: ContactsTab
    /** The dock's Profile item while its account switcher is open. */
    private var switcher by mutableStateOf<Rect?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val activity = requireXmppActivity()
        val calls = RtpCallStarter(activity, this)
        // Tatrak: the gateway setup's permission answer reaches a recreated activity (issue #9)
        am.cyberhayq.chat.dialer.DialerSetup.prepare(activity)
        callList = CallList(activity, calls, lifecycleScope) { selectTab(MainTab.CHATS) }
        contactsTab = ContactsTab(activity, calls)
        // Blogs has a drawer entry even after its dock item is removed.
        savedInstanceState?.getString(STATE_TAB)?.let { name -> MainTab.entries.firstOrNull { it.name == name } }
            ?.takeIf { (it == MainTab.BLOGS && Blogs.enabled) || it in DockItems.get(activity) }?.let { tab = it }
        parentFragmentManager.addOnBackStackChangedListener(handOffs)
        // The chat applies the write before closing. The tab host offers Undo as soon as it is visible.
        parentFragmentManager.setFragmentResultListener(ARCHIVE_FROM_CHAT, this) { _, result ->
            val uuid = result.getString(ARCHIVE_FROM_CHAT) ?: return@setFragmentResultListener
            val context = appLanguageContext(requireContext())
            lifecycleScope.launch {
                showArchiveUndo(context, snackbar, this@ChatListFragment, listOf(uuid), showHint = tab == MainTab.CHATS)
            }
        }
    }

    override fun onDestroy() {
        parentFragmentManager.removeOnBackStackChangedListener(handOffs)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.name)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View =
        ComposeView(requireContext()).apply {
            // the first chat opened would otherwise wait for the emoji table
            am.cyberhayq.chat.ui.chat.EmojiWarmup.start()
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                TatrakTheme {
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    val messages by messageResults.state.collectAsStateWithLifecycle()
                    val media by searchMedia.state.collectAsStateWithLifecycle()
                    val floating = LocalFloatingBars.current
                    val docked = hasMainTabs()
                    val order = DockItems.remember()
                    // Other tabs leave for Chats when removed from the dock.
                    LaunchedEffect(order) { if (tab != MainTab.BLOGS && tab !in order) tab = MainTab.CHATS }
                    val shown = if (tab == MainTab.BLOGS || (docked && tab in order)) tab else MainTab.CHATS
                    val onTab = { selected: MainTab -> selectTab(selected) }
                    val blogUnread = xmppConnectionService?.blogFeedCache?.unreadCount(blogAccounts) ?: 0
                    val dock = { selected: MainTab -> @Composable { backdrop: BarBackdrop? -> TabDock(selected, state.account, onTab, backdrop, blogUnread) } }
                    // ItemOptions' blur of the screen under the account switcher
                    val blur by animateDpAsState(if (switcher != null && LocalBarBlur.current != BarBlur.OFF) 12.dp else 0.dp, label = "blur")
                    // two panes: the chat pane shows the voice bar while a chat is shown (Decision 13)
                    val chatShown by VoiceSession.chatShown.collectAsStateWithLifecycle()
                    val voiceBar = if (chatShown != null && ConversationsActivity.isTabletView(requireActivity())) NoVoiceBar else VoiceSession.bar
                    val voiceBarActions = remember { VoiceSession.barActions(requireActivity()) }
                    var editingDock by remember { mutableStateOf(false) }
                    // the tab Activity was opened from, which it covers and Back returns to
                    var activityOn by rememberSaveable { mutableStateOf<MainTab?>(null) }
                    val activityFeed = @Composable { dock: (@Composable (BarBackdrop?) -> Unit)? ->
                        ActivityFeedScreen(
                            state.connections,
                            state.loaded,
                            onBack = { activityOn = null },
                            onAccount = ::openAccount,
                            entries = state.activity,
                            onAccept = ::acceptActivity,
                            onReject = ::rejectActivity,
                            onDismiss = ::dismissActivity,
                            dock = dock,
                            scrollToTop = scrollToTop,
                        )
                    }
                    val archiveOpen = rememberSaveable { mutableStateOf(false) }
                    // the archive lives on Chats; opened from Profile it returns there
                    var archiveFromProfile by rememberSaveable { mutableStateOf(false) }
                    // Blogs outside the bar was opened from Profile, or from the side menu without a bar
                    val onBack = { selectTab(if (tab == MainTab.BLOGS && docked && tab !in order) MainTab.PROFILE else MainTab.CHATS) }
                    val chatListStateHolder = rememberSaveableStateHolder()
                    if (editingDock) DockEditorSheet(floating) { editingDock = false }
                    CompositionLocalProvider(
                        LocalAccountSwitcher provides { switcher = it },
                        LocalSwitcherSlide provides remember { SwitcherSlide() },
                        LocalAccountMark provides AccountMark.remember(),
                        LocalDockEditor provides { editingDock = true },
                        LocalActivityCount provides state.activity.size,
                    ) {
                        PreviewCovered(previewing != null) {
                            // blur(0) would still add a clipping layer
                            Box(Modifier.fillMaxSize().then(if (blur > 0.dp) Modifier.blur(blur) else Modifier)) {
                                MainTabs(
                                    shown,
                                    order,
                                    onBack = onBack,
                                    dock = { selected, backdrop, accept ->
                                        if (docked && selected in order) {
                                            TabDock(selected, state.account, { tab ->
                                                if (accept(tab)) onTab(tab)
                                            }, backdrop, blogUnread)
                                        }
                                    },
                                    onSwipe = if (docked) onTab else null,
                                ) { page ->
                                    when (page) {
                                        MainTab.CHATS -> BarFade(activityOn == page, Modifier.fillMaxSize()) { feed -> if (feed) {
                                            activityFeed(null)
                                        } else {
                                            chatListStateHolder.SaveableStateProvider("chat-list") {
                                                ChatListScreen(
                                                    state,
                                                    this@ChatListFragment,
                                                    messages = messages,
                                                    canInvite = canInvite,
                                                    snackbar = snackbar,
                                                    onTab = onTab,
                                                    // as Telegram (DialogsActivity.onItemLongClick, !isTablet): no preview beside an open chat
                                                    canPreview = !ConversationsActivity.isTabletView(requireActivity()),
                                                    voiceBar = voiceBar,
                                                    voiceBarActions = voiceBarActions,
                                                    onOpenActivity = { if (docked && MainTab.ACTIVITY in order) selectTab(MainTab.ACTIVITY) else activityOn = MainTab.CHATS },
                                                    media = media,
                                                    blogUnread = blogUnread,
                                                    archiveOpen = archiveOpen,
                                                    onArchiveClosed = {
                                                        if (archiveFromProfile) selectTab(MainTab.PROFILE)
                                                        archiveFromProfile = false
                                                    },
                                                )
                                            }
                                        } }
                                        MainTab.CONTACTS -> {
                                            val contacts by contactsTab.state.collectAsStateWithLifecycle()
                                            NewChatScreen(contacts, contactsTab, contactsOnly = true, dock = dock(page), scrollToTop = scrollToTop, voiceBar = voiceBar, voiceBarActions = voiceBarActions)
                                        }
                                        MainTab.CALLS -> {
                                            val calls by callList.state.collectAsStateWithLifecycle()
                                            CallsScreen(calls, callList, dock = dock(page), scrollToTop = scrollToTop, voiceBar = voiceBar, voiceBarActions = voiceBarActions)
                                        }
                                        MainTab.SETTINGS -> settingsPage(state, dock(page))
                                        // the classic bar's Profile is the Settings page while the bar has no Settings item
                                        MainTab.PROFILE -> BarFade(activityOn == page, Modifier.fillMaxSize()) { feed -> if (feed) {
                                            activityFeed(null)
                                        } else {
                                            chatListStateHolder.SaveableStateProvider("profile") {
                                                val menu = menuSections(
                                                    this@ChatListFragment,
                                                    order,
                                                    onArchive = if (state.archived.isEmpty()) null else ({
                                                        archiveOpen.value = true
                                                        archiveFromProfile = true
                                                        selectTab(MainTab.CHATS)
                                                    }),
                                                    canInvite = canInvite,
                                                    onOpenActivity = { activityOn = MainTab.PROFILE },
                                                    blogUnread = blogUnread,
                                                )
                                                if (profileIsSettings(floating, order)) settingsPage(state, dock(page), menu)
                                                // the account's own profile, as AccountUtils.launchManageAccount; "All accounts": the account list (owner, 2026-12-04)
                                                else ProfilePage(state.account, state.profile, { editProfile(state.profile?.key) }, ::manageAccounts, dock(page), scrollToTop, state.loaded, menu, ::toggleNightMode)
                                            }
                                        } }
                                        // another account: a new selection and media tab, as the page stays composed (MainTabs)
                                        MainTab.MEDIA -> key(state.selectedAccount) {
                                            // as the search's file tabs load it: on first show, on return and with the account
                                            LifecycleResumeEffect(Unit) {
                                                loadSearchMedia()
                                                onPauseOrDispose {}
                                            }
                                            // never the files of another account, also during a swipe before the page resumes
                                            val files = if (media.account == state.selectedAccount) media else MediaState(allChats = true, account = state.selectedAccount)
                                            MediaBrowserScreen(files, mediaPage, dock = dock(page))
                                        }
                                        MainTab.BLOGS -> BlogsScreen(
                                            onBack = onBack,
                                            dock = if (docked && page in order) dock(page) else null,
                                            contacts = blogContacts ?: ContactsFeedInput(),
                                        )
                                        MainTab.ACTIVITY -> activityFeed(dock(page))
                                        // a chat, opened as a row tap does (selectTab)
                                        MainTab.SAVED -> Unit
                                    }
                                }
                                if (shown != MainTab.CHATS) {
                                    SnackbarHost(
                                        snackbar,
                                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp),
                                    )
                                }
                            }
                            AccountSwitcher(
                                switcher,
                                state.accounts,
                                state.selectedAccount,
                                shown,
                                state.account?.avatar,
                                onDismiss = { switcher = null },
                                onAdd = ::addAccount,
                                onSelect = ::selectAccount,
                            )
                        }
                    }
                    previewing?.let { c ->
                        val palette = currentTextPalette()
                        LaunchedEffect(palette) { previewModel.setPalette(palette) }
                        val preview by previewModel.state.collectAsStateWithLifecycle()
                        // an empty state or the previously previewed chat never shows
                        if (preview.conversationUuid == c.uuid) {
                            ChatPreview(
                                preview,
                                previewActions,
                                onExpand = { handOff = handOffs.begin(c.uuid) },
                                onOpen = { startAt -> openFromPreview(c, startAt) },
                                onDismiss = { previewing = null },
                                draft = remember(c) { roomDraft(c) },
                            )
                        }
                    }
                }
            }
        }

    /** Under the chat: still on a tap, a quarter of the width to the left during a swipe back, as in Telegram. */
    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? =
        slideAnimator(this, nextAnim, R.animator.tatrak_list_pop_enter, R.animator.tatrak_list_exit, -0.25f)

    override fun onBackendConnected() {
        xmppConnectionService?.let(VoiceSession::bound)
        if (searchMediaWaits) loadSearchMedia()
        refresh()
    }

    // the activity only refreshes visible fragments; coming back from the chat the snapshot is stale
    // a chat opened another way (notification, share) replaces the list: its card must not come back with the view
    override fun onDestroyView() {
        previewing = null
        handOff = null
        handOffs.reset()
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        refresh()
        Updater.checkIfDue(requireContext())
        requestContactsPermissionIfVisible()
    }

    fun requestContactsPermissionIfVisible() {
        if (tab == MainTab.CONTACTS && isAdded) contactsTab.askForContactsPermissions()
    }

    override fun refresh() {
        val service = xmppConnectionService ?: return
        // ConversationsOverviewFragment.onCreateMenu's condition for "Invite to server"
        canInvite = AccountPickerDialog.EasyInvite(requireXmppActivity()).hasAnyAccounts()
        refreshMessageSearch(service)
        unarchiveOnNewMessage(service)
        viewModel.invalidate(service)
        // a chat closed meanwhile (e.g. a bookmark changed on another client) closes its preview, as ChatFragment.refresh does
        previewing?.let { if (service.isConversationStillOpen(it)) previewModel.invalidate(service) else previewing = null }
        refreshTab()
        // a PSTN gateway found since the last time: offer the phone app's calls once (issue #9)
        am.cyberhayq.chat.dialer.DialerSetup.offerIfNew(this)
    }

    /** The shown tab's data, as its own screen refreshed it (roster, block list and conversation updates). */
    private fun refreshTab() {
        xmppConnectionService?.let { service ->
            // Read from storage at start, so the badge is right before Blogs is opened or anything is read.
            if (Blogs.enabled) service.blogFeedCache.loadFollows()
            blogAccounts = (AccountFilter.selected(service)?.let(::listOf) ?: service.accounts).filter { it.isEnabled }.map { it.uuid }
        }
        // MainTabs can draw a previously opened Blogs page before committing a swipe.
        if (tab == MainTab.BLOGS || blogContacts != null) {
            xmppConnectionService?.let { service ->
                blogContacts = ContactsFeedInput.from(service, AccountFilter.selected(service)?.uuid)
            }
        }
        when (tab) {
            MainTab.CHATS -> Unit
            MainTab.CONTACTS -> contactsTab.filter()
            MainTab.CALLS -> callList.invalidate()
            MainTab.BLOGS, MainTab.PROFILE, MainTab.SETTINGS, MainTab.SAVED, MainTab.MEDIA, MainTab.ACTIVITY -> Unit
        }
    }

    /** A dock tap: another tab slides in ([MainTabs]); the current one scrolls to the top. */
    private fun selectTab(selected: MainTab) {
        // the dock's Saved messages: the chat itself, as the drawer opens it
        if (selected == MainTab.SAVED) return openSavedMessages()
        if (selected == tab) {
            requestContactsPermissionIfVisible()
            scrollToTop++
            return
        }
        tab = selected
        if (selected == MainTab.CONTACTS) contactsTab.askForContactsPermissions()
        // a page once shown stays composed (MainTabs), so Contacts filters here, with its kept search, not only as it is first composed
        refreshTab()
    }

    /** My profile's "Edit account": the account [ChatListState.profile] shows ([uuid]), as the account list opens it. */
    private fun editProfile(uuid: String?) {
        val service = xmppConnectionService ?: return
        val account = AccountFilter.selected(service) ?: service.accounts.singleOrNull() ?: return
        // the page still shows the account chosen before (the snapshot lags a switch): nothing opens until it shows this one
        if (account.uuid != uuid) return refresh()
        requireXmppActivity().switchToAccount(account)
    }

    /** The account switcher's choice: every tab shows that account (null: all) from now on, also after a restart. */
    private fun selectAccount(uuid: String?) {
        AccountFilter.select(requireContext(), uuid)
        (activity as? ConversationsActivity)?.reconcileSecondaryAccount()
        // the Media page keeps no file of the account left, whether shown, swiped to or not composed yet
        searchMedia.reset(xmppConnectionService?.let { AccountFilter.selected(it)?.uuid } ?: uuid)
        refresh()
        // the tabs not shown come in with it
        contactsTab.filter()
        callList.invalidate()
    }

    /** As the Accounts screen's "Add account" (ManageAccountActivity.menuAction). */
    private fun addAccount() = startActivity(Intent(requireContext(), EditAccountActivity::class.java))

    /**
     * Telegram: an archived chat that is not muted comes back with a new incoming message. Runs on
     * the main thread like the other entity writes, so the snapshot build stays read-only.
     */
    private fun unarchiveOnNewMessage(service: XmppConnectionService) {
        val messages = ArrayList<Message>()
        for (c in service.conversations) {
            val archivedAt = c.tatrakArchivedAt ?: continue
            // nothing newer than the archive time, skip the copy below
            if (c.isMuted || c.latestMessage.timeSent <= archivedAt) continue
            c.populateWithMessages(messages)
            if (hasReceivedSince(messages, archivedAt)) {
                c.tatrakArchivedAt = null
                service.updateConversation(c)
            }
        }
    }

    override fun previewChat(uuid: String) {
        val service = xmppConnectionService ?: return
        val c = service.findConversationByUuid(uuid) ?: return
        previewModel.bind(c, service, fresh = true)
        previewing = c
    }

    /**
     * The card has become the chat ([ChatPreview]). The real chat opens as a row tap opens it, at the card's place and
     * without the push ([PreviewHandOff]); it waits for its first messages as usual and then replaces the list, card
     * included, in one step (public issue #2).
     */
    private fun openFromPreview(c: Conversation, startAt: ScrollAnchor?) {
        val request = handOff ?: return run { previewing = null }
        handOff = null
        request.startAt = startAt
        val conversation = xmppConnectionService?.findConversationByUuid(c.uuid)
        val selector = activity as? OnConversationSelected
        // closed meanwhile: nothing would replace the card
        if (conversation == null || selector == null) return handOffs.end(request)
        handOffs.open(request) { selector.onConversationSelected(conversation) }
    }

    override fun openChat(uuid: String) {
        val conversation = xmppConnectionService?.findConversationByUuid(uuid) ?: return
        (activity as? OnConversationSelected)?.onConversationSelected(conversation)
    }

    // --- message search ------------------------------------------------------------------

    override fun searchMessages(text: String) {
        val terms = FtsUtils.parse(text)
        if (terms == searchTerms) return
        searchTerms = terms
        if (terms.isEmpty()) {
            currentSearch = null
            MessageSearchTask.cancelRunningTasks()
            messageResults.clear()
        } else {
            xmppConnectionService?.let(::refreshMessageSearch)
        }
    }

    private fun refreshMessageSearch(service: XmppConnectionService) {
        if (searchTerms.isEmpty()) return
        val request = SearchRequest(service, searchTerms, AccountFilter.selected(service)?.uuid)
        if (request == currentSearch) return
        currentSearch = request
        messageResults.clear()
        MessageSearchTask.search(service, request.terms, null, request.accountUuid) { terms, messages ->
            val copy = ArrayList(messages)
            activity?.runOnUiThread {
                if (isAdded && currentSearch === request && xmppConnectionService === service &&
                    AccountFilter.selected(service)?.uuid == request.accountUuid
                ) {
                    messageResults.publish(terms, copy)
                }
            }
        }
    }

    override fun openMessage(key: String) {
        val service = xmppConnectionService ?: return
        val message = messageResults.message(key) ?: return
        val found = message.conversation
        // a closed chat's results carry a stub; opening it starts the chat again like SearchActivity, joining a group
        // only on an enabled account (a disabled one shows the history)
        val conversation =
            found as? Conversation
                ?: service.findOrCreateConversation(
                    found.account,
                    found.address,
                    found.mode == Conversational.MODE_MULTI,
                    found.account.isEnabled,
                    true,
                )
        MessageSearchResults.openAt(requireContext(), conversation, message.uuid)
    }

    /** The dock's Media tab: the search's files of the filtered account, with the media browser's own actions. */
    private val mediaPage =
        object : MediaActions {
            private val files by lazy { MediaActionsHelper(requireXmppActivity(), null, ::loadSearchMedia) }

            private fun selected(keys: Set<String>) = keys.mapNotNull(searchMedia::attachment)

            // a tab has no back arrow: Back goes to Chats (MainTabs)
            override fun back() = Unit

            override fun open(key: String) = openSearchMedia(key)

            override fun share(keys: Set<String>) = files.share(selected(keys))

            override fun save(keys: Set<String>) = files.save(selected(keys))

            override fun delete(keys: Set<String>) = files.delete(selected(keys))

            override fun canSave(keys: Set<String>) = files.canSave(selected(keys))

            override suspend fun thumbnail(key: String, sizePx: Int) = searchMediaThumbnail(key, sizePx)

            override fun cachedThumbnail(key: String, sizePx: Int) = cachedSearchMediaThumbnail(key, sizePx)
        }

    /** A recreated screen shows its file tab before the service is bound: loaded once it is. */
    private var searchMediaWaits = false

    override fun loadSearchMedia() {
        val service = xmppConnectionService
        searchMediaWaits = service == null
        if (service != null) searchMedia.load(appLanguageContext(requireContext()), service)
    }

    override fun openSearchMedia(key: String) = searchMedia.open(requireContext(), key)

    override suspend fun searchMediaThumbnail(key: String, sizePx: Int): Bitmap? =
        xmppConnectionService?.let { searchMedia.thumbnail(it, key, sizePx) }

    override fun cachedSearchMediaThumbnail(key: String, sizePx: Int): Bitmap? =
        searchMedia.attachment(key)?.let { cachedMediaThumbnail(xmppConnectionService, it, sizePx) }

    override fun newChat() = StartConversationActivity.launch(requireContext())

    // only the drawer of a layout without tabs offers it; with the new chat button hidden the drawer has New chat too
    override fun openContacts() {
        startActivity(Intent(requireContext(), StartConversationActivity::class.java).putExtra(NewChatCompose.EXTRA_CONTACTS, true))
    }

    /** ConversationsOverviewFragment.selectAccountToStartEasyInvite. */
    override fun inviteToServer() {
        AccountPickerDialog.EasyInvite(requireXmppActivity()).pick { account -> EasyOnboardingInviteActivity.launch(account, requireContext()) }
    }

    override fun manageAccounts() = AccountUtils.launchManageAccounts(requireActivity())

    override fun openAccount(uuid: String) {
        val account = xmppConnectionService?.accounts?.firstOrNull { it.uuid == uuid } ?: return
        requireXmppActivity().switchToAccount(account)
    }

    private fun acceptActivity(entry: ActivityStore.Entry) {
        if (entry.invite()) {
            joinActivity(entry, confirmed = false)
        } else {
            withLiveActivityContact(entry) { _, contact ->
                val button = if (contact.showInRoster()) R.string.allow else R.string.add_back
                confirmAction(
                    requireContext(),
                    getString(R.string.tatrak_activity_subscription_permission),
                    getString(R.string.tatrak_activity_subscription_explained),
                    button,
                ) {
                    withLiveActivityContact(entry) { _, fresh ->
                        if (fresh.showInRoster()) SubscriptionRequests.allow(fresh)
                        else SubscriptionRequests.addBack(requireXmppActivity(), fresh)
                    }
                }
            }
        }
    }

    private fun dismissActivity(entry: ActivityStore.Entry) {
        val store = xmppConnectionService?.activityStore ?: return
        if (entry.invite()) {
            store.resolveInvite(entry)
        } else {
            store.dismissSubscription(entry)
        }
    }

    private fun rejectActivity(entry: ActivityStore.Entry) {
        withLiveActivityContact(entry) { _, contact ->
            confirmAction(
                requireContext(),
                getString(R.string.tatrak_reject_request_title, contact.displayName),
                getString(R.string.tatrak_activity_reject_explained),
                R.string.reject_request,
            ) {
                withLiveActivityContact(entry) { service, fresh -> service.stopPresenceUpdatesTo(fresh) }
            }
        }
    }

    private fun withLiveActivityContact(entry: ActivityStore.Entry, action: (XmppConnectionService, Contact) -> Unit) {
        if (!isAdded) return
        val service = xmppConnectionService ?: return
        val account = service.accounts.firstOrNull { it.uuid == entry.account() && it.xmppConnection != null } ?: return
        val contact = account.roster.getContact(entry.address())
        if (!entry.invite() && SubscriptionRequests.isActive(contact) && service.activityStore.isPending(entry)) {
            action(service, contact)
        }
    }

    private fun joinActivity(entry: ActivityStore.Entry, confirmed: Boolean, password: String? = null) {
        if (!isAdded) return
        val service = xmppConnectionService ?: return
        val account = service.accounts.firstOrNull { it.uuid == entry.account() && it.isOnlineAndConnected } ?: return
        val manager = account.xmppConnection?.getManager(MultiUserChatManager::class.java) ?: return
        if (password == null && manager.getState(entry.address())?.error == MucOptions.Error.PASSWORD_REQUIRED) {
            requireXmppActivity().quickPasswordEdit("") { entered ->
                joinActivity(entry, confirmed, entered)
                null
            }
            return
        }
        Futures.addCallback(manager.joinActivityInvite(entry, confirmed, password), object : FutureCallback<MultiUserChatManager.ActivityJoinResult> {
            override fun onSuccess(result: MultiUserChatManager.ActivityJoinResult) {
                if (!isAdded || view == null) return
                if (result == MultiUserChatManager.ActivityJoinResult.NEEDS_CONFIRMATION) {
                    confirmAction(
                        requireContext(),
                        entry.address().toString(),
                        getString(R.string.tatrak_chat_non_anonymous_room_warning),
                        R.string.join,
                    ) { joinActivity(entry, confirmed = true, password = password) }
                }
                refresh()
            }

            override fun onFailure(t: Throwable) {
                if (isAdded && view != null) {
                    Toast.makeText(requireContext(), R.string.tatrak_activity_join_failed, Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    override fun scanQrCode() {
        (activity as? QrCodeScanningActivity)?.requestPermissionAndScanQrCode()
    }

    /** The drawer's Settings: the whole `SettingsActivity`, opened as every other screen. */
    override fun openSettings() = startActivity(Intent(requireContext(), SettingsActivity::class.java))

    /** The dock's Settings page: the settings home's rows, each opening its page as the first of a `SettingsActivity`. */
    @Composable
    private fun settingsPage(state: ChatListState, dock: @Composable (BarBackdrop?) -> Unit, menu: List<List<SettingsRow>> = emptyList()) =
        SettingsPage(
            state.account,
            ::manageAccounts,
            {
                settingsSections(requireContext()) { openSettingsPage(it, null) }
            },
            dock,
            scrollToTop,
            menu,
            onToggleTheme = if (menu.isEmpty()) null else ::toggleNightMode,
            searchIndex = { settingsSearchIndex(requireContext(), it, open = ::openSettingsPage) },
        )

    private fun openSettingsPage(page: Int, target: String?) =
        startActivity(
            Intent(requireContext(), SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_PAGE, page)
                .putExtra(SettingsSearchTarget, target)
        )

    /** Same two calls as the Appearance screen's theme choice. */
    override fun toggleNightMode() {
        val settings = AppSettings(requireContext())
        val dark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        settings.setTheme(if (dark) "light" else "dark")
        (activity as? BaseActivity)?.setDesiredNightMode(settings.desiredNightMode)
    }

    override fun openCalls() = startActivity(Intent(requireContext(), CallsActivity::class.java))

    override fun openMedia() = startActivity(Intent(requireContext(), MediaBrowserActivity::class.java))

    override fun openBlogs() = selectTab(MainTab.BLOGS)

    /** ConversationsOverviewFragment's "Note to self", with the account filter first. */
    override fun openSavedMessages() {
        val service = xmppConnectionService ?: return
        SavedMessages.open(service, AccountPickerDialog.Enabled(requireXmppActivity())::pick, { isAdded && xmppConnectionService != null }) {
            (activity as? OnConversationSelected)?.onConversationSelected(it)
        }
    }

    override fun setArchived(uuids: List<String>, archived: Boolean) {
        val service = xmppConnectionService ?: return
        updateArchive(service, conversations(uuids), archived)
    }

    override fun setPinned(uuids: List<String>, pinned: Boolean) =
        update(uuids) { it.isPinnedOnTop = pinned }

    override fun setMuted(uuids: List<String>, till: Instant?) = update(uuids) { it.mutedTill = till }

    override fun markRead(uuids: List<String>) {
        val service = xmppConnectionService ?: return
        // honours the read-receipts setting, like opening the chat
        conversations(uuids).forEach { service.sendReadMarker(it, null) }
    }

    override fun delete(uuids: List<String>) {
        val service = xmppConnectionService ?: return
        conversations(uuids).forEach {
            // a chat started again later must not come back into the archive, nor into its folders
            it.tatrakArchivedAt = null
            service.archiveConversation(it)
            (activity as? OnConversationArchived)?.onConversationArchived(it)
        }
        ChatFolders.removeChats(requireContext(), uuids)
    }

    override fun scheduledCount(uuids: List<String>): Int =
        xmppConnectionService?.let { service -> uuids.sumOf { scheduledFor(service, it).size } } ?: 0

    override fun deleteScheduled(uuids: List<String>) {
        val service = xmppConnectionService ?: return
        uuids.forEach { ScheduledDispatcher.get(service).deleteForConversation(it) }
    }

    override fun saveFolders(change: (FolderSetup) -> FolderSetup) = ChatFolders.write(requireContext(), change, xmppConnectionService)

    override fun editFolders(folder: String?, chats: List<String>) = ChatFoldersActivity.launch(requireContext(), folder, chats)

    companion object {
        const val ARCHIVE_FROM_CHAT = "tatrak_archive_from_chat"
    }

    private fun conversations(uuids: List<String>): List<Conversation> {
        val service = xmppConnectionService ?: return emptyList()
        return uuids.mapNotNull { service.findConversationByUuid(it) }
    }

    private fun update(uuids: List<String>, change: (Conversation) -> Unit) {
        val service = xmppConnectionService ?: return
        conversations(uuids).forEach {
            change(it)
            service.updateConversation(it)
        }
        // updateConversation only persists; refreshes the list and an open chat in the second pane
        service.updateConversationUi()
    }
}

private const val STATE_TAB = "tatrak_main_tab"

/**
 * The list's side of a preview card becoming its chat ([PreviewHandOff]); [onCardGone] removes the card. Apart from
 * [ChatListFragment] so a FragmentManager test can drive it. It runs no pending transactions itself: that would start
 * the chat's postponed enter before its messages are laid out.
 */
internal class PreviewHandOffs(
    private val list: Fragment,
    private val containerId: Int,
    private val onCardGone: () -> Unit,
) : FragmentManager.OnBackStackChangedListener {
    private val fm get() = list.parentFragmentManager
    private val main = Handler(Looper.getMainLooper())
    /** From the card's tap until its chat is left or another fragment takes the container. */
    private var request: PreviewHandOff? = null

    /** The card was tapped; from now on any other fragment in the container ends this request. */
    fun begin(uuid: String): PreviewHandOff = PreviewHandOff(uuid).also { request = it }

    /** The pulse ended: opens the chat with [open], the row tap's call, if the request still stands. */
    fun open(handOff: PreviewHandOff, open: () -> Unit) {
        // posted: transactions already committed (a notification's chat) run first, and may end the request
        main.post {
            if (request !== handOff || !showsList()) return@post end(handOff)
            ChatFragment.previewHandOff = handOff
            try {
                open()
            } finally {
                // not taken (the classic screen opened): the next chat must not inherit it
                ChatFragment.previewHandOff = null
            }
            // posted after the open's own transaction: if nothing took the container, nothing will replace the card
            main.post { if (request === handOff && handOff.taker == null && showsList()) end(handOff) }
        }
    }

    /** The card goes, and with it the request. */
    fun end(handOff: PreviewHandOff) {
        handOff.ended = true
        if (request === handOff) request = null
        onCardGone()
    }

    /** The list's view is gone; a new one starts without a card. */
    fun reset() {
        request = null
    }

    // Another fragment took the container (a newer open, the classic screen), or the list is back after the card's
    // chat: Back while the chat waits for its messages, or during the list's exit, brings the same list view back
    // without onDestroyView, and the inert card would stay over it
    override fun onBackStackChanged() {
        val handOff = request ?: return
        val current = fm.findFragmentById(containerId)
        if (if (current === list) handOff.taker != null else current !== handOff.taker) end(handOff)
    }

    private fun showsList() = list.isAdded && fm.findFragmentById(containerId) === list
}

/** Local archive shared by the chat's menu and the list's selection actions. */
internal fun updateArchive(service: XmppConnectionService, conversations: List<Conversation>, archived: Boolean) {
    val time = if (archived) System.currentTimeMillis() else null
    for (conversation in conversations) {
        conversation.tatrakArchivedAt = time
        service.updateConversation(conversation)
    }
    service.updateConversationUi()
}

/** Walks back from the newest message, so a reply sent after it doesn't hide the new message. */
internal fun hasReceivedSince(messages: List<Message>, since: Long): Boolean {
    for (i in messages.indices.reversed()) {
        val m = messages[i]
        if (m.timeSent <= since) return false
        if (m.status == Message.STATUS_RECEIVED) return true
    }
    return false
}
