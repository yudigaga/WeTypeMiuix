package local.wetypemiuix.hook

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.util.Log
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError

internal data class MiuiBottomMonetColors(val surface: Int, val icon: Int, val pressedIcon: Int) {
    fun arguments(): Array<Any> = arrayOf(true, surface, icon, pressedIcon)
}

internal fun miuiBottomMonetColors(
    night: Boolean,
    stockIcon: Int,
    stockPressedIcon: Int,
    color: (MonetToneRole) -> Int,
): MiuiBottomMonetColors {
    fun tone(light: MonetToneRole, dark: MonetToneRole) = color(if (night) dark else light)
    fun Int.withAlphaOf(stock: Int) = (this and 0x00ffffff) or (stock and 0xff000000.toInt())
    return MiuiBottomMonetColors(
        surface = tone(MonetToneRole.SurfaceContainerLight, MonetToneRole.SurfaceContainerDark),
        icon = tone(MonetToneRole.OnSurfaceLight, MonetToneRole.OnSurfaceDark).withAlphaOf(stockIcon),
        pressedIcon = tone(MonetToneRole.PrimaryLight, MonetToneRole.PrimaryDark).withAlphaOf(stockPressedIcon),
    )
}

internal fun XposedInterface.installMiuiBottomMonet(
    owner: Class<*>,
    service: Class<*>,
    preferences: SharedPreferences,
    assets: HostMonetAssets,
) {
    val hooks = mutableListOf<XposedInterface.HookHandle>()
    try {
        val skin = HostMonetSkin(service.classLoader!!)
        val helper = owner.getDeclaredField("sBottomViewHelper").apply { isAccessible = true }
        val inputService = helper.type.getDeclaredField("mInputMethodService").apply { isAccessible = true }
        val root = owner.getDeclaredField("sBottomView").apply { isAccessible = true }
        val left = owner.getDeclaredField("sLeftButton").apply { isAccessible = true }
        val right = owner.getDeclaredField("sRightButton").apply { isAccessible = true }
        val mec = owner.getDeclaredField("sIsMecKeyboard").apply { isAccessible = true }
        val stockIcon = owner.getDeclaredField("sDefIconColorUnpressed").apply { isAccessible = true }
        val stockPressedIcon = owner.getDeclaredField("sDefIconColorPressed").apply { isAccessible = true }
        val int = Int::class.javaPrimitiveType!!
        val parameters = arrayOf(Boolean::class.javaPrimitiveType!!, int, int, int)
        val setColor = owner.getDeclaredMethod("setBottomColor", *parameters).apply { isAccessible = true }
        val customize = owner.getDeclaredMethod("customizeBottomViewColor", *parameters)
        val refresh = owner.getDeclaredMethod("refreshBottomSkin", Context::class.java)
        val create = owner.getDeclaredMethod("addMiuiBottomViewInner", Context::class.java)
        val shown = owner.getDeclaredMethod("onWindowShown")
        val configurationChanged = service.getDeclaredMethod("onConfigurationChanged", Configuration::class.java)

        fun colors(): MiuiBottomMonetColors? {
            if (!preferences.usesKeyboardMonet() || mec.getBoolean(null)) return null
            val currentHelper = helper.get(null) ?: return null
            if (!service.isInstance(inputService.get(currentHelper))) return null
            val view = root.get(null) as? View ?: return null
            if (left.get(null) == null || right.get(null) == null) return null
            val resources = view.resources
            return miuiBottomMonetColors(skin.night(resources, skin.theme()), stockIcon.getInt(null), stockPressedIcon.getInt(null)) {
                assets.color(resources, it)
            }
        }

        hooks += hook(customize).intercept { chain ->
            val colors = colors() ?: return@intercept chain.proceed()
            chain.proceed(colors.arguments())
        }
        // MIUI refreshes the bottom skin after inflation and can restore its default background.
        for (method in listOf(create, refresh, shown, configurationChanged)) {
            hooks += hook(method).intercept { chain ->
                val result = chain.proceed()
                colors()?.let { setColor.invoke(null, *it.arguments()) }
                result
            }
        }
        moduleLog(preferences, Log.INFO, "Installed Monet colors for the MIUI input bottom bar")
    } catch (error: ReflectiveOperationException) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "Could not resolve MIUI input bottom bar colors", error)
    } catch (error: HookFailedError) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "Could not install MIUI input bottom bar colors", error)
    }
}
