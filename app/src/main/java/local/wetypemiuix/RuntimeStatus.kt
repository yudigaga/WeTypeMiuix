package local.wetypemiuix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.wetypemiuix.hook.HOOK_QUERY
import local.wetypemiuix.hook.HookFeature
import local.wetypemiuix.hook.WeTypeVersion
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.coroutines.resume

private enum class Target(
    val title: String,
    val pkg: String,
    val process: String,
    vararg val features: HookFeature,
) {
    System("系统框架", "android", "system_server", HookFeature.SystemIme, HookFeature.ClipboardSource),
    Phrase("小米短语", "com.miui.phrase", "com.miui.phrase", HookFeature.Provider, HookFeature.Retention, HookFeature.Sync),
    WeType("微信输入法", "com.tencent.wetype", "com.tencent.wetype:hld",
        HookFeature.Clipboard, HookFeature.LocalHistory, HookFeature.Monet, HookFeature.Gestures, HookFeature.Feedback),
}

private data class RuntimeStatus(val host: String, val reports: List<Pair<String, String>>)

internal fun hookSummary(flags: Int, features: List<HookFeature>): String {
    if (flags and 1 == 0) return "尚未收到初始化结果"
    val installed = features.filter { flags and it.bit != 0 }
    return buildList {
        if (installed.isNotEmpty()) add("已安装 · " + installed.joinToString("、") { it.title })
        val missing = features - installed.toSet()
        if (missing.isNotEmpty()) add("未安装 · " + missing.joinToString("、") { it.title })
    }.joinToString("\n")
}

private suspend fun Context.queryHooks(pkg: String): Int = withTimeoutOrNull(1500L) {
    suspendCancellableCoroutine { continuation ->
        val intent = Intent(HOOK_QUERY).setPackage(pkg).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
        val response = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (continuation.isActive) continuation.resume(resultCode)
            }
        }
        try {
            sendOrderedBroadcast(intent, null, response, null, 0, null, null)
        } catch (failure: SecurityException) {
            Log.w("WeTypeMiuix", "Hook status query was denied for $pkg", failure)
            continuation.resume(0)
        }
    }
} ?: 0

@Suppress("DEPRECATION")
private suspend fun Context.readRuntimeStatus(service: XposedService?): RuntimeStatus = withContext(Dispatchers.IO) {
    val host = try {
        val info = packageManager.getPackageInfo(Target.WeType.pkg, 0)
        val version = WeTypeVersion.resolve(info.versionName, info.longVersionCode)
        val match = if (version != null) "版本匹配" else "当前版本未适配"
        "微信输入法 ${info.versionName}（${info.longVersionCode}）· $match"
    } catch (_: PackageManager.NameNotFoundException) {
        "未检测到微信输入法"
    }
    if (service == null) return@withContext RuntimeStatus(host, emptyList())
    val running = try {
        service.runningTargets
    } catch (failure: RuntimeException) {
        Log.w("WeTypeMiuix", "Could not query LSPosed running targets", failure)
        null
    }
    val reports = coroutineScope {
        Target.entries.map { target ->
            async {
                val flags = queryHooks(target.pkg)
                val process = running?.firstOrNull {
                    it.processName == target.process || target == Target.System && it.processName == "system" ||
                        target == Target.Phrase && it.processName.startsWith(target.pkg + ":")
                }
                val detail = when {
                    process?.state == HookedTarget.State.STALE -> "仍在使用旧版模块，需重启相应进程"
                    process?.state == HookedTarget.State.FAILED -> "模块加载失败"
                    process?.state == HookedTarget.State.RELOADING -> "正在重新加载"
                    flags != 0 -> hookSummary(flags, target.features.toList())
                    process != null -> "模块已加载，功能尚未上报"
                    else -> "未检测到运行状态"
                }
                target.title to detail
            }
        }.awaitAll()
    }
    RuntimeStatus(host, reports)
}

@Composable
internal fun RuntimeStatusCard(module: ModuleApplication, connected: Boolean) {
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val status by produceState<RuntimeStatus?>(null, connected, refresh) {
        value = null
        value = module.readRuntimeStatus(if (connected) module.statusService() else null)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("运行状态", style = MiuixTheme.textStyles.title4)
                TextButton(text = "刷新", enabled = status != null, onClick = { refresh++ })
            }
            Text(status?.host ?: "正在检测…", style = MiuixTheme.textStyles.body2)
            status?.reports?.forEach { (title, detail) ->
                Text(title, style = MiuixTheme.textStyles.body1)
                Text(detail, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
            }
            if (connected) Text("已安装表示相应 Hook 初始化成功。首次使用键盘及系统剪贴板后可刷新查看。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
        }
    }
}
