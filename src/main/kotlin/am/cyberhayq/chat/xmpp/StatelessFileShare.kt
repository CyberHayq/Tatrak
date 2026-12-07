package am.cyberhayq.chat.xmpp

import de.gultsch.common.Patterns
import eu.siacs.conversations.services.AbstractConnectionManager.Extension
import eu.siacs.conversations.utils.MessageUtils
import im.conversations.android.xmpp.ExtensionFactory
import im.conversations.android.xmpp.model.attach.AttachTo
import im.conversations.android.xmpp.model.file.Desc
import im.conversations.android.xmpp.model.file.MediaType
import im.conversations.android.xmpp.model.file.Name
import im.conversations.android.xmpp.model.file.Size
import im.conversations.android.xmpp.model.fallback.Body
import im.conversations.android.xmpp.model.fallback.Fallback
import im.conversations.android.xmpp.model.fallback.Subject
import im.conversations.android.xmpp.model.reply.Reply
import im.conversations.android.xmpp.model.sfs.FileSharing
import im.conversations.android.xmpp.model.sfs.Sources
import im.conversations.android.xmpp.model.stanza.Message
import im.conversations.android.xmpp.model.url.UrlData
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import im.conversations.android.xmpp.model.file.File as FileMetadata

/**
 * A XEP-0447 file share of a message that has an HTTP(S) source, with its XEP-0446 metadata.
 * Everything here comes from the sender: [name] is for display only.
 *
 * shortcut: only url-data sources (no hash, no sources sent later), until another source type is
 * seen in the wild.
 */
data class StatelessFileShare(val url: String, val size: Long?, val name: String?, val desc: String?) {

    /**
     * The body format of a received file whose size is known (FileBackend.updateFileParams). A URL
     * without an extension keeps the bare body: its HTTP HEAD names the file type.
     */
    val body: String
        get() =
            // the downloader's own extension check (encoded path), so "a." or "a%2Ejpg" still get a HEAD
            if (size != null && url.toHttpUrlOrNull()?.let { Extension.of(it.encodedPath).extension.isNullOrEmpty() } == false) "$url|$size" else url

    companion object {
        private val HTTP = Regex("(?i)https?://\\S+")
        private val SPACE = Regex("\\s+")
        private const val MAX_NAME = 255
        private val HIDDEN = setOf(Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR)
        private val FALLBACKS = listOf(FileSharing::class.java, Reply::class.java).map { ExtensionFactory.id(it).namespace() }

        /** Each share is a stored row and maybe a download: untrusted input gets a cap. */
        const val MAX_FILES = 10

        // the downloader parses with HttpUrl, which rejects e.g. port 70000
        private fun usableUrl(sources: Sources?): String? =
            sources?.getExtensions(UrlData::class.java)
                ?.mapNotNull { it.getAttribute("target") }
                ?.firstOrNull { it.matches(HTTP) && MessageUtils.treatAsDownloadable(it, true) && it.toHttpUrlOrNull() != null }

        /** Every share with an HTTP(S) source, in stanza order, one per URL ([files] applies the cap). */
        @JvmStatic
        fun all(message: Message): List<StatelessFileShare> {
            val shares = LinkedHashMap<String, StatelessFileShare>()
            for (share in message.getExtensions(FileSharing::class.java)) {
                val url = usableUrl(share.getExtension(Sources::class.java)) ?: continue
                if (url in shares) continue
                val file = share.getExtension(FileMetadata::class.java)
                shares[url] = StatelessFileShare(
                    url,
                    file?.getExtension(Size::class.java)?.content?.trim()?.toLongOrNull()?.takeIf { it >= 0 },
                    cleanName(file?.getExtension(Name::class.java)?.content),
                    file?.getExtension(Desc::class.java)?.content?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
            return shares.values.toList()
        }

        /**
         * The files a body-less XEP-0447 announce (example 7) names, their sources to follow in
         * messages of their own: each `<file-sharing id>` once, in stanza order, at most
         * [MAX_FILES]. Empty when any share already has sources (the single-stanza shape) or none
         * has a name or media type to show.
         */
        @JvmStatic
        fun announced(message: Message): List<Announced> {
            val shares = message.getExtensions(FileSharing::class.java)
            if (shares.any { it.hasExtension(Sources::class.java) }) return emptyList()
            val files = LinkedHashMap<String, Announced>()
            var showable = false
            for (share in shares) {
                val id = share.getAttribute("id")?.takeIf { it.isNotBlank() } ?: continue
                if (id in files) continue
                val file = share.getExtension(FileMetadata::class.java)
                val rawName = file?.getExtension(Name::class.java)?.content
                showable = showable || !rawName.isNullOrBlank() || !file?.getExtension(MediaType::class.java)?.content.isNullOrBlank()
                files[id] = Announced(id, cleanName(rawName))
                if (files.size == MAX_FILES) break
            }
            return if (showable) files.values.toList() else emptyList()
        }

        /**
         * The source of one announced file (XEP-0447 example 7): `<attach-to id>` names the
         * announce, the top-level `<sources id>` the file; null unless both ids and a usable URL
         * (the checks of [all]) are there.
         */
        @JvmStatic
        fun attachedSource(message: Message): AttachedSource? {
            val announce = message.getExtension(AttachTo::class.java)?.id ?: return null
            val sources = message.getOnlyExtension(Sources::class.java) ?: return null
            val file = sources.getAttribute("id")?.takeIf { it.isNotBlank() } ?: return null
            val url = usableUrl(sources) ?: return null
            return AttachedSource(announce, file, StatelessFileShare(url, null, null, null))
        }

        /**
         * The files a message shows: every share when there is no OOB URL; when OOB names a share,
         * that one first and the rest in stanza order; none when OOB names another file (OOB wins).
         * At most [MAX_FILES], the one OOB names always among them.
         */
        @JvmStatic
        fun files(shares: List<StatelessFileShare>, oobUrl: String?): List<StatelessFileShare> {
            if (oobUrl == null) return shares.take(MAX_FILES)
            val first = shares.firstOrNull { it.url == oobUrl } ?: return emptyList()
            return listOf(first) + (shares - first).take(MAX_FILES - 1)
        }

        /**
         * The sender's own text that goes with the files (XEP-0447 allows it), the caption: [body]
         * without the XEP-0428 fallback spans (in code points) of the shares and of a reply quote;
         * null when nothing is left, or nothing but the URLs of the shown [files].
         */
        @JvmStatic
        fun text(message: Message, body: String, files: List<StatelessFileShare>): String? {
            val count = body.codePointCount(0, body.length)
            val depth = IntArray(count + 1) // span starts +1, ends -1: one pass however many spans overlap
            for (fallback in message.getExtensions(Fallback::class.java)) {
                if (fallback.getFor() !in FALLBACKS) continue
                val spans = fallback.getExtensions(Body::class.java)
                if (spans.isEmpty() && fallback.getExtensions(Subject::class.java).isEmpty()) return null // the whole body
                for (span in spans) {
                    val start = span.getAttribute("start")
                    val end = span.getAttribute("end")
                    if (start == null && end == null) return null // a span without range: the whole body
                    val s = start?.toIntOrNull() ?: continue // malformed or half-given: ignored
                    val e = end?.toIntOrNull() ?: continue
                    if (s in 0..e && e <= count) {
                        depth[s]++
                        depth[e]--
                    }
                }
            }
            val text = StringBuilder()
            var open = 0
            body.codePoints().toArray().forEachIndexed { i, c ->
                open += depth[i]
                if (open == 0) text.appendCodePoint(c)
            }
            val urls = files.map { it.url }
            return text.trim().toString().takeUnless { it.isEmpty() || it.split(SPACE).all { word -> word in urls } }
        }

        /**
         * Last path segment, no control, bidi or line-breaking characters (a spoofed extension), at
         * most 255 chars. Also applied to names read back from storage (backup import).
         */
        @JvmStatic
        fun cleanName(raw: String?): String? {
            val name =
                raw.orEmpty()
                    .substringAfterLast('/')
                    .substringAfterLast('\\')
                    .filterNot {
                        Character.isISOControl(it) ||
                            Character.getType(it).toByte() in HIDDEN
                    }
                    .trim()
                    .take(MAX_NAME)
                    .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it } // no half emoji
            // Conversations and Tatrak send "<message uuid>.<ext>", which tells the reader nothing
            return name.takeUnless { it.isEmpty() || Patterns.UUID.matcher(it.substringBefore('.')).matches() }
        }
    }

    /** A file of an announce: its `<file-sharing id>` and the sender's cleaned name. */
    data class Announced(val id: String, val name: String?)

    /** A source message: the announce's id, the file's id and its share. */
    data class AttachedSource(val announceId: String, val fileId: String, val share: StatelessFileShare)
}
