package com.android.server.inputmethod

import android.content.Context

class InputMethodManagerServiceImpl {
    fun isCallingBetweenCustomIME(context: Context, uid: Int): Boolean = context.packageName.isNotEmpty() && uid >= 0
}
