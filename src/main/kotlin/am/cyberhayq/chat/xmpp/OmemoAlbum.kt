package am.cyberhayq.chat.xmpp

import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.utils.MessageUtils
import eu.siacs.conversations.utils.MimeUtils
import im.conversations.android.xmpp.model.attach.AttachTo
import java.time.Duration
import im.conversations.android.xmpp.model.stanza.Message as Stanza

object OmemoAlbum {
    private val window = Duration.ofMinutes(10)

    // Empty means the stanza carried a link, but its target was missing or ambiguous.
    @JvmStatic
    fun attachTo(stanza: Stanza): String? =
        if (stanza.hasExtension(AttachTo::class.java)) {
            stanza.getOnlyExtension(AttachTo::class.java)
                ?.takeIf { it.children.isEmpty() && it.content == null }
                ?.id.orEmpty()
        } else null

    private fun isVisualFile(message: Message): Boolean {
        if (message.encryption != Message.ENCRYPTION_AXOLOTL ||
            message.isPrivateMessage || message.type == Message.TYPE_RETRACTED || message.type == Message.TYPE_HIDDEN
        ) return false
        val url = message.fileParams.url
        if (!message.isFileOrImage && !MessageUtils.treatAsDownloadable(url ?: message.body, false)) return false
        val mime = message.mimeType ?: MimeUtils.guessMimeTypeFromExtension(MimeUtils.extractRelevantExtension(url))
        return mime != null && (mime.startsWith("image/") || mime.startsWith("video/"))
    }

    private fun isParent(message: Message): Boolean =
        message.conversation.mode == Conversation.MODE_SINGLE &&
            message.messageId != null && message.fingerprint != null &&
            message.parentUuid == null && message.omemoAttachTo == null && isVisualFile(message)

    // Legacy OMEMO albums rely on a clear-text XEP-0367 link the server can read and regroup.
    // With OMEMO 2, consider sending albums only over OMEMO 2.
    internal fun canJoin(parent: Message, part: Message): Boolean =
        isParent(parent) && part.conversation.uuid == parent.conversation.uuid &&
            isReceived(parent) == isReceived(part) &&
            parent.fingerprint == part.fingerprint && isVisualFile(part) &&
            part.messageId != null && part.messageId != parent.messageId &&
            part.parentUuid == null && part.omemoAttachTo == parent.messageId &&
            parent.children.size < StatelessFileShare.MAX_FILES - 1 &&
            parent.children.none { it.messageId == part.messageId } &&
            Duration.between(parent.sentAt, part.sentAt).abs() <= window

    private fun isReceived(message: Message): Boolean = message.status == Message.STATUS_RECEIVED

    @JvmStatic
    fun isDuplicatePart(database: DatabaseBackend, conversation: Conversation, part: Message): Boolean =
        isVisualFile(part) && part.messageId?.let {
            database.getOmemoAlbumMessage(conversation, it, isReceived(part), true) != null
        } == true

    @JvmStatic
    fun parentFor(database: DatabaseBackend, conversation: Conversation, part: Message): Message? {
        val id = part.omemoAttachTo?.takeIf { it.isNotEmpty() } ?: return null
        if (!isVisualFile(part)) return null
        val stored = database.getOmemoAlbumMessage(conversation, id, isReceived(part), false) ?: return null
        val parent = conversation.findMessageWithUuid(stored.uuid) ?: stored
        return parent.takeIf { canJoin(it, part) }
    }

    @JvmStatic
    fun append(parent: Message, part: Message) {
        parent.children = (parent.children + part).sortedBy { it.timeSent }
    }

    @JvmStatic
    fun relink(database: DatabaseBackend, conversation: Conversation, parent: Message): List<Message> {
        if (!isParent(parent) || parent.sfsId != null) return emptyList()
        val moved = mutableListOf<Message>()
        for (stored in database.getWaitingOmemoAlbumParts(conversation, parent, window.toMillis())) {
            if (parent.children.size >= StatelessFileShare.MAX_FILES - 1) break
            val part = conversation.findMessageWithUuid(stored.uuid) ?: stored
            if (canJoin(parent, part) && !isDuplicatePart(database, conversation, part) && database.linkOmemoAlbumPart(part, parent)) {
                conversation.remove(part)
                append(parent, part)
                moved.add(part)
            }
        }
        return moved
    }

    // Legacy OMEMO parts are separate messages: when the sender retracts the first file only,
    // the next part heads the album instead of the retraction erasing every file.
    @JvmStatic
    fun promoteNext(database: DatabaseBackend, conversation: Conversation, parent: Message): Message? {
        val head = parent.children.firstOrNull() ?: return null
        database.promoteOmemoAlbumPart(parent, head)
        val rest = parent.children.drop(1)
        rest.forEach { it.parentUuid = head.uuid }
        head.parentUuid = null
        head.children = rest
        parent.children = emptyList()
        conversation.add(head)
        conversation.sort()
        return head
    }
}
