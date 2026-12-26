package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import local.wetypemiuix.Settings
import local.wetypemiuix.SwipeBindings
import local.wetypemiuix.SwipeDoublePinScheme
import local.wetypemiuix.SwipeStroke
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
    val skin = HostMonetSkin(loader)
    val int = Int::class.javaPrimitiveType!!
    val layout = keyboard.getDeclaredMethod("onLayout", Boolean::class.javaPrimitiveType, int, int, int, int)
    val painter = SwipeLabelPainter()
    var owner: WeakReference<View>? = null
    var cached: SwipeLabelLayout? = null
    var labels = emptyList<DrawLabel>()

    // The host creates a fresh layout list on every query, even if the keyboard hasn't moved.
    hook(layout).intercept { chain ->
        val result = chain.proceed()
        if (owner?.get() === chain.thisObject) cached = null
        result
    }

    hook(drawKeyboard).intercept { chain ->
        val result = chain.proceed()
        if (!preferences.getBoolean(Settings.KEY_SHOW_SWIPE_LABELS, false)) return@intercept result
        val bindings = preferences.getString(Settings.KEY_SWIPE_BINDINGS, "").orEmpty()
        if (bindings.isEmpty()) return@intercept result
        val view = chain.thisObject as View
        val type = (keyboardType.invoke(view) as Enum<*>).name
        val scheme = if (isDoublePinKeyboard(type)) doublePin.current() ?: return@intercept result else null
        val metrics = view.resources.displayMetrics
        val textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
            preferences.swipeInt(Settings.KEY_SWIPE_LABEL_SIZE).toFloat(), metrics)
        val night = skin.night(view.resources)
        val color = if (preferences.getBoolean(Settings.KEY_SWIPE_CUSTOM_COLOR, false)) {
            preferences.swipeInt(Settings.KEY_SWIPE_LABEL_COLOR)
        } else if (night) 0xeef5f8ff.toInt() else 0xea263238.toInt()
        val frame = SwipeLabelLayout(type, scheme, bindings, preferences.getString(Settings.KEY_SWIPE_LABELS, "").orEmpty(),
            metrics.density, textSize, night, color, preferences.swipeInt(Settings.KEY_SWIPE_LABEL_X),
            preferences.swipeInt(Settings.KEY_SWIPE_LABEL_Y))
        if (owner?.get() !== view || cached != frame) {
            val actions = SwipeBindings.parse(bindings)
            val custom = SwipeBindings.labels(frame.labels)
            painter.configure(frame)
            labels = buildList {
                for (item in visibleKeys.invoke(view) as List<*>) {
                    val key = swipeBindingKey(type, layoutId.get(item) as? String, scheme) ?: continue
                    val bounds = Rect(layoutBounds.get(item) as Rect)
                    for (up in listOf(false, true)) {
                        val label = swipeLabel(key, up, actions, custom) ?: continue
                        painter.prepare(label, bounds, up, frame)?.let(::add)
                    }
                }
            }
            owner = WeakReference(view)
            cached = frame
        }
        val canvas = chain.getArg(0) as Canvas
        for (label in labels) painter.draw(canvas, label)
        result
    }
}

internal data class SwipeLabelLayout(
    val type: String,
    val scheme: SwipeDoublePinScheme?,
    val bindings: String,
    val labels: String,
    val density: Float,
    val textSize: Float,
    val night: Boolean,
    val color: Int,
    val offsetX: Int,
    val offsetY: Int,
)

internal fun swipeLabel(key: String, up: Boolean, actions: Map<String, Int>, labels: Map<Int, String>): String? {
    fun label(stroke: SwipeStroke): String? {
        val action = actions[stroke.slot(key)] ?: return null
        return labels[action] ?: SwipeBindings.defaultLabels[action]
    }
    val plain = label(if (up) SwipeStroke.Up else SwipeStroke.Down)
    val hold = label(if (up) SwipeStroke.HoldUp else SwipeStroke.HoldDown) ?: return plain
    return if (plain == null) "长$hold" else "$plain·长$hold"
}

private data class DrawLabel(val text: String, val bounds: Rect, val size: Float, val x: Float, val y: Float)

private class SwipeLabelPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val outline = Paint(fill).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    fun configure(frame: SwipeLabelLayout) {
        fill.color = frame.color
        outline.color = if (frame.night) 0xb5000000.toInt() else 0xd9ffffff.toInt()
        outline.strokeWidth = frame.density * 1.4f
    }

    fun prepare(label: String, bounds: Rect, up: Boolean, frame: SwipeLabelLayout): DrawLabel? {
        val maxWidth = bounds.width() - 4f * frame.density
        if (bounds.isEmpty || maxWidth <= 0f) return null
        fill.textSize = minOf(frame.textSize, bounds.height() * 0.28f)
        val width = fill.measureText(label)
        if (width > maxWidth) fill.textSize *= maxWidth / width
        val x = bounds.exactCenterX() + frame.offsetX * frame.density
        val inset = bounds.height() * 0.08f
        val y = if (up) bounds.top + inset - fill.ascent() else bounds.bottom - inset - fill.descent()
        return DrawLabel(label, bounds, fill.textSize, x, y + frame.offsetY * frame.density)
    }

    fun draw(canvas: Canvas, label: DrawLabel) {
        fill.textSize = label.size
        outline.textSize = label.size
        val save = canvas.save()
        try {
            if (canvas.clipRect(label.bounds)) {
                canvas.drawText(label.text, label.x, label.y, outline)
                canvas.drawText(label.text, label.x, label.y, fill)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
