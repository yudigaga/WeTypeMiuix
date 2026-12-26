package local.wetypemiuix

internal fun applyHint(before: KeyboardSettings, after: KeyboardSettings): String? {
    if (before == after) return null
    val changes = buildSet {
        for (key in Settings.integers.keys) if (before.int(key) != after.int(key)) add(key)
        for (key in Settings.flags) if (before.flag(key) != after.flag(key)) add(key)
        if (before.swipeBindings != after.swipeBindings || before.swipeLabels != after.swipeLabels ||
            before.swipeTexts != after.swipeTexts) add(Settings.KEY_SWIPE_BINDINGS)
        if (before.waveform != after.waveform) add(Settings.KEY_VIBRATION_WAVEFORM)
    }
    val effects = changes.mapTo(linkedSetOf()) { key ->
        when {
            key == Settings.KEY_SYSTEM_CAPACITY || key == Settings.KEY_WETYPE_CAPACITY -> "容量在下次写入或清理时生效"
            "clipboard" in key -> "重新打开剪贴板"
            key.startsWith("bottom_bar") || key.removePrefix("dark_") == Settings.KEY_OPACITY -> "重新打开键盘"
            "swipe" in key -> "手势从下一次操作生效"
            "vibration" in key || "sound" in key -> "按键反馈即时更新"
            key == Settings.KEY_LOG_LEVEL -> "日志等级即时更新"
            else -> "外观需重启微信输入法"
        }
    }
    return "已保存，" + effects.joinToString("，")
}
