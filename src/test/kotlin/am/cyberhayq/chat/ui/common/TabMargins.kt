package am.cyberhayq.chat.ui.common

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertTrue

/** The labels of the [first] and the [last] tab are as far from the two sides: the tabs fill their row. */
internal fun ComposeTestRule.assertTabsFillTheRow(first: String, last: String) {
    fun label(text: String): SemanticsNodeInteraction = onNode(hasText(text) and hasAnyAncestor(isSelectable()), useUnmergedTree = true)
    val root = onRoot().fetchSemanticsNode().boundsInRoot
    val left = label(first).fetchSemanticsNode().boundsInRoot.left - root.left
    val right = root.right - label(last).fetchSemanticsNode().boundsInRoot.right
    // give or take a rounding pixel per tab
    assertTrue("left $left px, right $right px", kotlin.math.abs(left - right) <= 5)
}
