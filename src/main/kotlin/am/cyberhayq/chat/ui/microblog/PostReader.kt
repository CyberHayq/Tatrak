package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogPublisher
import eu.siacs.conversations.xml.Element
import eu.siacs.conversations.xmpp.XmppConnection
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.stanza.Iq
import kotlinx.coroutines.TimeoutCancellationException
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import kotlin.coroutines.cancellation.CancellationException

internal sealed interface PostResult {
    /**
     * [revision] is the whole entry's [BlogPublisher.revision], null when it is not known. [body] is the visible text,
     * [rich] the Markdown it comes from (null for plain text), [format] the one the entry states or its length gives.
     */
    data class Content(
        val title: String?,
        val body: String?,
        val edited: Boolean = false,
        val revision: String? = null,
        val rich: String? = null,
        val format: BlogMarkdown.Format? = null,
    ) : PostResult {
        val article: Boolean get() = (format ?: BlogMarkdown.format(body.orEmpty())) == BlogMarkdown.Format.ARTICLE
    }
    enum class Failure : PostResult { Denied, Unavailable, Connection, Server, Invalid, Unsupported }
}

internal object PostReader {
    internal const val ATOM = "http://www.w3.org/2005/Atom"
    /** How long a request waits for its answer. */
    internal const val DEADLINE = 15_000L
    /** The deepest nesting a post may have: Tatrak's own XHTML stays far below it. */
    private const val MAX_DEPTH = 32
    /**
     * The most a whole entry may hold, the namespace counted again in each element as it is hashed again in each: a long one
     * over thousands of empty elements turned a small post into hundreds of megabytes of work.
     */
    internal const val ENTRY_BYTES = 2 * 1024 * 1024
    /** The elements of an entry [content] takes its text and format from. */
    private val READ = setOf("title", "summary", "content", "blog")
    const val PUBSUB_ERRORS = "http://jabber.org/protocol/pubsub#errors"

    fun request(link: PostLink.Item): Iq = Iq(Iq.Type.GET).apply {
        to = link.publisher
        addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).apply {
            setNode(MICROBLOG_NODE)
            addExtension(PubSub.Item()).id = link.id
        }
    }

    suspend fun read(connection: XmppConnection, link: PostLink.Item): PostResult = try {
        // The connection correlates the response ID and validates the sender.
        val response = send(connection, request(link))
        BlogMarkdown.reading(!within(response, BlogMarkdown.SMALL)) { decode(response, link.id) { it.copy(revision = BlogPublisher.revision(this)) } }
    } catch (_: TimeoutCancellationException) {
        PostResult.Failure.Connection
    } catch (_: TimeoutException) {
        PostResult.Failure.Connection
    } catch (error: IqErrorException) {
        failure(error)
    }

    fun decode(response: Iq, itemId: String, complete: Element.(PostResult.Content) -> PostResult = { it }): PostResult {
        val items = response.getOnlyExtension(PubSub::class.java)
            ?.getOnlyExtension(PubSub.ItemsWrapper::class.java)
            ?.takeIf { it.node == MICROBLOG_NODE } ?: return PostResult.Failure.Invalid
        if (items.children.isEmpty()) return PostResult.Failure.Unavailable
        val item = (items.children.singleOrNull() as? PubSub.Item)
            ?.takeIf { it.id == itemId } ?: return PostResult.Failure.Invalid
        val entry = item.children.singleOrNull()
            ?.takeIf { it.name == "entry" && it.namespace == ATOM } ?: return PostResult.Failure.Invalid
        return bounded(entry)?.let { entry.complete(it.first) } ?: PostResult.Failure.Unsupported
    }

    /**
     * The entry's text and its UTF-8 bytes when it keeps within one post's bound, the one the composer counts: the title
     * and the Markdown, or the plain text (rich-plan Decision 10). The feed (BlogFeedCache) and the post read it alike, and
     * Publish checks it first (review of the 3b-1 fixes, round 3, 3). Before anything parses it, each element read here keeps
     * near that bound, with room for its attributes, and the XHTML near twice it, as it holds a bare link's address twice:
     * one post cannot fill the screen's memory. The rest, an ID or another app's extension, is not shown and only counts in
     * [ENTRY_BYTES], so the author can still open the post and delete it.
     */
    internal fun bounded(entry: Element): Pair<PostResult.Content, Int>? {
        val near = { element: Element -> (if (element.getAttribute("type") == "xhtml") 2 else 1) * BlogFeedCache.POST_BYTES + 1024 }
        if (!within(entry, ENTRY_BYTES, names = true) || !entry.children.all { it.name !in READ || within(it, near(it)) }) return null
        val text = content(entry) ?: return null
        val parts = listOfNotNull(text.title, text.rich ?: text.body)
        if (parts.sumOf { it.length } > BlogFeedCache.POST_BYTES) return null
        val bytes = parts.sumOf { it.toByteArray(Charsets.UTF_8).size }
        return if (bytes > BlogFeedCache.POST_BYTES) null else text to bytes
    }

    /**
     * Whether [element] keeps within one post's bound before anything parses it: the UTF-8 bytes of all its text and
     * attribute values, nested ones too, in a bounded number of elements and depth (code review of the 3b-1 fixes, 5). With
     * [names] also each element's namespace and the names, all that [BlogPublisher.revision] hashes.
     */
    internal fun within(element: Element, limit: Int = BlogFeedCache.POST_BYTES, names: Boolean = false): Boolean {
        var bytes = 0L
        var count = 0
        val open = ArrayDeque<Pair<Element, Int>>().apply { add(element to 0) }
        while (open.isNotEmpty()) {
            val (next, depth) = open.removeLast()
            if (++count > limit || depth > MAX_DEPTH) return false
            val named = if (names) listOfNotNull(next.name, next.namespace) + next.attributes.keys else emptyList()
            for (text in listOfNotNull(next.content) + next.attributes.values + named) {
                // A UTF-16 unit is at least a byte: a text longer than the bound is not encoded to be measured.
                if (text.length > limit) return false
                bytes += text.toByteArray().size
            }
            if (bytes > limit) return false
            next.children.forEach { open.addLast(it to depth + 1) }
        }
        return true
    }

    /** The entry's text (rich-plan Decision 4): a text content is Markdown next to an XHTML one or Tatrak's extension. */
    internal fun content(entry: Element): PostResult.Content? {
        val title = entry.plainText("title")
        val xhtml = entry.children.firstOrNull { it.name == "content" && it.namespace == ATOM && it.getAttribute("type") == "xhtml" }
        val extension = entry.findChild("blog", BlogPublisher.EXTENSION)
        val text = entry.plainText("content")
        val rich = text?.takeIf { xhtml != null || extension != null }
        val format = BlogMarkdown.Format.of(extension?.getAttribute("format"))
        if (rich != null) {
            val body = BlogMarkdown.visibleText(rich)
            // A title derived from the text is not shown: the same words open the body (Decision 2).
            return PostResult.Content(title?.takeUnless { it == BlogMarkdown.derive(body) }, body, entry.isEdited(), rich = rich, format = format)
        }
        // A summary beside an XHTML content is its whole text; the parsed tree loses the text between elements.
        val body = text ?: entry.plainText("summary") ?: xhtml?.let(::treeText)?.takeIf(String::isNotEmpty)
        if (title == null && body == null) return null
        return PostResult.Content(title, body?.takeUnless { it == title }, entry.isEdited(), format = format)
    }

    /** The text the parser kept of an XHTML content, a paragraph per block, without images (Decision 4). */
    private fun treeText(content: Element): String = buildList {
        fun inline(element: Element): String = when (element.name) {
            "br" -> "\n"
            "img", "ul", "ol" -> ""
            else -> element.content.orEmpty() + element.children.joinToString("") { inline(it) }
        }
        fun visit(element: Element) {
            if (element.name in listOf("div", "ul", "ol", "blockquote")) {
                // The parser keeps a container's own text apart from its children (code review 3b-1, 12).
                add(element.content.orEmpty().trim())
                return element.children.forEach(::visit)
            }
            add(inline(element).trim())
            element.children.filter { it.name == "ul" || it.name == "ol" }.forEach(::visit)
        }
        content.children.forEach(::visit)
    }.filter(String::isNotEmpty).joinToString("\n\n")

    /** Whether the author changed the post after publishing it, to the second. */
    private fun Element.isEdited(): Boolean {
        fun time(name: String) = findChild(name, ATOM)?.content?.trim()?.takeIf { it.length <= 40 }
            ?.let { runCatching { Instant.parse(it) }.getOrNull() }?.truncatedTo(ChronoUnit.SECONDS)
        return (time("updated") ?: return false) > (time("published") ?: return false)
    }

    internal suspend fun send(connection: XmppConnection, iq: Iq): Iq {
        val future = connection.sendIqPacket(iq)
        try {
            return withTimeout(DEADLINE) { future.await() }
        } catch (e: CancellationException) {
            // An answer that arrived before the caller was cancelled still counts: a removal must apply.
            if (!future.isDone || future.isCancelled) throw e
            try {
                return future.get()
            } catch (failure: ExecutionException) {
                throw failure.cause as? IqErrorException ?: e
            }
        }
    }

    fun failure(error: IqErrorException): PostResult.Failure = when (error.errorCondition) {
        is Condition.Forbidden, is Condition.NotAuthorized -> PostResult.Failure.Denied
        is Condition.NotAllowed -> if (error.error?.findChild("closed-node", PUBSUB_ERRORS) != null) {
            PostResult.Failure.Denied
        } else {
            PostResult.Failure.Server
        }
        is Condition.ItemNotFound -> PostResult.Failure.Unavailable
        is Condition.RemoteServerTimeout, is Condition.RemoteServerNotFound -> PostResult.Failure.Connection
        else -> PostResult.Failure.Server
    }

    private fun Element.plainText(name: String): String? = children.firstNotNullOfOrNull {
        if (it.name == name && it.namespace == ATOM && it.children.isEmpty() &&
            it.getAttribute("src") == null && it.getAttribute("type") in listOf(null, "text")
        ) {
            it.content?.trim()?.takeIf(String::isNotEmpty)
        } else {
            null
        }
    }
}

internal suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { continuation ->
    Futures.addCallback(this, object : FutureCallback<T> {
        override fun onSuccess(result: T) = continuation.resume(result)
        override fun onFailure(t: Throwable) = continuation.resumeWithException(t)
    }, MoreExecutors.directExecutor())
    continuation.invokeOnCancellation { cancel(false) }
}
