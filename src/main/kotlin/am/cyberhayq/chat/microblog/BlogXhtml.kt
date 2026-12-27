package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogMarkdown.Block
import am.cyberhayq.chat.microblog.BlogMarkdown.Doc
import am.cyberhayq.chat.microblog.BlogMarkdown.Kind
import am.cyberhayq.chat.microblog.BlogMarkdown.Run
import am.cyberhayq.chat.microblog.BlogMarkdown.Style
import eu.siacs.conversations.xml.Element

/**
 * The XHTML content of a rich post (rich-plan Decision 3), for clients that read it instead of the Markdown. Every text
 * sits alone in the innermost `span`: the stream's parser drops text next to elements. Tatrak never reads this back.
 */
internal object BlogXhtml {
    const val NAMESPACE = "http://www.w3.org/1999/xhtml"

    fun render(doc: Doc): Element = Element("div", NAMESPACE).apply {
        var list: Element? = null // the open first-level list, and its last item
        var item: Element? = null
        var nested: Element? = null
        for (block in doc.blocks) {
            if (!block.kind.item) {
                list = null
                item = null
                nested = null
            }
            when (block.kind) {
                Kind.PARAGRAPH -> inline(add("p"), block.runs)
                Kind.H1, Kind.H2, Kind.H3 -> inline(add("h${block.kind.ordinal - Kind.H1.ordinal + 1}"), block.runs)
                Kind.QUOTE -> inline(add("blockquote").add("p"), block.runs)
                Kind.CODE -> add("pre").add("code").add("span").content = block.text
                Kind.RULE -> add("hr")
                Kind.BULLET, Kind.NUMBERED -> {
                    val name = tag(block)
                    if (block.level == 2 && item != null) {
                        if (nested?.name != name) nested = item.add(name)
                        inline(nested!!.add("li"), block.runs)
                    } else {
                        if (list?.name != name) list = add(name)
                        item = list!!.add("li").also { inline(it, block.runs) }
                        nested = null
                    }
                }
            }
        }
    }

    /** With the namespace the parser gives it, so an entry still in memory equals the one read back; the XML is the same. */
    private fun Element.add(name: String): Element = addChild(name, NAMESPACE)

    private fun tag(block: Block) = if (block.kind == Kind.NUMBERED) "ol" else "ul"

    /** The runs into [parent]: a link as one `a` around its runs, a bare link in plain text as its own `a`, a break as `br`. */
    private fun inline(parent: Element, runs: List<Run>) {
        var i = 0
        while (i < runs.size) {
            val url = runs[i].url
            if (url != null) {
                val link = parent.add("a").setAttribute("href", url)
                while (i < runs.size && runs[i].url == url) styled(link, runs[i++])
                continue
            }
            val run = runs[i++]
            if (Style.CODE in run.styles) { styled(parent, run); continue }
            var at = 0
            for ((range, href) in BlogMarkdown.links(run.text)) {
                if (range.first > at) styled(parent, run.copy(text = run.text.substring(at, range.first)))
                styled(parent.add("a").setAttribute("href", href), run.copy(text = run.text.substring(range.first, range.last + 1)))
                at = range.last + 1
            }
            if (at < run.text.length) styled(parent, run.copy(text = run.text.substring(at)))
        }
    }

    private fun styled(parent: Element, run: Run) {
        run.text.split('\n').forEachIndexed { index, line ->
            if (index > 0) parent.add("br")
            if (line.isEmpty()) return@forEachIndexed
            var at = parent
            if (Style.BOLD in run.styles) at = at.add("strong")
            if (Style.ITALIC in run.styles) at = at.add("em")
            if (Style.STRIKE in run.styles) at = at.add("del")
            if (Style.CODE in run.styles) at = at.add("code")
            at.add("span").content = line
        }
    }
}
