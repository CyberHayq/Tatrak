package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogMarkdown.Block
import am.cyberhayq.chat.microblog.BlogMarkdown.Doc
import am.cyberhayq.chat.microblog.BlogMarkdown.Kind
import am.cyberhayq.chat.microblog.BlogMarkdown.Run
import am.cyberhayq.chat.microblog.BlogMarkdown.Style
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.ExpandPolicy
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R

/**
 * The visual editor (rich-plan Decision 6, spike 1): one field per block, the inline styles kept as the field's own style
 * ranges, and a history of its own, since the field's undo drops the ranges.
 */
internal class RichEditor(source: String, private val now: () -> Long = SystemClock::uptimeMillis) {
    val blocks = mutableStateListOf<RichBlock>()
    /** The block the block menu changes: the one last focused. */
    var focused by mutableIntStateOf(0)
    private val history = ArrayList<Step>()
    private var lastAt: Long? = null
    private var undoing = false
    private var current: Doc
    /** Where the caret was in [current]: Undo puts it back there (code review 3b-1, 10). */
    private var caret: Pair<Int, TextRange>

    init {
        load(BlogMarkdown.parse(source))
        current = doc()
        caret = position()
    }

    fun doc() = Doc(blocks.map { it.block() })

    /** The focused block and its selection. */
    fun position(): Pair<Int, TextRange> = focused to (blocks.getOrNull(focused)?.state?.selection ?: TextRange.Zero)

    /**
     * Puts the pending change on screen into the text at once: Back, a pause, a mode switch or Publish may come before the
     * next frame. False when the text refused it, which [refused] tells the author.
     */
    fun flush(write: (String) -> Boolean, refused: (Int) -> Unit = {}) = take(doc(), write, refused = refused)

    /**
     * Takes [next], a change on screen, when [write] accepts its Markdown; else the screen goes back to the last text taken.
     * Formatting the Markdown cannot hold comes off, the text and its links stay, and [refused] gets the notice that tells
     * the author why, a string resource (code review of the 3b-1 fixes, 2; round 3, 1 and 2). Changes less than
     * [GROUP_MS] apart are one step of the history.
     */
    fun take(next: Doc, write: (String) -> Boolean, position: Pair<Int, TextRange> = position(), refused: (Int) -> Unit = {}): Boolean {
        blocks.forEach { it.kept = it.state.spans() }
        if (next == current) {
            caret = position
            return true
        }
        val over = over(next)
        val held = if (over) null else held(next)
        if (held == null || !write(held.second)) {
            undoing = false
            load(current)
            restore(caret)
            refused(when {
                over -> R.string.tatrak_blog_too_many_blocks
                held == null -> R.string.tatrak_blog_change_refused
                else -> R.string.tatrak_blog_over_limit
            })
            return false
        }
        val at = now()
        if (undoing) lastAt = null else {
            if (lastAt.let { it == null || at - it >= GROUP_MS }) history += Step(current, caret)
            if (history.size > HISTORY) history.removeAt(0)
            lastAt = at
        }
        undoing = false
        current = next
        caret = position
        if (held.first != next) {
            load(held.first)
            blocks.getOrNull(position.first)?.select(position.second)
            blocks.forEach { it.kept = it.state.spans() }
            current = doc()
            refused(R.string.tatrak_blog_style_refused)
        }
        return true
    }

    /**
     * Whether [next] has more blocks than a post holds once [split] has split them at their breaks, as a paste or Enter
     * leaves them for a frame: past the last block the Markdown folds the rest into one paragraph, which changes code and
     * formatting the author did not touch (re-review 3 of the 3b-1 fixes).
     */
    private fun over(next: Doc) = next.blocks.sumOf { block ->
        val pieces = when {
            block.kind == Kind.CODE || block.kind == Kind.RULE -> return@sumOf 1
            block.kind == Kind.PARAGRAPH || block.kind == Kind.QUOTE -> block.text.split("\n\n")
            // the lines after a heading's first one are a paragraph
            block.kind.heading -> listOf(block.text.substringBefore('\n')) + block.text.substringAfter('\n', "").split("\n\n")
            else -> block.text.split("\n")
        }
        // A piece of only spaces and line breaks is an empty block, which the Markdown drops.
        pieces.count { piece -> piece.any { it != ' ' && it != '\t' && it != '\n' } }
    } > BlogMarkdown.MAX_BLOCKS

    /**
     * [next] with the formatting the Markdown cannot hold taken off, and its Markdown: off the text that changed, then
     * around it too, then off the blocks that cannot hold theirs, then off all; null when even the plain text cannot be held.
     */
    private fun held(next: Doc): Pair<Doc, String>? {
        fun changed(around: Int) = if (next.blocks.size != current.blocks.size) null else Doc(next.blocks.mapIndexed { i, block ->
            val was = current.blocks[i].text
            val now = block.text
            if (block == current.blocks[i]) return@mapIndexed block
            val prefix = was.commonPrefixWith(now).length
            val suffix = minOf(was.commonSuffixWith(now).length, minOf(was.length, now.length) - prefix)
            block.bare(prefix - around, now.length - suffix + around)
        })
        return sequenceOf(
            { next },
            { changed(0) },
            { changed(1) },
            { Doc(next.blocks.map { if (BlogMarkdown.exact(Doc(listOf(it))) == null) it.bare() else it }) },
            { Doc(next.blocks.map { it.bare() }) },
        ).mapNotNull { it() }.firstNotNullOfOrNull { doc -> BlogMarkdown.exact(doc)?.let { doc to it } }
    }

    fun undo() {
        val previous = history.removeLastOrNull() ?: return
        undoing = true
        load(previous.doc)
        restore(previous.caret)
    }

    /** Puts the caret back where it was in the text just loaded. */
    private fun restore(caret: Pair<Int, TextRange>) {
        val (index, selection) = caret
        val block = blocks.getOrNull(index) ?: return
        focused = index
        block.select(selection)
        block.focus = true
    }

    /**
     * Applies a toolbar style to the selected block, unless the Markdown cannot hold it: then the block stays as it was and
     * the result is false (code review 3b-1, 9).
     */
    fun style(block: RichBlock? = selected(), change: TextFieldState.() -> Unit): Boolean {
        val state = block?.state ?: return true
        val before = Triple(state.text.toString(), state.spans(), state.selection)
        state.change()
        if (BlogMarkdown.exact(doc()) != null) return true
        state.load(before.first, before.second, before.third)
        return false
    }

    /** Puts [doc] on screen, reusing the fields there, so the focused one keeps its focus. */
    fun load(doc: Doc) {
        // A rule takes no text: a paragraph after the last one is where the text goes on.
        val shown = doc.blocks.ifEmpty { listOf(Block(Kind.PARAGRAPH)) }.let { if (it.last().kind == Kind.RULE) it + Block(Kind.PARAGRAPH) else it }
        while (blocks.size > shown.size) blocks.removeAt(blocks.lastIndex)
        shown.forEachIndexed { i, block ->
            val field = blocks.getOrNull(i)?.takeIf { it.level == block.level } ?: RichBlock(block.kind, block.level).also {
                if (i < blocks.size) blocks[i] = it else blocks += it
            }
            field.kind = block.kind
            field.state.load(block.text, ranges(block.runs))
        }
        focused = focused.coerceAtMost(blocks.lastIndex)
    }

    /** The block whose selection the toolbar styles: the focused one, else any with a selection. */
    fun selected(): RichBlock? =
        blocks.getOrNull(focused)?.takeUnless { it.state.selection.collapsed } ?: blocks.firstOrNull { !it.state.selection.collapsed }

    fun setKind(kind: Kind) {
        val block = blocks.getOrNull(focused) ?: return
        if (kind == Kind.CODE) block.state.load(block.state.text.toString(), emptyList())
        block.kind = kind
    }

    /**
     * Enter: in a paragraph or quote one line break stays a break and a blank line starts a new block; in a list item it
     * starts the next item, or ends the list in an empty one; a heading's ends it; a code block keeps its lines.
     */
    fun split(block: RichBlock) {
        val index = blocks.indexOf(block)
        if (index < 0 || block.kind == Kind.CODE) return
        // Past the block limit the break stays: take refuses the change, and would put back a stored break to split again.
        if (over(doc())) return
        val text = block.state.text.toString()
        if (block.kind.item && text == "\n") {
            block.kind = Kind.PARAGRAPH
            return block.state.load("", emptyList())
        }
        val gap = if (block.kind == Kind.PARAGRAPH || block.kind == Kind.QUOTE) "\n\n" else "\n"
        val at = text.indexOf(gap).takeIf { it >= 0 } ?: return
        val end = at + gap.length
        val selection = block.state.selection
        val ranges = block.state.spans()
        val tail = ranges.mapNotNull { (style, range) ->
            val start = maxOf(range.start, end) - end
            val stop = range.end - end
            if (stop > start) style to TextRange(start, stop) else null
        }
        block.state.load(text.substring(0, at), ranges.mapNotNull { (style, range) ->
            if (range.start < at) style to TextRange(range.start, minOf(range.end, at)) else null
        }, TextRange(minOf(selection.start, at), minOf(selection.end, at)))
        val next = RichBlock(if (block.kind.heading) Kind.PARAGRAPH else block.kind, block.level)
        // The caret keeps its place in the text: after Enter at the start of the new block, after a paste at the paste's end.
        next.state.load(text.substring(end), tail, TextRange(maxOf(selection.start - end, 0), maxOf(selection.end - end, 0)))
        blocks.add(index + 1, next)
        if (selection.max <= at) return
        focused = index + 1
        next.focus = true
    }

    /**
     * Backspace at the start of a block: a styled block turns into a paragraph, a paragraph removes a rule before it or
     * joins the block before.
     */
    fun join(block: RichBlock): Boolean {
        val index = blocks.indexOf(block)
        if (index < 0 || block.state.selection != TextRange(0)) return false
        if (block.kind != Kind.PARAGRAPH) {
            block.kind = Kind.PARAGRAPH
            return true
        }
        val before = blocks.getOrNull(index - 1) ?: return false
        if (before.kind == Kind.RULE) {
            blocks.removeAt(index - 1)
            focused = index - 1
            block.focus = true
            return true
        }
        val offset = before.state.text.length
        val ranges = before.state.spans() + block.state.spans().map { (style, range) -> style to TextRange(range.start + offset, range.end + offset) }
        before.state.load(before.state.text.toString() + block.state.text, ranges, TextRange(offset))
        blocks.removeAt(index)
        focused = index - 1
        before.focus = true
        return true
    }

    private class Step(val doc: Doc, val caret: Pair<Int, TextRange>)

    private fun RichBlock.select(selection: TextRange) =
        state.edit { this.selection = TextRange(selection.start.coerceIn(0, length), selection.end.coerceIn(0, length)) }

    private companion object {
        const val GROUP_MS = 800L
        const val HISTORY = 100
    }
}

internal class RichBlock(kind: Kind, val level: Int) {
    val state = TextFieldState()
    var kind by mutableStateOf(kind)
    /** The ranges after the last change: an accessibility SetText of the same text drops them, and they come back. */
    var kept: List<Pair<SpanStyle, TextRange>> = emptyList()
    /** Asks for the focus once the field is on screen. */
    var focus by mutableStateOf(false)

    fun block(): Block {
        val text = state.text.toString()
        val spans = state.spans()
        val cuts = (spans.flatMap { (_, r) -> listOf(r.start, r.end) } + 0 + text.length).filter { it in 0..text.length }.distinct().sorted()
        val runs = mutableListOf<Run>()
        for ((start, end) in cuts.zipWithNext()) {
            if (end <= start) continue
            val over = spans.filter { (_, r) -> r.start <= start && r.end >= end }.map { it.first }
            val run = Run(
                text.substring(start, end),
                if (kind == Kind.CODE) emptySet() else over.mapNotNullTo(HashSet()) { s -> Inline.entries.firstOrNull { it.span == s }?.style },
                if (kind == Kind.CODE) null else over.firstNotNullOfOrNull { (it.brush as? LinkBrush)?.url },
            )
            val last = runs.lastOrNull()
            if (last != null && last.styles == run.styles && last.url == run.url) runs[runs.lastIndex] = last.copy(text = last.text + run.text) else runs += run
        }
        return Block(kind, runs, level)
    }
}

/** The block without style on the text from [from] to [to], widened so that no surrogate pair is cut; a link stays (review of the 3b-1 fixes, round 3, 1). */
private fun Block.bare(from: Int = 0, to: Int = text.length): Block {
    val text = text
    val start = from.coerceIn(0, text.length).let { if (it in 1 until text.length && text[it].isLowSurrogate()) it - 1 else it }
    val end = to.coerceIn(start, text.length).let { if (it in 1 until text.length && text[it].isLowSurrogate()) it + 1 else it }
    var at = 0
    return copy(runs = runs.flatMap { run ->
        val a = (start - at).coerceIn(0, run.text.length)
        val b = (end - at).coerceIn(a, run.text.length)
        at += run.text.length
        listOf(run.copy(text = run.text.substring(0, a)), run.copy(text = run.text.substring(a, b), styles = emptySet()), run.copy(text = run.text.substring(b))).filter { it.text.isNotEmpty() }
    })
}

/** An inline style as the field draws it; bold, italic and strikethrough go on when typed at their end, not at their start. */
private enum class Inline(val style: Style, val span: SpanStyle, val expand: ExpandPolicy, val label: Int) {
    BOLD(Style.BOLD, SpanStyle(fontWeight = FontWeight.Bold), ExpandPolicy.AtEnd, R.string.tatrak_blog_bold),
    ITALIC(Style.ITALIC, SpanStyle(fontStyle = FontStyle.Italic), ExpandPolicy.AtEnd, R.string.tatrak_blog_italic),
    STRIKE(Style.STRIKE, SpanStyle(textDecoration = TextDecoration.LineThrough), ExpandPolicy.AtEnd, R.string.tatrak_blog_strike),
    CODE(Style.CODE, SpanStyle(fontFamily = FontFamily.Monospace), ExpandPolicy.InsideOnly, R.string.tatrak_blog_code),
}

/** A link's URL rides in its style, so the field moves it with the text (spike 1: tracked ranges do not outlive an edit). */
private class LinkBrush(val url: String) : ShaderBrush() {
    override fun createShader(size: Size): Shader = LinearGradientShader(Offset.Zero, Offset(1f, 0f), listOf(LINK_COLOR, LINK_COLOR))
    override fun equals(other: Any?) = other is LinkBrush && other.url == url
    override fun hashCode() = url.hashCode()
}

private val LINK_COLOR = Color(0xFF2A7AE2)

private fun linkStyle(url: String) = SpanStyle(brush = LinkBrush(url), textDecoration = TextDecoration.Underline)

private fun SpanStyle.expand() = Inline.entries.firstOrNull { it.span == this }?.expand ?: ExpandPolicy.InsideOnly

private fun TextFieldState.spans(): List<Pair<SpanStyle, TextRange>> =
    textStyles.getSpanStyles(TextRange(0, text.length)).map { it.item to TextRange(it.start, it.end) }

/** The field's ranges for [runs]: one range per stretch of a style or of a link. */
private fun ranges(runs: List<Run>): List<Pair<SpanStyle, TextRange>> = buildList {
    for (inline in Inline.entries) stretches(runs) { inline.style in it.styles }.forEach { add(inline.span to it) }
    var start = 0
    for (run in runs) {
        val end = start + run.text.length
        val url = run.url
        val last = lastOrNull()
        if (url != null) {
            if (last != null && (last.first.brush as? LinkBrush)?.url == url && last.second.end == start) set(lastIndex, last.first to TextRange(last.second.start, end))
            else add(linkStyle(url) to TextRange(start, end))
        }
        start = end
    }
}

private fun stretches(runs: List<Run>, has: (Run) -> Boolean): List<TextRange> = buildList {
    var start = 0
    for (run in runs) {
        val end = start + run.text.length
        val last = lastOrNull()
        if (has(run)) if (last != null && last.end == start) set(lastIndex, TextRange(last.start, end)) else add(TextRange(start, end))
        start = end
    }
}

/** Replaces the text and every range: a step of the history, a draft, a split. */
private fun TextFieldState.load(text: String, ranges: List<Pair<SpanStyle, TextRange>>, selection: TextRange = TextRange(text.length)) = edit {
    replace(0, length, text)
    getSpanStyles(TextRange(0, length)).forEach { removeStyle(it) }
    ranges.forEach { (style, range) -> addStyle(style, range, style.expand()) }
    this.selection = selection
}

/** The toolbar's style over a selection: a selection all in the style loses it, else the whole selection gains it. */
private fun TextFieldState.toggle(inline: Inline) = edit {
    val sel = selection
    if (sel.collapsed) return@edit
    val same = getSpanStyles(TextRange(0, length)).map { it to it.textRange }
        .filter { (h, r) -> h.spanStyle == inline.span && r.min <= sel.max && r.max >= sel.min }
    val covered = same.any { (_, r) -> r.min <= sel.min && r.max >= sel.max }
    var start = sel.min
    var end = sel.max
    same.forEach { (h, r) ->
        removeStyle(h)
        if (covered) {
            if (r.min < sel.min) addStyle(inline.span, TextRange(r.min, sel.min), inline.expand)
            if (r.max > sel.max) addStyle(inline.span, TextRange(sel.max, r.max), inline.expand)
        } else {
            start = minOf(start, r.min)
            end = maxOf(end, r.max)
        }
    }
    if (!covered) addStyle(inline.span, TextRange(start, end), inline.expand)
}

/** A link replaces the links it overlaps; the other styles under it stay. */
private fun TextFieldState.setLink(url: String) = edit {
    val sel = selection
    if (sel.collapsed) return@edit
    getSpanStyles(TextRange(0, length)).map { it to it.textRange }
        .filter { (h, r) -> h.spanStyle.brush is LinkBrush && r.min < sel.max && r.max > sel.min }
        .forEach { (h, r) ->
            val old = h.spanStyle
            removeStyle(h)
            if (r.min < sel.min) addStyle(old, TextRange(r.min, sel.min), ExpandPolicy.InsideOnly)
            if (r.max > sel.max) addStyle(old, TextRange(sel.max, r.max), ExpandPolicy.InsideOnly)
        }
    addStyle(linkStyle(url), TextRange(sel.min, sel.max), ExpandPolicy.InsideOnly)
}

private val TRIGGERS = listOf(
    "### " to Kind.H3, "## " to Kind.H2, "# " to Kind.H1, "- " to Kind.BULLET, "* " to Kind.BULLET,
    "1. " to Kind.NUMBERED, "> " to Kind.QUOTE, "```" to Kind.CODE,
)

/**
 * Typing a block's Markdown prefix at the start of a paragraph sets its kind; a SetText of the same text keeps the ranges.
 * A change that makes the block longer than the post can be is [refused] before the field takes it.
 */
private class BlockInput(private val block: RichBlock, private val refused: () -> Unit) : InputTransformation {
    @OptIn(ExperimentalFoundationApi::class)
    override fun TextFieldBuffer.transformInput() {
        val typed = toString()
        // Where text put over the selection ends, or -1: a carriage return there is a break of its own, and the block's line
        // break after it stays.
        val end = (length - (originalText.length - originalSelection.max)).takeIf { changes.changeCount == 1 && changes.getRange(0).max == it } ?: -1
        val windows = { i: Int -> typed[i] == '\r' && typed.getOrNull(i + 1) == '\n' && i + 1 != end }
        // Past POST_BYTES UTF-16 units, a Windows line break counted as the one it becomes, the post is over its UTF-8 limit: a
        // huge paste is refused here, before the field lays it out and the editor writes and parses it, which took gigabytes for
        // 3,000,000 characters.
        val size = length - typed.indices.count(windows)
        if (size > BlogFeedCache.POST_BYTES && size > originalText.length) {
            revertAllChanges()
            refused()
            return
        }
        // A pasted Windows line break becomes the one the Markdown reads back; as it is, the whole paste would be refused.
        for (i in typed.indices.reversed()) if (typed[i] == '\r') replace(i, i + 1, if (windows(i)) "" else "\n")
        val text = asCharSequence()
        if (text.toString() == originalText.toString()) {
            if (getSpanStyles(TextRange(0, length)).isEmpty()) block.kept.forEach { (style, range) -> addStyle(style, range, style.expand()) }
            return
        }
        if (block.kind != Kind.PARAGRAPH) return
        val (prefix, kind) = TRIGGERS.firstOrNull { (p, _) ->
            text.startsWith(p) && !originalText.startsWith(p) && selection == TextRange(p.length)
        } ?: return
        delete(0, prefix.length)
        block.kind = kind
    }
}

/** The visual editor's toolbar and blocks; [write] takes the Markdown of each change, false when it refuses it. */
@Composable
internal fun RichEditorView(editor: RichEditor, enabled: Boolean, write: (String) -> Boolean) {
    val context = LocalContext.current
    val refused = { notice: Int -> Toast.makeText(context, notice, Toast.LENGTH_SHORT).show() }
    LaunchedEffect(editor) { snapshotFlow { editor.doc() to editor.position() }.collect { (doc, position) -> editor.take(doc, write, position, refused) } }
    Toolbar(editor, enabled) { refused(R.string.tatrak_blog_style_refused) }
    val label = stringResource(R.string.tatrak_blog_compose_text)
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val numbers = BlogMarkdown.numbers(editor.blocks.map { Block(it.kind, level = it.level) })
        editor.blocks.forEachIndexed { index, block ->
            key(block) { BlockField(editor, block, index, numbers[index], enabled, if (index == 0) label else null) }
        }
    }
}

@Composable
private fun BlockField(editor: RichEditor, block: RichBlock, index: Int, number: Int, enabled: Boolean, label: String?) {
    LaunchedEffect(block) {
        snapshotFlow { block.state.text.toString() to block.kind }.collect { (text, _) -> if ('\n' in text) editor.split(block) }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(block.focus) {
        if (block.focus) {
            focus.requestFocus()
            block.focus = false
        }
    }
    val colors = MaterialTheme.colorScheme
    val base = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
    val style: TextStyle = when (block.kind) {
        Kind.H1 -> MaterialTheme.typography.headlineSmall.copy(color = colors.onSurface)
        Kind.H2 -> MaterialTheme.typography.titleLarge.copy(color = colors.onSurface)
        Kind.H3 -> MaterialTheme.typography.titleMedium.copy(color = colors.onSurface)
        Kind.QUOTE -> base.copy(fontStyle = FontStyle.Italic)
        Kind.CODE -> base.copy(fontFamily = FontFamily.Monospace)
        else -> base
    }
    // A rule is a separator, not a field: text typed there would have nowhere to go (code review 3b-1, 1).
    if (block.kind == Kind.RULE) return HorizontalDivider(Modifier.padding(vertical = 8.dp))
    val context = LocalContext.current
    val input = remember(block) { BlockInput(block) { Toast.makeText(context, R.string.tatrak_blog_over_limit, Toast.LENGTH_SHORT).show() } }
    // A nested list item is drawn inside its parent.
    Row(Modifier.padding(start = if (block.kind.item && block.level > 1) 24.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (block.kind) {
            Kind.BULLET -> Text("•", style = base)
            Kind.NUMBERED -> Text("$number.", style = base)
            else -> Unit
        }
        BasicTextField(
            state = block.state,
            modifier = Modifier.weight(1f)
                .then(
                    when (block.kind) {
                        Kind.CODE -> Modifier.background(colors.surfaceVariant).padding(8.dp)
                        Kind.QUOTE -> Modifier.drawBehind { drawRect(colors.primary, size = Size(3.dp.toPx(), size.height)) }.padding(start = 11.dp)
                        else -> Modifier
                    },
                )
                .focusRequester(focus)
                .onFocusChanged { if (it.isFocused) editor.focused = index }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        event.isCtrlPressed && event.key == Key.Z -> true.also { editor.undo() }
                        event.key == Key.Backspace -> editor.join(block)
                        else -> false
                    }
                },
            enabled = enabled,
            textStyle = style,
            inputTransformation = input,
            cursorBrush = SolidColor(colors.primary),
            decorator = { inner ->
                // The first field carries the editor's label, as an outlined field would.
                if (label == null) inner() else Column {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    inner()
                }
            },
        )
    }
}

@Composable
private fun Toolbar(editor: RichEditor, enabled: Boolean, refused: () -> Unit) {
    var linking by remember { mutableStateOf<RichBlock?>(null) }
    var blockMenu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (inline in Inline.entries) {
            val name = stringResource(inline.label)
            IconButton(onClick = { if (!editor.style { toggle(inline) }) refused() }, enabled = enabled, modifier = Modifier.semantics { contentDescription = name }) {
                Text(
                    when (inline) {
                        Inline.BOLD -> "B"
                        Inline.ITALIC -> "I"
                        Inline.STRIKE -> "S"
                        Inline.CODE -> "</>"
                    },
                    style = MaterialTheme.typography.titleMedium.merge(TextStyle(fontWeight = inline.span.fontWeight, fontStyle = inline.span.fontStyle, textDecoration = inline.span.textDecoration)),
                )
            }
        }
        IconButton(onClick = { linking = editor.selected() }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_link_24dp), stringResource(R.string.tatrak_blog_link))
        }
        val undo = stringResource(R.string.tatrak_blog_undo)
        IconButton(onClick = editor::undo, enabled = enabled, modifier = Modifier.semantics { contentDescription = undo }) {
            Text("↶", style = MaterialTheme.typography.titleLarge)
        }
        Box {
            TextButton(onClick = { blockMenu = true }, enabled = enabled) { Text(stringResource(R.string.tatrak_blog_block)) }
            DropdownMenu(expanded = blockMenu, onDismissRequest = { blockMenu = false }) {
                for ((kind, name) in BLOCK_KINDS) DropdownMenuItem(text = { Text(stringResource(name)) }, onClick = {
                    blockMenu = false
                    editor.setKind(kind)
                })
            }
        }
    }
    linking?.let { block ->
        // A state-based field: a value-and-callback field in a dialog never went idle under Robolectric.
        val field = rememberTextFieldState("https://")
        val url = field.text.toString()
        AlertDialog(
            onDismissRequest = { linking = null },
            text = {
                OutlinedTextField(field, label = { Text(stringResource(R.string.tatrak_blog_link_url)) }, lineLimits = TextFieldLineLimits.SingleLine)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!editor.style(block) { setLink(url.trim()) }) refused()
                    linking = null
                }, enabled = BlogMarkdown.allowed(url.trim())) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { linking = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private val BLOCK_KINDS = listOf(
    Kind.PARAGRAPH to R.string.tatrak_blog_block_paragraph,
    Kind.H2 to R.string.tatrak_blog_block_heading,
    Kind.BULLET to R.string.tatrak_blog_block_bullet,
    Kind.NUMBERED to R.string.tatrak_blog_block_numbered,
    Kind.QUOTE to R.string.tatrak_blog_block_quote,
    Kind.CODE to R.string.tatrak_blog_block_code,
)
