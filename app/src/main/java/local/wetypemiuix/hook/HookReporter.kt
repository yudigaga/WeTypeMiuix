package local.wetypemiuix.hook

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import local.wetypemiuix.BuildConfig

internal const val HOST_VERSION = 60201L
internal const val HOOK_QUERY = "${BuildConfig.APPLICATION_ID}.QUERY_HOOKS.${BuildConfig.VERSION_CODE}"
private const val QUERY_PERMISSION = "${BuildConfig.APPLICATION_ID}.permission.QUERY_HOOKS"

internal enum class HookFeature(val title: String) {
    SystemIme("输入法底栏"), ClipboardSource("来源识别"),
    Provider("剪贴板读取"), Retention("本机保留"), Sync("同步合并"),
    Clipboard("微信剪贴板"), LocalHistory("本机历史"), Monet("Monet"), Gestures("手势"), Feedback("触感音效");

    val bit get() = 1 shl (ordinal + 1)
}

// A live, version-specific result avoids showing a previous process's successful installation.
internal object HookReporter {
    private val registered = AtomicBoolean()
    private val features = AtomicInteger(1)

    fun ready(feature: HookFeature) {
        features.getAndUpdate { it or feature.bit }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun bind(context: Context?) {
        if (context == null || !registered.compareAndSet(false, true)) return
        val app = context.applicationContext ?: context
        Handler(Looper.getMainLooper()).post {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == HOOK_QUERY && isOrderedBroadcast) resultCode = features.get()
                }
            }
            try {
                val filter = IntentFilter(HOOK_QUERY)
                if (Build.VERSION.SDK_INT >= 33) {
                    app.registerReceiver(receiver, filter, QUERY_PERMISSION, null, Context.RECEIVER_EXPORTED)
                } else {
                    app.registerReceiver(receiver, filter, QUERY_PERMISSION, null)
                }
            } catch (error: RuntimeException) {
                Log.w("WeTypeMiuix", "Could not register the hook status receiver", error)
            }
        }
    }
}
