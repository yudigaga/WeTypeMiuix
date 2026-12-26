package local.wetypemiuix.hook

import android.content.ContentProvider
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Binder
import android.provider.Settings as SystemSettings
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.reflect.Modifier
import local.wetypemiuix.Settings
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.DexKitBridge

private const val INPUT_PROVIDER = "com.miui.provider.InputProvider"
private const val CLIPBOARD_MODEL = "com.miui.inputmethod.ClipboardContentModel"
private const val CLIPBOARD_MANAGER = "com.miui.inputmethod.MiuiClipboardManager"
private const val TAG = "WeTypeMiuix"

private data class ProviderMethods(
    val validation: java.lang.reflect.Method?,
    val retentionWrite: java.lang.reflect.Method?,
)

internal fun XposedInterface.installMiuiClipboardProvider(
    sourceDir: String,
    loader: ClassLoader,
    targetImePackage: String,
) {
    installClipboardAppSourceProvider(loader, targetImePackage)
    try {
        installClipboardAppSourceModel(Class.forName(CLIPBOARD_MODEL, false, loader))
    } catch (error: ClassNotFoundException) {
        log(Log.WARN, TAG, "MIUI clipboard app source model was not found", error)
    }
    val preferences = getRemotePreferences(Settings.GROUP)
    val capacity = { preferences.clipboardCapacity(Settings.KEY_SYSTEM_CAPACITY) }
    if (installClipboardBatchRetentionHook(loader, capacity)) HookReporter.ready(HookFeature.Sync)
    try {
        System.loadLibrary("dexkit")
        val methods = DexKitBridge.create(sourceDir).use { bridge ->
            val validation = bridge.findMethod {
                matcher {
                    declaredClass = INPUT_PROVIDER
                    returnType = "boolean"
                    usingStrings(
                        "InputProvider",
                        "Invalid caller UID: ",
                        "No package name for UID: ",
                        "Package validation failed: ",
                        "Unexpected error during package validation",
                    )
                }
            }.singleOrNull()?.getMethodInstance(loader)
            val retentionWrite = bridge.findMethod {
                matcher {
                    returnType = String::class.java.name
                    paramTypes(
                        Context::class.java.name,
                        SQLiteDatabase::class.java.name,
                        CLIPBOARD_MODEL,
                        String::class.java.name,
                    )
                    usingStrings("get savedList size :")
                }
            }.singleOrNull()?.getMethodInstance(loader)
            ProviderMethods(validation, retentionWrite)
        }
        if (methods.validation == null) {
            log(Log.WARN, TAG, "MIUI clipboard package validation method was not found")
        } else {
            installClipboardValidationHook(methods.validation, targetImePackage)
            HookReporter.ready(HookFeature.Provider)
        }
        if (methods.retentionWrite == null) {
            log(Log.WARN, TAG, "MIUI clipboard retention write method was not found")
        } else {
            if (installClipboardRetentionWriteHook(methods.retentionWrite, capacity = capacity)) {
                HookReporter.ready(HookFeature.Retention)
            }
        }
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, TAG, "MIUI clipboard hooks could not be resolved", error)
    } catch (error: LinkageError) {
        log(Log.WARN, TAG, "MIUI clipboard hooks could not be linked", error)
    } catch (error: HookFailedError) {
        log(Log.WARN, TAG, "MIUI clipboard hooks could not be installed", error)
    } catch (error: RuntimeException) {
        log(Log.WARN, TAG, "MIUI clipboard hooks could not be prepared", error)
    }
}

private fun XposedInterface.installClipboardValidationHook(
    validation: java.lang.reflect.Method,
    targetImePackage: String,
) {
    hook(validation).intercept { chain ->
        val allowed = try {
            val context = (chain.thisObject as? ContentProvider)?.context
            if (context == null) {
                false
            } else {
                val currentIme = SystemSettings.Secure.getString(
                    context.contentResolver,
                    SystemSettings.Secure.DEFAULT_INPUT_METHOD,
                )?.substringBefore('/')?.takeIf(String::isNotEmpty)
                shouldAllowCustomImeCall(
                    originalAllowed = false,
                    targetImePackage = targetImePackage,
                    currentImePackage = currentIme,
                    packagesForUid = context.packageManager.getPackagesForUid(Binder.getCallingUid()),
                )
            }
        } catch (error: RuntimeException) {
            log(Log.WARN, TAG, "MIUI clipboard caller could not be verified", error)
            false
        }
        if (allowed) true else chain.proceed()
    }
    log(Log.INFO, TAG, "Installed MIUI clipboard package validation hook")
}

private data class ClipboardStorageAccess(
    val parse: java.lang.reflect.Method,
    val getContent: java.lang.reflect.Method,
    val toJson: java.lang.reflect.Method,
    val deleteFile: java.lang.reflect.Method,
)

internal fun XposedInterface.installClipboardRetentionWriteHook(
    retentionWrite: java.lang.reflect.Method,
    loader: ClassLoader = retentionWrite.declaringClass.classLoader ?: ClassLoader.getSystemClassLoader(),
    capacity: () -> Int = { Settings.DEFAULT_CAPACITY },
): Boolean {
    val storage = try {
        resolveClipboardStorage(retentionWrite, loader)
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, TAG, "MIUI clipboard expanded storage methods were not found", error)
        null
    }
    hook(retentionWrite).intercept { chain ->
        val existing = chain.getArg(3) as? String
        if (existing.isNullOrEmpty()) return@intercept chain.proceed()
        if (storage != null) {
            try {
                val expanded = mergeClipboardHistory(chain, existing, storage, capacity())
                if (expanded != null) return@intercept expanded
            } catch (error: Exception) {
                log(Log.WARN, TAG, "MIUI clipboard expanded history could not be written", error)
            }
        }
        val arguments = try {
            val arguments = chain.args.toTypedArray()
            arguments[3] = refreshLocalClipboardTimes(existing, System.currentTimeMillis())
            arguments
        } catch (error: Exception) {
            log(Log.WARN, TAG, "MIUI clipboard retention timestamps could not be refreshed", error)
            null
        }
        if (arguments == null) chain.proceed() else chain.proceed(arguments)
    }
    log(Log.INFO, TAG, "Installed MIUI clipboard retention and capacity hook")
    return storage != null
}

internal fun XposedInterface.installClipboardBatchRetentionHook(
    loader: ClassLoader,
    capacity: () -> Int = { Settings.DEFAULT_CAPACITY },
): Boolean {
    try {
        val manager = Class.forName(CLIPBOARD_MANAGER, false, loader)
        val model = Class.forName(CLIPBOARD_MODEL, false, loader)
        val merge = manager.getDeclaredMethod(
            "addContentListToJsonArray", String::class.java, Boolean::class.javaPrimitiveType!!,
            List::class.java, String::class.java,
        )
        val parse = manager.getDeclaredMethod("jsonToBeanList", String::class.java).apply { isAccessible = true }
        val time = model.getMethod("getTime")
        val isTemp = model.getMethod("isTemp")
        val device = model.getMethod("getDeviceId")
        val toJson = model.getMethod("toJSONObject")
        hook(merge).intercept { chain ->
            val deviceId = chain.getArg(0) as? String
            val keepTemporary = chain.getArg(1) as Boolean
            val incoming = chain.getArg(2) as List<*>
            val existing = chain.getArg(3) as String
            val merged = try {
                val history = parse.invoke(null, existing) as Collection<*>
                val combined = LinkedHashSet(incoming.filterNotNull())
                combined.addAll(history.filterNotNull())
                // The host's sync merge writes back to the same local history as a single copy.
                val entries = combined.sortedByDescending { time.invoke(it) as Long }
                    .asSequence().filter {
                        keepTemporary || isTemp.invoke(it) != true || deviceId.isNullOrEmpty() || device.invoke(it) != deviceId
                    }.take(capacity())
                JSONArray().apply {
                    entries.forEach { put(toJson.invoke(it) as JSONObject) }
                }.toString()
            } catch (error: ReflectiveOperationException) {
                log(Log.WARN, TAG, "MIUI clipboard sync history could not be merged", error)
                null
            }
            merged ?: chain.proceed()
        }
        log(Log.INFO, TAG, "Installed MIUI clipboard sync retention hook")
        return true
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, TAG, "MIUI clipboard sync merge method was not found", error)
    } catch (error: LinkageError) {
        log(Log.WARN, TAG, "MIUI clipboard sync retention hook could not be linked", error)
    } catch (error: HookFailedError) {
        log(Log.WARN, TAG, "MIUI clipboard sync retention hook could not be installed", error)
    }
    return false
}

private fun resolveClipboardStorage(
    retentionWrite: java.lang.reflect.Method,
    loader: ClassLoader,
): ClipboardStorageAccess {
    val manager = Class.forName(CLIPBOARD_MANAGER, false, loader)
    val model = Class.forName(CLIPBOARD_MODEL, false, loader)
    val deleteFile = retentionWrite.declaringClass.declaredMethods.singleOrNull { method ->
        Modifier.isStatic(method.modifiers) && method.returnType == Boolean::class.javaPrimitiveType &&
            method.parameterTypes.contentEquals(
                arrayOf(Context::class.java, String::class.java, SQLiteDatabase::class.java),
            )
    } ?: throw NoSuchMethodException("MIUI clipboard attachment cleanup")
    return ClipboardStorageAccess(
        parse = manager.getDeclaredMethod("jsonToBeanList", String::class.java).apply { isAccessible = true },
        getContent = model.getDeclaredMethod("getContent").apply { isAccessible = true },
        toJson = model.getDeclaredMethod("toJSONObject").apply { isAccessible = true },
        deleteFile = deleteFile.apply { isAccessible = true },
    )
}

private fun XposedInterface.mergeClipboardHistory(
    chain: XposedInterface.Chain,
    existing: String,
    storage: ClipboardStorageAccess,
    capacity: Int,
): String? {
    val newModel = chain.getArg(2) ?: return null
    val oldModels = storage.parse.invoke(null, existing) as? Collection<*> ?: return null
    val remaining = oldModels.filterNotNull().toMutableList().apply { remove(newModel) }
    val ordered = listOf(newModel) + remaining
    val retained = ordered.take(capacity)
    val serialized = JSONArray().apply {
        retained.forEach { model -> put(storage.toJson.invoke(model) as JSONObject) }
    }.toString()
    val context = chain.getArg(0) as? Context
    val database = chain.getArg(1) as? SQLiteDatabase
    if (ordered.size > capacity && context != null && database != null) {
        val referenced = retained.flatMapTo(mutableSetOf()) { attachmentUris(storage.getContent.invoke(it) as? String) }
        for (model in ordered.drop(capacity)) {
            val content = storage.getContent.invoke(model) as? String
            if (content.isNullOrEmpty() || attachmentUris(content).any(referenced::contains)) continue
            try {
                storage.deleteFile.invoke(null, context, content, database)
            } catch (error: Exception) {
                log(Log.WARN, TAG, "MIUI clipboard evicted attachment could not be deleted", error)
            }
        }
    }
    return serialized
}

internal fun attachmentUris(content: String?): Set<String> {
    if (content == null || !content.contains("fileUri")) return emptySet()
    return try {
        val items = JSONArray(content)
        buildSet {
            for (index in 0 until items.length()) {
                val entry = when (val item = items.opt(index)) {
                    is JSONObject -> item
                    is String -> JSONObject(item)
                    else -> continue
                }
                entry.optString("fileUri").takeIf(String::isNotBlank)?.let(::add)
            }
        }
    } catch (_: org.json.JSONException) {
        emptySet()
    }
}
