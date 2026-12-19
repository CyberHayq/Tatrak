package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.common.confirmDeleteFiles
import am.cyberhayq.chat.ui.media.SaveResult
import am.cyberhayq.chat.ui.storage.MediaPrompts
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.ui.util.ViewUtil
import java.io.File

/**
 * Tatrak: share, save, delete and can-save of [MediaBrowserActivity], moved here unchanged so the chat list's Media page
 * runs the same calls in the same order. [beforeChange] runs where the activity ended its selection before a save or a
 * delete starts, [onDeleted] where it reloaded after a delete; the service is read inside each call, as before.
 */
internal class MediaActionsHelper(
    private val activity: XmppActivity,
    private val beforeChange: Runnable?,
    private val onDeleted: Runnable,
) {

    /** Whether some of the attachments are in private storage ("save" is shown for them). */
    fun canSave(attachments: List<Attachment>): Boolean {
        val service = activity.xmppConnectionService ?: return false
        return service.fileBackend.inferStorageLocation(attachments).any { it != null && !it.sharedStorage() }
    }

    // Tatrak: the first save warns that the copy is not encrypted
    fun save(attachments: List<Attachment>) = MediaPrompts.confirmSave(activity) { saveNow(attachments) }

    private fun saveNow(attachments: List<Attachment>) {
        val fileBackend = activity.xmppConnectionService.fileBackend
        val storageLocations = fileBackend.inferStorageLocation(attachments)
        if (storageLocations.isEmpty()) return
        beforeChange?.run()
        val context = activity.applicationContext
        Futures.addCallback(
            fileBackend.saveInternalToExternal(storageLocations),
            object : FutureCallback<List<File>> {
                // Tatrak: says how many were saved, not how many were tried
                override fun onSuccess(result: List<File>) = Toast.makeText(context, SaveResult.message(context, result), Toast.LENGTH_LONG).show()

                override fun onFailure(t: Throwable) {
                    Log.e(Config.LOGTAG, "could not save attachments", t)
                    Toast.makeText(context, R.string.could_not_save_files, Toast.LENGTH_LONG).show()
                }
            },
            ContextCompat.getMainExecutor(activity),
        )
    }

    fun delete(attachments: List<Attachment>) {
        val files = attachments.filter { it.uri.scheme == "file" }.map { File(requireNotNull(it.uri.path)) }
        if (files.isEmpty()) return
        // Tatrak: says that the files also go from the other messages that show them
        confirmDeleteFiles(activity, files) { deleteNow(files) }
    }

    private fun deleteNow(files: Collection<File>) {
        beforeChange?.run()
        Futures.addCallback(
            activity.xmppConnectionService.deleteMediaFiles(files),
            object : FutureCallback<Void?> {
                override fun onSuccess(result: Void?) = onDeleted.run()

                override fun onFailure(t: Throwable) {
                    Log.e(Config.LOGTAG, "could not delete files", t)
                }
            },
            ContextCompat.getMainExecutor(activity),
        )
    }

    fun share(attachments: List<Attachment>) {
        if (attachments.isEmpty()) return
        val mimes = attachments.mapTo(LinkedHashSet()) { ViewUtil.nullToWildcard(it.mime) }
        val uris = ArrayList<Uri>()
        for (a in attachments) {
            try {
                uris.add(FileBackend.getUriForUri(activity, a.uri).buildUpon().appendQueryParameter("uuid", a.uuid.toString()).build())
            } catch (e: SecurityException) {
                // Tatrak: a file outside file_paths.xml (e.g. from a restored backup) is not shared
                Toast.makeText(activity, activity.getString(R.string.no_permission_to_access_x, a.uri.path), Toast.LENGTH_SHORT).show()
                return
            }
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
        intent.type = mimes.singleOrNull() ?: ViewUtil.WILDCARD
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(intent, null))
    }
}
