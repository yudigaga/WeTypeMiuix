package com.miui.inputmethod

import android.content.Context

class InputMethodUtil {
    companion object {
        @JvmStatic
        fun hasBooleanMetaData(context: Context, key: String): Boolean = context.packageName == key
    }
}
