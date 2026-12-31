package am.cyberhayq.chat.ui.settings

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

/**
 * A new theme needs a new activity: the old one leaves its picture, which fades out over the new one instead of a hard cut.
 * As long as Telegram's theme switch (`LaunchActivity`, 450 ms).
 */
object ThemeFade {
    private var picture: BitmapDrawable? = null

    /** Whose [picture] it is: a new night mode builds the screens below anew as well. */
    private var owner: Class<*>? = null

    /** Before the recreate; the night mode asks for it twice, and the first picture is the old theme's. */
    @JvmStatic
    fun keep(activity: Activity) {
        val decor = activity.window.decorView
        // a screen below another one is not seen changing
        if (activity is LifecycleOwner && !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (picture != null && owner == activity.javaClass || decor.width == 0 || decor.height == 0) return
        owner = activity.javaClass
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        // a software canvas refuses hardware bitmaps: then the theme changes without the fade
        picture = try { BitmapDrawable(activity.resources, bitmap.also { decor.draw(Canvas(it)) }) } catch (e: IllegalArgumentException) { null }
        // the setting is written already and redraws this screen before the new one is there: it would flash new, old, new
        picture?.let {
            it.setBounds(0, 0, bitmap.width, bitmap.height)
            decor.overlay.add(it)
        }
    }

    /** In the new activity, once it has its content. */
    @JvmStatic
    fun show(activity: Activity) {
        if (owner != activity.javaClass) return
        val decor = activity.window.decorView
        val old = picture ?: return
        picture = null
        decor.overlay.add(old) // no second one when the activity stays, as in the tour
        decor.doOnPreDraw {
            ValueAnimator.ofInt(255, 0).apply {
                duration = 450
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { old.alpha = it.animatedValue as Int }
                doOnEnd { decor.overlay.remove(old) }
                start()
            }
        }
    }
}
