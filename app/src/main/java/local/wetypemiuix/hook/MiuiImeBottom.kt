package local.wetypemiuix.hook

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Insets
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private const val BOTTOM_MANAGER = "com.miui.inputmethod.InputMethodBottomManager"
private val bottomViewParameters = arrayOf(
    LayoutInflater::class.java,
    ViewGroup::class.java,
    ViewGroup::class.java,
    View::class.java,
    ViewGroup::class.java,
    InputMethodManager::class.java,
    InputMethodService::class.java,
)
private val bottomViewParametersWithContext = arrayOf(Context::class.java, *bottomViewParameters)

internal fun XposedInterface.installMiuiImeBottom(
    preferences: SharedPreferences,
    service: Class<*>,
    loader: ClassLoader,
    bottomBar: BottomBar,
    targetImePackage: String,
    clipboardSearch: MiuiClipboardInlineSearch?,
    monetAssets: HostMonetAssets,
    onClipboardLoader: (ClassLoader) -> Unit,
) {
    val installed = ConcurrentHashMap.newKeySet<Class<*>>()
    val installedFilters = ConcurrentHashMap.newKeySet<Class<*>>()
    val installedSupportLists = ConcurrentHashMap.newKeySet<Class<*>>()

    fun install(owner: Class<*>) {
        if (!installed.add(owner)) return
        if (owner.name == BOTTOM_MANAGER) installMiuiBottomMonet(owner, service, preferences, monetAssets)
        try {
            val methods = owner.declaredMethods
            val supportChecks = methods.filter { method ->
                method.name == "isImeSupport" && method.returnType == Boolean::class.javaPrimitiveType &&
                    !Modifier.isAbstract(method.modifiers)
            }
            val supportFlag = owner.declaredFields.firstOrNull {
                it.name == "sIsImeSupport" && it.type == Int::class.javaPrimitiveType &&
                    Modifier.isStatic(it.modifiers) && !Modifier.isFinal(it.modifiers)
            }?.apply {
                isAccessible = true
                setInt(null, 1)
            }
            for (method in methods) {
                if (method.name != "addMiuiBottomView") continue
                val offset = when {
                    method.parameterTypes.contentEquals(bottomViewParameters) -> 0
                    method.parameterTypes.contentEquals(bottomViewParametersWithContext) -> 1
                    else -> continue
                }
                hook(method).intercept { chain ->
                    if (!service.isInstance(chain.getArg(offset + 6))) return@intercept chain.proceed()
                    supportFlag?.setInt(null, 1)
                    val result = chain.proceed()
                    bottomBar.observeNativeBottomArea(
                        chain.getArg(offset + 2) as? ViewGroup,
                        chain.getArg(offset + 4) as? ViewGroup,
                    )
                    result
                }
            }
            for (method in supportChecks) {
                hook(method).intercept { true }
            }
            if (supportChecks.isNotEmpty() || supportFlag != null) {
                moduleLog(preferences, Log.INFO, "Installed MIUI fullscreen eligibility hooks for ${owner.name}")
            }
        } catch (error: ReflectiveOperationException) {
            moduleLog(preferences, Log.WARN, "Could not set MIUI fullscreen eligibility in ${owner.name}", error)
        } catch (error: LinkageError) {
            moduleLog(preferences, Log.WARN, "Could not resolve MIUI bottom methods in ${owner.name}", error)
        } catch (error: HookFailedError) {
            moduleLog(preferences, Log.WARN, "Could not hook MIUI bottom methods in ${owner.name}", error)
        }
    }

    fun installUnsupportedFilter(owner: Class<*>) {
        if (!installedFilters.add(owner)) return
        try {
            for (method in owner.declaredMethods.filter { it.name == "deleteNotSupportIme" }) {
                hook(method).intercept { null }
            }
        } catch (error: HookFailedError) {
            moduleLog(preferences, Log.WARN, "Could not hook MIUI unsupported-IME filter in ${owner.name}", error)
        } catch (error: LinkageError) {
            moduleLog(preferences, Log.WARN, "Could not resolve MIUI unsupported-IME filter in ${owner.name}", error)
        }
    }

    @Suppress("DEPRECATION")
    fun installSupportImeList(owner: Class<*>) {
        if (!installedSupportLists.add(owner)) return
        try {
            val method = owner.declaredMethods.firstOrNull {
                it.name == "getSupportIme" && it.parameterCount == 0 && Modifier.isStatic(it.modifiers)
            } ?: return
            val helper = owner.getDeclaredField("sBottomViewHelper").apply { isAccessible = true }
            val manager = helper.type.getDeclaredField("mImm").apply { isAccessible = true }
            hook(method).intercept { chain ->
                val inputMethodManager = helper.get(null)?.let(manager::get) as? InputMethodManager
                    ?: return@intercept chain.proceed()
                inputMethodManager.enabledInputMethodList
            }
        } catch (error: ReflectiveOperationException) {
            moduleLog(preferences, Log.WARN, "Could not resolve MIUI supported-IME list in ${owner.name}", error)
        } catch (error: LinkageError) {
            moduleLog(preferences, Log.WARN, "Could not resolve MIUI supported-IME list in ${owner.name}", error)
        } catch (error: HookFailedError) {
            moduleLog(preferences, Log.WARN, "Could not hook MIUI supported-IME list in ${owner.name}", error)
        }
    }

    fun installBottomManager(targetLoader: ClassLoader) {
        installMiuiClipboardRetention(targetLoader, targetImePackage)
        findMiuiClass("com.miui.inputmethod.MiuiClipboardManager", targetLoader)?.let {
            installClipboardAppSourceCapture(it)
            onClipboardLoader(targetLoader)
        }
        findMiuiClass("com.miui.inputmethod.InputMethodClipboardPhrasePopupView", targetLoader)?.let {
            installMiuiScreenshotHistory(it, preferences, targetImePackage)
        }
        if (clipboardSearch != null) installMiuiClipboardFilters(targetLoader, preferences, clipboardSearch, monetAssets)
        findMiuiClass("$BOTTOM_MANAGER\$MiuiSwitchInputMethodListener", targetLoader)?.let(::installUnsupportedFilter)
        findMiuiClass(BOTTOM_MANAGER, targetLoader)?.let { owner ->
            install(owner)
            installSupportImeList(owner)
        }
    }

    val frameworkLoader = InputMethodService::class.java.classLoader
    for (name in listOf("InputMethodServiceInjector", "InputMethodServiceStubImpl")) {
        findMiuiClass("android.inputmethodservice.$name", frameworkLoader)?.let(::install)
        findMiuiClass(
            "android.inputmethodservice.$name\$MiuiSwitchInputMethodListener",
            frameworkLoader,
        )?.let(::installUnsupportedFilter)
    }
    if (Build.VERSION.SDK_INT >= 35) installWeTypeContentInsets(preferences, service, loader, bottomBar)

    installBottomManager(loader)
    val dexManager = findMiuiClass("android.inputmethodservice.InputMethodModuleManager", frameworkLoader) ?: return
    try {
        val loadDex = dexManager.getDeclaredMethod("loadDex", ClassLoader::class.java, String::class.java)
        hook(loadDex).intercept { chain ->
            val result = chain.proceed()
            val dexLoader = chain.getArg(0) as ClassLoader
            installBottomManager(dexLoader)
            result
        }
    } catch (error: NoSuchMethodException) {
        moduleLog(preferences, Log.WARN, "Could not resolve MIUI input method dex loader", error)
    } catch (error: HookFailedError) {
        moduleLog(preferences, Log.WARN, "Could not hook MIUI input method dex loader", error)
    }
}

@RequiresApi(35)
private fun XposedInterface.installWeTypeContentInsets(
    preferences: SharedPreferences,
    service: Class<*>,
    loader: ClassLoader,
    bottomBar: BottomBar,
) {
    try {
        val insetType = loader.loadClass("androidx.core.graphics.d")
        val handler = loader.loadClass("${service.name}\$m0").getDeclaredMethod("a", View::class.java, insetType)
        val toPlatformInsets = insetType.getMethod("e")
        val fromPlatformInsets = insetType.getMethod("d", Insets::class.java)
        hook(handler).intercept { chain ->
            val view = chain.getArg(0) as View
            if (!bottomBar.nativeBottomOccupiesSpaceBelow(view)) return@intercept chain.proceed()
            val windowInsets = view.rootWindowInsets ?: return@intercept chain.proceed()
            val navigationBottom = windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val safeBottom = windowInsets.getInsets(
                WindowInsets.Type.statusBars() or WindowInsets.Type.captionBar() or WindowInsets.Type.displayCutout(),
            ).bottom
            if (navigationBottom <= safeBottom) return@intercept chain.proceed()
            val original = toPlatformInsets.invoke(chain.getArg(1)) as Insets
            if (original.bottom != navigationBottom) return@intercept chain.proceed()

            // Change only the padding input to WeType's own callback. The ROM still receives the window insets.
            val adjusted = Insets.of(original.left, original.top, original.right, safeBottom)
            chain.proceed(arrayOf(view, fromPlatformInsets.invoke(null, adjusted)))
        }
    } catch (error: ReflectiveOperationException) {
        moduleLog(preferences, Log.WARN, "Could not resolve WeType's edge-to-edge padding callback", error)
    } catch (error: HookFailedError) {
        moduleLog(preferences, Log.WARN, "Could not hook WeType's edge-to-edge padding callback", error)
    }
}

private fun findMiuiClass(name: String, loader: ClassLoader?): Class<*>? = try {
    Class.forName(name, false, loader)
} catch (_: ClassNotFoundException) {
    null
}
