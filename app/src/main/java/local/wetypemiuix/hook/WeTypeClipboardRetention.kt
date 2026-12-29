package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.reflect.Executable
import local.wetypemiuix.Settings

private const val LOCAL_CLIPBOARD_SOURCE = 0
private const val TEXT_RECORD = 0L
private const val IMAGE_RECORD = 1L
private const val CLIPBOARD_HOST = "com.tencent.wetype.plugin.hld"

internal fun XposedInterface.installWeTypeClipboardRetention(
    loader: ClassLoader,
    version: WeTypeVersion,
    preferences: SharedPreferences,
): Boolean {
    val hooks = mutableListOf<XposedInterface.HookHandle>()
    try {
        val manager = Class.forName("$CLIPBOARD_HOST.clipboard.B", false, loader)
        val model = Class.forName("$CLIPBOARD_HOST.clipboard.C", false, loader)
        val dao = Class.forName("$CLIPBOARD_HOST.dao.b", false, loader)
        val limit = Class.forName("$CLIPBOARD_HOST.model.l0\$d", false, loader)
        val candidate = Class.forName("$CLIPBOARD_HOST.candidate.a0", false, loader)
        val callback = Class.forName(version.select("wc.l", "xc.l"), false, loader)
        val time = Long::class.javaPrimitiveType!!
        val boolean = Boolean::class.javaPrimitiveType!!

        val source = model.getDeclaredMethod("n")
        val type = model.getDeclaredMethod("q")
        val cutoff = candidate.getDeclaredMethod(version.select("F", "H"))
        val loadHistory = manager.getDeclaredMethod(version.select("A", "C"), boolean, callback)
        val cleanup = manager.getDeclaredMethod(version.select("u", "w"), boolean)
        val selectLocalText = manager.getDeclaredMethod(version.select("z", "B"), List::class.java)
        val countRecords = dao.getDeclaredMethod("n", time)
        val maxRecords = limit.getDeclaredMethod("a")
        val expirationQueries = listOf(
            dao.getDeclaredMethod("m", time),
            dao.getDeclaredMethod("o", time),
            dao.getDeclaredMethod("d"),
        )

        fun intercept(method: Executable, callback: XposedInterface.Hooker) {
            hooks += hook(method).intercept(callback)
        }
        fun isLocal(record: Any?): Boolean = record != null && source.invoke(record) == LOCAL_CLIPBOARD_SOURCE
        fun retainsRecord(record: Any?): Boolean = isLocal(record) && when (type.invoke(record)) {
            TEXT_RECORD, IMAGE_RECORD -> true
            else -> false
        }

        val loadingHistory = ThreadLocal<Boolean>()
        intercept(loadHistory) { chain ->
            loadingHistory.set(true)
            try {
                chain.proceed()
            } finally {
                loadingHistory.remove()
            }
        }
        intercept(cutoff) { chain ->
            if (loadingHistory.get() == true) {
                loadingHistory.remove()
                Long.MAX_VALUE
            } else {
                chain.proceed()
            }
        }

        for (query in expirationQueries) {
            intercept(query) { chain ->
                val rows = chain.proceed() as List<*>
                rows.filterNot(::retainsRecord)
            }
        }

        val compactLocalHistory = ThreadLocal<Int>()
        val cleanupLimit = ThreadLocal<Int>()
        intercept(cleanup) { chain ->
            cleanupLimit.set(preferences.clipboardCapacity(Settings.KEY_WETYPE_CAPACITY))
            try {
                chain.proceed()
            } finally {
                compactLocalHistory.remove()
                cleanupLimit.remove()
            }
        }
        intercept(countRecords) { chain ->
            val count = chain.proceed(arrayOf(Long.MIN_VALUE)) as Int
            compactLocalHistory.set(count)
            count
        }
        intercept(maxRecords) { chain ->
            val capacity = maxOf(chain.proceed() as Int, cleanupLimit.get() ?: preferences.clipboardCapacity(Settings.KEY_WETYPE_CAPACITY))
            if ((compactLocalHistory.get() ?: 0) <= capacity) compactLocalHistory.remove()
            capacity
        }
        intercept(selectLocalText) { chain ->
            if (compactLocalHistory.get() == null) return@intercept chain.proceed()
            // The first selection after the count supplies the capacity pass. The later byte pass keeps its native scope.
            compactLocalHistory.remove()
            (chain.getArg(0) as List<*>).filter(::isLocal)
        }

        deoptimize(loadHistory)
        deoptimize(cleanup)
        moduleLog(preferences, Log.INFO, "Installed WeType clipboard retention and capacity hooks")
        return true
    } catch (error: ReflectiveOperationException) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "WeType clipboard retention interfaces were not found", error)
    } catch (error: HookFailedError) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "WeType clipboard retention hooks could not be installed", error)
    } catch (error: LinkageError) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "WeType clipboard retention interfaces could not be linked", error)
    }
    return false
}

internal fun SharedPreferences.clipboardCapacity(key: String): Int =
    getInt(key, Settings.DEFAULT_CAPACITY).coerceIn(Settings.integers.getValue(key).range)
