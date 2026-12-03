package am.cyberhayq.chat.ui.chatlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account

@Immutable
data class AccountConnection(val uuid: String, val label: String, val state: Account.State)

/**
 * Ordinary reconnecting: shown in the title only, so the chat list does not move. Not `!isError`:
 * the missing-permission states are no errors there, but wait for the user.
 */
internal val Account.State.isTransient: Boolean
    get() =
        when (this) {
            Account.State.OFFLINE,
            Account.State.CONNECTING,
            Account.State.ONLINE,
            Account.State.NO_INTERNET,
            Account.State.AIRPLANE_MODE,
            Account.State.REGISTRATION_SUCCESSFUL -> true
            else -> false
        }

/** State messages come from Account, as in the existing account screen; no inferred cause. */
@Composable
internal fun AccountConnections(connections: List<AccountConnection>, onAccount: (String) -> Unit) {
    if (connections.isEmpty()) return
    Column(Modifier.background(MaterialTheme.colorScheme.surface).heightIn(max = 144.dp).verticalScroll(rememberScrollState())) {
        connections.forEach { connection ->
            Text(
                stringResource(R.string.tatrak_account_connection, connection.label, stringResource(connection.state.readableId)),
                color = if (connection.state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.action_account),
                    onClick = { onAccount(connection.uuid) },
                ).padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
