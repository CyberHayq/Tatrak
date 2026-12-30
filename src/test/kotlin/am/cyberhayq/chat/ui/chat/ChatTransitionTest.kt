package am.cyberhayq.chat.ui.chat

import android.app.Application
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.slideAnimator
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowChoreographer

/**
 * The list-to-chat transition through a real FragmentManager, with the same animators and
 * custom animations as ChatListFragment, ChatFragment and ConversationsActivity.showConversation:
 * a tap opens and closes with Telegram's 150 ms push, a swipe back drags a full width.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class ChatTransitionTest {

    class ListPage : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?) = View(requireContext())

        override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int) =
            slideAnimator(this, nextAnim, R.animator.tatrak_list_pop_enter, R.animator.tatrak_list_exit, -0.25f)
    }

    class ChatPage : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?) = SwipeBackLayout(requireActivity())

        override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int) =
            slideAnimator(this, nextAnim, R.animator.tatrak_chat_enter, R.animator.tatrak_chat_pop_exit, 1f)
    }

    class Host : FragmentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(FragmentContainerView(this).apply { id = CONTAINER_ID })
        }
    }

    private lateinit var controller: ActivityController<Host>
    private lateinit var activity: Host
    private val list = ListPage()
    private val chat = ChatPage()
    private val fm get() = activity.supportFragmentManager
    private val shift get() = 48 * activity.resources.displayMetrics.density
    private val chatView get() = chat.requireView()
    private var time = SystemClock.uptimeMillis()

    // frame by frame: idleFor moves the clock to its end first, so one long idle is a single frame
    private fun idle(ms: Long) = repeat((ms / 16).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    @Before
    fun openChat() {
        // frames only on the test clock, 16 ms apart; otherwise every animator ends on its first frame
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        controller = Robolectric.buildActivity(Host::class.java).setup()
        activity = controller.get()
        fm.beginTransaction().add(CONTAINER_ID, list).commitNow()
        idle(100)
        fm.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(
                R.animator.tatrak_chat_enter,
                R.animator.tatrak_list_exit,
                R.animator.tatrak_list_pop_enter,
                R.animator.tatrak_chat_pop_exit,
            )
            .replace(CONTAINER_ID, chat)
            .addToBackStack(null)
            .commit()
        fm.executePendingTransactions()
    }

    @After
    fun destroyHost() {
        controller.pause().stop().destroy()
    }

    @Test
    fun cancellationInTheSameLoopTurnClearsThePendingPop() {
        val original = activity.window.callback
        val width = startSwipe(advanceClock = false)
        activity.window.callback.dispatchTouchEvent(event(MotionEvent.ACTION_CANCEL, width * 0.1f))
        assertTrue(SwipeBackLayout.isDragging(activity.window))
        idle(1000)
        assertSame(original, activity.window.callback)
        assertFalse(SwipeBackLayout.isDragging(activity.window))
        assertTrue(chat.isAdded)
        assertEquals(1, fm.backStackEntryCount)
        assertEquals(0f, chatView.translationX, 0f)
        activity.onBackPressedDispatcher.onBackPressed()
        idle(300)
        assertEquals(0, fm.backStackEntryCount)
    }

    @Test
    fun recreatingHostDuringSwipeReleasesTheOldWindow() {
        val oldWindow = activity.window
        val original = oldWindow.callback
        startSwipe()
        val state = Bundle()
        controller.pause().saveInstanceState(state).stop().destroy()
        controller = Robolectric.buildActivity(Host::class.java).create(state).start().resume().visible()
        activity = controller.get()
        idle(400)
        assertSame(original, oldWindow.callback)
        assertFalse(SwipeBackLayout.isDragging(oldWindow))
        assertFalse(SwipeBackLayout.isDragging(activity.window))
        assertTrue(fm.findFragmentById(CONTAINER_ID) is ChatPage)
        assertEquals(1, fm.backStackEntryCount)
        val newChat = ChatPage()
        fm.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(R.animator.tatrak_chat_enter, R.animator.tatrak_list_exit)
            .replace(CONTAINER_ID, newChat)
            .addToBackStack(null)
            .commit()
        fm.executePendingTransactions()
        idle(64)
        val view = newChat.requireView()
        assertMidPush(view.alpha, view.translationX)
    }

    @Test
    fun tapOpensWithTelegramsPush() {
        idle(64)
        assertMidPush(chatView.alpha, chatView.translationX)
        // the list stays put under the fading chat
        assertNotNull(list.view?.parent)
        assertEquals(0f, list.requireView().translationX, 0f)
        idle(300)
        assertEquals(1f, chatView.alpha, 0f)
        assertEquals(0f, chatView.translationX, 0f)
        assertNull(list.view?.parent)
    }

    @Test
    fun backWithoutGestureClosesWithTelegramsPush() {
        idle(500)
        activity.onBackPressedDispatcher.onBackPressed()
        idle(64)
        // fading out: alpha 1 -> 0 while translationX goes 0 -> 48 dp
        assertMidPush(1f - chatView.alpha, shift - chatView.translationX)
        assertEquals(0f, list.requireView().translationX, 0f)
        idle(300)
        assertEquals(0, fm.backStackEntryCount)
        assertFalse(chat.isAdded)
    }

    @Test
    fun swipeThatSettlesBack() = settles()

    @Test
    fun swipeThatCompletes() = completes()

    @Test
    @Config(sdk = [30])
    fun swipeThatSettlesBackBelowApi34() = settles()

    @Test
    @Config(sdk = [30])
    fun swipeThatCompletesBelowApi34() = completes()

    @Test
    fun secondFingerCancelsTheSwipe() {
        val width = startSwipe()
        drag(width * 0.2f)
        activity.window.callback.dispatchTouchEvent(event(MotionEvent.ACTION_POINTER_DOWN, width * 0.2f))
        // the first finger has lifted: the coordinates are now the second one's
        activity.window.callback.dispatchTouchEvent(event(MotionEvent.ACTION_UP, width * 0.6f))
        idle(1000)
        assertFalse(SwipeBackLayout.isDragging(activity.window))
        assertEquals(1, fm.backStackEntryCount)
        assertEquals(0f, chatView.translationX, 0f)
    }

    @Test
    fun slowSwipeFollowsTheFingerFromItsStart() = followsPixelByPixel()

    @Test
    @Config(sdk = [30])
    fun slowSwipeFollowsTheFingerFromItsStartBelowApi34() = followsPixelByPixel()

    /** No jump when the swipe starts, and no steps coarser than the finger's. */
    private fun followsPixelByPixel() {
        val width = startSwipe()
        for (px in 1..40) drag(width * 0.1f + px)
    }

    /** The finger moves before the FragmentManager has prepared the pop: the release still carries on from the finger. */
    @Test
    fun releaseCarriesOnFromTheFinger() {
        val width = startSwipe(advanceClock = false)
        activity.window.callback.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, width * 0.15f))
        idle(32)
        drag(width * 0.6f)
        release(width * 0.6f)
        var before = chatView.translationX
        repeat(30) {
            idle(16)
            val x = chat.view?.translationX ?: return@repeat
            assertTrue("from $before to $x", x >= before - 1f)
            before = x
        }
        assertEquals(0, fm.backStackEntryCount)
        assertEquals(width, before, 1f)
    }

    /** So short that no move follows the one that starts the swipe: Telegram closes on the velocity alone. */
    @Test
    fun shortFlingCloses() {
        time += 1_000_000 // later than the other tests' moves, which Robolectric's recycled VelocityTracker keeps
        idle(500)
        val layout = chatView as SwipeBackLayout
        fun event(action: Int, ms: Long, dx: Float) = MotionEvent.obtain(time, time + ms, action, 10f + dx, 200f, 0)
        layout.onInterceptTouchEvent(event(MotionEvent.ACTION_DOWN, 0, 0f))
        assertFalse(layout.onInterceptTouchEvent(event(MotionEvent.ACTION_MOVE, 5, 5f)))
        assertTrue(layout.onInterceptTouchEvent(event(MotionEvent.ACTION_MOVE, 10, layout.width * 0.2f)))
        activity.window.callback.dispatchTouchEvent(event(MotionEvent.ACTION_UP, 11, layout.width * 0.2f))
        idle(1000)
        assertEquals(0, fm.backStackEntryCount)
    }

    @Test
    fun cancelledSwipeGlidesBackAtOnce() = glidesBack()

    @Test
    @Config(sdk = [30])
    fun cancelledSwipeGlidesBackAtOnceBelowApi34() = glidesBack()

    /** From the finger to the start in one go: no wait, no step back towards the finger. */
    private fun glidesBack() {
        val width = startSwipe()
        drag(width * 0.4f)
        var before = chatView.translationX
        release(width * 0.4f)
        idle(96)
        assertTrue("still at ${chatView.translationX}", chatView.translationX < before / 2)
        repeat(40) {
            idle(16)
            assertTrue("from $before to ${chatView.translationX}", chatView.translationX <= before)
            before = chatView.translationX
        }
        assertEquals(0f, before, 0f)
        assertEquals(1, fm.backStackEntryCount)
    }

    /** Telegram's list does the same: once it scrolls, the finger is its own until it lifts. */
    @Test
    fun scrollingListKeepsTheGesture() {
        idle(500)
        val layout = chatView as SwipeBackLayout
        layout.onInterceptTouchEvent(event(MotionEvent.ACTION_DOWN, 0f))
        layout.requestDisallowInterceptTouchEvent(true)
        assertFalse(layout.onInterceptTouchEvent(event(MotionEvent.ACTION_MOVE, layout.width * 0.3f)))
        layout.onInterceptTouchEvent(event(MotionEvent.ACTION_UP, layout.width * 0.3f))
        startSwipe()
    }

    private fun settles() {
        val width = startSwipe()
        drag(width * 0.2f)
        release(width * 0.2f)
        idle(1000)
        assertFalse(SwipeBackLayout.isDragging(activity.window))
        assertTrue(chat.isAdded)
        assertEquals(1, fm.backStackEntryCount)
        assertEquals(0f, chatView.translationX, 0f)
        assertEquals(1f, chatView.alpha, 0f)
    }

    private fun completes() {
        val width = startSwipe()
        drag(width * 0.6f)
        release(width * 0.6f)
        idle(1000)
        assertFalse(SwipeBackLayout.isDragging(activity.window))
        assertEquals(0, fm.backStackEntryCount)
        assertFalse(chat.isAdded)
        assertEquals(0f, list.requireView().translationX, 0f)
    }

    /** Starts a swipe back on the opened chat; returns the chat's width. */
    private fun startSwipe(advanceClock: Boolean = true): Float {
        idle(500)
        val layout = chatView as SwipeBackLayout
        val width = layout.width.toFloat()
        assertTrue(width > 0)
        layout.onInterceptTouchEvent(event(MotionEvent.ACTION_DOWN, 0f))
        assertTrue(layout.onInterceptTouchEvent(event(MotionEvent.ACTION_MOVE, width * 0.1f)))
        assertTrue(SwipeBackLayout.isDragging(activity.window))
        // the FragmentManager prepares the pop on the next message, as the next MOVE would come
        if (advanceClock) idle(32)
        return width
    }

    /** Moves the finger to [dx] from where it came down; the chat follows it from where the swipe started, the list at parallax. */
    private fun drag(dx: Float) {
        activity.window.callback.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, dx))
        idle(20)
        val width = chatView.width
        val x = dx - width * 0.1f
        assertEquals(x, chatView.translationX, 0.5f)
        assertEquals(1f, chatView.alpha, 0f)
        assertEquals(-0.25f * width * (1 - x / width), list.requireView().translationX, 0.5f)
    }

    private fun release(dx: Float) {
        activity.window.callback.dispatchTouchEvent(event(MotionEvent.ACTION_UP, dx))
    }

    // slow steps, so no release counts as a fling
    private fun event(action: Int, dx: Float): MotionEvent {
        time += 500
        return MotionEvent.obtain(0, time, action, 10f + dx, 200f, 0)
    }

    private companion object {
        val CONTAINER_ID = View.generateViewId()
    }

    /** Telegram's push a few frames in: partly shown, and 48 dp times the rest still to go. */
    private fun assertMidPush(shown: Float, offset: Float) {
        assertTrue("shown $shown", shown in 0.5f..0.95f)
        assertEquals(shift * (1 - shown), offset, 0.5f)
    }
}
