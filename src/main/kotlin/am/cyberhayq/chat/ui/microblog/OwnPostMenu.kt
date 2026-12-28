package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogDrafts
import am.cyberhayq.chat.microblog.BlogOperations
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import eu.siacs.conversations.R
import kotlinx.coroutines.launch

/** Edit and Delete for a post of [account]'s own blog, shown as [text]. */
@Composable
internal fun OwnPostMenu(operations: BlogOperations, account: String, item: String, text: PostResult.Content) {
    val context = LocalContext.current
    val key = BlogOperations.Key(account, BlogDrafts.slot(item))
    var open by remember { mutableStateOf(false) }
    // The version the question is about, whatever the list shows by the time it is answered.
    var deleting by remember { mutableStateOf<PostResult.Content?>(null) }
    val scope = rememberCoroutineScope()
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.tatrak_ic_more_vert_24dp), stringResource(R.string.tatrak_blog_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.edit)) }, onClick = {
                open = false
                context.startActivity(ComposeActivity.intent(context, account, item))
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                open = false
                // The question has to tell of an unsent edit.
                scope.launch {
                    if (operations.load(key)) deleting = text
                    else Toast.makeText(context, R.string.tatrak_blog_draft_failed, Toast.LENGTH_LONG).show()
                }
            })
        }
    }
    // A section of Blogs beside the open one is not resumed: its question waits until it is open.
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
    val asked = operations.phase(key) as? BlogOperations.Phase.Confirm
    (asked?.fresh ?: deleting)?.takeIf { resumed }?.let { shown ->
        // As drawn in the question: the answer covers no other draft.
        val draft = operations.draft(key)
        // A text without the version it edits is the author's too.
        val unsent = draft != null && (draft.base != null || draft.title.isNotEmpty() || draft.body.isNotEmpty())
        fun close() {
            deleting = null
            if (asked != null) operations.opened(key)
        }
        AlertDialog(
            onDismissRequest = ::close,
            title = { Text(stringResource(R.string.tatrak_blog_delete_question)) },
            text = if (asked == null && !unsent) null else {
                {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (asked != null) {
                            if (asked.changed) Text(stringResource(R.string.tatrak_blog_changed_elsewhere))
                            shown.title?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) }
                            shown.body?.let { Text(it, maxLines = 6, overflow = TextOverflow.Ellipsis) }
                        }
                        if (unsent) Text(stringResource(R.string.tatrak_blog_delete_unsent))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    close()
                    operations.delete(key, shown, draft, asked)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
