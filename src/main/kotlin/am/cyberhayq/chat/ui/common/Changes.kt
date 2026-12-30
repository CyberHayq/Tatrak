package am.cyberhayq.chat.ui.common

import androidx.compose.animation.togetherWith
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * Crossfades [content] between two [value]s. For rows of a long list: until the first change it costs one `remember`, no
 * transition, so scrolling pays nothing for it.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun <T> ChangeFade(value: T, millis: Int, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val first = remember { value }
    if (!hasChanged(value)) {
        content(value)
        return
    }
    val state = remember { MutableTransitionState(first) }
    state.targetState = value
    rememberTransition(state, "change").Crossfade(modifier, tween(millis)) { Box(modifier.inertWhile(it != value)) { content(it) } }
}

/** [on] as 0 or 1, moving between them when it changes; until the first change it costs what [ChangeFade] does. */
@Composable
internal fun changeProgress(on: Boolean, millis: Int): () -> Float {
    val first = remember { on }
    if (!hasChanged(on)) return if (on) Full else None
    val progress = remember { Animatable(if (first) 1f else 0f) }
    LaunchedEffect(on) { progress.animateTo(if (on) 1f else 0f, tween(millis)) }
    return remember { { progress.value } }
}

private val Full = { 1f }
private val None = { 0f }

/** [content] that grows in and shrinks out when [visible] changes; until the first change it costs what [ChangeFade] does. */
@Composable
internal fun ChangeVisibility(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val first = remember { visible }
    if (!hasChanged(visible)) {
        if (visible) Box(modifier) { content() }
        return
    }
    val state = remember { MutableTransitionState(first) }
    state.targetState = visible
    AnimatedVisibility(
        state,
        modifier,
        fadeIn(tween(GROW_MS)) + expandVertically(tween(GROW_MS), Alignment.Top),
        fadeOut(tween(GROW_MS)) + shrinkVertically(tween(GROW_MS), Alignment.Top),
    ) {
        Box(Modifier.inertWhile(!visible)) { content() }
    }
}

/** The same for a [value] that comes and goes: while it shrinks away, [content] shows the last one. */
@Composable
internal fun <T : Any> ChangeVisibility(value: T?, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    val shown = last[0] as T?
    ChangeVisibility(value != null, modifier) { if (shown != null) content(shown) }
}

/** Telegram's bars under the title (`FragmentContextView`, the pinned message). */
private const val GROW_MS = 220

/** True from the first time [value] differs from the one it was first composed with. */
@Composable
private fun hasChanged(value: Any?): Boolean {
    val first = remember { value }
    val changed = remember { booleanArrayOf(false) }
    if (value != first) changed[0] = true
    return changed[0]
}

/** Telegram's new reaction: grows from nothing in 320 ms (`ReactionsLayoutInBubble`). */
@Composable
internal fun Modifier.popIn(): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(320, easing = EaseOutQuint)) }
    return graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        scaleX = progress.value
        scaleY = progress.value
    }
}

/** Fades in when first composed, unless [atOnce]: a picture that was still loading, a row that comes back. */
@Composable
internal fun Modifier.fadesIn(atOnce: Boolean, millis: Int = 150): Modifier {
    if (remember { atOnce }) return this
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(millis)) }
    return graphicsLayer { this.alpha = alpha.value }
}

/** A screen's bars and pages fading into each other, as Telegram's action mode (200 ms); what leaves takes no touches. */
@Composable
internal fun <T> BarFade(target: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) =
    Crossfade(target, modifier, tween(BAR_FADE_MS)) { shown -> Box(modifier.inertWhile(shown != target)) { content(shown) } }

/** [BarFade] for bars of different heights: what lies under them moves along with the fade, not at once at its end. */
@Composable
internal fun <T> SizedBarFade(target: T, content: @Composable (T) -> Unit) =
    AnimatedContent(
        target,
        transitionSpec = { fadeIn(tween(BAR_FADE_MS)) togetherWith fadeOut(tween(BAR_FADE_MS)) using SizeTransform(clip = false) { _, _ -> tween(BAR_FADE_MS) } },
        label = "bar",
    ) { shown -> Box(Modifier.inertWhile(shown != target)) { content(shown) } }

internal const val BAR_FADE_MS = 200

/**
 * Where a row of a list ordered by hand is drawn from its place, in pixels: the [held] one follows the finger's [offset], the
 * others slide to a new [index], and so does the one let go (Telegram's lists, 350 ms).
 */
@Composable
internal fun reorderShift(index: Int, rowPx: Float, held: Boolean, offset: () -> Float): () -> Float {
    val row = remember { ReorderRow(index) }
    if (held) {
        row.held = true
        row.index = index
        return offset
    }
    if (row.held || row.index != index) {
        row.shift.floatValue = (if (row.held) offset() else row.shift.floatValue) + (row.index - index) * rowPx
        row.held = false
        row.index = index
        row.moves++
    }
    LaunchedEffect(row.moves) {
        if (row.shift.floatValue != 0f) animate(row.shift.floatValue, 0f, animationSpec = tween(350, easing = EaseOutQuint)) { y, _ -> row.shift.floatValue = y }
    }
    return remember { { row.shift.floatValue } }
}

private class ReorderRow(var index: Int) {
    var held = false
    var moves = 0
    val shift = mutableFloatStateOf(0f)
}

/** What fades out ([closing]) takes no touches and TalkBack does not read it: a second tap would run its action again. */
internal fun Modifier.inertWhile(closing: Boolean): Modifier =
    if (!closing) this
    else
        clearAndSetSemantics {}.pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
        }
