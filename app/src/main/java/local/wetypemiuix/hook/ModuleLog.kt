package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.api.XposedInterface
import local.wetypemiuix.Settings

internal fun XposedInterface.moduleLog(
    preferences: SharedPreferences,
    priority: Int,
    message: String,
    failure: Throwable? = null,
) {
    val threshold = when (preferences.getInt(Settings.KEY_LOG_LEVEL, 2)) {
        1 -> Log.WARN
        2 -> Log.INFO
        else -> return
    }
    if (priority >= threshold) {
        if (failure == null) log(priority, "WeTypeMiuix", message)
        else log(priority, "WeTypeMiuix", message, failure)
    }
}
