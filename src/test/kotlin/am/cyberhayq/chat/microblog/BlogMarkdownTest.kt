package am.cyberhayq.chat.microblog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Markdown subset of rich posts (3b-1), plan tests 1, 2, 4, 5, 6, 8, 39 and the round trip of 15 of the rich posts design. */
class BlogMarkdownTest {

    // Plan test 1.
    @Test
    fun everyBlockAndInlineKindRoundTrips() {
        val doc = parse(EVERY_KIND)

        assertEquals("parse(serialize(doc))", doc, parse(serialize(doc)))
        assertEquals("outside the subset", emptyList<String>(), unsupported(EVERY_KIND))
        val elements = xhtml(doc).walk()
        assertEquals(
            "the kinds rendered", emptySet<String>(),
            setOf("h1", "h2", "h3", "p", "strong", "em", "del", "code", "a", "br", "ul", "ol", "li", "blockquote", "pre", "hr", "span") -
                elements.map { it.second.name }.toSet(),
        )
        assertEquals(
            "the links",
            listOf("https://example.com/page", "xmpp:alice@example.com", "mailto:alice@example.com", "https://example.org/bare"),
            elements.filter { it.second.name == "a" }.map { it.second.getAttribute("href") },
        )
        assertTrue("no list nested in a list item", elements.any { (path, e) -> e.name in setOf("ul", "ol") && "li" in path })
        assertTrue("the entities are not decoded", xhtml(doc).visibleText().contains("with & and #."))
    }

    // Plan test 2.
    @Test
    fun literalMetacharactersSurviveARoundTripAsText() {
        for ((source, shown) in listOf(
            "\\* \\_ \\# \\` \\[ \\\\" to "* _ # ` [ \\",
            "\\# not a heading" to "# not a heading",
            "1\\. not a list" to "1. not a list",
            // `*` emphasises inside a word as CommonMark does, since italic is written with it (code review 3b-1, 9).
            "2\\*3\\*4, snake_case_name, C# and a [bracket" to "2*3*4, snake_case_name, C# and a [bracket",
        )) {
            val doc = parse(source)
            val rendered = xhtml(doc)
            assertEquals("the blocks of $source", listOf("p"), rendered.children.map { it.name })
            assertEquals("the text of $source", listOf(":$shown"), rendered.runs())
            assertEquals("parse(serialize(doc)) of $source", doc, parse(serialize(doc)))
        }
    }

    // Plan test 4.
    @Test
    fun markersInsideCodeAndLinkTargetsAreNotStyles() {
        val doc = parse("`**not bold** _x_` and [a_b](https://example.com/a_b_c*d*e) after\n\n```\n**fenced** _too_\n```")
        val rendered = xhtml(doc)

        assertEquals(listOf("p", "pre"), rendered.children.map { it.name })
        assertEquals(listOf("code:**not bold** _x_", ": and ", "a:a_b", ": after"), rendered.children[0].runs())
        assertEquals("the code block", "**fenced** _too_", rendered.children[1].visibleText().trimEnd('\n'))
        assertEquals("https://example.com/a_b_c*d*e", rendered.walk().single { it.second.name == "a" }.second.getAttribute("href"))
        assertFalse("a style inside code", rendered.walk().any { it.second.name in setOf("strong", "em") })
        assertEquals(doc, parse(serialize(doc)))
    }

    // Plan test 5.
    @Test
    fun aTableRawHtmlAndAThirdListLevelAreLiteralTextOutsideTheSubset() {
        val table = "| a | b |\n|---|---|\n| 1 | 2 |"
        assertTrue("the table's text", xhtml(parse(table)).visibleText().contains("| a | b |"))
        assertTrue("the table is not reported: ${unsupported(table)}", unsupported(table).any { "| a | b |" in it.toString() })

        val html = "Some <b>raw</b> html"
        assertEquals(listOf(":Some <b>raw</b> html"), xhtml(parse(html)).runs())
        assertEquals("the elements of the HTML", setOf("p", "span"), xhtml(parse(html)).walk().map { it.second.name }.toSet())
        assertTrue("the HTML is not reported: ${unsupported(html)}", unsupported(html).any { "<b>raw</b>" in it.toString() })

        val deep = "- one\n  - two\n    - three"
        val lists = xhtml(parse(deep)).walk().filter { it.second.name == "ul" }
        assertEquals("the list levels", 2, lists.maxOf { (path, _) -> path.count { it == "ul" } } + 1)
        assertTrue("the third level's text", xhtml(parse(deep)).visibleText().contains("- three"))
        assertTrue("the third level is not reported: ${unsupported(deep)}", unsupported(deep).any { "three" in it.toString() })
    }

    // Plan test 6.
    @Test
    fun aJavascriptLinkIsKeptAsText() {
        val source = "[click](javascript:alert(1)) and javascript:alert(2)"
        val doc = parse(source)
        val rendered = xhtml(doc)

        assertFalse("a link to javascript:", rendered.walk().any { it.second.name == "a" })
        assertEquals(source, rendered.visibleText())
        assertEquals(doc, parse(serialize(doc)))
    }

    // Plan test 8.
    @Test
    fun theVisibleLengthLeavesTheMarkupOutAndSuggestsPostOrArticle() {
        assertEquals(1, visibleLength("**a**"))
        assertEquals("post", suggest("\uD83D\uDC4B".repeat(500)))
        assertEquals("article", suggest("\uD83D\uDC4B".repeat(501)))
        assertEquals("the markup counts", "post", suggest("**" + "a".repeat(500) + "**"))
    }

    // Plan test 15, the author's side.
    @Test
    fun aLiteralEntityTypedByTheAuthorSurvivesARoundTripAsText() {
        val doc = parse("Typed \\&lt; here")

        assertEquals("Typed &lt; here", xhtml(doc).visibleText())
        assertEquals(doc, parse(serialize(doc)))
        assertEquals("Typed &lt; here", xhtml(parse(serialize(doc))).visibleText())
    }

    // Plan test 39.
    @Test
    fun aTextOf250ParagraphsKeepsAllItsTextInTheFirst200Blocks() {
        val source = (1..250).joinToString("\n\n") { "Paragraph $it" }

        val rendered = xhtml(parse(source))

        assertEquals("the blocks", 200, rendered.children.size)
        val text = rendered.visibleText()
        assertEquals("the paragraphs kept, in order", (1..250).toList(), Regex("Paragraph (\\d+)").findAll(text).map { it.groupValues[1].toInt() }.toList())
        assertTrue("the last paragraph is not in the last block", rendered.children.last().visibleText().contains("Paragraph 250"))
    }

    companion object {
        /** Every block and inline kind of rich-plan Decision 5 but media lines (3b-2). */
        val EVERY_KIND = """
            # Heading one

            ## Heading two

            ### Heading three

            Text with **bold**, _italic_, ~~struck~~, `code`, [a link](https://example.com/page), [chat](xmpp:alice@example.com), [mail](mailto:alice@example.com), https://example.org/bare and a hard\
            break with &amp; and &#35;.

            - bullet
              - nested bullet

            1. first
               1. nested first

            > quoted words

            ```
            fenced code
            ```

            ---
        """.trimIndent()
    }
}
