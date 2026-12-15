package local.wetypemiuix.hook

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

internal class ClipboardSearchButton(
    context: Context,
    private val foreground: Int,
    close: Boolean = false,
) : ImageButton(context) {
    private val iconSize = (22 * resources.displayMetrics.density).roundToInt()
    private val feedbackSize = (28 * resources.displayMetrics.density).roundToInt()

    init {
        setPadding(0, 0, 0, 0)
        scaleType = ImageView.ScaleType.CENTER
        showClose(close)
    }

    fun showClose(close: Boolean) {
        contentDescription = if (close) "退出搜索" else "搜索剪贴板"
        setImageDrawable(ClipboardSearchIcon(foreground, iconSize, close))
        background = RippleDrawable(
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 44)),
            if (close) circle(ColorUtils.setAlphaComponent(foreground, 20)) else null,
            circle(Color.WHITE),
        )
    }

    private fun circle(color: Int): Drawable = LayerDrawable(arrayOf(GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    })).apply {
        setLayerGravity(0, Gravity.CENTER)
        setLayerSize(0, feedbackSize, feedbackSize)
    }
}

private class ClipboardSearchIcon(color: Int, private val size: Int, private val close: Boolean) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 1.9f
        strokeCap = Paint.Cap.ROUND
    }

    override fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        if (close) {
            canvas.drawLine(6.5f, 6.5f, 17.5f, 17.5f, stroke)
            canvas.drawLine(17.5f, 6.5f, 6.5f, 17.5f, stroke)
        } else {
            canvas.drawCircle(10.5f, 10.5f, 5.75f, stroke)
            canvas.drawLine(14.6f, 14.6f, 19.5f, 19.5f, stroke)
        }
        canvas.restoreToCount(saved)
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size

    override fun setAlpha(alpha: Int) {
        stroke.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
