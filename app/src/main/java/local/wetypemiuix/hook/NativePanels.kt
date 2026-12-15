package local.wetypemiuix.hook

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.util.Log
import android.view.View
import java.lang.reflect.Method

internal class NativePanels(private val loader: ClassLoader) {
    private data class PhrasePanel(val manager: Any, val keyboardType: Any, val show: Method)

    private val phrasePanel by lazy {
        val manager = Class.forName("com.tencent.wetype.plugin.hld.model.N", false, loader)
        val keyboard = Class.forName("com.tencent.wetype.plugin.hld.keyboard.t", false, loader)
        val phraseType = keyboard.enumConstants?.firstOrNull { (it as Enum<*>).name == "CustomPhraseAndClipboard" }
            ?: throw NoSuchFieldException("CustomPhraseAndClipboard")
        val instance = manager.getField("a").get(null) ?: throw NoSuchFieldException("N.a")
        PhrasePanel(instance, phraseType, manager.getMethod("n3", keyboard, Bundle::class.java))
    }

    private val settingsAction by lazy {
        val settings = Class.forName("com.tencent.wetype.plugin.hld.settings.b", false, loader)
        val callback = Class.forName("kotlin.jvm.functions.Function2", false, loader)
        settings.getMethod("d", Context::class.java, View::class.java, Int::class.java, Long::class.java, callback)
    }

    fun openPhrases(service: InputMethodService): Boolean = openTabs(service, PHRASES_TAB)

    fun openClipboard(service: InputMethodService): Boolean = openTabs(service, CLIPBOARD_TAB)

    fun openTypingKeyboard(service: InputMethodService): Boolean = openWhenShown(service) {
        val panel = phrasePanel
        panel.manager.javaClass.getMethod("Q2", Boolean::class.javaPrimitiveType!!).invoke(panel.manager, false)
    }

    fun openLayoutEditor(service: InputMethodService, anchor: View): Boolean = openWhenShown(service) {
        settingsAction.invoke(null, service, anchor, HEIGHT_ADJUST_ACTION, 0L, null)
    }

    private fun openTabs(service: InputMethodService, tab: Int): Boolean = openWhenShown(service) {
        val panel = phrasePanel
        val arguments = Bundle().apply { putInt("target_tab_index", tab) }
        panel.show.invoke(panel.manager, panel.keyboardType, arguments)
    }

    private inline fun openWhenShown(service: InputMethodService, action: () -> Unit): Boolean {
        if (!service.isInputViewShown) return false
        return try {
            action()
            true
        } catch (error: ReflectiveOperationException) {
            Log.w(TAG, "Could not open WeType's keyboard panel: ${error.javaClass.simpleName}")
            false
        }
    }

    private companion object {
        const val TAG = "WeTypeMiuix"
        const val CLIPBOARD_TAB = 0
        const val PHRASES_TAB = 1
        const val HEIGHT_ADJUST_ACTION = 2131297394
    }
}
