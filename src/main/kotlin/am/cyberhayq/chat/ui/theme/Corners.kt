package am.cyberhayq.chat.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.preference.PreferenceManager
import kotlin.math.roundToInt

/**
 * "Corners" in Appearance (issue #20): how round the bubbles and the floating bars are, in percent of their own radius.
 * 100 (default, also while never set) is the design as it was; 0 is square. Telegram's "Message corners" sets the bubbles only.
 */
object Corners {
    const val KEY = "tatrak_corners"
    const val DEFAULT = 100
    const val STEP = 10

    fun of(stored: Int?): Int = (stored ?: DEFAULT).coerceIn(0, 100)

    fun set(context: Context, percent: Int) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putInt(KEY, of(percent)).apply()

    @Composable fun remember(): Int = of(rememberPreference(KEY) { if (it.contains(KEY)) it.getInt(KEY, DEFAULT) else null })
}

/** [Corners] as a fraction of each shape's own radius, provided by [TatrakTheme]. */
val LocalCorners = staticCompositionLocalOf { 1f }

/** A floating bar's capsule at the [Corners] setting: Telegram's full capsule at 100 %, square at 0. */
@Composable
fun barShape(): Shape = barShapeOf(LocalCorners.current)

internal fun barShapeOf(corners: Float): Shape = if (corners >= 1f) CircleShape else RoundedCornerShape(percent = (50 * corners).roundToInt())
