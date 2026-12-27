package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import android.provider.Settings
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.xml.Element
import eu.siacs.conversations.xml.Namespace
import eu.siacs.conversations.xml.Tag
import eu.siacs.conversations.xml.XmlReader
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import eu.siacs.conversations.xmpp.manager.DiscoManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.disco.info.InfoQuery
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.error.Error
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.rsm.Set as RsmSet
import im.conversations.android.xmpp.model.stanza.Iq
import im.conversations.android.xmpp.model.stanza.Message
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeoutException
import java.util.function.Consumer
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase
import org.junit.rules.TemporaryFolder
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

internal val BLOG_PUBLISHER: Jid = Jid.of("blogger@example.com")

/** An author on no account's roster, whose page requests [BlogFeedHarness] records like [BLOG_PUBLISHER]'s. */
internal val OUTSIDER: Jid = Jid.of("outsider@example.net")

/**
 * The two-account blog fixture of [BlogFeedFlowsTest] and [BlogLiveUpdatesTest]: both accounts list
 * [BLOG_PUBLISHER], their microblog page requests are recorded in [requests], and storage runs on
 * platform SQLite. Needs the shadows those classes configure.
 */
internal class BlogFeedHarness(private val temp: TemporaryFolder) {
    /** [set] is the request's RSM `<set>`, null when it has none. */
    data class FeedRequest(val account: String, val publisher: Jid, val items: PubSub.ItemsWrapper, val response: SettableFuture<Iq>, val set: RsmSet?)

    lateinit var service: ReviewFlowsTest.TestService
    val requests = CopyOnWriteArrayList<FeedRequest>()
    /** Answers every recorded request when set; otherwise only [BLOG_PUBLISHER]'s, [OUTSIDER]'s and the accounts' own are recorded and the rest denied. */
    var automaticReply: ((Jid, SettableFuture<Iq>) -> Unit)? = null
    /** How the database backend is handed to the service, for a caller that must wait for its UI first. */
    var onIdle: (() -> Unit) -> Unit = { it() }
    var readerDatabase: SQLiteDatabase? = null
        private set
    private var events = 0

    fun start(context: android.content.Context) {
        // The cache trusts a stored validation only within the boot that wrote it.
        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 1)
        service = ReviewFlowsTest.TestService(context)
        // The compose rule does not wait for the database thread.
        service.blogFeedCache.executor = MoreExecutors.directExecutor()
        for (account in listOf(service.a, service.b)) {
            account.online = true
            account.roster.getContact(BLOG_PUBLISHER).setOption(Contact.Options.IN_ROSTER)
            recordPageRequests(account, service)
        }
    }

    fun stop() {
        readerDatabase?.close()
    }

    /** Gives [account] a connection that records its microblog page requests instead of sending them. */
    fun recordPageRequests(account: ReviewFlowsTest.TestAccount, service: ReviewFlowsTest.TestService) {
        account.xmppConnection = object : XmppConnection(account, service) {
            override fun sendIqPacket(request: Iq): SettableFuture<Iq> =
                SettableFuture.create<Iq>().also { future ->
                    val wrapper = request.getOnlyExtension(PubSub::class.java)
                        ?.getOnlyExtension(PubSub.ItemsWrapper::class.java)
                    val author = request.to
                    val reply = automaticReply
                    val recorded = author == BLOG_PUBLISHER || author == OUTSIDER || service.accounts.any { it.jid.asBareJid() == author }
                    if (author != null && (recorded || reply != null) && wrapper?.node == MICROBLOG_NODE) {
                        requests += FeedRequest(account.uuid, author, wrapper, future, request.getOnlyExtension(PubSub::class.java)?.getOnlyExtension(RsmSet::class.java))
                        reply?.invoke(author, future)
                    } else {
                        future.setException(IqErrorException(denied()))
                    }
                }
        }
    }

    fun connectReaderDatabase(seed: (SQLiteDatabase) -> Unit = {}): SQLiteDatabase {
        val file = temp.newFile("reader.db")
        val backend = DatabaseBackend.isolated(service.applicationContext, "unused", ByteArray(0))
        fun open() = SQLiteDatabase.openOrCreateDatabase(file, null).also {
            it.setForeignKeyConstraintsEnabled(true)
            PlatformDatabase.sqlite = it
        }
        val db = open()
        backend.onCreate(Shadow.newInstanceOf(EncryptedDatabase::class.java))
        for (account in service.accounts) {
            db.execSQL("INSERT INTO accounts (uuid, username, server) VALUES (?, ?, 'example.com')", arrayOf(account.uuid, account.jid.local))
        }
        seed(db)
        // Seeded rows were validated on this boot's monotonic clock, as long ago as their wall-clock age.
        db.execSQL(
            "UPDATE tatrak_blog_post SET validated_boot = 1, validated_elapsed = ? - (? - validated_at)",
            arrayOf<Any>(SystemClock.elapsedRealtime(), System.currentTimeMillis()),
        )
        db.close()
        readerDatabase = open()
        onIdle { service.databaseBackend = backend }
        return checkNotNull(readerDatabase)
    }

    /** A new service on the same storage, its accounts offline with the same UUIDs and roster. */
    fun restartOfflineReaderService(db: SQLiteDatabase): ReviewFlowsTest.TestService {
        val path = db.path
        db.close()
        readerDatabase = SQLiteDatabase.openOrCreateDatabase(path, null).also {
            it.setForeignKeyConstraintsEnabled(true)
            PlatformDatabase.sqlite = it
        }
        val restarted = ReviewFlowsTest.TestService(service.applicationContext)
        for ((old, fresh) in listOf(service.a to restarted.a, service.b to restarted.b)) {
            ReflectionHelpers.setField(fresh, "uuid", old.uuid)
            for (contact in old.roster.contacts.filter { it.showInRoster() }) {
                fresh.roster.getContact(contact.address).setOption(Contact.Options.IN_ROSTER)
            }
            fresh.online = false
        }
        restarted.databaseBackend = service.databaseBackend
        restarted.blogFeedCache.executor = MoreExecutors.directExecutor()
        return restarted
    }

    /** Passes a PubSub event for the microblog node to [account]'s connection, as the stream delivers it. */
    fun deliver(account: ReviewFlowsTest.TestAccount, event: String, from: Jid = BLOG_PUBLISHER) {
        val wire = "<message xmlns='jabber:client' type='headline' from='$from' to='${account.jid.asBareJid()}' id='event-${events++}'>" +
            "<event xmlns='http://jabber.org/protocol/pubsub#event'>$event</event></message>"
        val message = XmlReader().use { reader ->
            reader.setInputStream(wire.byteInputStream())
            reader.readElement(reader.readTag() as Tag.Start, Message::class.java)
        }
        ReflectionHelpers.getField<Consumer<Message>>(account.xmppConnection, "messageListener").accept(message)
    }

    /** Stores a fresh page of [ids] titled "Stored <id>" as [account]'s copy of [publisher]'s blog. */
    fun storeFresh(vararg ids: String, account: String = service.a.uuid, publisher: Jid = BLOG_PUBLISHER) {
        val now = System.currentTimeMillis()
        val rows = ids.map { BlogFeedCache.Row(publisher.toString(), it, null, "Stored $it", null, now, now) }
        runBlocking { check(service.blogFeedCache.replace(account, publisher.toString(), rows, now)) }
    }
}

internal fun postPage(
    published: String = "2026-12-21T12:00:00Z",
    title: String? = "A post for Alice",
    body: String? = "A visible blog entry.",
    id: String = "older+entry",
    publisher: Jid = BLOG_PUBLISHER,
) = Iq(Iq.Type.RESULT).apply {
    from = publisher
    addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).apply {
        setNode(MICROBLOG_NODE)
        addExtension(PubSub.Item()).apply {
            this.id = id
            val atom = "http://www.w3.org/2005/Atom"
            val entry = addChild("entry", atom)
            entry.addChild("id", atom).setContent("urn:tatrak:fixture:atom-entry")
            title?.let { entry.addChild("title", atom).setContent(it) }
            body?.let { entry.addChild("content", atom).setContent(it) }
            entry.addChild("published", atom).setContent(published)
        }
    }
}

/** The `<items>` of an item event for the microblog node. */
internal fun published(id: String, title: String) =
    "<items node='$MICROBLOG_NODE'><item id='$id'><entry xmlns='http://www.w3.org/2005/Atom'>" +
        "<title>$title</title><content>$title body</content><published>2026-12-22T10:00:00Z</published></entry></item></items>"

internal fun Iq.withSecondPost(published: String = "1970-01-01T00:00:02Z") = apply {
    getOnlyExtension(PubSub::class.java)!!.getOnlyExtension(PubSub.ItemsWrapper::class.java)!!
        .addExtension(PubSub.Item()).apply {
            id = "between"
            val atom = "http://www.w3.org/2005/Atom"
            val entry = addChild("entry", atom)
            entry.addChild("title", atom).setContent("Between")
            entry.addChild("published", atom).setContent(published)
        }
}

internal fun errorFrom(condition: Condition, publisher: Jid = BLOG_PUBLISHER) = Iq(Iq.Type.ERROR).apply {
    from = publisher
    addExtension(Error()).setCondition(condition)
}

internal fun denied() = errorFrom(Condition.Forbidden())

internal fun serverError() = errorFrom(Condition.InternalServerError())

internal fun emptyPage() = Iq(Iq.Type.RESULT).apply {
    from = BLOG_PUBLISHER
    addExtension(PubSub()).addExtension(PubSub.ItemsWrapper()).setNode(MICROBLOG_NODE)
}

internal fun storedItems(db: SQLiteDatabase, account: String): List<String> = db.rawQuery(
    "SELECT item_id FROM tatrak_blog_post WHERE account_uuid = ? ORDER BY item_id", arrayOf(account),
).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

/**
 * [owner]'s own PubSub service for its microblog node, answering with the replies Prosody and ejabberd gave the
 * probe in `knowledge/egm/blogs/evidence/publish-config.txt`. Keeps every IQ sent to it in [requests].
 */
internal class BlogServer(private val owner: Jid) {
    enum class Kind { CONFIG, CREATE, CONFIGURE, PUBLISH, RETRACT, ITEM, PAGE, OTHER }

    /** [LOST]: applied, but its answer waits for [Request.release]. [DROPPED]: never reached the server. */
    enum class Fault { LOST, DROPPED }

    class Request(val kind: Kind, val iq: Iq, val reply: SettableFuture<Iq>) {
        internal var answer: Iq? = null

        /** The late answer of a [Fault.LOST] request. */
        fun release() = answer(checkNotNull(answer))

        internal fun answer(iq: Iq) {
            if (iq.type == Iq.Type.ERROR) reply.setException(IqErrorException(iq)) else reply.set(iq)
        }
    }

    /** [limit] is the raw `max_items`; [items] holds the raw entries by item ID, the newest last. */
    class Node(var access: String = "presence", var persist: Boolean = true, var limit: String = "1000", val items: LinkedHashMap<String, String> = LinkedHashMap())

    /** Null while the blog does not exist. */
    var node: Node? = null
    var features = listOf(Namespace.PUB_SUB_PUBLISH_OPTIONS, Namespace.PUB_SUB_CONFIG_NODE_MAX)

    /** The most posts a node may keep, null for no maximum; the form states it as the field's `<range max>` when [statesMost]. */
    var most: Int? = null
    var statesMost = true

    /** Fields left out of the configuration form; [sendsForm] false leaves out the whole form. */
    val hidden = HashSet<String>()
    var sendsForm = true

    /** Runs before a request is handled, so a test can change the node between two of them. */
    var before: (Kind) -> Unit = {}
    val requests = CopyOnWriteArrayList<Request>()
    private val faults = ArrayList<Pair<Kind, Any>>()

    /** The next request of [kind] meets [fault]. */
    fun next(kind: Kind, fault: Fault) {
        faults += kind to fault
    }

    /** The next request of [kind] is refused with [condition] and changes nothing. */
    fun refuse(kind: Kind, condition: String) {
        faults += kind to condition
    }

    /** The next request of [kind] is answered with [xml] in its result and changes nothing. */
    fun answer(kind: Kind, xml: String) {
        faults += kind to result(xml)
    }

    fun sent(vararg kinds: Kind): List<Request> = requests.filter { it.kind in kinds }

    /** What the connection does to the unanswered requests of a stream that ends. */
    fun disconnect() = requests.filter { !it.reply.isDone }.forEach { it.reply.setException(TimeoutException()) }

    /** Gives [account] a connection to this server; IQs to others go where its connection sent them before. */
    fun connect(account: ReviewFlowsTest.TestAccount, service: ReviewFlowsTest.TestService) {
        val others = account.xmppConnection
        val connection = object : XmppConnection(account, service) {
            override fun sendIqPacket(request: Iq): ListenableFuture<Iq> =
                if (request.to == null || request.to == owner) take(request) else others.sendIqPacket(request)
        }
        account.xmppConnection = connection
        seedFeatures(account)
    }

    /** Stores [features] as the disco result of [account]'s own address. */
    fun seedFeatures(account: ReviewFlowsTest.TestAccount) = ReflectionHelpers.callInstanceMethod<Unit>(
        account.xmppConnection.getManager(DiscoManager::class.java),
        "put",
        ClassParameter.from(Jid::class.java, owner),
        ClassParameter.from(InfoQuery::class.java, InfoQuery(emptyList(), features)),
    )

    private fun take(iq: Iq): SettableFuture<Iq> {
        val request = Request(kind(iq), iq, SettableFuture.create())
        requests += request
        before(request.kind)
        val fault = faults.firstOrNull { it.first == request.kind }?.also { faults -= it }?.second
        when (fault) {
            Fault.DROPPED -> Unit
            Fault.LOST -> request.answer = parse(handle(request))
            is String -> request.answer(parse(if (fault.startsWith("<")) fault else error(fault)))
            else -> request.answer(parse(handle(request)))
        }
        return request.reply
    }

    private fun kind(iq: Iq): Kind {
        val pubsub = iq.children.singleOrNull { it.name == "pubsub" } ?: return Kind.OTHER
        val action = pubsub.children.firstOrNull { it.getAttribute("node") == MICROBLOG_NODE } ?: return Kind.OTHER
        val set = iq.type == Iq.Type.SET
        return when (pubsub.namespace to action.name) {
            Namespace.PUB_SUB_OWNER to "configure" -> if (set) Kind.CONFIGURE else Kind.CONFIG
            Namespace.PUB_SUB to "create" -> Kind.CREATE
            Namespace.PUB_SUB to "publish" -> Kind.PUBLISH
            Namespace.PUB_SUB to "retract" -> Kind.RETRACT
            Namespace.PUB_SUB to "items" -> if (action.children.isEmpty()) Kind.PAGE else Kind.ITEM
            else -> Kind.OTHER
        }
    }

    private fun handle(request: Request): String {
        val pubsub = request.iq.children.singleOrNull { it.name == "pubsub" }
        val held = node
        return when (request.kind) {
            Kind.CONFIG -> if (held == null) error("item-not-found") else {
                result("<pubsub xmlns='${Namespace.PUB_SUB_OWNER}'><configure node='$MICROBLOG_NODE'>${if (sendsForm) form(held) else ""}</configure></pubsub>")
            }
            Kind.CREATE -> {
                val wanted = pubsub!!.findChild("configure")?.findChild("x")?.fields().orEmpty()
                if (held != null) error("conflict") else if (refuses(wanted[MAX_ITEMS])) outOfBounds() else {
                    node = Node(wanted[ACCESS] ?: "presence", wanted[PERSIST] != "0", wanted[MAX_ITEMS] ?: "20")
                    result("")
                }
            }
            Kind.CONFIGURE -> {
                val wanted = pubsub!!.findChild("configure")?.findChild("x")?.fields().orEmpty()
                if (held == null) error("item-not-found") else if (refuses(wanted[MAX_ITEMS])) outOfBounds() else {
                    wanted[ACCESS]?.let { held.access = it }
                    wanted[MAX_ITEMS]?.let { held.limit = it }
                    result("")
                }
            }
            Kind.PUBLISH -> {
                val options = pubsub!!.findChild("publish-options")?.findChild("x")?.fields().orEmpty()
                val target = held ?: Node(options[ACCESS] ?: "presence", options[PERSIST] != "0", "1").also { node = it }
                val access = options[ACCESS]
                val persist = options[PERSIST]
                if (access != null && access != target.access) return mismatch("access_model")
                if (persist != null && (persist == "1" || persist == "true") != target.persist) return mismatch("persist_items")
                val item = pubsub.findChild("publish")!!.findChild("item")!!
                val id = checkNotNull(item.getAttribute("id")) { "a post was published without an item ID" }
                // As Prosody does: an edited post moves to the end; ejabberd leaves it in its place.
                target.items.remove(id)
                target.items[id] = item.children.single().xml()
                val keep = target.limit.toIntOrNull() ?: most ?: Int.MAX_VALUE
                while (target.items.size > keep) target.items.remove(target.items.keys.first())
                result("<pubsub xmlns='${Namespace.PUB_SUB}'><publish node='$MICROBLOG_NODE'><item id='$id'/></publish></pubsub>")
            }
            Kind.RETRACT -> {
                val id = pubsub!!.findChild("retract")!!.findChild("item")!!.getAttribute("id")
                if (held?.items?.remove(id) == null) error("item-not-found") else result("")
            }
            Kind.ITEM -> if (held == null) error("item-not-found") else {
                val wanted = pubsub!!.findChild("items")!!.children.map { it.getAttribute("id") }
                page(held.items.filterKeys { it in wanted })
            }
            Kind.PAGE -> if (held == null) error("item-not-found") else {
                val most = pubsub!!.findChild("items")!!.getAttribute("max_items")?.toInt() ?: Int.MAX_VALUE
                page(held.items.entries.toList().takeLast(most).associate { it.key to it.value })
            }
            Kind.OTHER -> error("forbidden", "auth")
        }
    }

    private fun refuses(limit: String?) = when (limit) {
        null -> false
        "max" -> Namespace.PUB_SUB_CONFIG_NODE_MAX !in features
        else -> limit.toInt() > (most ?: Int.MAX_VALUE)
    }

    private fun form(node: Node): String {
        val range = most?.takeIf { statesMost }?.let {
            "<validate xmlns='http://jabber.org/protocol/xdata-validate' datatype='pubsub:integer-or-max'><range max='$it' min='1'/></validate>"
        }.orEmpty()
        val fields = listOf(
            "FORM_TYPE" to "<value>${Namespace.PUB_SUB}#node_config</value>",
            ACCESS to "<value>${node.access}</value>",
            PERSIST to "<value>${if (node.persist) 1 else 0}</value>",
            MAX_ITEMS to "$range<value>${node.limit}</value>",
            "pubsub#notify_retract" to "<value>1</value>",
        )
        return "<x xmlns='jabber:x:data' type='form'>" +
            fields.filter { it.first !in hidden }.joinToString("") { (name, value) -> "<field var='$name'>$value</field>" } + "</x>"
    }

    private fun page(items: Map<String, String>) = result(
        "<pubsub xmlns='${Namespace.PUB_SUB}'><items node='$MICROBLOG_NODE'>" +
            items.entries.joinToString("") { (id, entry) -> "<item id='$id'>$entry</item>" } + "</items></pubsub>",
    )

    private fun result(content: String) = "<iq xmlns='jabber:client' type='result' id='reply' from='$owner'>$content</iq>"

    private fun error(condition: String, type: String = "cancel", more: String = "") =
        "<iq xmlns='jabber:client' type='error' id='reply' from='$owner'><error type='$type'>" +
            "<$condition xmlns='urn:ietf:params:xml:ns:xmpp-stanzas'/>$more</error></iq>"

    private fun outOfBounds() = error("bad-request", "modify", "<text xmlns='urn:ietf:params:xml:ns:xmpp-stanzas'>max_items: out of bounds</text>")

    private fun mismatch(field: String) = error(
        "conflict", "cancel",
        "<text xmlns='urn:ietf:params:xml:ns:xmpp-stanzas'>Field does not match: $field</text><precondition-not-met xmlns='${Namespace.PUB_SUB_ERROR}'/>",
    )

    private fun parse(xml: String): Iq = parseElement(xml) as Iq

    companion object {
        const val ACCESS = "pubsub#access_model"
        const val PERSIST = "pubsub#persist_items"
        const val MAX_ITEMS = "pubsub#max_items"
    }
}

/** [xml] read by the stream's parser. */
internal fun parseElement(xml: String): Element = XmlReader().use { reader ->
    reader.setInputStream(xml.byteInputStream())
    reader.readElement(reader.readTag() as Tag.Start)
}

/** The values of a data form by field name. */
internal fun Element.fields(): Map<String, String?> =
    children.filter { it.name == "field" }.associate { it.getAttribute("var") to it.findChild("value")?.content }

/** This element as XML with sorted attributes, so equal elements give equal text. */
internal fun Element.xml(within: String? = null): String {
    fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace("'", "&apos;")
    val space = namespace ?: within
    val declared = if (space != within && space != null) " xmlns='$space'" else ""
    val attributes = getAttributes().filterKeys { it != "xmlns" }.toSortedMap().entries.joinToString("") { (name, value) -> " $name='${escape(value)}'" }
    return "<$name$declared$attributes>${content?.let(::escape).orEmpty()}${children.joinToString("") { it.xml(space) }}</$name>"
}

/** Runs [test] as a release build, which has no blogs. */
internal fun withoutBlogs(test: () -> Unit) {
    Blogs.enabled = false
    try {
        test()
    } finally {
        Blogs.enabled = true
    }
}
