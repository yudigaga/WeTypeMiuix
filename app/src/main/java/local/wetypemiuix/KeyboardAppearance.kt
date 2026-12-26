package local.wetypemiuix

private val darkKeys = listOf(
    Settings.KEY_OPACITY, Settings.KEY_KEY_THEME, Settings.KEY_KEY_CORNER, Settings.KEY_MAIN_TEXT_SCALE,
    Settings.KEY_SUB_TEXT_SCALE, Settings.KEY_SECONDARY_LABEL_X, Settings.KEY_SECONDARY_LABEL_Y,
    Settings.KEY_CANDIDATE_THEME, Settings.KEY_CANDIDATE_CORNER, Settings.KEY_CANDIDATE_TEXT_SCALE,
    Settings.KEY_PINYIN_START_OFFSET, Settings.KEY_CUSTOM_THEME_COLOR, Settings.KEY_KEY_GAP,
    Settings.KEY_HEIGHT_SCALE, Settings.KEY_SHADOW_SCALE, Settings.KEY_PRESS_SCALE,
).associateWith { "dark_$it" }

internal fun Map<String, IntPreference>.withDarkAppearance(): Map<String, IntPreference> =
    this + darkKeys.entries.associate { (key, dark) -> dark to getValue(key) }

internal fun appearanceKey(key: String, dark: Boolean): String = if (dark) darkKeys.getValue(key) else key

internal fun KeyboardSettings.separateDarkAppearance(separate: Boolean): KeyboardSettings {
    var updated = withFlag(Settings.KEY_SEPARATE_DARK, separate)
    if (separate && !flag(Settings.KEY_DARK_CONFIGURED)) {
        for ((key, dark) in darkKeys) updated = updated.withInt(dark, int(key))
        updated = updated.withFlag(Settings.KEY_DARK_CONFIGURED, true)
    }
    return updated
}

internal enum class AppearancePreset(val color: Int, val radius: Int, val gap: Int, val shadow: Int, val press: Int) {
    Original(0, -1, 0, 100, 0),
    Mint(1, 22, 2, 0, 5),
    Blue(2, 12, 1, 135, 3),
    Monet(Settings.THEME_MONET, 32, 3, 70, 7),
}

internal fun KeyboardSettings.withAppearancePreset(preset: AppearancePreset, dark: Boolean): KeyboardSettings {
    fun key(name: String) = appearanceKey(name, dark)
    return withInt(key(Settings.KEY_KEY_THEME), preset.color)
        .withInt(key(Settings.KEY_CANDIDATE_THEME), if (preset.color == Settings.THEME_MONET) 0 else preset.color)
        .withInt(key(Settings.KEY_KEY_CORNER), preset.radius)
        .withInt(key(Settings.KEY_CANDIDATE_CORNER), preset.radius)
        .withInt(key(Settings.KEY_KEY_GAP), preset.gap)
        .withInt(key(Settings.KEY_SHADOW_SCALE), preset.shadow)
        .withInt(key(Settings.KEY_PRESS_SCALE), preset.press)
}
