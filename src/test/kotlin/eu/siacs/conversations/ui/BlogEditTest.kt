package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.microblog.AuthorPostsActivity
import am.cyberhayq.chat.ui.microblog.MICROBLOG_NODE
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import eu.siacs.conversations.ui.BlogServer.Fault
import eu.siacs.conversations.ui.BlogServer.Kind
import eu.siacs.conversations.xml.Namespace
import eu.siacs.conversations.xmpp.Jid
import im.conversations.android.xmpp.model.stanza.Iq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Editing and deleting own posts (slice 3a), plan tests 7 to 9. */
internal class BlogEditTest : BlogPublishFixture() {

    // Plan test 7: editing.

    @Test
    fun anEditChangesOnlyTheTitleTheTextAndTheUpdatedTime() {
        // As a server sends an entry another client wrote by hand: with line breaks between the elements.
        val base = atomEntry(ITEM, more = EXTRAS).replace("><", ">\n  <")
        hold(ITEM to base)
        openComposer(item = ITEM)
        assertWritten("Title of $ITEM", TITLE)
        assertWritten("Text of $ITEM")
        write("New text", title = "New title")

        publish()

        assertSent(1, Kind.PUBLISH)
        assertEquals(ITEM, publishedItem().getAttribute("id"))
        val updated = publishedEntry().findChild("updated")?.content
        assertNotEquals("2026-12-20T10:00:00Z", updated)
        val expected = atomEntry(ITEM, title = "New title", text = "New text", updated = updated, more = EXTRAS)
        assertEquals(parseElement(expected).xml(), publishedEntry().xml().replace(Regex(">\\s+<"), "><"))
        assertNoDraft(ITEM)
    }

    @Test
    fun anEditOfATatrakPostKeepsItsAtomId() {
        server.node = BlogServer.Node()
        openComposer()
        write("First version")
        publish()
        assertSent(1, Kind.PUBLISH)
        val id = publishedItem().getAttribute("id")!!
        openComposer(item = id)
        assertWritten("First version")
        write("Second version")

        publish()

        assertSent(2, Kind.PUBLISH)
        assertEquals(id, publishedItem(1).getAttribute("id"))
        assertEquals(publishedEntry(0).findChild("id")?.content, publishedEntry(1).findChild("id")?.content)
        assertEquals(publishedEntry(0).findChild("published")?.content, publishedEntry(1).findChild("published")?.content)
    }

    @Test
    fun anEntryWithXhtmlCannotBeEdited() = assertNotEditable(
        atomEntry(ITEM, content = "<content type='text'>Plain</content><content type='xhtml'><div xmlns='http://www.w3.org/1999/xhtml'><p>Rich</p></div></content>"),
    )

    @Test
    fun anEntryWithTwoTextsCannotBeEdited() =
        assertNotEditable(atomEntry(ITEM, content = "<content>One</content><content>Two</content>"))

    @Test
    fun anEntryWithLinkedContentCannotBeEdited() =
        assertNotEditable(atomEntry(ITEM, content = "<content type='text' src='https://example.com/post'>Plain</content>"))

    @Test
    fun anEntryWithASummaryCannotBeEdited() =
        assertNotEditable(atomEntry(ITEM, more = "<summary>In short</summary>"))

    @Test
    fun anEntryWithATypedTitleCannotBeEdited() =
        assertNotEditable(atomEntry(ITEM).replace("<title>", "<title type='html'>"))

    // The stream's parser loses text between child elements, so it could not go back as it came.
    @Test
    fun anEntryWithANestedExtensionCannotBeEdited() =
        assertNotEditable(atomEntry(ITEM, more = "<place xmlns='urn:example:extension'>By the <name>Bridge</name></place>"))

    // The parser drops text between elements and the names of prefixes, so these would be sent back without them.
    @Test
    fun anEntryWithAnExtensionInItsSourceCannotBeEdited() =
        assertNotEditable(atomEntry(ITEM, more = "<source><id>tag:example.com,2026:source</id>${mixed("By")}</source>"))

    @Test
    fun anEntryWithAnExtensionInItsAuthorCannotBeEdited() =
        assertNotEditable(atomEntry(ITEM, more = "<author><name>Bob</name>${mixed("By")}</author>"))

    @Test
    fun anEntryWithAPrefixedAttributeCannotBeEdited() = assertNotEditable(atomEntry(ITEM, more = PREFIXED))

    @Test
    fun anEntryTooLargeToStoreCannotBeEdited() {
        fun padded(kib: Int) = atomEntry(ITEM, more = "<place xmlns='urn:example:extension'>${"x".repeat(kib * 1024)}</place>")
        hold(ITEM to padded(230))

        val refused = composer(item = ITEM)

        assertShown("This post is too large to edit in Tatrak")
        assertTrue("the entry can be edited", nodes(field(TEXT)).isEmpty())
        assertFalse("a retry changes nothing", offers("Try again"))
        assertNoDraft(ITEM)
        close(refused)
        hold(ITEM to padded(200))
        openComposer(item = ITEM)
        assertWritten("Text of $ITEM")
    }

    @Test
    fun anUnreadableStoredOperationStaysLocked() {
        unresolvedEdit(Fault.LOST)
        db.execSQL("UPDATE tatrak_blog_draft SET base = '<entry', op_entry = '<entry'")
        restart()

        composer(item = ITEM)
        assertShown(CHECK)
        tap(CHECK)

        assertUnresolved()
        assertWritten("New text")
        assertEquals("unresolved", draft(ITEM)?.get("op_state"))
        assertSent(1, Kind.PUBLISH)
    }

    @Test
    fun aLinkAddedElsewhereIsNotOverwritten() {
        hold(ITEM to atomEntry(ITEM))
        openComposer(item = ITEM)
        write("My version")
        val theirs = atomEntry(ITEM, more = ADDED)
        hold(ITEM to theirs)

        publish()

        assertSent(0, Kind.PUBLISH)
        assertEquals(theirs, server.node!!.items[ITEM])
        assertShown(CHANGED)
        assertOffers(NEWER)
    }

    @Test
    fun aConflictThatCannotBeStoredKeepsTheEditLocked() {
        unresolvedEdit(Fault.DROPPED)
        hold(ITEM to atomEntry(ITEM, text = "Their version", updated = LATER_TIME))
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true

        tap(CHECK)

        assertShown(NOT_SAVED)
        assertFalse("the text can be edited over an operation still unresolved in storage", writable())
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
        tap(CHECK)
        assertShown(CHANGED)
        assertEquals("conflict", draft(ITEM)?.get("op_state"))
        assertTrue("the text stays locked", eventually(::writable))
    }

    /** `new` is a valid item ID. */
    @Test
    fun aPostWithTheIdNewIsNotTheNewPostsDraft() {
        hold("new" to atomEntry("new"))
        close(openComposer().also { write("A new post") })

        val editor = openComposer(item = "new")

        assertWritten("Text of new")
        write("An edit")
        close(editor)
        restart()
        close(openComposer().also { assertWritten("A new post") })
        openComposer(item = "new")
        assertWritten("An edit")
    }

    @Test
    fun deletingAPostWithTheIdNewKeepsTheNewPostsDraft() {
        hold("new" to atomEntry("new"))
        close(openComposer().also { write("A new post") })
        restart()
        openViewer("new")
        tap(OPTIONS)
        tap("Delete")

        confirm("Delete")

        assertSent(1, Kind.RETRACT)
        assertEquals(listOf("A new post"), drafts().map { it["body"] })
    }

    @Test
    fun aReplacementOfADeletedPostOutlivesTheOldPostAndTheNewDraft() {
        hold(ITEM to atomEntry(ITEM))
        close(openComposer().also { write("A new post") })
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        val editor = openComposer(item = ITEM)
        write("New text")
        server.node!!.items.remove(ITEM)
        publish()
        assertShown(DELETED)
        server.refuse(Kind.PUBLISH, "forbidden")
        tap("Publish as a new post")
        assertShown(REFUSED)
        close(editor)

        // The old post is still on the page.
        tap(OPTIONS)
        tap("Delete")
        confirm("Delete")

        assertEquals("the kept drafts", setOf("A new post", "New text"), drafts().map { it["body"] }.toSet())
        restart()
        openBlogs("My blog")
        assertShown("Unsent post")
        tap("Unsent post")
        val started = org.robolectric.Shadows.shadowOf(controller.get()).nextStartedActivity
        launch(am.cyberhayq.chat.ui.microblog.ComposeActivity::class.java, started)
        assertWritten("New text")
        publish()
        assertSent(2, Kind.PUBLISH)
        assertEquals("New text", publishedEntry(1).findChild("content")?.content)
        assertEquals(listOf("A new post"), drafts().map { it["body"] })
    }

    @Test
    fun aChangeElsewhereBeforeTheDraftIsOpenedAgainOffersTheNewerVersion() {
        unsentEdit("My version")
        hold(ITEM to atomEntry(ITEM, text = "Their version", updated = LATER_TIME))

        composer(item = ITEM)

        assertShown(CHANGED)
        assertOffers("Cancel")
        assertFalse("the changed post can be overwritten", offers(PUBLISH))
        tap(NEWER)
        // The author's text stays; only the version it replaces is new.
        assertWritten("My version")
        publish()
        assertSent(1, Kind.PUBLISH)
        assertEquals("My version", publishedEntry().findChild("content")?.content)
    }

    @Test
    fun aChangeElsewhereWhileTheEditorIsOpenIsNotOverwritten() {
        hold(ITEM to atomEntry(ITEM))
        openComposer(item = ITEM)
        write("My version")
        val theirs = atomEntry(ITEM, text = "Their version", updated = LATER_TIME)
        hold(ITEM to theirs)

        publish()

        assertShown(CHANGED)
        assertOffers(NEWER)
        assertOffers("Cancel")
        assertSent(0, Kind.PUBLISH)
        assertEquals(theirs, server.node!!.items[ITEM])
        tap("Cancel")
        assertSent(0, Kind.PUBLISH)
        assertEquals("My version", draft(ITEM)?.get("body"))
    }

    // Plan test 6 for an edit: one test for each row of the decision 6 table.

    @Test
    fun anEditTheServerHoldsAsSentIsComplete() {
        unresolvedEdit(Fault.LOST)

        tap(CHECK)

        assertNoDraft(ITEM)
        assertSent(1, Kind.PUBLISH)
    }

    @Test
    fun anEditTheServerDidNotApplyIsSentAgainOnATap() {
        unresolvedEdit(Fault.DROPPED)
        tap(CHECK)
        assertOffers(AGAIN)
        assertSent(1, Kind.PUBLISH)
        val reads = server.sent(Kind.ITEM).size

        tap(AGAIN)

        assertSent(2, Kind.PUBLISH)
        assertTrue("the post was not read again before the second try", server.sent(Kind.ITEM).size > reads)
        assertNoDraft(ITEM)
        assertEquals("New text", parseElement(server.node!!.items[ITEM]!!).findChild("content")?.content)
    }

    @Test
    fun anEditOfAPostDeletedElsewhereCanOnlyBecomeANewPost() {
        unresolvedEdit(Fault.DROPPED)
        server.node!!.items.remove(ITEM)

        tap(CHECK)

        assertShown(DELETED)
        assertSent(1, Kind.PUBLISH)
        assertEquals("paused", draft(ITEM)?.get("op_state"))
        assertEquals("New text", draft(ITEM)?.get("body"))
        tap("Publish as a new post")
        assertSent(2, Kind.PUBLISH)
        assertNotEquals("the deleted post is back", ITEM, publishedItem(1).getAttribute("id"))
        assertNotEquals(publishedEntry(0).findChild("id")?.content, publishedEntry(1).findChild("id")?.content)
        assertEquals("New text", publishedEntry(1).findChild("content")?.content)
    }

    @Test
    fun anEditThatMetAnotherChangeOffersTheNewerVersion() {
        unresolvedEdit(Fault.DROPPED)
        hold(ITEM to atomEntry(ITEM, text = "Their version", updated = LATER_TIME))

        tap(CHECK)

        assertShown(CHANGED)
        assertOffers(NEWER)
        assertOffers("Cancel")
        assertSent(1, Kind.PUBLISH)
        assertEquals("conflict", draft(ITEM)?.get("op_state"))
        assertEquals("New text", draft(ITEM)?.get("body"))
    }

    @Test
    fun anEditWhoseReadIsDeniedStaysUnresolved() {
        unresolvedEdit(Fault.LOST)
        server.refuse(Kind.ITEM, "forbidden")

        tap(CHECK)

        assertUnresolved()
        assertOffers(CHECK)
        assertSent(1, Kind.PUBLISH)
        assertEquals("New text", draft(ITEM)?.get("body"))
    }

    @Test
    fun anEditWhoseReadFailsStaysUnresolved() {
        unresolvedEdit(Fault.LOST)
        server.refuse(Kind.ITEM, "internal-server-error")

        tap(CHECK)

        assertUnresolved()
        assertOffers(CHECK)
        assertSent(1, Kind.PUBLISH)
        assertEquals("New text", draft(ITEM)?.get("body"))
    }

    @Test
    fun aDisconnectDuringAnEditReadsBackBeforeAnythingIsSent() {
        sendEdit(Fault.LOST)
        val reads = server.sent(Kind.ITEM).size

        service.a.online = false
        server.disconnect()
        settle()
        assertUnresolved()
        service.a.online = true
        online()

        assertNoDraft(ITEM)
        assertSent(1, Kind.PUBLISH)
        assertTrue("the post was not read back", server.sent(Kind.ITEM).size > reads)
    }

    @Test
    fun aProcessDeathDuringAnEditReadsBackBeforeAnythingIsSent() {
        sendEdit(Fault.LOST)
        val reads = server.sent(Kind.ITEM).size

        restart()

        assertNoDraft(ITEM)
        assertSent(1, Kind.PUBLISH)
        assertTrue("the post was not read back", server.sent(Kind.ITEM).size > reads)
    }

    // Plan test 8: the edited mark.

    @Test
    fun aPostIsMarkedRightAfterItsEdit() {
        hold(ITEM to atomEntry(ITEM))
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        assertFalse("a post nobody edited is marked", marked("Title of $ITEM"))
        openComposer(item = ITEM)
        write("New text", title = "Second title")

        publish()

        assertSent(1, Kind.PUBLISH)
        assertTrue("the edited post has no mark", eventually { marked("Second title") })
    }

    @Test
    fun theContactsFeedMarksOnlyEditedPosts() {
        h.automaticReply = { _, future -> future.set(revisions()) }
        openBlogs("Contacts")

        assertMarks()
    }

    @Test
    fun theAuthorListMarksOnlyEditedPosts() {
        h.automaticReply = { _, future -> future.set(revisions()) }
        launch(AuthorPostsActivity::class.java, AuthorPostsActivity.intent(app, BLOG_PUBLISHER, service.a.uuid))

        assertMarks()
    }

    @Test
    fun theViewerMarksAnEditedPost() {
        hold("late" to REVISIONS.getValue("late"), "same" to REVISIONS.getValue("same"))
        openViewer("late")
        assertShown("Text of late")
        assertTrue("the viewer has no edited mark", eventually { nodes(hasText(MARK, substring = true)).isNotEmpty() })
        picture("blog_post_edited")
    }

    @Test
    fun theMarkIsStoredWithThePost() {
        hold(*REVISIONS.toList().toTypedArray())
        openBlogs("My blog")
        assertShown("Title of late")
        picture("blog_my_edited")

        assertTrue("no edited column", "edited" in db.rawQuery("SELECT * FROM tatrak_blog_post LIMIT 0", null).use { it.columnNames })
        val edited = db.rawQuery("SELECT item_id FROM tatrak_blog_post WHERE edited = 1", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        assertEquals(EDITED, edited)
    }

    // Plan test 9: deleting.

    @Test
    fun aDeleteIsConfirmedAndNotifies() {
        hold(ITEM to atomEntry(ITEM), "other" to atomEntry("other"))
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        assertDialog("Delete this post?")
        assertFalse("the dialog speaks of an edit there is none of", shown(UNSENT))
        assertSent(0, Kind.RETRACT)

        confirm("Delete")

        assertSent(1, Kind.RETRACT)
        val retract = server.sent(Kind.RETRACT).single().iq.findChild("pubsub")!!.findChild("retract")!!
        assertEquals(MICROBLOG_NODE, retract.getAttribute("node"))
        assertTrue("the retraction does not notify", retract.getAttribute("notify") in setOf("true", "1"))
        assertEquals(listOf(ITEM), retract.children.map { it.getAttribute("id") })
        assertEquals(setOf("other"), server.node!!.items.keys)
        // Hidden without waiting for an event.
        assertTrue("the deleted post is still stored", eventually { storedItems(db, service.a.uuid) == listOf("other") })
        assertNoDraft(ITEM)
    }

    @Test
    fun aCancelledDeleteSendsNothing() {
        hold(ITEM to atomEntry(ITEM))
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")

        confirm("Cancel")

        assertSent(0, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    @Test
    fun theConfirmationMentionsAnUnsentEditWhichGoesWithThePost() {
        unsentEdit("My version")
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        assertDialog(UNSENT)

        confirm("Delete")

        assertSent(1, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    @Test
    fun aDeleteTheServerDidNotApplyIsRetriedOnATap() {
        unresolvedDelete(Fault.DROPPED)

        composer(item = ITEM)
        assertOffers(AGAIN)
        assertSent(1, Kind.RETRACT)
        tap(AGAIN)

        assertSent(2, Kind.RETRACT)
        assertNoDraft(ITEM)
        assertTrue("the post is still there", server.node!!.items.isEmpty())
    }

    @Test
    fun aDeleteOfAPostThatIsGoneIsComplete() {
        unresolvedDelete(Fault.LOST)

        composer(item = ITEM)

        assertNoDraft(ITEM)
        assertSent(1, Kind.RETRACT)
        assertTrue("the deleted post is still stored", eventually { storedItems(db, service.a.uuid).isEmpty() })
    }

    @Test
    fun aDeleteOfAPostThatWasAlreadyAbsentIsComplete() {
        hold(ITEM to atomEntry(ITEM))
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        server.node!!.items.clear()

        confirm("Delete")

        assertNoDraft(ITEM)
        assertFalse("an absent post is reported as unresolved", shown(UNRESOLVED))
    }

    @Test
    fun aDeleteOfAPostChangedElsewhereStops() {
        unresolvedDelete(Fault.DROPPED)
        val theirs = atomEntry(ITEM, text = "Their version", updated = LATER_TIME)
        hold(ITEM to theirs)

        composer(item = ITEM)

        assertShown(CHANGED)
        assertFalse("the changed post can still be deleted", offers(AGAIN))
        assertSent(1, Kind.RETRACT)
        assertEquals(theirs, server.node!!.items[ITEM])
    }

    @Test
    fun aDeleteIsNotRepeatedOnAPostThatGotALinkElsewhere() {
        unresolvedDelete(Fault.DROPPED)
        hold(ITEM to atomEntry(ITEM, more = ADDED))

        composer(item = ITEM)

        assertShown(CHANGED)
        assertFalse("the changed post can still be deleted", offers(AGAIN))
        assertSent(1, Kind.RETRACT)
    }

    @Test
    fun aDeleteIsNotRepeatedOnAPostWhoseDroppedTextChanged() {
        unresolvedDelete(Fault.DROPPED, atomEntry(ITEM, more = mixed("By")))
        hold(ITEM to atomEntry(ITEM, more = mixed("Under")))

        composer(item = ITEM)
        settle()

        assertFalse("the changed post can still be deleted", offers(AGAIN))
        assertSent(1, Kind.RETRACT)
    }

    @Test
    fun aPostWhoseDroppedTextChangedIsAskedAboutAgain() {
        hold(ITEM to atomEntry(ITEM, more = mixed("By")))
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        hold(ITEM to atomEntry(ITEM, more = mixed("Under")))

        confirm("Delete")

        assertSent(0, Kind.RETRACT)
        confirm("Delete")
        assertSent(1, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    @Test
    fun aPostWithAPrefixedAttributeCanBeDeleted() {
        hold(ITEM to atomEntry(ITEM, more = PREFIXED))
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        confirm("Delete")

        confirmFresh()

        assertSent(1, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    @Test
    fun anUnresolvedDeleteOfAPostWithAPrefixedAttributeIsAskedAboutAgain() {
        unresolvedDelete(Fault.DROPPED, atomEntry(ITEM, more = PREFIXED))
        restart()

        composer(item = ITEM)
        settle()

        assertFalse("the deletion is repeated without a question", offers(AGAIN))
        assertSent(1, Kind.RETRACT)
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        confirm("Delete")
        confirmFresh()
        assertSent(2, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    @Test
    fun aDeleteWaitsForTheDraftsBeforeItAsks() {
        unsentEdit("My version")
        // The read at the start fails, so the drafts are still to be read.
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = true
        restart()
        BlogFeedFlowsTest.FailingOpenDatabase.failWrites = false
        val storage = busyStorage()
        openViewer(ITEM)
        // Only what the post needs: the drafts are read after it.
        while (!offers(OPTIONS) && storage.isNotEmpty()) {
            storage.removeFirst().run()
            settle()
        }
        tap(OPTIONS)
        tap("Delete")
        assertTrue("asked before the drafts were read", nodes(isDialog()).isEmpty())

        catchUp(storage)

        assertDialog(UNSENT)
        assertEquals("My version", draft(ITEM)?.get("body"))
        confirm("Delete")
        assertSent(1, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    @Test
    fun aTextWrittenAfterADeleteWasConfirmedOfflineIsNotDeleted() {
        hold(ITEM to atomEntry(ITEM))
        openComposer(item = ITEM)
        confirmDeleteOffline()
        write("My version")
        pass(SAVE)

        service.a.online = true
        online()

        assertSent(0, Kind.RETRACT)
        assertEquals("My version", draft(ITEM)?.get("body"))
    }

    // Two windows side by side.
    @Test
    fun aTextStoredAfterADeleteWasConfirmedOfflineIsAskedAbout() {
        hold(ITEM to atomEntry(ITEM))
        openComposer(item = ITEM)
        confirmDeleteOffline { write("My version") }
        pass(SAVE)
        assertEquals("My version", draft(ITEM)?.get("body"))

        service.a.online = true
        online()

        assertSent(0, Kind.RETRACT)
        assertEquals("My version", draft(ITEM)?.get("body"))
        assertDialog(UNSENT)
        confirm("Delete")
        assertSent(1, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    /** The author confirms the deletion of [ITEM] in the viewer while the account is offline. */
    private fun confirmDeleteOffline(asked: () -> Unit = {}) {
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        assertDialog("Delete this post?")
        asked()
        assertFalse(shown(UNSENT))
        service.a.online = false
        confirm("Delete")
        assertSent(0, Kind.RETRACT)
    }

    // A row of schema 72 has no revision.
    @Test
    fun aStoredPostWithoutARevisionIsDeletedOnceItsFreshCopyIsConfirmed() {
        hold(ITEM to atomEntry(ITEM))
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        db.execSQL("UPDATE tatrak_blog_post SET revision = NULL")
        server.before = { if (it == Kind.PAGE) server.refuse(Kind.PAGE, "internal-server-error") }
        restart()
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        tap(OPTIONS)
        tap("Delete")
        confirm("Delete")
        assertSent(0, Kind.RETRACT)

        confirmFresh()

        assertSent(1, Kind.RETRACT)
        assertNoDraft(ITEM)
    }

    @Test
    fun aDeleteStopsAtAnotherRevisionWithTheSameWords() {
        hold(ITEM to atomEntry(ITEM))
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        hold(ITEM to atomEntry(ITEM, updated = LATER_TIME))

        confirm("Delete")

        assertSent(0, Kind.RETRACT)
        assertEquals(setOf(ITEM), server.node!!.items.keys)
        assertDialog(CHANGED)
        confirm("Delete")
        assertSent(1, Kind.RETRACT)
    }

    @Test
    fun aDeleteFromTheListStopsAtAnotherRevisionAndWorksOnceItIsShown() {
        hold(ITEM to atomEntry(ITEM))
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        tap(OPTIONS)
        tap("Delete")
        hold(ITEM to atomEntry(ITEM, more = ADDED))

        confirm("Delete")

        assertSent(0, Kind.RETRACT)
        assertDialog(CHANGED)
        confirm("Delete")
        assertSent(1, Kind.RETRACT)
    }

    @Test
    fun aStoredPostCanBeDeletedBeforeItsPageIsReadAgain() {
        hold(ITEM to atomEntry(ITEM))
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        restart()
        server.before = { if (it == Kind.PAGE) server.refuse(Kind.PAGE, "internal-server-error") }
        openBlogs("My blog")
        assertShown("Title of $ITEM")
        tap(OPTIONS)
        tap("Delete")

        confirm("Delete")

        assertSent(1, Kind.RETRACT)
    }

    @Test
    fun aDeleteWhoseReadIsDeniedStaysUnresolved() {
        unresolvedDelete(Fault.LOST)
        server.refuse(Kind.ITEM, "forbidden")

        composer(item = ITEM)

        assertUnresolved()
        assertOffers(CHECK)
        assertSent(1, Kind.RETRACT)
        assertEquals("delete", draft(ITEM)?.get("op"))
    }

    @Test
    fun aDeleteWhoseReadFailsStaysUnresolved() {
        unresolvedDelete(Fault.LOST)
        server.refuse(Kind.ITEM, "internal-server-error")

        composer(item = ITEM)

        assertUnresolved()
        assertOffers(CHECK)
        assertSent(1, Kind.RETRACT)
        tap(CHECK)
        assertNoDraft(ITEM)
    }

    @Test
    fun aDisconnectDuringADeleteReadsBackBeforeAnythingIsSent() {
        sendDelete(Fault.LOST)
        val reads = server.sent(Kind.ITEM).size

        service.a.online = false
        server.disconnect()
        settle()
        assertEquals("unresolved", draft(ITEM)?.get("op_state"))
        service.a.online = true
        online()

        assertNoDraft(ITEM)
        assertSent(1, Kind.RETRACT)
        assertTrue("the post was not read back", server.sent(Kind.ITEM).size > reads)
    }

    @Test
    fun aProcessDeathDuringADeleteReadsBackBeforeAnythingIsSent() {
        sendDelete(Fault.LOST)
        val reads = server.sent(Kind.ITEM).size

        restart()

        assertNoDraft(ITEM)
        assertSent(1, Kind.RETRACT)
        assertTrue("the post was not read back", server.sent(Kind.ITEM).size > reads)
    }

    private fun hold(vararg entries: Pair<String, String>) {
        val node = server.node ?: BlogServer.Node().also { server.node = it }
        node.items.putAll(entries)
    }

    private fun assertNotEditable(entry: String) {
        hold(ITEM to entry)

        composer(item = ITEM)

        assertShown("This post has formatting Tatrak cannot edit yet")
        assertTrue("the entry can be edited", nodes(field(TEXT)).isEmpty())
        assertFalse(offers(PUBLISH))
        assertSent(0, Kind.PUBLISH)
    }

    /** An extension whose own words, but not those in its element, are lost to the parser. */
    private fun mixed(words: String) = "<by xmlns='urn:example:extension'>$words <name>Bridge</name></by>"

    /** Confirms the question asked again over the server's copy, from the menu when it is not asked by itself. */
    private fun confirmFresh() {
        if (nodes(isDialog()).isEmpty()) {
            tap(OPTIONS)
            tap("Delete")
        }
        confirm("Delete")
    }

    /** An edit of [ITEM] that was written and closed without publishing. */
    private fun unsentEdit(text: String) {
        hold(ITEM to atomEntry(ITEM))
        val screen = openComposer(item = ITEM)
        write(text)
        close(screen)
        assertEquals(text, draft(ITEM)?.get("body"))
    }

    private fun sendEdit(fault: Fault) {
        hold(ITEM to atomEntry(ITEM))
        openComposer(item = ITEM)
        write("New text")
        server.next(Kind.PUBLISH, fault)
        publish()
        assertSent(1, Kind.PUBLISH)
        assertEquals("sending", draft(ITEM)?.get("op_state"))
    }

    private fun unresolvedEdit(fault: Fault) {
        sendEdit(fault)
        pass(TIMEOUT)
        assertUnresolved()
    }

    private fun sendDelete(fault: Fault, entry: String = atomEntry(ITEM)) {
        hold(ITEM to entry)
        val viewer = openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        server.next(Kind.RETRACT, fault)
        confirm("Delete")
        if (server.sent(Kind.RETRACT).isEmpty()) confirmFresh()
        assertSent(1, Kind.RETRACT)
        assertEquals("delete", draft(ITEM)?.get("op"))
        assertEquals("sending", draft(ITEM)?.get("op_state"))
        close(viewer)
    }

    /** A deletion whose answer did not come; opening the composer for the post reads it back. */
    private fun unresolvedDelete(fault: Fault, entry: String = atomEntry(ITEM)) {
        sendDelete(fault, entry)
        pass(TIMEOUT)
        assertEquals("unresolved", draft(ITEM)?.get("op_state"))
    }

    /** Whether the card titled [title] carries the edited mark. */
    private fun marked(title: String) = nodes(hasText(title) and hasText(MARK, substring = true)).isNotEmpty()

    private fun assertMarks() {
        for (id in REVISIONS.keys) assertShown("Title of $id")
        assertEquals("the marked posts", EDITED, REVISIONS.keys.filter { marked("Title of $it") }.toSet())
    }

    private fun revisions(publisher: Jid = BLOG_PUBLISHER) = parseElement(
        "<iq xmlns='jabber:client' type='result' id='page' from='$publisher'><pubsub xmlns='${Namespace.PUB_SUB}'><items node='$MICROBLOG_NODE'>" +
            REVISIONS.entries.joinToString("") { (id, entry) -> "<item id='$id'>$entry</item>" } + "</items></pubsub></iq>",
    ) as Iq

    private companion object {
        const val ITEM = "0f8d2c1e-post"
        const val LATER_TIME = "2026-12-21T10:00:00Z"
        const val TIMEOUT = 16_000L
        const val MARK = "edited"
        const val SAVE = 1_100L
        const val PREFIXED = "<link xmlns:x='urn:example:extension' x:flag='yes' rel='related' href='https://example.com/related'/>"
        const val ADDED = "<link rel='related' href='https://example.com/related'/>"
        const val UNSENT = "Your unsent edit of it is deleted too."

        /** What Tatrak does not edit and must send back as it came. */
        const val EXTRAS = "<link rel='alternate' href='https://example.com/post' type='text/html'/><link rel='replies' href='xmpp:alice@example.com?;node=comments'/>" +
            "<category term='news'/><category term='test'/><generator uri='https://example.com' version='1'>Other client</generator>" +
            "<place xmlns='urn:example:extension' near='river'>Bridge</place>"

        /** Posts around the one-second boundary, by item ID. */
        val REVISIONS = mapOf(
            "late" to atomEntry("late", updated = "2026-12-20T11:00:00Z"),
            "second" to atomEntry("second", updated = "2026-12-20T10:00:01Z"),
            "same" to atomEntry("same", published = "2026-12-20T10:00:00.100Z", updated = "2026-12-20T10:00:00.900Z"),
            "fresh" to atomEntry("fresh"),
            "earlier" to atomEntry("earlier", updated = "2026-12-20T09:00:00Z"),
            "undated" to atomEntry("undated", published = null, updated = "2026-12-20T11:00:00Z"),
            "unchanged" to atomEntry("unchanged", updated = null),
        )
        val EDITED = setOf("late", "second")
    }
}
