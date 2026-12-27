package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogDrafts
import am.cyberhayq.chat.ui.microblog.AuthorPostsActivity
import am.cyberhayq.chat.ui.microblog.ComposeActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.ui.BlogServer.Fault
import eu.siacs.conversations.ui.BlogServer.Kind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Local drafts and the ways into the composer (slice 3a), plan tests 10 and 11. */
internal class BlogDraftsTest : BlogPublishFixture() {

    // Plan test 10: drafts.

    @Test
    fun aDraftIsSavedOneSecondAfterTheLastChange() {
        openComposer()
        write("Half a thought", title = "Later")
        assertEquals("saved at once", null, draft())

        pass(SAVE)

        assertEquals("Half a thought", draft()?.get("body"))
        assertEquals("Later", draft()?.get("title"))
        assertEquals(null, draft()?.get("op"))
    }

    @Test
    fun aDraftIsSavedOnPause() {
        val screen = openComposer()
        write("Half a thought")

        screen.pause()
        settle()

        assertEquals("Half a thought", draft()?.get("body"))
        screen.resume()
    }

    @Test
    fun aDraftIsRestoredAfterAProcessRestartWithoutTheNetwork() {
        openComposer()
        write("Half a thought", title = "Later")
        pass(SAVE)
        val identity = draft()?.let { it["item_id"] to it["atom_id"] }
        restart()
        service.a.online = false
        val sent = server.requests.size

        openComposer()

        assertWritten("Half a thought")
        assertWritten("Later", TITLE)
        write("A whole thought")
        pass(SAVE)
        assertEquals("A whole thought", draft()?.get("body"))
        assertEquals("the draft's identity", identity, draft()?.let { it["item_id"] to it["atom_id"] })
        assertEquals("an offline draft used the network", sent, server.requests.size)
    }

    @Test
    fun savingADraftSendsNothing() {
        openComposer()
        val sent = server.requests.size

        write("Half a thought")
        pass(SAVE)

        assertEquals("Half a thought", draft()?.get("body"))
        assertEquals(sent, server.requests.size)
    }

    @Test
    fun draftsAreKeptPerAccount() {
        close(openComposer().also { write("From Alice") })
        close(openComposer(service.b).also { write("From Bob") })

        assertEquals("From Alice", draft()?.get("body"))
        assertEquals("From Bob", draft(account = service.b)?.get("body"))
        openComposer()
        assertWritten("From Alice")
    }

    @Test
    fun anEditIsKeptApartFromTheNewPost() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM)))
        close(openComposer().also { write("A new post") })
        close(openComposer(item = ITEM).also { write("An edit") })

        assertEquals("A new post", draft()?.get("body"))
        assertEquals("An edit", draft(ITEM)?.get("body"))
        assertEquals(parseElement(atomEntry(ITEM)).xml(), draft(ITEM)?.get("base")?.let { parseElement(it).xml() })
    }

    @Test
    fun theSameItemIdOnTwoAccountsStaysSeparate() {
        val drafts = BlogDrafts(service)
        val own = record(service.a, "Alice's edit")
        val other = record(service.b, "Bob's edit").copy(base = null, op = null, opState = null, opEntry = null)

        assertEquals("the saves", listOf(true, true), awaited { listOf(drafts.save(own), drafts.save(other)) })

        assertEquals(own, awaited { drafts.load(service.a.uuid, ITEM) })
        assertEquals(other, awaited { drafts.load(service.b.uuid, ITEM) })
        assertEquals("edit", draft(ITEM)?.get("op"))
        assertEquals(null, awaited { drafts.load(service.a.uuid, BlogDrafts.NEW) })
    }

    @Test
    fun savingADraftAgainReplacesIt() {
        val drafts = BlogDrafts(service)
        val first = record(service.a, "First")

        assertEquals("the first save", true, awaited { drafts.save(first) })
        assertEquals("the second save", true, awaited { drafts.save(first.copy(body = "Second", savedAt = 2)) })

        assertEquals(listOf("Second"), drafts().map { it["body"] })
    }

    @Test
    fun discardingADraftAsksFirst() {
        openComposer()
        write("Half a thought")
        pass(SAVE)

        tap("Discard")
        assertDialog("Discard this draft?")
        confirm("Cancel")
        assertEquals("Half a thought", draft()?.get("body"))
        tap("Discard")
        confirm("Discard")

        assertNoDraft()
        assertSent(0, Kind.PUBLISH)
    }

    @Test
    fun anEmptiedDraftIsRemovedOnClose() {
        val screen = openComposer()
        write("Half a thought")
        pass(SAVE)
        assertEquals("Half a thought", draft()?.get("body"))
        write("")

        close(screen)

        assertNoDraft()
    }

    @Test
    fun aFailedSaveSaysSoAndKeepsTheText() {
        openComposer()
        write("Half a thought")
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true

        pass(SAVE)

        assertShown("The draft could not be saved.")
        assertWritten("Half a thought")
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
        write("Half a thought more")
        pass(SAVE)
        assertEquals("Half a thought more", draft()?.get("body"))
    }

    @Test
    fun aComposerThatCannotSaveStaysOpenAndAsksOnTheSecondBack() {
        val screen = openComposer()
        write("Half a thought")
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true

        back(screen)

        assertFalse("the composer closed over an unsaved text", screen.get().isFinishing)
        assertShown(NOT_SAVED)
        assertWritten("Half a thought")
        back(screen)
        assertDialog("Discard this draft?")
        confirm("Cancel")
        assertFalse(screen.get().isFinishing)
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
        back(screen)
        assertTrue("the saved composer stays open", screen.get().isFinishing)
        assertEquals("Half a thought", draft()?.get("body"))
    }

    @Test
    fun anUnsavedTextIsLeftOnlyThroughTheQuestion() {
        val screen = openComposer()
        write("Half a thought")
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true
        back(screen)
        back(screen)

        confirm("Discard")

        assertTrue(screen.get().isFinishing)
    }

    @Test
    fun aTextTakenBackAfterAFailedSaveIsStoredAndPublished() {
        server.node = BlogServer.Node()
        openComposer()
        write("First")
        pass(SAVE)
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true
        write("Second")
        pass(SAVE)
        assertShown(NOT_SAVED)
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false

        write("First")
        pass(SAVE)

        assertFalse("the text is still reported as not saved", shown(NOT_SAVED))
        publish()
        assertSent(1, Kind.PUBLISH)
        assertEquals("First", publishedText())
    }

    @Test
    fun theTextIsFrozenFromTheTapOnPublish() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        val writes = ArrayDeque<Runnable>()
        service.blogFeedCache.executor = java.util.concurrent.Executor { writes += it }

        publish()

        assertFalse("the text can be changed while the tapped one is being stored", writable())
        service.blogFeedCache.executor = java.util.concurrent.Executor { it.run() }
        while (writes.isNotEmpty()) writes.removeFirst().run()
        assertSent(1, Kind.PUBLISH)
        assertEquals("Hello", publishedText())
        assertNoDraft()
    }

    @Test
    fun aTextTakenBackWhileAnotherIsBeingStoredIsTheOneSent() {
        server.node = BlogServer.Node()
        openComposer()
        val storage = secondOverFirst()

        publish()

        catchUp(storage)
        assertSent(1, Kind.PUBLISH)
        assertEquals("First", publishedText())
        assertNoDraft()
    }

    @Test
    fun aTextTakenBackWhileAnotherIsBeingStoredIsTheOneKept() {
        val screen = openComposer()
        val storage = secondOverFirst()

        back(screen)

        catchUp(storage)
        assertTrue("the composer stays open", screen.get().isFinishing)
        assertEquals("First", draft()?.get("body"))
    }

    @Test
    fun nothingTypedWhileBackWaitsForStorageIsLost() {
        val screen = openComposer()
        write("First")
        val storage = busyStorage()
        back(screen)
        val typing = writable()
        if (typing) write("Second")

        catchUp(storage)

        assertTrue("the composer stays open", screen.get().isFinishing)
        assertEquals("the last text on screen", if (typing) "Second" else "First", draft()?.get("body"))
    }

    @Test
    fun aTextThatCouldNotBeStoredOnBackCanBeChangedAgain() {
        val screen = openComposer()
        write("First")
        val storage = busyStorage()
        back(screen)
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true

        catchUp(storage)

        assertFalse("the composer closed over an unsaved text", screen.get().isFinishing)
        assertShown(NOT_SAVED)
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
        write("Second")
        back(screen)
        assertTrue("the composer stays open", screen.get().isFinishing)
        assertEquals("Second", draft()?.get("body"))
    }

    @Test
    fun aDraftWhoseSaveFailedIsStoredWhenItIsOpenedAgain() {
        val screen = openComposer()
        write("Half a thought")
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true
        close(screen)
        assertEquals("the failed save", null, draft())
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false

        val again = openComposer()
        assertWritten("Half a thought")
        back(again)

        assertTrue("the composer stays open", again.get().isFinishing)
        assertEquals("Half a thought", draft()?.get("body"))
    }

    @Test
    fun aFinishedPublicationDoesNotCloseTheNextComposer() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.next(Kind.PUBLISH, Fault.LOST)
        publish()
        assertSent(1, Kind.PUBLISH)
        // The removal of the published draft waits.
        val storage = busyStorage()
        server.sent(Kind.PUBLISH).single().release()
        settle()
        val next = openComposer()
        write("Next")

        catchUp(storage)

        assertFalse("the last publication closed the next composer", next.get().isFinishing)
        pass(SAVE)
        assertEquals("Next", draft()?.get("body"))
    }

    @Test
    fun aPostIsNotSentWhenItsOperationCannotBeStored() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true

        publish()

        assertShown("The draft could not be saved.")
        assertSent(0, Kind.PUBLISH)
        assertWritten("Hello")
    }

    @Test
    fun aDraftIsRemovedOnlyWhenItsPublicationIsConfirmed() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.next(Kind.PUBLISH, Fault.LOST)
        publish()
        assertSent(1, Kind.PUBLISH)
        assertEquals("the draft while the post is on its way", "Hello", draft()?.get("body"))

        server.sent(Kind.PUBLISH).single().release()

        assertNoDraft()
    }

    @Test
    fun aRefusedPublicationKeepsTheDraft() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.refuse(Kind.PUBLISH, "forbidden")

        publish()

        assertSent(1, Kind.PUBLISH)
        assertEquals("Hello", draft()?.get("body"))
        assertWritten("Hello")
    }

    @Test
    fun aDraftGoesWithItsAccount() {
        close(openComposer().also { write("From Alice") })
        close(openComposer(service.b).also { write("From Bob") })
        assertEquals(2, drafts().size)

        assertTrue(service.databaseBackend.deleteAccount(service.a))

        assertEquals(listOf("From Bob"), drafts().map { it["body"] })
    }

    @Test
    fun aPostOfExactlyTheByteLimitIsPublished() {
        server.node = BlogServer.Node()
        openComposer()
        // Three bytes a letter; the title counts too.
        write("€".repeat(10_922), title = "ab")
        assertShown("0 bytes left")

        publish()

        assertSent(1, Kind.PUBLISH)
        assertEquals(10_922, publishedText()?.length)
    }

    @Test
    fun aTextOverTheLimitIsNotTaken() {
        server.node = BlogServer.Node()
        openComposer()
        write("€".repeat(10_922), title = "a")
        assertShown("1 byte left")
        assertOffers(PUBLISH)

        write("€".repeat(10_922), title = "abc")

        assertWritten("a", TITLE)
        write("x".repeat(3_000_000))
        assertWritten("€".repeat(10_922))
        assertShown("1 byte left")
        pass(SAVE)
        assertEquals(10_922, draft()?.get("body")?.length)
    }

    @Test
    fun aLongerPostOfAnotherClientCanBeShortenedButNotPublishedOverTheLimit() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM, text = "x".repeat(40_000))))
        openComposer(item = ITEM)
        assertWritten("x".repeat(40_000))
        assertFalse("Publish is offered over the limit", offers(PUBLISH))

        write("x".repeat(35_000))

        assertWritten("x".repeat(35_000))
        assertFalse("Publish is offered over the limit", offers(PUBLISH))
        write("x".repeat(30_000))
        assertOffers(PUBLISH)
        assertSent(0, Kind.PUBLISH)
    }

    @Test
    fun aDraftThatCannotBeReadBlocksOnlyItself() {
        close(openComposer(service.b).also { write("From Bob") })
        close(openComposer().also { write("From Alice") })
        // Longer than a cursor window.
        db.execSQL("UPDATE tatrak_blog_draft SET body = ? WHERE account_uuid = ?", arrayOf("x".repeat(5_000_000), service.a.uuid))
        restart()

        openComposer(service.b)

        assertWritten("From Bob")
        composer()
        settle()
        assertEquals("an empty composer over the unreadable draft", 1, nodes(field(TEXT)).size)
    }

    // The audience line and the check of the edited post read the server; the text does not wait for them.
    @Test
    fun anOnlineDraftIsShownBeforeTheServerAnswers() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM)))
        close(openComposer(item = ITEM).also { write("An edit") })
        restart()
        val sent = server.requests.size
        repeat(2) {
            server.next(Kind.CONFIG, Fault.DROPPED)
            server.next(Kind.ITEM, Fault.DROPPED)
        }

        openComposer(item = ITEM)

        assertWritten("An edit")
        assertEquals("the requests of the open composer", setOf(Kind.CONFIG, Kind.ITEM), server.requests.drop(sent).map { it.kind }.toSet())
    }

    @Test
    fun theDraftsAreListedWithoutTheNetworkAndNothingIsSentUntilAComposerOpens() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM)))
        close(openComposer().also { write("Half a thought") })
        close(openComposer(item = ITEM).also { write("An edit") })
        restart()
        service.a.online = false
        service.b.online = false
        val sent = server.requests.size

        openBlogs("My blog")

        assertShown("Unsent edit")
        close(openComposer().also { assertWritten("Half a thought") })
        close(openComposer(item = ITEM).also { assertWritten("An edit") })
        assertEquals("requests without the network", sent, server.requests.size)
        service.a.online = true
        online()
        assertEquals("the drafts' requests before a composer opens", emptyList<Kind>(), server.requests.drop(sent).map { it.kind }.filter { it != Kind.PAGE })
        openComposer(item = ITEM)
        assertEquals(setOf(Kind.CONFIG, Kind.ITEM), server.requests.drop(sent).map { it.kind }.filter { it != Kind.PAGE }.toSet())
    }

    @Test
    fun aBlankPostIsNotPublished() {
        openComposer()
        write("Hello")
        assertOffers(PUBLISH)

        write(" \n\t ", title = "Only a title")

        assertTrue("Publish is offered for a blank text", eventually { !offers(PUBLISH) })
    }

    @Test
    fun aSecondComposerOfTheSameDraftGivesWayToTheFirst() {
        val first = openComposer()
        write("Half a thought")

        val second = composer()
        settle()

        assertTrue("two composers write the same draft", second.get().isFinishing)
        assertFalse(first.get().isFinishing)
        val other = composer(service.b)
        settle()
        assertFalse("another account's composer gave way", other.get().isFinishing)
    }

    // Plan decision 10: what My blog shows of the unsent work.

    @Test
    fun myBlogListsAnUnsentEditAndOpensIt() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM)))
        close(openComposer(item = ITEM).also { write("An edit") })
        openBlogs("My blog")
        assertShown("Unsent edit")
        picture("blog_my_unsent_edit")

        tap("Unsent edit")

        assertComposerStarted(service.a, ITEM)
    }

    @Test
    fun myBlogListsAnUnresolvedPublication() {
        server.node = BlogServer.Node()
        val screen = openComposer()
        write("Hello")
        server.next(Kind.PUBLISH, Fault.LOST)
        publish()
        pass(TIMEOUT)
        assertUnresolved()
        picture("blog_compose_unresolved")
        close(screen)
        // The read My blog starts must not settle it here.
        server.refuse(Kind.ITEM, "internal-server-error")

        openBlogs("My blog")

        assertShown(UNRESOLVED)
        assertSent(1, Kind.PUBLISH)
    }

    // Plan test 11: entry points.

    @Test
    fun theComposeButtonUsesTheSelectedAccount() {
        openBlogs("My blog")
        selectAccount(service.b)

        tap(COMPOSE)

        assertComposerStarted(service.b, null)
    }

    @Test
    fun theComposeButtonAsksWhichAccountWhenNoneIsSelected() {
        openBlogs("My blog")

        tap(COMPOSE)

        assertTrue("no account picker", eventually { nodes(button("bob@example.com") and hasAnyAncestor(isDialog())).isNotEmpty() })
        confirm("bob@example.com")
        assertComposerStarted(service.b, null)
    }

    @Test
    fun onlyOwnPostsHaveTheMenuInTheAuthorList() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM)))
        h.automaticReply = { _, future -> future.set(postPage()) }
        val others = launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, BLOG_PUBLISHER, service.a.uuid))
        assertShown("A post for Alice")
        assertFalse("another author's post has the menu", offers(OPTIONS))
        close(others)

        val own = launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, service.a.jid.asBareJid(), service.a.uuid))
        assertShown("Title of $ITEM")
        tap(OPTIONS)
        assertOffers("Delete")
        tap("Edit")

        assertComposerStarted(service.a, ITEM, own.get())
    }

    @Test
    fun anOwnPostHasTheMenuInMyBlog() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM)))
        openBlogs("My blog")
        assertShown("Title of $ITEM")

        tap(OPTIONS)
        assertOffers("Delete")
        tap("Edit")

        assertComposerStarted(service.a, ITEM)
    }

    @Test
    fun anOwnPostHasTheMenuInTheViewer() {
        server.node = BlogServer.Node(items = linkedMapOf(ITEM to atomEntry(ITEM)))
        val viewer = openViewer(ITEM)

        tap(OPTIONS)
        assertOffers("Delete")
        tap("Edit")

        assertComposerStarted(service.a, ITEM, viewer.get())
    }

    @Test
    fun anAccountDisabledDuringAPublicationMakesItWait() {
        server.node = BlogServer.Node()
        openComposer()
        write("Hello")
        server.before = {
            if (it == Kind.CONFIG) {
                service.a.setOption(Account.OPTION_DISABLED, true)
                service.a.online = false
            }
        }

        publish()

        assertShown("Waiting for this account to come online.")
        assertSent(0, Kind.PUBLISH)
        assertEquals("Hello", draft()?.get("body"))
        server.before = {}
        service.a.setOption(Account.OPTION_DISABLED, false)
        service.a.online = true
        online()
        assertSent(1, Kind.PUBLISH)
        assertNoDraft()
    }

    /** "First" is stored, the save of "Second" waits for storage, and "First" is back on screen. */
    private fun secondOverFirst(): ArrayDeque<Runnable> {
        write("First")
        pass(SAVE)
        assertEquals("First", draft()?.get("body"))
        val storage = busyStorage()
        write("Second")
        pass(SAVE)
        write("First")
        return storage
    }

    private fun assertComposerStarted(account: Account, item: String?, from: android.app.Activity = controller.get()) {
        val started = shadowOf(from).nextStartedActivity
        val expected = ComposeActivity.intent(app, account.uuid, item)
        assertEquals("the started screen", expected.component, started?.component)
        assertEquals("its account and post", expected.extras.values(), started?.extras.values())
    }

    @Suppress("DEPRECATION")
    private fun android.os.Bundle?.values() = this?.keySet().orEmpty().associateWith { this?.get(it) }.filterValues { it != null }

    private fun record(account: Account, body: String) = BlogDrafts.Draft(
        account = account.uuid, slot = ITEM, itemId = ITEM, atomId = "tag:example.com,2026-12-20:$ITEM",
        title = "", body = body, base = atomEntry(ITEM), op = "edit", opState = "unresolved",
        opEntry = atomEntry(ITEM, text = body), savedAt = 1,
    )

    private fun <T> awaited(work: suspend () -> T): T? {
        var result: T? = null
        CoroutineScope(Dispatchers.Main).launch { result = work() }
        settle()
        return result
    }

    private companion object {
        const val ITEM = "0f8d2c1e-post"
        const val SAVE = 1_100L
        const val TIMEOUT = 16_000L
    }

    /** The text the post was published with: its `type="text"` content, the Markdown after the XHTML (rich-plan Decision 1). */
    private fun publishedText() = publishedEntry().children.single { it.name == "content" && it.getAttribute("type") == "text" }.content
}
