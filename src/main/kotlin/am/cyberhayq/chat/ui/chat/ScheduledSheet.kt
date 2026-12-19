package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.scheduled.ScheduledDispatcher
import am.cyberhayq.chat.scheduled.ScheduledStore
import am.cyberhayq.chat.scheduled.ScheduledStore.BlockReason
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R
import eu.siacs.conversations.services.XmppConnectionService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The chat's scheduled messages from the dispatcher's memory. Empty before the restore: the dispatcher loads them after
 * it, and a service that never restores (a test's) gets no dispatcher started for it.
 */
internal fun scheduledFor(service: XmppConnectionService, conversation: String): List<ScheduledStore.Row> =
    if (service.restoredFromDatabaseLatch.count == 0L) ScheduledDispatcher.get(service).store.forConversation(conversation) else emptyList()

/** The scheduled panel's sheet: each message's time and text, with Send now, Change time and Delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduledSheet(rows: List<ScheduledStore.Row>, actions: ChatActions, onDismiss: () -> Unit) {
    // the last row deleted or sent: nothing left to show (Signal #14138)
    LaunchedEffect(rows.isEmpty()) { if (rows.isEmpty()) onDismiss() }
    if (rows.isEmpty()) return
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ScheduledSheetContent(rows, actions, Modifier.navigationBarsPadding())
    }
}

@Composable
internal fun ScheduledSheetContent(rows: List<ScheduledStore.Row>, actions: ChatActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
        Text(
            stringResource(R.string.tatrak_scheduled_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        )
        rows.forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ScheduledRow(row, actions)
        }
    }
}

@Composable
private fun ScheduledRow(row: ScheduledStore.Row, actions: ChatActions) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var expanded by rememberSaveable(row.uuid) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(
            scheduledTime(context, locale, row.due),
            color = colors.primary,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        blockText(row)?.let {
            Text(it, color = colors.error, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        }
        Text(
            row.body,
            color = colors.onSurface,
            fontSize = 15.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (row.state == ScheduledStore.SENDING) {
            Text(
                stringResource(R.string.tatrak_scheduled_sending),
                color = colors.onSurfaceVariant,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            return@Column
        }
        Row(Modifier.padding(horizontal = 8.dp)) {
            TextButton(onClick = { actions.sendScheduledNow(row) }) { Text(stringResource(R.string.tatrak_scheduled_send_now)) }
            TextButton(onClick = { actions.changeScheduledTime(row) }) { Text(stringResource(R.string.tatrak_scheduled_change_time)) }
            TextButton(onClick = { actions.deleteScheduled(row) }) {
                Text(stringResource(R.string.tatrak_delete), color = colors.error)
            }
        }
    }
}

@Composable
internal fun blockText(row: ScheduledStore.Row): String? {
    if (row.state != ScheduledStore.BLOCKED) return null
    val text =
        when (row.reason) {
            BlockReason.UNAVAILABLE -> R.string.tatrak_scheduled_reason_unavailable
            BlockReason.ENCRYPTION_CHANGED -> R.string.tatrak_scheduled_reason_encryption
            BlockReason.CHAT_CHANGED -> R.string.tatrak_scheduled_reason_chat
            BlockReason.TRUST_NEEDED -> R.string.tatrak_scheduled_reason_trust
            BlockReason.NETWORK_WAIT_RAN_OUT -> R.string.tatrak_scheduled_reason_network
            BlockReason.NOT_PARTICIPANT -> R.string.tatrak_scheduled_reason_participant
            else -> R.string.tatrak_scheduled_reason_unclear
        }
    return stringResource(text)
}

/** Date and time to the minute in the device locale and 12/24-hour setting; the year only when it is not this one. */
internal fun scheduledTime(context: Context, locale: Locale, epochMs: Long): String {
    val year = if (java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault()).year == java.time.LocalDate.now().year) "" else "y"
    val time = if (DateFormat.is24HourFormat(context)) "Hmm" else "hmma"
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "${year}dMMM$time"), locale).format(Date(epochMs))
}
