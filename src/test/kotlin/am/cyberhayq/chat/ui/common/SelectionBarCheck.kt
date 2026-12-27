package am.cyberhayq.chat.ui.common

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals

/**
 * The floating selection bar is one bar: the room between its [close] and [action] buttons has one colour, with no gap
 * after the first or before the second, and it is not the background's. For a dark theme with opaque bars
 * ([am.cyberhayq.chat.ui.theme.TatrakStyle.TELEGRAM]): glass and light bars blend with what is under them.
 */
internal fun ComposeContentTestRule.assertOneSelectionBar(close: String, action: String) {
    val first = onNodeWithContentDescription(close).fetchSemanticsNode().boundsInRoot
    val second = onNodeWithContentDescription(action).fetchSemanticsNode().boundsInRoot
    // the middle of the gap between two pieces of the header, from the button beside it
    val gap = with(density) { 7.dp.toPx() }
    val pixels = onRoot().captureToImage().toPixelMap()
    val y = first.center.y.toInt()
    val fill = pixels[(second.left - gap * 3).toInt(), y]
    assertNotEquals("the bar has a fill", pixels[pixels.width / 2, 0], fill)
    assertEquals("after $close", fill, pixels[(first.right + gap).toInt(), y])
    assertEquals("before $action", fill, pixels[(second.left - gap).toInt(), y])
}
