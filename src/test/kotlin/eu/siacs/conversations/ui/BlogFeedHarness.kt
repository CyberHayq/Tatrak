package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import android.provider.Settings
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.xml.Tag
import eu.siacs.conversations.xml.XmlReader
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.XmppConnection
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.error.Error
import im.conversations.android.xmpp.model.pubsub.PubSub
import im.conversations.android.xmpp.model.rsm.Set as RsmSet
import im.conversations.android.xmpp.model.stanza.Iq
import im.conversations.android.xmpp.model.stanza.Message
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteDatabase as EncryptedDatabase
import org.junit.rules.TemporaryFolder
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers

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
