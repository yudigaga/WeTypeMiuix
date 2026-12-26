package local.wetypemiuix

import java.text.Normalizer
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class MiuiClipboardSource(val packageName: String, val appName: String?) {
    val label: String get() = appName ?: packageName

    fun toJson() = JSONObject().put("packageName", packageName).put("appName", appName)

    companion object {
        const val UNKNOWN_LABEL = "来源应用未知"
        const val JSON_KEY = "wetypemiuixSourceApp"

        fun fromJson(record: JSONObject): MiuiClipboardSource? {
            if (record.optBoolean("isAcrossDevices") || record.optBoolean("isTemp")) return null
            val source = record.optJSONObject(JSON_KEY) ?: return null
            val name = (source.opt("packageName") as? String)?.takeIf(String::isNotBlank) ?: return null
            val label = (source.opt("appName") as? String)?.trim()?.takeIf(String::isNotEmpty)
            return MiuiClipboardSource(name, label)
        }
    }
}

internal data class ClipboardFile(val name: String, val uri: String?, val bytes: Long?)

internal fun miuiClipboardFileNames(content: String?): List<String> = miuiClipboardFiles(content).map { it.name }

internal fun miuiClipboardFiles(content: String?): List<ClipboardFile> {
    if (content == null || !content.contains("uriFileName")) return emptyList()
    val items = try {
        JSONArray(content)
    } catch (_: JSONException) {
        return emptyList()
    }
    return buildList {
        for (index in 0 until items.length()) {
            val item = when (val value = items.opt(index)) {
                is JSONObject -> value
                is String -> try {
                    JSONObject(value)
                } catch (_: JSONException) {
                    null
                }
                else -> null
            } ?: continue
            val name = (item.opt("uriFileName") as? String)?.trim()?.takeIf(String::isNotEmpty) ?: continue
            add(ClipboardFile(name, (item.opt("fileUri") as? String)?.takeIf(String::isNotBlank),
                item.optLong("dataSize", -1L).takeIf { it >= 0L }))
        }
    }
}

private val searchSeparators = Regex("[\\s\\p{Z}._\\p{Pd}]+")

private fun normalizeSearchText(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

internal class ClipboardSearchText(value: String) {
    val text = normalizeSearchText(value)
    val joined by lazy(LazyThreadSafetyMode.NONE) { text.replace(searchSeparators, "") }
}

internal class ClipboardSearchFields(source: MiuiClipboardSource?, values: List<String>) {
    private val fields = buildList {
        add(ClipboardSearchText(source?.label ?: MiuiClipboardSource.UNKNOWN_LABEL))
        if (source?.appName != null) add(ClipboardSearchText(source.packageName))
        for (value in values) add(ClipboardSearchText(value))
    }

    fun matches(query: MiuiClipboardSearchQuery): Boolean = fields.any(query::matches)
}

internal class MiuiClipboardSearchQuery(value: String) {
    private val literal = normalizeSearchText(value).trim()
    private val words = literal.split(searchSeparators).filter(String::isNotEmpty)
    private val compact = words.joinToString("")
    private val orderedCharacters = words.singleOrNull()?.codePoints()?.toArray()
        ?.takeIf { it.size >= 3 && it.all(Character::isLetterOrDigit) }
        ?.map { String(Character.toChars(it)) }

    val isEmpty: Boolean get() = literal.isEmpty()

    fun matchesSource(source: MiuiClipboardSource?): Boolean =
        matches(source?.label ?: MiuiClipboardSource.UNKNOWN_LABEL) ||
            (source != null && source.appName != null && matches(source.packageName))

    fun matches(candidate: String): Boolean = matches(ClipboardSearchText(candidate))

    fun matches(candidate: ClipboardSearchText): Boolean {
        val text = candidate.text
        if (text.contains(literal, ignoreCase = true)) return true
        if (words.isEmpty()) return false
        val joined = candidate.joined
        if (joined.contains(compact, ignoreCase = true)) return true
        if (words.size > 1) return words.all { joined.contains(it, ignoreCase = true) }
        var offset = 0
        for (character in orderedCharacters ?: return false) {
            val next = joined.indexOf(character, offset, ignoreCase = true)
            if (next < 0) return false
            offset = next + character.length
        }
        return true
    }
}
