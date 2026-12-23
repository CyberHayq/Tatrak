package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.ui.common.TatrakTopBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { TatrakTopBar(stringResource(R.string.tatrak_blog_post), onBack = onClose) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.tatrak_blog_publisher, publisher), style = MaterialTheme.typography.titleMedium)
            val choosingAmongAccounts = state.phase == PostViewModel.Phase.Confirm && state.readers.size > 1
            state.selected?.takeUnless { choosingAmongAccounts }?.let {
                Text(stringResource(R.string.tatrak_blog_reader, it.address), style = MaterialTheme.typography.bodyMedium)
            }
            when (following) {
                false -> Button(onClick = { onFollow(true) }) { Text(stringResource(R.string.tatrak_blog_follow)) }
                true -> OutlinedButton(onClick = { onFollow(false) }) { Text(stringResource(R.string.tatrak_blog_unfollow)) }
                null -> Unit
            }
            when (state.phase) {
                PostViewModel.Phase.Binding, PostViewModel.Phase.Loading -> CircularProgressIndicator()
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
                    is PostResult.Content -> {
                        result.title?.let { Text(it, style = MaterialTheme.typography.headlineSmall) }
                        result.body?.let { Text(it) }
                    }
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

private fun PostResult.Failure.message(): Int = when (this) {
    PostResult.Failure.Denied -> R.string.tatrak_blog_denied
    PostResult.Failure.Unavailable -> R.string.tatrak_blog_unavailable
    PostResult.Failure.Connection -> R.string.tatrak_blog_connection
    PostResult.Failure.Server -> R.string.tatrak_blog_server
    PostResult.Failure.Invalid -> R.string.tatrak_blog_invalid_response
    PostResult.Failure.Unsupported -> R.string.tatrak_blog_unsupported
}
