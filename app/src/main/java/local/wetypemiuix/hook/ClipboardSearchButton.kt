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
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

private val toolbarCurve = PathInterpolator(0.2f, 0f, 0.2f, 1f)

internal fun ViewGroup.animateClipboardChange() {
    if (!isLaidOut || !isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) return
    TransitionManager.beginDelayedTransition(this, TransitionSet().apply {
        addTransition(ChangeBounds())
        addTransition(Fade())
        duration = 200
        interpolator = toolbarCurve
    })
}

internal fun PopupWindow.animateClipboardPopup() {
    if (!ValueAnimator.areAnimatorsEnabled()) return
    enterTransition = Fade(Fade.IN).apply { duration = 180 }
    exitTransition = Fade(Fade.OUT).apply { duration = 140 }
}

internal class ClipboardActionRow(context: Context, color: Int, surface: Int? = null) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val cell = (36 * density).roundToInt()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = surface ?: ColorUtils.setAlphaComponent(color, 20)
    }
    private val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = ColorUtils.setAlphaComponent(color, 36)
        strokeWidth = (0.6f * density).coerceAtLeast(1f)
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
    }

    fun addAction(view: View) = addView(view, LayoutParams(cell, cell))

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Xiaomi's page switch shares the layout anchor but sits outside the action group.
        val leading = if (getChildAt(0) is MiuiClipboardModeButton) cell else 0
        val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) 0f else leading.toFloat()
        val right = if (layoutDirection == LAYOUT_DIRECTION_RTL) (width - leading).toFloat() else width.toFloat()
        val y = height / 2f
        val radius = minOf(y, 16f * density)
        canvas.drawRoundRect(left, y - radius, right, y + radius, radius, radius, fill)
        var x = left + cell
        while (x < right - cell / 2f) {
            canvas.drawLine(x, y - 7f * density, x, y + 7f * density, divider)
            x += cell
        }
    }
}

internal enum class ClipboardGlyph { Search, Close, Manage, Clear }

internal open class ClipboardActionButton(
    context: Context,
    private val foreground: Int,
    glyph: ClipboardGlyph,
    description: String,
) : ImageButton(context) {
    private val iconSize = (22 * resources.displayMetrics.density).roundToInt()
    private val feedbackSize = (28 * resources.displayMetrics.density).roundToInt()

    init {
        setPadding(0, 0, 0, 0)
        scaleType = ImageView.ScaleType.CENTER
        isFocusable = true
        setIcon(glyph, description)
    }

    protected fun setIcon(glyph: ClipboardGlyph, description: String) {
        contentDescription = description
        tooltipText = description
        setImageDrawable(ClipboardToolIcon(foreground, iconSize, glyph))
        background = RippleDrawable(
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 44)),
            if (isSelected || glyph == ClipboardGlyph.Close) circle(ColorUtils.setAlphaComponent(foreground, 32)) else null,
            circle(Color.WHITE),
        )
    }

    fun showFilter(active: Boolean) {
        isSelected = active
        setIcon(ClipboardGlyph.Manage, if (active) "剪贴板管理，筛选已开启" else "剪贴板管理")
    }

    private fun circle(color: Int): Drawable = LayerDrawable(arrayOf(GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    })).apply {
        setLayerGravity(0, Gravity.CENTER)
        setLayerSize(0, feedbackSize, feedbackSize)
    }
}

internal class ClipboardSearchButton(context: Context, foreground: Int, close: Boolean = false) : ClipboardActionButton(
    context, foreground, if (close) ClipboardGlyph.Close else ClipboardGlyph.Search, if (close) "退出搜索" else "搜索剪贴板",
) {
    fun showClose(close: Boolean) {
        setIcon(if (close) ClipboardGlyph.Close else ClipboardGlyph.Search, if (close) "退出搜索" else "搜索剪贴板")
        animate().cancel()
        if (isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
            rotation = if (close) -45f else 45f
            animate().rotation(0f).setDuration(200).setInterpolator(toolbarCurve).start()
        } else rotation = 0f
    }
}

private class ClipboardToolIcon(color: Int, private val size: Int, glyph: ClipboardGlyph) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 1.85f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val lines = Path().apply {
        when (glyph) {
            ClipboardGlyph.Search -> {
                addCircle(10.5f, 10.5f, 6.25f, Path.Direction.CW)
                moveTo(15f, 15f)
                lineTo(20f, 20f)
            }
            ClipboardGlyph.Close -> {
                moveTo(6.5f, 6.5f)
                lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f)
                lineTo(6.5f, 17.5f)
            }
            ClipboardGlyph.Manage -> {
                for ((x, y) in listOf(9f to 8f, 15f to 16f)) {
                    moveTo(3.5f, y)
                    lineTo(x - 2.5f, y)
                    addCircle(x, y, 2.5f, Path.Direction.CW)
                    moveTo(x + 2.5f, y)
                    lineTo(20.5f, y)
                }
            }
            ClipboardGlyph.Clear -> {
                moveTo(4f, 6.5f)
                lineTo(20f, 6.5f)
                moveTo(9f, 6.5f)
                lineTo(9.75f, 3.5f)
                lineTo(14.25f, 3.5f)
                lineTo(15f, 6.5f)
                moveTo(6f, 6.5f)
                lineTo(7f, 18.5f)
                quadTo(7.1f, 20.5f, 9f, 20.5f)
                lineTo(15f, 20.5f)
                quadTo(16.9f, 20.5f, 17f, 18.5f)
                lineTo(18f, 6.5f)
                moveTo(10f, 10.5f)
                lineTo(10.25f, 16.5f)
                moveTo(14f, 10.5f)
                lineTo(13.75f, 16.5f)
            }
        }
    }

    override fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        canvas.drawPath(lines, stroke)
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
