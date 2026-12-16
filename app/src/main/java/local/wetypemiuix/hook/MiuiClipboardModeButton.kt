package local.wetypemiuix.hook

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.animation.PathInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

internal class MiuiClipboardModeButton(context: Context, foreground: Int) : ImageButton(context) {
    private val icon = ClipboardModeIcon(foreground, (22 * resources.displayMetrics.density).roundToInt())
    private var transition: ValueAnimator? = null
    private var phrasesTarget: Boolean? = null

    init {
        setPadding(0, 0, 0, 0)
        isFocusable = true
        scaleType = ImageView.ScaleType.CENTER
        setImageDrawable(icon)
        val feedbackSize = (28 * resources.displayMetrics.density).roundToInt()
        val mask = LayerDrawable(arrayOf(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        })).apply {
            setLayerGravity(0, Gravity.CENTER)
            setLayerSize(0, feedbackSize, feedbackSize)
        }
        background = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 44)), null, mask)
    }

    fun showPhrasesTarget(showPhrases: Boolean) {
        val previous = phrasesTarget
        if (previous == showPhrases) return
        phrasesTarget = showPhrases
        val description = if (showPhrases) "切换到常用语" else "切换到剪贴板"
        contentDescription = description
        tooltipText = description
        val current = icon.phraseWeight
        transition?.cancel()
        transition = null
        val target = if (showPhrases) 1f else 0f
        if (previous == null || !isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) {
            icon.phraseWeight = target
        } else {
            transition = ValueAnimator.ofFloat(current, target).apply {
                duration = 200
                interpolator = PathInterpolator(0.2f, 0f, 0.2f, 1f)
                addUpdateListener { icon.phraseWeight = it.animatedValue as Float }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        transition?.cancel()
        transition = null
        icon.phraseWeight = if (phrasesTarget == true) 1f else 0f
        super.onDetachedFromWindow()
    }
}

private class ClipboardModeIcon(foreground: Int, private val size: Int) : Drawable() {
    private val foregroundAlpha = Color.alpha(foreground)
    private var drawableAlpha = 255
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = foreground
        style = Paint.Style.STROKE
        strokeWidth = 1.85f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val clipboard = Path().apply {
        moveTo(8.5f, 5f)
        lineTo(6.5f, 5f)
        quadTo(4.5f, 5f, 4.5f, 7f)
        lineTo(4.5f, 19f)
        quadTo(4.5f, 21f, 6.5f, 21f)
        lineTo(17.5f, 21f)
        quadTo(19.5f, 21f, 19.5f, 19f)
        lineTo(19.5f, 7f)
        quadTo(19.5f, 5f, 17.5f, 5f)
        lineTo(15.5f, 5f)
        addRoundRect(8.5f, 3f, 15.5f, 7f, 1.5f, 1.5f, Path.Direction.CW)
        moveTo(8f, 11.5f)
        lineTo(16f, 11.5f)
        moveTo(8f, 15.5f)
        lineTo(14f, 15.5f)
    }
    private val phrases = Path().apply {
        moveTo(7f, 4.5f)
        lineTo(17f, 4.5f)
        quadTo(20.5f, 4.5f, 20.5f, 8f)
        lineTo(20.5f, 13.5f)
        quadTo(20.5f, 17f, 17f, 17f)
        lineTo(10f, 17f)
        lineTo(6f, 20.5f)
        lineTo(6f, 17f)
        quadTo(3.5f, 16.5f, 3.5f, 13.5f)
        lineTo(3.5f, 8f)
        quadTo(3.5f, 4.5f, 7f, 4.5f)
        close()
        moveTo(8f, 9f)
        lineTo(16f, 9f)
        moveTo(8f, 12.5f)
        lineTo(13.5f, 12.5f)
    }
    var phraseWeight = 0f
        set(value) {
            field = value
            invalidateSelf()
        }

    override fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        drawIcon(canvas, clipboard, 1f - phraseWeight, -1.8f * phraseWeight)
        drawIcon(canvas, phrases, phraseWeight, 1.8f * (1f - phraseWeight))
        canvas.restoreToCount(saved)
    }

    private fun drawIcon(canvas: Canvas, path: Path, weight: Float, offset: Float) {
        if (weight <= 0f) return
        val saved = canvas.save()
        canvas.translate(offset, 0f)
        stroke.alpha = (drawableAlpha * (foregroundAlpha / 255f) * weight).roundToInt()
        canvas.drawPath(path, stroke)
        canvas.restoreToCount(saved)
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
