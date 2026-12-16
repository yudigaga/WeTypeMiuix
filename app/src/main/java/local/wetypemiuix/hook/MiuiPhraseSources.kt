package local.wetypemiuix.hook

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.Toast
import java.lang.reflect.Method
import java.security.MessageDigest
import java.util.concurrent.Executors
import local.wetypemiuix.MiuiClipboardSource
import org.json.JSONException
import org.json.JSONObject

internal class MiuiPhraseSources private constructor(
    private val phrasesUri: Uri,
    private val getId: Method,
    private val getWords: Method,
    private val queryPhrases: Method,
) {
    fun origin(context: Context, item: Any): MiuiClipboardSource? {
        val id = getId.invoke(item) as Long
        if (id <= 0) return null
        val record = preferences(context).getString(id.toString(), null) ?: return null
        val text = getWords.invoke(item) as? String ?: return null
        return try {
            val saved = JSONObject(record)
            if (saved.optString("digest") == phraseDigest(text)) MiuiClipboardSource.fromJson(saved) else null
        } catch (_: JSONException) {
            null
        }
    }

    fun openFromClipboard(
        context: Context,
        text: String,
        source: MiuiClipboardSource?,
        onSaved: (ArrayList<*>) -> Unit = {},
    ) {
        if (text.isBlank()) return
        val app = context.applicationContext
        worker.execute {
            val result = try {
                save(app, text, source)
            } catch (_: RuntimeException) {
                SaveResult.Failed
            }
            val phrases = if (result.saved) {
                try {
                    queryPhrases.invoke(null, app) as? ArrayList<*>
                } catch (_: ReflectiveOperationException) {
                    null
                }
            } else null
            main.post {
                Toast.makeText(app, result.message, Toast.LENGTH_SHORT).show()
                if (phrases != null) onSaved(phrases)
            }
        }
    }

    private fun save(context: Context, text: String, source: MiuiClipboardSource?): SaveResult {
        val resolver = context.contentResolver
        val duplicate = resolver.query(
            phrasesUri, arrayOf("_id"), "words = ? AND status != ?", arrayOf(text, "1"), null,
        )?.use { it.moveToFirst() } ?: return SaveResult.Failed
        if (duplicate) return SaveResult.Duplicate

        // These are the fields written when MIUI's AddPhraseActivity confirms a new phrase.
        val rowUri = resolver.insert(phrasesUri, ContentValues().apply {
            put("words", text)
            put("status", 2)
        }) ?: return SaveResult.Failed
        val id = ContentUris.parseId(rowUri).takeIf { it > 0 } ?: return SaveResult.Failed
        if (source == null) return SaveResult.Saved

        // Keep app metadata local. The digest guards against reused row IDs and edited text.
        val recorded = try {
            val record = JSONObject()
                .put("digest", phraseDigest(text))
                .put(MiuiClipboardSource.JSON_KEY, source.toJson())
            preferences(context).edit().putString(id.toString(), record.toString()).commit()
        } catch (_: RuntimeException) {
            false
        }
        return if (recorded) SaveResult.Saved else SaveResult.SourceUnavailable
    }

    private enum class SaveResult(val saved: Boolean, val message: String) {
        Saved(true, "已保存为常用语"),
        SourceUnavailable(true, "已保存为常用语，来源记录失败"),
        Duplicate(false, "这条常用语已存在"),
        Failed(false, "保存常用语失败"),
    }

    companion object {
        private val worker by lazy { Executors.newSingleThreadExecutor() }
        private val main by lazy { Handler(Looper.getMainLooper()) }

        fun install(loader: ClassLoader): MiuiPhraseSources? = try {
            val util = Class.forName("com.miui.inputmethod.InputMethodUtil", false, loader)
            val words = util.getDeclaredField("WORDS_CONTENT_URI").apply { isAccessible = true }.get(null) as Uri
            val uri = words.buildUpon().path("/phrase").build()
            val entity = Class.forName("com.miui.provider.PhraseEntityImpl", false, loader)
            MiuiPhraseSources(
                uri, entity.getMethod("getId"), entity.getMethod("getWords"),
                util.getMethod("queryPhraseEntity", Context::class.java),
            )
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }
}

private fun preferences(context: Context) =
    context.getSharedPreferences("wetypemiuix_phrase_sources", Context.MODE_PRIVATE)

private fun phraseDigest(text: String): String =
    Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
