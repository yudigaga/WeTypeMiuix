package local.wetypemiuix.hook

import android.app.AppComponentFactory
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.provider.Settings as SystemSettings
import android.util.Log
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import io.github.libxposed.api.error.HookFailedError
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicReference
import local.wetypemiuix.HyperOs
import local.wetypemiuix.Settings

class WeTypeModule : XposedModule() {
    private var currentService: WeakReference<InputMethodService>? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        val unusedWeTypeProcess = param.processName.startsWith(PACKAGE_NAME) && param.processName != IME_PROCESS
        if (apiVersion != XposedInterface.API_102 || unusedWeTypeProcess || !HyperOs.isSupported) {
            detach()
        }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        if (frameworkProperties and XposedInterface.PROP_CAP_SYSTEM == 0L) {
            log(Log.WARN, TAG, "The framework did not expose system process hooks")
            return
        }
        installSystemImePermissionHook(param.classLoader)
        installSystemClipboardAppSource(param.classLoader, PACKAGE_NAME)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        if (param.packageName == MIUI_PHRASE_PACKAGE) {
            installMiuiClipboardProvider(param.applicationInfo.sourceDir, param.classLoader, PACKAGE_NAME)
            return
        }
        if (param.packageName != PACKAGE_NAME) return

        val instantiateService = AppComponentFactory::class.java.getMethod(
            "instantiateService", ClassLoader::class.java, String::class.java, Intent::class.java,
        )
        var serviceHooked = false
        hook(instantiateService).intercept { chain ->
            val result = chain.proceed()
            if (!serviceHooked && chain.getArg(1) == IME_SERVICE && result is InputMethodService) {
                // Tinker can replace the package loader before Android creates the service.
                serviceHooked = installServiceCreateHook(result.javaClass, chain.getArg(0) as ClassLoader)
            }
            result
        }
    }

    private fun installServiceCreateHook(service: Class<out InputMethodService>, loader: ClassLoader): Boolean {
        val onCreate = try {
            service.getDeclaredMethod("onCreate")
        } catch (error: ReflectiveOperationException) {
            log(Log.WARN, TAG, "WeType input service could not be resolved", error)
            return false
        }

        var initialized = false
        hook(onCreate).intercept { chain ->
            val instance = chain.thisObject as InputMethodService
            currentService = WeakReference(instance)
            if (!initialized) {
                initialized = true
                installHooks(instance, service, loader)
            }
            chain.proceed()
        }
        return true
    }

    private fun installSystemImePermissionHook(loader: ClassLoader) {
        try {
            val owner = Class.forName(INPUT_METHOD_MANAGER_SERVICE, false, loader)
            val permissionChecks = owner.declaredMethods.filter { method ->
                method.name == "isCallingBetweenCustomIME" &&
                    method.returnType == Boolean::class.javaPrimitiveType && method.parameterCount >= 2 &&
                    Context::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                    method.parameterTypes[1] == Int::class.javaPrimitiveType
            }
            if (permissionChecks.isEmpty()) {
                log(Log.WARN, TAG, "MIUI custom IME permission method was not found")
                return
            }
            for (method in permissionChecks) {
                hook(method).intercept { chain ->
                    val original = chain.proceed() as Boolean
                    HookReporter.bind(chain.getArg(0) as? Context)
                    if (original) return@intercept true
                    val context = chain.getArg(0) as? Context ?: return@intercept false
                    val callingUid = chain.getArg(1) as? Int ?: return@intercept false
                    val currentIme = SystemSettings.Secure.getString(
                        context.contentResolver,
                        SystemSettings.Secure.DEFAULT_INPUT_METHOD,
                    )?.substringBefore('/')?.takeIf(String::isNotEmpty)
                    shouldAllowCustomImeCall(
                        original,
                        PACKAGE_NAME,
                        currentIme,
                        context.packageManager.getPackagesForUid(callingUid),
                    )
                }
            }
            log(Log.INFO, TAG, "Installed MIUI custom IME permission hook")
            HookReporter.ready(HookFeature.SystemIme)
        } catch (error: ReflectiveOperationException) {
            log(Log.WARN, TAG, "MIUI custom IME permission hook could not be resolved", error)
        } catch (error: LinkageError) {
            log(Log.WARN, TAG, "MIUI custom IME permission hook could not be linked", error)
        } catch (error: HookFailedError) {
            log(Log.WARN, TAG, "MIUI custom IME permission hook could not be installed", error)
        }
    }

    @Suppress("DEPRECATION")
    private fun installHooks(context: InputMethodService, service: Class<*>, loader: ClassLoader) {
        HookReporter.bind(context)
        val info = try {
            context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        } catch (error: PackageManager.NameNotFoundException) {
            log(Log.WARN, TAG, "Could not verify the WeType package version", error)
            return
        }
        val version = WeTypeVersion.resolve(info.versionName, info.longVersionCode)
        if (version == null) {
            log(Log.INFO, TAG, "Unsupported WeType version ${info.versionName} (${info.longVersionCode})")
            return
        }

        val preferences = getRemotePreferences(Settings.GROUP)
        val onCreateInputView: Method
        val onWindowShown: Method
        try {
            onCreateInputView = service.getDeclaredMethod("onCreateInputView")
            onWindowShown = service.getDeclaredMethod("onWindowShown")
        } catch (error: ReflectiveOperationException) {
            moduleLog(preferences, Log.WARN, "WeType input view lifecycle methods could not be resolved", error)
            return
        }

        val panels = NativePanels(loader, version)
        val bottomBar = BottomBar(preferences, panels, version)
        val searchHooks = mutableListOf<XposedInterface.HookHandle>()
        val clipboardSearch = try {
            MiuiClipboardInlineSearch(service, version).also { search ->
                search.install { method, callback -> searchHooks += hook(method).intercept(callback) }
            }
        } catch (error: ReflectiveOperationException) {
            searchHooks.asReversed().forEach { it.unhook() }
            moduleLog(preferences, Log.WARN, "The clipboard inline editor could not be resolved", error)
            null
        } catch (error: HookFailedError) {
            searchHooks.asReversed().forEach { it.unhook() }
            moduleLog(preferences, Log.WARN, "The clipboard inline editor could not be installed", error)
            null
        }
        val attachments = AtomicReference<WeTypeClipboardFiles?>()
        val monetAssets = HostMonetAssets(context, moduleApplicationInfo)
        installMiuiImeBottom(preferences, service, loader, bottomBar, PACKAGE_NAME, clipboardSearch, monetAssets) { targetLoader ->
            if (attachments.get() == null) attachments.compareAndSet(null, WeTypeClipboardFiles(targetLoader))
        }
        if (installWeTypeClipboardRetention(loader, version, preferences)) HookReporter.ready(HookFeature.LocalHistory)
        if (clipboardSearch != null) {
            try {
                val installed = installWeTypeClipboardPanel(loader, version, { currentService?.get() }, preferences, panels, clipboardSearch,
                    installWeTypeClipboardSource(loader, context), attachments::get)
                if (installed) HookReporter.ready(HookFeature.Clipboard)
            } catch (error: ReflectiveOperationException) {
                moduleLog(preferences, Log.WARN, "Clipboard source methods could not be resolved", error)
            }
        }
        installInputViewHooks(onCreateInputView, onWindowShown, preferences, bottomBar)
        installCandidateToolbarHook(loader, preferences, bottomBar)
        if (installAppearanceHooks(loader, version, preferences, context, monetAssets)) HookReporter.ready(HookFeature.Monet)
        installNativeBlur(loader, preferences)
        installClipboardAppearance(loader, version, preferences)
        try {
            installFeedbackHooks(this, loader, version, preferences, context.applicationContext)
            HookReporter.ready(HookFeature.Feedback)
        } catch (error: ReflectiveOperationException) {
            moduleLog(preferences, Log.WARN, "WeType feedback methods could not be resolved", error)
        } catch (error: HookFailedError) {
            moduleLog(preferences, Log.WARN, "WeType feedback hooks could not be installed", error)
        }
        try {
            val doublePin = WeTypeDoublePinScheme(loader, version)
            installSwipeHooks(this, loader, preferences, panels, doublePin, { clipboardSearch?.isEditing() == true }) {
                currentService?.get()
            }
            installSwipeLabels(loader, preferences, doublePin)
            HookReporter.ready(HookFeature.Gestures)
        } catch (error: ReflectiveOperationException) {
            moduleLog(preferences, Log.WARN, "WeType swipe gestures could not be installed", error)
        } catch (error: HookFailedError) {
            moduleLog(preferences, Log.WARN, "WeType gesture hooks could not be installed", error)
        }
        moduleLog(preferences, Log.INFO, "MIUI/HyperOS module initialized for WeType ${version.versionName} (${info.longVersionCode}, ${loader.javaClass.simpleName})")
    }

    private fun installCandidateToolbarHook(
        loader: ClassLoader,
        preferences: SharedPreferences,
        bottomBar: BottomBar,
    ) {
        try {
            val candidate = Class.forName("com.tencent.wetype.plugin.hld.candidate.ImeCandidateView", false, loader)
            val int = Int::class.javaPrimitiveType!!
            val onLayout = candidate.getDeclaredMethod("onLayout", Boolean::class.javaPrimitiveType!!, int, int, int, int)
            hook(onLayout).intercept { chain ->
                val result = chain.proceed()
                bottomBar.onCandidateLayout(chain.thisObject as View)
                result
            }
        } catch (error: ReflectiveOperationException) {
            moduleLog(preferences, Log.WARN, "Could not resolve WeType's candidate toolbar layout", error)
        } catch (error: HookFailedError) {
            moduleLog(preferences, Log.WARN, "Could not attach the candidate toolbar shortcuts", error)
        }
    }

    private fun installInputViewHooks(
        onCreateInputView: Method,
        onWindowShown: Method,
        preferences: SharedPreferences,
        bottomBar: BottomBar,
    ) {
        var trackedView: WeakReference<View>? = null
        var baseAlpha = 1f
        var appliedAlpha: Float? = null

        fun applyOpacity(view: View) {
            val currentAlpha = view.alpha
            if (trackedView?.get() !== view || currentAlpha != appliedAlpha) {
                trackedView = WeakReference(view)
                baseAlpha = currentAlpha
            }
            val percent = preferences.appearanceInt(Settings.KEY_OPACITY, view.context.isNightUi())
                .coerceIn(Settings.MIN_OPACITY, Settings.DEFAULT_PERCENT)
            val desiredAlpha = baseAlpha * (percent.toFloat() / Settings.DEFAULT_PERCENT)
            if (currentAlpha != desiredAlpha) view.alpha = desiredAlpha
            appliedAlpha = desiredAlpha
        }

        hook(onCreateInputView).intercept { chain ->
            val result = chain.proceed()
            if (result is View) {
                applyOpacity(result)
                bottomBar.attach(chain.thisObject as InputMethodService, result)
            }
            result
        }
        hook(onWindowShown).intercept { chain ->
            val result = chain.proceed()
            trackedView?.get()?.let(::applyOpacity)
            bottomBar.refresh()
            result
        }
    }

    companion object {
        private const val TAG = "WeTypeMiuix"
        private const val PACKAGE_NAME = "com.tencent.wetype"
        private const val MIUI_PHRASE_PACKAGE = "com.miui.phrase"
        private const val IME_PROCESS = "$PACKAGE_NAME:hld"
        private const val IME_SERVICE = "$PACKAGE_NAME.plugin.hld.WxHldService"
        private const val INPUT_METHOD_MANAGER_SERVICE =
            "com.android.server.inputmethod.InputMethodManagerServiceImpl"
    }
}

internal fun shouldAllowCustomImeCall(
    originalAllowed: Boolean,
    targetImePackage: String,
    currentImePackage: String?,
    packagesForUid: Array<out String>?,
): Boolean = originalAllowed ||
    (currentImePackage == targetImePackage && packagesForUid?.contains(targetImePackage) == true)
