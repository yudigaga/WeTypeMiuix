package local.wetypemiuix.hook

import local.wetypemiuix.SwipeDoublePinScheme

internal class WeTypeDoublePinScheme(loader: ClassLoader) {
    private val reader by lazy {
        try {
            val hostSettings = Class.forName("com.tencent.wetype.plugin.hld.utils.h1", false, loader)
            hostSettings.getField("a") to hostSettings.getMethod("X")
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
