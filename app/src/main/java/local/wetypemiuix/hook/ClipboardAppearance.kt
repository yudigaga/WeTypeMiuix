package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.util.Log
import io.github.libxposed.api.XposedInterface
import local.wetypemiuix.Settings

internal fun XposedInterface.installClipboardAppearance(
    loader: ClassLoader,
    version: WeTypeVersion,
    preferences: SharedPreferences,
) {
    val drawableProviders = listOf("c\$a", "c\$b", "d\$a", "d\$b", "e\$a", "e\$b")
    for (provider in drawableProviders) {
        val drawable = try {
            Class.forName("com.tencent.wetype.plugin.hld.clipboard.z\$$provider", false, loader)
                .getDeclaredMethod(version.select("c", "g"))
        } catch (error: ReflectiveOperationException) {
            moduleLog(preferences, Log.WARN, "Could not resolve a WeType clipboard card background", error)
            continue
        }

        hook(drawable).intercept { chain ->
            val result = chain.proceed()
            val opacity = preferences.getInt(Settings.KEY_CLIPBOARD_CARD_OPACITY, 100).coerceIn(20, 100)
            // These stock providers create a new GradientDrawable for every call.
            if (result is Drawable && opacity < 100) result.alpha = (result.alpha * opacity + 50) / 100
            result
        }
    }
}
