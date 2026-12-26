package local.wetypemiuix

import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.ColorPicker
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AppearancePanel(settings: KeyboardSettings, update: (KeyboardSettings) -> Unit, enabled: Boolean) {
    val split = settings.flag(Settings.KEY_SEPARATE_DARK)
    val night = isSystemInDarkTheme()
    var editDark by rememberSaveable { mutableStateOf(night) }
    val dark = split && editDark
    fun slot(key: String) = appearanceKey(key, dark)
    val keyTheme = settings.int(slot(Settings.KEY_KEY_THEME))
    val monet = keyTheme == Settings.THEME_MONET
    val themes = stringArrayResource(R.array.themes)
    Card(modifier = Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = stringResource(R.string.separate_dark), summary = stringResource(R.string.separate_dark_hint),
            checked = split, enabled = enabled, onCheckedChange = { update(settings.separateDarkAppearance(it)) },
        )
        if (split) {
            OverlayDropdownPreference(
                title = stringResource(R.string.edit_appearance), items = stringArrayResource(R.array.appearance_modes).asList(),
                selectedIndex = if (editDark) 1 else 0, onSelectedIndexChange = { editDark = it == 1 },
            )
        }
    }
    KeyboardAppearancePreview(settings, night = if (split) editDark else night, enabled = enabled)
    Card(modifier = Modifier.fillMaxWidth()) {
        val names = stringArrayResource(R.array.appearance_presets)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.appearance_presets), style = MiuixTheme.textStyles.body1)
            for (row in AppearancePreset.entries.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in row) {
                        TextButton(
                            text = names[preset.ordinal], modifier = Modifier.weight(1f), enabled = enabled,
                            onClick = { update(settings.withAppearancePreset(preset, dark)) },
                        )
                    }
                }
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        IntSlider(settings, update, enabled, slot(Settings.KEY_HEIGHT_SCALE), R.string.keyboard_height_scale, R.string.percent, R.string.keyboard_height_hint)
        IntSlider(settings, update, enabled, slot(Settings.KEY_KEY_GAP), R.string.key_gap, R.string.dp, R.string.key_gap_hint)
        IntSlider(settings, update, enabled, slot(Settings.KEY_SHADOW_SCALE), R.string.key_shadow_scale, R.string.percent)
        IntSlider(settings, update, enabled, slot(Settings.KEY_PRESS_SCALE), R.string.key_press_scale, R.string.percent, R.string.key_press_hint)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        IntSlider(settings, update, enabled, slot(Settings.KEY_OPACITY), R.string.opacity_title, R.string.percent, R.string.opacity_description)
        SettingDivider()
        Choice(settings, update, enabled, slot(Settings.KEY_KEY_THEME), R.string.key_theme, themes + stringResource(R.string.theme_monet))
        IntSlider(settings, update, enabled, slot(Settings.KEY_KEY_CORNER), R.string.key_corner, R.string.integer)
        IntSlider(settings, update, enabled, slot(Settings.KEY_MAIN_TEXT_SCALE), R.string.main_text_scale, R.string.percent)
        IntSlider(settings, update, enabled, slot(Settings.KEY_SUB_TEXT_SCALE), R.string.sub_text_scale, R.string.percent)
        IntSlider(settings, update, enabled, slot(Settings.KEY_SECONDARY_LABEL_X), R.string.secondary_label_x, R.string.dp)
        IntSlider(settings, update, enabled, slot(Settings.KEY_SECONDARY_LABEL_Y), R.string.secondary_label_y, R.string.dp)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        if (monet) {
            Text(
                stringResource(R.string.candidate_follows_monet), style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(16.dp),
            )
        } else {
            Choice(settings, update, enabled, slot(Settings.KEY_CANDIDATE_THEME), R.string.candidate_theme, themes)
        }
        IntSlider(settings, update, enabled, slot(Settings.KEY_CANDIDATE_CORNER), R.string.candidate_corner, R.string.integer)
        IntSlider(settings, update, enabled, slot(Settings.KEY_CANDIDATE_TEXT_SCALE), R.string.candidate_text_scale, R.string.percent)
        IntSlider(settings, update, enabled, slot(Settings.KEY_PINYIN_START_OFFSET), R.string.pinyin_offset, R.string.dp)
    }
    if (keyTheme == 4 || (!monet && settings.int(slot(Settings.KEY_CANDIDATE_THEME)) == 4)) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(R.string.custom_theme_color), style = MiuixTheme.textStyles.body1)
                ColorPicker(
                    color = Color(settings.int(slot(Settings.KEY_CUSTOM_THEME_COLOR))),
                    onColorChanged = { if (enabled) update(settings.withInt(slot(Settings.KEY_CUSTOM_THEME_COLOR), it.toArgb())) },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Flag(settings, update, enabled, Settings.KEY_HIDE_KEY_PREVIEW, R.string.hide_key_preview)
        SettingDivider()
        Flag(settings, update, enabled, Settings.KEY_HIDE_TOOLBAR_LOGO, R.string.hide_toolbar_logo)
        SettingDivider()
        Flag(settings, update, enabled, Settings.KEY_HIDE_PHRASE_HINT, R.string.hide_phrase_hint)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        IntSlider(settings, update, enabled, Settings.KEY_BLUR_RADIUS_LIGHT, R.string.blur_radius_light, R.string.pixels, R.string.blur_hint)
        IntSlider(settings, update, enabled, Settings.KEY_BLUR_RADIUS_DARK, R.string.blur_radius_dark, R.string.pixels)
    }
    PanelHint(R.string.appearance_restart_hint)
}

@Composable
internal fun FeedbackPanel(
    settings: KeyboardSettings,
    update: (KeyboardSettings) -> Unit,
    enabled: Boolean,
    onImportSound: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        val styles = stringArrayResource(R.array.sound_styles)
        val soundChoices = if (settings.int(Settings.KEY_SOUND_REVISION) > 0) styles else styles.copyOfRange(0, Settings.SOUND_IMPORTED)
        Choice(settings, update, enabled, Settings.KEY_SOUND_STYLE, R.string.sound_style, soundChoices)
        IntSlider(settings, update, enabled, Settings.KEY_SOUND, R.string.sound_title, R.string.percent, R.string.sound_description)
        SettingDivider()
        ArrowPreference(
            title = stringResource(R.string.import_sound), summary = stringResource(R.string.import_sound_description),
            enabled = enabled && settings.validWaveform, onClick = onImportSound,
        )
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Flag(settings, update, enabled, Settings.KEY_MUTE_VIBRATION, R.string.vibration_title)
        if (!settings.flag(Settings.KEY_MUTE_VIBRATION)) {
            SettingDivider()
            Choice(settings, update, enabled, Settings.KEY_VIBRATION_MODE, R.string.vibration_press, stringArrayResource(R.array.vibration_modes))
            Choice(settings, update, enabled, Settings.KEY_VIBRATION_RELEASE_MODE, R.string.vibration_release, stringArrayResource(R.array.vibration_release_modes))
            val press = settings.int(Settings.KEY_VIBRATION_MODE)
            val release = settings.int(Settings.KEY_VIBRATION_RELEASE_MODE)
            if (press in listOf(1, 4) || release in listOf(1, 4)) {
                IntSlider(settings, update, enabled, Settings.KEY_VIBRATION_DURATION, R.string.vibration_duration, R.string.milliseconds)
            }
            if (press in listOf(1, 3, 4) || release in listOf(1, 3, 4)) {
                IntSlider(settings, update, enabled, Settings.KEY_VIBRATION_AMPLITUDE, R.string.vibration_amplitude, R.string.integer)
            }
            val view = LocalView.current
            TextButton(
                text = stringResource(R.string.preview_vibration), modifier = Modifier.padding(12.dp), enabled = enabled && settings.validWaveform,
                onClick = {
                    playKeyboardHaptic(view, if (press == 0) 2 else press, settings.int(Settings.KEY_VIBRATION_DURATION),
                        settings.int(Settings.KEY_VIBRATION_AMPLITUDE), waveform = settings.waveform)
                },
            )
            if (release != 0) {
                TextButton(
                    text = stringResource(R.string.preview_release), modifier = Modifier.padding(horizontal = 12.dp),
                    enabled = enabled && settings.validWaveform,
                    onClick = {
                        playKeyboardHaptic(view, release, settings.int(Settings.KEY_VIBRATION_DURATION),
                            settings.int(Settings.KEY_VIBRATION_AMPLITUDE), release = true, waveform = settings.waveform)
                    },
                )
            }
        }
    }
    if (!settings.validWaveform || settings.int(Settings.KEY_VIBRATION_MODE) == HapticWaveform.MODE ||
        settings.int(Settings.KEY_VIBRATION_RELEASE_MODE) == HapticWaveform.MODE
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = settings.waveform, onValueChange = { update(settings.withWaveform(it)) },
                label = stringResource(R.string.custom_waveform), modifier = Modifier.fillMaxWidth().padding(16.dp),
                enabled = enabled, singleLine = true,
            )
            Text(
                text = stringResource(if (settings.validWaveform) R.string.waveform_format else R.string.waveform_error),
                color = if (settings.validWaveform) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.error,
                style = MiuixTheme.textStyles.body2, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
        }
    }
    PanelHint(R.string.feedback_host_hint)
}

@Composable
internal fun SwipePanel(settings: KeyboardSettings, update: (KeyboardSettings) -> Unit, enabled: Boolean) {
    var layoutIndex by rememberSaveable { mutableIntStateOf(0) }
    var schemeIndex by rememberSaveable { mutableIntStateOf(0) }
    var savedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var strokeIndex by rememberSaveable { mutableIntStateOf(0) }
    val stroke = SwipeStroke.entries[strokeIndex]
    val strokes = stringArrayResource(R.array.swipe_strokes)
    val layout = SwipePreviewLayout.entries[layoutIndex]
    val scheme = SwipeDoublePinScheme.entries[schemeIndex].takeIf { layout.isDoublePin }
    val selectedKey = remember(layout, savedKey, scheme) { layout.resolveKey(savedKey, scheme) }
    val bindings = remember(settings.swipeBindings) { SwipeBindings.parse(settings.swipeBindings) }
    val texts = remember(settings.swipeTexts) { SwipeBindings.texts(settings.swipeTexts) }
    val customLabels = remember(settings.swipeLabels) { SwipeBindings.labels(settings.swipeLabels) }
    val actionNames = stringArrayResource(R.array.swipe_actions)
    Card(modifier = Modifier.fillMaxWidth()) {
        IntSlider(settings, update, enabled, Settings.KEY_SWIPE_DISTANCE_DP, R.string.swipe_trigger_distance,
            R.string.dp, R.string.swipe_hint)
        IntSlider(settings, update, enabled, Settings.KEY_SWIPE_UP_DISTANCE_DP, R.string.swipe_up_distance, R.string.dp)
        SettingDivider()
        OverlayDropdownPreference(
            title = stringResource(R.string.swipe_keyboard), items = stringArrayResource(R.array.swipe_layouts).asList(),
            selectedIndex = layoutIndex, onSelectedIndexChange = { index ->
                if (layoutIndex != index) {
                    layoutIndex = index
                    savedKey = null
                    editorOpen = false
                }
            },
        )
        if (scheme != null) {
            OverlayDropdownPreference(
                title = stringResource(R.string.swipe_double_pin_scheme), items = SwipeDoublePinScheme.entries.map { it.title },
                selectedIndex = schemeIndex, onSelectedIndexChange = { index ->
                    if (schemeIndex != index) {
                        schemeIndex = index
                        savedKey = null
                        editorOpen = false
                    }
                },
            )
            CopySwipeScheme(layout, scheme, settings, update, enabled)
        }
        OverlayDropdownPreference(
            title = stringResource(R.string.swipe_stroke), items = strokes.asList(), selectedIndex = strokeIndex,
            onSelectedIndexChange = { strokeIndex = it },
        )
        if (stroke.held) {
            Text(
                stringResource(R.string.swipe_hold_hint, android.view.ViewConfiguration.getLongPressTimeout()),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        Text(
            stringResource(R.string.swipe_select_hint), color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )
        SwipeKeyPreview(layout, stroke, selectedKey, bindings, customLabels, actionNames, onKeySelect = { key ->
            savedKey = key
            editorOpen = true
        }, modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 16.dp), scheme = scheme)
    }
    if (selectedKey != null) {
        val keyName = remember(layout, scheme, selectedKey) { layout.keyName(selectedKey, scheme) }
        val slot = stroke.slot(selectedKey)
        val commands = remember(bindings, texts, selectedKey) { SwipeMap(bindings, texts).byKey[selectedKey].orEmpty() }
        SwipeTestArea(keyName, commands, settings, strokes, actionNames)
        if (editorOpen) {
            SwipeActionEditor(
                keyName = "$keyName · ${strokes[strokeIndex]}", action = bindings[slot] ?: 0,
                actionNames = actionNames, labels = customLabels, text = texts[slot].orEmpty(), enabled = enabled,
                onApply = { action, text, label ->
                    val changed = settings.withSwipeAction(slot, action, text)
                    if (changed != null) {
                        update(if (action == 0) changed else changed.withSwipeLabel(action, label))
                        editorOpen = false
                    }
                    changed != null
                },
                onClose = { editorOpen = false },
            )
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Flag(settings, update, enabled, Settings.KEY_SHOW_SWIPE_LABELS, R.string.swipe_show_labels)
        if (settings.flag(Settings.KEY_SHOW_SWIPE_LABELS)) {
            IntSlider(settings, update, enabled, Settings.KEY_SWIPE_LABEL_SIZE, R.string.swipe_label_size, R.string.sp,
                R.string.swipe_label_hint)
            IntSlider(settings, update, enabled, Settings.KEY_SWIPE_LABEL_X, R.string.swipe_label_x, R.string.dp)
            IntSlider(settings, update, enabled, Settings.KEY_SWIPE_LABEL_Y, R.string.swipe_label_y, R.string.dp)
            Flag(settings, update, enabled, Settings.KEY_SWIPE_CUSTOM_COLOR, R.string.swipe_custom_color)
            if (settings.flag(Settings.KEY_SWIPE_CUSTOM_COLOR)) {
                ColorPicker(
                    color = Color(settings.int(Settings.KEY_SWIPE_LABEL_COLOR)),
                    onColorChanged = { if (enabled) update(settings.withInt(Settings.KEY_SWIPE_LABEL_COLOR, it.toArgb())) },
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun SwipeActionEditor(
    keyName: String,
    action: Int,
    actionNames: Array<String>,
    labels: Map<Int, String>,
    text: String,
    enabled: Boolean,
    onApply: (Int, String, String) -> Boolean,
    onClose: () -> Unit,
) {
    var selected by rememberSaveable { mutableIntStateOf(action) }
    var content by rememberSaveable { mutableStateOf(text) }
    var label by rememberSaveable(selected) { mutableStateOf(labels[selected].orEmpty()) }
    var tooLong by remember { mutableStateOf(false) }
    val needsText = SwipeBindings.needsText(selected)
    OverlayDialog(title = stringResource(R.string.swipe_edit_key, keyName), show = true, onDismissRequest = onClose) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            OverlayDropdownPreference(
                title = stringResource(R.string.swipe_action), items = actionNames.asList(), selectedIndex = selected,
                onSelectedIndexChange = {
                    selected = it
                    tooLong = false
                }, enabled = enabled,
            )
            if (needsText) {
                TextField(
                    value = content, onValueChange = {
                        tooLong = it.codePointCount(0, it.length) > SwipeBindings.MAX_TEXT_LENGTH
                        if (!tooLong) content = it
                    },
                    label = stringResource(if (selected == SwipeBindings.INSERT_TEXT) R.string.swipe_text else R.string.swipe_symbol),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), enabled = enabled,
                    singleLine = selected == SwipeBindings.INSERT_SYMBOL,
                )
                if (selected == SwipeBindings.INSERT_SYMBOL) {
                    SwipeSymbolChoices(enabled) {
                        content = it
                        tooLong = false
                    }
                }
                PanelHint(R.string.swipe_limit)
                if (tooLong) {
                    Text(stringResource(R.string.swipe_over_limit), color = MiuixTheme.colorScheme.error)
                }
            }
            if (selected in SwipeBindings.DELETE_LINE..SwipeBindings.LINE_END) PanelHint(R.string.swipe_line_hint)
            if (selected != 0) {
                TextField(
                    value = label, onValueChange = {
                        if (it.codePointCount(0, it.length) <= SwipeBindings.MAX_LABEL_LENGTH) label = it
                    },
                    label = stringResource(R.string.swipe_action_label, SwipeBindings.defaultLabels[selected]),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp), enabled = enabled, singleLine = true,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                if (selected != 0) {
                    TextButton(text = stringResource(R.string.swipe_clear), onClick = { onApply(0, "", "") }, enabled = enabled)
                }
                TextButton(text = stringResource(R.string.swipe_close), onClick = {
                    if (enabled) tooLong = !onApply(selected, content, label) else onClose()
                }, enabled = !needsText || content.isNotEmpty() && !tooLong, colors = ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }
}

@Composable
internal fun BottomBarPanel(settings: KeyboardSettings, update: (KeyboardSettings) -> Unit, enabled: Boolean) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Flag(settings, update, enabled, Settings.KEY_BOTTOM_BAR, R.string.bottom_bar, R.string.bottom_bar_description)
        if (settings.flag(Settings.KEY_BOTTOM_BAR)) {
            SettingDivider()
            Choice(settings, update, enabled, Settings.KEY_BOTTOM_BAR_LAYOUT, R.string.bottom_bar_layout, stringArrayResource(R.array.bottom_bar_layouts))
            BottomBarButtonPreview(BottomBarLayout.forSetting(settings.int(Settings.KEY_BOTTOM_BAR_LAYOUT)), Modifier.padding(horizontal = 16.dp))
            IntSlider(settings, update, enabled, Settings.KEY_BOTTOM_BAR_HEIGHT, R.string.bottom_bar_height, R.string.dp)
            IntSlider(settings, update, enabled, Settings.KEY_BOTTOM_BAR_OPACITY, R.string.bottom_bar_opacity, R.string.percent)
            IntSlider(settings, update, enabled, Settings.KEY_BOTTOM_BAR_TEXT_SIZE, R.string.bottom_bar_text_size, R.string.sp)
            Flag(settings, update, enabled, Settings.KEY_BOTTOM_BAR_HAPTICS, R.string.bottom_bar_haptics)
            Flag(settings, update, enabled, Settings.KEY_BOTTOM_BAR_USE_COLOR, R.string.bottom_bar_color)
            if (settings.flag(Settings.KEY_BOTTOM_BAR_USE_COLOR)) {
                ColorPicker(
                    color = Color(settings.int(Settings.KEY_BOTTOM_BAR_COLOR)),
                    onColorChanged = { if (enabled) update(settings.withInt(Settings.KEY_BOTTOM_BAR_COLOR, it.toArgb())) },
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
    PanelHint(R.string.bottom_bar_restart_hint)
}

@Composable
internal fun BackupPanel(
    settings: KeyboardSettings,
    update: (KeyboardSettings) -> Unit,
    enabled: Boolean,
    onExport: () -> Unit,
    onRestore: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        ArrowPreference(title = stringResource(R.string.export_backup), enabled = enabled, onClick = onExport)
        SettingDivider()
        ArrowPreference(title = stringResource(R.string.restore_backup), enabled = enabled, onClick = onRestore)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Choice(settings, update, enabled, Settings.KEY_LOG_LEVEL, R.string.log_level, stringArrayResource(R.array.log_levels))
    }
    PanelHint(R.string.backup_scope)
    PanelHint(R.string.target_version)
}

@Composable
internal fun ClipboardSettingsPanel(settings: KeyboardSettings, update: (KeyboardSettings) -> Unit, enabled: Boolean, system: Boolean) {
    val filterKey = if (system) Settings.KEY_MIUI_CLIPBOARD_FILTERS else Settings.KEY_WETYPE_CLIPBOARD_FILTERS
    val searchKey = if (system) Settings.KEY_MIUI_CLIPBOARD_HIDE_SEARCH else Settings.KEY_WETYPE_CLIPBOARD_HIDE_SEARCH
    val sourceKey = if (system) Settings.KEY_MIUI_CLIPBOARD_HIDE_SOURCE else Settings.KEY_WETYPE_CLIPBOARD_HIDE_SOURCE
    val mask = settings.int(filterKey)
    PanelHint(R.string.clipboard_visible_categories)
    Card(modifier = Modifier.fillMaxWidth()) {
        MiuiClipboardCategory.entries.forEachIndexed { index, category ->
            if (index != 0) SettingDivider()
            SwitchPreference(
                title = category.label,
                checked = mask and category.bit != 0,
                enabled = enabled,
                onCheckedChange = { checked ->
                    val selected = if (checked) mask or category.bit else mask and category.bit.inv()
                    update(settings.withInt(filterKey, selected))
                },
            )
        }
    }
    PanelHint(R.string.miui_clipboard_filters_fixed_hint)
    PanelHint(R.string.clipboard_controls_and_appearance)
    Card(modifier = Modifier.fillMaxWidth()) {
        ClipboardDisplayOption(settings, update, enabled, searchKey, R.string.clipboard_show_search)
        SettingDivider()
        ClipboardDisplayOption(settings, update, enabled, sourceKey, R.string.clipboard_show_source)
        SettingDivider()
        if (system) {
            ClipboardDisplayOption(settings, update, enabled, Settings.KEY_MIUI_CLIPBOARD_STOCK_COLORS,
                R.string.clipboard_follow_monet, R.string.clipboard_follow_monet_hint)
        } else {
            IntSlider(settings, update, enabled, Settings.KEY_CLIPBOARD_CARD_OPACITY, R.string.clipboard_card_opacity, R.string.percent)
        }
    }
    PanelHint(R.string.clipboard_history_section)
    Card(modifier = Modifier.fillMaxWidth()) {
        IntSlider(settings, update, enabled,
            if (system) Settings.KEY_SYSTEM_CAPACITY else Settings.KEY_WETYPE_CAPACITY,
            if (system) R.string.system_capacity else R.string.wetype_capacity,
            R.string.history_entries, R.string.capacity_notice)
    }
    if (!system) {
        Card(modifier = Modifier.fillMaxWidth()) {
            ClipboardDisplayOption(settings, update, enabled, Settings.KEY_WETYPE_CLIPBOARD_HIDE_SYSTEM_ATTACHMENTS,
                R.string.clipboard_show_system_attachments, R.string.clipboard_show_system_attachments_hint)
        }
    }
    PanelHint(if (system) R.string.system_clipboard_history_hint else R.string.wetype_clipboard_history_hint)
}

@Composable
private fun ClipboardDisplayOption(
    settings: KeyboardSettings, update: (KeyboardSettings) -> Unit, enabled: Boolean, key: String,
    @StringRes title: Int, @StringRes summary: Int? = null,
) {
    SwitchPreference(
        title = stringResource(title),
        summary = summary?.let { stringResource(it) },
        checked = !settings.flag(key),
        enabled = enabled,
        onCheckedChange = { update(settings.withFlag(key, !it)) },
    )
}

@Composable
private fun Flag(
    settings: KeyboardSettings,
    update: (KeyboardSettings) -> Unit,
    enabled: Boolean,
    key: String,
    @StringRes title: Int,
    @StringRes summary: Int? = null,
) {
    SwitchPreference(
        title = stringResource(title), summary = summary?.let { stringResource(it) }, checked = settings.flag(key),
        onCheckedChange = { update(settings.withFlag(key, it)) }, enabled = enabled,
    )
}

@Composable
private fun IntSlider(
    settings: KeyboardSettings,
    update: (KeyboardSettings) -> Unit,
    enabled: Boolean,
    key: String,
    @StringRes title: Int,
    @StringRes format: Int,
    @StringRes summary: Int? = null,
) {
    val value = settings.int(key)
    val range = Settings.integers.getValue(key).range
    val label = when {
        value == -1 && range.first == -1 -> stringResource(R.string.follow_stock)
        value == 0 && key == Settings.KEY_SOUND -> stringResource(R.string.muted)
        else -> stringResource(format, value)
    }
    SliderPreference(
        value = value.toFloat(), onValueChange = { update(settings.withInt(key, it.roundToInt())) },
        title = stringResource(title), valueText = label, valueRange = range.first.toFloat()..range.last.toFloat(),
        enabled = enabled, summary = summary?.let { stringResource(it) },
    )
}

@Composable
private fun Choice(
    settings: KeyboardSettings,
    update: (KeyboardSettings) -> Unit,
    enabled: Boolean,
    key: String,
    @StringRes title: Int,
    options: Array<String>,
) {
    OverlayDropdownPreference(
        title = stringResource(title), items = options.asList(), selectedIndex = settings.int(key).coerceIn(options.indices),
        enabled = enabled, onSelectedIndexChange = { update(settings.withInt(key, it)) },
    )
}

@Composable
private fun PanelHint(@StringRes text: Int) {
    Text(
        text = stringResource(text), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun SettingDivider() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}
