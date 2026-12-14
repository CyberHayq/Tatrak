package am.cyberhayq.chat.ui

import android.view.View
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** The width of [sideNavigationBar], in pixels. */
const val SIDE_BAR = 144

/** Three-button navigation on a phone on its side: the bar stands at the right edge of [view]. */
fun sideNavigationBar(view: View) {
    ViewCompat.dispatchApplyWindowInsets(
        view,
        WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, SIDE_BAR, 0)).build(),
    )
}

/** No text lies under the [sideNavigationBar]. */
fun ComposeContentTestRule.assertNoTextUnderSideBar(where: String) {
    val edge = onRoot().fetchSemanticsNode().size.width - SIDE_BAR
    val texts = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
    assertTrue("$where: no texts", texts.size > 3)
    val under = texts.filter { it.positionInRoot.x + it.size.width > edge }.map { it.config[SemanticsProperties.Text].joinToString() }
    assertEquals(where, emptyList<String>(), under)
}
