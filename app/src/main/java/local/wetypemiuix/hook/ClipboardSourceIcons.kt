package local.wetypemiuix.hook

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.Executors

internal class ClipboardSourceIcons {
    private val icons = LruCache<String, Bitmap>(64)
    private val loading = mutableMapOf<String, MutableList<(Bitmap?) -> Unit>>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val worker by lazy { Executors.newSingleThreadExecutor() }

    fun get(context: Context, pkg: String, apply: (Bitmap?) -> Unit) {
        icons.get(pkg)?.let { icon ->
            apply(icon)
            return
        }
        loading[pkg]?.let { callbacks ->
            callbacks.add(apply)
            return
        }
        loading[pkg] = mutableListOf(apply)
        load(context.applicationContext, pkg, retry = true)
    }

    private fun load(context: Context, pkg: String, retry: Boolean) {
        worker.execute {
            val icon = try {
                loadBitmap(context, pkg)
            } catch (_: RuntimeException) {
                null
            }
            main.post {
                if (icon == null && retry) {
                    // A new record can reach the panel before its icon has been published.
                    main.postDelayed({ load(context, pkg, retry = false) }, 350)
                } else {
                    if (icon != null) icons.put(pkg, icon)
                    loading.remove(pkg)?.forEach { it(icon) }
                }
            }
        }
    }

    private fun loadBitmap(context: Context, pkg: String): Bitmap? {
        try {
            return context.packageManager.getApplicationIcon(pkg).toSourceBitmap()
        } catch (_: PackageManager.NameNotFoundException) {
            // The source package may be outside the input method's package visibility.
        } catch (_: RuntimeException) {
            // The icon captured during the native clipboard read can still be used.
        }
        return clipboardAppIcon(context, pkg)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }
}
