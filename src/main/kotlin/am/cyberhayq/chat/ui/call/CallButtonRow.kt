package am.cyberhayq.chat.ui.call

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.StringRes
import kotlin.math.ceil

/**
 * The buttons of a running call with a name under each, as in Telegram (VoIpSwitchLayout): the text of the button's
 * `android:tag`, drawn with the button, so it comes and goes with it. TalkBack reads the content descriptions instead.
 */
class CallButtonRow(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {

    private val paint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
            // over the other side's video
            setShadowLayer(dp(2f), 0f, 0f, 0x80000000.toInt())
        }

    init {
        // the names' own line under the buttons; drawn in the padding
        clipToPadding = false
        setPadding(0, 0, 0, ceil(dp(GAP) + paint.fontSpacing).toInt())
    }

    fun setLabel(button: View, @StringRes label: Int) {
        button.tag = context.getString(label)
        invalidate()
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        val more = super.drawChild(canvas, child, drawingTime)
        val label = child.tag as? String ?: return more
        val margins = child.layoutParams as MarginLayoutParams
        val room = child.width + margins.leftMargin + margins.rightMargin - dp(2f)
        val text = TextUtils.ellipsize(label, paint, room, TextUtils.TruncateAt.END).toString()
        canvas.drawText(text, child.left + child.width / 2f, child.bottom + dp(GAP) - paint.fontMetrics.ascent, paint)
        return more
    }

    private fun dp(value: Float) = value * resources.displayMetrics.density

    private companion object {
        const val GAP = 6f
    }
}
