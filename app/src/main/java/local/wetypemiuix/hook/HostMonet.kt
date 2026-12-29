package local.wetypemiuix.hook

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.util.AttributeSet
import android.util.Log
import android.util.TypedValue
import io.github.libxposed.api.XposedInterface
import java.util.Collections
import java.util.WeakHashMap
import local.wetypemiuix.Settings
import local.wetypemiuix.appearanceKey

internal fun Context.isNightUi(): Boolean = resources.isNight()

internal fun SharedPreferences.usesKeyboardMonet(assets: HostMonetAssets): Boolean {
    val dark = getBoolean(Settings.KEY_SEPARATE_DARK, false) && assets.night
    return getInt(appearanceKey(Settings.KEY_KEY_THEME, dark), 0) == Settings.THEME_MONET
}

internal class HostMonetSkin(loader: ClassLoader) {
    private val owner = Class.forName("com.tencent.wetype.plugin.hld.skin.e", false, loader)
    private val current = owner.getDeclaredMethod("d")
    private val dark = owner.getDeclaredMethod("l")

    fun theme(): Resources.Theme? = try {
        current.invoke(null) as? Resources.Theme
    } catch (_: ReflectiveOperationException) {
        null
    }

    fun night(resources: Resources, theme: Resources.Theme? = null): Boolean {
        if (theme != null) {
            val key = TypedValue()
            // The host can prebuild a dark theme while the current keyboard is light.
            if (theme.resolveAttribute(STOCK_CANDIDATE_SURFACE, key, false)) {
                when (weTypeMonetColorRole(key.referencedId(), false)) {
                    MonetToneRole.SurfaceContainerLowestLight -> return false
                    MonetToneRole.SurfaceContainerHighestDark -> return true
                    else -> Unit
                }
            }
        }
        return try {
            dark.invoke(null) as? Boolean ?: resources.isNight()
        } catch (_: ReflectiveOperationException) {
            resources.isNight()
        }
    }
}

private class HostMonetColors(private val skin: HostMonetSkin, private val assets: HostMonetAssets) {
    private val verifiedResources = WeakHashMap<Resources, MutableSet<Int>>()
    private val originalFrostedStops = WeakHashMap<GradientDrawable, IntArray>()
    private val loadingDrawable = ThreadLocal<Int>()

    private fun isHostResource(resources: Resources, id: Int): Boolean {
        if (id ushr 24 != 0x7f) return false
        return synchronized(verifiedResources) {
            val verified = verifiedResources.getOrPut(resources) { mutableSetOf() }
            if (id in verified) return@synchronized true
            try {
                if (resources.getResourcePackageName(id) != HOST_PACKAGE) return@synchronized false
                verified.add(id)
                true
            } catch (_: Resources.NotFoundException) {
                // Tinker may finish attaching the host table after the first resource reads.
                false
            }
        }
    }

    fun forAttribute(theme: Resources.Theme, id: Int): Int? {
        if (id == 0) return null
        val raw = TypedValue()
        if (!theme.resolveAttribute(id, raw, false)) return null
        return forResource(theme.resources, raw.referencedId(), theme)
    }

    fun forResource(resources: Resources, id: Int, theme: Resources.Theme? = null): Int? {
        if (!id.isWeTypeColorId() || !isHostResource(resources, id)) return null
        var raw: TypedValue? = null
        // An alias may be mapped to a different role than the original color it points to.
        val mapped = firstWeTypeMonetColor(id) { candidate ->
            val next = raw ?: TypedValue().also { raw = it }
            try {
                resources.getValue(candidate, next, false)
            } catch (_: Resources.NotFoundException) {
                return@firstWeTypeMonetColor 0
            }
            if (next.type == TypedValue.TYPE_REFERENCE) next.data else 0
        } ?: return null
        val light = weTypeMonetColorRole(mapped, false) ?: return null
        val dark = weTypeMonetColorRole(mapped, true) ?: light
        return assets.color(if (light != dark && skin.night(resources, theme)) dark else light)
    }

    private fun replaceDrawable(resources: Resources, id: Int, key: Int, theme: Resources.Theme?): Drawable? {
        val replacement = weTypeMonetDrawable(key)
        if (replacement == 0 || !isHostResource(resources, id)) return null
        val drawable = assets.drawable(replacement) ?: return null
        if (key == 0x7f0801c0 || key == 0x7f0801c1) {
            val role = if (skin.night(resources, theme)) MonetToneRole.OnSurfaceDark else MonetToneRole.OnSurfaceLight
            drawable.setTint(assets.color(role))
        }
        return drawable
    }

    fun drawable(resources: Resources, id: Int, theme: Resources.Theme?, version: WeTypeVersion, original: () -> Any?): Any? {
        val key = version.monetDrawableKey(id)
        if (key == 0) return original()
        val previous = loadingDrawable.get()
        if (previous == id) return original()
        loadingDrawable.set(id)
        return try {
            replaceDrawable(resources, id, key, theme) ?: tintDrawable(resources, id, key, theme, original())
        } finally {
            if (previous == null) loadingDrawable.remove() else loadingDrawable.set(previous)
        }
    }

    private fun tintDrawable(resources: Resources, id: Int, key: Int, theme: Resources.Theme?, value: Any?): Any? {
        val drawable = value as? Drawable ?: return value
        val frosted = when (key) {
            0x7f080316, 0x7f080382 -> MonetToneRole.SecondaryContainerLight
            0x7f080317, 0x7f080383 -> MonetToneRole.SecondaryContainerDark
            else -> null
        }
        if (frosted != null && drawable is GradientDrawable && isHostResource(resources, id)) {
            val gradient = drawable.mutate() as GradientDrawable
            val stops = synchronized(originalFrostedStops) {
                originalFrostedStops[gradient] ?: gradient.colors?.also { originalFrostedStops[gradient] = it.copyOf() }
            } ?: return gradient
            val tone = assets.color(frosted)
            val night = frosted == MonetToneRole.SecondaryContainerDark
            gradient.colors = IntArray(stops.size) { index -> tintMonetFrostedStop(stops[index], tone, night) }
            return gradient
        }
        val deck = when (key) {
            0x7f080318, 0x7f080384, 0x7f080386, 0x7f080388 -> MonetToneRole.SurfaceContainerLight
            0x7f080319, 0x7f080385, 0x7f080387, 0x7f080389 -> MonetToneRole.SurfaceContainerDark
            else -> null
        }
        if (deck != null && isHostResource(resources, id)) {
            val tinted = drawable.mutate()
            val surface = if (tinted is LayerDrawable) tinted.getDrawable(0) else tinted
            if (surface is GradientDrawable) {
                val base = assets.color(deck)
                val stops = surface.colors
                if (stops == null) surface.setColor(base)
                else surface.colors = IntArray(stops.size) { index ->
                    (stops[index] and 0xff000000.toInt()) or (base and 0x00ffffff)
                }
                if (tinted is LayerDrawable && tinted.numberOfLayers == 2) tinted.getDrawable(1).alpha = 0
            }
            return tinted
        }
        if (key == 0x7f0800a5 && drawable is GradientDrawable && isHostResource(resources, id)) {
            val color = if (Build.VERSION.SDK_INT >= 34) {
                try {
                    assets.paletteResources().getColor(android.R.color.system_primary_fixed_dim, null)
                } catch (_: Resources.NotFoundException) {
                    assets.color(MonetToneRole.PrimaryDark)
                }
            } else assets.color(MonetToneRole.PrimaryDark)
            return (drawable.mutate() as GradientDrawable).apply { setColor(color) }
        }
        val foreground = when (key) {
            0x7f0801c0, 0x7f0801c1 -> if (skin.night(resources, theme)) MonetToneRole.OnSurfaceDark else MonetToneRole.OnSurfaceLight
            0x7f08015e, 0x7f0801c2, 0x7f0801c4, 0x7f0801c7, 0x7f0801c9, 0x7f0801cb,
            0x7f0801d2, 0x7f08020f, 0x7f0802d1 -> MonetToneRole.OnSurfaceLight
            0x7f0801c3, 0x7f0801c5, 0x7f0801c8, 0x7f0801cc, 0x7f0801d3,
            0x7f080210, 0x7f0802d2 -> MonetToneRole.OnSurfaceDark
            else -> null
        }
        return if (foreground != null && isHostResource(resources, id)) {
            drawable.mutate().apply { setTint(assets.color(foreground)) }
        } else drawable
    }
}

internal fun XposedInterface.installMonetResourceColors(
    loader: ClassLoader,
    version: WeTypeVersion,
    preferences: SharedPreferences,
    assets: HostMonetAssets,
) {
    val skin = HostMonetSkin(loader)
    val colors = HostMonetColors(skin, assets)
    val themeType = Resources.Theme::class.java
    val int = Int::class.javaPrimitiveType!!
    val bool = Boolean::class.javaPrimitiveType!!
    fun enabled() = preferences.usesKeyboardMonet(assets)
    val typedReferences = Collections.synchronizedMap(WeakHashMap<TypedArray, IntArray>())

    fun rememberReferences(attrs: AttributeSet?, styleable: IntArray, array: Any?) {
        if (!enabled() || attrs == null || array !is TypedArray) return
        var direct: IntArray? = null
        for (index in 0 until attrs.attributeCount) {
            val id = attrs.getAttributeResourceValue(index, 0)
            if (!id.isWeTypeColorId() && assets.inflationColor(id) == null) continue
            val position = styleable.indexOf(attrs.getAttributeNameResource(index))
            if (position < 0) continue
            val row = direct ?: IntArray(styleable.size).also { direct = it }
            row[position] = id
        }
        direct?.let { typedReferences[array] = it }
    }

    hook(themeType.getMethod("resolveAttribute", int, TypedValue::class.java, bool)).intercept { chain ->
        val result = chain.proceed()
        if (result == true && chain.getArg(2) == true && enabled()) {
            val value = chain.getArg(1) as TypedValue
            val attribute = chain.getArg(0) as Int
            if (value.resourceId.isWeTypeColorId() ||
                (attribute ushr 16 == 0x7f04 && value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT)
            ) {
                colors.forAttribute(chain.thisObject as Resources.Theme, attribute)?.let { color ->
                    value.type = TypedValue.TYPE_INT_COLOR_ARGB8
                    value.data = color
                    value.string = null
                }
            }
        }
        result
    }

    for (name in listOf("getColor", "getColorStateList")) {
        hook(Resources::class.java.getMethod(name, int, themeType)).intercept { chain ->
            if (!enabled()) return@intercept chain.proceed()
            val color = colors.forResource(chain.thisObject as Resources, chain.getArg(0) as Int, chain.getArg(1) as? Resources.Theme)
            if (color == null) chain.proceed() else if (name == "getColor") color else ColorStateList.valueOf(color)
        }
    }

    hook(Resources::class.java.getMethod("obtainAttributes", AttributeSet::class.java, IntArray::class.java)).intercept { chain ->
        val result = chain.proceed()
        rememberReferences(chain.getArg(0) as? AttributeSet, chain.getArg(1) as IntArray, result)
        result
    }
    hook(themeType.getMethod("obtainStyledAttributes", AttributeSet::class.java, IntArray::class.java, int, int)).intercept { chain ->
        val result = chain.proceed()
        rememberReferences(chain.getArg(0) as? AttributeSet, chain.getArg(1) as IntArray, result)
        result
    }
    hook(TypedArray::class.java.getMethod("recycle")).intercept { chain ->
        typedReferences.remove(chain.thisObject as TypedArray)
        chain.proceed()
    }
    val colorReaders = listOf(
        TypedArray::class.java.getMethod("getColor", int, int),
        TypedArray::class.java.getMethod("getColorStateList", int),
        TypedArray::class.java.getMethod("getDrawable", int),
    ) + listOfNotNull(TypedArray::class.java.declaredMethods.singleOrNull {
        it.name == "getComplexColor" && it.parameterTypes.contentEquals(arrayOf(int))
    })
    for (method in colorReaders) {
        hook(method).intercept { chain ->
            if (!enabled()) return@intercept chain.proceed()
            val array = chain.thisObject as TypedArray
            val index = chain.getArg(0) as Int
            val direct = typedReferences[array]?.getOrNull(index)?.takeUnless { it == 0 }
            val id = direct ?: array.getResourceId(index, 0)
            val color = assets.inflationColor(id) ?: colors.forResource(array.resources, id)
            when {
                color == null -> chain.proceed()
                method.name == "getColor" -> color
                method.name == "getDrawable" -> ColorDrawable(color)
                else -> ColorStateList.valueOf(color)
            }
        }
    }

    hook(Resources::class.java.getMethod("getDrawable", int, themeType)).intercept { chain ->
        if (!enabled()) return@intercept chain.proceed()
        val resources = chain.thisObject as Resources
        val id = chain.getArg(0) as Int
        val theme = chain.getArg(1) as? Resources.Theme
        colors.drawable(resources, id, theme, version) { chain.proceed() }
    }
    hook(Resources::class.java.getMethod("getDrawableForDensity", int, int, themeType)).intercept { chain ->
        if (!enabled()) return@intercept chain.proceed()
        val resources = chain.thisObject as Resources
        val id = chain.getArg(0) as Int
        val theme = chain.getArg(2) as? Resources.Theme
        colors.drawable(resources, id, theme, version) { chain.proceed() }
    }
    val drawableHelper = Class.forName("com.tencent.wetype.skin.utils.e", false, loader)
    hook(drawableHelper.getDeclaredMethod("a", Context::class.java, int)).intercept { chain ->
        if (!enabled()) return@intercept chain.proceed()
        val context = chain.getArg(0) as Context
        val id = chain.getArg(1) as Int
        val theme = skin.theme()
        colors.drawable(context.resources, id, theme, version) { chain.proceed() }
    }

    val ui = Class.forName(version.metricsClass, false, loader)
    val attributeColor = ui.getDeclaredMethod(version.select("W", "Y"), Context::class.java, int)
    val resourceColor = ui.getDeclaredMethod(version.select("X", "Z"), Context::class.java, int)
    val namedColor = ui.getDeclaredMethod(version.select("Y", "a0"), Context::class.java, String::class.java, String::class.java)
    for (method in listOf(attributeColor, resourceColor, namedColor)) {
        hook(method).intercept { chain ->
            if (!enabled()) return@intercept chain.proceed()
            val context = chain.getArg(0) as Context
            val color = when (method) {
                attributeColor -> skin.theme()?.let { theme -> colors.forAttribute(theme, chain.getArg(1) as Int) }
                resourceColor -> colors.forResource(context.resources, chain.getArg(1) as Int)
                else -> {
                    val raw = chain.getArg(1) as? String ?: return@intercept chain.proceed()
                    when {
                        raw.startsWith("@color/") -> colors.forResource(context.resources,
                            context.resources.getIdentifier(raw.substringAfter('/'), "color", HOST_PACKAGE))
                        raw.startsWith("?attr/") || raw.startsWith("@attr/") -> skin.theme()?.let { theme ->
                            colors.forAttribute(theme, theme.resources.getIdentifier(raw.substringAfter('/'), "attr", HOST_PACKAGE))
                        }
                        else -> null
                    }
                }
            }
            color ?: chain.proceed()
        }
    }
}

internal fun XposedInterface.installMonetInputInsetFill(
    loader: ClassLoader,
    version: WeTypeVersion,
    preferences: SharedPreferences,
    assets: HostMonetAssets,
) {
    val skin = HostMonetSkin(loader)
    val service = Class.forName("com.tencent.wetype.plugin.hld.WxHldService", false, loader)
    val setFill = service.getDeclaredMethod(version.select("q1", "r1"))
    val insetDrawable = service.getDeclaredField("u").apply { isAccessible = true }
    val paintField = insetDrawable.type.getDeclaredField("a").apply { isAccessible = true }
    val setColor = insetDrawable.type.getDeclaredMethod("a", Int::class.javaPrimitiveType)
    var lastPalette: String? = null

    for (refresh in listOf(service.getDeclaredMethod("onCreateInputView"), service.getDeclaredMethod("onWindowShown"),
        service.getDeclaredMethod("onConfigurationChanged", Configuration::class.java))) {
        hook(refresh).intercept { chain ->
            if (preferences.usesKeyboardMonet(assets)) assets.refreshPalette()
            chain.proceed()
        }
    }

    hook(setFill).intercept { chain ->
        val result = chain.proceed()
        if (preferences.usesKeyboardMonet(assets)) {
            val context = chain.thisObject as Context
            val drawable = insetDrawable.get(context)
            if (drawable != null) {
                val alpha = Color.alpha((paintField.get(drawable) as Paint).color)
                val night = skin.night(context.resources, skin.theme())
                val role = if (night) MonetToneRole.SurfaceContainerDark else MonetToneRole.SurfaceContainerLight
                val backdrop = assets.color(role) and 0x00ffffff
                setColor.invoke(drawable, (alpha shl 24) or backdrop)
                val activeRole = if (night) MonetToneRole.SecondaryContainerDark else MonetToneRole.SecondaryContainerLight
                val keyRole = if (night) MonetToneRole.SurfaceContainerHighestDark else MonetToneRole.SurfaceContainerLowestLight
                val primaryRole = if (night) MonetToneRole.PrimaryDark else MonetToneRole.PrimaryLight
                val palette = "Monet skin=${if (night) "dark" else "light"} systemNight=${context.isNightUi()} " +
                    "source=${assets.paletteResources().javaClass.simpleName} " +
                    "deck=#${Integer.toHexString(backdrop or 0xff000000.toInt())} " +
                    "primary=#${Integer.toHexString(assets.color(primaryRole))} " +
                    "key=#${Integer.toHexString(assets.color(keyRole))} " +
                    "candidate=#${Integer.toHexString(assets.color(activeRole))}"
                if (lastPalette != palette) {
                    lastPalette = palette
                    moduleLog(preferences, Log.INFO, palette)
                }
            }
        }
        result
    }
}

internal fun XposedInterface.installMonetCandidatePalette(
    loader: ClassLoader,
    preferences: SharedPreferences,
    context: Context,
    assets: HostMonetAssets,
) {
    val companion = Class.forName("com.tencent.wetype.plugin.hld.candidate.d\$a", false, loader)
    val ids = Class.forName("com.tencent.wetype.plugin.hld.p", false, loader)
    val skin = HostMonetSkin(loader)
    val colors = HostMonetColors(skin, assets)
    val int = Int::class.javaPrimitiveType!!
    val foregroundDark = ids.getField("ime_skin_dark_color_19").getInt(null)
    val foregroundLight = ids.getField("ime_skin_color_19").getInt(null)
    val clipboardCandidateLight = ids.getField("ime_color_11_light").getInt(null)
    val promptDark = ids.getField("ime_color_04_dark").getInt(null)
    val promptLight = ids.getField("ime_color_04_light").getInt(null)
    val selectedDark = ids.getField("ime_candidate_syllable_select_bg_color_dark").getInt(null)
    val selectedLight = ids.getField("ime_candidate_syllable_select_bg_color_light").getInt(null)

    // These three native getters otherwise use colors captured in static fields during IME startup.
    fun palette(chain: XposedInterface.Chain, light: Int, dark: Int, clipboard: Boolean = false): Any? {
        if (!preferences.usesKeyboardMonet(assets)) return chain.proceed()
        val theme = skin.theme()
        val resources = theme?.resources ?: context.resources
        val id = if (clipboard) clipboardCandidateLight else if (skin.night(resources, theme)) dark else light
        return colors.forResource(resources, id, theme) ?: chain.proceed()
    }

    hook(companion.getDeclaredMethod("s", int)).intercept { palette(it, foregroundLight, foregroundDark, it.getArg(0) == 2) }
    hook(companion.getDeclaredMethod("a", companion, int)).intercept { palette(it, foregroundLight, foregroundDark, it.getArg(1) == 2) }
    hook(companion.getDeclaredMethod("t")).intercept { palette(it, promptLight, promptDark) }
    hook(companion.getDeclaredMethod("b", companion)).intercept { palette(it, promptLight, promptDark) }
    hook(companion.getDeclaredMethod("u")).intercept { palette(it, selectedLight, selectedDark) }
    hook(companion.getDeclaredMethod("c", companion)).intercept { palette(it, selectedLight, selectedDark) }
}

private fun Resources.isNight(): Boolean = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
private fun TypedValue.referencedId(): Int = if (type == TypedValue.TYPE_REFERENCE) data else resourceId

internal fun tintMonetFrostedStop(stock: Int, tone: Int, night: Boolean): Int {
    val amount = if (night) 24 else 20
    fun channel(shift: Int): Int {
        val original = (stock ushr shift) and 0xff
        val accent = (tone ushr shift) and 0xff
        return ((original * (100 - amount) + accent * amount + 50) / 100) shl shift
    }
    return (stock and 0xff000000.toInt()) or channel(16) or channel(8) or channel(0)
}

private const val HOST_PACKAGE = "com.tencent.wetype"
private const val STOCK_CANDIDATE_SURFACE = 0x7f04034c
