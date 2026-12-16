package am.cyberhayq.chat.ui.chat

import android.app.Activity
import android.app.Application
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import eu.siacs.conversations.R

/**
 * Shows the activity under [activity] while a swipe drags [activity]'s content aside (API 30+). The window is
 * translucent only for the gesture, so the screen below stays stopped the rest of the time. The system restarts that
 * screen, which takes some frames: the window keeps its own background until the screen below has drawn, or black would
 * show through. A screen below that recreates itself at that start (the accent or theme was changed in Settings) ends up
 * stopped again with nothing drawn: the background comes back at once. Without a screen of ours below (a task root, another app's task) the background simply stays.
 */
internal class WindowReveal(private val activity: Activity) {

    private var background: Drawable? = null
    private var active = false

    /** The started activity below; null again once it stops. */
    private var below: Activity? = null

    private val callbacks =
        @RequiresApi(Build.VERSION_CODES.R)
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPostStarted(started: Activity) {
                if (started === activity) return
                below = started
                // Android 14+ slides this screen in as a task brought to the front, and black shows until it has arrived.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    started.window.setWindowAnimations(R.style.TatrakRevealedWindow)
                }
                val decor = started.window.decorView
                decor.viewTreeObserver.registerFrameCommitCallback { decor.post { if (below === started) show() } }
            }

            override fun onActivityPreStopped(stopped: Activity) {
                if (below !== stopped) return
                below = null
                hide()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        }

    fun start() {
        if (active || Build.VERSION.SDK_INT < Build.VERSION_CODES.R || activity.isTaskRoot) return
        active = true
        activity.application.registerActivityLifecycleCallbacks(callbacks)
        activity.setTranslucent(true)
    }

    private fun show() {
        if (!active || background != null) return
        background = activity.window.decorView.background
        activity.window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }

    private fun hide() {
        background?.let(activity.window::setBackgroundDrawable)
        background = null
    }

    /** Ends the gesture; a closing activity stays translucent, so nothing covers the screen below before it is gone. */
    fun end() {
        if (!active || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        active = false
        below = null
        activity.application.unregisterActivityLifecycleCallbacks(callbacks)
        if (activity.isFinishing) return
        hide()
        activity.setTranslucent(false)
    }
}
