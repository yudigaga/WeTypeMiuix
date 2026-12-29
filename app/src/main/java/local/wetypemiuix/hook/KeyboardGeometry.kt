package local.wetypemiuix.hook

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.animation.AnimationUtils
import io.github.libxposed.api.XposedInterface
import java.util.WeakHashMap
import kotlin.math.roundToInt
import local.wetypemiuix.Settings

private fun ClassLoader.hostType(suffix: String): Class<*> = loadClass("com.tencent.wetype.plugin.hld.$suffix")

internal fun scaledKeyboardHeight(height: Int, percent: Int, min: Int, max: Int): Int {
    if (percent == 100 || min <= 0 || max < min || height <= 0) return height
    return (height * (percent / 100f)).roundToInt().coerceIn(min, max)
}

internal fun scaledShadow(color: Int, percent: Int): Int {
    if (percent == 100) return color
    val alpha = (((color ushr 24) * percent + 50) / 100).coerceIn(0, 255)
    return if (alpha == 0) 0 else (alpha shl 24) or (color and 0xffffff)
}

internal class KeyboardHeightScale(private val light: Int, private val dark: Int, night: Boolean) {
    @Volatile var percent = if (night) dark else light
        private set

    fun switchMode(night: Boolean): Boolean {
        val next = if (night) dark else light
        if (percent == next) return false
        percent = next
        return true
    }
}

internal fun XposedInterface.installKeyboardHeight(loader: ClassLoader, version: WeTypeVersion, appearance: ActiveAppearance) {
    val light = appearance.int(Settings.KEY_HEIGHT_SCALE, false)
    val dark = appearance.int(Settings.KEY_HEIGHT_SCALE, true)
    if (light == 100 && dark == 100) return
    val scale = KeyboardHeightScale(light, dark, appearance.night)
    val metrics = loader.loadClass(version.metricsClass)
    val keyboardType = loader.hostType("keyboard.t")
    val padding = metrics.getDeclaredMethod(version.select("G0", "I0"), keyboardType)
    val minHeight = metrics.getDeclaredMethod(version.select("U0", "W0"), keyboardType)
    val maxHeight = metrics.getDeclaredMethod(version.select("O0", "Q0"), keyboardType)
    val adjusting = metrics.getDeclaredMethod(version.select("I1", "K1"))
    val large = metrics.getDeclaredMethod(version.select("V1", "X1"))
    val floatMode = loader.hostType("float.f")
    val floatInstance = floatMode.getDeclaredField("a")
    val floating = floatMode.getDeclaredMethod(version.select("V", "X"))
    val settings = loader.loadClass(version.settingsClass)
    val settingsInstance = settings.getDeclaredField("a")
    val oneHanded = settings.getDeclaredMethod(version.select("p2", "q2"))
    val newPadding = padding.returnType.getDeclaredConstructor()
    val height = padding.returnType.getField("d")
    val otherDimensions = ('e'..'l').map { padding.returnType.getField(it.toString()) }

    fun isDocked(owner: Any?): Boolean = adjusting.invoke(owner) != true && large.invoke(owner) != true &&
        floating.invoke(floatInstance.get(null)) != true && oneHanded.invoke(settingsInstance.get(null)) != true

    if (light != dark) {
        // WeType's layout cache key omits night mode, so a mode change needs a native layout refresh.
        val config = loader.hostType("WxHldService").getDeclaredMethod("onConfigurationChanged", Configuration::class.java)
        val instance = metrics.getDeclaredField("a")
        val resize = metrics.getDeclaredMethod(version.select("H2", "J2"))
        hook(config).intercept { chain ->
            val mode = (chain.getArg(0) as Configuration).uiMode and Configuration.UI_MODE_NIGHT_MASK
            val changed = mode != Configuration.UI_MODE_NIGHT_UNDEFINED &&
                scale.switchMode(mode == Configuration.UI_MODE_NIGHT_YES)
            val result = chain.proceed()
            if (changed) {
                val owner = instance.get(null)
                if (isDocked(owner)) resize.invoke(owner)
            }
            result
        }
    }

    // Layout and hit testing share the cached padding instance.
    hook(padding).intercept { chain ->
        val original = chain.proceed() ?: return@intercept null
        val percent = scale.percent
        val owner = chain.thisObject
        if (percent == 100 || !isDocked(owner)) return@intercept original
        val type = chain.getArg(0)
        val stock = height.getInt(original)
        val scaled = scaledKeyboardHeight(stock, percent, minHeight.invoke(owner, type) as Int, maxHeight.invoke(owner, type) as Int)
        if (scaled == stock) return@intercept original
        newPadding.newInstance().also { copy ->
            height.setInt(copy, scaled)
            for (field in otherDimensions) field.setInt(copy, field.getInt(original))
        }
    }
}

internal const val PRESS_MS = 60
internal const val RELEASE_MS = 100

internal class KeyPress(val down: Boolean, private val since: Long, private val from: Float) {
    private val duration = if (down) PRESS_MS else RELEASE_MS
    fun finished(now: Long) = now - since >= duration
    fun fraction(now: Long): Float {
        val remaining = 1f - ((now - since).toFloat() / duration).coerceIn(0f, 1f)
        val target = if (down) 1f else 0f
        return target + (from - target) * remaining * remaining
    }
}

internal fun keyInset(gapPx: Float, dimension: Int): Int =
    (gapPx * 0.5f).roundToInt().coerceIn(0, (dimension / 4).coerceAtLeast(0))

internal fun XposedInterface.installKeyRendering(loader: ClassLoader, appearance: ActiveAppearance) {
    val spacing = appearance.customized(Settings.KEY_KEY_GAP)
    val animate = appearance.customized(Settings.KEY_PRESS_SCALE)
    if (!spacing && !animate) return
    val keyboard = loader.hostType("keyboard.selfdraw.o")
    val key = loader.hostType("keyboard.selfdraw.j")
    val renderer = loader.hostType("keyboard.selfdraw.drawmethod.c")
    val drawRect = key.getDeclaredMethod("t")
    val onDraw = keyboard.getDeclaredMethod("onDraw", Canvas::class.java)
    var gap = 0f
    var shrink = 0f
    hook(onDraw).intercept { chain ->
        val view = chain.thisObject as View
        if (spacing) gap = appearance.int(Settings.KEY_KEY_GAP) * view.resources.displayMetrics.density
        if (animate) shrink = appearance.int(Settings.KEY_PRESS_SCALE) / 100f
        chain.proceed()
    }
    if (spacing) {
        // Only inset the background and its highlight. Text, layout items and the hit rectangle stay intact.
        for (name in listOf("e", "f")) {
            hook(renderer.getDeclaredMethod(name, Canvas::class.java, key)).intercept { chain ->
                if (gap == 0f) return@intercept chain.proceed()
                val rect = drawRect.invoke(chain.getArg(1)) as Rect
                val inset = keyInset(gap, minOf(rect.width(), rect.height()))
                rect.inset(inset, inset)
                try {
                    chain.proceed()
                } finally {
                    rect.inset(-inset, -inset)
                }
            }
        }
    }
    if (!animate) return
    val parent = key.getDeclaredMethod("W")
    val state = key.getDeclaredMethod("t1", String::class.java)
    val draw = renderer.getDeclaredMethod("a", Canvas::class.java, key)
    val presses = WeakHashMap<Any, KeyPress>()
    hook(state).intercept { chain ->
        val button = chain.thisObject!!
        val down = chain.getArg(0) == "press"
        val previous = presses[button]
        if (shrink <= 0f || !ValueAnimator.areAnimatorsEnabled()) {
            presses.remove(button)
        } else if ((previous?.down ?: false) != down) {
            val now = AnimationUtils.currentAnimationTimeMillis()
            presses[button] = KeyPress(down, now, previous?.fraction(now) ?: 0f)
        }
        chain.proceed()
    }
    hook(draw).intercept { chain ->
        if (shrink == 0f || presses.isEmpty()) return@intercept chain.proceed()
        val button = chain.getArg(1)
        val press = presses[button] ?: return@intercept chain.proceed()
        val now = AnimationUtils.currentAnimationTimeMillis()
        if (!press.finished(now)) {
            (parent.invoke(button) as View).postInvalidateOnAnimation()
        } else if (!press.down) {
            presses.remove(button)
            return@intercept chain.proceed()
        }
        val scale = 1f - shrink * press.fraction(now)
        val rect = drawRect.invoke(button) as Rect
        val canvas = chain.getArg(0) as Canvas
        val save = canvas.save()
        try {
            canvas.scale(scale, scale, rect.exactCenterX(), rect.exactCenterY())
            chain.proceed()
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
