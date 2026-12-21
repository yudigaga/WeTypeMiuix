package local.wetypemiuix.hook

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast

internal fun openModuleSettings(context: Context) {
    val intent = Intent().setClassName("io.github.yudigaga.wetypemiuix", "local.wetypemiuix.SettingsActivity")
    context.openSettingsShortcut(intent, "模块设置")
}

internal fun openWeTypeSettings(context: Context) {
    val intent = Intent()
        .setClassName("com.tencent.wetype", "com.tencent.wetype.plugin.hld.reactnative.activity.ImeMainSettingActivity")
        .putExtra("ime_auto_scroll_to_setting", true)
        .putExtra("hld_settings_ui_jump_scene", "scene_settings_ui")
    context.openSettingsShortcut(intent, "微信输入法设置")
}

private fun Context.openSettingsShortcut(intent: Intent, label: String) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    } catch (_: ActivityNotFoundException) {
    } catch (_: SecurityException) {
    }
    Toast.makeText(this, "打开${label}失败", Toast.LENGTH_SHORT).show()
}
