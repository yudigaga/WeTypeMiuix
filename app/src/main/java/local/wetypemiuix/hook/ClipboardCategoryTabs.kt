package local.wetypemiuix.hook

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt
import local.wetypemiuix.MiuiClipboardCategory

internal class ClipboardCategoryTabs(
    context: Context,
    categories: List<MiuiClipboardCategory?>,
    selected: MiuiClipboardCategory?,
    foreground: Int,
    palette: MiuiClipboardMonetPalette?,
    onSelect: (MiuiClipboardCategory?) -> Unit,
) : HorizontalScrollView(context) {
    private var selectedIndex = categories.indexOf(selected).coerceAtLeast(0)
    private var position = selectedIndex.toFloat()
    private var transition: ValueAnimator? = null
    private val indicator = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette?.selected ?: ColorUtils.setAlphaComponent(foreground, 32)
    }
    private val inset = 1.5f * resources.displayMetrics.density
    private val row = object : LinearLayout(context) {
        override fun dispatchDraw(canvas: Canvas) {
            // Interpolate the measured edges so the pill also follows RTL and width changes.
            val index = position.toInt()
            val from = getChildAt(index)
            val to = getChildAt(index + 1) ?: from
            val fraction = position - index
            val x1 = from.left + (to.left - from.left) * fraction + inset
            val x2 = from.right + (to.right - from.right) * fraction - inset
            val radius = height / 2f - inset
            canvas.drawRoundRect(x1, inset, x2, height - inset, radius, radius, indicator)
            super.dispatchDraw(canvas)
        }
    }

    init {
        isFillViewport = true
        isHorizontalScrollBarEnabled = false
        addView(row, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        val colors = palette?.tabText ?: ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
            intArrayOf(ColorUtils.setAlphaComponent(foreground, 230), ColorUtils.setAlphaComponent(foreground, 170)),
        )
        val padding = (4 * resources.displayMetrics.density).roundToInt()
        categories.forEachIndexed { index, category ->
            val tab = TextView(context).apply {
                text = category?.label ?: "全部"
                gravity = Gravity.CENTER
                maxLines = 1
                isFocusable = true
                includeFontPadding = false
                textSize = 13f
                setPadding(padding, 0, padding, 0)
                setTextColor(colors)
                isSelected = index == selectedIndex
                paint.isFakeBoldText = isSelected
                setOnClickListener {
                    if (index == selectedIndex) return@setOnClickListener
                    select(index)
                    onSelect(category)
                }
            }
            row.addView(tab, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT, 1f))
        }
    }

    private fun select(index: Int) {
        selectedIndex = index
        for (i in 0 until row.childCount) {
            val tab = row.getChildAt(i) as TextView
            tab.isSelected = i == index
            tab.paint.isFakeBoldText = tab.isSelected
        }
        val animate = isAttachedToWindow && isLaidOut && ValueAnimator.areAnimatorsEnabled()
        revealSelection(animate)
        transition?.cancel()
        transition = null
        if (animate) {
            transition = ValueAnimator.ofFloat(position, index.toFloat()).apply {
                duration = 200
                interpolator = PathInterpolator(0.2f, 0f, 0.2f, 1f)
                addUpdateListener {
                    position = it.animatedValue as Float
                    row.invalidate()
                }
                start()
            }
        } else {
            position = index.toFloat()
            row.invalidate()
        }
    }

    private fun revealSelection(animate: Boolean) {
        val tab = row.getChildAt(selectedIndex)
        val target = when {
            tab.left < scrollX -> tab.left
            tab.right > scrollX + width -> tab.right - width
            else -> scrollX
        }
        if (animate) smoothScrollTo(target, 0) else scrollTo(target, 0)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) revealSelection(false)
    }

    override fun onDetachedFromWindow() {
        transition?.cancel()
        transition = null
        position = selectedIndex.toFloat()
        super.onDetachedFromWindow()
    }
}
