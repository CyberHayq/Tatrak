package eu.siacs.conversations.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.google.android.material.color.MaterialColors

/**
 * Tatrak: window setup for the restyled [RtpSessionActivity]. The gradient runs behind transparent
 * system bars with light icons in both themes, and the toolbar title is hidden because the call
 * state is shown under the name instead, and the gradient follows the accent. Nothing here touches the call itself.
 */
internal object CallScreenStyle {

    @JvmStatic
    fun apply(activity: AppCompatActivity, root: View) {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        activity.supportActionBar?.setDisplayShowTitleEnabled(false)
        // the accent of the activity's theme (BaseActivity's overlay or dynamic colours), not the root's dark overlay
        val primary = MaterialColors.getColor(activity, androidx.appcompat.R.attr.colorPrimary, Color.BLUE)
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, gradient(primary))
    }

    /**
     * The call background around the accent's hue (owner, 2026-12-08), as the former fixed teal, blue and violet sweep
     * did around blue: a fixed lightness and capped saturation keep white text readable for any accent, light or dark.
     */
    @JvmStatic
    fun gradient(primary: Int): IntArray {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(primary, it) }
        return intArrayOf(
            ColorUtils.HSLToColor(floatArrayOf((hsl[0] + 325f) % 360f, minOf(hsl[1], 0.56f), 0.28f)),
            ColorUtils.HSLToColor(floatArrayOf(hsl[0], minOf(hsl[1], 0.45f), 0.31f)),
            ColorUtils.HSLToColor(floatArrayOf((hsl[0] + 35f) % 360f, minOf(hsl[1], 0.36f), 0.33f)),
        )
    }
}
