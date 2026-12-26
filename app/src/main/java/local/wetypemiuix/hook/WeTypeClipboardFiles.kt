package local.wetypemiuix.hook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.util.Size
import android.view.inputmethod.InputConnection
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import local.wetypemiuix.MiuiClipboardCategory
import local.wetypemiuix.MiuiClipboardSource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class WeTypeClipboardAttachment(
    val model: Any,
    val category: MiuiClipboardCategory,
    val title: String,
    val names: List<String>,
    val source: MiuiClipboardSource?,
    val timestamp: Long,
    val deviceName: String?,
    val preview: WeTypeAttachmentPreview,
)

internal data class WeTypeAttachmentPreview(
    val mime: String,
    val size: Long,
    val uri: Uri?,
    val embedded: String?,
) {
    val canLoadThumbnail: Boolean
        get() = embedded != null || (uri != null && (mime.startsWith("image/") || mime.startsWith("video/") || mime == "application/pdf"))
}

internal class WeTypeClipboardFiles(loader: ClassLoader) {
    private val native by lazy {
        try {
            Bindings(loader)
        } catch (error: ReflectiveOperationException) {
            Log.w(TAG, "Xiaomi clipboard attachment API unavailable: ${error.javaClass.simpleName}")
            null
        } catch (error: LinkageError) {
            Log.w(TAG, "Xiaomi clipboard attachment API unavailable: ${error.javaClass.simpleName}")
            null
        }
    }

    /** Reads clipboard metadata on the caller's worker thread. */
    fun load(ime: InputMethodService): List<WeTypeClipboardAttachment> {
        val api = native ?: return emptyList()
        return try {
            if (!api.international && api.isClipboardAgreed.invoke(null, ime) != true) return emptyList()
            // This panel can sample WebP directly when a row becomes visible.
            val records = readWithOriginalThumbnails { readHistory(ime, api) + readSyncedHistory(ime, api) }
            val display = api.classify.invoke(null, records) as List<*>
            val attachments = linkedMapOf<Pair<Long, List<String>>, WeTypeClipboardAttachment>()
            for (model in display.filterNotNull()) {
                val category = MiuiClipboardCategory.fromViewType(api.type(model))
                if (category != MiuiClipboardCategory.Image && category != MiuiClipboardCategory.File) continue
                if (api.isTemp.invoke(model) == true) continue
                val synced = api.isSynced.invoke(model) == true
                val content = api.items(model) ?: continue
                val names = mutableListOf<String>()
                val uris = mutableListOf<String>()
                var preview: WeTypeAttachmentPreview? = null
                for (index in 0 until content.length()) {
                    val item = content.objectAt(index) ?: continue
                    val name = item.optString("uriFileName").trim()
                    val mime = item.optString("uriType")
                    val uri = item.optString("fileUri")
                    if (name.isBlank() || mime.isBlank() || uri.isBlank()) continue
                    if (synced && Uri.parse(uri).scheme != "content") continue
                    names.add(name)
                    uris.add(uri)
                    val candidate = readAttachmentPreview(item, synced)
                    if (preview == null || !preview.canLoadThumbnail && candidate.canLoadThumbnail) preview = candidate
                }
                if (names.isEmpty() || preview == null) continue
                val timestamp = api.time.invoke(model) as Long
                val deviceName = if (synced) (api.deviceName.invoke(model) as? String)?.trim()?.takeIf(String::isNotEmpty)
                    ?: "关联设备" else null
                val title = if (names.size == 1) names.first() else "${names.first()} 等 ${names.size} 项"
                attachments.putIfAbsent(timestamp to uris, WeTypeClipboardAttachment(
                    model = model,
                    category = category,
                    title = title,
                    names = names,
                    source = if (synced) null else clipboardAppSource(model),
                    timestamp = timestamp,
                    deviceName = deviceName,
                    preview = preview,
                ))
            }
            attachments.values.sortedByDescending(WeTypeClipboardAttachment::timestamp)
        } catch (error: ReflectiveOperationException) {
            Log.w(TAG, "Xiaomi clipboard attachment history unavailable: ${error.javaClass.simpleName}")
            emptyList()
        }
    }

    /** For mixed text and images the return value indicates native dispatch, since that API returns void. */
    fun paste(
        ime: InputMethodService,
        entry: WeTypeClipboardAttachment,
        expectedConnection: InputConnection? = ime.currentInputConnection,
    ): Boolean {
        val api = native ?: return false
        if (expectedConnection == null || ime.currentInputConnection !== expectedConnection) return false
        return try {
            val type = api.type(entry.model)
            when (type) {
                12, 13 -> {
                    api.commitMixed.invoke(null, ime, ime, entry.model, type, Handler(Looper.getMainLooper()))
                    true
                }
                11, in 14..24 -> {
                    val items = api.items(entry.model) ?: return false
                    api.commitFiles.invoke(null, ime, items, expectedConnection, api.isSynced.invoke(entry.model)) == true
                }
                else -> false
            }
        } catch (error: ReflectiveOperationException) {
            Log.w(TAG, "Xiaomi clipboard attachment could not be pasted: ${error.javaClass.simpleName}")
            false
        }
    }

    private fun readHistory(ime: InputMethodService, api: Bindings): List<Any> = try {
        // The native history reader also deletes expired files. This query only reads saved rows.
        ime.contentResolver.query(HISTORY_URI, null, null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex("phrase_content")
            if (column == -1) return@use emptyList()
            buildList {
                while (cursor.moveToNext()) {
                    val record = cursor.getString(column)?.let(::parseObject) ?: continue
                    try {
                        api.fromJson.invoke(null, record)?.let(::add)
                    } catch (_: InvocationTargetException) {
                        continue
                    }
                }
            }
        }.orEmpty()
    } catch (error: RuntimeException) {
        Log.w(TAG, "Xiaomi clipboard provider could not be read: ${error.javaClass.simpleName}")
        emptyList()
    }

    private fun readSyncedHistory(ime: InputMethodService, api: Bindings): List<Any> = try {
        (api.readSynced.invoke(null, ime) as List<*>).filterNotNull().filter { api.isSynced.invoke(it) == true }
    } catch (error: ReflectiveOperationException) {
        Log.w(TAG, "Xiaomi clipboard synced history unavailable: ${error.javaClass.simpleName}")
        emptyList()
    }

    private class Bindings(loader: ClassLoader) {
        private val manager = Class.forName("com.miui.inputmethod.MiuiClipboardManager", false, loader)
        private val model = Class.forName("com.miui.inputmethod.ClipboardContentModel", false, loader)
        private val util = Class.forName("com.miui.inputmethod.InputMethodUtil", false, loader)

        val international = Class.forName("miui.os.Build", false, loader).getField("IS_INTERNATIONAL_BUILD").getBoolean(null)
        val isClipboardAgreed = util.getMethod("isCtaAgreedCrossProcess", Context::class.java)
        val fromJson = model.getMethod("fromJSONObject", JSONObject::class.java)
        val classify = manager.getMethod("buildRecyclerViewDisplayList", List::class.java)
        val readSynced = manager.getMethod("getCrossDeviceClipboardData", Context::class.java)
        private val getType = model.getMethod("getType")
        private val getContent = model.getMethod("getContent")
        val time = model.getMethod("getTime")
        val isTemp = model.getMethod("isTemp")
        val isSynced = model.getMethod("isAcrossDevices")
        val deviceName = model.getMethod("getDeviceName")
        val commitMixed = manager.getMethod(
            "commitClipDataAndTrack", Context::class.java, InputMethodService::class.java,
            model, Int::class.javaPrimitiveType, Handler::class.java,
        )
        val commitFiles = manager.getDeclaredMethod(
            "commitFileData", InputMethodService::class.java, JSONArray::class.java,
            InputConnection::class.java, Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }

        fun type(record: Any): Int = getType.invoke(record) as Int

        fun items(record: Any): JSONArray? = try {
            JSONArray(getContent.invoke(record) as String)
        } catch (_: JSONException) {
            null
        }
    }

    private companion object {
        const val TAG = "WeTypeMiuix"
        val HISTORY_URI: Uri = Uri.parse("content://com.miui.phrase.input.provider/getClipboardList")

        fun parseObject(json: String): JSONObject? = try {
            JSONObject(json)
        } catch (_: JSONException) {
            null
        }

        fun JSONArray.objectAt(index: Int): JSONObject? = when (val item = opt(index)) {
            is JSONObject -> item
            is String -> parseObject(item)
            else -> null
        }
    }
}

internal fun readAttachmentPreview(item: JSONObject, synced: Boolean): WeTypeAttachmentPreview {
    val rawUri = item.optString("canReadFileUri").ifBlank { if (synced) item.optString("fileUri") else "" }
    val uri = Uri.parse(rawUri).takeIf { it.scheme == "content" && !it.authority.isNullOrBlank() }
    return WeTypeAttachmentPreview(
        mime = item.optString("uriType").trim().lowercase(),
        size = item.optLong("dataSize", -1),
        uri = uri,
        embedded = item.optString("thumbImage").takeIf { it.isNotEmpty() && it.length <= 262_144 },
    )
}

internal fun loadAttachmentThumbnail(context: Context, preview: WeTypeAttachmentPreview): Bitmap? {
    preview.embedded?.let { encoded ->
        try {
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            sampleImage { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }?.let { return it }
        } catch (_: IllegalArgumentException) {
            // Some stored thumbnails have invalid data, but the original clip can still be read.
        }
    }
    val uri = preview.uri ?: return null
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 29) {
        try {
            return resolver.loadThumbnail(uri, Size(256, 256), null)
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        } catch (_: IllegalArgumentException) {
        } catch (_: IllegalStateException) {
        }
    }
    if (!preview.mime.startsWith("image/")) return null
    return try {
        sampleImage { options -> resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}

private fun sampleImage(decode: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    decode(options)
    val longest = maxOf(options.outWidth, options.outHeight)
    if (options.outWidth <= 0 || options.outHeight <= 0 || longest > 32_768) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = Integer.highestOneBit(maxOf(1, longest / 256))
    return decode(options)
}
