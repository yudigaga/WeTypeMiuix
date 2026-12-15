package local.wetypemiuix

import org.json.JSONException
import org.json.JSONObject

internal object SwipeBindings {
    const val QWERTY = "qwertyuiopasdfghjklzxcvbnm"
    const val T9 = "123456789"
    private const val MAX_ACTION = 12
    const val MAX_LABEL_LENGTH = 6
    val defaultLabels = listOf("", "←", "→", "↑", "↓", "全选", "剪切", "复制", "粘贴", "退格", "空格", "收起", "切换")

    fun parse(data: String): Map<Char, Int> = buildMap {
        if (data.length > (QWERTY.length + T9.length) * 6) return@buildMap
        for (entry in data.split(',')) {
            val key = entry.firstOrNull() ?: continue
            if (entry.getOrNull(1) != ':' || key !in QWERTY && key !in T9) continue
            val action = entry.substring(2).toIntOrNull() ?: continue
            if (action in 1..MAX_ACTION) put(key, action)
        }
    }

    fun encode(bindings: Map<Char, Int>): String = bindings.toSortedMap()
        .filter { (key, action) -> (key in QWERTY || key in T9) && action in 1..MAX_ACTION }
        .entries.joinToString(",") { (key, action) -> "$key:$action" }

    fun labels(data: String): Map<Int, String> {
        if (data.isEmpty() || data.length > 1024) return emptyMap()
        val json = try {
            JSONObject(data)
        } catch (_: JSONException) {
            return emptyMap()
        }
        return buildMap {
            for (action in 1..MAX_ACTION) {
                val label = json.optString(action.toString()).filterNot(Char::isISOControl).take(MAX_LABEL_LENGTH)
                if (label.isNotBlank()) put(action, label)
            }
        }
    }

    fun encodeLabels(labels: Map<Int, String>): String {
        if (labels.isEmpty()) return ""
        val json = JSONObject()
        for ((action, label) in labels.toSortedMap()) {
            if (action !in 1..MAX_ACTION) continue
            val clean = label.filterNot(Char::isISOControl).take(MAX_LABEL_LENGTH)
            if (clean.isNotBlank()) json.put(action.toString(), clean)
        }
        return if (json.length() == 0) "" else json.toString()
    }
}
