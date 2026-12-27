package am.cyberhayq.chat.microblog

import eu.siacs.conversations.xml.Element
import java.lang.reflect.InvocationTargetException

/*
 * The Markdown and XHTML API that the rich posts design plans for 3b-1, called by name so that the red
 * tests compile before it exists. A missing class or method fails as "not implemented". The planned shape:
 *
 *   object BlogMarkdown {
 *       fun parse(source: String): Doc                 // never fails; Doc compares by value
 *       fun serialize(doc: Doc): String
 *       fun unsupported(source: String): List<String>  // the parts of the source outside the subset
 *       fun visibleLength(source: String): Int         // code points after the markup is removed
 *       fun suggest(source: String): Format            // POST up to 500 visible code points, ARTICLE from 501
 *   }
 *   object BlogXhtml { fun render(doc: BlogMarkdown.Doc): Element }  // the XHTML div, every text run in its own span
 */

internal fun parse(source: String): Any = planned("BlogMarkdown", "parse", source, decision = 5)!!

internal fun serialize(doc: Any): String = planned("BlogMarkdown", "serialize", doc, decision = 5) as String

internal fun unsupported(source: String): List<*> = planned("BlogMarkdown", "unsupported", source, decision = 6) as List<*>

internal fun visibleLength(source: String): Int = planned("BlogMarkdown", "visibleLength", source, decision = 7) as Int

/** "post" or "article". */
internal fun suggest(source: String): String = planned("BlogMarkdown", "suggest", source, decision = 7).toString().lowercase()

internal fun xhtml(doc: Any): Element = planned("BlogXhtml", "render", doc, decision = 3) as Element

private fun planned(owner: String, name: String, vararg args: Any, decision: Int): Any? {
    val type = try {
        Class.forName("am.cyberhayq.chat.microblog.$owner")
    } catch (_: ClassNotFoundException) {
        throw AssertionError("not implemented: $owner (rich-plan Decision $decision)")
    }
    // An internal member's JVM name carries the module after a '$'.
    val method = type.methods.firstOrNull { m ->
        (m.name == name || m.name.startsWith("$name$")) && m.parameterCount == args.size &&
            m.parameterTypes.zip(args).all { (p, a) -> p.isInstance(a) || p.isPrimitive }
    } ?: throw AssertionError("not implemented: $owner.$name (rich-plan Decision $decision)")
    val instance = runCatching { type.getField("INSTANCE").get(null) }.getOrNull()
    return try {
        method.invoke(instance, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}

internal const val XHTML = "http://www.w3.org/1999/xhtml"
internal const val TATRAK_BLOG = "https://cyberhayq.am/ns/tatrak-blog/0"

private val BLOCKS = setOf("p", "h1", "h2", "h3", "ul", "ol", "li", "blockquote", "pre", "hr")

/** The text a reader sees in rendered XHTML: the spans in order, a `br` as a line break, blocks a blank line apart. */
internal fun Element.visibleText(): String = when (name) {
    "span" -> content.orEmpty()
    "br" -> "\n"
    else -> children.joinToString(if (children.any { it.name in BLOCKS }) "\n\n" else "") { it.visibleText() }
}

/** Every element of this tree, depth first, with the names of its ancestors below this one. */
internal fun Element.walk(path: List<String> = emptyList()): List<Pair<List<String>, Element>> =
    children.flatMap { listOf(path to it) + it.walk(path + it.name) }

/** The text runs in order, each as "inline ancestors:text", the blocks and spans left out; neighbours with one style are one run. */
internal fun Element.runs(): List<String> = walk().filter { (_, e) -> e.name == "span" }
    .map { (path, e) -> path.filter { it !in BLOCKS && it != "span" }.joinToString("/") to e.content.orEmpty() }
    .fold(mutableListOf<Pair<String, String>>()) { runs, (style, text) ->
        if (runs.lastOrNull()?.first == style) runs[runs.lastIndex] = style to runs.last().second + text else runs += style to text
        runs
    }.map { (style, text) -> "$style:$text" }
