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

internal fun miuiClipboardFileNames(content: String?): List<String> {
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
            }
            val name = (item?.opt("uriFileName") as? String)?.trim()
            if (!name.isNullOrEmpty()) add(name)
        }
    }
}

private val searchSeparators = Regex("[\\s\\p{Z}._\\p{Pd}]+")

private fun normalizeSearchText(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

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

    fun matches(candidate: String): Boolean {
        val text = normalizeSearchText(candidate)
        if (text.contains(literal, ignoreCase = true)) return true
        if (words.isEmpty()) return false
        val joined = text.replace(searchSeparators, "")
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
