package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.chatlist.SwipeGate
import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.LayoutDirection
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The swipe back of a screen of its own over a pager, which takes a rightward drag on its first page too. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [30, 35], qualifiers = "w411dp-h891dp-xxhdpi")
class SwipeBackWindowTest {

    @get:Rule val compose = createEmptyComposeRule()

    @Test fun firstPageCloses() = swipe(page = 0, closes = true)

    @Test fun secondPageGoesBackToTheFirst() = swipe(page = 1, closes = false)

    /** Unsaved changes, an open search: back is theirs, so is the swipe. */
    @Test fun aScreenThatOwnsBackStays() = swipe(page = 0, closes = false, ownsBack = true)

    /** An edit made while the finger is already down (a hardware keyboard): its question must not be skipped. */
    @Test fun aScreenThatStartsToOwnBackBeforeTheDragStays() = swipe(page = 0, closes = false, ownsBackAt = 1)

    @Test fun aScreenThatStartsToOwnBackDuringTheDragStays() = swipe(page = 0, closes = false, ownsBackAt = 25)

    /** A fast drag whose first move is past the swipe's slop: the pager has not claimed it yet. */
    @Test fun fastDragOnTheSecondPageStays() = swipe(page = 1, closes = false, steps = 3)

    @Test fun fastDragOnTheFirstPageCloses() = swipe(page = 0, closes = true, steps = 3)

    /** Right to left the next page is on the left, so a rightward drag turns to it. */
    @Test fun rightToLeftTurnsToTheNextPage() = swipe(page = 0, closes = false, rtl = true, endPage = 1)

    @Test fun rightToLeftLastPageCloses() = swipe(page = 1, closes = true, rtl = true, endPage = 1)

    private fun swipe(page: Int, closes: Boolean, ownsBack: Boolean = false, ownsBackAt: Int? = null, steps: Int = 30, rtl: Boolean = false, endPage: Int = 0) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        try {
            val pager = PagerState(currentPage = page) { 2 }
            activity.setContent {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    SwipeBackScope {
                        BackHandler(enabled = ownsBack) {}
                        SwipeGate { forward -> !(if (forward) pager.canScrollForward else pager.canScrollBackward) }
                        HorizontalPager(pager) { Box(Modifier.fillMaxSize()) }
                    }
                }
            }
            val window = activity.swipeBackWindow()
            frames()
            val width = window.width
            send(activity, MotionEvent.ACTION_DOWN, width * 0.2f)
            // in small steps the pager passes its own, smaller slop and claims the drag first
            for (step in 1..steps) {
                if (step == ownsBackAt) activity.onBackPressedDispatcher.addCallback(activity) {}
                send(activity, MotionEvent.ACTION_MOVE, width * (0.2f + step * 0.6f / steps))
            }
            send(activity, MotionEvent.ACTION_UP, width * 0.8f)
            frames()
            assertEquals(closes, activity.isFinishing)
            assertEquals(endPage, pager.currentPage)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private var time = 0L

    private fun send(activity: ComponentActivity, action: Int, x: Float) {
        time = maxOf(time, SystemClock.uptimeMillis()) + 16
        val event = MotionEvent.obtain(time, time, action, x, 600f, 0)
        activity.window.callback.dispatchTouchEvent(event)
        event.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
    }

    private fun frames() = repeat(64) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
}
