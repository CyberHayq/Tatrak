package am.cyberhayq.chat.ui.microblog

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
    /** [revision] is the whole entry's [BlogPublisher.revision], null when it is not known. */
    data class Content(val title: String?, val body: String?, val edited: Boolean = false, val revision: String? = null) : PostResult
    enum class Failure : PostResult { Denied, Unavailable, Connection, Server, Invalid, Unsupported }
}

internal object PostReader {
    internal const val ATOM = "http://www.w3.org/2005/Atom"
    /** How long a request waits for its answer. */
    internal const val DEADLINE = 15_000L
    private const val PUBSUB_ERRORS = "http://jabber.org/protocol/pubsub#errors"

    fun request(link: PostLink.Item): Iq = Iq(Iq.Type.GET).apply {
        to = link.publisher
        addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).apply {
            setNode(MICROBLOG_NODE)
            addExtension(PubSub.Item()).id = link.id
        }
    }

    suspend fun read(connection: XmppConnection, link: PostLink.Item): PostResult = try {
        // The connection correlates the response ID and validates the sender.
        decode(send(connection, request(link)), link.id) { it.copy(revision = BlogPublisher.revision(this)) }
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
        return content(entry)?.let { entry.complete(it) } ?: PostResult.Failure.Unsupported
    }

    internal fun content(entry: Element): PostResult.Content? {
        val title = entry.plainText("title")
        val body = entry.plainText("content") ?: entry.plainText("summary")
        if (title == null && body == null) return null
        return PostResult.Content(title, body?.takeUnless { it == title }, entry.isEdited())
    }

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
