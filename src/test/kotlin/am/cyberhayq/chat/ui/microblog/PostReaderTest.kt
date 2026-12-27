package am.cyberhayq.chat.ui.microblog

import eu.siacs.conversations.xml.Element
import eu.siacs.conversations.xmpp.Jid
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.error.Error
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.stanza.Iq
import org.junit.Assert.assertEquals
import org.junit.Test

class PostReaderTest {
    private val itemId = "older+id"
    private val atom = "http://www.w3.org/2005/Atom"

    @Test
    fun requestsOnlyTheSpecifiedItemFromItsPublisher() {
        val publisher = Jid.of("alice@example.com")
        val iq = PostReader.request(PostLink.Item(publisher, itemId))
        val items = iq.getOnlyExtension(PubSub::class.java).getOnlyExtension(PubSub.ItemsWrapper::class.java)
        assertEquals(Iq.Type.GET, iq.type)
        assertEquals(publisher, iq.to)
        assertEquals(MICROBLOG_NODE, items.node)
        assertEquals(itemId, items.items.single().id)
        assertEquals(null, items.getAttribute("max_items"))
    }

    @Test
    fun readsPlainContentOnceAndKeepsAtomIdIndependent() {
        val response = response {
            addChild("id", atom).setContent("urn:other:id")
            addChild("title", atom).setContent("Title")
            addChild("content", atom).apply {
                setAttribute("type", "xhtml")
                addChild("div", "http://www.w3.org/1999/xhtml")
            }
            addChild("content", atom).setContent("Text")
        }
        // A text content beside an XHTML one is Markdown (rich-plan Decision 4).
        assertEquals(PostResult.Content("Title", "Text", rich = "Text"), PostReader.decode(response, itemId))
        val repeated = response {
            addChild("title", atom).setContent("Title")
            addChild("content", atom).setContent("Title")
        }
        assertEquals(PostResult.Content("Title", null), PostReader.decode(repeated, itemId))
    }

    @Test
    fun usesPlainSummaryAndDoesNotTreatRemoteContentAsText() {
        val iq = response {
            addChild("content", atom).setAttribute("src", "https://example.org/article")
            addChild("summary", atom).setContent("Summary")
        }
        assertEquals(PostResult.Content(null, "Summary"), PostReader.decode(iq, itemId))
        assertEquals(PostResult.Failure.Unsupported, PostReader.decode(response {
            addChild("content", atom).setAttribute("src", "https://example.org/article")
        }, itemId))
    }

    @Test
    fun distinguishesEmptyResponseFromMismatchedAndDuplicateResults() {
        val empty = Iq(Iq.Type.RESULT)
        val pubsub = empty.addExtension(PubSub())
        val items = pubsub.addExtension(PubSub.ItemsWrapper()).apply { setNode(MICROBLOG_NODE) }
        assertEquals(PostResult.Failure.Unavailable, PostReader.decode(empty, itemId))
        assertEquals(PostResult.Failure.Invalid, PostReader.decode(response(id = "newest") {}, itemId))
        val duplicate = response {}
        duplicate.getOnlyExtension(PubSub::class.java)
            .getOnlyExtension(PubSub.ItemsWrapper::class.java)
            .addExtension(PubSub.Item()).id = itemId
        assertEquals(PostResult.Failure.Invalid, PostReader.decode(duplicate, itemId))
        items.setNode("other")
        assertEquals(PostResult.Failure.Invalid, PostReader.decode(empty, itemId))
        pubsub.addExtension(PubSub.ItemsWrapper()).setNode(MICROBLOG_NODE)
        assertEquals(PostResult.Failure.Invalid, PostReader.decode(empty, itemId))
    }

    @Test
    fun distinguishesPolicyRefusalAbsenceAndServerErrors() {
        fun failure(condition: Condition, closed: Boolean = false): PostResult.Failure {
            val iq = Iq(Iq.Type.ERROR)
            iq.addExtension(Error()).apply {
                setCondition(condition)
                if (closed) addChild("closed-node", "http://jabber.org/protocol/pubsub#errors")
            }
            return PostReader.failure(IqErrorException(iq))
        }

        assertEquals(PostResult.Failure.Denied, failure(Condition.Forbidden()))
        assertEquals(PostResult.Failure.Denied, failure(Condition.NotAllowed(), closed = true))
        assertEquals(PostResult.Failure.Server, failure(Condition.NotAllowed()))
        assertEquals(PostResult.Failure.Unavailable, failure(Condition.ItemNotFound()))
        assertEquals(PostResult.Failure.Connection, failure(Condition.RemoteServerTimeout()))
    }

    // Code finding 12: the text directly inside a container was lost.
    @Test
    fun keepsTheTextDirectlyInsideAContainerOfAnXhtmlOnlyEntry() {
        // The stream's parser keeps an element's text only when it has no children.
        val alone = response {
            addChild("content", atom).apply {
                setAttribute("type", "xhtml")
                addChild("div", "http://www.w3.org/1999/xhtml").content = "Only text"
            }
        }
        assertEquals(PostResult.Content(null, "Only text"), PostReader.decode(alone, itemId))
        val quoted = response {
            addChild("content", atom).apply {
                setAttribute("type", "xhtml")
                addChild("div", "http://www.w3.org/1999/xhtml").apply {
                    addChild("p").content = "Para"
                    addChild("blockquote").content = "Quoted"
                }
            }
        }
        assertEquals(PostResult.Content(null, "Para\n\nQuoted"), PostReader.decode(quoted, itemId))
    }

    // Code finding 6: the single-item read had no size bound before the Markdown parser.
    @Test
    fun dropsAContentOver32KiBAsTheFeedDoes() {
        val response = response {
            addChild("content", atom).apply { setAttribute("type", "xhtml"); addChild("div", "http://www.w3.org/1999/xhtml") }
            addChild("content", atom).setContent("x".repeat(33_000))
        }
        assertEquals(PostResult.Failure.Unsupported, PostReader.decode(response, itemId))
    }

    // Review of the 3b-1 fixes, 5: the bound counted UTF-16 units, so 20,000 Armenian letters (40,000 bytes) passed it.
    @Test
    fun countsTheBoundInUtf8Bytes() {
        val response = response {
            addChild("content", atom).apply { setAttribute("type", "xhtml"); addChild("div", "http://www.w3.org/1999/xhtml") }
            addChild("content", atom).setContent("ա".repeat(20_000))
        }
        assertEquals(PostResult.Failure.Unsupported, PostReader.decode(response, itemId))
    }

    // Review of the 3b-1 fixes, 5: the bound looked only at the entry's own children, not the text nested in the XHTML.
    @Test
    fun countsTheTextNestedInTheXhtml() {
        val response = response {
            addChild("content", atom).apply {
                setAttribute("type", "xhtml")
                addChild("div", "http://www.w3.org/1999/xhtml").apply { repeat(40) { addChild("p").content = "x".repeat(1_000) } }
            }
        }
        assertEquals(PostResult.Failure.Unsupported, PostReader.decode(response, itemId))
    }

    // Review of the 3b-1 fixes, round 3, 3: the single post took a title and a text that the feed drops together.
    @Test
    fun dropsATitleAndATextOverTheBoundTogetherAsTheFeedDoes() {
        val response = response {
            addChild("title", atom).setContent("t".repeat(20 * 1024))
            addChild("content", atom).setContent("x".repeat(20 * 1024))
        }
        assertEquals(PostResult.Failure.Unsupported, PostReader.decode(response, itemId))
    }

    // Re-review of the 3b-1 merge, 1: each descendant of an extension carries its namespace, and all of them were hashed for the
    // revision: 34 KiB on the wire made hundreds of megabytes of work.
    @Test
    fun dropsAnEntryWhoseExtensionRepeatsALongNamespaceInEveryChild() {
        val namespace = "urn:example:" + "x".repeat(32 * 1024)
        val iq = response {
            addChild("content", atom).setContent("Text")
            addChild("place", namespace).apply { repeat(10_000) { addChild("p", namespace) } }
        }
        assertEquals(PostResult.Failure.Unsupported, PostReader.decode(iq, itemId))
    }

    // The author must still be able to open and delete a post with a large ID or another app's large extension.
    @Test
    fun readsAnEntryWithALargeIdAndALargeExtension() {
        val iq = response {
            addChild("id", atom).setContent("x".repeat(600 * 1024))
            addChild("content", atom).setContent("Text")
            addChild("place", "urn:example:extension").setContent("x".repeat(600 * 1024))
        }
        assertEquals(PostResult.Content(null, "Text"), PostReader.decode(iq, itemId))
    }

    private fun response(id: String = itemId, build: Element.() -> Unit) = Iq(Iq.Type.RESULT).apply {
        addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).apply {
            setNode(MICROBLOG_NODE)
            addExtension(PubSub.Item()).apply {
                this.id = id
                addChild("entry", atom).build()
            }
        }
    }
}
