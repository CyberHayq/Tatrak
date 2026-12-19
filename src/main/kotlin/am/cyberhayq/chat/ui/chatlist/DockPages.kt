package am.cyberhayq.chat.ui.chatlist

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
