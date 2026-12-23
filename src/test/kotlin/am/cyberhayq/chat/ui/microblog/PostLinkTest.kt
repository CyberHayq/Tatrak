package am.cyberhayq.chat.ui.microblog

import de.gultsch.common.MiniUri
import eu.siacs.conversations.xmpp.Jid
import org.junit.Assert.assertEquals
import org.junit.Test

class PostLinkTest {
    private fun parse(query: String, publisher: String = "alice@example.com") =
        PostLink.parse(MiniUri.Xmpp("xmpp:$publisher?$query"))

    @Test
    fun recognizesExactItemAndDecodesOnce() {
        val publisher = Jid.of("alice@example.com")
        val ids = mapOf(
            "trip-17" to "trip-17",
            "a+b" to "a+b",
            "a%2Bb" to "a+b",
            "a%3Bb" to "a;b",
            "a%252Bb" to "a%2Bb",
            "%D5%B0" to "հ",
        )
        for (node in listOf(MICROBLOG_NODE, "urn%3Axmpp%3Amicroblog%3A0")) {
            for ((encoded, decoded) in ids) {
                assertEquals(PostLink.Item(publisher, decoded), parse(";node=$node;item=$encoded"))
            }
        }
    }

    @Test
    fun rejectsAmbiguousAndMalformedLinks() {
        val node = "node=$MICROBLOG_NODE"
        for (query in listOf(
            "$node;item=x;item=x", "$node;item=x;$node", "$node;item=x;message",
            "$node;item=", "$node;item=x%2", "$node;item=%C3", "$node;item=%00",
            "$node;item=x#fragment",
        )) {
            assertEquals(query, PostLink.Invalid, parse(query))
        }
        assertEquals(PostLink.Invalid, parse("$node;item=x", "alice@example.com/phone"))
        assertEquals(PostLink.Invalid, parse("$node;item=x", "example.com"))
    }

    @Test
    fun preservesUnrelatedLinks() {
        for (query in listOf("", "message;body=hi", "join", "node=$MICROBLOG_NODE", "node=other;item=x")) {
            assertEquals(PostLink.Unrelated, parse(query))
        }
    }
}
