package eu.siacs.conversations.ui

import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogPublisher
import am.cyberhayq.chat.microblog.TATRAK_BLOG
import am.cyberhayq.chat.microblog.XHTML
import am.cyberhayq.chat.microblog.parse
import am.cyberhayq.chat.microblog.runs
import am.cyberhayq.chat.microblog.visibleText
import am.cyberhayq.chat.microblog.xhtml
import am.cyberhayq.chat.ui.microblog.ComposeActivity
import am.cyberhayq.chat.ui.microblog.PostActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import eu.siacs.conversations.ui.BlogServer.Fault
import eu.siacs.conversations.ui.BlogServer.Kind
import eu.siacs.conversations.xml.Element
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Formatted posts and articles (slice 3b-1), plan tests 9 to 41 of the rich posts design; tests 1 to 8 and 39 are
 * in `BlogMarkdownTest` and `BlogXhtmlTest`, tests 26 and 34 in `BlogReaderSchemaTest`, the notification of test 38 in
 * `BlogAlertsTest`. The editor's labels are the planned English
 * strings: the mode switch [MARKDOWN] / [VISUAL], the toolbar, the [POST] / [ARTICLE] choice and [UNDO]. In the Markdown
 * mode the source is one field labelled "Text"; in the visual mode an empty new post's block field is labelled "Text".
 */
internal class BlogRichTest : BlogPublishFixture() {

    // Plan test 9.
    @Test
    fun aFormattedPostIsPublishedWithXhtmlFirstMarkdownSecondTitleUpdatedAndTheExtensionWithoutSummaryOrCategory() {
        openComposer()
        tap(MARKDOWN)
        write("**Big** news about #tatrak and #blogs", title = "Formatted")

        publish()

        assertSent(1, Kind.PUBLISH)
        val entry = publishedEntry()
        assertEquals("the contents in order", listOf("xhtml", "text"), contents(entry).map { it.getAttribute("type") })
        assertEquals("the Markdown", "**Big** news about #tatrak and #blogs", contents(entry)[1].content)
        val div = contents(entry)[0].children.single()
        assertEquals("div" to XHTML, div.name to div.namespace)
        assertTrue("no bold run in ${div.runs()}", "strong:Big" in div.runs())
        assertEquals("Formatted", entry.findChild("title")?.content)
        assertNotNull("no updated", entry.findChild("updated")?.content)
        assertEquals("the extension's format", "post", entry.findChild("blog", TATRAK_BLOG)?.getAttribute("format"))
        assertNull("a summary", entry.findChild("summary"))
        assertTrue("a category, though hashtags stay text", entry.children.none { it.name == "category" })
    }

    // Plan test 10.
    @Test
    fun aPlainPostWithoutATitleIsPublishedWithXhtmlEscapedMarkdownAndADerivedTitle() {
        openComposer()
        write(PLAIN)

        publish()

        assertSent(1, Kind.PUBLISH)
        val entry = publishedEntry()
        assertEquals("the contents in order", listOf("xhtml", "text"), contents(entry).map { it.getAttribute("type") })
        assertEquals("the derived title", DERIVED, entry.findChild("title")?.content)
        assertEquals("the XHTML does not read as written", PLAIN, contents(entry)[0].children.single().visibleText())
        assertEquals("the Markdown does not read as written", PLAIN, xhtml(parse(contents(entry)[1].content)).visibleText())
        openViewer(publishedItem().getAttribute("id"))
        assertTrue("the body is not shown", eventually { nodes(hasText("1. not a list", substring = true)).isNotEmpty() })
        assertFalse("the derived title is shown", shown(DERIVED))
    }

    // Plan test 11.
    @Test
    fun aMonoclesShapedEntryShowsTheMarkdownFormatting() {
        hold(
            ITEM to richEntry(
                ITEM, "**Bold** and _italic_", "<p><strong><span>Bold</span></strong><span> and </span><em><span>italic</span></em></p>",
                title = "", format = null, textFirst = true,
            ),
        )

        openViewer(ITEM)

        assertShownStyled("Bold and italic", "Bold" to BOLD_STYLE, "italic" to ITALIC_STYLE)
    }

    // Plan test 12.
    @Test
    fun aMovimShapedEntryShowsTheBodyOnce() {
        hold(
            ITEM to richEntry(
                ITEM, "Movim **body**", "<p><span>Movim </span><strong><span>body</span></strong></p>",
                title = "Movim title", format = null, more = "<summary>Movim body</summary>",
            ),
        )

        openViewer(ITEM)

        assertShown("Movim title")
        assertShownStyled("Movim body", "body" to BOLD_STYLE)
        assertEquals("the times the body is shown", 1, compose.onAllNodes(hasText("Movim body", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue("the markup is shown", nodes(hasText("**", substring = true)).isEmpty())
    }

    // Plan test 13: passes today, and must keep passing.
    @Test
    fun aTextOnlyEntryShowsItsAsterisks() {
        hold(ITEM to atomEntry(ITEM, text = "2*3*4 and *not italic*"))

        openViewer(ITEM)

        assertShown("2*3*4 and *not italic*")
        assertTrue("styled as Markdown", styledText("2*3*4 and *not italic*")!!.spanStyles.none { ITALIC_STYLE(it.item) || BOLD_STYLE(it.item) })
    }

    // Plan test 14: the text of the parsed tree, one paragraph per block, no formatting or images (rich-plan Decision 4).
    @Test
    fun anXhtmlOnlyEntryShowsItsTextAsParagraphsWithoutImagesAndIsNotEditable() {
        val entry = atomEntry(
            ITEM,
            content = "<content type='xhtml'><div xmlns='$XHTML'><h2><span>A heading</span></h2><p><span>plain para</span></p>" +
                "<p><strong><span>strong words</span></strong></p><ul><li><span>item one</span></li></ul>" +
                "<p><img src='https://example.org/picture.png' alt='picture words'/></p></div></content>",
        )
        hold(ITEM to entry)
        val viewer = openViewer(ITEM)

        for (part in listOf("A heading", "plain para", "strong words", "item one")) {
            assertTrue("not shown: $part", eventually { textWith(part) != null })
        }
        assertTrue("formatted: ${textWith("strong words")?.spanStyles}", textWith("strong words")!!.ranges(BOLD_STYLE).isEmpty())
        assertTrue("the image is shown", texts().none { "picture" in it.text })
        close(viewer)
        assertNotEditable(entry)
    }

    // Plan test 15, the reader's side; the author's side is in BlogMarkdownTest.
    @Test
    fun entityReferencesInMarkdownShowAsTheirCharacters() {
        hold(ITEM to richEntry(ITEM, "&amp;gt; quoted\n\na &amp;lt; b &amp;amp; c", "<p><span>&gt; quoted</span></p><p><span>a &lt; b &amp; c</span></p>"))

        openViewer(ITEM)

        assertShown("> quoted")
        assertShown("a < b & c")
    }

    // Plan test 16.
    @Test
    fun aTatrakPostWithoutItsExtensionShowsByTheLengthRuleOpensReadOnlyAndKeepsItsText() {
        val entry = richEntry(ITEM, LONG, "<p><span>$LONG</span></p>", title = "Long article", format = null)
        hold(ITEM to entry)
        openBlogs("My blog")

        assertShown("Long article")
        assertTrue("the card shows no start of the text", eventually { nodes(hasText("word word", substring = true)).isNotEmpty() })
        assertTrue("the Article card shows more than its first 200 characters", nodes(hasText("TAILEND", substring = true)).isEmpty())
        val viewer = openViewer(ITEM)
        assertTrue("the post lost its end", eventually { nodes(hasText("TAILEND", substring = true)).isNotEmpty() })
        close(viewer)
        assertNotEditable(entry)
    }

    // Plan test 17, the reader's side: passes today, and must keep passing.
    @Test
    fun anEntryWithAContentOver32KiBIsStillDropped() {
        hold(
            "big" to atomEntry("big", text = "x".repeat(33_000), published = "2026-12-20T11:00:00Z"),
            "small" to atomEntry("small"),
        )

        openBlogs("My blog")

        assertShown("Title of small")
        assertFalse("the entry over 32 KiB is shown", shown("Title of big"))
    }

    // Plan test 17, the author's side.
    @Test
    fun theBytesLeftCountTheEscapedMarkdown() {
        openComposer()

        // Each literal star is sent escaped, as backslash and star; the XHTML is not counted, the derived title is:
        // 80 stars and "…", 83 bytes (rich-plan Decision 10).
        write("*".repeat(16_000))

        assertShown("${768 - 83} bytes left")
    }

    // Plan test 18.
    @Test
    fun aPostTatrakPublishedWithFormattingOpensInTheEditorWithItsFormatting() {
        hold(ITEM to richEntry(ITEM, "**Hello** world", "<p><strong><span>Hello</span></strong><span> world</span></p>", title = "Formatted"))

        composer(item = ITEM)

        assertTrue("the editor does not show the post's text", eventually { nodes(hasSetTextAction() and hasText("Hello world")).isNotEmpty() })
        assertEquals("the bold", listOf(0..4), drawn("Hello world").ranges(BOLD_STYLE))
        assertWritten("Formatted", TITLE)
    }

    // Plan test 19: passes today, and must keep passing.
    @Test
    fun aRichPostMovimWroteOnTheSameAccountOpensReadOnly() = assertNotEditable(
        richEntry(
            ITEM, "Movim **body**", "<p><span>Movim </span><strong><span>body</span></strong></p>",
            title = "Movim title", format = null, more = "<summary>Movim body</summary>",
        ),
    )

    // Plan test 20.
    @Test
    fun switchingFromVisualToMarkdownAndBackKeepsTheDocument() {
        openComposer()
        tap(MARKDOWN)
        write(SOURCE)

        tap(VISUAL)
        assertTrue("the heading is not a block of its own", eventually { nodes(hasSetTextAction() and hasText("A heading")).isNotEmpty() })
        assertVisualStyles()
        tap(MARKDOWN)
        assertWritten(SOURCE)
        tap(VISUAL)
        assertVisualStyles()
    }

    // Plan test 21.
    @Test
    fun switchingFromMarkdownWithATableAsksFirstAndCancelKeepsTheSource() {
        openComposer()
        tap(MARKDOWN)
        val source = "| a | b |\n|---|---|\n| 1 | 2 |\n\nAfter the table"
        write(source)

        tap(VISUAL)

        assertTrue("no question names the table", eventually { nodes(hasText("| a | b |", substring = true) and hasAnyAncestor(isDialog())).isNotEmpty() })
        confirm(CANCEL)
        assertWritten(source)
    }

    // Plan test 22.
    @Test
    fun boldOverASelectionKeepsItsRangeWhileTypingInsideAndAroundIt() {
        openComposer()
        compose.onNode(field(TEXT)).performTextInput("Hello world")
        editor("Hello world").performTextInputSelection(TextRange(0, 5))

        tap(BOLD)

        assertEquals("the bold", listOf(0..4), drawn("Hello world").ranges(BOLD_STYLE))
        type("Hello world", 2, "X")
        type("HeXllo world", 0, "Y")
        type("YHeXllo world", 7, "Z")
        type("YHeXlloZ world", 14, "!")
        // Bold grows inside and at its end, not at its start.
        assertEquals("the bold", listOf(1..7), drawn("YHeXlloZ world!").ranges(BOLD_STYLE))
    }

    // Plan test 23.
    @Test
    fun aLinkOverBoldTextKeepsTheBoldOnBothSides() {
        val text = "Read the best docs now"
        openComposer()
        compose.onNode(field(TEXT)).performTextInput(text)
        editor(text).performTextInputSelection(TextRange(5, 18))
        tap(BOLD)
        editor(text).performTextInputSelection(TextRange(9, 13))

        tap(LINK)
        compose.onNode(field(URL) and hasAnyAncestor(isDialog())).performTextReplacement("https://example.org")
        confirm(OK)

        val shown = drawn(text)
        assertEquals("the bold", listOf(5..17), shown.ranges(BOLD_STYLE))
        assertTrue(
            "the link has no style of its own over \"best\": ${shown.spanStyles}",
            shown.spanStyles.any { it.start == 9 && it.end == 13 && it.item.copy(fontWeight = null) != SpanStyle() },
        )
        tap(MARKDOWN)
        assertTrue("the link's address is lost: ${written()}", written().orEmpty().contains("](https://example.org)"))
    }

    // Plan test 24.
    @Test
    fun undoRestoresTheStateBeforeTheLast800MsGroup() {
        openComposer()
        compose.onNode(field(TEXT)).performTextInput("Hello")
        pass(1_000)
        editor("Hello").performTextInput(" wor")
        pass(200)
        editor("Hello wor").performTextInput("ld")

        tap(UNDO)

        assertTrue("Undo did not go back to the text before the last group", eventually { nodes(hasSetTextAction() and hasText("Hello")).isNotEmpty() })
    }

    // Plan test 25.
    @Test
    fun thePostOrArticleChoiceAndTheFormatSurviveProcessDeathAndReopeningTheDraft() {
        val screen = openComposer()
        write("A short text the author calls an article")
        tap(ARTICLE)
        assertChosen(ARTICLE)
        pass(SAVE)

        val saved = kill(screen)
        val restored = launch(ComposeActivity::class.java, ComposeActivity.intent(app, service.a.uuid), saved)

        assertWritten("A short text the author calls an article")
        assertChosen(ARTICLE)
        assertEquals("the stored format", "article", draft()?.get("format"))
        assertEquals("the stored markup", "markdown", draft()?.get("markup"))
        close(restored)
        openComposer()
        assertChosen(ARTICLE)
    }

    // Plan test 27: a formatted Post in the feed.
    @Test fun aFormattedPostInTheFeedLight() = formattedPostInTheFeed("blog_rich_feed_post")

    @Config(qualifiers = "+night")
    @Test fun aFormattedPostInTheFeedDark() = formattedPostInTheFeed("blog_rich_feed_post_dark")

    // Plan test 27: an Article card.
    @Test fun anArticleCardLight() = articleCard("blog_rich_article_card")

    @Config(qualifiers = "+night")
    @Test fun anArticleCardDark() = articleCard("blog_rich_article_card_dark")

    // Plan test 27: the article screen.
    @Test fun theArticleScreenLight() = articleScreen("blog_rich_article_screen")

    @Config(qualifiers = "+night")
    @Test fun theArticleScreenDark() = articleScreen("blog_rich_article_screen_dark")

    // Plan test 27: the visual editor with the toolbar.
    @Test fun theVisualEditorWithTheToolbarLight() = visualEditor("blog_rich_editor_visual")

    @Config(qualifiers = "+night")
    @Test fun theVisualEditorWithTheToolbarDark() = visualEditor("blog_rich_editor_visual_dark")

    // Plan test 27: the Markdown mode.
    @Test fun theMarkdownModeLight() = markdownMode("blog_rich_editor_markdown")

    @Config(qualifiers = "+night")
    @Test fun theMarkdownModeDark() = markdownMode("blog_rich_editor_markdown_dark")

    // Plan test 28: passes today, where the article screen is its own activity, and must keep passing.
    @Test
    fun backFromTheArticleScreenReturnsToTheSameFeedPosition() {
        hold(*(1..12).map { n -> id(n) to atomEntry(id(n), published = "2026-12-%02dT10:00:00Z".format(n)) }.toTypedArray())
        openBlogs("My blog")
        assertShown("Title of ${id(12)}")
        val target = id(3)
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.IndexForKey) and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText("Title of", substring = true)))
            .performScrollToKey("${service.a.jid.asBareJid().toString().length}:${service.a.jid.asBareJid()}$target")
        settle()
        val before = top("Title of $target")
        compose.onNode(hasText("Title of $target") and hasClickAction()).performClick()
        settle()
        val viewer = launch(PostActivity::class.java, checkNotNull(shadowOf(controller.get()).nextStartedActivity) { "the card opened no post" })

        back(viewer)
        close(viewer)

        assertEquals("the card's place in the feed", before, top("Title of $target"))
    }

    // Plan test 29: a Tatrak entry is faithful with its nested XHTML, so the delete asks once (rich-plan Decision 9).
    @Test
    fun deletingAFormattedPostTatrakPublishedRetractsItWithoutAskingAgain() {
        hold(ITEM to richEntry(ITEM, "**Hello** world", "<p><strong><span>Hello</span></strong><span> world</span></p>"))
        val viewer = openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")

        confirm("Delete")
        settle()

        assertTrue("the delete asks again as if the post changed elsewhere (rich-plan Decision 9)", nodes(isDialog()).isEmpty())
        assertSent(1, Kind.RETRACT)
        close(viewer)
    }

    // Plan test 29: the retry of a delete whose answer was lost compares the stored entry, nested XHTML included.
    @Test
    fun aLostDeleteOfAFormattedPostIsRetriedWithoutAConflict() {
        hold(ITEM to richEntry(ITEM, "**Hello** world", "<p><strong><span>Hello</span></strong><span> world</span></p>"))
        val viewer = openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")
        server.next(Kind.RETRACT, Fault.DROPPED)
        confirm("Delete")
        // Today the delete asks a second time before it sends.
        if (server.sent(Kind.RETRACT).isEmpty()) confirm("Delete")
        assertSent(1, Kind.RETRACT)
        close(viewer)
        pass(TIMEOUT)

        composer(item = ITEM)

        assertFalse("the retry ends as a conflict (rich-plan Decision 9)", eventually { shown(CHANGED) })
        assertOffers(AGAIN)
        tap(AGAIN)
        assertSent(2, Kind.RETRACT)
    }

    // Plan test 29: an unsent edit of a formatted post is checked against the post; the nested XHTML is no change.
    @Test
    fun anUnsentEditOfAFormattedPostPublishesWithoutAConflict() {
        val entry = richEntry(ITEM, "**Hello** world", "<p><strong><span>Hello</span></strong><span> world</span></p>", title = "Formatted")
        hold(ITEM to entry)
        db.execSQL(
            "INSERT INTO tatrak_blog_draft (account_uuid, slot, item_id, atom_id, title, body, base, saved_at) VALUES (?, ?, ?, ?, ?, ?, ?, 1)",
            arrayOf<Any?>(service.a.uuid, "item:$ITEM", ITEM, "tag:example.com,2026-12-20:$ITEM", "Formatted", "Edited text", BlogPublisher.xml(BlogPublisher.parse(entry))),
        )
        restart()

        composer(item = ITEM)

        assertFalse("the unchanged post reads as changed elsewhere (rich-plan Decision 9)", eventually { shown(CHANGED) })
        write("Edited again")
        publish()
        assertSent(1, Kind.PUBLISH)
    }

    // Plan test 30: bytes-left counts the title as published, a derived one too (rich-plan Decisions 2 and 10).
    @Test
    fun anUntitledPostCountsItsDerivedTitleAndCannotPassTheLimitWithIt() {
        openComposer()
        // The derived title: thirteen words without the last space (77 bytes) and "…" (3 bytes).
        val fits = "words ".repeat(5_427) + "end"
        write(fits)
        assertShown("123 bytes left")

        val over = "words ".repeat(5_450) + "end"
        write(over)

        assertFalse("the title derived from the text takes the post past 32 KiB, yet it can be published", written() == over && offers(PUBLISH))
    }

    // Plan test 31: the title equal to the derived one is derived again from the new first line (rich-plan Decision 2).
    @Test
    fun anUntitledPostTatrakPublishedOpensWithAnEmptyTitleAndGetsANewDerivedTitle() {
        hold(
            ITEM to richEntry(
                ITEM, "First line of the post\n\nSecond paragraph", "<p><span>First line of the post</span></p><p><span>Second paragraph</span></p>",
                title = "First line of the post",
            ),
        )

        composer(item = ITEM)

        assertTrue("the editor does not open a post Tatrak published (rich-plan Decisions 2 and 9)", eventually { nodes(field(TITLE)).isNotEmpty() })
        assertWritten("", TITLE)
        tap(MARKDOWN)
        write("New first line\n\nSecond paragraph")
        publish()
        assertSent(1, Kind.PUBLISH)
        assertEquals("the derived title", "New first line", publishedEntry().findChild("title")?.content)
    }

    // Plan test 32: the row check takes the whole entry, whose XHTML is several times the Markdown (rich-plan Decision 10).
    @Test
    fun aDenselyFormattedPostThatDoesNotFitTheRowIsNotSentAndKeepsItsDraft() {
        openComposer()
        // Today there is no Markdown mode, and the text goes out as written.
        if (offers(MARKDOWN)) tap(MARKDOWN)
        val source = List(5_400) { "_\"'\"_" }.joinToString(" ")
        write(source, title = "Dense")
        pass(SAVE)

        publish()
        settle()

        assertSent(0, Kind.PUBLISH)
        assertShown("This post is too large to edit in Tatrak")
        assertNotNull("the draft is gone", draft())
        assertWritten(source)
    }

    // Plan test 33: links open through the chat's link handling; an xmpp: post link opens the post screen (rich-plan Decision 8).
    @Test
    fun linksInAPostAreClickable() {
        val alice = service.a.jid.asBareJid()
        val other = "xmpp:$alice?;node=urn:xmpp:microblog:0;item=other-post"
        hold(
            ITEM to richEntry(
                ITEM, "Read [the docs](https://example.org/docs), https://example.com/bare and [the other post]($other)",
                "<p><span>Read </span><a href='https://example.org/docs'><span>the docs</span></a><span>, https://example.com/bare and </span>" +
                    "<a href='$other'><span>the other post</span></a></p>",
            ),
        )
        val viewer = openViewer(ITEM)

        assertTrue("the text is not shown", eventually { nodes(hasText("the docs", substring = true)).isNotEmpty() })
        assertEquals("the Markdown link", "https://example.org/docs", linkOver("the docs"))
        assertEquals("the bare URL", "https://example.com/bare", linkOver("https://example.com/bare"))
        val post = compose.onNode(hasText("the other post", substring = true), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        post.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val box = layouts.last().getBoundingBox(layouts.last().layoutInput.text.indexOf("the other post") + 2)
        post.performTouchInput { click(box.center) }
        settle()
        // Its text is not its target: the target is named first (code review 3b-1, 13).
        confirm("Open")
        val opened = shadowOf(viewer.get()).nextStartedActivity
        assertEquals("the screen the xmpp: link opened", PostActivity::class.java.name, opened?.component?.className)
        assertEquals("the post the xmpp: link opened", "other-post", opened.getStringExtra("tatrak_post_item_id"))
    }

    // Plan test 35, changed by code review 3b-1, 2: an old plain draft counts as written; converted, its escaped stars take it
    // past the limit and nothing is cut (rich-plan Decision 10).
    @Test
    fun anOldPlainDraftPastTheLimitOnceEscapedShowsNegativeBytesLeftAndCannotBePublished() {
        val body = "*".repeat(16_500)
        db.execSQL(
            "INSERT INTO tatrak_blog_draft (account_uuid, slot, item_id, atom_id, title, body, saved_at) VALUES (?, 'new', ?, ?, ?, ?, 1)",
            arrayOf<Any?>(service.a.uuid, "3f6c1a52-0000-4000-8000-000000000001", "tag:example.com,2026-12-20:old-draft", "Old draft", body),
        )
        restart()

        openComposer()

        assertTrue("the old draft is not open", eventually { nodes(hasSetTextAction() and hasText(body)).isNotEmpty() })
        assertShown("${32_768 - 9 - 16_500} bytes left")
        assertOffers(PUBLISH)
        assertEquals("the stored text", body, draft()?.get("body"))

        tap(MARKDOWN)

        // Escaped stars read back as the same stars: the conversion loses nothing and asks nothing.
        assertWritten("\\*".repeat(16_500))
        assertShown("-241 bytes left")
        assertFalse("Publish is enabled", offers(PUBLISH))
        pass(SAVE)
        assertEquals("the stored text after the conversion", "\\*".repeat(16_500), draft()?.get("body"))
        assertEquals("the stored markup after the conversion", "markdown", draft()?.get("markup"))
    }

    // Plan test 36: images come with 3b-2; until then an image line is a link labelled with its alt (rich-plan Decision 5).
    @Test
    fun anImageLineInAnotherClientsMarkdownShowsAsALinkLabelledWithItsAlt() {
        hold(
            ITEM to richEntry(
                ITEM, "Before the picture\n\n![A red square](https://example.org/red.png)\n\nAfter the picture",
                "<p><span>Before the picture</span></p><p><img src='https://example.org/red.png' alt='A red square'/></p><p><span>After the picture</span></p>",
                title = "A picture", format = null, textFirst = true,
            ),
        )

        openViewer(ITEM)

        assertTrue("the text is not shown", eventually { nodes(hasText("After the picture", substring = true)).isNotEmpty() })
        assertEquals("the image's link", "https://example.org/red.png", linkOver("A red square"))
        assertTrue("the Markdown of the image is shown", nodes(hasText("![", substring = true)).isEmpty())
    }

    // Plan test 37: the block menu sets the focused block's kind (rich-plan Decision 6).
    @Test
    fun theBlockMenuMakesAHeadingAListAQuoteAndACodeBlock() {
        openComposer()
        compose.onNode(field(TEXT)).performTextInput("Line")

        for ((kind, source) in listOf("Heading" to Regex("#{1,3} Line"), "Bullet list" to Regex("[-*+] Line"), "Quote" to Regex("> Line"), "Code block" to Regex("```\nLine\n```"))) {
            editor("Line").performSemanticsAction(SemanticsActions.RequestFocus)
            tap(BLOCK)
            tap(kind)
            tap(MARKDOWN)
            assertTrue("$kind gave the source: ${written()}", source.matches(written().orEmpty()))
            write("Line")
            tap(VISUAL)
        }
    }

    // Plan test 38: the drafts list shows what a reader sees, not the Markdown (rich-plan Decision 12).
    @Test
    fun theDraftsListShowsAFormattedDraftsVisibleText() {
        hold(ITEM to atomEntry(ITEM))
        val screen = openComposer(item = ITEM)
        // Today there is no Markdown mode, and the text is kept as written.
        if (offers(MARKDOWN)) tap(MARKDOWN)
        write("**Bold** draft text", title = "")
        pass(SAVE)
        close(screen)

        openBlogs("My blog")

        assertShown("Bold draft text")
        assertFalse("the Markdown is shown", shown("**Bold** draft text"))
    }

    // Plan test 38: the delete confirmation of another client's formatted post shows its visible text.
    @Test
    fun theDeleteConfirmationShowsAFormattedPostsVisibleText() {
        hold(
            ITEM to richEntry(
                ITEM, "**Bold** and _italic_", "<p><strong><span>Bold</span></strong><span> and </span><em><span>italic</span></em></p>",
                title = "Monocles post", format = null, textFirst = true,
            ),
        )
        openViewer(ITEM)
        tap(OPTIONS)
        tap("Delete")

        confirm("Delete")

        assertDialog("Bold and italic")
        assertTrue("the dialog shows the Markdown", nodes(hasText("**", substring = true) and hasAnyAncestor(isDialog())).isEmpty())
    }

    // Plan test 40: the editor's own undo and the SetText of the whole block keep the ranges (rich-plan Decision 6).
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ctrlZAndAnAccessibilitySetTextOfTheWholeBlockKeepTheRanges() {
        openComposer()
        compose.onNode(field(TEXT)).performTextInput("Hello world")
        editor("Hello world").performTextInputSelection(TextRange(0, 5))
        tap(BOLD)
        pass(1_000)
        type("Hello world", 11, " again")

        editor("Hello world again").performSemanticsAction(SemanticsActions.RequestFocus)
        editor("Hello world again").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }

        assertTrue("Ctrl+Z did not go back to the text before the last group", eventually { nodes(hasSetTextAction() and hasText("Hello world")).isNotEmpty() })
        assertEquals("the bold after Ctrl+Z", listOf(0..4), drawn("Hello world").ranges(BOLD_STYLE))
        editor("Hello world").performTextReplacement("Hello world")
        assertEquals("the bold after a SetText of the whole text", listOf(0..4), drawn("Hello world").ranges(BOLD_STYLE))
    }

    // Plan test 41: a Post over 500 visible code points shows its first 500 and opens the post screen (rich-plan Decision 8).
    @Test
    fun aLongPostShowsItsFirst500CodePointsInTheFeedAndOpensThePostScreen() {
        // "last1" ends at the 500th code point.
        val body = "word ".repeat(99) + "last1" + " TAILEND" + " more".repeat(20)
        hold(ITEM to richEntry(ITEM, body, "<p><span>$body</span></p>", title = "A long post"))
        openBlogs("My blog")

        assertShown("A long post")
        assertTrue("the first 500 code points are not shown", eventually { nodes(hasText("last1", substring = true)).isNotEmpty() })
        assertTrue("the feed shows the Post past its first 500 code points", nodes(hasText("TAILEND", substring = true)).isEmpty())
        compose.onNode(hasText("A long post") and hasClickAction()).performClick()
        settle()
        assertEquals("the screen the card opened", PostActivity::class.java.name, shadowOf(controller.get()).nextStartedActivity?.component?.className)
    }

    private fun formattedPostInTheFeed(name: String) {
        hold(ITEM to richEntry(ITEM, "**Bold** start of a short post", "<p><strong><span>Bold</span></strong><span> start of a short post</span></p>", title = "A formatted post"))
        openBlogs("My blog")
        assertShownStyled("Bold start of a short post", "Bold" to BOLD_STYLE)
        picture(name)
    }

    private fun articleCard(name: String) {
        hold(ITEM to richEntry(ITEM, LONG, "<p><span>$LONG</span></p>", title = "Long article", format = "article"))
        openBlogs("My blog")
        assertShown("Long article")
        assertTrue("the Article card shows more than its first 200 characters", nodes(hasText("TAILEND", substring = true)).isEmpty())
        picture(name)
    }

    private fun articleScreen(name: String) {
        hold(
            ITEM to richEntry(
                ITEM, "# A heading\n\nA paragraph with **bold** words.\n\n- one\n- two\n\n&amp;gt; not a quote\n\n> a quote",
                "<h1><span>A heading</span></h1><p><span>A paragraph with </span><strong><span>bold</span></strong><span> words.</span></p>" +
                    "<ul><li><span>one</span></li><li><span>two</span></li></ul><p><span>&gt; not a quote</span></p><blockquote><p><span>a quote</span></p></blockquote>",
                title = "An article", format = "article",
            ),
        )
        openViewer(ITEM)
        assertShown("A heading")
        assertShownStyled("A paragraph with bold words.", "bold" to BOLD_STYLE)
        // An entity reference is text, never a quote marker (rich-plan Decision 5).
        assertShown("> not a quote")
        picture(name)
    }

    private fun visualEditor(name: String) {
        openComposer()
        compose.onNode(field(TEXT)).performTextInput("Hello world")
        editor("Hello world").performTextInputSelection(TextRange(0, 5))
        for (action in listOf(BOLD, ITALIC, STRIKE, CODE, LINK)) assertOffers(action)
        picture(name)
    }

    private fun markdownMode(name: String) {
        openComposer()
        tap(MARKDOWN)
        write(SOURCE)
        assertWritten(SOURCE)
        picture(name)
    }

    // Review 3b-1, code 1: Backspace after a rule neither merges the text into the rule nor loses it.
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun backspaceAfterARuleKeepsTheTextBelowIt() {
        openComposer()
        tap(MARKDOWN)
        write("Above\n\n---\n\nBelow", title = "Rule")
        tap(VISUAL)
        editor("Below").performTextInputSelection(TextRange(0))

        editor("Below").performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()

        tap(MARKDOWN)
        assertTrue("the text below the rule is lost: ${written()}", written().orEmpty().contains("Below"))
        publish()
        assertSent(1, Kind.PUBLISH)
        assertTrue("the published text lost the paragraph", contents(publishedEntry())[1].content.contains("Below"))
    }

    // Review 3b-1, code 1: a rule takes no text, or keeps what is typed into it.
    @Test
    fun textTypedWhereTheRuleIsIsNotLost() {
        openComposer()
        tap(MARKDOWN)
        write("Above\n\n---\n\nBelow", title = "Rule")
        tap(VISUAL)
        val empty = SemanticsMatcher("an empty block") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "" } and !hasText(TITLE)
        // The rule is a separator, not a field: there is nowhere to type text it would drop.
        if (nodes(empty).isEmpty()) return
        compose.onAllNodes(empty).onFirst().performTextInput("Typed")
        compose.waitForIdle()

        tap(MARKDOWN)
        assertTrue("the text typed into the rule is lost: ${written()}", written().orEmpty().contains("Typed"))
    }

    // Review 3b-1, code 2: an old plain draft opens and publishes as it was written, in the plain format of 3a.
    @Test
    fun anOldPlainDraftWithIndentsAndBlankLinesStaysAsWritten() = assertPlainDraftKept("a\n    b\n\n\n\nc", title = "")

    @Test
    fun anOldPlainDraftOfManyParagraphsStaysAsWritten() =
        assertPlainDraftKept((1..201).joinToString("\n\n") { "p$it *x*" }, title = "Old draft")

    private fun assertPlainDraftKept(body: String, title: String) {
        plainDraft(body, title)

        openComposer()
        pass(SAVE)

        assertEquals("the text on screen", body, written())
        assertEquals("the stored text", body, draft()?.get("body"))
        assertEquals("the stored markup", "plain", draft()?.get("markup"))
        publish()
        assertSent(1, Kind.PUBLISH)
        val entry = publishedEntry()
        assertEquals("the contents", listOf("text"), contents(entry).map { it.getAttribute("type") })
        assertEquals("the published text", body, contents(entry).single().content)
        assertNull("the Tatrak extension", entry.findChild("blog", TATRAK_BLOG))
        assertTrue("no title", entry.findChild("title")?.content.orEmpty().isNotBlank())
    }

    /** An old plain draft of 3a in the store, read by a restarted service. */
    private fun plainDraft(body: String, title: String) {
        db.execSQL(
            "INSERT INTO tatrak_blog_draft (account_uuid, slot, item_id, atom_id, title, body, saved_at) VALUES (?, 'new', ?, ?, ?, ?, 1)",
            arrayOf<Any?>(service.a.uuid, "3f6c1a52-0000-4000-8000-000000000002", "tag:example.com,2026-12-20:old-plain", title, body),
        )
        restart()
    }

    // Review of the 3b-1 fixes, 1: a chip turned an old plain draft into Markdown that lost its indents and blank lines, and
    // saved it at once.
    @Test
    fun theMarkdownChipAsksBeforeItChangesAnOldPlainDraftsLayout() = assertConversionAsked("a\n    b\n\n\n\nc", MARKDOWN)

    @Test
    fun theVisualChipAsksBeforeItChangesAnOldPlainDraftsLayout() = assertConversionAsked("a\n    b\n\n\n\nc", VISUAL)

    @Test
    fun theMarkdownChipAsksBeforeItJoinsAnOldPlainDraftsParagraphs() =
        assertConversionAsked((1..201).joinToString("\n\n") { "p$it *x*" }, MARKDOWN)

    @Test
    fun theVisualChipAsksBeforeItJoinsAnOldPlainDraftsParagraphs() =
        assertConversionAsked((1..201).joinToString("\n\n") { "p$it *x*" }, VISUAL)

    private fun assertConversionAsked(body: String, chip: String) {
        plainDraft(body, "Old draft")
        openComposer()
        tap(chip)
        assertDialog(CONVERT_QUESTION)
        confirm(CANCEL)
        pass(SAVE)
        fun assertKept(stage: String) {
            assertEquals("the text on screen $stage", body, written())
            assertEquals("the stored text $stage", body, draft()?.get("body"))
            assertEquals("the stored markup $stage", "plain", draft()?.get("markup"))
        }
        assertKept("after Cancel")
        restart()
        openComposer()
        pass(SAVE)
        assertKept("after a restart")

        tap(chip)
        confirm(CONVERT)
        pass(SAVE)
        assertEquals("the stored markup after Convert", "markdown", draft()?.get("markup"))
        assertEquals("the stored text after Convert", BlogMarkdown.escape(body), draft()?.get("body"))
    }

    // Review of the 3b-1 fixes, 1: a chip emptied a whitespace-only plain draft, and leaving the composer discarded it.
    @Test
    fun aWhitespaceOnlyPlainDraftOutlivesAChipAndLeaving() {
        val body = "   \n  "
        plainDraft(body, "")
        val screen = openComposer()
        tap(MARKDOWN)
        back(screen)

        assertEquals("the stored text", body, draft()?.get("body"))
        assertEquals("the stored markup", "plain", draft()?.get("markup"))
    }

    // Review of the 3b-1 fixes, 4: Publish in the frame that cleared the text sent an empty post.
    @Test
    fun publishInTheFrameThatClearsTheTextSendsNothing() {
        openComposer()
        compose.onNode(field(TEXT)).performTextInput("Hello")
        compose.waitForIdle()
        val clear = editor("Hello").fetchSemanticsNode().config[SemanticsActions.SetText].action!!

        tapBeforeTheNextFrame(PUBLISH) { clear(AnnotatedString("")) }
        settle()

        assertSent(0, Kind.PUBLISH)
    }

    // Review of the 3b-1 fixes, 4: Publish as a new post in the frame that cleared the text sent an empty post.
    @Test
    fun publishAsNewInTheFrameThatClearsTheTextSendsNothing() {
        hold(ITEM to atomEntry(ITEM))
        openComposer(item = ITEM)
        write("New text")
        server.node!!.items.remove(ITEM)
        publish()
        assertShown(DELETED)
        val sent = server.sent(Kind.PUBLISH).size
        val clear = editor("New text").fetchSemanticsNode().config[SemanticsActions.SetText].action!!

        tapBeforeTheNextFrame("Publish as a new post") { clear(AnnotatedString("")) }
        settle()

        assertEquals("the posts sent", sent, server.sent(Kind.PUBLISH).size)
    }

    // Review of the 3b-1 fixes, EGM 7: a dense post just within the row is sent, and opens again for an edit.
    @Test
    fun aDensePostJustWithinTheRowIsPublishedAndOpensAgain() {
        server.node = BlogServer.Node()
        val source = denseFor(228_000)
        val screen = openComposer()
        tap(MARKDOWN)
        write(source, title = "Dense")

        publish()
        settle()

        assertSent(1, Kind.PUBLISH)
        val item = publishedItem().getAttribute("id")
        close(screen)
        composer(item = item)
        assertTrue(
            "the published post cannot be opened again",
            eventually { nodes(field(TEXT)).isNotEmpty() } && !shown("This post is too large to edit in Tatrak"),
        )
        assertEquals("the published Markdown", source, contents(publishedEntry())[1].content)
    }

    // Review of the 3b-1 fixes, test notes: a style set right before the pause, and Post chosen over 500 characters, come back
    // on screen after process death and a restart of the service, and stay stored (EGM 8 for the long side).
    @Test
    fun aStyleAndPostChosenOver500CharactersSurviveProcessDeathAndARestart() {
        val text = "Hello " + "x".repeat(600)
        val screen = openComposer()
        compose.onNode(field(TEXT)).performTextInput(text)
        tap(POST)
        assertChosen(POST)
        pass(SAVE)
        editor(text).performTextInputSelection(TextRange(0, 5))
        compose.waitForIdle()
        val bold = nodes(button(BOLD) and isEnabled()).first().config[SemanticsActions.OnClick].action!!

        bold()
        val saved = kill(screen)
        restart()
        launch(ComposeActivity::class.java, ComposeActivity.intent(app, service.a.uuid), saved)

        assertWritten(text)
        assertEquals("the bold on screen", listOf(0..4), drawn(text).ranges(BOLD_STYLE))
        assertChosen(POST)
        assertEquals("the stored text", "**Hello** " + "x".repeat(600), draft()?.get("body"))
        assertEquals("the stored format", "post", draft()?.get("format"))
        assertEquals("the stored markup", "markdown", draft()?.get("markup"))
    }

    // Review 3b-1, code 7: a post whose title cannot be derived is not published without one.
    @Test
    fun aPostWithNothingToDeriveATitleFromAsksForATitle() {
        openComposer()
        tap(MARKDOWN)
        write("---", title = "")

        assertFalse("an untitled post without visible text can be published", offers(PUBLISH))
        write("---", title = "Line")
        assertOffers(PUBLISH)
    }

    // Review 3b-1, code 8: the size is checked before the blog is created.
    @Test
    fun aPostTooLargeForTheRowCreatesNoBlog() {
        server.node = null
        openComposer()
        tap(MARKDOWN)
        write(List(5_400) { "_\"'\"_" }.joinToString(" "), title = "Dense")

        publish()

        assertShown("This post is too large to edit in Tatrak")
        assertSent(0, Kind.CREATE, Kind.CONFIGURE, Kind.PUBLISH)
    }

    // Review 3b-1, code 8: the size is checked before the limit question and its configuration write.
    @Test
    fun aPostTooLargeForTheRowAsksNothingAboutTheLimit() {
        server.node = BlogServer.Node(limit = "1", items = linkedMapOf("old" to atomEntry("old")))
        openComposer()
        tap(MARKDOWN)
        write(List(5_400) { "_\"'\"_" }.joinToString(" "), title = "Dense")

        publish()

        assertShown("This post is too large to edit in Tatrak")
        assertFalse("the limit question comes first", shown("The server keeps only one post; the next post deletes the previous one"))
        assertSent(0, Kind.CONFIGURE, Kind.PUBLISH)
    }

    // Review 3b-1, code 11: the last styled change is stored by the pause right after it, with no wait.
    @Test
    fun aStyleSetRightBeforeThePauseIsStored() {
        val screen = openComposer()
        compose.onNode(field(TEXT)).performTextInput("Hello world")
        pass(SAVE)
        editor("Hello world").performTextInputSelection(TextRange(0, 5))
        compose.waitForIdle()
        val bold = nodes(button(BOLD) and isEnabled()).first().config[SemanticsActions.OnClick].action!!

        // In Robolectric the test runs on the main thread: no frame comes between the tap and the pause.
        bold()
        kill(screen)
        restart()

        assertEquals("the stored text", "**Hello** world", draft()?.get("body"))
    }

    // Tester report, 2026-12-30: a published post with text such as List<String> opens as its Markdown source and is edited there.
    @Test
    fun aPublishedPostWithMarkdownOutsideTheSubsetIsEditedAsItsSource() {
        server.node = BlogServer.Node()
        val source = "**Use** `a` and List<String> here"
        val screen = openComposer()
        tap(MARKDOWN)
        write(source, title = "Types")
        publish()
        settle()
        val item = publishedItem().getAttribute("id")
        close(screen)

        openComposer(item = item)
        assertChosen(MARKDOWN)
        assertWritten(source)
        write("$source too")
        publish()
        settle()

        val edited = contents(publishedEntry(1))
        assertEquals("the item", item, publishedItem(1).getAttribute("id"))
        assertEquals("the Markdown", "$source too", edited.single { it.getAttribute("type") == "text" }.content)
        assertEquals("the XHTML", "Use a and List<String> here too", edited.single { it.getAttribute("type") == "xhtml" }.children.single().visibleText())
    }

    // Review of the tester fixes, 3: the visual editor splits a third list level, so it must not hold such a text even for one composition.
    @Test
    fun aPublishedPostWithAThirdListLevelOpensAsItsSourceAndKeepsItsText() = opensAsItsSourceAndKeepsItsText("- one\n  - two\n    - three")

    // The same for an item of two lines: the visual editor splits it into two items.
    @Test
    fun aPublishedPostWithATwoLineListItemOpensAsItsSourceAndKeepsItsText() = opensAsItsSourceAndKeepsItsText("1. Buy milk\n   before noon")

    // The same for a line break written as an entity: it is one line of the source, but the visual editor splits the item.
    @Test
    fun aPublishedPostWithAnEncodedLineBreakOpensAsItsSourceAndKeepsItsText() = opensAsItsSourceAndKeepsItsText("1. Buy milk&#10;before noon")

    // The visual editor has no place for the language of a code block.
    @Test
    fun aPublishedPostWithTheLanguageOfItsCodeOpensAsItsSourceAndKeepsItsText() = opensAsItsSourceAndKeepsItsText("Example\n\n```kotlin\nval n = 1\n```")

    private fun opensAsItsSourceAndKeepsItsText(source: String) {
        server.node = BlogServer.Node()
        val screen = openComposer()
        tap(MARKDOWN)
        write(source, title = "List")
        publish()
        settle()
        val item = publishedItem().getAttribute("id")
        close(screen)

        // One composition of the visual fields is enough to rewrite the text: their effects run in the same frame.
        val opened = openComposer(item = item)
        assertChosen(MARKDOWN)
        assertWritten(source)
        pass(SAVE)
        back(opened)
        assertNoDraft(item)

        openComposer(item = item)
        compose.onNode(field(TITLE)).performTextReplacement("Renamed")
        publish()
        settle()

        assertEquals("the item", item, publishedItem(1).getAttribute("id"))
        assertEquals("the title", "Renamed", publishedEntry(1).findChild("title")?.content)
        assertEquals("the Markdown", source, contents(publishedEntry(1)).single { it.getAttribute("type") == "text" }.content)
    }

    // Review 3b-1, EGM 7: a dense post that is published can be opened again for an edit.
    @Test
    fun aDensePostThatIsPublishedCanBeEditedAgain() {
        server.node = BlogServer.Node()
        val source = denseFor(240_000)
        val screen = openComposer()
        tap(MARKDOWN)
        write(source, title = "Dense")

        publish()
        settle()

        if (server.sent(Kind.PUBLISH).isEmpty()) {
            assertShown("This post is too large to edit in Tatrak")
            assertNotNull("the draft is gone", draft())
            return
        }
        val item = publishedItem().getAttribute("id")
        close(screen)
        composer(item = item)
        assertTrue(
            "the published post cannot be opened again",
            eventually { nodes(field(TEXT)).isNotEmpty() } && !shown("This post is too large to edit in Tatrak"),
        )
    }

    // Review 3b-1, EGM 7: the server's refusal of a payload too big says so.
    @Test
    fun aServerRefusalOfThePayloadSizeSaysThePostIsTooLarge() {
        server.node = BlogServer.Node()
        server.refuse(
            Kind.PUBLISH,
            "<iq xmlns='jabber:client' type='error' id='reply' from='${service.a.jid.asBareJid()}'><error type='modify'>" +
                "<not-acceptable xmlns='urn:ietf:params:xml:ns:xmpp-stanzas'/><payload-too-big xmlns='http://jabber.org/protocol/pubsub#errors'/></error></iq>",
        )
        openComposer()
        write("Hello")

        publish()

        assertShown("This post is too large to edit in Tatrak")
        assertNotNull("the draft is gone", draft())
    }

    // Review 3b-1, EGM 9: a stored Markdown draft that the visual editor cannot hold opens as its source.
    @Test
    fun aMarkdownDraftWithATableReopensAsItsSource() {
        val source = "| a | b |\n|---|---|\n| 1 | 2 |\n\nAfter the table"
        db.execSQL(
            "INSERT INTO tatrak_blog_draft (account_uuid, slot, item_id, atom_id, title, body, saved_at, markup) VALUES (?, 'new', ?, ?, ?, ?, 1, 'markdown')",
            arrayOf<Any?>(service.a.uuid, "3f6c1a52-0000-4000-8000-000000000003", "tag:example.com,2026-12-20:table", "Table", source),
        )
        restart()

        openComposer()
        pass(SAVE)

        assertWritten(source)
        assertEquals("the stored text", source, draft()?.get("body"))
    }

    /** A Markdown text whose new entry is about [bytes] long: past what an edit can reopen, within what a new post may take. */
    private fun denseFor(bytes: Int): String {
        fun size(n: Int) = BlogPublisher.xml(
            BlogPublisher.entry(service.a, "tag:x", "Dense", List(n) { "_\"'\"_" }.joinToString(" "), "auto"),
        ).toByteArray().size
        var low = 1
        var high = 5_400
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (size(mid) <= bytes) low = mid else high = mid - 1
        }
        return List(low) { "_\"'\"_" }.joinToString(" ")
    }

    // Review of the 3b-1 fixes, round 3, 1: a character typed beside a link took the link off when a style had to come off,
    // and a pause right after it stored the post without the link.
    @Test
    fun aCharacterTypedBesideALinkKeepsTheLinkInTheDraftAndThePost() {
        server.node = BlogServer.Node()
        val screen = openComposer()
        tap(MARKDOWN)
        write("[x](https://example.org)*(ab*", title = "Link")
        tap(VISUAL)
        editor("x(ab").performTextInputSelection(TextRange(1))
        compose.waitForIdle()
        val type = editor("x(ab").fetchSemanticsNode().config[SemanticsActions.InsertTextAtCursor].action!!

        // In Robolectric the test runs on the main thread: no frame comes between the key and the pause.
        type(AnnotatedString("z"))
        kill(screen)
        restart()

        val body = draft()?.get("body").orEmpty()
        assertEquals("the text stored in $body", "xz(ab", BlogMarkdown.visibleText(body))
        assertTrue("the link stored in $body", "](https://example.org)" in body)
        openComposer()
        tap(MARKDOWN)
        assertTrue("the link reopened in ${written()}", "](https://example.org)" in written().orEmpty())
        publish()
        assertSent(1, Kind.PUBLISH)
        val sent = BlogPublisher.xml(publishedEntry())
        assertTrue("the link published in $sent", Regex("href=[\"']https://example.org[\"']").containsMatchIn(sent))
    }

    /** 199 paragraphs and a rule in the visual editor, which adds an empty paragraph after the rule: the 201st block. */
    private fun openAtTheBlockLimit() = openComposer().also {
        tap(MARKDOWN)
        write(AT_THE_BLOCK_LIMIT, title = "Rule")
        tap(VISUAL)
        ShadowToast.reset()
    }

    /** Puts [text] in the empty block, as a paste does, before the next frame. */
    private fun pasteInTheEmptyBlock(text: String) {
        val empty = SemanticsMatcher("an empty block") { it.config.getOrNull(SemanticsProperties.EditableText)?.text?.isEmpty() == true }
        nodes(empty and hasSetTextAction()).single().config[SemanticsActions.SetText].action!!(AnnotatedString(text))
    }

    /** Text in the 201st block was refused with the notice: [text] is the document before it, and nothing shows it. */
    private fun assertRefusedPastTheBlockLimit(text: String?) {
        assertEquals("the text", BlogMarkdown.parse(AT_THE_BLOCK_LIMIT), BlogMarkdown.parse(text.orEmpty()))
        assertEquals("the notice", TOO_MANY_BLOCKS, ShadowToast.getTextOfLatestToast())
        assertTrue("the refused text is shown", nodes(hasText("Keep me", substring = true)).isEmpty())
    }

    // Review of the 3b-1 fixes, round 3, 2: text in the 201st block was refused, and the editor dropped it without a word.
    // Re-review 3: a block past the 200th is folded into the one before, so it is refused with a notice, not folded.
    @Test
    fun textInTheBlockPastTheLimitIsRefusedWithANoticeBeforeTheModeSwitch() {
        openAtTheBlockLimit()
        pasteInTheEmptyBlock("Keep me")
        compose.waitForIdle()

        tap(MARKDOWN)

        assertRefusedPastTheBlockLimit(written())
    }

    // Review of the 3b-1 fixes, round 3, 2; re-review 3.
    @Test
    fun textInTheBlockPastTheLimitIsRefusedWithANoticeByAPauseRightAfterIt() {
        val screen = openAtTheBlockLimit()
        pasteInTheEmptyBlock("Keep me")
        kill(screen)
        restart()

        assertRefusedPastTheBlockLimit(draft()?.get("body"))
    }

    // Review of the 3b-1 fixes, round 3, 2; re-review 3.
    @Test
    fun textInTheBlockPastTheLimitIsRefusedWithANoticeByBackRightAfterIt() {
        val screen = openAtTheBlockLimit()
        pasteInTheEmptyBlock("Keep me")
        screen.get().onBackPressedDispatcher.onBackPressed()
        settle()

        assertFalse("the composer closed over a text it refused", screen.get().isFinishing)
        pass(SAVE)
        assertRefusedPastTheBlockLimit(draft()?.get("body"))
    }

    // Re-review 3 of the 3b-1 fixes: a block added before a code sample at the 200th block folded the sample into a
    // paragraph, and its indentation and blank line were lost while the screen still showed them.
    @Test
    fun aBlockAddedBeforeCodeAtTheBlockLimitIsRefusedAndTheCodeStaysAsWritten() {
        val code = "if ready:\n\n    publish()"
        val source = (1..199).joinToString("\n\n") { if (it % 2 == 0) "- item$it" else "p$it" } + "\n\n```\n$code\n```"
        val screen = openComposer()
        tap(MARKDOWN)
        write(source, title = "Code")
        tap(VISUAL)
        ShadowToast.reset()

        editor("p1").fetchSemanticsNode().config[SemanticsActions.SetText].action!!(AnnotatedString("p1\n\nintro"))
        compose.waitForIdle()
        pass(SAVE)

        val stored = draft()?.get("body").orEmpty()
        assertTrue("the code stored in ${stored.takeLast(60)}", stored.endsWith("```\n$code\n```"))
        assertEquals("the blocks stored", BlogMarkdown.parse(source), BlogMarkdown.parse(stored))
        assertTrue("a block shown that is not stored", nodes(hasSetTextAction() and hasText("intro")).isEmpty())
        assertEquals("the notice", TOO_MANY_BLOCKS, ShadowToast.getTextOfLatestToast())
        kill(screen)
        restart()
        openComposer()
        assertEquals("the code reopened", 1, nodes(hasSetTextAction() and hasText(code)).size)
        publish()
        assertSent(1, Kind.PUBLISH)
        val sent = BlogPublisher.xml(publishedEntry())
        assertTrue("the code published in ${sent.takeLast(120)}", "if ready:\n\n    publish()" in sent)
    }

    // Re-review 3 of the 3b-1 fixes: a paste whose paragraphs split into blocks past the 200th is refused whole.
    @Test
    fun aPasteThatSplitsPastTheBlockLimitIsRefusedWithANotice() {
        val source = (1..150).joinToString("\n\n") { "p$it" } + "\n\n```\nif ready:\n\n    publish()\n```"
        openComposer()
        tap(MARKDOWN)
        write(source, title = "Code")
        tap(VISUAL)
        ShadowToast.reset()

        editor("p1").fetchSemanticsNode().config[SemanticsActions.SetText].action!!(AnnotatedString((listOf("p1") + (1..60).map { "x$it" }).joinToString("\n\n")))
        compose.waitForIdle()
        pass(SAVE)

        assertEquals("the blocks stored", BlogMarkdown.parse(source), BlogMarkdown.parse(draft()?.get("body").orEmpty()))
        assertTrue("pasted text shown that is not stored", nodes(SemanticsMatcher("pasted text") { Regex("x\\d").containsMatchIn(it.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()) }).isEmpty())
        assertEquals("the notice", TOO_MANY_BLOCKS, ShadowToast.getTextOfLatestToast())
    }

    // Closure re-review of the 3b-1 fixes, 1: a refused change left the caret at the end of the text, not where it was.
    @Test
    fun aRefusedPasteLeavesTheCaretWhereItWas() {
        val source = "Hello world\n\n" + (1..199).joinToString("\n\n") { "p$it" }
        openComposer()
        tap(MARKDOWN)
        write(source, title = "Caret")
        tap(VISUAL)
        ShadowToast.reset()
        editor("Hello world").performTextInputSelection(TextRange(5))
        compose.waitForIdle()

        editor("Hello world").performTextInput("one\n\ntwo")
        compose.waitForIdle()

        assertEquals("the notice", TOO_MANY_BLOCKS, ShadowToast.getTextOfLatestToast())
        assertEquals("the caret", TextRange(5), editor("Hello world").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }

    // Closure re-review of the 3b-1 fixes, 2: after a heading's first line the rest is one paragraph, not a block a line.
    @Test
    fun aPasteOfLinesInAHeadingThatFitsTheBlockLimitIsTaken() {
        openComposer()
        tap(MARKDOWN)
        write("# Heading\n\n" + (1..198).joinToString("\n\n") { "p$it" }, title = "Lines")
        tap(VISUAL)
        ShadowToast.reset()

        editor("Heading").fetchSemanticsNode().config[SemanticsActions.SetText].action!!(AnnotatedString("Heading\none\ntwo"))
        compose.waitForIdle()
        pass(SAVE)

        assertEquals("a notice", null, ShadowToast.getTextOfLatestToast())
        val stored = BlogMarkdown.parse(draft()?.get("body").orEmpty()).blocks
        assertEquals("the blocks stored", 200, stored.size)
        assertEquals("the first blocks", listOf("Heading", "one\ntwo"), stored.take(2).map { it.text })
    }

    // Re-review 3 of the 3b-1 fixes: a stored paragraph with a blank line, which the editor splits, at the block limit.
    @Test
    fun aStoredParagraphThatWouldSplitPastTheBlockLimitStaysAsStored() {
        val source = BlogMarkdown.serialize(BlogMarkdown.Doc(((1..199).map { "p$it" } + "last\n\nline").map {
            BlogMarkdown.Block(BlogMarkdown.Kind.PARAGRAPH, listOf(BlogMarkdown.Run(it)))
        }))
        openComposer()
        tap(MARKDOWN)
        write(source, title = "Code")
        tap(VISUAL)
        pass(SAVE)

        assertEquals("the stored text", source, draft()?.get("body"))
        assertEquals("the paragraph shown", 1, nodes(hasSetTextAction() and hasText("last\n\nline")).size)
        tap(MARKDOWN)
        assertWritten(source)
    }

    // Plan Decision 5: a stored text past the 200th block opens as its source, where nothing is folded.
    @Test
    fun aStoredTextPastTheBlockLimitOpensAsItsSourceWithItsCodeAsWritten() {
        val source = (1..200).joinToString("\n\n") { "p$it" } + "\n\n```\nif ready:\n\n    publish()\n```"
        val screen = openComposer()
        tap(MARKDOWN)
        write(source, title = "Code")
        kill(screen)
        restart()

        openComposer()

        assertWritten(source)
    }

    // Review of the 3b-1 fixes, round 3, 2: a paste over the limit went away without a word.
    @Test
    fun aPasteOverTheLimitIsRefusedWithANotice() {
        openComposer()
        write("€".repeat(10_922), title = "ab")
        write("€".repeat(10_923))

        assertWritten("€".repeat(10_922))
        assertEquals("the notice", OVER_LIMIT, ShadowToast.getTextOfLatestToast())
    }

    // Review of the 3b-1 fixes, round 3, 2: Back right after a paste over the limit closed the composer without a word.
    @Test
    fun backRightAfterAPasteOverTheLimitStaysWithANotice() {
        val screen = openComposer()
        write("€".repeat(10_922), title = "ab")
        pass(SAVE)
        val paste = editor("€".repeat(10_922)).fetchSemanticsNode().config[SemanticsActions.SetText].action!!

        paste(AnnotatedString("€".repeat(10_922) + "more"))
        screen.get().onBackPressedDispatcher.onBackPressed()
        settle()

        assertFalse("the composer closed over a text it refused", screen.get().isFinishing)
        assertEquals("the notice", OVER_LIMIT, ShadowToast.getTextOfLatestToast())
        assertEquals("the stored text", "€".repeat(10_922), draft()?.get("body"))
    }

    // 3b-1 fixes, round 4: with no title, a huge paste in Markdown was parsed whole for the derived title before the size
    // check refused it (the visual editor's path is BlogDraftsTest.aTextOverTheLimitIsNotTaken).
    @Test
    fun aHugePasteIsRefusedBeforeItIsParsed() {
        val huge = "x".repeat(3_000_000)
        val parsed = java.util.concurrent.atomic.AtomicBoolean()
        BlogMarkdown.parsing = { if (it.length > BlogFeedCache.POST_BYTES) parsed.set(true) }
        try {
            openComposer()
            tap(MARKDOWN)
            for (label in listOf(TEXT, TITLE)) {
                ShadowToast.reset()
                compose.onNode(field(label)).performTextReplacement(huge)
                compose.waitForIdle()

                assertWritten("", label)
                assertEquals("the notice for the $label field", OVER_LIMIT, ShadowToast.getTextOfLatestToast())
            }
        } finally {
            BlogMarkdown.parsing = {}
        }
        assertFalse("the paste was parsed before it was refused", parsed.get())
    }

    // Review of the 3b-1 fixes, round 3, 3: "0 bytes left" was published, and the viewer and the feed dropped it.
    @Test
    fun aPostOfExactlyTheLimitOpensInTheViewerAndTheFeed() {
        server.node = BlogServer.Node()
        openComposer()
        write("x".repeat(32_767), title = "Z")
        assertShown("0 bytes left")
        publish()
        assertSent(1, Kind.PUBLISH)

        assertReadBack(publishedItem().getAttribute("id"), "Z", "x".repeat(100))
    }

    // Review of the 3b-1 fixes, round 3, 3: the XHTML holds a bare link twice, so the viewer and the feed dropped the post.
    @Test
    fun aPostOfBareLinksOpensInTheViewerAndTheFeed() {
        server.node = BlogServer.Node()
        openComposer()
        tap(MARKDOWN)
        write((1..300).joinToString(" ") { "https://example.org/" + "a".repeat(77) + "%03d".format(it) }, title = "T")
        publish()
        assertSent(1, Kind.PUBLISH)

        assertReadBack(publishedItem().getAttribute("id"), "T", "a".repeat(77) + "300")
    }

    /** The post [id] as the server holds it opens in the viewer and shows in My blog. */
    private fun assertReadBack(id: String, title: String, text: String) {
        val viewer = openViewer(id)
        assertTrue("the viewer does not show the post", eventually { nodes(hasText(text, substring = true)).isNotEmpty() })
        close(viewer)
        openBlogs("My blog")
        assertTrue("My blog does not show the post", eventually { shown(title) })
    }

    /** About 20 KB in under 8,000 UTF-16 units: large in bytes, not in characters. */
    private fun large(name: String) = (1..150).joinToString("\n\n") { "€".repeat(40) + " $name $it" }

    private fun paragraphs(markdown: String) = markdown.split("\n\n").joinToString("") { "<p><span>$it</span></p>" }

    /** Where [work] parsed [text] anew on the main thread; it has to parse it somewhere. */
    private fun mainParses(text: String, work: () -> Unit): List<String> {
        val all = java.util.Collections.synchronizedList(mutableListOf<String?>())
        BlogMarkdown.parsing = { source ->
            if (source == text) all += if (!android.os.Looper.getMainLooper().isCurrentThread) null else {
                Throwable().stackTrace.firstOrNull { "cyberhayq" in it.className && "BlogMarkdown" !in it.className }.toString()
            }
        }
        try {
            work()
        } finally {
            BlogMarkdown.parsing = {}
        }
        assertTrue("not parsed", all.isNotEmpty())
        return all.filterNotNull()
    }

    // Review of the 3b-1 fixes, round 3, 4: opening a large post for an edit checked its Markdown on the main thread.
    @Test
    fun aLargePostOpensForAnEditWithoutParsingOnTheMainThread() {
        val markdown = large("open")
        hold(ITEM to richEntry(ITEM, markdown, paragraphs(markdown), title = "Large"))

        assertEquals(emptyList<String>(), mainParses(markdown) { openComposer(item = ITEM) })
        assertTrue("the post is not in the editor", eventually { nodes(hasText("open 150", substring = true)).isNotEmpty() })
    }

    // Review of the 3b-1 fixes, round 3, 4: taking the newer version of a large post checked its Markdown on the main thread.
    @Test
    fun theNewerVersionOfALargePostIsTakenWithoutParsingOnTheMainThread() {
        hold(ITEM to atomEntry(ITEM))
        close(openComposer(item = ITEM).also { write("My version") })
        assertEquals("My version", draft(ITEM)?.get("body"))
        val markdown = large("newer")
        hold(ITEM to richEntry(ITEM, markdown, paragraphs(markdown), title = "Large", updated = "2026-12-21T10:00:00Z"))

        assertEquals(emptyList<String>(), mainParses(markdown) {
            composer(item = ITEM)
            assertShown(CHANGED)
            tap(NEWER)
            assertWritten("My version")
        })
        assertOffers(PUBLISH)
    }

    private fun assertVisualStyles() {
        val shown = drawn("Hello brave old code world")
        assertEquals("the bold", listOf(0..4), shown.ranges(BOLD_STYLE))
        assertEquals("the italic", listOf(6..10), shown.ranges(ITALIC_STYLE))
        assertEquals("the strikethrough", listOf(12..14), shown.ranges { it.textDecoration?.contains(TextDecoration.LineThrough) == true })
    }

    private fun hold(vararg entries: Pair<String, String>) {
        val node = server.node ?: BlogServer.Node().also { server.node = it }
        node.items.putAll(entries)
    }

    /** As `BlogEditTest`: the existing note, no editor and nothing published. */
    private fun assertNotEditable(entry: String) {
        hold(ITEM to entry)
        composer(item = ITEM)
        assertShown("This post has formatting Tatrak cannot edit yet")
        assertTrue("the entry can be edited", nodes(field(TEXT)).isEmpty())
        assertFalse(offers(PUBLISH))
        assertSent(0, Kind.PUBLISH)
    }

    private fun contents(entry: Element) = entry.children.filter { it.name == "content" }

    /** The composer's field that holds exactly [text]. */
    private fun editor(text: String) = compose.onNode(hasSetTextAction() and hasText(text))

    /** Types [input] at [at] in the field that holds [text]. */
    private fun type(text: String, at: Int, input: String) {
        editor(text).performTextInputSelection(TextRange(at))
        editor(text).performTextInput(input)
        compose.waitForIdle()
    }

    /** What the field holding [text] draws, with its styles. */
    private fun drawn(text: String): AnnotatedString {
        val layouts = mutableListOf<TextLayoutResult>()
        editor(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.last().layoutInput.text
    }

    /** The shown text that is exactly [text], with its styles; null when none. */
    private fun styledText(text: String): AnnotatedString? =
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.firstOrNull { it.text == text }

    private fun assertShownStyled(text: String, vararg parts: Pair<String, (SpanStyle) -> Boolean>) {
        assertTrue("not shown as one text: $text", eventually { styledText(text) != null })
        val shown = styledText(text)!!
        for ((part, style) in parts) {
            val at = text.indexOf(part)
            assertTrue(
                "\"$part\" is not styled in \"$text\": ${shown.spanStyles}",
                shown.ranges(style).any { it.first <= at && it.last >= at + part.length - 1 },
            )
        }
    }

    /** The target of the link whose text is exactly [label] in any shown text; null when there is none. */
    private fun linkOver(label: String): String? =
        compose.onAllNodes(hasText(label, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            .firstNotNullOfOrNull { text ->
                text.getLinkAnnotations(0, text.length).firstOrNull { text.substring(it.start, it.end) == label }
                    ?.let { (it.item as? LinkAnnotation.Url)?.url ?: (it.item as? LinkAnnotation.Clickable)?.tag }
            }

    /** The shown text that holds [part], with its styles; null when none. */
    private fun textWith(part: String): AnnotatedString? = texts().firstOrNull { part in it.text }

    private fun texts(): List<AnnotatedString> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }

    private fun assertChosen(label: String) =
        assertTrue("$label is not chosen", eventually { nodes(button(label) and isSelected()).isNotEmpty() })

    private fun top(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().first().boundsInRoot.top

    private fun id(n: Int) = "p%02d".format(n)

    /** A Tatrak-shaped entry, XHTML first; [markdown] and [xhtml] are XML already. */
    private fun richEntry(
        id: String,
        markdown: String,
        xhtml: String,
        title: String? = "Title of $id",
        format: String? = "post",
        textFirst: Boolean = false,
        more: String = "",
        updated: String = "2026-12-20T10:00:00Z",
    ): String {
        val html = "<content type='xhtml'><div xmlns='$XHTML'>$xhtml</div></content>"
        val text = "<content type='text'>$markdown</content>"
        return atomEntry(
            id, title = title, content = if (textFirst) text + html else html + text, updated = updated,
            more = more + format?.let { "<blog xmlns='$TATRAK_BLOG' format='$it'/>" }.orEmpty(),
        )
    }

    private companion object {
        const val ITEM = "0f8d2c1e-post"
        const val SAVE = 1_100L
        const val MARKDOWN = "Markdown"
        const val VISUAL = "Visual"
        const val BOLD = "Bold"
        const val ITALIC = "Italic"
        const val STRIKE = "Strikethrough"
        const val CODE = "Code"
        const val LINK = "Link"
        const val URL = "URL"
        const val OK = "OK"
        const val CANCEL = "Cancel"
        const val CONVERT = "Convert"
        const val CONVERT_QUESTION = "Change the draft's layout?"
        const val OVER_LIMIT = "The text would be over the size limit"
        const val TOO_MANY_BLOCKS = "A post can have at most 200 blocks"
        val AT_THE_BLOCK_LIMIT = (1..199).joinToString("\n\n") { "p$it" } + "\n\n---"
        const val UNDO = "Undo"
        const val POST = "Post"
        const val ARTICLE = "Article"
        const val BLOCK = "Block"
        const val TIMEOUT = 16_000L

        const val SOURCE = "# A heading\n\n**Hello** _brave_ ~~old~~ `code` world"

        /** A first line whose 80th code point falls inside a word, so the cut is the same with or without the "…" counted. */
        const val PLAIN = "Notes from the generated test run about rich posts and their derived titles extraordinarily long words follow\n" +
            "1. not a list, 2*3*4 and snake_case_name"
        const val DERIVED = "Notes from the generated test run about rich posts and their derived titles…"

        /** Over 500 visible code points: an Article by the length rule. */
        val LONG = "word ".repeat(120) + "TAILEND"

        val BOLD_STYLE: (SpanStyle) -> Boolean = { (it.fontWeight?.weight ?: 0) >= FontWeight.SemiBold.weight }
        val ITALIC_STYLE: (SpanStyle) -> Boolean = { it.fontStyle == FontStyle.Italic }

        /** The ranges of the text styled by [style], neighbours merged, as inclusive index ranges. */
        fun AnnotatedString.ranges(style: (SpanStyle) -> Boolean): List<IntRange> =
            spanStyles.filter { style(it.item) && it.end > it.start }.map { it.start until it.end }.sortedBy { it.first }
                .fold(mutableListOf<IntRange>()) { merged, r ->
                    val last = merged.lastOrNull()
                    if (last != null && r.first <= last.last + 1) merged[merged.lastIndex] = last.first..maxOf(last.last, r.last) else merged += r
                    merged
                }
    }
}
