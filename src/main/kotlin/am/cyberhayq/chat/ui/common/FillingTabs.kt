package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.chatlist.trackTouch
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** The tab row's indicator line, for tests. */
internal const val TAB_INDICATOR_TAG = "tatrak_folder_tab_indicator"

/**
 * A tab's title, the same size in every tab row. Telegram's 24 dp per tab (TAB_PADDING_WIDTH); floating: a pill near its 36 dp
 * (FILTER_TABS_HEIGHT) with 14 sp titles. [badge] follows the title.
 */
@Composable
internal fun TabLabel(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    badge: @Composable RowScope.() -> Unit = {},
) {
    val floating = LocalFloatingBars.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // the badge stays clear of the 3 dp indicator (owner, 2026-12-08: they touched)
        modifier = modifier.padding(horizontal = 12.dp, vertical = if (floating) 6.dp else 12.dp),
    ) {
        Text(
            text,
            color = animateColorAsState(if (active) MaterialTheme.colorScheme.primary else muted, tween(BAR_FADE_MS), label = "title").value,
            fontSize = if (floating) 14.sp else 15.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.sp,
            maxLines = 1,
        )
        badge()
    }
}

/** A text tab for any tab row; Material's own is taller and has another font. [widen] goes on the title. */
@Composable
internal fun TextTab(text: String, selected: Boolean, onClick: () -> Unit, widen: Modifier = Modifier, muted: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Box(Modifier.selectable(selected, role = Role.Tab, onClick = onClick), contentAlignment = Alignment.Center) {
        TabLabel(text, selected, widen, muted)
    }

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
    natural: @Composable (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    divider: @Composable () -> Unit = {},
    tab: @Composable (index: Int, widen: Modifier) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    // floating: clear of the tab pill's round ends, Telegram's listViewPaddingH
    val edgePadding = if (LocalFloatingBars.current) 11.5.dp else 8.dp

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
                        // under the label, not the extra width, like Telegram's
                        val width = (lerp(from.width, to.width, fraction).roundToPx() - extra).coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        // Material3 1.4 sizes this box to the selected tab's content and places it at
                        // max(0, (that tab's width - box width) / 2): take that offset back out
                        val selected = positions[selectedIndex.coerceIn(positions.indices)]
                        val rowX = maxOf(0, (selected.width.roundToPx() - constraints.maxWidth) / 2)
                        layout(constraints.maxWidth, placeable.height) {
                            placeable.placeRelative(lerp(from.left, to.left, fraction).roundToPx() + extra / 2 - rowX, 0)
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
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    divider: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    FillingTabRow(
        count = labels.size,
        selectedIndex = pager.currentPage,
        position = { pager.currentPage + pager.currentPageOffsetFraction },
        scrollState = scrollState,
        touched = touched,
        containerColor = containerColor,
        natural = { TabLabel(stringResource(labels[it]), active = false) },
        modifier = modifier,
        divider = divider,
    ) { index, widen ->
        TextTab(stringResource(labels[index]), index == pager.currentPage, { scope.launch { pager.animateScrollToPage(index) } }, widen, muted)
    }
}
