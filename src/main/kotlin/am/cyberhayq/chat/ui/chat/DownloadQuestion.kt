package am.cyberhayq.chat.ui.chat

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.http.HttpConnectionManager

/** A file that comes without TLS is fetched only after a yes; any other at once. */
object DownloadQuestion {
    @JvmStatic
    fun ask(context: Context, message: Message, download: Runnable) {
        if (!HttpConnectionManager.withoutTls(message)) return download.run()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.tatrak_download_without_tls)
            .setMessage(R.string.tatrak_download_without_tls_explained)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tatrak_download_without_tls_confirm) { _, _ -> download.run() }
            .show()
    }
}
