package am.cyberhayq.chat.ui.common

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.UnplacedAwareModifierNode
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.toSize

/**
 * The photos and videos drawn on the screens now, so that the viewer grows out of the tapped one and goes back into it
 * (Telegram's `PlaceProviderObject`). Main thread only.
 */
internal object MediaPlaces {
    /** On screen: the whole picture, the part of it that is not cut off by its list, the corners in px. */
    class Place(val bounds: Rect, val visible: Rect, val radius: Float, val bitmap: Bitmap)

    private val nodes = ArrayList<MediaPlaceNode>()

    /** The one the viewer shows: not drawn in its place meanwhile. */
    var taken by mutableStateOf<String?>(null)

    /** The newest one first: a screen on top hides the ones below. */
    fun find(key: String): Place? = nodes.asReversed().firstNotNullOfOrNull { if (it.key == key) it.place() else null }

    internal fun add(node: MediaPlaceNode) { nodes += node }

    internal fun remove(node: MediaPlaceNode) { nodes -= node }
}

/** Marks a drawn picture ([bitmap]) of the message or file [key] as a place the viewer can open from. */
internal fun Modifier.mediaPlace(key: String, bitmap: Bitmap, radius: Dp): Modifier = this then MediaPlaceElement(key, bitmap, radius)

private data class MediaPlaceElement(val key: String, val bitmap: Bitmap, val radius: Dp) : ModifierNodeElement<MediaPlaceNode>() {
    override fun create() = MediaPlaceNode(key, bitmap, radius)

    override fun update(node: MediaPlaceNode) {
        node.key = key
        node.bitmap = bitmap
        node.radius = radius
    }
}

internal class MediaPlaceNode(var key: String, var bitmap: Bitmap, var radius: Dp) : Modifier.Node(), LayoutAwareModifierNode, UnplacedAwareModifierNode, DrawModifierNode {
    private var coordinates: LayoutCoordinates? = null

    override fun onAttach() = MediaPlaces.add(this)

    override fun onDetach() {
        coordinates = null
        MediaPlaces.remove(this)
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }

    /** A hidden tab stays composed, with its last coordinates. */
    override fun onUnplaced() {
        coordinates = null
    }

    fun place(): MediaPlaces.Place? {
        val at = coordinates?.takeIf { it.isAttached } ?: return null
        val bounds = Rect(at.positionOnScreen(), at.size.toSize())
        val visible = at.boundsInWindow().translate(bounds.topLeft - at.positionInWindow())
        if (visible.isEmpty) return null
        return MediaPlaces.Place(bounds, visible, with(requireDensity()) { radius.toPx() }, bitmap)
    }

    override fun ContentDrawScope.draw() {
        if (MediaPlaces.taken != key) drawContent()
    }
}
