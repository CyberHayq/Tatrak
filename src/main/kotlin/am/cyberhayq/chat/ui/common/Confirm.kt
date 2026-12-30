@file:JvmName("Confirm")

package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.scheduled.ScheduledDispatcher
import am.cyberhayq.chat.ui.chatlist.ChatFolders
import android.app.Activity
import android.content.Context
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.services.XmppConnectionService
import java.io.File
import java.util.concurrent.Callable

/** A destructive action's question: [text] says what will happen; [action] runs only on [button]. */
fun confirmAction(
    context: Context,
    title: CharSequence?,
    text: CharSequence,
    @StringRes button: Int,
    action: Runnable,
): AlertDialog =
    MaterialAlertDialogBuilder(context)
        .setTitle(title)
        .setMessage(text)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(button) { _, _ -> action.run() }
        .show()

/**
 * [confirmAction] for the chat list's and the profile's "Delete chat" / "Leave group": with [scheduled] scheduled
 * messages it adds the unticked "Also delete N scheduled messages", whose state [action] gets.
 */
fun confirmDeleteChat(
    context: Context,
    title: CharSequence?,
    text: CharSequence,
    @StringRes button: Int,
    scheduled: Int,
    action: (deleteScheduled: Boolean) -> Unit,
): AlertDialog {
    if (scheduled == 0) return confirmAction(context, title, text, button) { action(false) }
    val content = LayoutInflater.from(context).inflate(R.layout.tatrak_dialog_checkbox, null)
    val also = content.findViewById<CheckBox>(R.id.tatrak_checkbox)
    also.text = context.resources.getQuantityString(R.plurals.tatrak_scheduled_also_delete, scheduled, scheduled)
    return MaterialAlertDialogBuilder(context)
        .setTitle(title)
        .setMessage(text)
        .setView(content)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(button) { _, _ -> action(also.isChecked) }
        .show()
}

/**
 * ConversationFragment.clearHistoryDialog for the chat and the profile: the same calls in the same
 * order; [onDone] gets whether the chat was closed (left, for a group) as well. The title names [c];
 * the confirmation does nothing once [stillShown] says the host shows another chat. [ticked]: the checkbox at first.
 * With [scheduled] scheduled messages a second, unticked checkbox deletes them too, after the other calls.
 */
fun confirmClearHistory(
    activity: Activity,
    c: Conversation,
    service: () -> XmppConnectionService?,
    stillShown: () -> Boolean = { true },
    ticked: Boolean = false,
    scheduled: Int = 0,
    onDone: (closed: Boolean) -> Unit,
): AlertDialog {
    val content = activity.layoutInflater.inflate(R.layout.tatrak_dialog_checkbox, null)
    val close = content.findViewById<CheckBox>(R.id.tatrak_checkbox)
    close.setText(
        if (c.mode == Conversation.MODE_MULTI) R.string.tatrak_clear_history_leave_group
        else R.string.tatrak_clear_history_close_chat
    )
    close.isChecked = ticked
    // shortcut: not kept across a recreation (it comes back unticked, the safe side); keep it like [ticked] if missed
    val also =
        if (scheduled == 0) null
        else
            activity.layoutInflater.inflate(R.layout.tatrak_dialog_checkbox, null).findViewById<CheckBox>(R.id.tatrak_checkbox).apply {
                // [clearHistoryTicked] finds the first box by its id
                id = View.generateViewId()
                text = activity.resources.getQuantityString(R.plurals.tatrak_scheduled_also_delete, scheduled, scheduled)
            }
    val view =
        if (also == null) content
        else LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(content)
            addView(also.parent as View)
        }
    return MaterialAlertDialogBuilder(activity)
        .setTitle(activity.getString(R.string.tatrak_clear_history_of, c.name))
        .setMessage(R.string.tatrak_clear_history_explained)
        .setView(view)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.tatrak_delete) { _, _ ->
            if (!stillShown()) return@setPositiveButton
            val s = service() ?: return@setPositiveButton
            s.clearConversationHistory(c)
            if (close.isChecked) {
                c.tatrakArchivedAt = null // started again later, it must not come back into the archive
                s.archiveConversation(c)
                // closed like the list's Delete: it leaves its folders (issue #14)
                ChatFolders.removeChats(activity, listOf(c.uuid))
            }
            if (also?.isChecked == true) ScheduledDispatcher.get(s).deleteForConversation(c.uuid)
            onDone(close.isChecked)
        }
        .show()
}

/** The checkbox of an open [confirmClearHistory], for its host's saved state; null when it is not open. */
fun clearHistoryTicked(dialog: AlertDialog?): Boolean? =
    dialog?.takeIf { it.isShowing }?.findViewById<CheckBox>(R.id.tatrak_checkbox)?.isChecked

/** The text of the chat list's and the profile's "Delete chat" / "Leave group" (archiveConversation). */
fun deleteChatTitle(context: Context, name: String, isGroup: Boolean): String =
    context.getString(if (isGroup) R.string.tatrak_leave_group_title else R.string.tatrak_delete_chat_with, name)

fun deleteChatText(context: Context, name: String, isGroup: Boolean): String =
    if (isGroup) context.getString(R.string.tatrak_leave_group_explained)
    else context.getString(R.string.tatrak_delete_chat_explained, name)

/** "Delete file" for [files] files that [others] more messages show: FileBackend deletes them there too. */
fun deleteFilesText(context: Context, files: Int, others: Int): String {
    val r = context.resources
    val also =
        if (others == 0) null
        else r.getQuantityString(if (files == 1) R.plurals.tatrak_delete_file_also else R.plurals.tatrak_delete_files_also, others, others)
    return listOfNotNull(
            r.getQuantityString(R.plurals.tatrak_delete_files_local, files, files),
            also,
            context.getString(R.string.tatrak_delete_file_copies),
        )
        .joinToString(" ")
}

/** MediaBrowserActivity's delete: counts the other messages that show these files first, like ChatFragment.deleteFile. */
fun confirmDeleteFiles(activity: Activity, files: Collection<File>, delete: Runnable) {
    val db = DatabaseBackend.getInstance(activity)
    val others =
        Futures.submit(
            Callable { files.sumOf { (db.getMessagesWithFile(it).size - 1).coerceAtLeast(0) } },
            XmppConnectionService.DATABASE_READER,
        )
    fun ask(count: Int) {
        // a recreated activity is destroyed but not finishing; show() would throw
        if (activity.isFinishing || activity.isDestroyed) return
        val title = activity.resources.getQuantityString(R.plurals.delete_files_dialog, files.size, files.size)
        confirmAction(activity, title, deleteFilesText(activity, files.size, count), R.string.tatrak_delete, delete)
    }
    Futures.addCallback(
        others,
        object : FutureCallback<Int> {
            override fun onSuccess(result: Int) = ask(result)

            override fun onFailure(t: Throwable) {
                Log.e(Config.LOGTAG, "could not count the messages of the files", t)
                ask(0)
            }
        },
        ContextCompat.getMainExecutor(activity),
    )
}
