package local.wetypemiuix.hook

import local.wetypemiuix.SwipeDoublePinScheme

internal class WeTypeDoublePinScheme(loader: ClassLoader, version: WeTypeVersion) {
    private val reader by lazy {
        try {
            val hostSettings = Class.forName(version.settingsClass, false, loader)
            hostSettings.getField("a") to hostSettings.getMethod(version.select("X", "Y"))
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    fun current(): SwipeDoublePinScheme? {
        val (instance, read) = reader ?: return null
        return try {
            // WeType refreshes its settings cache when the user changes the scheme.
            SwipeDoublePinScheme.fromHostId(read.invoke(instance.get(null)) as Int)
        } catch (_: ReflectiveOperationException) {
            null
        }
    }
}
