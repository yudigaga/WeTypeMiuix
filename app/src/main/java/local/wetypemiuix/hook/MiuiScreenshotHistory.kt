package local.wetypemiuix.hook

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.widget.PopupWindow
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

private val screenshotHistoryPopups = ConcurrentHashMap.newKeySet<Class<*>>()
private val screenshotPackages = setOf("com.miui.screenshot", "com.android.systemui")
private val screenshotRetryDelays = longArrayOf(150, 350, 750, 1_500, 3_000)

internal fun XposedInterface.installMiuiScreenshotHistory(popup: Class<*>, preferences: SharedPreferences, imePackage: String) {
    if (!screenshotHistoryPopups.add(popup)) return
    val hooks = mutableListOf<XposedInterface.HookHandle>()
    try {
        val binding = ScreenshotHistoryBinding(popup)
        hooks += hook(binding.processImage).intercept { chain ->
            val result = chain.proceed()
            val clip = chain.getArg(0) as ClipData
            if (isMiuiScreenshotDescription(clip.description)) {
                if (result == true) {
                    binding.retries.complete(clip)
                } else if (!binding.retries.isPending(clip)) {
                    val nativeManager = chain.thisObject!!
                    try {
                        binding.retryPendingImage(nativeManager, clip) {
                            moduleLog(preferences, Log.INFO, "MIUI screenshot was processed after media publication")
                        }
                    } catch (_: ReflectiveOperationException) {
                        moduleLog(preferences, Log.WARN, "Could not schedule the MIUI screenshot retry")
                    } catch (_: RuntimeException) {
                        moduleLog(preferences, Log.WARN, "Could not schedule the MIUI screenshot retry")
                    }
                }
            }
            result
        }
        hooks += hook(binding.initData).intercept { chain ->
            val panel = chain.thisObject as PopupWindow
            val service = binding.service.get(panel) as InputMethodService
            if (panel.isShowing && service.packageName == imePackage) {
                // The original initData queues the history read on this same worker.
                (binding.worker.get(panel) as Handler).post {
                    if (panel.isShowing) {
                        try {
                            binding.importCurrentScreenshot(service)
                        } catch (_: ReflectiveOperationException) {
                            moduleLog(preferences, Log.WARN, "Could not import the current MIUI screenshot")
                        } catch (_: RuntimeException) {
                            moduleLog(preferences, Log.WARN, "Could not import the current MIUI screenshot")
                        }
                    }
                }
            }
            chain.proceed()
        }
        moduleLog(preferences, Log.INFO, "Installed MIUI screenshot history catch-up and delayed retry")
    } catch (error: ReflectiveOperationException) {
        hooks.asReversed().forEach { it.unhook() }
        screenshotHistoryPopups.remove(popup)
        moduleLog(preferences, Log.WARN, "MIUI screenshot history interfaces were not found", error)
    } catch (error: HookFailedError) {
        hooks.asReversed().forEach { it.unhook() }
        screenshotHistoryPopups.remove(popup)
        moduleLog(preferences, Log.WARN, "Could not install MIUI screenshot history catch-up", error)
    } catch (error: LinkageError) {
        hooks.asReversed().forEach { it.unhook() }
        screenshotHistoryPopups.remove(popup)
        moduleLog(preferences, Log.WARN, "Could not link MIUI screenshot history catch-up", error)
    }
}

private class ScreenshotHistoryBinding(popup: Class<*>) {
    val service = popup.screenshotField("mInputMethodService")
    val worker = popup.screenshotField("mSubHandler")
    val initData = popup.getDeclaredMethod("initData").apply { isAccessible = true }
    private val bottom = Class.forName("com.miui.inputmethod.InputMethodBottomManager", false, popup.classLoader)
    private val manager = bottom.screenshotField("sMiuiClipboardManager")
    private val managerService = manager.type.screenshotField("mInputMethodService")
    private val nativeTimestamp = manager.type.screenshotField("sLatestClipboardTimeStamp")
    private val nativeClipType = manager.type.screenshotField("mClipContentType")
    val processImage = manager.type.getDeclaredMethod("processSingleItemOfClipData", ClipData::class.java, String::class.java)
        .apply { isAccessible = true }
    val retries = ScreenshotRetryQueue { delay, task ->
        val looper = Looper.myLooper()
        looper != null && Handler(looper).postDelayed({ task() }, delay)
    }

    fun importCurrentScreenshot(service: InputMethodService) {
        if (!service.isDefaultIme()) return
        val nativeManager = manager.get(null) ?: return
        val clipboard = service.getSystemService(ClipboardManager::class.java) ?: return
        val description = clipboard.primaryClipDescription ?: return
        val timestamp = description.timestamp
        if (!isMiuiScreenshotDescription(description) || timestamp == nativeTimestamp.getLong(null)) return
        val clip = clipboard.primaryClip ?: return
        if (clip.description.timestamp != timestamp || retries.isPending(clip)) return
        val source = lookupClipboardAppSource(service.applicationContext, timestamp)
        if (source == null) {
            retryPendingImage(nativeManager, clip) {
                if (nativeTimestamp.getLong(null) < timestamp) nativeTimestamp.setLong(null, timestamp)
            }
            return
        }
        if (!isMiuiScreenshotClip(clip, timestamp, source.packageName)) return
        if (processScreenshot(nativeManager, clip) && nativeTimestamp.getLong(null) < timestamp) {
            nativeTimestamp.setLong(null, timestamp)
        }
    }

    fun retryPendingImage(nativeManager: Any, clip: ClipData, onProcessed: () -> Unit) {
        if (clip.itemCount != 1 || !isMiuiScreenshotDescription(clip.description)) return
        val uri = clip.getItemAt(0).uri?.takeIf { it.authority?.substringAfter('@') == MediaStore.AUTHORITY } ?: return
        val ime = (managerService.get(nativeManager) as? InputMethodService)?.takeIf { it.isDefaultIme() } ?: return
        val timestamp = clip.description.timestamp
        val managerRef = WeakReference(nativeManager)
        val imeRef = WeakReference(ime)
        var verifiedSource: String? = null
        retries.schedule(clip) {
            val activeManager = managerRef.get()
            val activeIme = imeRef.get()
            try {
                if (activeManager == null || activeIme == null || manager.get(null) !== activeManager ||
                    managerService.get(activeManager) !== activeIme || !activeIme.isDefaultIme()
                ) {
                    true
                } else {
                    // The system sends source metadata asynchronously, sometimes after the first clipboard read.
                    val source = verifiedSource ?: lookupClipboardAppSource(activeIme.applicationContext, timestamp, wait = false)
                        ?.packageName ?: return@schedule false
                    if (!isMiuiScreenshotClip(clip, timestamp, source) || clip.getItemAt(0).uri != uri) return@schedule true
                    verifiedSource = source
                    // MediaStore may publish the original item after the clipboard change has already arrived.
                    (activeIme.canOpenImage(uri) && processScreenshot(activeManager, clip)).also { processed ->
                        if (processed) onProcessed()
                    }
                }
            } catch (_: ReflectiveOperationException) {
                true
            } catch (_: RuntimeException) {
                true
            }
        }
    }

    private fun processScreenshot(nativeManager: Any, clip: ClipData): Boolean {
        // The stock path starts type detection at zero before registering and storing the image.
        val previousType = nativeClipType.getInt(nativeManager)
        nativeClipType.setInt(nativeManager, 0)
        return try {
            processImage.invoke(nativeManager, clip, clip.description.label.toString()) == true
        } finally {
            nativeClipType.setInt(nativeManager, previousType)
        }
    }
}

internal fun isMiuiScreenshotDescription(description: ClipDescription): Boolean =
    description.timestamp > 0 &&
        description.label?.toString().equals("Screenshot", ignoreCase = true) &&
        description.hasMimeType("image/*") &&
        description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) != true

internal fun isMiuiScreenshotClip(clip: ClipData, expectedTimestamp: Long, sourcePackage: String?): Boolean {
    if (sourcePackage !in screenshotPackages || clip.itemCount != 1 ||
        clip.description.timestamp != expectedTimestamp || !isMiuiScreenshotDescription(clip.description)
    ) return false

    val item = clip.getItemAt(0)
    val uri = item.uri ?: return false
    return item.text == null && item.htmlText == null && item.intent == null &&
        uri.scheme == "content" && !uri.authority.isNullOrBlank()
}

internal class ScreenshotRetryQueue(private val post: (Long, () -> Unit) -> Boolean) {
    private data class Key(val timestamp: Long, val uri: Uri)

    private val pending = ConcurrentHashMap<Key, Any>()

    fun schedule(clip: ClipData, retry: () -> Boolean) {
        val key = clip.retryKey() ?: return
        val token = Any()
        if (pending.putIfAbsent(key, token) != null) return

        fun enqueue(index: Int) {
            val accepted = post(screenshotRetryDelays[index]) {
                if (pending[key] === token) {
                    if (retry() || index == screenshotRetryDelays.lastIndex) {
                        pending.remove(key, token)
                    } else {
                        enqueue(index + 1)
                    }
                }
            }
            if (!accepted) pending.remove(key, token)
        }
        enqueue(0)
    }

    fun complete(clip: ClipData) {
        clip.retryKey()?.let(pending::remove)
    }

    fun isPending(clip: ClipData): Boolean = clip.retryKey()?.let(pending::containsKey) == true

    private fun ClipData.retryKey(): Key? =
        if (itemCount == 1) getItemAt(0).uri?.let { Key(description.timestamp, it) } else null
}

private fun InputMethodService.isDefaultIme(): Boolean =
    Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/') == packageName

private fun InputMethodService.canOpenImage(uri: Uri): Boolean = try {
    contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
} catch (_: IOException) {
    false
} catch (_: SecurityException) {
    false
} catch (_: IllegalStateException) {
    false
}

private fun Class<*>.screenshotField(name: String) = getDeclaredField(name).apply { isAccessible = true }
