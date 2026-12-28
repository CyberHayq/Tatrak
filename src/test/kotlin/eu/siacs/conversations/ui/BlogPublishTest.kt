package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogPublisher
import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import android.os.Looper
import eu.siacs.conversations.ui.BlogServer.Companion.ACCESS
import eu.siacs.conversations.ui.BlogServer.Companion.MAX_ITEMS
import eu.siacs.conversations.ui.BlogServer.Companion.PERSIST
import eu.siacs.conversations.ui.BlogServer.Fault
import eu.siacs.conversations.ui.BlogServer.Kind
import eu.siacs.conversations.xml.Element
import eu.siacs.conversations.xml.Namespace
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Publishing a new post (slice 3a), plan tests 1 to 6. */
internal class BlogPublishTest : BlogPublishFixture() {

    // Plan test 1: a missing blog.

    // Review 5 of slice 3a, finding 4: the writer drops U+0085 from the text, so the post would arrive changed.
    @Test
    fun aPostWithACharacterTheWriterDropsIsNotSent() {
        openComposer()
        write("A\u0085B")

        publish()

        assertSent(0, Kind.PUBLISH)
        assertShown("This text has a character Tatrak cannot send")
        assertEquals("A\u0085B", draft()?.get("body"))
        write("A B  \n\n  C ")
        publish()
        assertSent(1, Kind.PUBLISH)
    }

    // Coordinator's re-check of that fix: XML reads a carriage return as a line break, so a pasted Windows line break must still send.
    @Test
    fun aPastedWindowsLineBreakIsSentAsALineBreak() {
        openComposer()
        write("A\r\nB\rC")

        publish()

        assertSent(1, Kind.PUBLISH)
        val entry = publishedEntry()
        // The Markdown beside the XHTML: a backslash before a line break keeps it.
        assertEquals("A\\\nB\\\nC", entry.children.single { it.name == "content" && it.namespace == "http://www.w3.org/2005/Atom" && it.getAttribute("type") == "text" }.content)
    }

    @Test
    fun aMissingBlogIsCreatedForContactsAndReadBackBeforeThePost() {
        openComposer()
        assertShown(FOR_CONTACTS)
        write("Hello")
        picture("blog_compose_new")
        val before = server.requests.size

        publish()

        assertSent(1, Kind.PUBLISH)
        assertEquals(
            listOf(Kind.CONFIG, Kind.CREATE, Kind.CONFIG, Kind.PUBLISH),
            server.requests.drop(before).map { it.kind }.filter { it in WRITING },
        )
        assertEquals(
            mapOf(
                "FORM_TYPE" to "${Namespace.PUB_SUB}#node_config", ACCESS to "presence", PERSIST to "1",
                MAX_ITEMS to "1000", "pubsub#notify_retract" to "1",
            ),
            form(server.sent(Kind.CREATE).single()).normal(),
        )
        assertOptions("presence")
        assertNoDraft()
    }

    @Test
    fun aNewBlogCanBeForEveryone() {
        openComposer()
        write("Hello")
        tap(FOR_CONTACTS)
        tap("Everyone")
        assertShown(FOR_ALL)

        publish()

        assertSent(1, Kind.PUBLISH)
        assertEquals("open", form(server.sent(Kind.CREATE).single())[ACCESS])
        assertOptions("open")
        assertEquals("open", server.node?.access)
    }

    @Test
    fun aServerThatRefuses1000IsAskedForItsMaximumAndTheStatedRangeCounts() {
        server.most = 256
        openComposer()
        write("Hello")

        publish()

        assertDialog(limit(256))
        picture("blog_compose_limit")
        assertEquals(listOf("1000", "max"), server.sent(Kind.CREATE).map { form(it)[MAX_ITEMS] })
        assertSent(0, Kind.PUBLISH)
        confirm(ANYWAY)
        assertSent(1, Kind.PUBLISH)
        assertEquals("256", acceptedLimit())
    }

    @Test
    fun aRefused1000WithoutTheMaximumFeatureShowsTheUnknownLimit() {
        server.features = listOf(Namespace.PUB_SUB_PUBLISH_OPTIONS)
        server.seedFeatures(service.a)
        server.most = 256
        openComposer()
        write("Hello")

        publish()

        assertDialog(UNKNOWN_LIMIT)
        assertFalse("max was asked of a server that does not know it", server.sent(Kind.CREATE).any { form(it)[MAX_ITEMS] == "max" })
        assertSent(0, Kind.PUBLISH)
    }

    @Test
    fun anAcceptedUnknownLimitCreatesTheBlogUnderTheServersOwn() {
        server.features = listOf(Namespace.PUB_SUB_PUBLISH_OPTIONS)
        server.seedFeatures(service.a)
        server.most = 256
        openComposer()
        write("Hello")
        publish()
        assertDialog(UNKNOWN_LIMIT)

        confirm(ANYWAY)

        assertEquals(listOf("1000", "1000", null), server.sent(Kind.CREATE).map { form(it)[MAX_ITEMS] })
        // What it chose is known now, and asked about.
        assertDialog(limit(20))
        assertSent(0, Kind.PUBLISH)
        confirm(ANYWAY)
        assertSent(1, Kind.PUBLISH)
    }

    @Test
    fun aBlogTheServerCreatesUnderNoLimitIsRefusedAndNotAskedAboutAgain() {
        server.features = listOf(Namespace.PUB_SUB_PUBLISH_OPTIONS)
        server.seedFeatures(service.a)
        openComposer()
        write("Hello")
        repeat(3) { server.refuse(Kind.CREATE, "bad-request") }
        publish()
        assertDialog(UNKNOWN_LIMIT)

        confirm(ANYWAY)

        assertSent(3, Kind.CREATE)
        assertShown(REFUSED)
        assertFalse("the same question is asked again", shown(UNKNOWN_LIMIT))
        assertSent(0, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun aMaximumWithoutARangeIsAnUnknownLimit() {
        server.most = 256
        server.statesMost = false
        openComposer()
        write("Hello")

        publish()

        assertDialog(UNKNOWN_LIMIT)
        assertSent(0, Kind.PUBLISH)
        confirm(ANYWAY)
        assertSent(1, Kind.PUBLISH)
        assertEquals("unknown", acceptedLimit())
    }

    // Plan test 2: limits.

    @Test
    fun aLimitUnder1000IsAcceptedOnce() {
        server.node = BlogServer.Node(limit = "50")
        openComposer()
        write("First")
        publish()
        assertDialog(limit(50))
        assertSent(0, Kind.PUBLISH)
        confirm(ANYWAY)
        assertSent(1, Kind.PUBLISH)
        assertEquals("50", acceptedLimit())

        publishAnother("Second")

        assertSent(2, Kind.PUBLISH)
    }

    @Test
    fun aLimitBelowTheAcceptedOneAsksAgain() {
        accept("50")
        server.node = BlogServer.Node(limit = "20")
        openComposer()
        write("Hello")

        publish()

        assertDialog(limit(20))
        assertSent(0, Kind.PUBLISH)
        confirm(ANYWAY)
        assertSent(1, Kind.PUBLISH)
        assertEquals("20", acceptedLimit())
    }

    @Test
    fun aLimitThatBecomesUnknownAsksAgain() {
        accept("50")
        server.node = BlogServer.Node(limit = "max")
        openComposer()
        write("Hello")

        publish()

        assertDialog(UNKNOWN_LIMIT)
        assertSent(0, Kind.PUBLISH)
    }

    @Test
    fun raisingTheLimitSendsOnlyTheLimitAndReadsItBack() {
        server.node = BlogServer.Node(limit = "20")
        openComposer()
        write("Hello")
        publish()
        assertDialog(limit(20))

        confirm("Keep more posts")

        assertSent(1, Kind.CONFIGURE)
        assertEquals(
            mapOf("FORM_TYPE" to "${Namespace.PUB_SUB}#node_config", MAX_ITEMS to "1000"),
            form(server.sent(Kind.CONFIGURE).single()),
        )
        val afterRaise = server.requests.dropWhile { it.kind != Kind.CONFIGURE }.drop(1)
        assertEquals("the raised limit is not read back", Kind.CONFIG, afterRaise.firstOrNull { it.kind in WRITING }?.kind)
        assertEquals("presence", server.node?.access)
    }

    @Test
    fun aLimitRaisedElsewhereWhileTheQuestionIsOpenIsNotLowered() {
        server.node = BlogServer.Node(limit = "20")
        openComposer()
        write("Hello")
        publish()
        assertDialog(limit(20))
        server.node!!.limit = "5000"

        confirm("Keep more posts")

        assertSent(1, Kind.PUBLISH)
        assertSent(0, Kind.CONFIGURE)
        assertEquals("5000", server.node?.limit)
    }

    @Test
    fun acceptingALimitDoesNotAcceptAnAudienceChangedMeanwhile() = assertAudienceKept(ANYWAY)

    @Test
    fun raisingALimitDoesNotAcceptAnAudienceChangedMeanwhile() = assertAudienceKept("Keep more posts")

    /** The author saw contacts and then the question about the limit; another composer reads the blog as open before the [answer]. */
    private fun assertAudienceKept(answer: String) {
        server.node = BlogServer.Node(limit = "20", items = linkedMapOf("old" to atomEntry("old")))
        openComposer()
        assertShown(FOR_CONTACTS)
        write("Hello")
        publish()
        assertDialog(limit(20))
        server.node!!.access = "open"
        openComposer(item = "old")
        assertShown(FOR_ALL)

        confirm(answer)

        assertSent(0, Kind.PUBLISH)
        assertShown(CONFIG_CHANGED)
        assertKept("Hello")
    }

    @Test
    fun theContactsAudienceIsNamedByWhoSeesTheStatus() {
        server.node = BlogServer.Node()
        openComposer()
        assertShown("Who can read: People who see my status")
        val russian = app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag("ru")) })
        assertEquals("Те, кто видит мой статус", russian.getString(eu.siacs.conversations.R.string.tatrak_blog_audience_contacts))
    }

    @Test
    fun aLimitOfOneSaysThePreviousPostGoes() {
        server.node = BlogServer.Node(limit = "1", items = linkedMapOf("old" to atomEntry("old")))
        openComposer()
        write("Hello")

        publish()

        assertDialog("The server keeps only one post; the next post deletes the previous one")
        assertSent(0, Kind.PUBLISH)
        assertEquals(setOf("old"), server.node?.items?.keys)
    }

    @Test
    fun anUnreadableLimitBlocks() {
        server.node = BlogServer.Node(limit = "many")
        assertBlocked(CONFIG_FAILED)
    }

    // Plan test 3: the check before every publication.

    @Test
    fun theSettingsAreReadRightBeforeEachPublication() {
        server.node = BlogServer.Node()
        openComposer()
        write("First")
        publish()
        assertSent(1, Kind.PUBLISH)

        publishAnother("Second")

        assertSent(2, Kind.PUBLISH)
        val writing = server.requests.map { it.kind }.filter { it in WRITING }
        for (at in writing.indices.filter { writing[it] == Kind.PUBLISH }) {
            assertEquals("before a publication: $writing", Kind.CONFIG, writing.getOrNull(at - 1))
        }
    }

    @Test
    fun aBlogDeletedAfterTheFirstPostIsNotRecreatedByTheNextPublication() {
        publishedOnceThen { server.node = null }

        val since = server.requests.drop(settled).map { it.kind }.filter { it in WRITING }
        assertEquals("the settings were not read first: $since", Kind.CONFIG, since.firstOrNull())
        assertTrue("published into a missing blog: $since", Kind.PUBLISH !in since || Kind.CREATE in since)
        assertNotEquals("the server made the blog itself", "1", server.node?.limit)
    }

    @Test
    fun aLimitLoweredAfterTheFirstPostIsCaught() {
        publishedOnceThen { server.node!!.limit = "10" }

        assertDialog(limit(10))
        assertSent(1, Kind.PUBLISH)
    }

    @Test
    fun anAudienceSwitchedAfterTheComposerShowedItIsCaught() {
        server.node = BlogServer.Node()
        openComposer()
        assertShown(FOR_CONTACTS)
        write("Hello")
        server.node!!.access = "open"

        publish()

        assertShown(CONFIG_CHANGED)
        assertShown(FOR_ALL)
        assertSent(0, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun publishDoesNotAcceptAnAudienceNotYetOnScreen() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        assertShown(FOR_CONTACTS)

        tapBeforeTheNextFrame(PUBLISH, ::turnPublic)

        assertSent(0, Kind.PUBLISH)
        assertShown(FOR_ALL)
        assertKept("Hello")
        publish()
        assertSent(1, Kind.PUBLISH)
        assertOptions("open")
    }

    @Test
    fun sendAgainDoesNotAcceptAnAudienceNotYetOnScreen() {
        unresolvedCreation(Fault.DROPPED)
        tap(CHECK)

        tapBeforeTheNextFrame(AGAIN, ::turnPublic)

        assertSent(1, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun publishAsNewDoesNotAcceptAnAudienceNotYetOnScreen() {
        unresolvedCreation(Fault.DROPPED)
        val id = publishedItem().getAttribute("id")!!
        server.node!!.items[id] = atomEntry(id, text = "Written elsewhere")
        tap(CHECK)
        assertShown(CHANGED)

        tapBeforeTheNextFrame("Publish as a new post", ::turnPublic)

        assertSent(1, Kind.PUBLISH)
        assertWritten("Hello")
    }

    @Test
    fun aFailedPreconditionRereadsTheSettingsAndSendsNothingElse() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.before = { if (it == Kind.PUBLISH) server.node!!.access = "open" }

        publish()

        assertShown(CONFIG_CHANGED)
        assertShown(FOR_ALL)
        assertEquals(
            listOf(Kind.PUBLISH, Kind.CONFIG),
            server.requests.dropWhile { it.kind != Kind.PUBLISH }.map { it.kind }.filter { it in WRITING },
        )
        assertTrue("the refused post is stored", server.node!!.items.isEmpty())
        assertKept("Hello")
    }

    @Test
    fun aServerWithoutPublishOptionsBlocks() {
        server.node = BlogServer.Node()
        server.features = listOf(Namespace.PUB_SUB_CONFIG_NODE_MAX)
        server.seedFeatures(service.a)
        assertBlocked("This server cannot check who may read a post before publishing it. The draft is kept.")
    }

    @Test
    fun aSettingsReplyWithoutAFormBlocks() {
        server.node = BlogServer.Node()
        server.sendsForm = false
        assertBlocked(CONFIG_FAILED)
    }

    @Test
    fun aSettingsReplyWithoutTheAudienceBlocks() {
        server.node = BlogServer.Node()
        server.hidden += ACCESS
        assertBlocked(CONFIG_FAILED)
    }

    @Test
    fun aSettingsReplyWithoutPersistenceBlocks() {
        server.node = BlogServer.Node()
        server.hidden += PERSIST
        assertBlocked(CONFIG_FAILED)
    }

    @Test
    fun aSettingsReplyWithoutALimitBlocks() {
        server.node = BlogServer.Node()
        server.hidden += MAX_ITEMS
        assertBlocked(CONFIG_FAILED)
    }

    @Test
    fun aSettingsReadThatTimesOutBlocks() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.next(Kind.CONFIG, Fault.DROPPED)

        publish()
        pass(TIMEOUT)

        assertShown(CONFIG_FAILED)
        assertSent(0, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun aCreationThatTimesOutBlocks() {
        openComposer()
        write("Hello")
        server.next(Kind.CREATE, Fault.DROPPED)

        publish()
        assertSent(1, Kind.CREATE)
        pass(TIMEOUT)

        assertShown(CONFIG_FAILED)
        assertSent(0, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun aRaiseThatTimesOutBlocks() {
        server.node = BlogServer.Node(limit = "20")
        openComposer()
        write("Hello")
        publish()
        assertDialog(limit(20))
        server.next(Kind.CONFIGURE, Fault.DROPPED)

        confirm("Keep more posts")
        assertSent(1, Kind.CONFIGURE)
        pass(TIMEOUT)

        assertShown(CONFIG_FAILED)
        assertSent(0, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun aBlogCreatedElsewhereMeanwhileIsReadAgain() {
        openComposer()
        write("Hello")
        // Another client creates it between the read and the creation.
        server.before = { if (it == Kind.CREATE && server.node == null) server.node = BlogServer.Node("open") }

        publish()

        assertShown(CONFIG_CHANGED)
        assertShown(FOR_ALL)
        assertSent(1, Kind.CREATE)
        assertSent(0, Kind.PUBLISH, Kind.CONFIGURE)
        assertKept("Hello")
    }

    // Plan test 4: restricted audiences.

    @Test
    fun aWhitelistBlogBlocksWithTheExplanation() {
        server.node = BlogServer.Node("whitelist")
        assertBlocked(LATER)
        assertEquals("whitelist", server.node?.access)
    }

    @Test
    fun aRosterGroupBlogBlocksWithTheExplanation() {
        server.node = BlogServer.Node("roster")
        assertBlocked(LATER)
        assertEquals("roster", server.node?.access)
    }

    @Test
    fun theAudienceOfAnExistingBlogCannotBeChanged() {
        server.node = BlogServer.Node("open", limit = "20")
        openComposer()
        assertShown(FOR_ALL)
        assertFalse("the audience of an existing blog can be chosen", offers(FOR_ALL))
        write("Hello")
        publish()
        confirm("Keep more posts")

        assertSent(1, Kind.CONFIGURE)
        assertFalse("a configuration write holds an access model", ACCESS in form(server.sent(Kind.CONFIGURE).single()))
        assertEquals("open", server.node?.access)
    }

    // Plan test 5: the entry.

    @Test
    fun theEntryHasOneTextContentEqualTimesAndTheAuthor() {
        service.a.displayName = "Alice Example"
        server.node = BlogServer.Node()
        openComposer()
        write("Hello & <welcome>", title = "First post")

        publish()

        assertSent(1, Kind.PUBLISH)
        val id = publishedItem().getAttribute("id")
        assertEquals("not a UUID", id, UUID.fromString(id).toString())
        val entry = publishedEntry()
        assertEquals("http://www.w3.org/2005/Atom", entry.namespace)
        assertTrue("atom:id ${entry.text("id")}", Regex("tag:example\\.com,\\d{4}-\\d{2}-\\d{2}:$id").matches(entry.text("id").orEmpty()))
        assertEquals("First post", entry.text("title"))
        // XHTML first, then the text escaped as Markdown (rich-plan Decision 1).
        assertEquals(listOf("xhtml", "text"), entry.children.filter { it.name == "content" }.map { it.getAttribute("type") })
        val content = entry.children.last { it.name == "content" }
        // The wire text pinned, not computed by the code under test (code review 3b-1, test notes).
        assertEquals("Hello & \\<welcome>", content.content)
        assertEquals("Hello & <welcome>", BlogMarkdown.visibleText(content.content))
        assertNotNull("no published time", entry.text("published"))
        assertEquals(entry.text("published"), entry.text("updated"))
        val author = entry.children.single { it.name == "author" }
        assertEquals("Alice Example", author.text("name"))
        assertEquals("xmpp:alice@example.com", author.text("uri"))
    }

    @Test
    fun aPostWithoutATitleGetsADerivedOne() {
        server.node = BlogServer.Node()
        openComposer()
        write("Only text")

        publish()

        assertSent(1, Kind.PUBLISH)
        // Movim hides an entry without a title (rich-plan Decision 2).
        assertEquals(1, publishedEntry().children.count { it.name == "title" })
        assertEquals("Only text", publishedEntry().text("title").orEmpty())
    }

    @Test
    fun theIdentityIsStoredBeforeTheFirstRequest() {
        var stored: Map<String, String?>? = null
        openComposer()
        write("Hello")
        server.before = { if (it == Kind.CREATE) stored = draft() }

        publish()

        assertSent(1, Kind.PUBLISH)
        assertEquals("the item ID before the first write", publishedItem().getAttribute("id"), stored?.get("item_id"))
        assertEquals("the atom:id before the first write", publishedEntry().text("id"), stored?.get("atom_id"))
    }

    @Test
    fun theOperationIsStoredBeforeItsRequest() {
        var stored: Map<String, String?>? = null
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.before = { if (it == Kind.PUBLISH) stored = draft() }

        publish()

        assertSent(1, Kind.PUBLISH)
        assertEquals("create", stored?.get("op"))
        assertEquals("sending", stored?.get("op_state"))
        assertEquals(publishedEntry().xml(), stored?.get("op_entry")?.let { parseElement(it).xml() })
    }

    @Test
    fun theOwnPageIsReadAgainAfterAPostWithoutAnEvent() {
        server.node = BlogServer.Node()
        openBlogs("My blog")
        openComposer()
        write("Hello", title = "Fresh news")
        val pages = server.sent(Kind.PAGE).size

        publish()

        assertSent(1, Kind.PUBLISH)
        assertTrue("the own page was not read again", eventually { server.sent(Kind.PAGE).size > pages })
        assertShown("Fresh news")
    }

    @Test
    fun theOwnPageIsReadAgainAfterAPostWithAnEvent() {
        server.node = BlogServer.Node()
        openBlogs("My blog")
        openComposer()
        write("Hello", title = "Fresh news")
        val pages = server.sent(Kind.PAGE).size

        publish()
        assertSent(1, Kind.PUBLISH)
        val id = publishedItem().getAttribute("id")
        h.deliver(service.a, "<items node='$MICROBLOG_NODE'><item id='$id'>${publishedEntry().xml()}</item></items>", from = service.a.jid.asBareJid())

        assertTrue("the own page was not read again", eventually { server.sent(Kind.PAGE).size > pages })
        assertShown("Fresh news")
        assertEquals("the post is listed twice", 1, storedItems(db, service.a.uuid).count { it == id })
    }

    // Plan test 6: recovery of a creation, one test for each row of the decision 6 table.

    @Test
    fun aCreationTheServerHoldsAsSentIsComplete() {
        unresolvedCreation(Fault.LOST)

        tap(CHECK)

        assertNoDraft()
        assertSent(1, Kind.PUBLISH)
        assertSent(1, Kind.ITEM)
    }

    @Test
    fun aCreationTheServerDoesNotHoldIsSentAgainOnATapUnderTheSameId() {
        unresolvedCreation(Fault.DROPPED)
        tap(CHECK)
        assertOffers(AGAIN)
        assertSent(1, Kind.PUBLISH)
        val configs = server.sent(Kind.CONFIG).size

        tap(AGAIN)

        assertSent(2, Kind.PUBLISH)
        assertTrue("the settings were not checked before the second try", server.sent(Kind.CONFIG).size > configs)
        assertEquals(publishedItem(0).getAttribute("id"), publishedItem(1).getAttribute("id"))
        assertEquals(publishedEntry(0).text("id"), publishedEntry(1).text("id"))
        assertNoDraft()
    }

    @Test
    fun aSecondTryDoesNotOverwriteWhatArrivedAfterTheCheck() {
        unresolvedCreation(Fault.DROPPED)
        tap(CHECK)
        assertOffers(AGAIN)
        // The first request got there late, and another client edited the post.
        val id = publishedItem().getAttribute("id")!!
        val theirs = atomEntry(id, text = "Written elsewhere")
        server.node!!.items[id] = theirs

        tap(AGAIN)

        assertSent(1, Kind.PUBLISH)
        assertEquals(theirs, server.node!!.items[id])
        assertShown(CHANGED)
        assertKept("Hello")
    }

    @Test
    fun aRefusedSecondTryStillGuardsAgainstALateFirst() = assertLateFirstKept(restarted = false)

    @Test
    fun aRefusedSecondTryStillGuardsAgainstALateFirstAfterARestart() = assertLateFirstKept(restarted = true)

    /** The second try is refused; then the first gets there after all, and another client edits it. */
    private fun assertLateFirstKept(restarted: Boolean) {
        unresolvedCreation(Fault.DROPPED)
        tap(CHECK)
        server.before = { if (it == Kind.PUBLISH) server.node!!.access = "open" }
        tap(AGAIN)
        assertSent(2, Kind.PUBLISH)
        server.before = {}
        assertTrue("the second try was not refused", server.node!!.items.isEmpty())
        val id = publishedItem().getAttribute("id")!!
        val theirs = atomEntry(id, text = "Written elsewhere")
        server.node!!.items[id] = theirs
        if (restarted) {
            restart()
            openComposer()
        }

        // Whatever the composer offers now.
        for (label in listOf(PUBLISH, CHECK, AGAIN)) if (offers(label)) tap(label)

        assertEquals("the post on the server", theirs, server.node!!.items[id])
        assertSent(2, Kind.PUBLISH)
        assertShown(CHANGED)
        assertKept("Hello")
    }

    @Test
    fun aLateFirstTryCompletesThePostAfterALostSecondOne() {
        unresolvedCreation(Fault.DROPPED)
        tap(CHECK)
        // `updated` counts whole seconds.
        Thread.sleep(1_000)
        server.next(Kind.PUBLISH, Fault.DROPPED)
        tap(AGAIN)
        assertSent(2, Kind.PUBLISH)
        pass(TIMEOUT)
        assertUnresolved()
        server.node!!.items[publishedItem(0).getAttribute("id")!!] = publishedEntry(0).xml()

        tap(CHECK)

        assertNoDraft()
        assertFalse("the author's own post counts as somebody else's", shown(CHANGED))
        assertSent(2, Kind.PUBLISH)
    }

    @Test
    fun aSecondTryWhoseReadFailsSendsNothing() {
        unresolvedCreation(Fault.DROPPED)
        tap(CHECK)
        assertOffers(AGAIN)
        server.refuse(Kind.ITEM, "internal-server-error")

        tap(AGAIN)

        assertSent(1, Kind.PUBLISH)
        assertKept("Hello")
        assertEquals("unresolved", draft()?.get("op_state"))
    }

    @Test
    fun aCreationReplacedByAnotherEntryKeepsTheDraft() {
        unresolvedCreation(Fault.LOST)
        val id = publishedItem().getAttribute("id")!!
        server.node!!.items[id] = atomEntry(id, text = "Written elsewhere")

        tap(CHECK)

        assertShown(CHANGED)
        assertSent(1, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun aCreationWhoseReadIsDeniedStaysUnresolved() {
        unresolvedCreation(Fault.LOST)
        server.refuse(Kind.ITEM, "forbidden")

        tap(CHECK)

        assertUnresolved()
        assertOffers(CHECK)
        assertSent(1, Kind.PUBLISH)
        assertKept("Hello")
    }

    @Test
    fun aCreationWhoseReadFailsStaysUnresolvedUntilAReadSucceeds() {
        unresolvedCreation(Fault.LOST)
        server.refuse(Kind.ITEM, "internal-server-error")

        tap(CHECK)

        assertUnresolved()
        assertSent(1, Kind.PUBLISH)
        tap(CHECK)
        assertNoDraft()
        assertSent(1, Kind.PUBLISH)
    }

    @Test
    fun aDisconnectDuringACreationReadsBackBeforeAnythingIsSent() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.next(Kind.PUBLISH, Fault.LOST)
        publish()
        assertSent(1, Kind.PUBLISH)

        service.a.online = false
        server.disconnect()
        settle()
        assertUnresolved()
        service.a.online = true
        online()

        assertNoDraft()
        assertSent(1, Kind.PUBLISH)
        assertReadBack()
    }

    @Test
    fun aProcessDeathDuringACreationReadsBackBeforeAnythingIsSent() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.next(Kind.PUBLISH, Fault.LOST)
        publish()
        assertSent(1, Kind.PUBLISH)
        assertEquals("sending", draft()?.get("op_state"))

        restart()

        assertNoDraft()
        assertSent(1, Kind.PUBLISH)
        assertReadBack()
    }

    @Test
    fun aProcessDeathBeforeTheServerSawACreationWaitsForATap() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.next(Kind.PUBLISH, Fault.DROPPED)
        publish()
        assertSent(1, Kind.PUBLISH)

        restart()

        assertSent(1, Kind.PUBLISH)
        assertReadBack()
        composer()
        assertOffers(AGAIN)
        assertKept("Hello")
    }

    @Test
    fun aLateAnswerAfterTheOperationSettledIsIgnored() {
        unresolvedCreation(Fault.LOST)
        tap(CHECK)
        assertNoDraft()
        openComposer()
        write("The next post")
        pass(SAVE)

        server.sent(Kind.PUBLISH).single().release()
        settle()

        assertEquals("The next post", draft()?.get("body"))
        assertEquals(null, draft()?.get("op"))
        assertWritten("The next post")
    }

    @Test
    fun theComposerIsReadOnlyWhileACreationIsUnresolved() {
        unresolvedCreation(Fault.DROPPED)

        assertShown("Hello")
        assertTrue("the text can be edited", nodes(field(TEXT) and androidx.compose.ui.test.isEnabled()).isEmpty())
        assertFalse("Publish is enabled", offers(PUBLISH))
    }

    @Test
    fun anExactReadTellsAbsentDeniedAndFailedApart() {
        val id = "3b1f"
        assertEquals("a missing blog", BlogPublisher.Exact.Absent, read(id))
        server.node = BlogServer.Node()
        assertEquals("an empty result", BlogPublisher.Exact.Absent, read(id))
        server.refuse(Kind.ITEM, "item-not-found")
        assertEquals("item-not-found", BlogPublisher.Exact.Absent, read(id))
        server.node!!.items[id] = atomEntry(id)
        val held = read(id)
        assertTrue("a held entry: $held", held is BlogPublisher.Exact.Entry)
        assertEquals(parseElement(atomEntry(id)).xml(), (held as BlogPublisher.Exact.Entry).entry.xml())
        // Review of 0.9.0, 1: 34 KiB on the wire, 6 MiB to hash, as each child carries the namespace.
        server.node!!.items[id] = atomEntry(id, more = "<place xmlns='urn:example:${"x".repeat(32 * 1024)}'>${"<p/>".repeat(200)}</place>")
        assertEquals("an oversized entry", BlogPublisher.Exact.Failed, read(id))
        server.refuse(Kind.ITEM, "forbidden")
        assertEquals("forbidden", BlogPublisher.Exact.Denied, read(id))
        server.refuse(Kind.ITEM, "internal-server-error")
        assertEquals("a server error", BlogPublisher.Exact.Failed, read(id))
        server.answer(Kind.ITEM, "")
        assertEquals("a result without items", BlogPublisher.Exact.Failed, read(id))
        server.next(Kind.ITEM, Fault.DROPPED)
        assertEquals("a timeout", BlogPublisher.Exact.Failed, read(id))
    }

    // Review 6, finding 2: the composer of a published post pauses as it finishes; the next post in the slot is a new one.
    @Test
    fun aPublishedPostIsNotSavedAgainWhenItsComposerPauses() {
        server.node = BlogServer.Node()
        val screen = openComposer()
        write("First")
        publish()
        assertSent(1, Kind.PUBLISH)
        close(screen)
        settle()
        assertNoDraft()

        openComposer()
        write("Second")
        publish()

        assertSent(2, Kind.PUBLISH)
        assertNotEquals("the item IDs", publishedItem(0).getAttribute("id"), publishedItem(1).getAttribute("id"))
        assertNotEquals("the Atom IDs", publishedEntry(0).findChildContent("id"), publishedEntry(1).findChildContent("id"))
        assertEquals("the posts on the server", 2, server.node!!.items.size)
    }

    /** The requests sent before the change of [publishedOnceThen]. */
    private var settled = 0

    /** Publishes one post, applies [change] to the server and publishes another. */
    private fun publishedOnceThen(change: () -> Unit) {
        server.node = BlogServer.Node()
        openComposer()
        write("First")
        publish()
        assertSent(1, Kind.PUBLISH)
        assertNoDraft()
        openComposer()
        write("Second")
        settled = server.requests.size
        change()
        publish()
    }

    private fun publishAnother(text: String) {
        assertNoDraft()
        openComposer()
        write(text)
        publish()
    }

    /** A post that must not leave the composer: [reason] shows, nothing is written and the draft stays. */
    private fun assertBlocked(reason: String) {
        openComposer()
        write("Hello")
        if (offers(PUBLISH)) publish()
        assertShown(reason)
        assertSent(0, Kind.PUBLISH, Kind.CREATE, Kind.CONFIGURE)
        assertKept("Hello")
    }

    private fun assertKept(text: String) {
        pass(SAVE)
        assertEquals("the kept draft", text, draft()?.get("body"))
    }

    /** The settings reply that makes the blog public, before the composer has shown it. */
    private fun turnPublic() {
        server.node!!.access = "open"
        val operations = service.blogFeedCache.operations
        operations.readSettings(service.a.uuid)
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals("the reply is in", "open", (operations.settings(service.a.uuid) as? BlogPublisher.Settings.Blog)?.access)
    }

    /** A creation whose answer did not come within the deadline. */
    private fun unresolvedCreation(fault: Fault) {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.next(Kind.PUBLISH, fault)
        publish()
        assertSent(1, Kind.PUBLISH)
        pass(TIMEOUT)
        assertUnresolved()
        assertEquals("unresolved", draft()?.get("op_state"))
        assertSent(0, Kind.ITEM)
    }

    private fun assertReadBack() = assertTrue(
        "the item was not read back",
        server.sent(Kind.ITEM).any { request -> request.iq.findChild("pubsub")!!.findChild("items")!!.children.any { it.getAttribute("id") == publishedItem().getAttribute("id") } },
    )

    private fun assertOptions(access: String) = assertEquals(
        mapOf("FORM_TYPE" to "${Namespace.PUB_SUB}#publish-options", ACCESS to access, PERSIST to "1"),
        server.sent(Kind.PUBLISH).last().iq.findChild("pubsub")!!.findChild("publish-options")!!.findChild("x")!!.fields().normal(),
    )

    private fun form(request: BlogServer.Request): Map<String, String?> =
        request.iq.findChild("pubsub")!!.findChild("configure")!!.findChild("x")!!.fields()

    /** `true` and `1` are the same boolean in a form. */
    private fun Map<String, String?>.normal() = mapValues { if (it.value == "true") "1" else it.value }

    private fun Element.text(child: String) = findChild(child)?.content

    private fun accept(limit: String) = preferences().edit().putString("tatrak_blog_limit_ok_${service.a.uuid}", limit).commit()

    private fun read(item: String): BlogPublisher.Exact? {
        var result: BlogPublisher.Exact? = null
        CoroutineScope(Dispatchers.Main).launch { result = BlogPublisher.read(service.a, item) }
        settle()
        if (result == null) pass(TIMEOUT)
        return result
    }

    private companion object {
        const val TIMEOUT = 16_000L
        const val SAVE = 1_100L

        /** The requests a publication consists of; page and item reads may come between them. */
        val WRITING = setOf(Kind.CONFIG, Kind.CREATE, Kind.CONFIGURE, Kind.PUBLISH, Kind.RETRACT)
    }
}
