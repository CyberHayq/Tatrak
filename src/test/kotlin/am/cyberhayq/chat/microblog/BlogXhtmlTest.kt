package am.cyberhayq.chat.microblog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import android.app.Application
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The XHTML of rich posts (3b-1), plan tests 3 and 7 of the rich posts design. */
// Robolectric: reading the XHTML back goes through android.util.Xml.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BlogXhtmlTest {

    // Plan test 3.
    @Test
    fun emojiArmenianAndCombiningMarksKeepEveryRangeInPlace() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val marks = "e\u0301\u0301"
        val doc = parse("Բարև **աշխարհ** \uD83D\uDC4B\uD83C\uDFFD _${marks}_ ~~${family}~~ `ա\u0301` [լինկ](https://example.com/page) վերջ")

        assertEquals(
            listOf(
                ":Բարև ", "strong:աշխարհ", ": \uD83D\uDC4B\uD83C\uDFFD ", "em:$marks", ": ", "del:$family", ": ", "code:ա\u0301", ": ",
                "a:լինկ", ": վերջ",
            ),
            xhtml(doc).runs(),
        )
        assertEquals(doc, parse(serialize(doc)))
    }

    // Plan test 7.
    @Test
    fun theXhtmlOfEveryBlockKindKeepsEveryTextRunThroughTheStreamReader() {
        val div = xhtml(parse(BlogMarkdownTest.EVERY_KIND))
        assertEquals("the root", "div" to XHTML, div.name to div.namespace)
        val texts = div.walk().filter { !it.second.content.isNullOrEmpty() }
        assertEquals("text outside a span, which the parser would lose", emptyList<String>(), texts.filter { it.second.name != "span" }.map { it.second.name })
        assertTrue("a span with children", div.walk().none { it.second.name == "span" && it.second.children.isNotEmpty() })

        val read = BlogPublisher.parse(BlogPublisher.xml(div))

        assertEquals(div.runs(), read.runs())
        assertEquals(div.visibleText(), read.visibleText())
        assertTrue("no bold run in ${div.runs()}", "strong:bold" in div.runs())
    }
}
