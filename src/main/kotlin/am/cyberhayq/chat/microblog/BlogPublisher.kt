package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogDrafts.Draft
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import am.cyberhayq.chat.ui.microblog.PostLink
import am.cyberhayq.chat.ui.microblog.PostReader
import am.cyberhayq.chat.ui.microblog.PostResult
import am.cyberhayq.chat.ui.microblog.await
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.xml.Element
import eu.siacs.conversations.xml.Namespace
import eu.siacs.conversations.xml.Tag
import eu.siacs.conversations.xml.XmlReader
import eu.siacs.conversations.xmpp.manager.PepManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.NodeConfiguration
import im.conversations.android.xmpp.StreamElementWriter
import im.conversations.android.xmpp.model.data.Data
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.pubsub.Publish
import im.conversations.android.xmpp.model.pubsub.PublishOptions
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.pubsub.Retract
import im.conversations.android.xmpp.model.pubsub.error.PubSubError
import im.conversations.android.xmpp.model.pubsub.owner.Configure
import im.conversations.android.xmpp.model.pubsub.owner.PubSubOwner
import im.conversations.android.xmpp.model.stanza.Iq
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** The requests that publish, edit and delete an account's own blog posts, each with a deadline, and the entries they carry. */
internal object BlogPublisher {
    const val EVERYONE = "open"
    const val CONTACTS = "presence"
    private const val NODE_CONFIG = "${Namespace.PUB_SUB}#node_config"
    private const val PERSIST = "pubsub#persist_items"
    private const val MAX_ITEMS = "pubsub#max_items"
    private const val VALIDATE = "http://jabber.org/protocol/xdata-validate"

    /** The most posts Tatrak asks a server to keep; fewer are the author's to accept. */
    const val WANTED = 1000
    /** The most an edit may take in its row; a cursor window holds 2 MiB. */
    private const val ROW_BYTES = 512 * 1024

    /** What the server holds under one item ID of the account's own blog. */
    sealed interface Exact {
        data class Entry(val entry: Element) : Exact
        data object Absent : Exact
        data object Denied : Exact
        /** A timeout, a malformed reply or another error: nothing is known about the item. */
        data object Failed : Exact
    }

    /** The blog's configuration on the server. */
    sealed interface Settings {
        /** [limit] is null when the server does not say how many posts it keeps; [raisable] when it may keep more. */
        data class Blog(val access: String, val limit: Int?, val raisable: Boolean) : Settings
        data object Missing : Settings
        /** Unreadable, or without a value Tatrak needs. */
        data object Failed : Settings
    }

    /** What is known of a write after its answer. */
    sealed interface Outcome {
        data object Done : Outcome
        /** The server answered that it did not apply the write. */
        data class Refused(val error: IqErrorException) : Outcome {
            fun preconditionNotMet() = error.error?.hasExtension(PubSubError.PreconditionNotMet::class.java) == true
        }
        /** No answer, or one that leaves open whether the write was applied. */
        data object Unknown : Outcome
    }

    suspend fun read(account: Account, item: String): Exact = try {
        val response = PostReader.send(account.xmppConnection, PostReader.request(PostLink.Item(account.jid.asBareJid(), item)))
        val items = response.getOnlyExtension(PubSub::class.java)?.getOnlyExtension(PubSub.ItemsWrapper::class.java)
        when {
            items?.node != MICROBLOG_NODE -> Exact.Failed
            items.children.isEmpty() -> Exact.Absent
            else -> (items.children.singleOrNull() as? PubSub.Item)?.takeIf { it.id == item }?.children?.singleOrNull()
                ?.takeIf { it.name == "entry" && it.namespace == PostReader.ATOM }?.let(Exact::Entry) ?: Exact.Failed
        }
    } catch (_: TimeoutCancellationException) {
        Exact.Failed
    } catch (_: TimeoutException) {
        Exact.Failed
    } catch (error: IqErrorException) {
        when (PostReader.failure(error)) {
            PostResult.Failure.Unavailable -> Exact.Absent
            PostResult.Failure.Denied -> Exact.Denied
            else -> Exact.Failed
        }
    }

    suspend fun settings(account: Account): Settings = try {
        val form: Data? = withTimeout(PostReader.DEADLINE) { account.xmppConnection.getManager(PepManager::class.java).getNodeConfiguration(MICROBLOG_NODE).await() }
        val access = form?.getValue(NodeConfiguration.ACCESS_MODEL)
        val field = form?.getFieldByName(MAX_ITEMS)
        val most = field?.findChild("validate", VALIDATE)?.findChild("range", VALIDATE)?.getAttribute("max")?.toIntOrNull()
        val stated = field?.value
        val limit = stated?.toIntOrNull()?.takeIf { it > 0 }
        when {
            access == null || form.getValue(PERSIST) !in listOf("1", "true") -> Settings.Failed
            stated == "max" -> Settings.Blog(access, most, raisable = false)
            limit != null -> Settings.Blog(access, limit, raisable = most == null || most > limit)
            else -> Settings.Failed
        }
    } catch (_: TimeoutCancellationException) {
        Settings.Failed
    } catch (_: TimeoutException) {
        Settings.Failed
    } catch (error: IqErrorException) {
        if (error.errorCondition is Condition.ItemNotFound) Settings.Missing else Settings.Failed
    } catch (_: IllegalStateException) {
        // PubSubManager's answer to a reply without a configuration.
        Settings.Failed
    }

    /** Creates the blog for [access]; with [anyLimit] also under the server's own limit when it refuses both of Tatrak's. */
    suspend fun create(account: Account, access: String, anyLimit: Boolean): Outcome = limited(account, anyLimit) { limit ->
        val form = mapOf(NodeConfiguration.ACCESS_MODEL to access, PERSIST to true, MAX_ITEMS to limit, "pubsub#notify_retract" to true)
        Iq(Iq.Type.SET).apply {
            addExtension(PubSub()).apply {
                addChild(Element("create", Namespace.PUB_SUB)).setAttribute("node", MICROBLOG_NODE)
                addChild(Element("configure", Namespace.PUB_SUB)).addChild(Data.of(form.filterValues { it != null }, NODE_CONFIG))
            }
        }
    }

    /** Asks the server to keep more posts and changes nothing else. */
    suspend fun raise(account: Account): Outcome = limited(account, anyLimit = false) { limit ->
        Iq(Iq.Type.SET).apply {
            addExtension(PubSubOwner()).addExtension(Configure()).apply {
                setNode(MICROBLOG_NODE)
                addExtension(Data.of(mapOf(MAX_ITEMS to limit), NODE_CONFIG))
            }
        }
    }

    suspend fun publish(account: Account, item: String, entry: Element, access: String): Outcome = write(account, Iq(Iq.Type.SET).apply {
        addExtension(PubSub()).apply {
            addExtension(Publish()).apply { setNode(MICROBLOG_NODE) }.addExtension(PubSub.Item()).apply {
                id = item
                addChild(entry)
            }
            addExtension(PublishOptions()).addExtension(
                Data.of(mapOf(NodeConfiguration.ACCESS_MODEL to access, PERSIST to true), Namespace.PUB_SUB_PUBLISH_OPTIONS),
            )
        }
    })

    suspend fun retract(account: Account, item: String): Outcome = write(account, Iq(Iq.Type.SET).apply {
        addExtension(PubSub()).addExtension(Retract()).apply {
            setNode(MICROBLOG_NODE)
            setNotify(true)
            addExtension(PubSub.Item()).id = item
        }
    })

    /** Asks for [WANTED] posts, then for the server's own maximum, then with [anyLimit] for no number, while the server calls the number bad. */
    private suspend fun limited(account: Account, anyLimit: Boolean, request: (String?) -> Iq): Outcome {
        val first = write(account, request("$WANTED"))
        if (!first.isBadRequest()) return first
        val second = if (account.xmppConnection.getManager(PepManager::class.java).hasConfigNodeMax()) write(account, request("max")) else first
        return if (anyLimit && second.isBadRequest()) write(account, request(null)) else second
    }

    fun Outcome.isBadRequest() = this is Outcome.Refused && error.errorCondition is Condition.BadRequest

    private suspend fun write(account: Account, iq: Iq): Outcome = try {
        iq.to = account.jid.asBareJid()
        PostReader.send(account.xmppConnection, iq)
        Outcome.Done
    } catch (_: TimeoutCancellationException) {
        Outcome.Unknown
    } catch (_: TimeoutException) {
        Outcome.Unknown
    } catch (error: IqErrorException) {
        when (error.errorCondition) {
            null, is Condition.InternalServerError, is Condition.UndefinedCondition,
            is Condition.RemoteServerTimeout, is Condition.RemoteServerNotFound -> Outcome.Unknown
            else -> Outcome.Refused(error)
        }
    }

    fun now(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

    /** A new post by [account]. */
    fun entry(account: Account, atomId: String, title: String, body: String): Element = Element("entry", PostReader.ATOM).apply {
        val now = now()
        addChild("id", PostReader.ATOM).content = atomId
        addChild("title", PostReader.ATOM).setText(lines(title))
        addChild("content", PostReader.ATOM).apply { setAttribute("type", "text") }.content = lines(body)
        addChild("published", PostReader.ATOM).content = now
        addChild("updated", PostReader.ATOM).content = now
        addChild("author", PostReader.ATOM).apply {
            addChild("name", PostReader.ATOM).content = account.displayName?.takeIf { it.isNotBlank() } ?: account.jid.local ?: account.jid.asBareJid().toString()
            addChild("uri", PostReader.ATOM).content = "xmpp:${account.jid.asBareJid()}"
        }
    }

    /** [text] with a Windows or old Mac line break as `\n`, as an XML reader takes it: a pasted text still sends. */
    private fun lines(text: String) = text.replace("\r\n", "\n").replace('\r', '\n')

    /** [base] with another title, text and `updated`; every other child is kept as it came. */
    fun edited(base: String, rawTitle: String, rawBody: String): Element = parse(base).apply {
        val title = lines(rawTitle)
        val body = lines(rawBody)
        val held = child("title")
        // An entry without a title gets one only when there is something to say, before its text.
        if (held != null) held.setText(title) else if (title.isNotEmpty()) {
            val at = children.indexOf(child("content"))
            children = children.toMutableList().apply { add(at, Element("title", PostReader.ATOM).setContent(title)) }
        }
        child("content")?.setText(body)
        (child("updated") ?: addChild("updated", PostReader.ATOM)).content = now()
    }

    /**
     * Whether all of [entry] survived the parser, which drops text next to elements and what a prefix of an attribute
     * stands for, and survives the writer, which drops some characters. Only the entry and its people may hold elements:
     * Atom has no text between theirs.
     */
    fun faithful(entry: Element): Boolean {
        fun kept(element: Element, nests: Boolean): Boolean =
            element.attributes.keys.none { ':' in it && !it.startsWith("xml:") } && (nests || element.children.isEmpty()) &&
                element.children.all { kept(it, element === entry && it.namespace == PostReader.ATOM && it.name in listOf("author", "contributor")) }
        return kept(entry, nests = true) && parsed(xml(entry))?.let { revision(it) == revision(entry) } == true
    }

    /** Whether an edit of [base] fits in one row that can be read back: [base], the entry sent instead of it, and the text. */
    fun fits(base: String): Boolean = 2 * (base.toByteArray().size + BlogFeedCache.POST_BYTES) <= ROW_BYTES

    /** Whether [row], with the entry it sends, takes no more than an edit may: the check by the actual bytes of every text it stores. */
    fun fits(row: Draft): Boolean = with(row) { listOf(account, slot, itemId, atomId, title, body, base, op, opState, opEntry) }
        .sumOf { it?.toByteArray()?.size ?: 0 } <= ROW_BYTES

    /** Whether Tatrak can rewrite the entry without losing what it does not show: plain text only, and nothing the parser dropped. */
    fun editable(entry: Element): Boolean {
        val texts = entry.children.filter { it.namespace == PostReader.ATOM && it.name in listOf("title", "content", "summary") }
        return faithful(entry) && texts.count { it.name == "content" } == 1 && texts.count { it.name == "title" } <= 1 && texts.none {
            it.name == "summary" || it.children.isNotEmpty() || it.getAttribute("src") != null || it.getAttribute("type") !in listOf(null, "text")
        }
    }

    fun text(entry: Element, name: String): String = entry.child(name)?.content.orEmpty()

    /** Whether [a] carries the text sent as [b]; a server may add to an entry it accepts. */
    fun same(a: Element, b: Element?): Boolean = b != null && listOf("id", "updated", "title", "content").all { text(a, it) == text(b, it) }

    /** Whether the server still holds exactly the entry stored as [stored]; false when that cannot be told. */
    fun unchanged(held: Element, stored: String?): Boolean =
        faithful(held) && parsed(stored)?.let { revision(it) == revision(parse(xml(held))) } == true

    /** A digest of everything an entry holds: another one for any change, whether or not Tatrak shows it. */
    fun revision(entry: Element): String {
        val digest = MessageDigest.getInstance("SHA-256")
        // Each part with its length, so no two entries give the same bytes.
        fun add(part: String) = part.toByteArray().let { digest.update("${it.size}:".toByteArray()); digest.update(it) }
        fun visit(element: Element) {
            add(element.name)
            add(element.namespace.orEmpty())
            val attributes = element.attributes.filterKeys { it != "xmlns" }.toSortedMap()
            add("${attributes.size}")
            attributes.forEach { (name, value) -> add(name); add(value) }
            add(element.content.orEmpty())
            add("${element.children.size}")
            element.children.forEach(::visit)
        }
        visit(entry)
        return digest.digest().toHexString()
    }

    /** The entry alone as XML: the writer takes only the model's classes, so it goes in an item that is cut off again. */
    fun xml(entry: Element): String =
        StreamElementWriter.asStringUnchecked(PubSub.Item().apply { addChild(entry) }).substringAfter('>').substringBeforeLast('<')

    /** An entry stored by [xml]. */
    fun parse(xml: String): Element = XmlReader().use { reader ->
        reader.setInputStream(xml.byteInputStream())
        reader.readElement(reader.readTag() as? Tag.Start ?: throw IOException("no entry"))
    }

    /** As [parse]; null when nothing readable is stored. */
    fun parsed(xml: String?): Element? = try {
        xml?.let(::parse)
    } catch (_: IOException) {
        null
    }

    private fun Element.child(name: String): Element? = findChild(name, PostReader.ATOM)

    /** An empty text leaves an empty element, as the stream's parser reads it. */
    private fun Element.setText(text: String) {
        content = text.takeIf { it.isNotEmpty() }
    }
}
