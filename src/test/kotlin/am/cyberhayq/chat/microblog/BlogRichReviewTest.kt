package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogMarkdown.Block
import am.cyberhayq.chat.microblog.BlogMarkdown.Doc
import am.cyberhayq.chat.microblog.BlogMarkdown.Kind
import am.cyberhayq.chat.microblog.BlogMarkdown.Run
import am.cyberhayq.chat.microblog.BlogMarkdown.Style
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The review findings on the Markdown and the entries of slice 3b-1 (code review 3b-1, EGM round 1 on `rich-plan.md`). */
// Robolectric: reading an entry back goes through android.util.Xml.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BlogRichReviewTest {

    // Code finding 3: the marker alone made an entry editable and exempted its XHTML.
    @Test
    fun aTatrakEntryIsEditableOnlyWhenItsXhtmlIsTheOneItsMarkdownGives() {
        val markdown = "**Hello** world"
        assertTrue("Tatrak's own entry", BlogPublisher.editable(BlogPublisher.parse(entry(markdown))))
        val cases = mapOf(
            "a paragraph only in the XHTML" to entry(markdown, xhtml = xhtmlOf(markdown).replace("</div>", "<p><span>hidden</span></p></div>")),
            "an unknown format" to entry(markdown, marker = "<blog xmlns='$TATRAK_BLOG' format='weird'/>"),
            "an unknown marker attribute" to entry(markdown, marker = "<blog xmlns='$TATRAK_BLOG' format='post' mood='happy'/>"),
            "two markers" to entry(markdown, marker = "<blog xmlns='$TATRAK_BLOG' format='post'/><blog xmlns='$TATRAK_BLOG' format='post'/>"),
            "a language on the text" to entry(markdown, textAttributes = " xml:lang='hy'"),
        )
        for ((case, xml) in cases) assertFalse("$case is editable", BlogPublisher.editable(BlogPublisher.parse(xml)))
    }

    // Tester report, 2026-12-30: the text of such a post is all in its Markdown, so an edit loses nothing.
    @Test
    fun aTatrakEntryIsEditableWithMarkdownOutsideTheSubset() {
        val cases = mapOf(
            "a type parameter" to "Use List<String> here",
            "raw HTML" to "Some <b>raw</b> html",
            "a table" to "| a | b |\n|---|---|\n| 1 | 2 |",
            "an image" to "![alt](https://example.org/a.png)",
            "a third list level" to "- one\n  - two\n    - three",
            "a reference" to "[a]: https://example.org",
            "a list in a quote" to "> - one",
            "the language of a code block" to "```kotlin\nval n = 1\n```",
            "an encoded line break" to "- one&#10;two",
            "an encoded empty line" to "one&#x0A;&#010;two",
            "an encoded carriage return" to "> one&#13;two",
            "over 200 blocks" to (1..210).joinToString("\n\n") { "p$it" },
        )
        for ((case, markdown) in cases) {
            assertFalse("$case is inside the subset", BlogMarkdown.unsupported(markdown).isEmpty())
            val text = markdown.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            assertTrue("$case is not editable", BlogPublisher.editable(BlogPublisher.parse(entry(text, xhtml = xhtmlOf(markdown)))))
            assertFalse("$case with another XHTML is editable", BlogPublisher.editable(BlogPublisher.parse(entry(text, xhtml = xhtmlOf("other")))))
        }
    }

    // Review of the release merge: the example is text here, no break is decoded.
    @Test
    fun aWrittenLineBreakEntityIsInsideTheSubset() {
        for (markdown in listOf("write \\&#10; here", "write `&#10;` here", "```\n&#10;\n```"))
            assertEquals(markdown, emptyList<String>(), BlogMarkdown.unsupported(markdown))
    }

    // Code finding 5: a lost Post-to-Article edit counted as done.
    @Test
    fun theStoredCopyIsTheEditSentOnlyWithItsFormatAndBothContents() {
        val sent = BlogPublisher.parse(entry("Text", format = "article"))
        assertTrue("the same entry", BlogPublisher.same(BlogPublisher.parse(entry("Text", format = "article")), sent))
        assertTrue("an addition of the server", BlogPublisher.same(BlogPublisher.parse(entry("Text", format = "article").replace("</entry>", "<link rel='replies' href='x'/></entry>")), sent))
        assertFalse("another format", BlogPublisher.same(BlogPublisher.parse(entry("Text", format = "post")), sent))
        assertFalse("another XHTML", BlogPublisher.same(BlogPublisher.parse(entry("Text", format = "article", xhtml = xhtmlOf("**Text**"))), sent))
    }

    // Code finding 6: an unmatched '[' rescanned the rest of the text.
    @Test
    fun manyUnmatchedBracketsParseInLinearTime() = fast {
        assertEquals(100_000, BlogMarkdown.visibleText("[".repeat(100_000)).length)
    }

    // Code finding 6: the canonical form copied the run for every character.
    @Test
    fun aLongRunSerializesInLinearTime() = fast {
        val doc = Doc(listOf(Block(Kind.PARAGRAPH, listOf(Run("ab".repeat(16_000), setOf(Style.BOLD))))))
        repeat(40) { BlogMarkdown.serialize(doc) }
    }

    // Code finding 6: the table rule's neighbouring spaces backtracked.
    @Test
    fun aTableRuleWithLongSpacesParsesInLinearTime() = fast {
        BlogMarkdown.unsupported("a | b\n-|-" + " ".repeat(30_000) + "x")
    }

    // Code finding 7: the word boundary of a derived title comes from BreakIterator.
    @Test
    fun aDerivedTitleIsCutAtAWordBoundaryWithoutSpaces() {
        val line = "words—".repeat(30)
        val title = BlogMarkdown.derive(line)
        assertTrue("cut inside a word: $title", title.removeSuffix("…").endsWith("words") || title.removeSuffix("…").endsWith("—"))
        assertTrue("longer than 80 code points: $title", title.removeSuffix("…").length <= 80)
    }

    // Code finding 9: italic inside a word did not parse back.
    @Test
    fun italicInsideAWordRoundTrips() {
        val doc = Doc(listOf(Block(Kind.PARAGRAPH, listOf(Run("a"), Run("b", setOf(Style.ITALIC)), Run("c")))))
        assertEquals(doc, BlogMarkdown.parse(BlogMarkdown.serialize(doc)))
    }

    // Code finding 9: literal HTML syntax was written raw and made Tatrak's own post read-only.
    @Test
    fun literalHtmlSyntaxRoundTripsAndIsSupported() {
        val doc = Doc(listOf(Block(Kind.PARAGRAPH, listOf(Run("Hello <welcome> and </b>")))))
        val source = BlogMarkdown.serialize(doc)
        assertEquals(emptyList<String>(), BlogMarkdown.unsupported(source))
        assertEquals(doc, BlogMarkdown.parse(source))
    }

    // EGM 8: a recognised format equal to the suggestion was reset to auto.
    @Test
    fun aRecognisedFormatIsKeptAsTheAuthorsChoice() {
        val draft = BlogDrafts.Draft("account", "item:x", "x", "atom", "", "", savedAt = 1)
        assertEquals(BlogMarkdown.Format.POST.value, BlogPublisher.held(draft, BlogPublisher.parse(entry("Short", format = "post"))).format)
    }

    // Review of the 3b-1 fixes, 2: a literal "!" right before a link turned the link into an image and lost the "!".
    @Test
    fun anExclamationMarkBeforeALinkRoundTrips() {
        for (styles in listOf(emptySet(), setOf(Style.BOLD))) {
            val doc = Doc(listOf(Block(Kind.PARAGRAPH, listOf(Run("Wow!", styles), Run("site", url = "https://example.org")))))
            val source = BlogMarkdown.serialize(doc)
            assertEquals("read back from $source", doc, BlogMarkdown.parse(source))
            assertEquals("outside the subset in $source", emptyList<String>(), BlogMarkdown.unsupported(source))
        }
    }

    // Review of the 3b-1 fixes, 1 and 2: a line break at either end of a block was written as a hard break, which reads back
    // as a backslash, or as nothing at all.
    @Test
    fun aLineBreakAtEitherEndOfABlockReadsBackWithoutABackslash() {
        for (text in listOf("text\n", "\ntext", "   \n  ")) {
            val doc = Doc(listOf(Block(Kind.PARAGRAPH, listOf(Run(text)))))
            val source = BlogMarkdown.serialize(doc)
            assertEquals("read back from $source", BlogMarkdown.normalize(doc), BlogMarkdown.parse(source))
            assertFalse("a backslash in ${BlogMarkdown.visibleText(source)}", '\\' in BlogMarkdown.visibleText(source))
        }
    }

    // Review of the 3b-1 fixes, 3: a marker holding text, and a plain text content with a language, were editable.
    @Test
    fun anEntryIsEditableOnlyWithAnEmptyMarkerAndContentsWithoutOtherAttributes() {
        val markdown = "**Hello** world"
        val plain = "<entry xmlns='http://www.w3.org/2005/Atom'><id>tag:x</id><title>Title</title><content type='text'%s>Hello</content></entry>"
        assertTrue("a plain entry", BlogPublisher.editable(BlogPublisher.parse(plain.format(""))))
        val cases = mapOf(
            "a marker holding text" to entry(markdown, marker = "<blog xmlns='$TATRAK_BLOG' format='post'>keep me</blog>"),
            "a marker holding an element" to entry(markdown, marker = "<blog xmlns='$TATRAK_BLOG' format='post'><keep/></blog>"),
            "a language on a plain text" to plain.format(" xml:lang='hy'"),
        )
        for ((case, xml) in cases) assertFalse("$case is editable", BlogPublisher.editable(BlogPublisher.parse(xml)))
    }

    // Review of the 3b-1 fixes, 3: any marker exempted the XHTML from the faithfulness check, two or an unknown one too.
    @Test
    fun onlyTatraksOneKnownMarkerExemptsTheXhtml() {
        val markdown = "**Hello** world"
        assertTrue("Tatrak's own entry", BlogPublisher.faithful(BlogPublisher.parse(entry(markdown))))
        val cases = mapOf(
            "two markers" to "<blog xmlns='$TATRAK_BLOG' format='post'/><blog xmlns='$TATRAK_BLOG' format='post'/>",
            "an unknown format" to "<blog xmlns='$TATRAK_BLOG' format='weird'/>",
            "an unknown marker attribute" to "<blog xmlns='$TATRAK_BLOG' format='post' mood='happy'/>",
            "a marker holding text" to "<blog xmlns='$TATRAK_BLOG' format='post'>keep me</blog>",
        )
        for ((case, marker) in cases) assertFalse("$case exempts the XHTML", BlogPublisher.faithful(BlogPublisher.parse(entry(markdown, marker = marker))))
    }

    // Review of the 3b-1 fixes, 5: every closer without an opener scanned all the tokens before it.
    @Test
    fun closersWithoutOpenersParseInLinearTime() = fast {
        assertEquals("a* ".repeat(100_000).trim(), BlogMarkdown.visibleText("a* ".repeat(100_000)))
    }

    // Review of the 3b-1 fixes, 5: every "[x](" without a ")" scanned the rest of the text for its target.
    @Test
    fun linkTargetsWithoutAnEndParseInLinearTime() = fast {
        assertEquals(160_000, BlogMarkdown.visibleText("[x](".repeat(40_000)).length)
    }

    // Review of the 3b-1 fixes, 5: every match styled the tokens inside it one by one and removed its delimiters from the middle.
    @Test
    fun nestedEmphasisParsesInLinearTime() = fast {
        val runs = BlogMarkdown.parse("*a ".repeat(20_000) + "a* ".repeat(20_000)).blocks.single().runs
        assertTrue("not italic: ${runs.take(3)}", runs.all { Style.ITALIC in it.styles })
    }

    // Review of the 3b-1 fixes, 5: CommonMark's emphasis cases, the rule of three among them, read without the writer.
    @Test
    fun emphasisReadsAsCommonMarkDoes() {
        fun paragraph(vararg runs: Run) = Doc(listOf(Block(Kind.PARAGRAPH, runs.toList())))
        val i = setOf(Style.ITALIC)
        val b = setOf(Style.BOLD)
        val cases = mapOf(
            "*foo**bar*" to paragraph(Run("foo**bar", i)),
            "*foo**bar**baz*" to paragraph(Run("foo", i), Run("bar", i + b), Run("baz", i)),
            "**foo*bar*baz**" to paragraph(Run("foo", b), Run("bar", i + b), Run("baz", b)),
            "foo***bar***baz" to paragraph(Run("foo"), Run("bar", i + b), Run("baz")),
            "foo******bar*********baz" to paragraph(Run("foo"), Run("bar", b), Run("***baz")),
            "*foo *bar**" to paragraph(Run("foo bar", i)),
            "**foo*" to paragraph(Run("*"), Run("foo", i)),
            "*foo**" to paragraph(Run("foo", i), Run("*")),
            "a * b * c" to paragraph(Run("a * b * c")),
            "_foo_bar_" to paragraph(Run("foo_bar", i)),
            "~~gone~~ *kept*" to paragraph(Run("gone", setOf(Style.STRIKE)), Run(" "), Run("kept", i)),
        )
        for ((source, doc) in cases) assertEquals(source, doc, BlogMarkdown.parse(source))
    }

    // Review of the 3b-1 fixes, EGM 8: either choice is kept on both sides of 500 visible characters.
    @Test
    fun bothFormatsAreKeptOnBothSidesOf500Characters() {
        val draft = BlogDrafts.Draft("account", "item:x", "x", "atom", "", "", savedAt = 1)
        for (text in listOf("Short", "x".repeat(600))) for (format in listOf("post", "article")) {
            assertEquals("$format for ${text.length}", format, BlogPublisher.held(draft, BlogPublisher.parse(entry(text, format = format))).format)
        }
    }

    /** A generous bound, not a benchmark: the quadratic forms took several seconds; the runner does not enforce `timeout`. */
    // Review of the 3b-1 fixes, round 3, 5: every backtick run looked for its closing run through the rest of the text, so
    // runs of growing length cost the cube of their number.
    @Test
    fun backtickRunsOfGrowingLengthParseInLinearTime() = fast {
        val source = (1..2_000).joinToString("") { "a" + "`".repeat(it) }
        assertEquals(source, BlogMarkdown.visibleText(source))
    }

    // Review of the 3b-1 fixes, round 3, 6: the paragraphs of an old plain draft past the 200th showed their escapes.
    @Test
    fun theParagraphsPastThe200thOfAPlainTextShowAsWritten() {
        val paragraphs = (1..201).map { "p$it *x* [y] 1. _z_" }
        val source = BlogMarkdown.escape(paragraphs.joinToString("\n\n"))
        val shown = paragraphs.take(199) + paragraphs.drop(199).joinToString("\n")
        assertEquals(shown.joinToString("\n\n"), BlogMarkdown.visibleText(source))
        assertEquals("outside the subset", emptyList<String>(), BlogMarkdown.unsupported(source))
    }

    // Review of the 3b-1 fixes, round 3, 7: the round trip may drop only the spaces and line breaks the subset cannot hold,
    // never a word, and it may not join two words.
    @Test
    fun aRoundTripDropsOnlySpacesAndNeverJoinsWords() {
        val texts = listOf("text\n", "\ntext", "a\nb", "a \nb", "a\n b", "  lead", "trail  ", "a\n\n\nb", "**a**\n", "a\n\n")
        for (text in texts) for (styles in listOf(emptySet(), setOf(Style.BOLD), setOf(Style.ITALIC))) {
            val doc = Doc(listOf(Block(Kind.PARAGRAPH, listOf(Run("w ", styles), Run(text), Run(" v", styles)))))
            val shown = BlogMarkdown.visibleText(BlogMarkdown.serialize(doc))
            fun words(s: String) = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
            assertEquals("the words of ${doc.blocks[0].text} read back as $shown", words(doc.blocks[0].text), words(shown))
        }
    }

    private fun fast(work: () -> Unit) {
        val start = System.nanoTime()
        work()
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms < 1_500)
    }

    private fun xhtmlOf(markdown: String) = BlogPublisher.xml(BlogXhtml.render(BlogMarkdown.parse(markdown)))

    private fun entry(
        markdown: String,
        format: String = "post",
        xhtml: String = xhtmlOf(markdown),
        marker: String = "<blog xmlns='$TATRAK_BLOG' format='$format'/>",
        textAttributes: String = "",
    ) = "<entry xmlns='http://www.w3.org/2005/Atom'><id>tag:x</id><title>Title</title><content type='xhtml'>$xhtml</content>" +
        "<content type='text'$textAttributes>$markdown</content><updated>2026-12-20T10:00:00Z</updated>$marker</entry>"
}
