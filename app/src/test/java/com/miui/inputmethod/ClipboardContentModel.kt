package com.miui.inputmethod

import org.json.JSONObject

class ClipboardContentModel(
    var content: String = "",
    var time: Long = 0L,
    var deviceId: String = "",
    private val temporary: Boolean = false,
) {
    fun toJSONObject(): JSONObject =
        JSONObject().put("content", content).put("time", time).put("deviceId", deviceId).put("isTemp", temporary)
    fun isTemp(): Boolean = temporary

    override fun equals(other: Any?): Boolean =
        other is ClipboardContentModel && (other.time == time || other.content == content)

    override fun hashCode(): Int = content.hashCode()

    companion object {
        @JvmStatic
        fun fromJSONObject(value: JSONObject): ClipboardContentModel =
            ClipboardContentModel(value.optString("content"), value.optLong("time"), value.optString("deviceId"), value.optBoolean("isTemp"))
    }
}
