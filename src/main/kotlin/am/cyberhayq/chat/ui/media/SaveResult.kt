package am.cyberhayq.chat.ui.media

import android.content.Context
import android.os.Environment
import eu.siacs.conversations.R
import java.io.File

/**
 * Toast text after "Save"; [results] is `FileBackend.saveInternalToExternal`'s list, the written file or null. One file gives
 * the path it was saved as: the folder depends on the type, and a taken name gets " (1)". The path leaves out the shared
 * storage root, because Android 12+ cuts a toast to two lines.
 */
object SaveResult {
    @JvmStatic
    fun message(context: Context, results: List<File?>): String {
        val saved = results.count { it != null }
        return when (saved) {
            results.size ->
                if (saved == 1) context.getString(R.string.tatrak_attachment_saved_as, shownPath(results[0]!!))
                else context.resources.getQuantityString(R.plurals.attachments_saved, saved, saved)
            0 -> context.getString(R.string.could_not_save_files)
            else -> context.getString(R.string.tatrak_attachments_saved_partly, saved, results.size)
        }
    }

    private fun shownPath(file: File) =
        file.absolutePath.removePrefix(Environment.getExternalStorageDirectory().absolutePath + "/")
}
