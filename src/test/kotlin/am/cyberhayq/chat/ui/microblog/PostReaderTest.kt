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
        assertEquals(PostResult.Content("Title", "Text"), PostReader.decode(response, itemId))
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
