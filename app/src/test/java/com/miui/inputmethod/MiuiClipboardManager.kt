package com.miui.inputmethod

import android.content.Context
import android.content.ClipboardManager
import org.json.JSONArray
import org.json.JSONObject

class MiuiClipboardManager {
    @JvmField
    var mIsSupportUriItemFromClipboard: Boolean = false

    fun isSupportUriItemFromClipboard(): Boolean = false

    fun recordClipboardData(value: ClipboardManager?) = Unit

    companion object {
        @JvmField
        var sIsCurrentImeSupportSuperClipboard: Boolean = false

        @JvmStatic
        fun getNoExpiredClipboardData(context: Context?, history: String, currentTime: Long): ArrayList<Any> =
            arrayListOf(context as Any?, history, currentTime).filterNotNullTo(arrayListOf())

        @JvmStatic
        fun jsonToBeanList(history: String): ArrayList<ClipboardContentModel> = ArrayList<ClipboardContentModel>().apply {
            val array = JSONArray(history)
            for (index in 0 until array.length()) add(ClipboardContentModel.fromJSONObject(array.getJSONObject(index)))
        }

        @JvmStatic
        fun addContentListToJsonArray(deviceId: String?, keepTemporary: Boolean, incoming: List<ClipboardContentModel>, history: String): String =
            error("The fixture calls the installed batch hook")
    }
}
