package local.wetypemiuix.hook

import android.content.ClipData
import android.content.ContentProvider
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.util.LruCache
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.io.ByteArrayOutputStream
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import local.wetypemiuix.MiuiClipboardSource
import org.json.JSONObject

private const val TAG = "WeTypeMiuix"
private const val AUTHORITY = "com.miui.phrase.input.provider"
private const val STAGE_SOURCE = "wetypemiuix_stage_clipboard_source"
private const val TAKE_SOURCE = "wetypemiuix_take_clipboard_source"
private const val PUBLISH_ICON = "wetypemiuix_publish_source_icon"
private const val GET_ICON = "wetypemiuix_get_source_icon"
private const val SOURCE_PACKAGE = "sourcePackage"
private const val SOURCE_LABEL = "sourceLabel"
private const val SOURCE_ICON = "sourceIcon"
private const val READER_UID = "readerUid"
private const val NO_WAIT = "noWait"
private const val MAX_ICON_BYTES = 8_192
private const val ICON_SIZE = 40
private val providerUri by lazy { Uri.parse("content://$AUTHORITY") }
private val intType = Int::class.javaPrimitiveType!!
private val installedModels = ConcurrentHashMap.newKeySet<Class<*>>()
private val installedManagers = ConcurrentHashMap.newKeySet<Class<*>>()

private data class ClipboardObservation(val sourcePackage: String, val time: Long)
private class ClipboardRead(val uid: Int, val user: Int) {
    var observation: ClipboardObservation? = null
}

internal fun XposedInterface.installSystemClipboardAppSource(loader: ClassLoader, imePackage: String) {
    try {
        val service = Class.forName("com.android.server.clipboard.ClipboardService", false, loader)
        val impl = Class.forName("${service.name}\$ClipboardImpl", false, loader)
        val getClip = impl.sourceMethod("getPrimaryClip", String::class.java, String::class.java, intType, intType)
        val getStore = service.sourceMethod("getClipboardLocked", intType, intType)
        val getUserId = UserHandle::class.java.sourceMethod("getUserId", intType)
        val isDefaultIme = service.sourceMethod("isDefaultIme", intType, String::class.java)
        val owner = impl.sourceField("this\$0")
        val lock = service.sourceField("mLock")
        val storeType = getStore.returnType
        val primary = storeType.sourceField("primaryClip")
        val primarySource = storeType.sourceField("mPrimaryClipPackage")
        val readNotification = service.declaredMethods.singleOrNull {
            it.name == "showAccessNotificationLocked" && it.parameterTypes.contentEquals(
                arrayOf(String::class.java, intType, intType, storeType, intType),
            )
        }
        val getContext = service.getMethod("getContext")
        val contextForUser = Context::class.java.getMethod("createContextAsUser", UserHandle::class.java, intType)
        val reportedError = AtomicBoolean()
        val reportedRead = AtomicBoolean()
        val reportedMissing = AtomicBoolean()
        val activeRead = ThreadLocal<ClipboardRead>()
        val icons = LruCache<Pair<Int, String>, ByteArray>(32)
        val transfers = ThreadPoolExecutor(
            1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(16),
            { task -> Thread(task, "WeTypeClipboardSource") }, ThreadPoolExecutor.DiscardOldestPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }

        if (readNotification != null) try {
            hook(readNotification).intercept { chain ->
                val read = activeRead.get()
                val store = chain.getArg(3)
                if (read != null && store != null && chain.getArg(0) == imePackage && chain.getArg(1) == read.uid &&
                    chain.getArg(2) == read.user && chain.getArg(4) == 0
                ) {
                    val clip = primary.get(store) as? ClipData
                    val pkg = primarySource.get(store) as? String
                    if (clip != null && !pkg.isNullOrEmpty()) read.observation = ClipboardObservation(pkg, clip.description.timestamp)
                }
                chain.proceed()
            }
        } catch (error: HookFailedError) {
            log(Log.WARN, TAG, "Clipboard app source in-lock observation could not be installed", error)
        }
        hook(getClip).intercept { chain ->
            if (chain.getArg(0) != imePackage || chain.getArg(3) != 0) return@intercept chain.proceed()
            val caller = Binder.getCallingUid()
            val user = chain.getArg(2) as Int
            val read = ClipboardRead(caller, user)
            val previous = activeRead.get()
            activeRead.set(read)
            val result = try {
                chain.proceed()
            } finally {
                if (previous == null) activeRead.remove() else activeRead.set(previous)
            }
            if (result !is ClipData) return@intercept result
            val identity = Binder.clearCallingIdentity()
            try {
                val clipboardService = owner.get(chain.thisObject)
                if (getUserId.invoke(null, caller) != user || isDefaultIme.invoke(clipboardService, user, imePackage) != true) {
                    return@intercept result
                }
                val observed = read.observation?.takeIf { it.time == result.description.timestamp }
                    ?: synchronized(requireNotNull(lock.get(clipboardService))) {
                        val store = getStore.invoke(clipboardService, user, 0)
                        if (store != null && primary.get(store) === result) {
                            (primarySource.get(store) as? String)?.let { ClipboardObservation(it, result.description.timestamp) }
                        } else null
                    }
                if (observed == null) {
                    if (reportedMissing.compareAndSet(false, true)) log(Log.INFO, TAG, "Native clipboard read had no associated app source")
                    return@intercept result
                }
                if (reportedRead.compareAndSet(false, true)) log(Log.INFO, TAG, "Observed app source on an allowed native clipboard read")
                // Keep provider startup and label lookup off the system clipboard Binder thread.
                transfers.execute {
                    try {
                        val context = getContext.invoke(clipboardService) as Context
                        val appContext = contextForUser.invoke(context, UserHandle.getUserHandleForUid(caller), 0) as Context
                        val manager = appContext.packageManager
                        val app = try {
                            manager.getApplicationInfo(observed.sourcePackage, 0)
                        } catch (_: PackageManager.NameNotFoundException) {
                            null
                        }
                        val provider = appContext.contentResolver
                        val staged = provider.call(providerUri, STAGE_SOURCE, observed.time.toString(), Bundle().apply {
                            putInt(READER_UID, caller)
                            putString(SOURCE_PACKAGE, observed.sourcePackage)
                            putString(SOURCE_LABEL, app?.loadLabel(manager)?.toString())
                        })
                        if (staged != null && app != null) {
                            val key = user to observed.sourcePackage
                            // Publish presentation separately so loading an icon cannot delay source capture.
                            val icon = icons.get(key) ?: app.loadIcon(manager).toSourceIcon()?.also { icons.put(key, it) }
                            if (icon != null) provider.call(providerUri, PUBLISH_ICON, observed.sourcePackage, Bundle().apply {
                                putByteArray(SOURCE_ICON, icon)
                            })
                        }
                    } catch (error: ReflectiveOperationException) {
                        if (reportedError.compareAndSet(false, true)) log(Log.WARN, TAG, "Clipboard app source context failed", error)
                    } catch (error: RuntimeException) {
                        if (reportedError.compareAndSet(false, true)) log(Log.WARN, TAG, "Clipboard app source transfer failed", error)
                    }
                }
            } catch (error: ReflectiveOperationException) {
                if (reportedError.compareAndSet(false, true)) log(Log.WARN, TAG, "Clipboard app source lookup failed", error)
            } catch (error: RuntimeException) {
                if (reportedError.compareAndSet(false, true)) log(Log.WARN, TAG, "Clipboard app source transfer failed", error)
            } finally {
                Binder.restoreCallingIdentity(identity)
            }
            result
        }
        log(Log.INFO, TAG, "Installed system clipboard app source observer")
        HookReporter.ready(HookFeature.ClipboardSource)
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, TAG, "System clipboard app source interfaces were not found", error)
    } catch (error: HookFailedError) {
        log(Log.WARN, TAG, "System clipboard app source observer could not be installed", error)
    }
}

internal fun XposedInterface.installClipboardAppSourceProvider(loader: ClassLoader, imePackage: String) {
    try {
        val provider = Class.forName("com.miui.provider.InputProvider", false, loader)
        val call = provider.sourceMethod("call", String::class.java, String::class.java, Bundle::class.java)
        val staged = object : LinkedHashMap<Pair<Int, Long>, MiuiClipboardSource?>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Long>, MiuiClipboardSource?>) = size > 16
        }
        val lock = Object()
        val reportedStage = AtomicBoolean()
        hook(call).intercept { chain ->
            HookReporter.bind((chain.thisObject as ContentProvider).context)
            val operation = chain.getArg(0)
            if (operation == PUBLISH_ICON || operation == GET_ICON) {
                val input = chain.thisObject as ContentProvider
                val context = input.context ?: return@intercept null
                val pkg = (chain.getArg(1) as? String)?.takeIf(String::isNotBlank) ?: return@intercept null
                val icons = context.getSharedPreferences("wetypemiuix_clipboard_app_icons", Context.MODE_PRIVATE)
                if (operation == PUBLISH_ICON) {
                    if (Binder.getCallingUid() != Process.SYSTEM_UID) return@intercept null
                    val png = (chain.getArg(2) as? Bundle)?.getByteArray(SOURCE_ICON)
                        ?.takeIf { it.size in 1..MAX_ICON_BYTES } ?: return@intercept null
                    val encoded = Base64.encodeToString(png, Base64.NO_WRAP)
                    synchronized(lock) {
                        if (icons.getString(pkg, null) != encoded) {
                            val previous = icons.all
                            val editor = icons.edit().putString(pkg, encoded)
                            if (pkg !in previous && previous.size >= 200) previous.keys.firstOrNull()?.let(editor::remove)
                            editor.apply()
                        }
                    }
                    return@intercept Bundle.EMPTY
                }
                if (!input.isDefaultImeCaller(imePackage)) return@intercept null
                val icon = icons.getString(pkg, null) ?: return@intercept null
                return@intercept Bundle().apply { putByteArray(SOURCE_ICON, Base64.decode(icon, Base64.NO_WRAP)) }
            }
            if (operation != STAGE_SOURCE && operation != TAKE_SOURCE) return@intercept chain.proceed()
            val time = (chain.getArg(1) as? String)?.toLongOrNull()?.takeIf { it > 0 } ?: return@intercept null
            val uid = Binder.getCallingUid()
            if (operation == STAGE_SOURCE) {
                if (uid != Process.SYSTEM_UID) return@intercept null
                val extras = chain.getArg(2) as? Bundle ?: return@intercept null
                val reader = extras.getInt(READER_UID, -1)
                if (reader < 0) return@intercept null
                val source = extras.appSource() ?: return@intercept null
                val key = reader to time
                synchronized(lock) {
                    staged[key] = if (!staged.containsKey(key) || staged[key] == source) source else null
                    lock.notifyAll()
                }
                if (reportedStage.compareAndSet(false, true)) log(Log.INFO, TAG, "Received clipboard app source in MIUI history provider")
                return@intercept Bundle.EMPTY
            }
            val input = chain.thisObject as ContentProvider
            if (!input.isDefaultImeCaller(imePackage)) return@intercept null
            val key = uid to time
            val source = synchronized(lock) {
                val deadline = SystemClock.uptimeMillis() + 250
                val wait = (chain.getArg(2) as? Bundle)?.getBoolean(NO_WAIT) != true
                while (wait && !staged.containsKey(key)) {
                    val remaining = deadline - SystemClock.uptimeMillis()
                    if (remaining <= 0) break
                    try {
                        lock.wait(remaining)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
                staged[key]
            } ?: return@intercept null
            Bundle().apply {
                putString(SOURCE_PACKAGE, source.packageName)
                putString(SOURCE_LABEL, source.appName)
            }
        }
        log(Log.INFO, TAG, "Installed MIUI clipboard app source transfer")
    } catch (error: ReflectiveOperationException) {
        log(Log.WARN, TAG, "MIUI clipboard app source provider was not found", error)
    } catch (error: HookFailedError) {
        log(Log.WARN, TAG, "MIUI clipboard app source transfer could not be installed", error)
    }
}

internal fun XposedInterface.installClipboardAppSourceCapture(manager: Class<*>) {
    if (!installedManagers.add(manager)) return
    try {
        val modelType = Class.forName("com.miui.inputmethod.ClipboardContentModel", false, manager.classLoader)
        val method = manager.sourceMethod("addClipDataToPhrase", Context::class.java, Boolean::class.javaPrimitiveType!!, modelType)
        val getTime = modelType.sourceMethod("getTime")
        val acrossDevices = modelType.sourceMethod("isAcrossDevices")
        val isTemporary = modelType.sourceMethod("isTemp")
        val reportedError = AtomicBoolean()
        val reportedAttached = AtomicBoolean()
        val reportedMissing = AtomicBoolean()
        hook(method).intercept { chain ->
            val model = chain.getArg(2) ?: return@intercept chain.proceed()
            if (chain.getArg(1) == true && acrossDevices.invoke(model) != true && isTemporary.invoke(model) != true) {
                val context = chain.getArg(0) as Context
                val time = getTime.invoke(model) as Long
                try {
                    val source = lookupClipboardAppSource(context, time)
                    if (source != null) {
                        setClipboardAppSource(model, source)
                        if (reportedAttached.compareAndSet(false, true)) log(Log.INFO, TAG, "Attached clipboard app source to a new local history item")
                    } else if (reportedMissing.compareAndSet(false, true)) {
                        log(Log.INFO, TAG, "New local clipboard history item had no matching app source")
                    }
                } catch (error: RuntimeException) {
                    if (reportedError.compareAndSet(false, true)) log(Log.WARN, TAG, "MIUI clipboard app source could not be read", error)
                }
            }
            chain.proceed()
        }
        log(Log.INFO, TAG, "Installed MIUI clipboard app source capture")
    } catch (error: ReflectiveOperationException) {
        installedManagers.remove(manager)
        log(Log.WARN, TAG, "MIUI clipboard app source capture interface was not found", error)
    } catch (error: HookFailedError) {
        installedManagers.remove(manager)
        log(Log.WARN, TAG, "MIUI clipboard app source capture could not be installed", error)
    }
}

internal fun XposedInterface.installClipboardAppSourceModel(model: Class<*>) {
    if (!installedModels.add(model)) return
    try {
        val parse = model.sourceMethod("fromJSONObject", JSONObject::class.java)
        val serialize = model.sourceMethod("toJSONObject")
        hook(parse).intercept { chain ->
            val value = chain.proceed() ?: return@intercept null
            MiuiClipboardSource.fromJson(chain.getArg(0) as JSONObject)?.let { setClipboardAppSource(value, it) }
            value
        }
        hook(serialize).intercept { chain ->
            val json = chain.proceed() as? JSONObject ?: return@intercept null
            clipboardAppSource(chain.thisObject!!)?.let { json.put(MiuiClipboardSource.JSON_KEY, it.toJson()) }
            json
        }
    } catch (error: ReflectiveOperationException) {
        installedModels.remove(model)
        log(Log.WARN, TAG, "MIUI clipboard app source metadata interfaces were not found", error)
    } catch (error: HookFailedError) {
        installedModels.remove(model)
        log(Log.WARN, TAG, "MIUI clipboard app source metadata could not be installed", error)
    }
}

private class ModelReference(value: Any, queue: ReferenceQueue<Any>? = null) : WeakReference<Any>(value, queue) {
    private val identity = System.identityHashCode(value)
    override fun hashCode() = identity
    override fun equals(other: Any?) = this === other || other is ModelReference && get()?.let { it === other.get() } == true
}

private val modelQueue = ReferenceQueue<Any>()
private val modelSources = HashMap<ModelReference, MiuiClipboardSource>()

private fun setClipboardAppSource(model: Any, source: MiuiClipboardSource) = synchronized(modelSources) {
    while (true) modelSources.remove(modelQueue.poll() ?: break)
    modelSources[ModelReference(model, modelQueue)] = source
}

internal fun clipboardAppSource(model: Any): MiuiClipboardSource? = synchronized(modelSources) {
    modelSources[ModelReference(model)]
}

private fun Bundle.appSource(): MiuiClipboardSource? = getString(SOURCE_PACKAGE)?.takeIf(String::isNotBlank)?.let {
    MiuiClipboardSource(it, getString(SOURCE_LABEL)?.trim()?.takeIf(String::isNotEmpty))
}

internal fun clipboardAppIcon(context: Context, pkg: String): ByteArray? =
    context.contentResolver.call(providerUri, GET_ICON, pkg, null)?.getByteArray(SOURCE_ICON)

internal fun lookupClipboardAppSource(context: Context, time: Long, wait: Boolean = true): MiuiClipboardSource? {
    val options = if (wait) null else Bundle().apply { putBoolean(NO_WAIT, true) }
    return context.contentResolver.call(providerUri, TAKE_SOURCE, time.toString(), options)?.appSource()
}

private fun ContentProvider.isDefaultImeCaller(imePackage: String): Boolean =
    callingPackage == imePackage && context?.contentResolver?.let {
        Settings.Secure.getString(it, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
    } == imePackage

internal fun Drawable.toSourceIcon(): ByteArray? {
    val bitmap = toSourceBitmap()
    try {
        val output = ByteArrayOutputStream()
        return if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) && output.size() <= MAX_ICON_BYTES) output.toByteArray() else null
    } finally {
        bitmap.recycle()
    }
}

internal fun Drawable.toSourceBitmap(): Bitmap {
    val bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
    val oldBounds = copyBounds()
    try {
        setBounds(0, 0, ICON_SIZE, ICON_SIZE)
        draw(Canvas(bitmap))
        return bitmap
    } catch (error: RuntimeException) {
        bitmap.recycle()
        throw error
    } finally {
        bounds = oldBounds
    }
}

private fun Class<*>.sourceField(name: String) = getDeclaredField(name).apply { isAccessible = true }
private fun Class<*>.sourceMethod(name: String, vararg types: Class<*>) = getDeclaredMethod(name, *types).apply { isAccessible = true }
