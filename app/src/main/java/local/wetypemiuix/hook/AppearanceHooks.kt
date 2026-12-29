package local.wetypemiuix.hook

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.util.Log
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.util.WeakHashMap
import kotlin.math.roundToInt
import local.wetypemiuix.KeyPalette
import local.wetypemiuix.Settings
import local.wetypemiuix.appearanceKey
import local.wetypemiuix.keyboardPalette

internal fun XposedInterface.installAppearanceHooks(
    loader: ClassLoader,
    version: WeTypeVersion,
    preferences: SharedPreferences,
    context: InputMethodService,
    monetAssets: HostMonetAssets,
): Boolean {
    val app = context.applicationContext
    val appearance = ActiveAppearance(preferences, app)
    installAppearanceHook(preferences, "keyboard height") {
        installKeyboardHeight(loader, version, appearance)
    }
    installAppearanceHook(preferences, "key spacing and press animation") {
        installKeyRendering(loader, appearance)
    }
    installAppearanceHook(preferences, "key corners") {
        val key = Class.forName("$HOST.keyboard.selfdraw.j", false, loader)
        val metrics = Class.forName(version.metricsClass, false, loader)
        val metricsInstance = metrics.getDeclaredField("a")
        val scaleRadius = metrics.getDeclaredMethod(version.select("y1", "A1"), Int::class.javaPrimitiveType)
        val setRadius = key.getDeclaredMethod("x0", Int::class.javaPrimitiveType)
        hook(setRadius).intercept { chain ->
            val radius = appearance.int(Settings.KEY_KEY_CORNER)
            if (radius < 0) {
                chain.proceed()
            } else {
                val pixels = scaleRadius.invoke(metricsInstance.get(null), radius)
                chain.proceed(arrayOf(pixels))
            }
        }
    }

    installAppearanceHook(preferences, "pressed bubble corners") {
        val dimensions = Class.forName(version.select("$HOST.floatview.l", "$HOST.floatview.o"), false, loader)
        val padding = Class.forName("$HOST.model.Q", false, loader)
        val dimensionsParameters = listOf(Int::class.javaPrimitiveType!!) +
            List(7) { Float::class.javaPrimitiveType!! } +
            List(11) { Int::class.javaPrimitiveType!! } + padding
        val constructor = dimensions.getDeclaredConstructor(*dimensionsParameters.toTypedArray())
        hook(constructor).intercept { chain ->
            val radius = appearance.int(Settings.KEY_KEY_CORNER)
            if (radius < 0) {
                chain.proceed()
            } else {
                val args = chain.args.toTypedArray()
                args[SMALL_BUBBLE_RADIUS] = radius.toFloat()
                chain.proceed(args)
            }
        }
    }

    installAppearanceHook(preferences, "short-press previews") {
        val feedback = Class.forName(version.settingsClass, false, loader)
        val previewEnabled = feedback.getDeclaredMethod(version.select("h2", "i2"))
        hook(previewEnabled).intercept { chain ->
            if (preferences.getBoolean(Settings.KEY_HIDE_KEY_PREVIEW, false)) false else chain.proceed()
        }
    }

    for (name in listOf("customphrase.i", "clipboard.r")) {
        installAppearanceHook(preferences, "panel hint $name") {
            val footer = Class.forName("$HOST.$name", false, loader)
            val bindAppearance = footer.getDeclaredMethod("c")
            val hintField = footer.getDeclaredField("b").apply { isAccessible = true }
            val originalVisibilities = WeakHashMap<View, Int>()
            hook(bindAppearance).intercept { chain ->
                val result = chain.proceed()
                val hint = hintField.get(chain.thisObject) as View
                if (preferences.getBoolean(Settings.KEY_HIDE_PHRASE_HINT, false)) {
                    originalVisibilities.putIfAbsent(hint, hint.visibility)
                    hint.visibility = View.GONE
                } else {
                    originalVisibilities.remove(hint)?.let { hint.visibility = it }
                }
                result
            }
        }
    }

    installAppearanceHook(preferences, "toolbar logo") {
        val toolbar = Class.forName("$HOST.candidate.ImeCandidateView", false, loader)
        val applyLogo = toolbar.getDeclaredMethod(
            version.select("Y1", "a2"), Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
        )
        val logoView = toolbar.getDeclaredMethod("getLogoIv").apply { isAccessible = true }
        val originalAlphas = WeakHashMap<View, Float>()
        hook(applyLogo).intercept { chain ->
            val result = chain.proceed()
            val logo = logoView.invoke(chain.thisObject) as View
            if (preferences.getBoolean(Settings.KEY_HIDE_TOOLBAR_LOGO, false)) {
                originalAlphas.putIfAbsent(logo, logo.alpha)
                logo.alpha = 0f
            } else {
                originalAlphas.remove(logo)?.let { logo.alpha = it }
            }
            result
        }
    }

    installAppearanceHook(preferences, "key colors and text sizes") {
        installKeyTheme(loader, appearance)
    }

    val resourceColors = installAppearanceHook(preferences, "Monet resource colors") {
        installMonetResourceColors(loader, version, preferences, monetAssets)
    }

    val inputInset = installAppearanceHook(preferences, "Monet input view inset fill") {
        installMonetInputInsetFill(loader, version, preferences, monetAssets)
    }

    val candidatePalette = installAppearanceHook(preferences, "Monet candidate palette") {
        installMonetCandidatePalette(loader, preferences, app, monetAssets)
    }

    installAppearanceHook(preferences, "secondary character offsets") {
        installSecondaryCharacterOffsets(loader, appearance)
    }

    installAppearanceHook(preferences, "candidate highlight appearance") {
        installCandidateTheme(loader, appearance)
    }

    installAppearanceHook(preferences, "pinyin start padding") {
        val candidateView = Class.forName("$HOST.candidate.ImeCandidateView", false, loader)
        val ids = Class.forName("$HOST.s", false, loader)
        val strikeContainerId = ids.getDeclaredField("strike_container_rl").getInt(null)
        val onAttached = candidateView.getDeclaredMethod("onAttachedToWindow")
        val adjustments = WeakHashMap<View, PinyinPadding>()
        hook(onAttached).intercept { chain ->
            val result = chain.proceed()
            val container = (chain.thisObject as View).findViewById<View>(strikeContainerId)
            if (container != null) {
                val padding = adjustments.getOrPut(container) {
                    PinyinPadding(container.paddingStart).also { adjustment ->
                        container.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                            adjustment.applyTo(view, appearance.int(Settings.KEY_PINYIN_START_OFFSET))
                        }
                    }
                }
                padding.applyTo(container, appearance.int(Settings.KEY_PINYIN_START_OFFSET))
            }
            result
        }
    }

    installAppearanceHook(preferences, "candidate text size") {
        val sizes = Class.forName(version.select("$HOST.utils.R0", "$HOST.utils.W0"), false, loader)
        val textSize = sizes.getDeclaredMethod("n", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        hook(textSize).intercept { chain ->
            val size = chain.proceed() as Float
            val percent = appearance.int(Settings.KEY_CANDIDATE_TEXT_SCALE)
            if (percent == 100 || !isCandidateSizeCaller(sizes.name)) size else size * (percent / 100f)
        }
    }
    return resourceColors && inputInset && candidatePalette
}

private fun XposedInterface.installSecondaryCharacterOffsets(loader: ClassLoader, appearance: ActiveAppearance) {
    val key = Class.forName("$HOST.keyboard.selfdraw.j", false, loader)
    val keyboardView = key.getDeclaredMethod("W")
    val rightMargin = key.getDeclaredField("z").apply { isAccessible = true }
    val topMargin = key.getDeclaredField("y").apply { isAccessible = true }

    for (name in listOf("e", "g")) {
        val renderer = Class.forName("$HOST.keyboard.selfdraw.drawmethod.$name", false, loader)
        val drawText = renderer.getDeclaredMethod("b", Canvas::class.java, key)
        hook(drawText).intercept { chain ->
            val x = appearance.int(Settings.KEY_SECONDARY_LABEL_X)
            val y = appearance.int(Settings.KEY_SECONDARY_LABEL_Y)
            if (x == 0 && y == 0) return@intercept chain.proceed()

            val button = chain.getArg(1)
            val keyboard = keyboardView.invoke(button) as View
            val density = keyboard.resources.displayMetrics.density
            val right = rightMargin.getInt(button)
            val top = topMargin.getInt(button)
            try {
                // These two margins are read only while the stock renderer positions the secondary label.
                rightMargin.setInt(button, right - (x * density).roundToInt())
                topMargin.setInt(button, top + (y * density).roundToInt())
                chain.proceed()
            } finally {
                rightMargin.setInt(button, right)
                topMargin.setInt(button, top)
            }
        }
    }
}

private class PinyinPadding(private var stockStart: Int) {
    private var appliedStart: Int? = null

    fun applyTo(view: View, offsetDp: Int) {
        val current = view.paddingStart
        if (current != appliedStart) stockStart = current
        val offsetPx = (offsetDp * view.resources.displayMetrics.density).roundToInt()
        val next = stockStart + offsetPx
        if (current != next) view.setPaddingRelative(next, view.paddingTop, view.paddingEnd, view.paddingBottom)
        appliedStart = next
    }
}

private fun isCandidateSizeCaller(sizesClass: String): Boolean {
    // The host also uses the same sizing method for its file-transfer panel.
    val caller = Thread.currentThread().stackTrace.firstOrNull {
        it.className.startsWith("$HOST.") && it.className != sizesClass
    }?.className ?: return false
    val hostType = caller.substringBefore('$')
    return hostType.startsWith("$HOST.candidate.") ||
        hostType == "$HOST.customphrase.ImeCandidateCustomPhraseAddView" ||
        hostType == "$HOST.hardware.view.c"
}

private fun XposedInterface.installKeyTheme(loader: ClassLoader, appearance: ActiveAppearance) {
    val key = Class.forName("$HOST.keyboard.selfdraw.j", false, loader)
    val keyboardView = key.getDeclaredMethod("W")
    val colorSetters: Map<String, (KeyPalette) -> Int> = mapOf(
        "w0" to KeyPalette::surface,
        "y0" to KeyPalette::border,
        "n1" to KeyPalette::pressOverlay,
        "p1" to KeyPalette::shadow,
        "d1" to KeyPalette::label,
        "e1" to KeyPalette::label,
        "I0" to KeyPalette::label,
        "Q0" to KeyPalette::label,
        "S0" to KeyPalette::label,
    )
    for ((name, color) in colorSetters) {
        val setter = key.getDeclaredMethod(name, Int::class.javaPrimitiveType)
        hook(setter).intercept { chain ->
            val theme = appearance.int(Settings.KEY_KEY_THEME)
            val original = chain.getArg(0) as Int
            val base = if (theme == 0 || theme == Settings.THEME_MONET || Color.alpha(original) == 0) {
                original
            } else {
                val keyboard = keyboardView.invoke(chain.thisObject) as View
                color(appearance.palette(theme, keyboard.context))
            }
            val result = if (name == "p1") scaledShadow(base, appearance.int(Settings.KEY_SHADOW_SCALE)) else base
            if (original == result) chain.proceed() else chain.proceed(arrayOf(result))
        }
    }

    // The T9 renderer subtracts the shadow height even when the shadow is transparent.
    hook(key.getDeclaredMethod("q1", Float::class.javaPrimitiveType)).intercept { chain ->
        if (appearance.int(Settings.KEY_SHADOW_SCALE) == 0) chain.proceed(arrayOf(0f)) else chain.proceed()
    }

    for ((name, setting) in mapOf(
        "g1" to Settings.KEY_MAIN_TEXT_SCALE,
        "h1" to Settings.KEY_MAIN_TEXT_SCALE,
        "M0" to Settings.KEY_SUB_TEXT_SCALE,
    )) {
        val setter = key.getDeclaredMethod(name, Int::class.javaPrimitiveType)
        hook(setter).intercept { chain ->
            val percent = appearance.int(setting)
            val original = chain.getArg(0) as Int
            if (original <= 0 || percent == 100) {
                chain.proceed()
            } else {
                chain.proceed(arrayOf((original * (percent / 100f)).roundToInt().coerceAtLeast(1)))
            }
        }
    }
}

private fun XposedInterface.installCandidateTheme(loader: ClassLoader, appearance: ActiveAppearance) {
    val item = Class.forName("$HOST.candidate.selfdraw.selfview.e", false, loader)
    val ids = Class.forName("$HOST.s", false, loader)
    val candidateContainer = ids.getDeclaredField("candidate_item_container_rl")
    val id = item.getDeclaredMethod("q")
    val context = item.getDeclaredMethod("n")
    val setCorner = item.getDeclaredMethod("e0", Int::class.javaPrimitiveType)
    val resolveColor = item.getDeclaredMethod("k")
    fun isCandidate(chain: XposedInterface.Chain): Boolean =
        (id.invoke(chain.thisObject) as Int) == candidateContainer.getInt(null)

    hook(setCorner).intercept { chain ->
        val radius = appearance.int(Settings.KEY_CANDIDATE_CORNER)
        if (radius < 0 || !isCandidate(chain)) chain.proceed() else chain.proceed(arrayOf(radius))
    }
    hook(resolveColor).intercept { chain ->
        val original = chain.proceed() as Int
        if (appearance.int(Settings.KEY_KEY_THEME) == Settings.THEME_MONET || Color.alpha(original) == 0 ||
            !isCandidate(chain)) return@intercept original
        val theme = appearance.int(Settings.KEY_CANDIDATE_THEME)
        if (theme == 0) original else appearance.palette(theme, context.invoke(chain.thisObject) as Context).candidate
    }
}

private fun ActiveAppearance.palette(theme: Int, context: Context): KeyPalette {
    val night = context.isNightUi()
    val customColor = if (theme == 4) int(Settings.KEY_CUSTOM_THEME_COLOR) else 0
    return keyboardPalette(theme, night, customColor)
}

internal fun SharedPreferences.appearanceInt(key: String, night: Boolean): Int {
    val setting = Settings.integers.getValue(key)
    val dark = night && getBoolean(Settings.KEY_SEPARATE_DARK, false)
    return getInt(appearanceKey(key, dark), setting.default).coerceIn(setting.range)
}

internal class ActiveAppearance(private val prefs: SharedPreferences, private val app: Context) {
    val night: Boolean get() = app.isNightUi()
    fun int(key: String, night: Boolean = this.night): Int = prefs.appearanceInt(key, night)
    fun customized(key: String): Boolean {
        val default = Settings.integers.getValue(key).default
        return prefs.appearanceInt(key, false) != default || prefs.appearanceInt(key, true) != default
    }
}

private inline fun XposedInterface.installAppearanceHook(
    preferences: SharedPreferences,
    name: String,
    install: () -> Unit,
): Boolean {
    try {
        install()
        return true
    } catch (failure: ReflectiveOperationException) {
        moduleLog(preferences, Log.WARN, "Could not resolve $name for WeType", failure)
    } catch (failure: HookFailedError) {
        moduleLog(preferences, Log.WARN, "Could not install $name for WeType", failure)
    } catch (failure: LinkageError) {
        moduleLog(preferences, Log.WARN, "Could not link $name for WeType", failure)
    }
    return false
}

private const val HOST = "com.tencent.wetype.plugin.hld"
private const val SMALL_BUBBLE_RADIUS = 3
