package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogOperations
import am.cyberhayq.chat.microblog.BlogOperations.Phase
import am.cyberhayq.chat.microblog.BlogPublisher
import am.cyberhayq.chat.microblog.BlogPublisher.Settings
import am.cyberhayq.chat.ui.common.TatrakTopBar
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R

@Composable
internal fun ComposeScreen(model: ComposeViewModel) {
    BackHandler(onBack = model::leave)
    val row = model.row
    val phase = model.phase
    val working = phase == Phase.Working
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TatrakTopBar(stringResource(if (model.isNew) R.string.tatrak_blog_compose else R.string.tatrak_blog_post), onBack = model::leave)
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            model.problem?.let {
                Notice(it)
                if (it !in listOf(R.string.tatrak_blog_formatting, R.string.tatrak_blog_too_large, R.string.tatrak_blog_waiting)) {
                    Button(onClick = model::load) { Text(stringResource(R.string.tatrak_blog_retry)) }
                }
                return@Column
            }
            if (!model.loaded) {
                Notice(R.string.please_wait)
                return@Column
            }
            OutlinedTextField(
                model.title, { model.write(title = it) }, Modifier.fillMaxWidth(), enabled = model.editable,
                label = { Text(stringResource(R.string.tatrak_blog_compose_title)) }, singleLine = true,
            )
            OutlinedTextField(
                model.body, { model.write(body = it) }, Modifier.fillMaxWidth(), enabled = model.editable,
                label = { Text(stringResource(R.string.tatrak_blog_compose_text)) }, minLines = 6,
            )
            val left = model.bytesLeft
            Text(
                pluralStringResource(R.plurals.tatrak_blog_bytes_left, left, left),
                color = if (left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Audience(model)
            val shown = model.shownAudience
            val unresolved = row?.opState == BlogOperations.UNRESOLVED && !working
            if (model.saveFailed) Notice(R.string.tatrak_blog_draft_failed)
            when {
                working -> Notice(R.string.please_wait)
                phase == Phase.Waiting -> Notice(R.string.tatrak_blog_waiting)
                phase is Phase.Stopped -> Notice(phase.reason)
                model.settings == Settings.Failed -> Notice(R.string.tatrak_blog_config_failed)
            }
            if (unresolved) Notice(R.string.tatrak_blog_unresolved)
            if (row?.opState == BlogOperations.CONFLICT) Notice(R.string.tatrak_blog_changed_elsewhere)
            if (row?.opState == BlogOperations.PAUSED) Notice(R.string.tatrak_blog_deleted_elsewhere)
            val fits = model.editable && left >= 0 && model.body.isNotBlank()
            when {
                working || phase == Phase.Waiting -> Unit
                unresolved && phase == Phase.Resend -> Button(onClick = { model.sendAgain(shown) }) { Text(stringResource(R.string.tatrak_blog_send_again)) }
                unresolved -> Button(onClick = model::check) { Text(stringResource(R.string.tatrak_blog_check_again)) }
                row?.opState == BlogOperations.CONFLICT && row.op != BlogOperations.CREATE -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = model::editNewer, enabled = model.editable) { Text(stringResource(R.string.tatrak_blog_edit_newer)) }
                    TextButton(onClick = model::leave) { Text(stringResource(R.string.cancel)) }
                }
                row?.opState != null -> Button(onClick = { model.publishAsNew(shown) }, enabled = fits) { Text(stringResource(R.string.tatrak_blog_publish_new)) }
                else -> Button(onClick = { model.publish(shown) }, enabled = fits) { Text(stringResource(R.string.tatrak_blog_publish)) }
            }
            // Not while the outcome is unknown: the post may be on the server.
            if (row != null && !working && (!unresolved || phase == Phase.Resend)) {
                TextButton(onClick = { model.discarding = true }, enabled = unresolved || model.editable) { Text(stringResource(R.string.tatrak_folder_discard)) }
            }
        }
    }
    if (phase is Phase.Limit) LimitDialog(phase, model)
    if (model.discarding) AlertDialog(
        onDismissRequest = { model.discarding = false },
        title = { Text(stringResource(R.string.tatrak_blog_discard_question)) },
        confirmButton = {
            TextButton(onClick = model::discard) { Text(stringResource(R.string.tatrak_folder_discard)) }
        },
        dismissButton = { TextButton(onClick = { model.discarding = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Notice(@StringRes text: Int) = Text(stringResource(text), Modifier.semantics { liveRegion = LiveRegionMode.Polite })

/** Who can read the post: a choice only while the blog does not exist. */
@Composable
private fun Audience(model: ComposeViewModel) {
    val label = when (model.shownAudience) {
        BlogPublisher.EVERYONE -> R.string.tatrak_blog_audience_open
        BlogPublisher.CONTACTS -> R.string.tatrak_blog_audience_contacts
        null -> return
        else -> return Notice(R.string.tatrak_blog_audience_later)
    }
    val line = stringResource(R.string.tatrak_blog_audience, stringResource(label))
    if (model.settings != Settings.Missing) return Text(line)
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = model.editable) { Text(line) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((audience, name) in listOf(
                BlogPublisher.CONTACTS to R.string.tatrak_blog_audience_contacts,
                BlogPublisher.EVERYONE to R.string.tatrak_blog_audience_open,
            )) DropdownMenuItem(text = { Text(stringResource(name)) }, onClick = {
                open = false
                model.choose(audience)
            })
        }
    }
}

@Composable
private fun LimitDialog(phase: Phase.Limit, model: ComposeViewModel) = AlertDialog(
    onDismissRequest = model::decline,
    text = {
        Text(
            when (val limit = phase.limit) {
                null -> stringResource(R.string.tatrak_blog_limit_unknown)
                1 -> stringResource(R.string.tatrak_blog_limit_one)
                else -> pluralStringResource(R.plurals.tatrak_blog_limit, limit, limit)
            },
        )
    },
    confirmButton = { TextButton(onClick = model::accept) { Text(stringResource(R.string.tatrak_blog_publish_anyway)) } },
    dismissButton = {
        Row {
            if (phase.raisable) TextButton(onClick = model::raise) { Text(stringResource(R.string.tatrak_blog_limit_raise)) }
            TextButton(onClick = model::decline) { Text(stringResource(R.string.cancel)) }
        }
    },
)
