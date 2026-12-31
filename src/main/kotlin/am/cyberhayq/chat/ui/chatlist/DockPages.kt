package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.accounts.AccountEntry
import am.cyberhayq.chat.ui.accounts.color
import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.ui.common.ScrollToTopOn
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.TopBarSearch
import am.cyberhayq.chat.ui.settings.SettingsHomeScreen
import am.cyberhayq.chat.ui.settings.SettingsRow
import am.cyberhayq.chat.ui.settings.SettingsSearchEntry
import am.cyberhayq.chat.ui.settings.SettingsSearchable
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import am.cyberhayq.chat.ui.theme.groupedBackground
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.UIHelper
import am.cyberhayq.chat.ui.settings.AccountHeader as HeaderRow

/** The chat list's account as the settings header draws it, coloured by name as `settingsAccount` does. */
internal fun AccountHeader.headerRow() = HeaderRow(name, address, avatar, UIHelper.getColorForName(name), all)

/**
 * The dock's Settings page: the settings home's rows under the chat list's account, as Telegram's Settings tab. A row
 * opens its page in `SettingsActivity`; [sections] are re-read on resume, as the settings home re-reads the language.
 */
@Composable
fun SettingsPage(
    account: AccountHeader?,
    onAccount: () -> Unit,
    sections: () -> List<List<SettingsRow>>,
    dock: @Composable (BarBackdrop?) -> Unit,
    scrollToTop: Int = 0,
    /** The classic bar's Profile: [menuSections] above the settings, with [onToggleTheme]'s button and the version. */
    menu: List<List<SettingsRow>> = emptyList(),
    onToggleTheme: (() -> Unit)? = null,
    /** What the bar's search finds, built from [sections]. */
    searchIndex: (List<List<SettingsRow>>) -> List<SettingsSearchEntry> = { emptyList() },
) {
    var rows by remember { mutableStateOf(sections()) }
    LifecycleResumeEffect(Unit) {
        rows = sections()
        onPauseOrDispose {}
    }
    val list = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val closeSearch = { query = null }
    BackHandler(enabled = query != null, onBack = closeSearch)
    val focus = LocalFocusManager.current
    TatrakScaffold(
        topBar = {
            TatrakTopBar(
                title = stringResource(R.string.title_activity_settings),
                onBack = if (query == null) null else closeSearch,
                search = query?.let { TopBarSearch(it, stringResource(R.string.search), { text -> query = text }, onDone = focus::clearFocus) },
            ) {
                if (query == null) {
                    IconButton({ query = "" }) { Icon(painterResource(R.drawable.ic_search_24dp), stringResource(R.string.search)) }
                    ThemeButton(onToggleTheme)
                }
            }
        },
        bottomBar = dock,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.groupedBackground),
    ) { top ->
        SettingsSearchable(query, rows, searchIndex, top, scrollToTop) {
            ScrollToTopOn(scrollToTop, list)
            SettingsHomeScreen(account?.headerRow(), onAccount, menu + rows, top = top, list = list, footer = if (menu.isEmpty()) null else appVersion())
        }
    }
}

/**
 * The dock's My profile page: [account] with [profile]'s connection line, as the Accounts screen shows it, and one
 * action. With a [profile] it is "Edit account" ([onEdit], the account screen); without (several accounts on "All
 * accounts", or none) it is "Choose account" ([onAll], the account list) under an "All accounts" header. The header does the same as the action. Until
 * the chat list is [loaded] the header is a blank placeholder. [menu] ([menuSections]) follows, [onToggleTheme] is the bar's
 * day / night button.
 */
@Composable
fun ProfilePage(
    account: AccountHeader?,
    profile: AccountEntry?,
    onEdit: () -> Unit,
    onAll: () -> Unit,
    dock: @Composable (BarBackdrop?) -> Unit,
    scrollToTop: Int = 0,
    loaded: Boolean = true,
    menu: List<List<SettingsRow>> = emptyList(),
    onToggleTheme: (() -> Unit)? = null,
) {
    val action = if (profile != null) onEdit else onAll
    val row =
        if (profile != null) SettingsRow(R.drawable.ic_edit_24dp, stringResource(R.string.tatrak_edit_account), null, Color(0xFF3E88F7), onClick = onEdit)
        else SettingsRow(R.drawable.ic_group_24dp, stringResource(R.string.tatrak_choose_account), null, Color(0xFF8E8E93), onClick = onAll)
    val list = rememberLazyListState()
    ScrollToTopOn(scrollToTop, list)
    TatrakScaffold(
        topBar = { TatrakTopBar(title = stringResource(R.string.tatrak_my_profile), onBack = null) { ThemeButton(onToggleTheme) } },
        bottomBar = dock,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.groupedBackground),
    ) { top ->
        SettingsHomeScreen(
            // no account at all: "All accounts", as the action
            account?.headerRow() ?: if (loaded) HeaderRow("", "", null, 0, all = true) else null,
            action,
            listOf(listOf(row)) + menu,
            top = top,
            list = list,
            status = profile?.status,
            statusColor = profile?.statusKind?.color() ?: Color.Unspecified,
            footer = if (menu.isEmpty()) null else appVersion(),
        )
    }
}

/**
 * The main menu's entries, for the side menu and, where a bottom bar replaces it, for the Profile page. What the bar holds
 * ([docked], empty without one) is left out (owner, 2026-12-08), and Settings where the classic bar's Profile is Settings.
 */
@Composable
internal fun menuSections(
    actions: ChatListActions,
    docked: List<MainTab>,
    onArchive: (() -> Unit)?,
    canInvite: Boolean,
    onOpenActivity: (() -> Unit)?,
    blogUnread: Int,
): List<List<SettingsRow>> {
    @Composable
    fun row(icon: Int, title: Int, tint: Long, badge: Int = 0, onClick: () -> Unit) =
        SettingsRow(icon, stringResource(title), null, Color(tint), badge, onClick)
    return listOf(
        listOfNotNull(
            // without the new chat button the menu is the way to groups and channels
            if (!NewChatFab.remember()) row(R.drawable.ic_edit_24dp, R.string.tatrak_new_chat, 0xFF3E88F7, onClick = actions::newChat) else null,
            if (MainTab.CONTACTS !in docked) row(R.drawable.ic_contacts_24dp, R.string.contacts, 0xFFF0A030, onClick = actions::openContacts) else null,
            if (onOpenActivity != null && MainTab.ACTIVITY !in docked) row(R.drawable.ic_notifications_none_24dp, R.string.tatrak_activity_title, 0xFFEB5545, onClick = onOpenActivity) else null,
            if (onArchive != null) row(R.drawable.ic_archive_24dp, R.string.tatrak_archive, 0xFF8E8E93, onClick = onArchive) else null,
            if (MainTab.CALLS !in docked) row(R.drawable.ic_call_24dp, R.string.tatrak_calls, 0xFF5BB45B, onClick = actions::openCalls) else null,
            if (MainTab.MEDIA !in docked) row(R.drawable.ic_image_24dp, R.string.tatrak_media_tab_media, 0xFF2CB4C5, onClick = actions::openMedia) else null,
            if (Blogs.enabled && MainTab.BLOGS !in docked) row(R.drawable.ic_description_24dp, R.string.tatrak_blogs, 0xFFE57A3C, blogUnread, actions::openBlogs) else null,
            if (MainTab.SAVED !in docked) row(R.drawable.tatrak_ic_bookmark_24dp, R.string.tatrak_saved_messages, 0xFF4AA6E0, onClick = actions::openSavedMessages) else null,
        ),
        listOfNotNull(
            row(R.drawable.ic_person_24dp, R.string.action_accounts, 0xFFA36CD9, onClick = actions::manageAccounts),
            row(R.drawable.ic_qr_code_scanner_24dp, R.string.scan_qr_code, 0xFF7C6CEB, onClick = actions::scanQrCode),
            if (canInvite) row(R.drawable.ic_join_24dp, R.string.server_invite, 0xFF34A853, onClick = actions::inviteToServer) else null,
        ),
        listOfNotNull(
            if (MainTab.SETTINGS !in docked && (LocalFloatingBars.current || MainTab.PROFILE !in docked)) {
                row(R.drawable.ic_settings_24dp, R.string.action_settings, 0xFF8E8E93, onClick = actions::openSettings)
            } else null,
        ),
    ).filter { it.isNotEmpty() }
}

/** The app's name and version, the menu's last line. */
@Composable
internal fun appVersion(): String {
    val context = LocalContext.current
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    return stringResource(R.string.app_name) + if (version.isEmpty()) "" else " $version"
}

/** Day / night in one tap; nothing without [onClick]. */
@Composable
private fun ThemeButton(onClick: (() -> Unit)?) {
    if (onClick == null) return
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    IconButton(onClick) {
        Icon(
            painterResource(if (dark) R.drawable.tatrak_ic_light_mode_24dp else R.drawable.ic_dark_mode_24dp),
            contentDescription = stringResource(R.string.tatrak_drawer_toggle_theme),
        )
    }
}
