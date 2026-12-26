package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import local.wetypemiuix.Settings
import local.wetypemiuix.SwipeBindings
import local.wetypemiuix.SwipeCommand
import local.wetypemiuix.SwipeMap
import local.wetypemiuix.SwipeResult
import local.wetypemiuix.SwipeTracker
import local.wetypemiuix.currentLine
import local.wetypemiuix.isDoublePinKeyboard
import local.wetypemiuix.swipeBindingKey

internal fun installSwipeHooks(
    module: XposedModule,
    loader: ClassLoader,
    prefs: SharedPreferences,
    panels: NativePanels,
    doublePin: WeTypeDoublePinScheme,
    isSearching: () -> Boolean,
    currentService: () -> InputMethodService?,
) {
    val keyboard = Class.forName("com.tencent.wetype.plugin.hld.keyboard.selfdraw.o", false, loader)
    val touch = keyboard.getDeclaredMethod("onTouch", View::class.java, MotionEvent::class.java)
    val keyType = keyboard.getMethod("getKeyboardType")
    val actionButton = keyboard.getDeclaredMethod("getActionButton")
    val longPress = keyboard.getDeclaredMethod("getHasCallLongClick").apply { isAccessible = true }
    val id = actionButton.returnType.getDeclaredMethod("K")
    val findButton = keyboard.getDeclaredMethod("x1", MotionEvent::class.java, Boolean::class.javaPrimitiveType).apply {
        isAccessible = true
    }
    var gesture: SwipeGesture? = null
    var replay: MotionEvent? = null
    var lastSetting = ""
    var lastTexts = ""
    var bindings = SwipeMap(emptyMap(), emptyMap())

    module.hook(touch).setPriority(XposedInterface.PRIORITY_DEFAULT + 10).intercept { chain ->
        val view = chain.thisObject as View
        val event = chain.getArg(1) as? MotionEvent ?: return@intercept chain.proceed()
        if (event === replay) return@intercept chain.proceed()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            gesture?.dispose()
            gesture = null
            if (isSearching()) return@intercept chain.proceed()
            val setting = prefs.getString(Settings.KEY_SWIPE_BINDINGS, "").orEmpty()
            if (setting.isEmpty()) return@intercept chain.proceed()
            val texts = prefs.getString(Settings.KEY_SWIPE_TEXTS, "").orEmpty()
            if (setting != lastSetting || texts != lastTexts) {
                bindings = SwipeMap(SwipeBindings.parse(setting), SwipeBindings.texts(texts))
                lastSetting = setting
                lastTexts = texts
            }
            val service = currentService() ?: return@intercept chain.proceed()
            val type = (keyType.invoke(view) as Enum<*>).name
            val scheme = if (isDoublePinKeyboard(type)) doublePin.current() ?: return@intercept chain.proceed() else null
            // Keys with hold bindings must not start WeType's voice, repeat or long-click timers.
            val result = if (bindings.hasHolds) null else chain.proceed()
            val button = if (bindings.hasHolds) findButton.invoke(view, event, true) else actionButton.invoke(view)
            val buttonId = button?.let { id.invoke(it) as? String }
            val key = swipeBindingKey(type, buttonId, scheme)
            val commands = key?.let(bindings.byKey::get)
            if (commands != null) {
                val tracker = SwipeTracker(commands, view.resources.displayMetrics.density,
                    ViewConfiguration.get(view.context).scaledTouchSlop.toFloat(),
                    prefs.swipeInt(Settings.KEY_SWIPE_DISTANCE_DP), prefs.swipeInt(Settings.KEY_SWIPE_UP_DISTANCE_DP),
                    ViewConfiguration.getLongPressTimeout().toLong())
                gesture = SwipeGesture(view, service, event, tracker)
                if (tracker.reserveHold) return@intercept true
            }
            return@intercept if (bindings.hasHolds) chain.proceed() else result
        }

        val active = gesture?.takeIf { it.view.get() === view && it.downTime == event.downTime }
            ?: return@intercept chain.proceed()
        val released = event.actionMasked == MotionEvent.ACTION_UP
        val cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
        if (released || cancelled) gesture = null
        val searching = isSearching()
        if (!searching && !active.tracker.reserveHold && !active.consumed && longPress.invoke(view) == true) {
            gesture = null
            return@intercept chain.proceed()
        }
        val service = currentService()
        val changedEditor = service == null || service !== active.service.get() ||
            released && service.currentInputConnection !== active.connection.get()
        val state = active.tracker.update(
            event.x - active.x, event.y - active.y, event.eventTime - event.downTime, released,
            singlePointer = event.pointerCount == 1 && event.getPointerId(0) == active.pointer &&
                (released || event.actionMasked == MotionEvent.ACTION_MOVE),
            cancelled = cancelled || changedEditor || searching,
        )
        if (state == SwipeResult.Native) {
            gesture = null
            active.buffered?.let { down ->
                replay = down
                try {
                    touch.invoke(view, chain.getArg(0), down)
                } finally {
                    replay = null
                    active.dispose()
                }
            }
            return@intercept chain.proceed()
        }
        if (state == SwipeResult.Pending) {
            if (active.buffered != null || active.tracker.stroke != null) return@intercept true
            return@intercept chain.proceed()
        }
        if (!active.consumed && active.buffered == null) {
            // The native down was delivered. Release the pressed key without committing it.
            val cancel = MotionEvent.obtain(event)
            try {
                cancel.action = MotionEvent.ACTION_CANCEL
                chain.proceed(arrayOf(chain.getArg(0), cancel))
            } finally {
                cancel.recycle()
            }
        }
        active.dispose()
        active.consumed = true
        if (state == SwipeResult.Commit && !isSearching() && service != null && service === currentService() &&
            active.connection.get() === service.currentInputConnection
        ) {
            active.tracker.command?.let { performSwipeAction(service, panels, it) }
        }
        true
    }
}

internal fun SharedPreferences.swipeInt(key: String): Int {
    val preference = Settings.integers.getValue(key)
    return getInt(key, preference.default).coerceIn(preference.range)
}

private class SwipeGesture(view: View, service: InputMethodService, event: MotionEvent, val tracker: SwipeTracker) {
    val view = WeakReference(view)
    val connection = WeakReference(service.currentInputConnection)
    val service = WeakReference(service)
    val downTime = event.downTime
    val pointer = event.getPointerId(0)
    val x = event.x
    val y = event.y
    var consumed = false
    var buffered: MotionEvent? = if (tracker.reserveHold) MotionEvent.obtain(event) else null

    fun dispose() {
        buffered?.recycle()
        buffered = null
    }
}

private fun performSwipeAction(service: InputMethodService, panels: NativePanels, command: SwipeCommand) {
    val action = command.action
    when (action) {
        1 -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
        2 -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
        3 -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
        4 -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
        5 -> service.currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
        6 -> service.currentInputConnection?.performContextMenuAction(android.R.id.cut)
        7 -> service.currentInputConnection?.performContextMenuAction(android.R.id.copy)
        8 -> service.currentInputConnection?.performContextMenuAction(android.R.id.paste)
        9 -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        10 -> service.sendKeyChar(' ')
        11 -> service.requestHideSelf(0)
        12 -> service.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        SwipeBindings.OPEN_MODULE_SETTINGS -> openModuleSettings(service)
        SwipeBindings.OPEN_WETYPE_SETTINGS -> openWeTypeSettings(service)
        SwipeBindings.OPEN_CLIPBOARD -> panels.openClipboard(service)
        SwipeBindings.OPEN_PHRASES -> panels.openPhrases(service)
        SwipeBindings.INSERT_TEXT, SwipeBindings.INSERT_SYMBOL -> service.currentInputConnection?.commitText(command.text, 1)
        SwipeBindings.INSERT_DATE -> service.currentInputConnection?.commitText(LocalDate.now().toString(), 1)
        SwipeBindings.INSERT_TIME -> service.currentInputConnection?.commitText(LocalTime.now().format(clock), 1)
        SwipeBindings.UNDO -> service.currentInputConnection?.performContextMenuAction(android.R.id.undo)
        SwipeBindings.REDO -> service.currentInputConnection?.performContextMenuAction(android.R.id.redo)
        SwipeBindings.DELETE_LINE, SwipeBindings.LINE_START, SwipeBindings.LINE_END ->
            service.currentInputConnection?.editLine(action)
    }
}

private val clock = DateTimeFormatter.ofPattern("HH:mm")

private fun InputConnection.editLine(action: Int) {
    val extracted = getExtractedText(ExtractedTextRequest(), 0) ?: return
    val text = extracted.text ?: return
    if (extracted.startOffset != 0 || extracted.partialStartOffset >= 0) return
    val cursor = extracted.selectionEnd
    val line = currentLine(text, cursor) ?: return
    when (action) {
        SwipeBindings.LINE_START -> setSelection(line.start, line.start)
        SwipeBindings.LINE_END -> setSelection(line.end, line.end)
        SwipeBindings.DELETE_LINE -> {
            if (cursor != extracted.selectionStart || line.removeStart == line.removeEnd) return
            // Some editors return a truncated snapshot. Verify the tail before removing a final line.
            if (line.removeEnd == text.length) {
                val tail = getTextAfterCursor(text.length - cursor + 1, 0) ?: return
                if (!tail.contentEquals(text.subSequence(cursor, text.length))) return
            }
            if (!finishComposingText()) return
            deleteSurroundingText(cursor - line.removeStart, line.removeEnd - cursor)
        }
    }
}
