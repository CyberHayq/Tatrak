package am.cyberhayq.chat.ui.settings

import am.cyberhayq.chat.ui.common.EmptyText
import am.cyberhayq.chat.ui.common.listBottom
import am.cyberhayq.chat.ui.common.ScrollToTopOn
import am.cyberhayq.chat.ui.common.listPadding
import am.cyberhayq.chat.ui.theme.groupedBackground
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R
import java.lang.Character.UnicodeScript
import java.text.Normalizer
import kotlinx.coroutines.delay

/**
 * The page argument naming the row a search result opens it at: the preference's key (its title without one), on Appearance
 * the row's title resource as text. Taken out once the row is shown.
 */
const val SettingsSearchTarget = "tatrak_search_target"

/** How far from the top a found row lands: Telegram's 60 dp (`RecyclerListView.highlightRow`'s callers). */
internal val SearchTargetTop = 60.dp

/**
 * One thing the settings search finds: a row of the settings home, or of a page. [path] is where the row lives
 * ("Privacy", "Interface › Chat bubbles"), null for the home's own; [icon] and [tint] are its page's tile.
 */
@Immutable
class SettingsSearchEntry(
    title: String,
    summary: String?,
    val path: String?,
    val icon: Int,
    val tint: Color,
    val open: () -> Unit,
) {
    val title = nfc(title)
    val summary = summary?.let(::nfc)
}

/** Where the query's words stand in the title and, those not found there, in the description. */
@Immutable class SettingsSearchHit(val entry: SettingsSearchEntry, val inTitle: List<IntRange>, val inSummary: List<IntRange>)

/**
 * Telegram's settings search: every word of [query] must start a word, in any order, case (and ё / е) ignored. Telegram
 * looks at titles only; here a word may stand in the description too, and those hits come after all the title ones.
 */
fun settingsSearch(entries: List<SettingsSearchEntry>, query: String): List<SettingsSearchHit> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return entries.mapNotNull { hit(it, words) }.sortedBy { hit ->
        when {
            hit.inSummary.isNotEmpty() -> 2
            hit.inTitle.any { it.first == 0 } -> 0
            else -> 1
        }
    }
}

private fun hit(entry: SettingsSearchEntry, words: List<String>): SettingsSearchHit? {
    val inTitle = mutableListOf<IntRange>()
    val inSummary = mutableListOf<IntRange>()
    for (word in words) {
        val title = wordStart(entry.title, word)
        if (title != null) inTitle += title else inSummary += entry.summary?.let { wordStart(it, word) } ?: return null
    }
    return SettingsSearchHit(entry, inTitle, inSummary)
}

/** Where [word] starts a word of [text]; in a script written without spaces (Chinese, Thai, …) it may stand anywhere. */
private fun wordStart(text: String, word: String): IntRange? {
    val anywhere = UnicodeScript.of(word.codePointAt(0)) in Unspaced
    val (letters, places) = letters(text)
    val (sought) = letters(nfc(word))
    val start = letters.indices.firstOrNull { i -> (anywhere || i == 0 || !letters[i - 1].isLetterOrDigit()) && letters.startsWith(sought, i) }
    return start?.let { places[it]..places[it + sought.length - 1] }
}

/** [text] without case, ё as е and Armenian և as its two letters (ԵՒ in capitals), and where each letter stands in [text]. */
private fun letters(text: String): Pair<String, List<Int>> {
    val places = mutableListOf<Int>()
    val letters = buildString {
        text.forEachIndexed { i, c ->
            // both ways, as equals(ignoreCase) compares
            val letter = when (val small = c.uppercaseChar().lowercaseChar()) { 'ё' -> "е"; 'և' -> "եւ"; else -> small.toString() }
            append(letter)
            repeat(letter.length) { places += i }
        }
    }
    return letters to places
}

/** One character for a letter with its accents, however the translation or the keyboard writes it. */
private fun nfc(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC)

private val Unspaced =
    setOf(
        UnicodeScript.HAN,
        UnicodeScript.HIRAGANA,
        UnicodeScript.KATAKANA,
        UnicodeScript.THAI,
        UnicodeScript.LAO,
        UnicodeScript.KHMER,
        UnicodeScript.MYANMAR,
    )

/**
 * The settings list [home], or what [query] finds: null is no search, an empty one still shows the list. [index] is built
 * from [sections] when the search opens, and again when they are re-read (on resume): what a page hides may have changed.
 */
@Composable
internal fun SettingsSearchable(
    query: String?,
    sections: List<List<SettingsRow>>,
    index: (List<List<SettingsRow>>) -> List<SettingsSearchEntry>,
    top: Dp = 0.dp,
    /** As [ScrollToTopOn]'s signal, for the results. */
    scrollToTop: Int = 0,
    home: @Composable () -> Unit,
) {
    val entries = remember(sections, query == null) { if (query == null) emptyList() else index(sections) }
    if (query.isNullOrBlank()) home() else SettingsSearchResults(entries, query, top, scrollToTop)
}

@Composable
private fun SettingsSearchResults(entries: List<SettingsSearchEntry>, query: String, top: Dp, scrollToTop: Int) {
    val hits = remember(entries, query) { settingsSearch(entries, query) }
    // from the top for another query, where it was after a page
    val list = rememberSaveable(query, saver = LazyListState.Saver) { LazyListState() }
    ScrollToTopOn(scrollToTop, list)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        LazyColumn(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.groupedBackground).listBottom().imePadding(),
            state = list,
            contentPadding = listPadding(top),
        ) {
            if (hits.isEmpty()) item { EmptyText(stringResource(R.string.tatrak_new_chat_nothing_found)) }
            itemsIndexed(hits) { i, hit -> HitRow(hit, divider = i != hits.lastIndex) }
        }
    }
}

/** At least Telegram's 64 dp (`SettingsSearchCell`): the title over the path, and the description when it is what matched. */
@Composable
private fun HitRow(hit: SettingsSearchHit, divider: Boolean) {
    val entry = hit.entry
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clickable(role = Role.Button, onClick = entry.open)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(entry.tint)) {
                Icon(painterResource(entry.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(marked(entry.title, hit.inTitle, accent), fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (entry.path != null) Text(entry.path, fontSize = 13.sp, lineHeight = SettingsSummaryLineHeight, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (entry.summary != null && hit.inSummary.isNotEmpty()) {
                    Text(marked(entry.summary, hit.inSummary, accent), fontSize = 13.sp, lineHeight = SettingsSummaryLineHeight, color = muted)
                }
            }
        }
        if (divider) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private fun marked(text: String, ranges: List<IntRange>, color: Color): AnnotatedString = buildAnnotatedString {
    append(text)
    for (range in ranges) addStyle(SpanStyle(color = color), range.first, range.last + 1)
}

/** The row of a Compose page (Appearance) a search result opened it at, by its [title]; [reveal] scrolls to it. */
internal class SearchTarget(val title: Int?, val reveal: suspend (LayoutCoordinates) -> Unit, val shown: () -> Unit)

internal val LocalSearchTarget = compositionLocalOf { SearchTarget(null, {}, {}) }

/** Marks the row or heading with [title] as one a search result can open the page at. */
@Composable
internal fun Modifier.searchTarget(title: Int): Modifier {
    val target = LocalSearchTarget.current
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onPlaced { place[0] = it }.searchFlash(target.title == title) {
        target.shown()
        place[0]?.let { target.reveal(it) }
    }
}

/**
 * Lights the row a search result opened its page at, once: 700 ms, as Telegram's `highlightRow`, then it fades. [shown] runs
 * once the row is laid out. Goes after the row's own background, which would cover it.
 */
@Composable
internal fun Modifier.searchFlash(target: Boolean, shown: suspend () -> Unit): Modifier {
    var lit by remember { mutableStateOf(target) }
    val light = remember { Animatable(0f) }
    if (!lit) return this
    LaunchedEffect(Unit) {
        withFrameNanos {}
        shown()
        light.animateTo(1f, tween(200))
        delay(500)
        light.animateTo(0f, tween(300))
        lit = false
    }
    val color = MaterialTheme.colorScheme.primary
    return drawBehind { drawRect(color, alpha = 0.2f * light.value) }
}
