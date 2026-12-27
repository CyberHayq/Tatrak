package am.cyberhayq.chat.ui.microblog

import android.app.Application
import eu.siacs.conversations.xml.Element
import eu.siacs.conversations.xml.Tag
import eu.siacs.conversations.xml.XmlReader
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.stanza.Iq
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PostWireFormatTest {
    @Test
    fun mixedContentHasACompletePlainFallback() {
        val iq = response(mixedParagraph, "<summary type='text'>$body</summary>")
        assertEquals(PostResult.Content(null, body), PostReader.decode(iq, itemId))
    }

    @Test
    fun plainContentBesideXhtmlIsReadOnce() {
        val iq = response(mixedParagraph, "<content type='text'>$body</content>")
        // A text content beside an XHTML one is Markdown (rich-plan Decision 4).
        assertEquals(PostResult.Content(null, body, rich = body), PostReader.decode(iq, itemId))
    }

    @Test
    fun explicitTextRunsAndInlineFormattingSurviveTheStreamReader() {
        val iq = response(
            "<p><span>Before </span><strong>bold</strong><span> between </span>" +
                "<a href='https://example.org'>link</a><span> after.</span></p>",
            "<summary type='text'>$body</summary>",
        )
        val paragraph = entry(iq)
            .findChildEnsureSingle("content", atom)
            .findChildEnsureSingle("div", xhtml)
            .findChildEnsureSingle("p", xhtml)

        assertEquals(listOf("span", "strong", "span", "a", "span"), paragraph.children.map(Element::getName))
        assertEquals(body, paragraph.children.joinToString("") { it.content })
        assertEquals("https://example.org", paragraph.findChildEnsureSingle("a", xhtml).getAttribute("href"))
    }

    private fun response(paragraph: String, fallback: String): Iq {
        val wire = """
            <iq xmlns='jabber:client' type='result' from='author@example.org'>
              <pubsub xmlns='http://jabber.org/protocol/pubsub'>
                <items node='$MICROBLOG_NODE'>
                  <item id='$itemId'>
                    <entry xmlns='$atom'>
                      <content type='xhtml'><div xmlns='$xhtml'>$paragraph</div></content>
                      $fallback
                    </entry>
                  </item>
                </items>
              </pubsub>
            </iq>
        """.trimIndent()
        return XmlReader().use { reader ->
            reader.setInputStream(wire.byteInputStream())
            reader.readElement(reader.readTag() as Tag.Start, Iq::class.java)
        }
    }

    private fun entry(iq: Iq): Element = iq.getOnlyExtension(PubSub::class.java)
        .getOnlyExtension(PubSub.ItemsWrapper::class.java)
        .getOnlyExtension(PubSub.Item::class.java)
        .findChildEnsureSingle("entry", atom)

    private companion object {
        const val atom = "http://www.w3.org/2005/Atom"
        const val xhtml = "http://www.w3.org/1999/xhtml"
        const val itemId = "rich+fixture"
        const val body = "Before bold between link after."
        const val mixedParagraph =
            "<p>Before <strong>bold</strong> between <a href='https://example.org'>link</a> after.</p>"
    }
}
