package am.cyberhayq.chat.ui.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import am.cyberhayq.chat.ui.settings.windowBackground
import android.annotation.SuppressLint
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.Window
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.abs

/**
 * Telegram's swipe-back: a rightward drag anywhere on the chat drives the back dispatcher like
 * the system's predictive back gesture, so the fragment pop animation follows the finger.
 * Thresholds from Telegram's ActionBarLayout: start after 0.4 cm when |dx| / 3 > |dy|, finish
 * past a third of the width or at 3500 px/s.
 *
 * The layout moves the chat and the list with the finger itself: the FragmentManager (API 34+) seeks
 * their animators only by whole milliseconds, too coarse to follow a finger, and is left to run them
 * on when the chat closes. A cancelled drag slides back here too, before back is cancelled: reversed
 * animators stood still for 400 ms.
 *
 * Below API 34 the FragmentManager still starts the pop when back starts (the list is added to
 * the container under the chat) but does not seek animators; [dragAnimator] carries on from where
 * the layout has moved them.
 *
 * Only this drag uses the full-width slide; a tap on back gets Telegram's short push
 * ([pushAnimator]), so the fragments' animators ask [isDragging] for their window.
 *
 * The system's edge back (API 34+) is taken in front of the dispatcher and passed on only on
 * release: the system shows its arrow, the chat stays put, then the normal pop plays (as in
 * Forkgram classic and monocles). Otherwise the FragmentManager would seek the full slide by the
 * system's progress, and arrow and slide would look like two gestures at once. Compose
 * BackHandlers still win, since the release goes through the same dispatcher. With
 * [fragmentTransition] off the layout holds a whole activity's content: it moves that content itself
 * over the activity below ([WindowReveal]) and leaves the system's edge back to the system.
 */
@SuppressLint("ViewConstructor")
class SwipeBackLayout(
    private val activity: ComponentActivity,
    private val fragmentTransition: Boolean = true,
) : FrameLayout(activity) {

    /** Off on tablets, where the chat is not on the back stack. */
    var swipeEnabled = true

    /** Off with the Signal swipe method: only the system back gesture closes the chat. */
    var dragEnabled = true

    /** A menu that leaves the keyboard open is on screen: the system's back closes it first. */
    var backBeforeKeyboard = false

    /** Puts the activity's title back after a cancelled drag: preparing the pop starts the page below, which sets its own. */
    var keepTitle = false
    private var title: CharSequence? = null

    private val reveal = if (fragmentTransition) null else WindowReveal(activity)

    /** Areas with their own horizontal gestures (voice seek bar, emoji panel), in this view's coordinates. */
    val exclusions = HashMap<Any, Rect>()

    /**
     * Whole window, set by a screen with a pager: whether a rightward drag is the swipe's. On the last page that way it is
     * although the pager takes the drag (Compose does not ask it whether it can scroll there); on the others it is the
     * pager's, even where a fast drag's first move is past [startSlop] before the pager has seen it.
     */
    var overChild: (() -> Boolean)? = null

    private val dispatcher = activity.onBackPressedDispatcher
    private val startSlop = 0.4f / 2.54f * resources.displayMetrics.xdpi
    private var downX = 0f
    private var downY = 0f
    private var downLocalX = 0
    private var downLocalY = 0
    private var swipeWidth = 0
    private var tracking = false
    private var velocity: VelocityTracker? = null
    private val handler = Handler(Looper.getMainLooper())
    private var originalCallback: Window.Callback? = null
    private var gestureCallback: Window.Callback? = null
    private var terminalEvent = false
    private var pendingCommit = false
    private var settle: ValueAnimator? = null
    private val commitPreparedPop = Runnable { complete(cancelled = false) }
    private val repairTranslation = Runnable {
        if (isAttachedToWindow && translationX != 0f) {
            animate().translationX(0f).setDuration(160).setInterpolator(DecelerateInterpolator(1.5f)).start()
        }
        stopObserving()
    }
    private val teardown =
        object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                if (activeSwipes[activity.window] !== this@SwipeBackLayout) return
                // The fragment state is saved after the activity pauses. Resolve the pending pop
                // first so a swipe without a terminal event leaves the chat on the saved stack.
                val manager = (activity as? FragmentActivity)?.supportFragmentManager
                if (manager?.isStateSaved == false) manager.executePendingTransactions()
                complete(cancelled = !pendingCommit)
            }

            override fun onDestroy(owner: LifecycleOwner) {
                cleanup()
            }
        }

    /** No animators of the FragmentManager are seeked: a whole window, or below API 34. */
    private val manual = !fragmentTransition || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** How far left the list sits at the start of the drag, as a fraction of the width (Telegram: a quarter). */
    var parallax = 0.25f
    private var container: ViewGroup? = null

    private val systemBack =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            OnBackInvokedCallback {
                // the keyboard's own back callback sits at PRIORITY_DEFAULT, below this one: close it here first
                val ime = WindowInsetsCompat.Type.ime()
                if (!backBeforeKeyboard && ViewCompat.getRootWindowInsets(this@SwipeBackLayout)?.isVisible(ime) == true) {
                    WindowCompat.getInsetsController(activity.window, this@SwipeBackLayout).hide(ime)
                } else dispatcher.onBackPressed()
            }
        } else null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // above PRIORITY_DEFAULT, where the dispatcher listens; overlays (PRIORITY_OVERLAY) still come first
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && fragmentTransition && swipeEnabled) {
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(1, systemBack!!)
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && fragmentTransition) {
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(systemBack!!)
        }
        // Preparing a FragmentManager pop temporarily detaches the chat, even if it will return.
        if (activeSwipes[activity.window] !== this) releaseTracking()
        super.onDetachedFromWindow()
    }

    // a chat waiting to slide in has alpha 0 over the visible list: let touches reach the list
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = alpha != 0f && super.dispatchTouchEvent(ev)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (isDragging(activity.window)) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                downLocalX = ev.x.toInt()
                downLocalY = ev.y.toInt()
                // the system's back zone (gesture navigation) is left to the system, as in Telegram:
                // starting ours there too would run both back gestures at once
                val edge = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.systemGestures())?.left ?: 0
                tracking = swipeEnabled && dragEnabled && !levelAbove() && ev.rawX >= edge && exclusions.values.none { it.contains(ev.x.toInt(), ev.y.toInt()) }
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                // a block can come during the gesture: a long press that starts selecting messages
                if (tracking && exclusions.values.any { it.contains(downLocalX, downLocalY) }) tracking = false
                if (!tracking) return false
                velocity?.addMovement(ev)
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (dx >= startSlop && abs(dx) / 3 > abs(dy)) {
                    // back may have got an owner since the finger came down (an edit from a hardware keyboard)
                    if (levelAbove() || overChild?.invoke() == false) {
                        tracking = false
                        return false
                    }
                    start(ev)
                    return true
                }
                // vertical scroll or a leftward swipe (reply): leave this gesture alone
                if (abs(dy) > startSlop || dx < -startSlop) tracking = false
            }
            // rawX would jump to the other finger once the first one lifts
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> releaseTracking()
        }
        return false
    }

    /**
     * Compose asks for this as soon as any child takes a drag past its own (smaller) slop, e.g. the message list once it
     * scrolls: the rest of that gesture is the child's, as in Telegram (ActionBarLayout ends its tracking here). Children
     * that own horizontal drags are also listed in [exclusions], since a fast drag can pass [startSlop] before they see it.
     */
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (fragmentTransition) {
            if (disallowIntercept) releaseTracking()
            parent?.requestDisallowInterceptTouchEvent(disallowIntercept)
        } else if (!disallowIntercept || overChild?.invoke() != true) {
            if (disallowIntercept) releaseTracking()
            super.requestDisallowInterceptTouchEvent(disallowIntercept)
        }
    }

    /**
     * The rest of a started drag arrives through the window (see [start]); this only keeps it. A whole window also takes
     * the touch no child took: without a touched child [onInterceptTouchEvent] sees only its first event, so the rest goes there.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) return !fragmentTransition && tracking
        if (!fragmentTransition) onInterceptTouchEvent(ev)
        return true
    }

    /**
     * Starting back makes the FragmentManager take this view out of its container (it keeps
     * drawing while it animates), so it would stop getting touches: the window feeds the rest of
     * the gesture to [follow] until the finger lifts.
     */
    private fun start(ev: MotionEvent) {
        tracking = false
        // the chat follows from here, without a leap over the slop (Telegram: ActionBarLayout's startedTrackingX)
        downX = ev.rawX
        swipeWidth = width
        parent?.requestDisallowInterceptTouchEvent(true)
        val window = activity.window
        handler.removeCallbacks(repairTranslation)
        animate().cancel()
        val original = window.callback
        originalCallback = original
        val callback =
            object : Window.Callback by original {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (terminalEvent) {
                        // a tap on a whole window that is still settling could open a page over the closing screen
                        return !fragmentTransition || original.dispatchTouchEvent(event)
                    }
                    follow(event)
                    return true
                }
            }
        gestureCallback = callback
        window.callback = callback
        container = if (fragmentTransition) parent as? ViewGroup else null
        terminalEvent = false
        pendingCommit = false
        activeSwipes[window] = this
        activity.lifecycle.addObserver(teardown)
        title = activity.title
        reveal?.start()
        if (fragmentTransition) dispatcher.dispatchOnBackStarted(event(ev))
    }

    /**
     * A whole activity's layout would close every level at once: it leaves the drag to the page on the fragment back
     * stack, which has its own, and waits while something in the screen owns back (a search, unsaved changes).
     */
    private fun levelAbove(): Boolean =
        !fragmentTransition &&
            (dispatcher.hasEnabledCallbacks() ||
                ((activity as? FragmentActivity)?.supportFragmentManager?.backStackEntryCount ?: 0) > 0)

    /** The screen the pop brings back; the FragmentManager adds it to the container when back starts. */
    private fun below(): View? = container?.let { c -> (0 until c.childCount).map(c::getChildAt).firstOrNull { it !== this } }

    private fun drag(dx: Float) {
        val x = dx.coerceIn(0f, swipeWidth.toFloat())
        translationX = x
        below()?.translationX = -parallax * swipeWidth * (1 - progress(x, swipeWidth))
    }

    /** Where the layout draws the drag itself: slides back to the start, or on out of the window, then completes. */
    private fun settle(cancelled: Boolean) {
        settle = ValueAnimator.ofFloat(translationX, if (cancelled) 0f else swipeWidth.toFloat()).apply {
            duration = 200
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { drag(it.animatedValue as Float) }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        complete(cancelled)
                    }
                }
            )
            start()
        }
    }

    private fun follow(ev: MotionEvent) {
        velocity?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (fragmentTransition) dispatcher.dispatchOnBackProgressed(event(ev))
                // after the seek, which only knows whole milliseconds: steps of 10 px on a phone
                drag(ev.rawX - downX)
            }
            MotionEvent.ACTION_UP -> {
                val vx = velocity?.run { computeCurrentVelocity(1000); xVelocity } ?: 0f
                finish(shouldFinish(ev.rawX - downX, vx, swipeWidth) && !levelAbove())
            }
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_CANCEL -> finish(false)
        }
    }

    private fun finish(commit: Boolean) {
        terminalEvent = true
        pendingCommit = commit
        releaseTracking()
        // FragmentManager posts prepareBackStackTransition. Dispatch the terminal event after it,
        // with the gesture still owning the pop animators.
        if (fragmentTransition && commit) handler.post(commitPreparedPop) else settle(cancelled = !commit)
    }

    private fun complete(cancelled: Boolean) {
        if (activeSwipes[activity.window] !== this) return
        try {
            if (cancelled) {
                // the animators the FragmentManager (API 34+) now reverses are already back where they started
                if (!manual) dispatcher.dispatchOnBackProgressed(BackEventCompat(downX, downY, 0f, BackEventCompat.EDGE_LEFT))
                below()?.translationX = 0f
                translationX = 0f
                if (fragmentTransition) dispatcher.dispatchOnBackCancelled()
                if (keepTitle) activity.title = title
            } else if (fragmentTransition) {
                dispatcher.onBackPressed()
            } else leaveWindow()
        } finally {
            cleanup(repair = cancelled && !manual)
        }
    }

    /**
     * The content has already slid out, so the window goes without an animation. finish(), as the toolbar's arrow does:
     * from Android 14 onBackPressed() only asks the system to finish, and the window would show again until it does.
     */
    @Suppress("DEPRECATION")
    private fun leaveWindow() {
        activity.finish()
        activity.overridePendingTransition(0, 0)
    }

    private fun releaseTracking() {
        tracking = false
        velocity?.recycle()
        velocity = null
    }

    private fun stopObserving() = activity.lifecycle.removeObserver(teardown)

    private fun cleanup(repair: Boolean = false) {
        handler.removeCallbacks(commitPreparedPop)
        handler.removeCallbacks(repairTranslation)
        settle?.run {
            removeAllListeners()
            removeAllUpdateListeners()
            cancel()
        }
        settle = null
        reveal?.end()
        releaseTracking()
        container = null
        val window = activity.window
        if (activeSwipes[window] === this) {
            activeSwipes.remove(window)
            if (window.callback === gestureCallback) {
                window.callback = originalCallback
            }
        }
        gestureCallback = null
        originalCallback = null
        if (repair) {
            // A reversed API 34+ animator can stop short. Let it settle before moving the view.
            handler.postDelayed(repairTranslation, 400)
        } else {
            stopObserving()
        }
    }

    /**
     * The FragmentManager (API 34+) seeks the animators by this progress, and their
     * DecelerateInterpolator(1.5f) would move the chat ahead of the finger: pass the inverse of
     * 1 - (1 - x)³ so the chat stays under it. It cuts the time to whole milliseconds of [dragAnimator]'s 300: one more
     * makes that the next one, so a released chat never steps back before it slides on.
     */
    private fun event(ev: MotionEvent): BackEventCompat {
        val seek = seekProgress(progress(ev.rawX - downX, swipeWidth)) + 1f / 300
        return BackEventCompat(ev.rawX, ev.rawY, seek.coerceAtMost(1f), BackEventCompat.EDGE_LEFT)
    }

    companion object {
        private const val FLING_VELOCITY = 3500f

        private val activeSwipes = mutableMapOf<Window, SwipeBackLayout>()

        fun isDragging(window: Window): Boolean = window in activeSwipes

        fun progress(dx: Float, width: Int): Float = if (width <= 0) 0f else (dx / width).coerceIn(0f, 1f)

        fun seekProgress(p: Float): Float = 1f - kotlin.math.cbrt(1f - p.coerceIn(0f, 1f))

        fun shouldFinish(dx: Float, vx: Float, width: Int): Boolean =
            dx > width / 3f || (vx >= FLING_VELOCITY && dx >= 0)
    }
}

/** Puts the activity's content, already set, into a swipe back that closes the activity. */
fun ComponentActivity.swipeBackWindow(): SwipeBackLayout {
    val content = findViewById<ViewGroup>(android.R.id.content)
    val screen = content.getChildAt(0)
    content.removeView(screen)
    return SwipeBackLayout(this, fragmentTransition = false).also {
        it.background = windowBackground(this)
        it.addView(screen)
        content.addView(it)
    }
}

val LocalSwipeBack = compositionLocalOf<SwipeBackLayout?> { null }

/** Provides [LocalSwipeBack] from the layout this composition's view sits in. */
@Composable
fun SwipeBackScope(content: @Composable () -> Unit) {
    val view = LocalView.current
    val layout = remember(view) { generateSequence(view) { it.parent as? View }.filterIsInstance<SwipeBackLayout>().firstOrNull() }
    CompositionLocalProvider(LocalSwipeBack provides layout, content = content)
}

/** Keeps swipe-back from starting inside this element, which handles horizontal drags itself. */
fun Modifier.swipeBackExclusion(): Modifier = composed {
    val layout = LocalSwipeBack.current ?: return@composed Modifier
    val key = remember { Any() }
    val origin = remember(layout) { IntArray(2) }
    DisposableEffect(layout) { onDispose { layout.exclusions.remove(key) } }
    onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        layout.getLocationInWindow(origin)
        layout.exclusions[key] =
            Rect(
                bounds.left.toInt() - origin[0], bounds.top.toInt() - origin[1],
                bounds.right.toInt() - origin[0], bounds.bottom.toInt() - origin[1],
            )
    }
}

/** Turns swipe-back off while [active], e.g. while the emoji panel owns back or a recording runs. */
@Composable
fun BlockSwipeBack(active: Boolean) {
    val layout = LocalSwipeBack.current ?: return
    DisposableEffect(layout, active) {
        val key = Any()
        if (active) layout.exclusions[key] = Rect(Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        onDispose { layout.exclusions.remove(key) }
    }
}
