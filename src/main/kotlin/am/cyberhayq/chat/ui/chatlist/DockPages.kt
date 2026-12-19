package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.accounts.AccountEntry
import am.cyberhayq.chat.ui.accounts.color
import am.cyberhayq.chat.ui.common.ScrollToTopOn
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.settings.SettingsHomeScreen
import am.cyberhayq.chat.ui.settings.SettingsRow
import am.cyberhayq.chat.ui.theme.BarBackdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
) {
    var rows by remember { mutableStateOf(sections()) }
    LifecycleResumeEffect(Unit) {
        rows = sections()
        onPauseOrDispose {}
    }
    val list = rememberLazyListState()
    ScrollToTopOn(scrollToTop, list)
    TatrakScaffold(
        topBar = { TatrakTopBar(title = stringResource(R.string.title_activity_settings), onBack = null) },
        bottomBar = dock,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.groupedBackground),
    ) { top ->
        SettingsHomeScreen(account?.headerRow(), onAccount, rows, top = top, list = list)
    }
}

/**
 * The dock's My profile page: [account] with [profile]'s connection line, as the Accounts screen shows it, and one
 * action. With a [profile] it is "Edit account" ([onEdit], the account screen); without (several accounts on "All
 * accounts", or none) it is "Choose account" ([onAll], the account list) under an "All accounts" header. The header does the same as the action. Until
 * the chat list is [loaded] the header is a blank placeholder.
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
) {
    val action = if (profile != null) onEdit else onAll
    val row =
        if (profile != null) SettingsRow(R.drawable.ic_edit_24dp, stringResource(R.string.tatrak_edit_account), null, Color(0xFF3E88F7), onEdit)
        else SettingsRow(R.drawable.ic_group_24dp, stringResource(R.string.tatrak_choose_account), null, Color(0xFF8E8E93), onAll)
    val list = rememberLazyListState()
    ScrollToTopOn(scrollToTop, list)
    TatrakScaffold(
        topBar = { TatrakTopBar(title = stringResource(R.string.tatrak_my_profile), onBack = null) },
        bottomBar = dock,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.groupedBackground),
    ) { top ->
        SettingsHomeScreen(
            // no account at all: "All accounts", as the action
            account?.headerRow() ?: if (loaded) HeaderRow("", "", null, 0, all = true) else null,
            action,
            listOf(listOf(row)),
            top = top,
            list = list,
            status = profile?.status,
            statusColor = profile?.statusKind?.color() ?: Color.Unspecified,
        )
    }
}
