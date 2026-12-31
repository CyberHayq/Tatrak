package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.chatlist.trackTouch
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.launch

/** The tab row's indicator line, for tests. */
internal const val TAB_INDICATOR_TAG = "tatrak_folder_tab_indicator"

/** Material's own padding on each side of a tab's text. */
private val TAB_TEXT_PADDING = 16.dp

/**
 * Telegram's FilterTabsView: tabs that fit share the leftover width equally, so few tabs fill the row; too many scroll.
 * [natural] draws a tab at its own width, only to be measured; [tab] puts its modifier on the label, which widens it.
 * Both may be asked for a tab that has just gone: new content reaches the row's old tabs before it is measured again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FillingTabRow(
    count: Int,
    selectedIndex: Int,
    /** Where the indicator is, between two tabs while a finger drags the pages. */
    position: () -> Float,
    scrollState: ScrollState,
    /** [0] is true while a finger that went down on the row is held. */
    touched: BooleanArray,
    containerColor: Color,
    edgePadding: Dp,
    /** How much shorter than its tab's own width the indicator is on each side. */
    indicatorInset: Dp,
    natural: @Composable (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    divider: @Composable () -> Unit = {},
    tab: @Composable (index: Int, widen: Modifier) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary

    /** The row, each tab widened by [extra] px around its label. */
    @Composable
    fun Tabs(extra: Int) =
        PrimaryScrollableTabRow(
            selectedTabIndex = selectedIndex,
            scrollState = scrollState,
            containerColor = containerColor,
            contentColor = accent,
            edgePadding = edgePadding,
            minTabWidth = 0.dp,
            divider = divider,
            indicator = {
                Box(
                    Modifier.tabIndicatorLayout { measurable, constraints, positions ->
                        if (positions.isEmpty()) return@tabIndicatorLayout layout(0, 0) {}
                        val at = position().coerceIn(0f, (positions.size - 1).toFloat())
                        val from = positions[at.toInt()]
                        val to = positions.getOrElse(at.toInt() + 1) { from }
                        val fraction = at - at.toInt()
                        val inset = indicatorInset.roundToPx()
                        // under the label, not the extra width, like Telegram's
                        val width = (lerp(from.width, to.width, fraction).roundToPx() - extra - 2 * inset).coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        // Material3 1.4 sizes this box to the selected tab's content and places it at
                        // max(0, (that tab's width - box width) / 2): take that offset back out
                        val selected = positions[selectedIndex.coerceIn(positions.indices)]
                        val rowX = maxOf(0, (selected.width.roundToPx() - constraints.maxWidth) / 2)
                        layout(constraints.maxWidth, placeable.height) {
                            placeable.placeRelative(lerp(from.left, to.left, fraction).roundToPx() + extra / 2 + inset - rowX, 0)
                        }
                    }
                        .testTag(TAB_INDICATOR_TAG)
                        .height(3.dp)
                        .background(accent, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                )
            },
        ) {
            repeat(count) { index ->
                tab(
                    index,
                    Modifier.layout { measurable, c ->
                        val p = measurable.measure(c)
                        layout(p.width + extra, p.height) { p.place(extra / 2, 0) }
                    },
                )
            }
        }

    SubcomposeLayout(
        // before the menu's and the main tabs' drags decide (they read [touched])
        modifier.trackTouch(touched)
    ) { constraints ->
        val own = subcompose("natural") { repeat(count) { Box(Modifier.clearAndSetSemantics {}) { natural(it) } } }.sumOf { it.maxIntrinsicWidth(constraints.maxHeight) }
        val free = if (constraints.hasBoundedWidth) constraints.maxWidth - 2 * edgePadding.roundToPx() - own else 0
        val extra = (free / count).coerceAtLeast(0)
        val row = subcompose("row") { Tabs(extra) }.map { it.measure(constraints) }
        layout(row.maxOf { it.width }, row.maxOf { it.height }) { row.forEach { it.place(0, 0) } }
    }
}

/** The text tabs over [pager]'s pages, one of [labels] each; a tap scrolls it there. */
@Composable
internal fun PagerTabRow(
    labels: List<Int>,
    pager: PagerState,
    scrollState: ScrollState,
    touched: BooleanArray,
    containerColor: Color,
    modifier: Modifier = Modifier,
    divider: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleSmall
    FillingTabRow(
        count = labels.size,
        selectedIndex = pager.currentPage,
        position = { pager.currentPage + pager.currentPageOffsetFraction },
        scrollState = scrollState,
        touched = touched,
        containerColor = containerColor,
        edgePadding = 0.dp,
        indicatorInset = TAB_TEXT_PADDING,
        natural = {
            val text = measurer.measure(stringResource(labels[it]), style, maxLines = 1).size.width
            Spacer(Modifier.width(with(LocalDensity.current) { text.toDp() } + TAB_TEXT_PADDING * 2))
        },
        modifier = modifier,
        divider = divider,
    ) { index, widen ->
        Tab(
            selected = index == pager.currentPage,
            onClick = { scope.launch { pager.animateScrollToPage(index) } },
            text = { Text(stringResource(labels[index]), widen, style = style, maxLines = 1) },
            selectedContentColor = MaterialTheme.colorScheme.primary,
            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
