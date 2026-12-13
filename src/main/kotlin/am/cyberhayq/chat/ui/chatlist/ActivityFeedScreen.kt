package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.activity.ActivityStore
import am.cyberhayq.chat.ui.common.TatrakTopBar
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R

data class ActivityItem(
    val entry: ActivityStore.Entry,
    val account: String,
    val avatar: Bitmap?,
    val canAct: Boolean,
    val inRoster: Boolean = false,
    val joining: Boolean = false,
    @StringRes val error: Int? = null,
)

private enum class ActivityFilter(@StringRes val title: Int) {
    ALL(R.string.tatrak_tab_all),
    INVITATIONS(R.string.tatrak_activity_invitations),
    REQUESTS(R.string.tatrak_activity_contact_requests),
    ACCOUNTS(R.string.tatrak_activity_accounts),
}

@Composable
internal fun ActivityFeedScreen(
    connections: List<AccountConnection>,
    loaded: Boolean,
    onBack: () -> Unit,
    onAccount: (String) -> Unit,
    entries: List<ActivityItem> = emptyList(),
    onAccept: (ActivityStore.Entry) -> Unit = {},
    onReject: (ActivityStore.Entry) -> Unit = {},
    onDismiss: (ActivityStore.Entry) -> Unit = {},
) {
    BackHandler(onBack = onBack)
    SwipeGate { false }
    var filter by rememberSaveable { mutableStateOf(ActivityFilter.ALL) }
    val events = when (filter) {
        ActivityFilter.ALL -> entries
        ActivityFilter.INVITATIONS -> entries.filter { it.entry.invite() }
        ActivityFilter.REQUESTS -> entries.filterNot { it.entry.invite() }
        ActivityFilter.ACCOUNTS -> emptyList()
    }
    val accounts = if (filter == ActivityFilter.ALL || filter == ActivityFilter.ACCOUNTS) connections else emptyList()
    Scaffold(
        topBar = { TatrakTopBar(stringResource(R.string.tatrak_activity_title), onBack) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ActivityFilter.entries, key = { it.name }) { tab ->
                    FilterChip(tab == filter, { filter = tab }, { Text(stringResource(tab.title)) })
                }
            }
            LazyColumn {
                items(events, key = { it.entry.token() }) { item ->
                    ActivityRow(item, onAccept, onReject, onDismiss)
                    HorizontalDivider()
                }
                items(accounts, key = { it.uuid }) { connection ->
                    AccountConnectionRow(connection, onAccount)
                }
                if (loaded && events.isEmpty() && accounts.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.tatrak_activity_empty),
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(
    item: ActivityItem,
    onAccept: (ActivityStore.Entry) -> Unit,
    onReject: (ActivityStore.Entry) -> Unit,
    onDismiss: (ActivityStore.Entry) -> Unit,
) {
    val entry = item.entry
    val context = LocalContext.current
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (item.avatar != null) {
            ChatAvatar(item.avatar, online = false, size = 40.dp)
        } else {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(entry.author().toString().take(1).uppercase())
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (entry.invite()) R.string.tatrak_activity_invitation else R.string.tatrak_activity_contact_request),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(styledAddress(context, entry.author()))
            if (entry.invite()) {
                Text(styledAddress(context, entry.address()))
                if (entry.source() != null) {
                    Text(
                        stringResource(R.string.tatrak_activity_room_source),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (!entry.note().isNullOrEmpty()) Text(entry.note())
            if (item.account.isNotEmpty()) Text(item.account, style = MaterialTheme.typography.bodySmall)
            if (!entry.invite() && !item.canAct) {
                Text(stringResource(R.string.tatrak_activity_wait_subscription), style = MaterialTheme.typography.bodySmall)
            }
            if (item.joining) {
                Text(stringResource(R.string.joining_conference), style = MaterialTheme.typography.bodySmall)
            } else {
                item.error?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                Row {
                    val accept = when {
                        entry.invite() -> R.string.join
                        item.inRoster -> R.string.allow
                        else -> R.string.add_back
                    }
                    TextButton({ onAccept(entry) }, enabled = item.canAct) { Text(stringResource(accept)) }
                    if (entry.invite() || !item.canAct) {
                        TextButton({ onDismiss(entry) }) { Text(stringResource(R.string.tatrak_activity_dismiss)) }
                    } else {
                        TextButton({ onReject(entry) }) { Text(stringResource(R.string.reject_request)) }
                    }
                }
            }
        }
    }
}
