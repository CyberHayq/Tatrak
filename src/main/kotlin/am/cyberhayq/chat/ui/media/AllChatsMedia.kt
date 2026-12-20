package am.cyberhayq.chat.ui.media

import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.utils.MimeUtils
import java.io.File
import java.util.UUID

/** A file of the all-chats media browser and the uuid of the chat it was sent in. */
class ChatAttachment(val attachment: Attachment, val chat: String)

/**
 * DatabaseBackend.getRelativeFilePaths without its one-chat filter, plus each file's chat. A file
 * forwarded to several chats is listed once, by its newest message (SQLite takes the other columns
 * from the max() row).
 * "+deleted" keeps the planner off the deleted index: deleted=0 matches nearly every message, so
 * without the chat filter that index would walk the whole table (monocles hit this).
 */
internal fun allChatsFilesSql(oneAccount: Boolean = false) =
    "select uuid,relativeFilePath,conversationUuid,max(timeSent) as newest from messages where type in (1,2,5)" +
        " and +deleted=0 and relativeFilePath is not null" +
        (if (oneAccount) " and conversationUuid in (select uuid from conversations where accountUuid=?)" else "") +
        " GROUP BY relativeFilePath ORDER BY newest desc, rowid desc"

/** Every file of every chat (of [account], a uuid, if given), newest first. Blocking: call it off the main thread. */
fun allChatsAttachments(service: XmppConnectionService, account: String? = null): List<ChatAttachment> =
    service.databaseBackend.readableDatabase.rawQuery(allChatsFilesSql(account != null), listOfNotNull(account).toTypedArray()).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val path = cursor.getString(1)
                // the path-to-file step of FileBackend.convertToAttachments, which takes only its own FilePath
                val mime = MimeUtils.guessMimeTypeFromExtension(MimeUtils.extractRelevantExtension(path))
                val file = if (path.startsWith('/')) File(path) else FileBackend.getLegacyFileForFilename(service, path, mime)
                add(ChatAttachment(Attachment.of(UUID.fromString(cursor.getString(0)), file, mime), cursor.getString(2)))
            }
        }
    }

/** Same absolute-path lookup as DatabaseBackend.getAnnouncedFileName, including earlier forwards. */
internal fun announcedNames(service: XmppConnectionService, batch: List<ChatAttachment>): Map<String, String> {
    val paths = batch.map { requireNotNull(it.attachment.uri.path) }.toTypedArray()
    // SQLite takes the name from the first non-null row for each path, even when the newest row has none.
    val sql = "SELECT relativeFilePath, tatrak_file_name, min(rowid) FROM messages " +
        "WHERE relativeFilePath IN (${paths.joinToString(",") { "?" }}) AND tatrak_file_name IS NOT NULL GROUP BY relativeFilePath"
    return service.databaseBackend.readableDatabase.rawQuery(sql, paths).use { cursor ->
        buildMap {
            while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
        }
    }
}
