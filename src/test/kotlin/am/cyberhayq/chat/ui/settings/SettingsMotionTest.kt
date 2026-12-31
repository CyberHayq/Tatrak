package am.cyberhayq.chat.ui.settings

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/** Settings: a page opens over the home, and a new theme fades in over the old one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsMotionTest {
    class Page : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?) = View(requireContext())
    }

    @Before
    fun frames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @After
    fun noFrames() = ShadowChoreographer.setPaused(false)

    private fun idle(ms: Long) = repeat((ms / 16).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    /** The page an activity starts with is simply there; one opened by a tap slides in, and out on Back. */
    @Test
    fun aTappedPageSlidesIn() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val fm = activity.supportFragmentManager
        val first = Page()
        fm.beginTransaction().add(android.R.id.content, first).commitNow()
        assertNull(settingsPageAnimator(first, enter = true))
        val second = Page()
        fm.beginTransaction().replace(android.R.id.content, second).addToBackStack(null).commit()
        fm.executePendingTransactions()
        val animator = settingsPageAnimator(second, enter = true) as ValueAnimator
        assertEquals(150, animator.duration)
        animator.currentPlayTime = 0
        assertTrue(second.requireView().translationX > 0f)
        assertNotNull(settingsPageAnimator(second, enter = false))
    }

    private fun screen(color: Int): Activity =
        Robolectric.buildActivity(Activity::class.java).setup().visible().get().apply {
            setContentView(View(this).apply { setBackgroundColor(color) })
            idle(32)
        }

    /** The overlay is drawn by the decor view itself, so its picture shows the fade. */
    private fun pixel(activity: Activity): Int {
        val decor = activity.window.decorView
        return Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888).also { decor.draw(Canvas(it)) }.getPixel(decor.width / 2, decor.height / 2)
    }

    @Test
    fun aNewThemeFadesInOverTheOldOne() {
        val old = screen(Color.WHITE)
        ThemeFade.keep(old)
        val new = screen(Color.BLACK)
        assertEquals(Color.BLACK, pixel(new))
        ThemeFade.show(new)
        new.window.decorView.viewTreeObserver.dispatchOnPreDraw()
        assertEquals(Color.WHITE, pixel(new))
        idle(224)
        val half = Color.red(pixel(new))
        assertTrue("$half", half in 40..215)
        idle(480)
        assertEquals(Color.BLACK, pixel(new))
        // one picture, one fade: an activity opened later shows itself at once
        ThemeFade.show(new)
        assertEquals(Color.BLACK, pixel(new))
    }

    /** The written setting redraws the old screen before the new one is there: it once flashed new, old, new (owner, 2026-12-31). */
    @Test
    fun theOldScreenKeepsItsLookUntilItGoes() {
        val old = screen(Color.WHITE)
        ThemeFade.keep(old)
        fill(old, Color.BLACK)
        assertEquals(Color.WHITE, pixel(old))
        // the tour changes the style without a new activity: the same picture fades out there
        ThemeFade.show(old)
        old.window.decorView.viewTreeObserver.dispatchOnPreDraw()
        idle(1_000)
        assertEquals(Color.BLACK, pixel(old))
    }

    class Below : Activity()

    private fun fill(activity: Activity, color: Int) = activity.apply {
        setContentView(View(this).apply { setBackgroundColor(color) })
        idle(32)
    }

    /** Dark chosen in the tour over the settings: both are built anew, and each may only take its own picture. */
    @Test
    fun aScreenBelowDoesNotTakeTheFade() {
        val below = fill(Robolectric.buildActivity(Below::class.java).setup().visible().get(), Color.RED)
        val old = screen(Color.WHITE)
        ThemeFade.keep(old)
        ThemeFade.show(below)
        below.window.decorView.viewTreeObserver.dispatchOnPreDraw()
        assertEquals(Color.RED, pixel(below))
        val new = screen(Color.BLACK)
        ThemeFade.show(new)
        new.window.decorView.viewTreeObserver.dispatchOnPreDraw()
        assertEquals(Color.WHITE, pixel(new))
        idle(1_000)
    }

    /** The screen below is recreated first: it is not on top, so it leaves no picture for the one that is. */
    @Test
    fun aScreenBelowKeepsNoPicture() {
        val below = Robolectric.buildActivity(FragmentActivity::class.java).setup().visible()
        fill(below.get(), Color.RED)
        below.pause()
        ThemeFade.keep(below.get())
        val old = screen(Color.WHITE)
        ThemeFade.keep(old)
        val new = screen(Color.BLACK)
        ThemeFade.show(new)
        new.window.decorView.viewTreeObserver.dispatchOnPreDraw()
        assertEquals(Color.WHITE, pixel(new))
        idle(1_000)
    }
}
