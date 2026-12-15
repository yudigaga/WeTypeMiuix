package local.wetypemiuix.hook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import local.wetypemiuix.MiuiClipboardSource
import org.json.JSONException
import org.json.JSONObject

private const val TAG = "WeTypeMiuix"
private const val CREATE_TIME = "createTime"

internal class WeTypeClipboardSource(
    context: Context,
    private val getId: Method,
    private val getCreateTime: Method,
) {
    private val preferences = context.getSharedPreferences("wetypemiuix_native_clipboard_source", Context.MODE_PRIVATE)

    fun get(record: Any): MiuiClipboardSource? {
        val id = getId.invoke(record) as Long
        val raw = preferences.getString(id.toString(), null) ?: return null
        val json = try {
            JSONObject(raw)
        } catch (_: JSONException) {
            return null
        }
        if (json.optLong(CREATE_TIME, -1) != getCreateTime.invoke(record) as Long) return null
        return MiuiClipboardSource.fromJson(json)
    }

    internal fun recordInserted(id: Long, createTime: Long, source: MiuiClipboardSource?) {
        val key = id.toString()
        if (source == null) {
            if (preferences.contains(key)) preferences.edit().remove(key).apply()
            return
        }
        val json = JSONObject().put(CREATE_TIME, createTime).put(MiuiClipboardSource.JSON_KEY, source.toJson())
        preferences.edit().putString(key, json.toString()).apply()
    }

    internal fun recordsDeleted(records: List<*>) {
        val editor = preferences.edit()
        records.filterNotNull().forEach { record ->
            editor.remove((getId.invoke(record) as Long).toString())
        }
        editor.apply()
    }
}

internal fun XposedInterface.installWeTypeClipboardSource(
    loader: ClassLoader,
    ime: InputMethodService,
): WeTypeClipboardSource {
    val record = Class.forName("com.tencent.wetype.plugin.hld.clipboard.C", false, loader)
    val getId = record.getMethod("f")
    val getCreateTime = record.getMethod("c")
    val context = ime.applicationContext
    val sources = WeTypeClipboardSource(context, getId, getCreateTime)
    val handles = mutableListOf<XposedInterface.HookHandle>()
    try {
        val reader = Class.forName("com.tencent.wetype.plugin.hld.candidate.b0", false, loader)
        val readClipboard = reader.getDeclaredMethod("c")
        val getClip = ClipboardManager::class.java.getMethod("getPrimaryClip")
        val saveTask = Class.forName("com.tencent.wetype.plugin.hld.clipboard.B\$s\$a", false, loader)
        val saveClipboard = saveTask.getDeclaredMethod("invokeSuspend", Any::class.java).apply { isAccessible = true }
        val saveItem = saveTask.getDeclaredField("\$item").apply { isAccessible = true }
        val saveTime = saveTask.getDeclaredField("\$createTime").apply { isAccessible = true }
        val saveSource = saveTask.getDeclaredField("\$fromScene").apply { isAccessible = true }
        val dao = Class.forName("com.tencent.wetype.plugin.hld.dao.b", false, loader)
        val insert = dao.getMethod("b", record)
        val delete = dao.getMethod("f", record)
        val deleteMany = dao.getMethod("h", List::class.java)

        val reading = ThreadLocal<WeTypeClipboardRead>()
        val saving = ThreadLocal<ClipboardSave>()
        val pending = ClipboardSourceReads()
        val reportedError = AtomicBoolean()

        handles += hook(getClip).intercept { chain ->
            val clip = chain.proceed()
            reading.get()?.observe(clip as? ClipData)
            clip
        }
        handles += hook(readClipboard).intercept { chain ->
            val previous = reading.get()
            val read = WeTypeClipboardRead()
            reading.set(read)
            try {
                val data = chain.proceed()
                val timestamp = read.timestamp
                if (timestamp > 0 && data is List<*>) pending.add(data, ClipboardOrigin(timestamp))
                data
            } finally {
                if (previous == null) reading.remove() else reading.set(previous)
            }
        }
        handles += hook(saveClipboard).intercept { chain ->
            val previous = saving.get()
            val task = chain.thisObject!!
            val origin = if (saveSource.getInt(task) == 0) pending.get(saveItem.get(task)) else null
            if (origin == null) saving.remove() else saving.set(ClipboardSave(saveTime.getLong(task), origin))
            try {
                chain.proceed()
            } finally {
                if (previous == null) saving.remove() else saving.set(previous)
            }
        }
        handles += hook(insert).intercept { chain ->
            val id = chain.proceed() as Long
            if (id > 0L) {
                val recordTime = getCreateTime.invoke(chain.getArg(0)) as Long
                val origin = saving.get()?.takeIf { it.createTime == recordTime }?.origin
                val source = try {
                    origin?.source(context)
                } catch (error: RuntimeException) {
                    if (reportedError.compareAndSet(false, true)) log(Log.WARN, TAG, "WeType clipboard source lookup failed", error)
                    null
                }
                sources.recordInserted(id, recordTime, source)
            }
            id
        }
        handles += hook(delete).intercept { chain ->
            val result = chain.proceed()
            sources.recordsDeleted(listOf(chain.getArg(0)))
            result
        }
        handles += hook(deleteMany).intercept { chain ->
            val result = chain.proceed()
            sources.recordsDeleted(chain.getArg(0) as List<*>)
            result
        }
        deoptimize(readClipboard)
        deoptimize(saveClipboard)
    } catch (error: ReflectiveOperationException) {
        handles.asReversed().forEach { it.unhook() }
        log(Log.WARN, TAG, "WeType clipboard source interfaces were not found", error)
    } catch (error: HookFailedError) {
        handles.asReversed().forEach { it.unhook() }
        log(Log.WARN, TAG, "WeType clipboard source hooks could not be installed", error)
    }
    return sources
}

private class WeTypeClipboardRead {
    var timestamp = 0L
        private set
    private var reads = 0

    fun observe(clip: ClipData?) {
        reads++
        timestamp = if (reads == 1) clip?.description?.timestamp ?: 0 else 0
    }
}

private class ClipboardOrigin(private val timestamp: Long) {
    private var source: MiuiClipboardSource? = null
    private var resolved = false

    fun source(context: Context): MiuiClipboardSource? = synchronized(this) {
        if (!resolved) {
            source = lookupClipboardAppSource(context, timestamp)
            resolved = true
        }
        source
    }
}

private data class ClipboardSave(val createTime: Long, val origin: ClipboardOrigin)

private class ClipboardSourceReads {
    private class Item(value: Any, queue: ReferenceQueue<Any>? = null) : WeakReference<Any>(value, queue) {
        private val identity = System.identityHashCode(value)
        override fun hashCode() = identity
        override fun equals(other: Any?) = this === other || other is Item && get()?.let { it === other.get() } == true
    }

    private val queue = ReferenceQueue<Any>()
    private val origins = HashMap<Item, ClipboardOrigin>()

    fun add(items: List<*>, origin: ClipboardOrigin) = synchronized(origins) {
        while (true) origins.remove(queue.poll() ?: break)
        items.filterNotNull().forEach { origins[Item(it, queue)] = origin }
    }

    fun get(item: Any?): ClipboardOrigin? = synchronized(origins) {
        if (item == null) null else origins[Item(item)]
    }
}
