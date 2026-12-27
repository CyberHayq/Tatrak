package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.theme.contrast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue

internal val SemanticsNodeInteraction.center: Offset
    get() = fetchSemanticsNode().boundsInRoot.center

/**
 * The glyph in the [side] square around [center] is white on a fill that carries it: the fill (the commonest colour there) reaches
 * 3:1 with white, white is drawn, and nothing is darker than the fill. Returns the fill.
 */
internal fun ComposeContentTestRule.assertWhiteGlyph(what: String, center: Offset, side: Dp = 22.dp): Color {
    val half = with(density) { side.toPx() / 2 }
    val pixels = onRoot().captureToImage().toPixelMap()
    val seen = mutableMapOf<Color, Int>()
    for (y in (center.y - half).toInt()..(center.y + half).toInt()) {
        for (x in (center.x - half).toInt()..(center.x + half).toInt()) seen.merge(pixels[x, y], 1, Int::plus)
    }
    val fill = seen.maxBy { it.value }.key
    val darkest = seen.keys.minBy { it.luminance() }
    val found = "$what: fill ${fill.hex()}, white on it ${"%.2f".format(contrast(fill, Color.White))}:1, darkest ${darkest.hex()}"
    assertTrue("no white glyph, $found", seen.keys.any { it.luminance() > 0.97f })
    assertTrue("a dark glyph, $found", darkest.luminance() >= fill.luminance() - 0.02f)
    assertTrue("too light a fill, $found", contrast(fill, Color.White) >= 2.98f)
    return fill
}

private fun Color.hex() = "%02X%02X%02X".format((red * 255 + 0.5f).toInt(), (green * 255 + 0.5f).toInt(), (blue * 255 + 0.5f).toInt())
