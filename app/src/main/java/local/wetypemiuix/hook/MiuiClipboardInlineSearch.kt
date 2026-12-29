package local.wetypemiuix.hook

import android.content.Context
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.PopupWindow
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

internal class MiuiClipboardInlineSearch(service: Class<*>, version: WeTypeVersion) {
    private val editText = Class.forName(
        "com.tencent.wetype.plugin.hld.view.imeedittext.ImeEditText", false, service.classLoader,
    ).getConstructor(Context::class.java)
    private val localConnection = editText.declaringClass.getMethod("getImeInputConnection")
    private val routeConnection = service.getDeclaredMethod(version.select("B", "D"), Boolean::class.javaPrimitiveType!!)
    private val routeEditor = service.getDeclaredMethod(version.select("y", "z"), Boolean::class.javaPrimitiveType!!)
    private val hasLocalEditor = service.getDeclaredMethod(version.select("F", "H"))
    private val keyboardView = service.getDeclaredMethod(version.select("u", "v"))
    private val switchEditor = service.getDeclaredMethod(version.select("c0", "d0"), Boolean::class.javaPrimitiveType!!)
    private val startInput = service.getDeclaredMethod("onStartInput", EditorInfo::class.java, Boolean::class.javaPrimitiveType!!)
    private val hideWindow = service.getDeclaredMethod("onWindowHidden")

    private data class Active(
        val popup: PopupWindow,
        val ime: InputMethodService,
        val input: EditText,
        val connection: InputConnection,
        val editor: EditorInfo,
        val placement: ClipboardSearchPlacement,
        val exit: () -> Unit,
    )

    @Volatile private var active: Active? = null
    private var switching = false

    fun isEditing(): Boolean = active != null

    fun install(intercept: (Executable, XposedInterface.Hooker) -> Unit) {
        intercept(routeConnection) { chain ->
            active?.takeIf { it.ime === chain.thisObject }?.connection ?: chain.proceed()
        }
        intercept(routeEditor) { chain ->
            active?.takeIf { it.ime === chain.thisObject }?.editor ?: chain.proceed()
        }
        intercept(hasLocalEditor) { chain ->
            if (active?.ime === chain.thisObject) true else chain.proceed()
        }
        intercept(startInput) { chain ->
            endForEditorChange(chain.thisObject)
            chain.proceed()
        }
        intercept(hideWindow) { chain ->
            endForEditorChange(chain.thisObject)
            chain.proceed()
        }
    }

    fun createEditor(context: Context): EditText = editText.newInstance(context) as EditText

    fun start(popup: PopupWindow, ime: InputMethodService, input: EditText, exit: () -> Unit): Boolean {
        if (active != null || !popup.isShowing || !ime.isInputViewShown) return false
        val editor = EditorInfo().apply {
            packageName = ime.packageName
            fieldId = input.id
            inputType = input.inputType
            imeOptions = input.imeOptions
            initialSelStart = input.selectionStart
            initialSelEnd = input.selectionEnd
        }
        try {
            val keyboard = keyboardView.invoke(ime) as? View ?: return false
            val placement = ClipboardSearchPlacement.measure(popup, keyboard) ?: return false
            val local = localConnection.invoke(input) as? InputConnection ?: return false
            val connection = object : InputConnectionWrapper(local, false) {
                override fun performEditorAction(actionCode: Int): Boolean {
                    finishComposingText()
                    return true
                }
            }
            active = Active(popup, ime, input, connection, editor, placement, exit)
            placement.show(popup)
            input.requestFocus()
            switch(ime, true)
            return active?.popup === popup && popup.isShowing
        } catch (_: ReflectiveOperationException) {
            finish(popup)
            return false
        }
    }

    private fun endForEditorChange(ime: Any?) {
        if (switching) return
        val edit = active?.takeIf { it.ime === ime } ?: return
        switching = true
        try {
            edit.popup.dismiss()
        } finally {
            switching = false
        }
    }

    fun finish(popup: PopupWindow, dismissing: Boolean = false) {
        val edit = active?.takeIf { it.popup === popup } ?: return
        edit.connection.finishComposingText()
        active = null
        edit.input.clearFocus()
        if (!dismissing) edit.placement.restore(popup)
        edit.exit()
        if (!switching && edit.ime.isInputViewShown) {
            try {
                switch(edit.ime, false)
            } catch (_: ReflectiveOperationException) {
                // Editor routing is already restored even if the keyboard refresh failed.
            }
        }
    }

    private fun switch(ime: InputMethodService, local: Boolean) {
        switching = true
        try {
            switchEditor.invoke(ime, local)
        } finally {
            switching = false
        }
    }
}

private class ClipboardSearchPlacement(
    private val x: Int,
    private val y: Int,
    private val height: Int,
    private val searchY: Int,
    private val searchHeight: Int,
) {
    fun show(popup: PopupWindow) = popup.update(x, searchY, -1, searchHeight, true)
    fun restore(popup: PopupWindow) = popup.update(x, y, -1, height, true)

    companion object {
        fun measure(popup: PopupWindow, keyboard: View): ClipboardSearchPlacement? {
            val decor = popup.contentView.rootView
            val params = decor.layoutParams as? WindowManager.LayoutParams ?: return null
            val keyboardXY = IntArray(2).also(keyboard::getLocationOnScreen)
            val popupXY = IntArray(2).also(decor::getLocationOnScreen)
            val screen = Rect().also(keyboard::getWindowVisibleDisplayFrame)
            val available = keyboardXY[1] - screen.top
            val minimumHeight = (46 * decor.resources.displayMetrics.density).toInt()
            if (available < minimumHeight || decor.height == 0 || keyboard.height == 0) return null
            val currentBottom = popupXY[1] + decor.height
            if (currentBottom <= keyboardXY[1]) {
                return ClipboardSearchPlacement(params.x, params.y, decor.height, params.y, decor.height)
            }
            val height = minOf(decor.height, available)
            val targetTop = keyboardXY[1] - height
            val y = if (params.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.BOTTOM) {
                params.y + currentBottom - keyboardXY[1]
            } else {
                params.y + targetTop - popupXY[1]
            }
            return ClipboardSearchPlacement(params.x, params.y, decor.height, y, height)
        }
    }
}
