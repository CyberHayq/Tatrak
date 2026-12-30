package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.fadesIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R

@Composable
internal fun PostScreen(
    publisher: String,
    state: PostViewModel.State,
    onSelect: (String) -> Unit,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    following: Boolean? = null,
    onFollow: (Boolean) -> Unit = {},
    alerts: Boolean? = null,
    onAlerts: (Boolean?) -> Unit = {},
    onAuthor: () -> Unit = {},
    menu: @Composable RowScope.() -> Unit = {},
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { TatrakTopBar(stringResource(R.string.tatrak_blog_post), onBack = onClose, actions = menu) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.tatrak_blog_publisher, publisher), style = MaterialTheme.typography.titleMedium)
            // Only once the account to read with is settled: the list reads under it at once.
            if (state.selected != null && state.phase in AUTHOR_PHASES) {
                TextButton(onClick = onAuthor) { Text(stringResource(R.string.tatrak_blog_author_posts)) }
            }
            val choosingAmongAccounts = state.phase == PostViewModel.Phase.Confirm && state.readers.size > 1
            state.selected?.takeUnless { choosingAmongAccounts }?.let {
                Text(stringResource(R.string.tatrak_blog_reader, it.address), style = MaterialTheme.typography.bodyMedium)
            }
            when (following) {
                false -> Button(onClick = { onFollow(true) }) { Text(stringResource(R.string.tatrak_blog_follow)) }
                true -> Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { onFollow(false) }) { Text(stringResource(R.string.tatrak_blog_unfollow)) }
                    AlertsMenu(alerts, onAlerts)
                }
                null -> Unit
            }
            when (state.phase) {
                PostViewModel.Phase.Binding, PostViewModel.Phase.Loading ->
                    state.copy?.let { PostText(it, state.selected?.uuid) } ?: CircularProgressIndicator(Modifier.fadesIn(false))
                PostViewModel.Phase.Confirm -> {
                    Text(stringResource(R.string.tatrak_blog_confirm))
                    if (choosingAmongAccounts || state.selected == null) {
                        Column(Modifier.selectableGroup()) {
                            for (reader in state.readers) {
                                val selected = reader.uuid == state.selected?.uuid
                                Row(
                                    Modifier.fillMaxWidth()
                                        .selectable(selected, role = Role.RadioButton) { onSelect(reader.uuid) }
                                        .padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = selected, onClick = null)
                                    Text(reader.address)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpen, enabled = state.selected != null) {
                            Text(stringResource(R.string.tatrak_blog_open))
                        }
                        TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
                    }
                }
                PostViewModel.Phase.NoAccounts -> Text(stringResource(R.string.tatrak_blog_no_accounts))
                PostViewModel.Phase.AccountUnavailable -> Text(stringResource(R.string.tatrak_blog_reader_unavailable))
                PostViewModel.Phase.Offline -> Text(stringResource(R.string.tatrak_blog_offline))
                PostViewModel.Phase.Result -> when (val result = state.result) {
                    is PostResult.Content -> PostText(result, state.selected?.uuid)
                    is PostResult.Failure -> Text(stringResource(result.message()))
                    null -> Unit
                }
            }
            if (state.phase == PostViewModel.Phase.Offline || state.result == PostResult.Failure.Connection) {
                Button(onClick = onRetry) { Text(stringResource(R.string.tatrak_blog_retry)) }
            }
        }
    }
}

/** The bell beside Unfollow: whether the author's new posts notify; null follows the global switch. */
@Composable
private fun AlertsMenu(alerts: Boolean?, onAlerts: (Boolean?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_notifications_24dp), stringResource(R.string.tatrak_blog_alerts_author))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((choice, label) in ALERTS_CHOICES) {
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    modifier = Modifier.semantics { selected = choice == alerts },
                    trailingIcon = if (choice == alerts) {
                        { Icon(painterResource(R.drawable.ic_check_24dp), null) }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        onAlerts(choice)
                    },
                )
            }
        }
    }
}

@Composable
private fun PostText(post: PostResult.Content, account: String?) {
    post.title?.let { Text(it, style = MaterialTheme.typography.headlineSmall) }
    PostBody(post, account)
    if (post.edited) Text(stringResource(R.string.tatrak_blog_edited), style = MaterialTheme.typography.bodySmall)
}

private val AUTHOR_PHASES = setOf(PostViewModel.Phase.Loading, PostViewModel.Phase.Result, PostViewModel.Phase.Offline)

private val ALERTS_CHOICES = listOf(
    true to R.string.tatrak_blog_alerts_on,
    false to R.string.tatrak_blog_alerts_off,
    null to R.string.tatrak_blog_alerts_global,
)

private fun PostResult.Failure.message(): Int = when (this) {
    PostResult.Failure.Denied -> R.string.tatrak_blog_denied
    PostResult.Failure.Unavailable -> R.string.tatrak_blog_unavailable
    PostResult.Failure.Connection -> R.string.tatrak_blog_connection
    PostResult.Failure.Server -> R.string.tatrak_blog_server
    PostResult.Failure.Invalid -> R.string.tatrak_blog_invalid_response
    PostResult.Failure.Unsupported -> R.string.tatrak_blog_unsupported
}
