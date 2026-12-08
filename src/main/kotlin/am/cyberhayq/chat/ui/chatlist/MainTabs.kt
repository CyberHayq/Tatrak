package am.cyberhayq.chat.ui.chatlist

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
 * [SETTINGS], [SAVED] and [MEDIA] are dock items without a page: they open their screens over the list, as the drawer does.
 */
enum class MainTab {
    CHATS,
    CONTACTS,
    CALLS,
    PROFILE,
    SETTINGS,
    SAVED,
    MEDIA,
}

/**
 * Settings → Appearance → Bottom bar: the dock's items in order, one list for the floating and the classic bar. Chats
 * and Profile are always in it; nothing stored means [DEFAULT].
 */
object DockItems {
    const val KEY = "tatrak_dock_items"
    /** Five fit a 320 dp screen with their labels shrunk. */
    const val MAX = 5
    val DEFAULT = listOf(MainTab.CHATS, MainTab.CONTACTS, MainTab.CALLS, MainTab.PROFILE)
    val FIXED = setOf(MainTab.CHATS, MainTab.PROFILE)

    /** The stored order made valid: known items once each, Chats and Profile always, at most [MAX]. */
    fun parse(stored: String?): List<MainTab> {
        if (stored == null) return DEFAULT
        val items = stored.split(',').mapNotNull { name -> MainTab.entries.find { it.name == name } }.distinct()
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
 * The [page] of [tab]; on a switch the old and the new page slide side by side a full width, the new one in from the side
 * its tab lies on in [order] (`ViewPagerFixed.scrollToPosition`), under the new tab's [dock] held in place. A page once
 * shown stays composed, as Telegram keeps a visited tab's fragment (`ViewPagerActivity.fragmentsArr`), so a return costs no
 * first composition; off screen it is neither measured nor drawn, and its lifecycle stays at CREATED (its Back handlers
 * and lifecycle-aware collection stop). Back on another tab goes to Chats ([onBack]); a page's own Back handling (search,
 * selection) comes first.
 */
@Composable
fun MainTabs(
    tab: MainTab,
    order: List<MainTab>,
    onBack: () -> Unit,
    dock: @Composable (MainTab, BarBackdrop?) -> Unit,
    page: @Composable (MainTab) -> Unit,
) {
    // composed before the pages, so their handlers win
    BackHandler(enabled = tab != MainTab.CHATS, onBack = onBack)
    val holder = rememberSaveableStateHolder()
    var shown by remember { mutableStateOf(tab) }
    var visited by remember { mutableStateOf(setOf(tab)) }
    val focus = LocalFocusManager.current
    var from by remember { mutableStateOf<MainTab?>(null) }
    val progress = remember { Animatable(1f) }
    var width by remember { mutableFloatStateOf(0f) }
    val currentOrder by rememberUpdatedState(order)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(tab) {
        if (tab == shown) return@LaunchedEffect
        // a page left is no longer disposed, so its focused field (search) would keep the keyboard
        focus.clearFocus()
        visited += tab
        // first, so no frame draws the new page in place before it slides
        progress.snapTo(0f)
        from = shown
        shown = tab
        progress.animateTo(1f, tween(TAB_SWITCH_MS, easing = EaseOutQuint))
        from = null
    }
    fun offset(p: MainTab): Float {
        val old = from ?: return 0f
        val ahead = currentOrder.indexOf(shown) > currentOrder.indexOf(old)
        // +1: the new page comes in from the end side and the old one leaves to the start
        val dir = (if (ahead) 1f else -1f) * (if (rtl) -1f else 1f)
        val t = progress.value
        return if (p == old) -dir * width * t else dir * width * (1f - t)
    }
    val switching = remember { { from != null } }
    // the dock over the pages blurs both, as each page's own blurs its page
    val backdrop = rememberBarBackdrop()
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { width = it.width.toFloat() }) {
        Box(Modifier.fillMaxSize().then(if (from != null) Modifier.backdropSource(backdrop) else Modifier)) {
            CompositionLocalProvider(LocalTabSwitching provides switching) {
                for (p in visited) {
                    key(p) {
                        val placed = p == shown || p == from
                        val lifecycle = rememberLifecycleOwner(if (placed || p == tab) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
                        Box(
                            Modifier.fillMaxSize().then(
                                if (placed) Modifier.graphicsLayer { translationX = offset(p) }
                                // unplaced nodes stay in the semantics tree, so TalkBack would read the hidden page
                                else Modifier.clearAndSetSemantics {}.layout { _, constraints -> layout(constraints.maxWidth, constraints.maxHeight) {} },
                            )
                        ) {
                            CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) {
                                holder.SaveableStateProvider(p) { page(p) }
                            }
                        }
                    }
                }
            }
        }
        if (from != null) Box(Modifier.align(Alignment.BottomCenter)) { dock(shown, backdrop) }
    }
}
