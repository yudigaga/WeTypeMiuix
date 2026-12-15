package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import android.view.Window
import io.github.libxposed.api.XposedInterface
import local.wetypemiuix.Settings

internal fun XposedInterface.installNativeBlur(loader: ClassLoader, preferences: SharedPreferences) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return

    val applyFrostedWindow = try {
        Class.forName("com.tencent.wetype.plugin.hld.frosted.f", false, loader)
            .getDeclaredMethod("c", Window::class.java)
    } catch (error: ReflectiveOperationException) {
        moduleLog(preferences, Log.WARN, "Could not resolve WeType's native frosted window styling", error)
        return
    }

    hook(applyFrostedWindow).intercept { chain ->
        val result = chain.proceed()
        val window = chain.getArg(0) as Window
        val night = window.context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val setting = if (night) Settings.KEY_BLUR_RADIUS_DARK else Settings.KEY_BLUR_RADIUS_LIGHT
        val radius = preferences.getInt(setting, -1).coerceIn(-1, 160)
        if (radius >= 0) window.setBackgroundBlurRadius(radius)
        result
    }
}
