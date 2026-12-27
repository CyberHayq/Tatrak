package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogMarkdown.Kind
import am.cyberhayq.chat.microblog.BlogMarkdown.Run
import am.cyberhayq.chat.microblog.BlogMarkdown.Style
import android.text.SpannableString
import android.text.Spanned
import android.text.style.URLSpan
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import de.gultsch.common.MiniUri
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.text.FixedURLSpan

/** A post on its screen: a rich one block by block, any other as its text; links open (rich-plan Decisions 4 and 8). */
@Composable
internal fun PostBody(text: PostResult.Content, account: String?) {
    val styles = linkStyles()
    val open = linkOpener(account)
    val rich = text.rich
    if (rich == null) {
        text.body?.let { Text(linked(listOf(Run(it)), styles, open)) }
        return
    }
    val doc = parsed(rich) ?: return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val numbers = remember(doc) { BlogMarkdown.numbers(doc.blocks) }
        doc.blocks.forEachIndexed { index, block ->
            val shown = linked(block.runs, styles, open)
            when (block.kind) {
                Kind.H1 -> Text(shown, style = MaterialTheme.typography.headlineSmall)
                Kind.H2 -> Text(shown, style = MaterialTheme.typography.titleLarge)
                Kind.H3 -> Text(shown, style = MaterialTheme.typography.titleMedium)
                Kind.BULLET, Kind.NUMBERED -> Row(Modifier.padding(start = (8 + 16 * (block.level - 1)).dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (block.kind == Kind.BULLET) "•" else "${numbers[index]}.")
                    Text(shown)
                }
                Kind.QUOTE -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                    Text(shown, Modifier.padding(start = 8.dp), fontStyle = FontStyle.Italic)
                }
                Kind.CODE -> Text(
                    block.text,
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).horizontalScroll(rememberScrollState()).padding(8.dp),
                    fontFamily = FontFamily.Monospace,
                    softWrap = false,
                )
                Kind.RULE -> HorizontalDivider()
                Kind.PARAGRAPH -> Text(shown)
            }
        }
    }
}

/** A post's text on a card: what a reader sees, styled, cut at 500 code points for a Post and 200 for an Article. */
@Composable
internal fun PostPreview(text: PostResult.Content, account: String?, fontWeight: FontWeight? = null) {
    val styles = linkStyles()
    val open = linkOpener(account)
    val doc = text.rich?.let { parsed(it) ?: return }
    val shown = remember(text, styles, doc) {
        val full = doc?.let { doc ->
            val blocks = doc.blocks.filter { it.kind != Kind.RULE }
            // The same joins as BlogMarkdown.plain, so the cut counts what the reader sees.
            blocks.foldIndexed(AnnotatedString("")) { i, all, block ->
                val gap = if (i == 0) "" else if (block.kind.item && blocks[i - 1].kind.item) "\n" else "\n\n"
                all + AnnotatedString(gap) + linked(block.runs, styles, open)
            }
        } ?: linked(listOf(Run(text.body.orEmpty())), styles, open)
        val limit = if (text.article) BlogMarkdown.CARD_LENGTH else BlogMarkdown.POST_LENGTH
        if (full.text.codePointCount(0, full.length) <= limit) return@remember full
        val cut = full.text.offsetByCodePoints(0, limit)
        buildAnnotatedString {
            append(full.text.substring(0, cut))
            for (style in full.spanStyles) if (style.start < cut) addStyle(style.item, style.start, minOf(style.end, cut))
            // A link the cut clips would open a target the card no longer shows (code review of the 3b-1 fixes, 6).
            for (link in full.getLinkAnnotations(0, cut)) if (link.end <= cut) addLink(link.item as LinkAnnotation.Url, link.start, link.end)
            append("…")
        }
    }
    Text(shown, fontWeight = fontWeight)
}

/** [rich] read, off the main thread when it is large and not read yet: null until then (review of the 3b-1 fixes, round 3, 4). */
@Composable
private fun parsed(rich: String): BlogMarkdown.Doc? {
    var doc by remember(rich) { mutableStateOf(if (BlogMarkdown.large(rich)) BlogMarkdown.cached(rich) else BlogMarkdown.parse(rich)) }
    LaunchedEffect(rich) { if (doc == null) doc = BlogMarkdown.reading(true) { BlogMarkdown.parse(rich) } }
    return doc
}

@Composable
private fun linkStyles() = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))

/**
 * An xmpp: post link opens the post screen; every other link goes the chat's way (`ChatFragment.openLink`). A link asked
 * about (its text is not its target) names the target first (code review 3b-1, 13).
 */
@Composable
private fun linkOpener(account: String?): (url: String, ask: Boolean) -> Unit {
    val view = LocalView.current
    // Read at the tap: the text built with this opener outlives a change of account (code review 3b-1, 4).
    val shownAccount by rememberUpdatedState(account)
    var asking by remember { mutableStateOf<String?>(null) }
    val open = remember(view) {
        { url: String ->
            val post = (runCatching { MiniUri.asMiniUri(url) }.getOrNull() as? MiniUri.Xmpp)?.let(PostLink::parse) as? PostLink.Item
            if (post != null) PostActivity.open(view.context, post, shownAccount) else openAsChat(view, url)
        }
    }
    asking?.let { url ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(R.string.tatrak_blog_link_confirm_title)) },
            text = { Text(url) },
            confirmButton = {
                TextButton(onClick = {
                    asking = null
                    open(url)
                }) { Text(stringResource(R.string.tatrak_blog_link_open)) }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    return remember(open) { { url, ask -> if (ask) asking = url else open(url) } }
}

private fun openAsChat(view: View, url: String) {
    val text = SpannableString(url)
    text.setSpan(URLSpan(url), 0, url.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    FixedURLSpan.fix(text)
    text.getSpans(0, text.length, URLSpan::class.java).firstOrNull()?.onClick(view)
}

private fun linked(runs: List<Run>, styles: TextLinkStyles, open: (String, Boolean) -> Unit): AnnotatedString = buildAnnotatedString {
    for (run in runs) {
        val start = length
        append(run.text)
        if (run.styles.isNotEmpty()) addStyle(run.styles.fold(SpanStyle()) { all, it -> all.merge(it.span) }, start, length)
        val links = run.url?.let { listOf(run.text.indices to it) } ?: BlogMarkdown.links(run.text)
        // A bare URL shows its target; a labelled link whose label is not its target asks.
        val ask = run.url != null && run.text != run.url
        for ((range, url) in links) addLink(LinkAnnotation.Url(url, styles) { open(url, ask) }, start + range.first, start + range.last + 1)
    }
}

private val Style.span: SpanStyle get() = when (this) {
    Style.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
    Style.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
    Style.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
    Style.CODE -> SpanStyle(fontFamily = FontFamily.Monospace)
}
