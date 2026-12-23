package eu.siacs.conversations.ui

import am.cyberhayq.chat.scheduled.PlatformDatabase
import am.cyberhayq.chat.ui.microblog.ContactsFeed
import am.cyberhayq.chat.ui.microblog.ContactsFeedInput
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.entities.Contact
import eu.siacs.conversations.xml.Tag
import eu.siacs.conversations.xml.XmlReader
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.BlockingManager
import eu.siacs.conversations.xmpp.manager.DiscoManager
import im.conversations.android.xmpp.IqErrorException
import im.conversations.android.xmpp.ServiceDescription
import im.conversations.android.xmpp.model.error.Condition
import im.conversations.android.xmpp.model.stanza.Message
import java.time.Duration
import java.util.concurrent.TimeoutException
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

/** PEP events for the microblog node: the receiving account rereads its cached page, never the event's payload. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    shadows = [
        ReviewFlowsTest.NoAxolotlStore::class,
        ReviewFlowsTest.NoPushRenewal::class,
        ReviewFlowsTest.SearchTaskShadow::class,
        BlogFeedFlowsTest.FailingOpenDatabase::class,
        PlatformDatabase::class,
    ],
)
class BlogLiveUpdatesTest {
    @get:Rule val temp = TemporaryFolder()

    private val h = BlogFeedHarness(temp)
    private val service get() = h.service
    private val publisher = BLOG_PUBLISHER
    private val requests get() = h.requests
    private var events = 0

    @Before
    fun start() {
        h.start(ApplicationProvider.getApplicationContext())
        // Record every microblog request, for any publisher, and leave it unanswered until a test answers it.
        h.automaticReply = { _, _ -> }
    }

    @After
    fun stop() {
        shadowOf(Looper.getMainLooper()).idle()
        h.stop()
    }

    // 1
    @Test
    fun discoAdvertisesMicroblogNotifications() {
        val features = ReflectionHelpers.callInstanceMethod<ServiceDescription>(
            service.a.xmppConnection.getManager(DiscoManager::class.java), "getServiceDescription",
        ).features()
        assertTrue("features: $features", "urn:xmpp:microblog:0+notify" in features)
    }

    // 2
    @Test
    fun itemEventRereadsTheCachedPageUnderTheReceivingAccount() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        h.storeFresh("older+entry", account = service.b.uuid)
        val (input, feed) = openFeed()
        assertEquals(listOf("Stored older+entry"), titles(feed, input))

        deliver(service.a, published("older+entry", "Event payload"))
        val request = singleRequest()
        assertEquals(service.a.uuid, request.account)
        assertEquals(publisher, request.publisher)
        assertEquals("20", request.items.getAttribute("max_items"))
        request.response.set(postPage(title = "Reread text"))

        settle { titles(feed, input) == listOf("Reread text") }
        assertEquals(listOf("Reread text"), titles(feed, input))
        assertEquals(mapOf("older+entry" to "Reread text"), storedTitles(db, service.a.uuid))
        assertEquals(mapOf("older+entry" to "Stored older+entry"), storedTitles(db, service.b.uuid))
        assertEquals(listOf("Reread text"), titles(reopen(input), input))
    }

    // 3
    @Test
    fun eventForAContactWithoutACachedPageSendsNothing() {
        val uncached = Jid.of("uncached@example.com")
        service.a.roster.getContact(uncached).setOption(Contact.Options.IN_ROSTER)
        h.connectReaderDatabase()
        h.storeFresh("older+entry")

        deliver(service.a, published("first", "Never opened"), from = uncached)
        // Control: the cached publisher's event is read, so a silent result above means it was ignored.
        deliver(service.a, published("older+entry", "Event payload"))

        assertTrue("the cached publisher's event was not reread", settle { requests.isNotEmpty() })
        settle(QUIET)
        assertEquals(listOf(publisher), requests.map { it.publisher })
    }

    // 4
    @Test
    fun theRereadIsShownNeverTheEventPayload() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        val (input, feed) = openFeed()

        deliver(service.a, published("older+entry", "Event payload text"))
        singleRequest().response.set(postPage(title = "Reread text"))
        settle { titles(feed, input) == listOf("Reread text") }
        assertEquals(listOf("Reread text"), titles(feed, input))
        assertEquals(mapOf("older+entry" to "Reread text"), storedTitles(db, service.a.uuid))

        deliver(service.a, published("older+entry", "Second payload text"))
        assertTrue("the second event was not reread", settle { requests.size == 2 })
        requests[1].response.setException(TimeoutException())
        settle(QUIET)
        assertEquals(listOf("Reread text"), titles(feed, input))
        assertEquals(mapOf("older+entry" to "Reread text"), storedTitles(db, service.a.uuid))
        assertTrue(storedText(db).none { "payload" in it })
    }

    // 5
    @Test
    fun retractEventRemovesTheItemTheRereadNoLongerLists() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        val (input, feed) = openFeed()
        assertEquals(setOf("Stored older+entry", "Stored between"), titles(feed, input).toSet())

        deliver(service.a, retracted("between"))
        singleRequest().response.set(postPage())

        settle { titles(feed, input) == listOf("A post for Alice") }
        assertEquals(listOf("A post for Alice"), titles(feed, input))
        assertEquals(listOf("older+entry"), storedItems(db, service.a.uuid))
    }

    // 6
    @Test
    fun purgeEventClearsThePageWhenTheRereadFindsNoNode() = clearsOnMissingNode("<purge node='$MICROBLOG_NODE'/>")

    // 6
    @Test
    fun nodeDeleteEventClearsThePageWhenTheRereadFindsNoNode() = clearsOnMissingNode("<delete node='$MICROBLOG_NODE'/>")

    // 6
    @Test
    fun networkErrorDuringTheRereadKeepsCopiesUntilTheyExpire() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        val (input, feed) = openFeed()

        deliver(service.a, "<purge node='$MICROBLOG_NODE'/>")
        singleRequest().response.setException(IqErrorException(errorFrom(Condition.RemoteServerTimeout())))
        settle(QUIET)

        assertEquals(setOf("Stored older+entry", "Stored between"), titles(feed, input).toSet())
        assertEquals(listOf("between", "older+entry"), storedItems(db, service.a.uuid))
        ShadowSystemClock.advanceBy(Duration.ofMinutes(6))
        assertEquals(emptyList<String>(), titles(feed, input))
        assertEquals(emptyList<String>(), titles(reopen(input), input))
    }

    // 7
    @Test
    fun deniedRereadRemovesOnlyTheReceivingAccountsCopy() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        h.storeFresh("older+entry", account = service.b.uuid)
        val (input, feed) = openFeed(selected = null)
        assertEquals(listOf(service.a.uuid, service.b.uuid), feed.cards(input).single().readers.map { it.id })

        deliver(service.a, published("older+entry", "Event payload"))
        val request = singleRequest()
        assertEquals(service.a.uuid, request.account)
        request.response.setException(IqErrorException(denied()))

        settle { feed.cards(input).singleOrNull()?.readers?.map { it.id } == listOf(service.b.uuid) }
        assertEquals(listOf(service.b.uuid), feed.cards(input).single().readers.map { it.id })
        assertEquals(emptyList<String>(), storedItems(db, service.a.uuid))
        assertEquals(listOf("older+entry"), storedItems(db, service.b.uuid))
    }

    // 8
    @Test
    fun eventsDuringARereadScheduleExactlyOneMore() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        openFeed()

        deliver(service.a, published("older+entry", "One"))
        val first = singleRequest()
        deliver(service.a, published("older+entry", "Two"))
        deliver(service.a, published("older+entry", "Three"))
        settle(QUIET)
        assertEquals(1, requests.size)

        first.response.set(postPage(title = "First reread"))
        assertTrue("no reread after the events that came during the first", settle { requests.size == 2 })
        requests[1].response.set(postPage(title = "Second reread"))
        settle(QUIET)
        assertEquals(2, requests.size)
        assertEquals(mapOf("older+entry" to "Second reread"), storedTitles(db, service.a.uuid))
    }

    // 8
    @Test
    fun connectTimeBurstRereadsEachCachedPublisherOnce() {
        val others = listOf(Jid.of("second@example.com"), Jid.of("third@example.com"))
        h.connectReaderDatabase()
        h.storeFresh("older+entry")
        for (other in others) {
            service.a.roster.getContact(other).setOption(Contact.Options.IN_ROSTER)
            h.storeFresh("older+entry", publisher = other)
        }

        for (author in listOf(publisher) + others) deliver(service.a, published("older+entry", "Last item"), from = author)

        assertTrue("the burst was not reread", settle { requests.size >= 3 })
        settle(QUIET)
        assertEquals((listOf(publisher) + others).map { it.toString() }.sorted(), requests.map { it.publisher.toString() }.sorted())
        assertEquals(setOf(service.a.uuid), requests.map { it.account }.toSet())
    }

    // 8
    @Test
    fun failedRereadFreesItsKeyForTheNextEventAndReconnect() {
        h.connectReaderDatabase()
        h.storeFresh("older+entry")

        deliver(service.a, published("older+entry", "One"))
        singleRequest().response.setException(TimeoutException())
        settle(QUIET)

        deliver(service.a, published("older+entry", "Two"))
        assertTrue("the next event was not reread", settle { requests.size == 2 })
        requests[1].response.setException(TimeoutException())
        settle(QUIET)

        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        assertTrue("reconnect did not reread", settle { requests.size == 3 })
    }

    // 9
    @Test
    fun ignoredEventsChangeNothingAndSendNothing() {
        val blocked = Jid.of("blocked@example.com")
        val stranger = Jid.of("stranger@example.com")
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        h.storeFresh("older+entry", account = service.b.uuid)
        service.a.roster.getContact(blocked).setOption(Contact.Options.IN_ROSTER)
        h.storeFresh("older+entry", publisher = blocked)
        ReflectionHelpers.getField<MutableSet<Jid>>(service.a.xmppConnection.getManager(BlockingManager::class.java), "blocklist").add(blocked)
        h.storeFresh("older+entry", publisher = stranger)
        service.b.setOption(Account.OPTION_DISABLED, true)
        val before = storedTitles(db, service.a.uuid) to storedTitles(db, service.b.uuid)

        deliver(service.a, published("older+entry", "Full JID"), from = Jid.of("blogger@example.com/phone"))
        deliver(service.a, published("older+entry", "Blocked"), from = blocked)
        deliver(service.a, published("older+entry", "Stranger"), from = stranger)
        deliver(service.a, "<purge node='$MICROBLOG_NODE'/>", from = stranger)
        deliver(service.b, published("older+entry", "Disabled"))
        settle(QUIET)
        val ignored = requests.map { "${it.account}:${it.publisher}" }

        // Control: the same publisher's bare-JID event to the enabled account is read.
        deliver(service.a, published("older+entry", "Bare"))
        assertTrue("the control event was not reread", settle { requests.size > ignored.size })
        assertEquals(emptyList<String>(), ignored)
        assertEquals(listOf("${service.a.uuid}:$publisher"), requests.map { "${it.account}:${it.publisher}" })
        assertEquals(before, storedTitles(db, service.a.uuid) to storedTitles(db, service.b.uuid))
    }

    // 9: a viewer denial hides one item, not its author, so the author's event still rereads.
    @Test
    fun eventFromAPublisherWithADeniedItemRereadsWithoutThatItem() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        runBlocking { service.blogFeedCache.deny(service.a.uuid, publisher.toString(), "between") }
        val (input, feed) = openFeed()
        assertEquals(listOf("Stored older+entry"), titles(feed, input))

        deliver(service.a, published("older+entry", "Event payload"))
        // The reply lists the denied item again; it stays out of memory and storage.
        singleRequest().response.set(postPage(title = "Reread text").withSecondPost())

        assertTrue(settle { titles(feed, input) == listOf("Reread text") })
        assertEquals(listOf("older+entry"), itemsOf(db, publisher))
        assertEquals(listOf("Reread text"), titles(reopen(input), input))
    }

    // 10
    @Test
    fun comingOnlineRereadsCachedPagesOnceMergedWithConnectTimeEvents() {
        val second = Jid.of("second@example.com")
        service.a.roster.getContact(second).setOption(Contact.Options.IN_ROSTER)
        h.connectReaderDatabase()
        h.storeFresh("older+entry")
        h.storeFresh("older+entry", publisher = second)

        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        deliver(service.a, published("older+entry", "Last item"))

        assertTrue("coming online did not reread", settle { requests.size >= 2 })
        settle(QUIET)
        assertEquals(listOf(publisher.toString(), second.toString()).sorted(), requests.map { it.publisher.toString() }.sorted())
        assertEquals(setOf(service.a.uuid), requests.map { it.account }.toSet())
    }

    // 10
    @Test
    fun accountOfflineAgainBeforeTheOnlineRereadSendsNothing() {
        h.connectReaderDatabase()
        h.storeFresh("older+entry")

        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        service.a.online = false
        settle(QUIET)
        val whileOffline = requests.size

        // Control: online for good this time.
        service.a.online = true
        service.a.xmppConnection.setStatusAndTriggerProcessor(Account.State.ONLINE)
        assertTrue("coming online did not reread", settle { requests.size > whileOffline })
        assertEquals(0, whileOffline)
        settle(QUIET)
        assertEquals(1, requests.size)
    }

    // 11
    @Test
    fun feedRefreshDuringAnEventRereadSharesItsRequest() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        val (input, feed) = openFeed()

        deliver(service.a, published("older+entry", "Event payload"))
        val request = singleRequest()
        val refresh = CoroutineScope(Dispatchers.Main + Job()).launch { feed.load(input, 20, refresh = true) }
        settle(QUIET)
        assertEquals(1, requests.size)

        request.response.set(postPage(title = "Shared result"))
        settle { refresh.isCompleted && titles(feed, input) == listOf("Shared result") }
        assertTrue("the refresh did not finish", refresh.isCompleted)
        assertEquals(listOf("Shared result"), titles(feed, input))
        assertEquals(mapOf("older+entry" to "Shared result"), storedTitles(db, service.a.uuid))
        assertEquals(1, requests.size)
    }

    // 12
    @Test
    fun editedPostKeepsItsFirstObservationPosition() {
        val now = System.currentTimeMillis()
        val db = h.connectReaderDatabase { db ->
            val insert = "INSERT INTO tatrak_blog_post (account_uuid, publisher, item_id, title, sort_at, validated_at) VALUES (?, ?, ?, ?, ?, ?)"
            db.execSQL(insert, arrayOf<Any>(service.a.uuid, publisher.toString(), "older+entry", "Original older", 1_000L, now - 240_000L))
            db.execSQL(insert, arrayOf<Any>(service.a.uuid, publisher.toString(), "between", "Between", 2_000L, now - 240_000L))
        }
        val (input, feed) = openFeed()
        assertEquals(listOf("Between", "Original older"), titles(feed, input))

        // The edit carries a newer published date than "Between"; the feed keeps the first-observed order.
        deliver(service.a, published("older+entry", "Edited"))
        singleRequest().response.set(postPage().withSecondPost())

        val expected = listOf("Between", "A post for Alice")
        settle { titles(feed, input) == expected }
        assertEquals(expected, titles(feed, input))
        assertEquals(expected, titles(reopen(input), input))
        assertEquals(mapOf("between" to "Between", "older+entry" to "A post for Alice"), storedTitles(db, service.a.uuid))
    }

    // 13
    @Test
    fun eventAfterServiceRestartStillRereadsTheStoredPage() {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry")
        val restarted = h.restartOfflineReaderService(db)
        h.recordPageRequests(restarted.a, restarted)
        restarted.a.online = true

        deliver(restarted.a, published("older+entry", "Event payload"))
        val request = singleRequest()
        assertEquals(restarted.a.uuid, request.account)
        request.response.set(postPage(title = "After restart"))

        settle { storedTitles(checkNotNull(h.readerDatabase), restarted.a.uuid) == mapOf("older+entry" to "After restart") }
        assertEquals(mapOf("older+entry" to "After restart"), storedTitles(checkNotNull(h.readerDatabase), restarted.a.uuid))
    }

    private fun clearsOnMissingNode(event: String) {
        val db = h.connectReaderDatabase()
        h.storeFresh("older+entry", "between")
        val (input, feed) = openFeed()

        deliver(service.a, event)
        singleRequest().response.setException(IqErrorException(errorFrom(Condition.ItemNotFound())))

        settle { titles(feed, input).isEmpty() }
        assertEquals(emptyList<String>(), titles(feed, input))
        assertEquals(emptyList<String>(), storedItems(db, service.a.uuid))
    }

    /** A feed of [selected] (null: every account) restored from storage, as the Contacts screen opens it. */
    private fun openFeed(selected: String? = service.a.uuid): Pair<ContactsFeedInput, ContactsFeed> {
        val input = ContactsFeedInput.from(service, selected)
        val feed = ContactsFeed()
        runBlocking { feed.load(input, 20, refresh = false) }
        assertEquals("a fresh stored page is shown without a request", 0, requests.size)
        return input to feed
    }

    private fun reopen(input: ContactsFeedInput) = ContactsFeed().also { runBlocking { it.load(input, 20, refresh = false) } }

    private fun titles(feed: ContactsFeed, input: ContactsFeedInput) = feed.cards(input).map { it.post.text.title }

    private fun singleRequest(): BlogFeedHarness.FeedRequest {
        assertTrue("the event was not reread", settle { requests.isNotEmpty() })
        settle(QUIET)
        assertEquals(1, requests.size)
        return requests.single()
    }

    /** Passes a PubSub event for the microblog node to [account]'s connection, as the stream delivers it. */
    private fun deliver(account: ReviewFlowsTest.TestAccount, event: String, from: Jid = publisher) {
        val wire = "<message xmlns='jabber:client' type='headline' from='$from' to='${account.jid.asBareJid()}' id='event-${events++}'>" +
            "<event xmlns='http://jabber.org/protocol/pubsub#event'>$event</event></message>"
        val message = XmlReader().use { reader ->
            reader.setInputStream(wire.byteInputStream())
            reader.readElement(reader.readTag() as Tag.Start, Message::class.java)
        }
        ReflectionHelpers.getField<Consumer<Message>>(account.xmppConnection, "messageListener").accept(message)
    }

    private fun published(id: String, title: String) =
        "<items node='$MICROBLOG_NODE'><item id='$id'><entry xmlns='http://www.w3.org/2005/Atom'>" +
            "<title>$title</title><content>$title body</content><published>2026-12-22T10:00:00Z</published></entry></item></items>"

    private fun retracted(id: String) = "<items node='$MICROBLOG_NODE'><retract id='$id'/></items>"

    /** Idles the main looper until [done] or [timeoutMs]; false when it timed out. */
    private fun settle(timeoutMs: Long = 3_000, done: () -> Boolean = { false }): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return true
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return done()
    }

    private fun storedTitles(db: SQLiteDatabase, account: String): Map<String, String?> = db.rawQuery(
        "SELECT item_id, title FROM tatrak_blog_post WHERE account_uuid = ? AND publisher = ?", arrayOf(account, publisher.toString()),
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }

    private fun itemsOf(db: SQLiteDatabase, author: Jid): List<String> = db.rawQuery(
        "SELECT item_id FROM tatrak_blog_post WHERE account_uuid = ? AND publisher = ? ORDER BY item_id", arrayOf(service.a.uuid, author.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun storedText(db: SQLiteDatabase): List<String> = db.rawQuery(
        "SELECT coalesce(title, '') || ' ' || coalesce(body, '') FROM tatrak_blog_post", null,
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private companion object {
        /** How long a negative check waits for work that must not happen. */
        const val QUIET = 300L
    }
}
