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
    const val INSERT_TEXT = 17
    const val INSERT_SYMBOL = 18
    const val INSERT_DATE = 19
    const val INSERT_TIME = 20
    const val UNDO = 21
    const val REDO = 22
    const val DELETE_LINE = 23
    const val LINE_START = 24
    const val LINE_END = 25
    const val MAX_TEXT_LENGTH = 64
    const val MAX_TEXT_BYTES = 128 * 1024
    const val MAX_LABEL_LENGTH = 6
    val defaultLabels = listOf("", "←", "→", "↑", "↓", "全选", "剪切", "复制", "粘贴", "退格", "空格", "收起", "切换",
        "模块", "设置", "剪贴板", "常用语", "文本", "符号", "日期", "时间", "撤销", "重做", "删行", "行首", "行尾")
    private val actions = 1..defaultLabels.lastIndex
    private val baseKeys = buildSet {
        addAll((QWERTY + T9).map(Char::toString))
        addAll(SwipeFunctionKey.bindingIds)
        for (scheme in SwipeDoublePinScheme.entries) {
            for (t9 in listOf(false, true)) {
                for (key in (if (t9) T9 else QWERTY)) add(scheme.bindingId(t9, key.toString()))
                for (key in SwipeFunctionKey.entries) {
                    if (key.supports(t9)) add(scheme.bindingId(t9, key.id))
                }
            }
        }
    }
    private val supportedKeys = SwipeStroke.entries.flatMap { stroke -> baseKeys.map(stroke::slot) }.toSet()
    private val maxBindingsLength = supportedKeys.sumOf { it.length + 4 }

    fun needsText(action: Int) = action == INSERT_TEXT || action == INSERT_SYMBOL

    fun texts(data: String): Map<String, String> {
        if (data.isEmpty()) return emptyMap()
        require(data.encodeToByteArray().size <= MAX_TEXT_BYTES)
        val json = JSONObject(data)
        return buildMap {
            for (slot in json.keys()) {
                if (slot !in supportedKeys) continue
                val text = json.getString(slot)
                require(text.isNotEmpty() && text.codePointCount(0, text.length) <= MAX_TEXT_LENGTH)
                put(slot, text)
            }
        }
    }

    fun encodeTexts(texts: Map<String, String>): String? {
        if (texts.isEmpty()) return ""
        val data = JSONObject()
        for ((slot, text) in texts.toSortedMap()) {
            if (slot !in supportedKeys || text.isEmpty() || text.codePointCount(0, text.length) > MAX_TEXT_LENGTH) return null
            data.put(slot, text)
        }
        return data.toString().takeIf { it.encodeToByteArray().size <= MAX_TEXT_BYTES }
    }

    fun parse(data: String): Map<String, Int> = buildMap {
        if (data.length > maxBindingsLength) return@buildMap
        for (entry in data.split(',')) {
            val separator = entry.indexOf(':')
            if (separator < 1) continue
            val key = entry.substring(0, separator)
            if (key !in supportedKeys) continue
            val action = entry.substring(separator + 1).toIntOrNull() ?: continue
            if (action in actions) put(key, action)
        }
    }

    fun encode(bindings: Map<String, Int>): String = bindings.toSortedMap()
        .filter { (key, action) -> key in supportedKeys && action in actions }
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
                val label = cleanLabel(json.optString(action.toString()))
                if (label.isNotBlank()) put(action, label)
            }
        }
    }

    fun encodeLabels(labels: Map<Int, String>): String {
        if (labels.isEmpty()) return ""
        val json = JSONObject()
        for ((action, label) in labels.toSortedMap()) {
            if (action !in actions) continue
            val clean = cleanLabel(label)
            if (clean.isNotBlank()) json.put(action.toString(), clean)
        }
        return if (json.length() == 0) "" else json.toString()
    }

    private fun cleanLabel(label: String): String {
        val clean = label.filterNot(Char::isISOControl)
        val count = minOf(MAX_LABEL_LENGTH, clean.codePointCount(0, clean.length))
        return clean.substring(0, clean.offsetByCodePoints(0, count))
    }
}

internal enum class SwipeStroke(private val prefix: String, val held: Boolean, val up: Boolean) {
    Down("", false, false),
    Up("u_", false, true),
    HoldDown("hd_", true, false),
    HoldUp("hu_", true, true);

    fun slot(key: String): String = if (prefix.isEmpty()) key else prefix + key
}

internal enum class SwipeDoublePinScheme(val hostId: Int, val title: String) {
    Sogou(1, "搜狗双拼"),
    Microsoft(2, "微软双拼"),
    Xiaohe(3, "小鹤双拼"),
    Natural(5, "自然码"),
    PlusPlus(4, "拼音加加"),
    Ziguang(6, "紫光双拼"),
    SmartAbc(7, "智能ABC");

    val usesSemicolon: Boolean get() = this == Sogou || this == Microsoft || this == Ziguang
    fun bindingId(t9: Boolean, key: String) = if (t9) "dp9_${hostId}_$key" else "dp26_${hostId}_$key"

    companion object {
        fun fromHostId(id: Int) = entries.firstOrNull { it.hostId == id }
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
    fun supports(t9: Boolean) = if (t9) inT9 else inQwerty

    companion object {
        val bindingIds = entries.flatMap { key ->
            listOfNotNull(key.bindingId(false).takeIf { key.inQwerty }, key.bindingId(true).takeIf { key.inT9 })
        }.toSet()

        private val byHostId = entries.associateBy(SwipeFunctionKey::id) + mapOf("enSwitch" to Language, "at" to Punctuation)
        fun fromHostId(id: String) = byHostId[id]
    }
}

internal fun isDoublePinKeyboard(keyboardType: String) = keyboardType == "DoublePinT9" || keyboardType == "DoublePinQwerty"

internal fun swipeBindingKey(keyboardType: String, buttonId: String?, scheme: SwipeDoublePinScheme? = null): String? {
    val prefix = when (keyboardType) {
        "ChineseT9", "DoublePinT9" -> "S1_key_"
        "ChineseQwerty", "DoublePinQwerty" -> "S2_key_"
        "EnglishQwerty" -> "S3_key_"
        else -> return null
    }
    if (buttonId == null) return null
    val t9 = keyboardType == "ChineseT9" || keyboardType == "DoublePinT9"
    val doublePin = isDoublePinKeyboard(keyboardType)
    if (buttonId.startsWith(prefix)) {
        val key = buttonId.substring(prefix.length).singleOrNull() ?: return null
        if (key !in (if (t9) SwipeBindings.T9 else SwipeBindings.QWERTY)) return null
        return if (doublePin) scheme?.bindingId(t9, key.toString()) else key.toString()
    }
    val key = SwipeFunctionKey.fromHostId(buttonId) ?: return null
    if (!key.supports(t9)) return null
    return if (doublePin) scheme?.bindingId(t9, key.id) else key.bindingId(t9)
}
