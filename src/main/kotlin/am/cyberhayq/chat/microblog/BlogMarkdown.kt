package am.cyberhayq.chat.microblog

import android.icu.text.BreakIterator
import de.gultsch.common.MiniUri
import de.gultsch.common.Patterns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Markdown subset of rich posts (rich-plan Decision 5). Parsing never fails: whatever is outside the subset stays
 * literal text, and [unsupported] names it. [serialize] escapes, so `parse(serialize(doc)) == doc` for every [Doc]
 * [parse] gives; a [Doc] is kept in the canonical form [normalize] gives.
 */
internal object BlogMarkdown {
    const val MAX_BLOCKS = 200
    /** The visible code points a Post shows in the feed, and the most a suggested Post holds (Decisions 7 and 8). */
    const val POST_LENGTH = 500
    /** The visible code points an Article card shows (Decision 8). */
    const val CARD_LENGTH = 200
    private const val TITLE_LENGTH = 80

    enum class Style { BOLD, ITALIC, STRIKE, CODE }

    enum class Kind {
        PARAGRAPH, H1, H2, H3, BULLET, NUMBERED, QUOTE, CODE, RULE;

        val item: Boolean get() = this == BULLET || this == NUMBERED
        val heading: Boolean get() = this == H1 || this == H2 || this == H3
    }

    enum class Format {
        POST, ARTICLE;

        val value: String get() = name.lowercase()

        companion object {
            fun of(value: String?): Format? = entries.firstOrNull { it.value == value }
        }
    }

    data class Run(val text: String, val styles: Set<Style> = emptySet(), val url: String? = null)

    /** A block; [level] is 2 only for a list item nested in the one before. */
    data class Block(val kind: Kind, val runs: List<Run> = emptyList(), val level: Int = 1) {
        val text: String get() = runs.joinToString("") { it.text }
    }

    data class Doc(val blocks: List<Block>)

    fun parse(source: String): Doc = read(source).doc

    /** [source] read already, else null: a screen draws it at once instead of waiting a frame for its reading. */
    fun cached(source: String): Doc? = synchronized(readers) { readers[source] }?.doc

    /** The parts of [source] outside the subset, as source lines, each once. */
    fun unsupported(source: String): List<String> = read(source).issues.distinct()

    // The feed, the reader, the preview and the editor read the same sources again on every recomposition: what was read
    // off the main thread is read there once (code review of the 3b-1 fixes, 5).
    private val readers = LinkedHashMap<String, Reader>(64, 0.75f, true)
    private var cached = 0
    private const val CACHED_CHARS = 512 * 1024

    /** Sees every source read anew, not from the cache: the tests check which thread parses (review of the 3b-1 fixes, round 3, 4). */
    @Volatile internal var parsing: (String) -> Unit = {}

    private fun read(source: String): Reader {
        if (source.length > 65_536) return parsing(source).let { Reader(source) }
        synchronized(readers) { readers[source] }?.let { return it }
        parsing(source)
        val reader = Reader(source)
        synchronized(readers) {
            if (readers.put(source, reader) == null) cached += source.length + 64
            val oldest = readers.entries.iterator()
            while (cached > CACHED_CHARS && oldest.hasNext()) {
                cached -= oldest.next().key.length + 64
                oldest.remove()
            }
        }
        return reader
    }

    /** Text up to this many characters is parsed where it is needed: a thread switch would cost more than the parsing. */
    const val SMALL = 8 * 1024

    /** Whether [text] is over [SMALL] UTF-8 bytes, the unit of every size here; a UTF-16 unit is at least a byte (review of the 3b-1 fixes, round 3, 4). */
    fun large(text: String): Boolean = text.length > SMALL || text.toByteArray().size > SMALL

    /** Runs [block], which parses, off the main thread when the text is [large] (code review of the 3b-1 fixes, 5). */
    suspend fun <T> reading(large: Boolean, block: () -> T): T = if (large) withContext(Dispatchers.Default) { block() } else block()

    fun serialize(doc: Doc): String = exact(doc) ?: Writer(normalize(doc), "*").text

    /** Markdown that reads back as the canonical form of [doc], or null when the subset cannot hold [doc]. */
    fun exact(doc: Doc): String? {
        val canonical = normalize(doc)
        // Italic inside a word reads back only as `*`, italic beside bold only as `_` (CommonMark): the first that reads back wins.
        return listOf("_", "*").firstNotNullOfOrNull { italic -> Writer(canonical, italic).text.takeIf { parse(it) == canonical } }
    }

    /** The number each numbered item shows: counted per level, from 1 again after any other block at that level. */
    fun numbers(blocks: List<Block>): IntArray {
        var first = 0
        var second = 0
        return IntArray(blocks.size) { i ->
            val block = blocks[i]
            when {
                !block.kind.item -> { first = 0; second = 0; 0 }
                block.level == 1 -> { second = 0; if (block.kind == Kind.NUMBERED) ++first else { first = 0; 0 } }
                else -> if (block.kind == Kind.NUMBERED) ++second else { second = 0; 0 }
            }
        }
    }

    /** Plain text as Markdown that reads the same: an old plain draft or post (Decisions 9 and 12). */
    fun escape(text: String): String =
        serialize(Doc(text.split(Regex("\n[ \t]*\n")).map { Block(Kind.PARAGRAPH, listOf(Run(it))) }))

    /** What a reader sees of [doc], without markup: blocks a blank line apart, list items one per line. */
    fun plain(doc: Doc): String = buildString {
        val blocks = doc.blocks.filter { it.kind != Kind.RULE }
        blocks.forEachIndexed { i, block ->
            if (i > 0) append(if (block.kind.item && blocks[i - 1].kind.item) "\n" else "\n\n")
            append(block.text)
        }
    }

    fun visibleText(source: String): String = plain(parse(source))

    fun visibleLength(source: String): Int = visibleText(source).let { it.codePointCount(0, it.length) }

    fun suggest(source: String): Format = format(visibleText(source))

    /** The format the length of the [visible] text gives (Decision 7). */
    fun format(visible: String): Format = if (visible.codePointCount(0, visible.length) <= POST_LENGTH) Format.POST else Format.ARTICLE

    /**
     * The title of a post without one (Decision 2): the first line of its visible [text], cut to 80 code points at the
     * last word boundary ([BreakIterator], so dashes and scripts without spaces count), or at a grapheme boundary when
     * there is none, then "…".
     */
    fun derive(text: String): String {
        val line = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
        if (line.codePointCount(0, line.length) <= TITLE_LENGTH) return line
        val end = line.offsetByCodePoints(0, TITLE_LENGTH)
        // ICU's rules (UAX #29): the JDK's own word rules keep a dash inside a word.
        val words = BreakIterator.getWordInstance().apply { setText(line) }
        val graphemes = BreakIterator.getCharacterInstance().apply { setText(line) }
        var cut = line.substring(0, if (words.isBoundary(end)) end else words.preceding(end)).trimEnd().length
        if (cut == 0) cut = end
        if (!graphemes.isBoundary(cut)) cut = graphemes.preceding(cut)
        return line.substring(0, cut) + "…"
    }

    private val SCHEMES = setOf("https", "http", "xmpp", "mailto")

    /** Whether a link may point at [url]: the web, a chat address or mail, never `javascript:` and the like. */
    fun allowed(url: String): Boolean = url.substringBefore(':', "").lowercase() in SCHEMES && url.none { it.isWhitespace() }

    /** The bare links in [text], as the chat finds them (`de.gultsch.common.Linkify`), of the schemes [allowed] takes. */
    fun links(text: String): List<Pair<IntRange, String>> = buildList {
        val matcher = Patterns.URIS_GENERIC_IN_TEXT.matcher(text)
        while (matcher.find()) {
            val url = matcher.group()
            if (allowed(url) && runCatching { MiniUri.asMiniUri(url) }.isSuccess) add(matcher.start() until matcher.end() to url)
        }
    }

    /**
     * The canonical form of [doc]: lines trimmed, no style on the whitespace at the edges of a styled stretch (a marker
     * cannot stand there), no code over a line break, no empty block, neighbouring runs of one style merged.
     */
    fun normalize(doc: Doc): Doc {
        val blocks = mutableListOf<Block>()
        for (block in doc.blocks) {
            val kept = when (block.kind) {
                Kind.RULE -> Block(Kind.RULE)
                Kind.CODE -> Block(Kind.CODE, block.text.takeIf { it.isNotEmpty() }?.let { listOf(Run(it)) }.orEmpty())
                else -> {
                    val runs = canonical(if (block.kind.heading) block.runs.map { it.copy(text = it.text.replace('\n', ' ')) } else block.runs)
                    if (runs.isEmpty()) continue
                    val level = if (block.kind.item && block.level >= 2 && blocks.lastOrNull()?.kind?.item == true) 2 else 1
                    Block(block.kind, runs, level)
                }
            }
            blocks += kept
        }
        return Doc(if (blocks.size > MAX_BLOCKS) blocks.take(MAX_BLOCKS - 1) + fold(blocks.drop(MAX_BLOCKS - 1)) else blocks)
    }

    /**
     * Blocks past the last one as its plain lines, so nothing is dropped (Decision 5): the text of each, a rule as its
     * dashes, without the blank lines a paragraph cannot hold.
     */
    private fun fold(blocks: List<Block>): Block {
        val lines = blocks.map { block ->
            when (block.kind) {
                Kind.RULE -> listOf(Run("---"))
                Kind.CODE -> listOf(Run(block.text.lines().filter(String::isNotBlank).joinToString("\n")))
                else -> block.runs
            }
        }.filter { runs -> runs.any { it.text.isNotBlank() } }
        return Block(Kind.PARAGRAPH, canonical(lines.flatMapIndexed { i, runs -> if (i == 0) runs else listOf(Run("\n")) + runs }))
    }

    private fun canonical(runs: List<Run>): List<Run> {
        val chars = StringBuilder()
        val styles = mutableListOf<MutableSet<Style>>()
        val urls = mutableListOf<String?>()
        for (run in runs) for (c in run.text) {
            chars.append(c)
            styles += run.styles.toMutableSet().apply { if (c == '\n') remove(Style.CODE) }
            urls += run.url
        }
        // The spaces at the start and end of every line go, as the parser drops them.
        val keep = BooleanArray(chars.length) { true }
        var i = 0
        while (i < chars.length) {
            var j = i
            while (j < chars.length && chars[j] != '\n') j++
            var a = i
            while (a < j && (chars[a] == ' ' || chars[a] == '\t')) keep[a++] = false
            var b = j - 1
            while (b >= a && (chars[b] == ' ' || chars[b] == '\t')) keep[b--] = false
            i = j + 1
        }
        // A line break cannot end a block: the backslash that writes it would read back as itself.
        val at = chars.indices.filter { keep[it] }.dropLastWhile { chars[it] == '\n' }
        for (style in listOf(Style.BOLD, Style.ITALIC, Style.STRIKE)) {
            var k = 0
            while (k < at.size) {
                if (style !in styles[at[k]]) { k++; continue }
                var end = k
                while (end < at.size && style in styles[at[end]]) end++
                var a = k
                while (a < end && space(chars[at[a]].code)) styles[at[a++]].remove(style)
                var b = end - 1
                while (b >= a && space(chars[at[b]].code)) styles[at[b--]].remove(style)
                k = end
            }
        }
        val out = mutableListOf<Run>()
        val text = StringBuilder() // one builder per run: appending to a run's string made a long run quadratic
        var from = -1
        for (index in at) {
            if (from >= 0 && (styles[index] != styles[from] || urls[index] != urls[from])) {
                out += Run(text.toString(), styles[from].toSet(), urls[from])
                text.clear()
            }
            if (text.isEmpty()) from = index
            text.append(chars[index])
        }
        if (text.isNotEmpty()) out += Run(text.toString(), styles[from].toSet(), urls[from])
        return out
    }

    private fun space(c: Int) = Character.isWhitespace(c) || Character.isSpaceChar(c)

    private fun punctuation(c: Int) = when (Character.getType(c).toByte()) {
        Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION, Character.END_PUNCTUATION,
        Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION,
        Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL, Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL -> true
        else -> false
    }

    private const val ESCAPABLE = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
    private val ENTITY = Regex("&(?:#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|lt|gt|amp|quot|apos|nbsp);")
    private val NAMED = mapOf("lt" to "<", "gt" to ">", "amp" to "&", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0")

    private val FENCE = Regex("^ {0,3}(`{3,})([^`]*)$")
    // The visual editor splits a block at a decoded line break, though the source shows one line.
    private val ENCODED_BREAK = Regex("&#(?:0*1[03]|[xX]0*[aAdD]);")
    private val HEADING = Regex("^ {0,3}(#{1,6})(?:[ \t]+(.*?))?[ \t]*$")
    private val RULE = Regex("^ {0,3}(?:(?:-[ \t]*){3,}|(?:\\*[ \t]*){3,}|(?:_[ \t]*){3,})$")
    private val QUOTE = Regex("^ {0,3}>[ \t]?(.*)$")
    private val ITEM = Regex("^( *)([-*+]|\\d{1,9}[.)])(?:([ \t]+)(.*))?$")
    private val HTML = Regex("</?[A-Za-z][A-Za-z0-9-]*(?:\\s[^<>]*)?/?>")
    // Possessive: the backtracking form took quadratic time on a long line of spaces and dashes.
    private val TABLE_RULE = Regex("^\\s*+\\|?\\s*+:?-++:?\\s*+(?:\\|\\s*+:?-++:?\\s*+)++\\|?\\s*+$")
    private val REFERENCE = Regex("^ {0,3}\\[[^\\]]+]:\\s*\\S")
    private val CODE_SPAN = Regex("`+[^`]*`+")
    private val ESCAPED = Regex("\\\\.")

    /** Reads [source] into [doc], noting the parts outside the subset in [issues]. */
    private class Reader(source: String, limit: Int = MAX_BLOCKS) {
        val issues = mutableListOf<String>()
        val doc: Doc

        init {
            val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            val blocks = mutableListOf<Block>()
            var first = -1 // the content column of the open first list level, and of the second
            var second = -1
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.isBlank()) { i++; continue }
                if (blocks.size == limit - 1) {
                    // Past the last block the rest is one block as it reads, or its lines as plain text (Decision 5).
                    val rest = lines.subList(i, lines.size)
                    val tail = Reader(rest.joinToString("\n"), Int.MAX_VALUE)
                    if (tail.doc.blocks.size <= 1) {
                        blocks += tail.doc.blocks
                        issues += tail.issues
                    } else {
                        issues += rest.first { it.isNotBlank() }.trim()
                        blocks += fold(tail.doc.blocks)
                    }
                    break
                }
                FENCE.matchEntire(line)?.let { fence ->
                    val size = fence.groupValues[1].length
                    if (fence.groupValues[2].isNotBlank()) issues += line.trim() // the language: the document has no place for it
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !closes(lines[i], size)) code += lines[i++]
                    i++
                    blocks += Block(Kind.CODE, code.joinToString("\n").takeIf { it.isNotEmpty() }?.let { listOf(Run(it)) }.orEmpty())
                    continue
                }
                if (RULE.matches(line)) { blocks += Block(Kind.RULE); i++; continue }
                val heading = HEADING.matchEntire(line)
                if (heading != null && heading.groupValues[1].length <= 3) {
                    val kind = Kind.entries[Kind.H1.ordinal + heading.groupValues[1].length - 1]
                    blocks += Block(kind, inline(heading.groupValues[2]))
                    i++
                    continue
                }
                if (QUOTE.matches(line)) {
                    val quoted = mutableListOf<String>()
                    while (i < lines.size) {
                        val inner = QUOTE.matchEntire(lines[i])?.groupValues?.get(1) ?: break
                        i++
                        if (inner.isBlank()) break
                        if (opens(inner)) issues += lines[i - 1].trim()
                        quoted += inner.trim()
                    }
                    if (quoted.isNotEmpty()) blocks += Block(Kind.QUOTE, inline(quoted.joinToString("\n")))
                    continue
                }
                val item = ITEM.matchEntire(line)
                if (item != null) {
                    val indent = item.groupValues[1].length
                    val column = indent + item.groupValues[2].length + item.groupValues[3].length.coerceIn(1, 4)
                    val level = if (blocks.lastOrNull()?.kind?.item != true || indent < first) {
                        first = column
                        second = -1
                        1
                    } else {
                        second = column
                        2
                    }
                    val kind = if (item.groupValues[2][0].isDigit()) Kind.NUMBERED else Kind.BULLET
                    val text = mutableListOf(item.groupValues[4].trim())
                    i++
                    while (i < lines.size && lines[i].isNotBlank()) {
                        val next = ITEM.matchEntire(lines[i])
                        if (next != null) {
                            // A third level is literal text in the item above it.
                            if (second < 0 || next.groupValues[1].length < second) break
                        } else if (opens(lines[i])) break
                        text += lines[i++].trim()
                    }
                    // The visual editor splits an item at a line break: only the source holds an item of two lines.
                    issues += text.drop(1)
                    blocks += Block(kind, inline(text.joinToString("\n")), level)
                    continue
                }
                val paragraph = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank() && (paragraph.isEmpty() || !opens(lines[i]))) {
                    val text = lines[i]
                    if (paragraph.isNotEmpty() && TABLE_RULE.matches(text) && '|' in paragraph.last()) issues += paragraph.last().trim()
                    if (REFERENCE.containsMatchIn(text)) issues += text.trim()
                    paragraph += text.trim()
                    i++
                }
                blocks += Block(Kind.PARAGRAPH, inline(paragraph.joinToString("\n")))
            }
            doc = normalize(Doc(blocks))
        }

        private fun closes(line: String, size: Int): Boolean {
            val trimmed = line.trim()
            return line.length - line.trimStart().length <= 3 && trimmed.length >= size && trimmed.all { it == '`' }
        }

        /** Whether [line] starts a block that ends a paragraph. */
        private fun opens(line: String): Boolean =
            FENCE.matches(line) || RULE.matches(line) || QUOTE.matches(line) || ITEM.matches(line) ||
                HEADING.matchEntire(line)?.let { it.groupValues[1].length <= 3 } == true

        private fun inline(text: String): List<Run> {
            text.lineSequence().filter { HTML.containsMatchIn(it.replace(ESCAPED, "").replace(CODE_SPAN, "")) }.forEach { issues += it.trim() }
            text.lineSequence().filter { ENCODED_BREAK.containsMatchIn(it) }.forEach { issues += it.trim() }
            return Inline(text, issues).runs
        }
    }

    private interface Token

    private class Atom(val text: String, val code: Boolean = false, val url: String? = null, val styles: MutableSet<Style> = mutableSetOf()) : Token

    private class Delimiter(val char: Char, var count: Int, val opens: Boolean, val closes: Boolean) : Token {
        val size = count
        /** The fewest characters a match takes: `~~` goes in pairs, `*` and `_` alone. */
        val least get() = if (char == '~') 2 else 1
    }

    /** One block's inline text as runs: escapes, entities, code spans, links, then `*`, `**`, `_` and `~~` matched as CommonMark does. */
    private class Inline(private val s: String, private val issues: MutableList<String>, private val links: Boolean = true) {
        // Where each `[` and `(` closes, and the next whitespace, each found in one pass: a scan from every unmatched one was quadratic.
        private val brackets: IntArray by lazy { matches('[', ']') }
        private val parens: IntArray by lazy { matches('(', ')') }
        private val spaces: IntArray by lazy {
            IntArray(s.length + 1).also { for (j in s.length downTo 0) it[j] = if (j == s.length || s[j].isWhitespace()) j else it[j + 1] }
        }
        /**
         * Where each whole run of backticks starts, by its length, in order: a scan from every opening run was cubic on runs
         * of growing length (review of the 3b-1 fixes, round 3, 5). An escape does not end a code span, so it counts none.
         */
        private val ticks: Map<Int, IntArray> by lazy {
            val starts = HashMap<Int, MutableList<Int>>()
            var i = 0
            while (i < s.length) {
                if (s[i] != '`') { i++; continue }
                val size = run(i, '`')
                starts.getOrPut(size) { mutableListOf() } += i
                i += size
            }
            starts.mapValues { it.value.toIntArray() }
        }
        val runs: List<Run>

        init {
            val tokens = tokens()
            val styles = emphasis(tokens)
            val open = IntArray(styles.size)
            runs = tokens.indices.mapNotNull { k ->
                for (x in styles.indices) open[x] += styles[x][k]
                val added = styles.indices.filter { open[it] > 0 }.mapTo(mutableSetOf()) { Style.entries[it] }
                when (val token = tokens[k]) {
                    is Atom -> Run(token.text, token.styles + added + listOfNotNull(Style.CODE.takeIf { token.code }), token.url)
                    is Delimiter -> if (token.count == 0) null else Run(token.char.toString().repeat(token.count), added)
                    else -> null
                }
            }
        }

        /** Where each [open] closes at its [close], -1 when it does not. */
        private fun matches(open: Char, close: Char): IntArray {
            val out = IntArray(s.length) { -1 }
            val stack = ArrayDeque<Int>()
            var i = 0
            while (i < s.length) {
                when (s[i]) {
                    '\\' -> i++
                    open -> stack.addLast(i)
                    close -> stack.removeLastOrNull()?.let { out[it] = i }
                }
                i++
            }
            return out
        }

        private fun tokens(): MutableList<Token> {
            val out = mutableListOf<Token>()
            val text = StringBuilder()
            fun flush() {
                if (text.isNotEmpty()) out += Atom(text.toString())
                text.clear()
            }
            var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '\\' && i + 1 < s.length && s[i + 1] == '\n' -> { text.append('\n'); i += 2 }
                    c == '\\' && i + 1 < s.length && s[i + 1] in ESCAPABLE -> { text.append(s[i + 1]); i += 2 }
                    c == '`' -> {
                        val size = run(i, '`')
                        val end = closing(i + size, size)
                        if (end < 0) { text.append(s, i, i + size); i += size } else {
                            flush()
                            var code = s.substring(i + size, end).replace('\n', ' ')
                            if (code.length >= 2 && code.startsWith(' ') && code.endsWith(' ') && code.isNotBlank()) code = code.substring(1, code.length - 1)
                            out += Atom(code, code = true)
                            i = end + size
                        }
                    }
                    c == '&' -> {
                        val entity = ENTITY.matchAt(s, i)
                        if (entity == null) { text.append(c); i++ } else {
                            text.append(decode(entity.value))
                            i += entity.value.length
                        }
                    }
                    (c == '[' || c == '!' && s.getOrNull(i + 1) == '[') && links -> {
                        val end = link(i, out, ::flush)
                        if (end < 0) { text.append(c); i++ } else i = end
                    }
                    c == '*' || c == '_' || c == '~' -> {
                        val size = run(i, c)
                        val before = if (i == 0) ' '.code else s.codePointBefore(i)
                        val after = if (i + size >= s.length) ' '.code else s.codePointAt(i + size)
                        val left = !space(after) && (!punctuation(after) || space(before) || punctuation(before))
                        val right = !space(before) && (!punctuation(before) || space(after) || punctuation(after))
                        if (c == '~' && size != 2) text.append(s, i, i + size) else {
                            flush()
                            out += if (c == '_') {
                                Delimiter(c, size, left && (!right || punctuation(before)), right && (!left || punctuation(after)))
                            } else {
                                Delimiter(c, size, left, right)
                            }
                        }
                        i += size
                    }
                    else -> { text.append(c); i++ }
                }
            }
            flush()
            return out
        }

        private fun run(at: Int, c: Char): Int {
            var end = at
            while (end < s.length && s[end] == c) end++
            return end - at
        }

        /** Where a run of exactly [size] backticks starts from [from], or -1. */
        private fun closing(from: Int, size: Int): Int {
            val starts = ticks[size] ?: return -1
            val at = starts.binarySearch(from).let { if (it < 0) -it - 1 else it }
            return starts.getOrElse(at) { -1 }
        }

        /** A link or an image (a link labelled with its alt text) at [at]: the index after it, or -1 when there is none. */
        private fun link(at: Int, out: MutableList<Token>, flush: () -> Unit): Int {
            val image = s[at] == '!'
            val open = if (image) at + 1 else at
            val close = brackets[open]
            if (close < 0 || s.getOrNull(close + 1) != '(') return -1
            val j = parens[close + 1]
            // The scheme alone first: a target unescaped whole for every failed link was quadratic inside nested ones.
            if (j < 0 || spaces[close + 2] < j || !allowed(unescape(close + 2, j, 8))) return -1
            val url = unescape(close + 2, j)
            val label = s.substring(open + 1, close)
            flush()
            if (image) {
                issues += s.substring(at, j + 1)
                out += Atom(Inline(label, issues, links = false).runs.joinToString("") { it.text }.ifEmpty { url.toString() }, url = url.toString())
            } else {
                Inline(label, issues, links = false).runs.forEach { out += Atom(it.text, Style.CODE in it.styles, url.toString(), (it.styles - Style.CODE).toMutableSet()) }
            }
            return j + 1
        }

        /** The text from [from] to [to] with its backslash escapes resolved, at most [limit] characters of it. */
        private fun unescape(from: Int, to: Int, limit: Int = Int.MAX_VALUE): String {
            val out = StringBuilder()
            var j = from
            while (j < to && out.length < limit) {
                if (s[j] == '\\' && j + 1 < to && s[j + 1] in ESCAPABLE) j++
                out.append(s[j++])
            }
            return out.toString()
        }

        private fun decode(entity: String): String {
            val name = entity.substring(1, entity.length - 1)
            NAMED[name]?.let { return it }
            val code = if (name[1] == 'x' || name[1] == 'X') name.substring(2).toIntOrNull(16) else name.substring(1).toIntOrNull()
            return if (code == null || code == 0 || !Character.isValidCodePoint(code) || code in 0xD800..0xDFFF) "\uFFFD" else String(Character.toChars(code))
        }

        /**
         * Pairs the delimiters as CommonMark's "process emphasis" does, in linear time: a chain of the delimiters still
         * open, and per kind of closer the point below which no opener can be found again. Returns, per style, +1 where
         * it starts and -1 where it ends; a delimiter left with characters stays literal text.
         */
        private fun emphasis(tokens: List<Token>): Array<IntArray> {
            val styles = Array(3) { IntArray(tokens.size + 1) } // BOLD, ITALIC, STRIKE
            val prev = IntArray(tokens.size) { -1 }
            val next = IntArray(tokens.size) { -1 }
            var first = -1
            var last = -1
            tokens.forEachIndexed { k, token ->
                if (token !is Delimiter) return@forEachIndexed
                if (last < 0) first = k else next[last] = k
                prev[k] = last
                last = k
            }
            fun unlink(k: Int) {
                if (prev[k] >= 0) next[prev[k]] = next[k]
                if (next[k] >= 0) prev[next[k]] = prev[k]
            }
            val bottoms = HashMap<Int, Int>()
            var c = first
            while (c >= 0) {
                val closer = tokens[c] as Delimiter
                if (!closer.closes || closer.count < closer.least) { c = next[c]; continue }
                val kind = (closer.char.code * 2 + if (closer.opens) 1 else 0) * 3 + closer.size % 3
                val bottom = bottoms[kind] ?: -1
                var o = prev[c]
                while (o > bottom) {
                    val opener = tokens[o] as Delimiter
                    if (opener.char == closer.char && opener.opens && opener.count >= opener.least && !thirds(opener, closer)) break
                    o = prev[o]
                }
                if (o <= bottom) {
                    bottoms[kind] = prev[c]
                    val after = next[c]
                    if (!closer.opens) unlink(c)
                    c = after
                    continue
                }
                val opener = tokens[o] as Delimiter
                val used = if (closer.char == '_') 1 else minOf(2, opener.count, closer.count)
                val style = when {
                    closer.char == '~' -> Style.STRIKE
                    closer.char == '*' && used == 2 -> Style.BOLD
                    else -> Style.ITALIC
                }
                styles[style.ordinal][o + 1]++
                styles[style.ordinal][c]--
                // The delimiters inside are literal now.
                next[o] = c
                prev[c] = o
                opener.count -= used
                closer.count -= used
                if (opener.count == 0) unlink(o)
                if (closer.count == 0) {
                    val after = next[c]
                    unlink(c)
                    c = after
                }
            }
            return styles
        }

        /** CommonMark's rule of three: `*a**b` does not pair a run that may both open and close with one making a multiple of 3. */
        private fun thirds(opener: Delimiter, closer: Delimiter) = opener.char == '*' && (opener.closes || closer.opens) &&
            (opener.size + closer.size) % 3 == 0 && !(opener.size % 3 == 0 && closer.size % 3 == 0)
    }

    /** Markdown for a canonical [doc] with [italic] as the italic marker: markers only where they parse back, every metacharacter of the text escaped. */
    private class Writer(doc: Doc, private val italic: String) {
        val text: String

        init {
            val out = StringBuilder()
            val numbers = numbers(doc.blocks)
            var width = 2 // the width of the first level's marker
            doc.blocks.forEachIndexed { i, block ->
                val before = doc.blocks.getOrNull(i - 1)
                if (i > 0) out.append(if (block.kind.item && before?.kind?.item == true) "\n" else "\n\n")
                when (block.kind) {
                    Kind.PARAGRAPH -> out.append(inline(block.runs, ""))
                    Kind.H1, Kind.H2, Kind.H3 -> out.append("#".repeat(block.kind.ordinal - Kind.H1.ordinal + 1)).append(' ').append(inline(block.runs, ""))
                    Kind.QUOTE -> out.append("> ").append(inline(block.runs, "> "))
                    Kind.BULLET, Kind.NUMBERED -> {
                        val marker = if (block.kind == Kind.BULLET) "-" else "${numbers[i]}."
                        val indent = if (block.level == 2) " ".repeat(width) else ""
                        if (block.level == 1) width = marker.length + 1
                        out.append(indent).append(marker).append(' ').append(inline(block.runs, " ".repeat(indent.length + marker.length + 1)))
                    }
                    Kind.CODE -> {
                        val fence = "`".repeat(maxOf(3, longest(block.text) + 1))
                        out.append(fence).append('\n').append(block.text).append('\n').append(fence)
                    }
                    Kind.RULE -> out.append("---")
                }
            }
            text = out.toString()
        }

        private fun longest(text: String): Int = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0

        /**
         * The runs with their markers, each line after a break led by [prefix]. Markers stay open across a break.
         * A styled stretch whose edge is punctuation next to a letter does not parse back (CommonMark flanking); the
         * editor refuses such a style before it changes the document.
         */
        private fun inline(runs: List<Run>, prefix: String): String {
            val pieces = runs.flatMap { run -> Regex("\n|[^\n]+").findAll(run.text).map { run.copy(text = it.value) }.toList() }
            val out = StringBuilder()
            val open = mutableListOf<Any>() // a Style, or the url of a link
            var lineStart = true
            fun wanted(piece: Run): Set<Any> = (piece.styles - Style.CODE) + listOfNotNull(piece.url)
            pieces.forEachIndexed { index, piece ->
                val wants = wanted(piece)
                var keep = 0
                while (keep < open.size && open[keep] in wants) keep++
                while (open.size > keep) out.append(closer(open.removeAt(open.lastIndex)))
                // The longest-lasting marker opens first, so that it encloses the others.
                val missing = wants.filter { it !in open }.sortedByDescending { mark ->
                    var end = index
                    while (end < pieces.size && mark in wanted(pieces[end])) end++
                    end * 2 + if (mark is String) 1 else 0
                }
                for (mark in missing) {
                    if (mark is String && out.endsWith('!')) out.insert(out.length - 1, '\\')
                    out.append(opener(mark))
                    open += mark
                    lineStart = false
                }
                when {
                    piece.text == "\n" -> { out.append("\\\n").append(prefix); lineStart = true }
                    Style.CODE in piece.styles -> { out.append(code(piece.text)); lineStart = false }
                    else -> { out.append(escaped(piece.text, lineStart)); lineStart = false }
                }
            }
            while (open.isNotEmpty()) out.append(closer(open.removeAt(open.lastIndex)))
            return out.toString()
        }

        private fun opener(mark: Any) = when (mark) {
            Style.BOLD -> "**"
            Style.ITALIC -> italic
            Style.STRIKE -> "~~"
            else -> "["
        }

        private fun closer(mark: Any) = when (mark) {
            Style.BOLD -> "**"
            Style.ITALIC -> italic
            Style.STRIKE -> "~~"
            else -> "](" + (mark as String).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)") + ")"
        }

        private fun code(text: String): String {
            val fence = "`".repeat(longest(text) + 1)
            val pad = text.startsWith('`') || text.endsWith('`') || text.length >= 2 && text.startsWith(' ') && text.endsWith(' ') && text.isNotBlank()
            return if (pad) "$fence $text $fence" else "$fence$text$fence"
        }

        private fun escaped(text: String, lineStart: Boolean): String {
            val out = StringBuilder()
            text.forEachIndexed { i, c ->
                when {
                    c in "\\*_~`[]<" -> out.append('\\').append(c)
                    c == '&' && ENTITY.matchesAt(text, i) -> out.append("\\&")
                    else -> out.append(c)
                }
            }
            if (lineStart) {
                if (out.isNotEmpty() && out[0] in "#>-+") out.insert(0, '\\')
                Regex("^\\d+(?=[.)])").find(out)?.let { out.insert(it.range.last + 1, '\\') }
            }
            return out.toString()
        }
    }
}
