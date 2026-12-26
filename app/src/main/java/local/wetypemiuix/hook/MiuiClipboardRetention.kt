package local.wetypemiuix.hook

import android.content.Context
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.io.ByteArrayOutputStream
import java.lang.reflect.Field
import java.security.MessageDigest
import java.util.Base64
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

private const val CLIPBOARD_MANAGER = "com.miui.inputmethod.MiuiClipboardManager"
private const val CLIPBOARD_MODEL_CLASS = "com.miui.inputmethod.ClipboardContentModel"
private const val INPUT_METHOD_UTIL = "com.miui.inputmethod.InputMethodUtil"
private const val SUPER_CLIPBOARD_METADATA = "is_support_miui_super_clipboard"
private const val RETENTION_TAG = "WeTypeMiuix"
private const val MAX_THUMBNAIL_BASE64 = 1_000_000
private const val MAX_THUMBNAIL_PIXELS = 1_048_576L
private const val MAX_PNG_BYTES = 2_000_000

private val installedManagers = ConcurrentHashMap.newKeySet<Class<*>>()
private val installedMetadataChecks = ConcurrentHashMap.newKeySet<Class<*>>()
private val installedModels = ConcurrentHashMap.newKeySet<Class<*>>()
private val nativeThumbnails = ThreadLocal<Boolean>()

internal fun <T> readWithOriginalThumbnails(block: () -> T): T {
    nativeThumbnails.set(true)
    return try {
        block()
    } finally {
        nativeThumbnails.remove()
    }
}
private val thumbnailCache = object : LinkedHashMap<String, String>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 8
}

internal fun XposedInterface.installMiuiClipboardRetention(loader: ClassLoader, targetImePackage: String) {
    findClipboardClass(INPUT_METHOD_UTIL, loader)?.let { util ->
        if (installedMetadataChecks.add(util) && !installSuperClipboardMetadata(util, targetImePackage)) {
            installedMetadataChecks.remove(util)
        }
    }
    findClipboardClass(CLIPBOARD_MODEL_CLASS, loader)?.let { model ->
        installClipboardAppSourceModel(model)
        if (installedModels.add(model) && !installThumbnailCompatibility(model)) installedModels.remove(model)
    }
    val manager = findClipboardClass(CLIPBOARD_MANAGER, loader) ?: return
    if (!installedManagers.add(manager)) return
    if (!installClipboardManagerRetention(manager)) installedManagers.remove(manager)
}

private fun XposedInterface.installSuperClipboardMetadata(owner: Class<*>, targetImePackage: String): Boolean =
    try {
        val method = owner.getDeclaredMethod("hasBooleanMetaData", Context::class.java, String::class.java)
        hook(method).intercept { chain ->
            val context = chain.getArg(0) as? Context
            val key = chain.getArg(1) as? String
            if (context?.packageName == targetImePackage && key == SUPER_CLIPBOARD_METADATA) true else chain.proceed()
        }
        log(Log.INFO, RETENTION_TAG, "Installed MIUI super clipboard metadata hook")
        true
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, RETENTION_TAG, "MIUI super clipboard metadata method was not found", error)
        false
    } catch (error: HookFailedError) {
        log(Log.WARN, RETENTION_TAG, "MIUI super clipboard metadata hook could not be installed", error)
        false
    }

private fun XposedInterface.installClipboardManagerRetention(owner: Class<*>): Boolean =
    try {
        val supportFlag = owner.getDeclaredField("sIsCurrentImeSupportSuperClipboard").apply { isAccessible = true }
        val uriSupportFlag = owner.getDeclaredField("mIsSupportUriItemFromClipboard").apply { isAccessible = true }
        val uriSupport = owner.declaredMethods.firstOrNull {
            it.name == "isSupportUriItemFromClipboard" && it.parameterCount == 0 &&
                it.returnType == Boolean::class.javaPrimitiveType
        } ?: throw NoSuchMethodException("$CLIPBOARD_MANAGER.isSupportUriItemFromClipboard")
        val record = owner.declaredMethods.firstOrNull {
            it.name == "recordClipboardData" && it.parameterTypes.contentEquals(arrayOf(ClipboardManager::class.java))
        } ?: throw NoSuchMethodException("$CLIPBOARD_MANAGER.recordClipboardData")
        val expiry = owner.declaredMethods.firstOrNull {
            it.name == "getNoExpiredClipboardData" && it.parameterTypes.size == 3 &&
                Context::class.java.isAssignableFrom(it.parameterTypes[0]) &&
                it.parameterTypes[1] == String::class.java && it.parameterTypes[2] == Long::class.javaPrimitiveType
        } ?: throw NoSuchMethodException("$CLIPBOARD_MANAGER.getNoExpiredClipboardData")
        supportFlag.setBoolean(null, true)
        installUriSupport(uriSupport)
        installRecordCapability(record, supportFlag, uriSupportFlag)
        installExpiryBypass(expiry, supportFlag)
        log(Log.INFO, RETENTION_TAG, "Installed MIUI clipboard retention and rich-content hooks")
        true
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, RETENTION_TAG, "MIUI clipboard retention methods were not found", error)
        false
    } catch (error: HookFailedError) {
        log(Log.WARN, RETENTION_TAG, "MIUI clipboard retention hooks could not be installed", error)
        false
    } catch (error: LinkageError) {
        log(Log.WARN, RETENTION_TAG, "MIUI clipboard retention hooks could not be linked", error)
        false
    }

private fun XposedInterface.installUriSupport(method: java.lang.reflect.Method) {
    hook(method).intercept { true }
}

private fun XposedInterface.installRecordCapability(
    method: java.lang.reflect.Method,
    supportFlag: Field,
    uriSupportFlag: Field,
) {
    hook(method).intercept { chain ->
        supportFlag.setBoolean(null, true)
        chain.thisObject?.let { uriSupportFlag.setBoolean(it, true) }
        chain.proceed()
    }
}

private fun XposedInterface.installExpiryBypass(method: java.lang.reflect.Method, supportFlag: Field) {
    hook(method).intercept { chain ->
        supportFlag.setBoolean(null, true)
        val arguments = chain.args.toTypedArray()
        arguments[2] = 0L
        chain.proceed(arguments)
    }
}

private fun XposedInterface.installThumbnailCompatibility(owner: Class<*>): Boolean =
    try {
        val fromJson = owner.getDeclaredMethod("fromJSONObject", JSONObject::class.java)
        val getContent = owner.getDeclaredMethod("getContent")
        val setContent = owner.getDeclaredMethod("setContent", String::class.java)
        hook(fromJson).intercept { chain ->
            val result = chain.proceed()
            if (nativeThumbnails.get() != true && result != null && owner.isInstance(result)) {
                try {
                    val content = getContent.invoke(result) as? String
                    if (!content.isNullOrEmpty()) {
                        val compatible = rewriteWebpThumbnails(content, ::convertWebpToPng)
                        if (compatible != content) setContent.invoke(result, compatible)
                    }
                } catch (error: Exception) {
                    log(Log.WARN, RETENTION_TAG, "MIUI clipboard thumbnail could not be converted", error)
                }
            }
            result
        }
        log(Log.INFO, RETENTION_TAG, "Installed MIUI clipboard thumbnail compatibility hook")
        true
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, RETENTION_TAG, "MIUI clipboard thumbnail methods were not found", error)
        false
    } catch (error: HookFailedError) {
        log(Log.WARN, RETENTION_TAG, "MIUI clipboard thumbnail hook could not be installed", error)
        false
    }

internal fun refreshLocalClipboardTimes(history: String, now: Long): String {
    val array = JSONArray(history)
    var next = now - 1L
    for (index in 0 until array.length()) {
        val item = array.optJSONObject(index) ?: continue
        if (!item.optBoolean("isAcrossDevices", false)) item.put("time", next--)
    }
    return array.toString()
}

internal fun rewriteWebpThumbnails(content: String, convert: (ByteArray) -> ByteArray?): String {
    if (!content.contains("thumbImage")) return content
    val array = try {
        JSONArray(content)
    } catch (_: Exception) {
        return content
    }
    return try {
        var changed = false
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val thumbnail = item.optString("thumbImage")
            if (thumbnail.isEmpty() || thumbnail.length > MAX_THUMBNAIL_BASE64) continue
            val cacheKey = thumbnailCacheKey(thumbnail)
            val cached = synchronized(thumbnailCache) { thumbnailCache[cacheKey] }
            if (cached != null) {
                item.put("thumbImage", cached)
                changed = true
                continue
            }
            val source = try {
                Base64.getMimeDecoder().decode(thumbnail)
            } catch (_: IllegalArgumentException) {
                continue
            }
            if (!isWebp(source)) continue
            val png = convert(source) ?: continue
            if (png.size > MAX_PNG_BYTES) continue
            val encoded = Base64.getEncoder().encodeToString(png)
            synchronized(thumbnailCache) { thumbnailCache.put(cacheKey, encoded) }
            item.put("thumbImage", encoded)
            changed = true
        }
        if (changed) array.toString() else content
    } catch (_: Exception) {
        content
    }
}

private fun isWebp(data: ByteArray): Boolean = data.size >= 12 &&
    data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() &&
    data[2] == 'F'.code.toByte() && data[3] == 'F'.code.toByte() &&
    data[8] == 'W'.code.toByte() && data[9] == 'E'.code.toByte() &&
    data[10] == 'B'.code.toByte() && data[11] == 'P'.code.toByte()

private fun convertWebpToPng(data: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    val pixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || pixels > MAX_THUMBNAIL_PIXELS) return null
    val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return null
    return try {
        ByteArrayOutputStream().use { output ->
            if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else null
        }
    } finally {
        bitmap.recycle()
    }
}

private fun thumbnailCacheKey(value: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII)),
)

private fun findClipboardClass(name: String, loader: ClassLoader): Class<*>? = try {
    Class.forName(name, false, loader)
} catch (_: ClassNotFoundException) {
    null
}
