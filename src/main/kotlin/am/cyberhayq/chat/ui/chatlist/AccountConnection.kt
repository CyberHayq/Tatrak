package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.common.ChangeVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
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

/**
 * The rows for [statuses]. A failing account alternates between its error and the next attempt: the
 * [previous] row stays through the attempt, so the list does not move each time. With no internet
 * or in airplane mode the old error is no longer the reason, and the row goes.
 */
internal fun connectionProblems(statuses: List<AccountConnection>, previous: List<AccountConnection>): List<AccountConnection> =
    statuses.mapNotNull { now ->
        when {
            !now.state.isTransient -> now
            now.state == Account.State.CONNECTING || now.state == Account.State.OFFLINE ->
                previous.firstOrNull { it.uuid == now.uuid }?.copy(label = now.label)
            else -> null
        }
    }

/** State messages come from Account, as in the existing account screen; no inferred cause. */
@Composable
internal fun AccountConnections(connections: List<AccountConnection>, onAccount: (String) -> Unit, modifier: Modifier = Modifier) {
    ChangeVisibility(connections.takeIf { it.isNotEmpty() }, modifier) { shown ->
        Column(Modifier.heightIn(max = 144.dp).verticalScroll(rememberScrollState())) {
            shown.forEach { connection -> AccountConnectionRow(connection, onAccount) }
        }
    }
}

@Composable
internal fun AccountConnectionRow(connection: AccountConnection, onAccount: (String) -> Unit) {
    Text(
        stringResource(R.string.tatrak_account_connection, connection.label, stringResource(connection.state.readableId)),
        color = if (connection.state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().clickable(
            role = Role.Button,
            onClickLabel = stringResource(R.string.action_account),
            onClick = { onAccount(connection.uuid) },
        ).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp).wrapContentHeight(),
    )
}
