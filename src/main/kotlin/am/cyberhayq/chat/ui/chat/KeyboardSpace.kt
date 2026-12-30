package am.cyberhayq.chat.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Space under the composer's content, in px from the screen bottom, when [panel] px of emoji or
 * attach panel sit just above it: the keyboard slides under the panel instead of adding to it, so
 * the composer does not jump.
 */
internal fun composerBottomPx(ime: Int, nav: Int, panel: Int): Int = maxOf(ime, nav + panel) - panel

/**
 * The keyboard is up and its inset animation has ended: Compose sets the IME animation target
 * when the animation starts and the current inset reaches it in the animation's last frame.
 */
internal fun keyboardSettled(ime: Int, target: Int, nav: Int): Boolean = target > nav && ime == target

/**
 * The composer's insets: the navigation bar at the sides, [composerBottomPx] at the bottom. Read
 * while laying out, so the keyboard animation re-lays out the composer without recomposing it.
 */
internal class ComposerInsets(
    private val ime: WindowInsets,
    private val nav: WindowInsets,
    private val panelPx: () -> Int,
) : WindowInsets {
    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = nav.getLeft(density, layoutDirection)

    override fun getTop(density: Density) = 0

    override fun getRight(density: Density, layoutDirection: LayoutDirection) = nav.getRight(density, layoutDirection)

    override fun getBottom(density: Density) = composerBottomPx(ime.getBottom(density), nav.getBottom(density), panelPx())
}

/**
 * How much of the emoji or attach panel is open, 0..1. [atOnce] is asked when [shown] changes: over the keyboard the panel
 * is simply there or gone, as the keyboard slides over it; without one it slides in Telegram's 250 ms.
 */
@Composable
internal fun panelProgress(shown: Boolean, atOnce: () -> Boolean): () -> Float {
    val progress = remember { Animatable(if (shown) 1f else 0f) }
    val target = if (shown) 1f else 0f
    val jump = remember(shown) { Snapshot.withoutReadObservation(atOnce) }
    LaunchedEffect(shown) { if (jump) progress.snapTo(target) else progress.animateTo(target, tween(250)) }
    return remember(shown, jump) { { if (jump) target else progress.value } }
}

/** Lays out only the top [progress] of the panel, so it comes up from the screen's bottom edge. */
internal fun Modifier.panelSlide(progress: () -> Float): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val panel = measurable.measure(constraints)
        layout(panel.width, (panel.height * progress()).roundToInt()) { panel.place(0, 0) }
    }

/**
 * Waits until the keyboard asked for has come up and its animation has ended. Gives up when it
 * does not start within a second (a hardware keyboard, a refused show) or does not settle.
 */
internal suspend fun awaitKeyboard(density: Density, ime: WindowInsets, target: WindowInsets, nav: WindowInsets) {
    withTimeoutOrNull(KeyboardWaitMillis) {
        snapshotFlow { target.getBottom(density) > nav.getBottom(density) }.first { it }
    } ?: return
    withTimeoutOrNull(KeyboardWaitMillis) {
        snapshotFlow { keyboardSettled(ime.getBottom(density), target.getBottom(density), nav.getBottom(density)) }.first { it }
    }
}

private const val KeyboardWaitMillis = 1000L
