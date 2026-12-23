package am.cyberhayq.chat.ui.microblog

import de.gultsch.common.MiniUri
import eu.siacs.conversations.xmpp.Jid
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Locale

internal const val MICROBLOG_NODE = "urn:xmpp:microblog:0"

internal sealed interface PostLink {
    data class Item(val publisher: Jid, val id: String) : PostLink
    data object Invalid : PostLink
    data object Unrelated : PostLink

    companion object {
        private val invalidEscape = Regex("%(?![0-9a-fA-F]{2})")
        private val escapedBytes = Regex("(?:%[0-9a-fA-F]{2})+")

        fun parse(uri: MiniUri.Xmpp): PostLink {
            val query = uri.raw.substringBefore('#').substringAfter('?', "")
            val parameters = query.split(';').filter(String::isNotEmpty).map {
                it.substringBefore('=').lowercase(Locale.ROOT) to it.substringAfter('=', "")
            }
            val nodes = parameters.filter { it.first == "node" }
            val items = parameters.filter { it.first == "item" }
            if (items.isEmpty() || nodes.none { decode(it.second) == MICROBLOG_NODE }) return Unrelated
            if (nodes.size != 1 || items.size != 1 || parameters.size != 2 || uri.fragment != null) return Invalid
            val publisher = uri.asJid()?.takeIf { it.isBareJid && it.local != null } ?: return Invalid
            val id = decode(items.single().second)
                ?.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) } ?: return Invalid
            return Item(publisher, id)
        }

        private fun decode(value: String): String? {
            if (invalidEscape.containsMatchIn(value)) return null
            return try {
                escapedBytes.replace(value) { match ->
                    val bytes = match.value.split('%').drop(1).map { it.toInt(16).toByte() }.toByteArray()
                    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
                }
            } catch (_: CharacterCodingException) {
                null
            }
        }
    }
}
