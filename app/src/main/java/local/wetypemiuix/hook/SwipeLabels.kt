package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import io.github.libxposed.api.XposedInterface
import local.wetypemiuix.Settings
import local.wetypemiuix.SwipeBindings
import local.wetypemiuix.isDoublePinKeyboard
import local.wetypemiuix.swipeBindingKey

internal fun XposedInterface.installSwipeLabels(loader: ClassLoader, preferences: SharedPreferences, doublePin: WeTypeDoublePinScheme) {
    val keyboard = Class.forName("com.tencent.wetype.plugin.hld.keyboard.selfdraw.o", false, loader)
    val layoutItem = Class.forName("com.tencent.wetype.plugin.hld.keyboard.selfdraw.k", false, loader)
    val drawKeyboard = keyboard.getDeclaredMethod("draw", Canvas::class.java)
    val keyboardType = keyboard.getMethod("getKeyboardType")
    val visibleKeys = keyboard.getDeclaredMethod("getVisibleKeyLayoutItems")
    val layoutId = layoutItem.getDeclaredField("a").apply { isAccessible = true }
    val layoutBounds = layoutItem.getDeclaredField("c").apply { isAccessible = true }
    val labels = SwipeLabelPainter()

    var cachedBindings: String? = null
    var actions = emptyMap<String, Int>()
    var cachedLabels: String? = null
    var customLabels = emptyMap<Int, String>()

    hook(drawKeyboard).intercept { chain ->
        val result = chain.proceed()
        if (!preferences.getBoolean(Settings.KEY_SHOW_SWIPE_LABELS, false)) return@intercept result

        val storedBindings = preferences.getString(Settings.KEY_SWIPE_BINDINGS, "").orEmpty()
        if (storedBindings != cachedBindings) {
            cachedBindings = storedBindings
            actions = SwipeBindings.parse(storedBindings)
        }
        if (actions.isEmpty()) return@intercept result

        val view = chain.thisObject as View
        val type = (keyboardType.invoke(view) as Enum<*>).name
        val scheme = if (isDoublePinKeyboard(type)) doublePin.current() ?: return@intercept result else null
        val storedLabels = preferences.getString(Settings.KEY_SWIPE_LABELS, "").orEmpty()
        if (storedLabels != cachedLabels) {
            cachedLabels = storedLabels
            customLabels = SwipeBindings.labels(storedLabels)
        }

        val canvas = chain.getArg(0) as Canvas
        val metrics = view.resources.displayMetrics
        val preferredSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, metrics)
        val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        labels.configure(night, metrics.density, preferredSize)
        for (item in visibleKeys.invoke(view) as List<*>) {
            val key = swipeBindingKey(type, layoutId.get(item) as? String, scheme) ?: continue
            val action = actions[key] ?: continue
            val label = customLabels[action] ?: SwipeBindings.defaultLabels.getOrNull(action).orEmpty()
            if (label.isNotEmpty()) labels.draw(canvas, label, layoutBounds.get(item) as Rect)
        }
        result
    }
}

private class SwipeLabelPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val outline = Paint(fill).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private var density = 1f
    private var preferredSize = 10f

    fun configure(night: Boolean, density: Float, preferredSize: Float) {
        this.density = density
        this.preferredSize = preferredSize
        fill.color = if (night) 0xeef5f8ff.toInt() else 0xea263238.toInt()
        outline.color = if (night) 0xb5000000.toInt() else 0xd9ffffff.toInt()
        outline.strokeWidth = density * 1.4f
    }

    fun draw(canvas: Canvas, label: String, bounds: Rect) {
        if (bounds.isEmpty) return
        val maxWidth = bounds.width() - 6f * density
        if (maxWidth <= 0f) return
        fill.textSize = minOf(preferredSize, bounds.height() * 0.19f)
        val width = fill.measureText(label)
        if (width > maxWidth) fill.textSize *= maxWidth / width
        if (fill.textSize < 6f * density) return
        outline.textSize = fill.textSize
        val x = bounds.exactCenterX()
        val y = bounds.bottom - bounds.height() * 0.10f - fill.descent()

        val save = canvas.save()
        try {
            if (canvas.clipRect(bounds)) {
                canvas.drawText(label, x, y, outline)
                canvas.drawText(label, x, y, fill)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
