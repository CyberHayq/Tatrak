package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.microblog.Blogs
import am.cyberhayq.chat.ui.chat.LocalSwipeBack
import am.cyberhayq.chat.ui.chat.SwipeBackLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalTatrakStyle
import am.cyberhayq.chat.ui.theme.TatrakStyle
import am.cyberhayq.chat.ui.theme.backdropSource
import am.cyberhayq.chat.ui.theme.rememberPreference
import android.content.Context
import androidx.preference.PreferenceManager
import am.cyberhayq.chat.ui.theme.rememberBarBackdrop
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner

/**
 * Telegram's main tabs (`MainTabsActivity`): the chat list and the screens its dock switches to, all one level.
 * [SAVED] is the one dock item without a page: it opens the chat itself, as the drawer does.
 */
enum class MainTab {
    CHATS,
    CONTACTS,
    CALLS,
    PROFILE,
    SETTINGS,
    SAVED,
    MEDIA,
    BLOGS,
    ACTIVITY,
}

/**
 * Settings → Appearance → Bottom bar: the dock's items in order, one list for the floating and the classic bar. Chats
 * and Profile are always in it; nothing stored means [DEFAULT].
 */
object DockItems {
    const val KEY = "tatrak_dock_items"
    /** Five fit a 320 dp screen with their labels shrunk. */
    const val MAX = 5
    val DEFAULT get() = listOf(MainTab.CHATS, MainTab.CONTACTS, if (Blogs.enabled) MainTab.BLOGS else MainTab.CALLS, MainTab.PROFILE)
    /** What a dock can hold: everything, but Blogs only in a build that has them. */
    val AVAILABLE get() = MainTab.entries.filter { it != MainTab.BLOGS || Blogs.enabled }
    val FIXED = setOf(MainTab.CHATS, MainTab.PROFILE)

    /** The stored order made valid: known items once each, Chats and Profile always, at most [MAX]. */
    fun parse(stored: String?): List<MainTab> {
        if (stored == null) return DEFAULT
        val items = stored.split(',').mapNotNull { name -> AVAILABLE.find { it.name == name } }.distinct()
        var room = MAX - FIXED.size
        return (items + FIXED.filter { it !in items }).filter { it in FIXED || room-- > 0 }
    }

    fun get(context: Context): List<MainTab> = parse(PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, null))

    fun set(context: Context, items: List<MainTab>) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, items.joinToString(",") { it.name }).apply()

    @Composable fun remember(): List<MainTab> = rememberPreference(KEY) { parse(it.getString(KEY, null)) }
}

/** Settings → Appearance → Bottom bar → Labels: off leaves the dock's icons alone (TalkBack still reads the names). */
object DockLabels {
    const val KEY = "tatrak_dock_labels"

    fun set(context: Context, on: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY, on).apply()

    @Composable fun remember(): Boolean = rememberPreference(KEY) { it.getBoolean(KEY, true) }
}

/** The classic bar's Profile is Settings while the list has no Settings of its own (owner, 2026-12-08: nothing hidden). */
internal fun profileIsSettings(floating: Boolean, items: List<MainTab>) = !floating && MainTab.SETTINGS !in items

/** Whether the layout has a dock and so the main tabs: Telegram's style without floating bars has neither. */
@Composable
internal fun hasMainTabs(): Boolean = LocalFloatingBars.current || LocalTatrakStyle.current == TatrakStyle.SLATE_SEA

/** Telegram's tab switch (`ViewPagerActivity.getManualScrollDuration`), with `EASE_OUT_QUINT`. */
internal const val TAB_SWITCH_MS = 320

/** Whether [MainTabs] is switching, read in the draw phase (a lambda: switching recomposes no page). */
internal val LocalTabSwitching = staticCompositionLocalOf<() -> Boolean> { { false } }

/**
 * A page's own tab bar hides while the tabs switch: [MainTabs] draws one over both sliding pages then, in place, so the
 * dock stays put and only the selection moves, as Telegram's tab bar. What else the dock carries on Chats (search,
 * compose) slides with its page.
 */
@Composable
internal fun Modifier.pageDock(): Modifier {
    val switching = LocalTabSwitching.current
    return graphicsLayer { alpha = if (switching()) 0f else 1f }
}

/**
 * Whether a swipe may leave the page towards the end of the bar (`forward`) or its start: Telegram's
 * `TabFragmentDelegate.canParentTabsSlide`. A page with its own pager or menu sets it ([SwipeGate]); unset, a swipe may.
 */
internal class TabSwipeGate {
    var canLeave: (forward: Boolean) -> Boolean = { true }
}

/** Null outside [MainTabs] (Calls opened from the menu). */
internal val LocalTabSwipeGate = staticCompositionLocalOf<TabSwipeGate?> { null }

/**
 * Sets the page's [TabSwipeGate] after every composition, so it reads the page's latest state. On a screen of its own the
 * swipe back asks it too ([SwipeBackLayout.overChild]).
 */
@Composable
internal fun SwipeGate(canLeave: (forward: Boolean) -> Boolean) {
    val gate = LocalTabSwipeGate.current
    val window = LocalSwipeBack.current
    // the swipe back goes right, which is towards the next page in a right-to-left layout
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // a screen shown inside a page (Activity in Profile) leaves no gate behind for a page without one
    DisposableEffect(gate) { onDispose { gate?.canLeave = { true } } }
    SideEffect {
        gate?.canLeave = canLeave
        window?.overChild = { canLeave(rtl) }
    }
}

/** The dock items with a page: all but Saved messages, which a swipe passes over, as Telegram's over a screen it opens. */
private val PAGES = (MainTab.entries - MainTab.SAVED).toSet()

/**
 * The page a swipe from [shown] brings in, the next ([forward]) or the previous one in [order], Saved skipped; null at
 * either end, from Saved, or while [shown]'s gate ([canLeave], see [SwipeGate]) keeps the swipe.
 */
internal fun nextPage(order: List<MainTab>, shown: MainTab, forward: Boolean, canLeave: ((Boolean) -> Boolean)?): MainTab? {
    val pages = order.filter { it in PAGES }
    if (shown !in pages) return null
    val next = pages.getOrNull(pages.indexOf(shown) + if (forward) 1 else -1) ?: return null
    return next.takeIf { canLeave?.invoke(forward) != false }
}

/**
 * The [page] of [tab]; on a switch the old and the new page slide side by side a full width, the new one in from the side
 * its tab lies on in [order] (`ViewPagerFixed.scrollToPosition`), under the new tab's [dock] held in place. A page once
 * shown stays composed, as Telegram keeps a visited tab's fragment (`ViewPagerActivity.fragmentsArr`), so a return costs no
 * first composition; off screen it is neither measured nor drawn, and its lifecycle stays at CREATED (its Back handlers
 * and lifecycle-aware collection stop). Back on another tab goes to Chats ([onBack]); a page's own Back handling (search,
 * selection) comes first. With [onSwipe], a sideways swipe drags the next page in, as Telegram's `ViewPagerFixed`: the
 * direction is fixed as the swipe starts and the page asked ([TabSwipeGate]); a fling or a third of the way switches.
 */
@Composable
fun MainTabs(
    tab: MainTab,
    order: List<MainTab>,
    onBack: () -> Unit,
    dock: @Composable (MainTab, BarBackdrop?, accept: (MainTab) -> Boolean) -> Unit,
    onSwipe: ((MainTab) -> Unit)? = null,
    page: @Composable (MainTab) -> Unit,
) {
    val holder = rememberSaveableStateHolder()
    var shown by remember { mutableStateOf(tab) }
    var visited by remember { mutableStateOf(setOf(tab)) }
    val focus = LocalFocusManager.current
    var from by remember { mutableStateOf<MainTab?>(null) }
    // a page on its first visit: measured, not shown yet
    var preparing by remember { mutableStateOf<MainTab?>(null) }
    val progress = remember { Animatable(1f) }
    var width by remember { mutableFloatStateOf(0f) }
    val currentOrder by rememberUpdatedState(order)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // the finger's share of the way while a swipe holds the pages
    var drag by remember { mutableStateOf<Float?>(null) }
    // from a swipe's first move until its settle ends; meanwhile only [tab], the committed one, is live
    var swiping by remember { mutableStateOf(false) }
    // [0]: the claimed gesture still owns the pages, [1] its settle job
    val gesture = remember { booleanArrayOf(false) }
    val settle = remember { arrayOfNulls<Job>(1) }
    val lastOrder = remember { arrayOf(order) }
    // of the slide under way, +1: the new page comes in from the end side and the old one leaves to the start
    var side by remember { mutableFloatStateOf(1f) }
    fun side(old: MainTab, new: MainTab): Float {
        val places = if (old in currentOrder) currentOrder else lastOrder[0]
        return (if (places.indexOf(new) > places.indexOf(old)) 1f else -1f) * (if (rtl) -1f else 1f)
    }
    val scope = rememberCoroutineScope()
    val swipe by rememberUpdatedState(onSwipe)
    fun settleSwipe(done: Boolean) {
        val old = from ?: return
        val at = drag ?: progress.value
        gesture[0] = false
        settle[0]?.cancel()
        settle[0] = scope.launch {
            progress.snapTo(at)
            drag = null
            progress.animateTo(if (done) 1f else 0f, tween(TAB_SWITCH_MS, easing = EaseOutQuint))
            if (!done) shown = old
            from = null
            swiping = false
            if (done) {
                // a page left is no longer disposed, so its focused field would keep the keyboard
                focus.clearFocus()
                swipe?.invoke(shown)
            }
        }
    }
    /** A tap or Back during a swipe: the pages go back to the committed tab from where they are. */
    fun abortSwipe() {
        if (swiping) settleSwipe(false)
    }
    /** Whether a tap on [item] during a slide counts: a third page would jump in, so it waits, as Telegram's `MainTabsActivity`. */
    fun acceptTap(item: MainTab): Boolean {
        if (from != null && item != shown && item != from) return false
        abortSwipe()
        return true
    }
    /** The host chose a tab during a swipe: from here on it is the slide back to the tab the swipe left. */
    suspend fun swipeToSlide() {
        val old = from ?: return
        val at = drag ?: progress.value
        gesture[0] = false
        settle[0]?.cancel()
        // holds the pages while the progress turns round
        drag = at
        progress.snapTo(1f - at)
        drag = null
        side = -side
        from = shown
        shown = old
        swiping = false
    }
    // Composed before the pages, so their handlers win.
    BackHandler(enabled = tab != MainTab.CHATS || swiping) {
        abortSwipe()
        if (tab != MainTab.CHATS) onBack()
    }
    /** The slide under way ends before [next] comes in: a third page has no place beside the two sliding. */
    suspend fun finishSlide(next: MainTab) {
        if (swiping) swipeToSlide()
        if (from != null && next != from) {
            progress.animateTo(1f, tween(TAB_SWITCH_MS, easing = EaseOutQuint))
            from = null
        }
    }
    LaunchedEffect(tab) {
        // left over when the tab changed again during a first visit
        preparing = null
        if (swiping) swipeToSlide()
        // a page left is no longer disposed, so its focused field (search) would keep the keyboard
        if (tab != shown) focus.clearFocus()
        // now, while the place of a tab just removed is still known
        val nextSide = side(shown, tab)
        finishSlide(tab)
        if (tab == shown) return@LaunchedEffect
        if (tab !in visited) {
            // its first composition and measuring take longer than a frame: done before the slide, not in it
            preparing = tab
            visited += tab
            repeat(2) { withFrameNanos {} }
            // a swipe may have started in these frames
            finishSlide(tab)
            preparing = null
        }
        // back to the page still leaving: the same slide turns round where it is
        val back = tab == from
        // first, so no frame draws the new page in place before it slides
        progress.snapTo(if (back) 1f - progress.value else 0f)
        side = if (back) -side else nextSide
        from = shown
        shown = tab
        progress.animateTo(1f, tween(TAB_SWITCH_MS, easing = EaseOutQuint))
        from = null
    }
    // after the slide's own effect, which still needs the place of a tab just removed
    LaunchedEffect(order) {
        lastOrder[0] = order
        // the page being swiped in left the bar
        if (swiping && shown !in order) abortSwipe()
    }
    val gates = remember { mutableMapOf<MainTab, TabSwipeGate>() }
    val target = remember { arrayOfNulls<MainTab>(1) }
    fun offset(p: MainTab): Float {
        val old = from ?: return 0f
        val t = drag ?: progress.value
        return if (p == old) -side * width * t else side * width * (1f - t)
    }
    val switching = remember { { from != null } }
    // the dock shows the tab the swipe would settle on, as Telegram's moves along, its spring back included
    val dockTab by remember { derivedStateOf { if (swiping && ((drag ?: progress.value) < 0.5f || shown !in currentOrder)) from ?: shown else shown } }
    // the dock over the pages blurs both, as each page's own blurs its page
    // (glass bars without floating ones have no dock)
    val backdrop = if (LocalFloatingBars.current) rememberBarBackdrop() else null
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { width = it.width.toFloat() }.claimHorizontalDrag(
            canClaim = { dx ->
                // in RTL the next tab lies to the left, so a finger moving right brings it in
                val forward = if (rtl) dx > 0f else dx < 0f
                swipe != null && from == null && !swiping &&
                    nextPage(currentOrder, shown, forward, gates[shown]?.canLeave).also { target[0] = it } != null
            },
            onStart = {
                val next = target[0]!!
                visited += next
                side = side(shown, next)
                from = shown
                shown = next
                drag = 0f
                swiping = true
                gesture[0] = true
            },
            onDrag = { dx ->
                if (gesture[0] && from != null) drag = ((drag ?: 0f) - dx * side / width).coerceIn(0f, 1f)
            },
            onEnd = { velocity, _ ->
                // the menu's rule, as Telegram's pager: a fling decides, else a third of the way switches
                if (gesture[0]) settleSwipe(drawerOpensOnRelease(drag ?: 0f, -velocity * side, false))
            },
            onCancel = { if (gesture[0]) settleSwipe(false) },
        )
    ) {
        Box(Modifier.fillMaxSize().then(if (from != null) Modifier.backdropSource(backdrop) else Modifier)) {
            CompositionLocalProvider(LocalTabSwitching provides switching) {
                for (p in visited) {
                    key(p) {
                        val placed = p == shown || p == from
                        // a swipe's target is only drawn until it settles: its Back handlers and TalkBack stay with the committed tab
                        val live = p == tab || (placed && (!swiping || p == from))
                        val lifecycle = rememberLifecycleOwner(if (live) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
                        Box(
                            Modifier.fillMaxSize().then(
                                if (placed) Modifier.graphicsLayer { translationX = offset(p) }.then(if (live) Modifier else Modifier.clearAndSetSemantics {})
                                // unplaced nodes stay in the semantics tree, so TalkBack would read the hidden page
                                else Modifier.clearAndSetSemantics {}.layout { page, constraints ->
                                    if (p == preparing) page.measure(constraints)
                                    layout(constraints.maxWidth, constraints.maxHeight) {}
                                },
                            )
                        ) {
                            CompositionLocalProvider(LocalLifecycleOwner provides lifecycle, LocalTabSwipeGate provides gates.getOrPut(p) { TabSwipeGate() }) {
                                holder.SaveableStateProvider(p) { page(p) }
                            }
                        }
                    }
                }
            }
        }
        if (from != null) {
            // the old tab's mark for its first frame, for the marks to fade from
            var first by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { first = false }
            Box(Modifier.align(Alignment.BottomCenter)) { dock(if (first) from ?: tab else if (swiping) dockTab else tab, backdrop, ::acceptTap) }
        }
    }
}
