package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.InputMethodManager
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import kotlin.math.abs
import local.wetypemiuix.Settings
import local.wetypemiuix.SwipeBindings
import local.wetypemiuix.isDoublePinKeyboard
import local.wetypemiuix.swipeBindingKey

internal fun installSwipeHooks(
    module: XposedModule,
    loader: ClassLoader,
    prefs: SharedPreferences,
    panels: NativePanels,
    doublePin: WeTypeDoublePinScheme,
    currentService: () -> InputMethodService?,
) {
    val keyboard = Class.forName("com.tencent.wetype.plugin.hld.keyboard.selfdraw.o", false, loader)
    val touch = keyboard.getDeclaredMethod("onTouch", View::class.java, MotionEvent::class.java)
    val keyType = keyboard.getMethod("getKeyboardType")
    val actionButton = keyboard.getDeclaredMethod("getActionButton")
    val longPress = keyboard.getDeclaredMethod("getHasCallLongClick").apply { isAccessible = true }
    val id = actionButton.returnType.getDeclaredMethod("K")
    var gesture: SwipeGesture? = null
    var lastSetting = ""
    var bindings = emptyMap<String, Int>()

    module.hook(touch).setPriority(XposedInterface.PRIORITY_DEFAULT + 10).intercept { chain ->
        val view = chain.thisObject as View
        val event = chain.getArg(1) as? MotionEvent ?: return@intercept chain.proceed()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            gesture = null
            val result = chain.proceed()
            val setting = prefs.getString(Settings.KEY_SWIPE_BINDINGS, "").orEmpty()
            if (setting != lastSetting) {
                lastSetting = setting
                bindings = SwipeBindings.parse(setting)
            }
            if (bindings.isNotEmpty()) {
                val type = (keyType.invoke(view) as Enum<*>).name
                val button = actionButton.invoke(view)
                val buttonId = button?.let { id.invoke(it) as? String }
                val scheme = if (isDoublePinKeyboard(type)) doublePin.current() else null
                val key = swipeBindingKey(type, buttonId, scheme)
                val action = key?.let(bindings::get)
                if (action != null) gesture = SwipeGesture(view, event, action)
            }
            return@intercept result
        }

        val active = gesture?.takeIf { it.view.get() === view && it.downTime == event.downTime }
            ?: return@intercept chain.proceed()
        if (event.pointerCount != 1 || event.getPointerId(0) != active.pointer) {
            gesture = null
            return@intercept chain.proceed()
        }
        if (event.actionMasked != MotionEvent.ACTION_MOVE && event.actionMasked != MotionEvent.ACTION_UP) {
            gesture = null
            return@intercept chain.proceed()
        }

        val dx = abs(event.x - active.x)
        val dy = event.y - active.y
        val swipe = dy >= active.threshold && dy > dx * 1.35f
        val released = event.actionMasked == MotionEvent.ACTION_UP
        if (released) gesture = null
        val service = currentService()

        if (active.claimed) {
            if (released && swipe && service != null) performSwipeAction(service, panels, active.action)
            return@intercept true
        }
        if (service == null || longPress.invoke(view) == true || dx >= active.threshold && dx >= dy ||
            dy <= -active.threshold
        ) {
            gesture = null
            return@intercept chain.proceed()
        }

        if (swipe) {
            // Let the stock touch path clear its pressed key and long-press timer without committing the key.
            val cancelled = MotionEvent.obtain(event)
            try {
                cancelled.action = MotionEvent.ACTION_CANCEL
                chain.proceed(arrayOf(chain.getArg(0), cancelled))
            } finally {
                cancelled.recycle()
            }
            active.claimed = true
            if (released) performSwipeAction(service, panels, active.action)
            return@intercept true
        }

        if (!released && dy > active.touchSlop && dy > dx * 1.35f) {
            // Defer downward motion for a bound key until we can distinguish it from an ordinary tap.
            return@intercept true
        }
        chain.proceed()
    }
}

private class SwipeGesture(view: View, event: MotionEvent, val action: Int) {
    val view = WeakReference(view)
    val downTime = event.downTime
    val pointer = event.getPointerId(0)
    val x = event.x
    val y = event.y
    val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
    val threshold = maxOf(28f * view.resources.displayMetrics.density, touchSlop * 1.5f)
    var claimed = false
}

private fun performSwipeAction(service: InputMethodService, panels: NativePanels, action: Int) {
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
    }
}
