package am.cyberhayq.chat.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.Activities

/**
 * Picks dark or light status bar icons for the screen on top. On leave it puts back what the
 * classic XML screens use ([Activities.setStatusAndNavigationBarColors]: dark icons in light
 * mode), but only if no other screen has set icons since: the list is disposed after the chat's
 * enter animation and must not overwrite the chat's choice.
 */
@Composable
fun StatusBarIcons(dark: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, dark) {
        val window = view.activity()?.window
        if (window == null) {
            onDispose {}
        } else {
            val controller = WindowCompat.getInsetsController(window, view)
            val decor = window.decorView
            // not read back from the controller: the classic screens set the legacy view flag,
            // which the controller does not report
            val classic = !Activities.isNightMode(view.context)
            val token = Any()
            decor.setTag(R.id.tatrak_status_bar_owner, token)
            controller.isAppearanceLightStatusBars = dark
            onDispose {
                if (decor.getTag(R.id.tatrak_status_bar_owner) === token) {
                    decor.setTag(R.id.tatrak_status_bar_owner, null)
                    controller.isAppearanceLightStatusBars = classic
                }
            }
        }
    }
}

/** The navigation bar as it was before the first [NavigationBarStyle] took it; also the owner's identity (by reference). */
private data class SavedNavigationBar(val color: Int, val contrast: Boolean)

private fun View.activity(): Activity? {
    var context = context
    while (context is ContextWrapper && context !is Activity) {
        context = context.baseContext
    }
    return context as? Activity
}

/**
 * A screen that draws under the navigation bar (the chat with floating bars) takes it over: transparent, without the
 * system's contrast scrim (a near-opaque strip on three-button navigation, public issue #21), icons dark or light by
 * [darkIcons]. Like [StatusBarIcons], the last screen to set it owns it, and only the owner restores the values saved on entry.
 */
@Composable
fun NavigationBarStyle(darkIcons: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, darkIcons) {
        val window = view.activity()?.window
        if (window == null) {
            onDispose {}
        } else {
            val controller = WindowCompat.getInsetsController(window, view)
            val decor = window.decorView
            // a screen that takes over from a still-shown one keeps that one's saved values, not the transparent bar it set
            val saved =
                decor.getTag(R.id.tatrak_nav_bar_owner) as? SavedNavigationBar
                    ?: SavedNavigationBar(
                        window.navigationBarColor,
                        Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced,
                    )
            val owner = saved.copy()
            // not read back from the controller, as in StatusBarIcons: the classic screens set the legacy view flag
            val classic = !Activities.isNightMode(view.context)
            decor.setTag(R.id.tatrak_nav_bar_owner, owner)
            // API 35+ reads the colour back as transparent but still tints the three-button scrim with it: leave it alone there
            if (Build.VERSION.SDK_INT < 35) window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            controller.isAppearanceLightNavigationBars = darkIcons
            onDispose {
                if (decor.getTag(R.id.tatrak_nav_bar_owner) === owner) {
                    decor.setTag(R.id.tatrak_nav_bar_owner, null)
                    if (Build.VERSION.SDK_INT < 35) window.navigationBarColor = owner.color
                    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = owner.contrast
                    controller.isAppearanceLightNavigationBars = classic
                }
            }
        }
    }
}
