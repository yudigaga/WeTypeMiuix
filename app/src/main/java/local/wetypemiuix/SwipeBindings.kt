package local.wetypemiuix

import org.json.JSONException
import org.json.JSONObject

internal object SwipeBindings {
    const val QWERTY = "qwertyuiopasdfghjklzxcvbnm"
    const val T9 = "123456789"
    const val OPEN_MODULE_SETTINGS = 13
    const val OPEN_WETYPE_SETTINGS = 14
    const val OPEN_CLIPBOARD = 15
    const val OPEN_PHRASES = 16
    const val MAX_LABEL_LENGTH = 6
    val defaultLabels = listOf("", "←", "→", "↑", "↓", "全选", "剪切", "复制", "粘贴", "退格", "空格", "收起", "切换",
        "模块", "设置", "剪贴板", "常用语")
    private val actions = 1..defaultLabels.lastIndex
    private val legacyKeys = (QWERTY + T9).map(Char::toString).toSet()

    private fun supports(key: String) = key in legacyKeys || key in SwipeFunctionKey.bindingIds

    fun parse(data: String): Map<String, Int> = buildMap {
        if (data.length > 1024) return@buildMap
        for (entry in data.split(',')) {
            val separator = entry.indexOf(':')
            if (separator < 1) continue
            val key = entry.substring(0, separator)
            if (!supports(key)) continue
            val action = entry.substring(separator + 1).toIntOrNull() ?: continue
            if (action in actions) put(key, action)
        }
    }

    fun encode(bindings: Map<String, Int>): String = bindings.toSortedMap()
        .filter { (key, action) -> supports(key) && action in actions }
        .entries.joinToString(",") { (key, action) -> "$key:$action" }

    fun labels(data: String): Map<Int, String> {
        if (data.isEmpty() || data.length > 1024) return emptyMap()
        val json = try {
            JSONObject(data)
        } catch (_: JSONException) {
            return emptyMap()
        }
        return buildMap {
            for (action in actions) {
                val label = json.optString(action.toString()).filterNot(Char::isISOControl).take(MAX_LABEL_LENGTH)
                if (label.isNotBlank()) put(action, label)
            }
        }
    }

    fun encodeLabels(labels: Map<Int, String>): String {
        if (labels.isEmpty()) return ""
        val json = JSONObject()
        for ((action, label) in labels.toSortedMap()) {
            if (action !in actions) continue
            val clean = label.filterNot(Char::isISOControl).take(MAX_LABEL_LENGTH)
            if (clean.isNotBlank()) json.put(action.toString(), clean)
        }
        return if (json.length() == 0) "" else json.toString()
    }
}

internal enum class SwipeFunctionKey(val id: String, val glyph: String, val label: String, val inQwerty: Boolean = true, val inT9: Boolean = true) {
    Shift("shift", "⇧", "大小写", inT9 = false),
    Delete("delete", "⌫", "退格"),
    NewLine("newline_clear", "换行", "换行／重输", inQwerty = false),
    Emoji("emoji", "☺", "表情"),
    Symbol("symbol", "符号", "符号", inQwerty = false),
    Number("num", "123", "数字"),
    Punctuation("dot", "，。", "标点", inT9 = false),
    Space("space", "空格", "空格／语音"),
    Language("chSwitch", "中英", "中英切换"),
    Enter("enter", "↵", "回车／搜索");

    fun bindingId(t9: Boolean) = if (t9) "t9_$id" else "qwerty_$id"

    companion object {
        val bindingIds = entries.flatMap { key ->
            listOfNotNull(key.bindingId(false).takeIf { key.inQwerty }, key.bindingId(true).takeIf { key.inT9 })
        }.toSet()

        private val byHostId = entries.associateBy(SwipeFunctionKey::id) + mapOf("enSwitch" to Language, "at" to Punctuation)
        fun fromHostId(id: String) = byHostId[id]
    }
}

internal fun swipeBindingKey(keyboardType: String, buttonId: String?): String? {
    val prefix = when (keyboardType) {
        "ChineseT9" -> "S1_key_"
        "ChineseQwerty" -> "S2_key_"
        "EnglishQwerty" -> "S3_key_"
        else -> return null
    }
    if (buttonId == null) return null
    val t9 = keyboardType == "ChineseT9"
    if (buttonId.startsWith(prefix)) {
        val key = buttonId.substring(prefix.length).singleOrNull() ?: return null
        return key.toString().takeIf { key in (if (t9) SwipeBindings.T9 else SwipeBindings.QWERTY) }
    }
    val key = SwipeFunctionKey.fromHostId(buttonId) ?: return null
    return key.bindingId(t9).takeIf { if (t9) key.inT9 else key.inQwerty }
}
