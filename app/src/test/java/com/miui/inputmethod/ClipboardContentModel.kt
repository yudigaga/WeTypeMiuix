package com.miui.inputmethod

import org.json.JSONObject

class ClipboardContentModel(var content: String = "", var time: Long = 0L) {
    fun toJSONObject(): JSONObject = JSONObject().put("content", content).put("time", time)

    override fun equals(other: Any?): Boolean =
        other is ClipboardContentModel && (other.time == time || other.content == content)

    override fun hashCode(): Int = content.hashCode()

    companion object {
        @JvmStatic
        fun fromJSONObject(value: JSONObject): ClipboardContentModel =
            ClipboardContentModel(value.optString("content"), value.optLong("time"))
    }
}
