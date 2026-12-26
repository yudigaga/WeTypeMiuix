package local.wetypemiuix

import android.content.SharedPreferences
import org.json.JSONObject

internal object Settings {
    const val GROUP = "keyboard_settings"
    const val KEY_OPACITY = "keyboard_opacity"
    const val KEY_SOUND = "key_sound_volume"
    const val KEY_MUTE_VIBRATION = "mute_key_vibration"
    const val KEY_SOUND_STYLE = "key_sound_style"
    const val KEY_SOUND_REVISION = "custom_key_sound_revision"
    const val KEY_SOUND_GENERATION = "custom_key_sound_generation"
    const val KEY_VIBRATION_MODE = "key_vibration_mode"
    const val KEY_VIBRATION_RELEASE_MODE = "key_vibration_release_mode"
    const val KEY_VIBRATION_DURATION = "key_vibration_duration"
    const val KEY_VIBRATION_AMPLITUDE = "key_vibration_amplitude"
    const val KEY_VIBRATION_WAVEFORM = "key_vibration_waveform"
    const val KEY_KEY_CORNER = "key_corner"
    const val KEY_HIDE_PHRASE_HINT = "hide_phrase_hint"
    const val KEY_HIDE_KEY_PREVIEW = "hide_key_preview"
    const val KEY_HIDE_TOOLBAR_LOGO = "hide_toolbar_logo"
    const val KEY_PINYIN_START_OFFSET = "pinyin_start_offset"
    const val KEY_SWIPE_BINDINGS = "swipe_bindings"
    const val KEY_SWIPE_DISTANCE_DP = "swipe_distance_dp"
    const val KEY_SWIPE_UP_DISTANCE_DP = "swipe_up_distance_dp"
    const val KEY_SWIPE_TEXTS = "swipe_texts"
    const val KEY_SWIPE_LABEL_SIZE = "swipe_label_size"
    const val KEY_SWIPE_LABEL_X = "swipe_label_x"
    const val KEY_SWIPE_LABEL_Y = "swipe_label_y"
    const val KEY_SWIPE_LABEL_COLOR = "swipe_label_color"
    const val KEY_SWIPE_CUSTOM_COLOR = "swipe_custom_color"
    const val KEY_SHOW_SWIPE_LABELS = "show_swipe_labels"
    const val KEY_SWIPE_LABELS = "swipe_labels"
    const val KEY_KEY_THEME = "key_theme"
    const val KEY_SEPARATE_DARK = "separate_dark_appearance"
    const val KEY_DARK_CONFIGURED = "dark_appearance_configured"
    const val KEY_KEY_GAP = "key_extra_gap_dp"
    const val KEY_HEIGHT_SCALE = "keyboard_height_scale"
    const val KEY_SHADOW_SCALE = "key_shadow_scale"
    const val KEY_PRESS_SCALE = "key_press_shrink"
    const val KEY_MAIN_TEXT_SCALE = "main_text_scale"
    const val KEY_SUB_TEXT_SCALE = "sub_text_scale"
    const val KEY_CANDIDATE_CORNER = "candidate_corner"
    const val KEY_CANDIDATE_THEME = "candidate_theme"
    const val KEY_CANDIDATE_TEXT_SCALE = "candidate_text_scale"
    const val KEY_CUSTOM_THEME_COLOR = "custom_theme_color"
    const val KEY_BOTTOM_BAR = "bottom_bar"
    const val KEY_BOTTOM_BAR_HEIGHT = "bottom_bar_height"
    const val KEY_BOTTOM_BAR_OPACITY = "bottom_bar_opacity"
    const val KEY_BOTTOM_BAR_LAYOUT = "bottom_bar_layout"
    const val KEY_BOTTOM_BAR_TEXT_SIZE = "bottom_bar_text_size"
    const val KEY_BOTTOM_BAR_HAPTICS = "bottom_bar_haptics"
    const val KEY_BOTTOM_BAR_COLOR = "bottom_bar_color"
    const val KEY_BOTTOM_BAR_USE_COLOR = "bottom_bar_use_color"
    const val KEY_LOG_LEVEL = "log_level"
    const val KEY_SECONDARY_LABEL_X = "secondary_label_x"
    const val KEY_SECONDARY_LABEL_Y = "secondary_label_y"
    const val KEY_BLUR_RADIUS_LIGHT = "blur_radius_light"
    const val KEY_BLUR_RADIUS_DARK = "blur_radius_dark"
    const val KEY_CLIPBOARD_CARD_OPACITY = "clipboard_card_opacity"
    const val KEY_SYSTEM_CAPACITY = "system_clipboard_capacity"
    const val KEY_WETYPE_CAPACITY = "wetype_clipboard_capacity"
    const val DEFAULT_CAPACITY = 200
    const val KEY_MIUI_CLIPBOARD_FILTERS = "miui_clipboard_filters"
    const val KEY_WETYPE_CLIPBOARD_FILTERS = "wetype_clipboard_filters"
    const val KEY_MIUI_CLIPBOARD_HIDE_SEARCH = "miui_clipboard_hide_search"
    const val KEY_MIUI_CLIPBOARD_HIDE_SOURCE = "miui_clipboard_hide_source"
    const val KEY_MIUI_CLIPBOARD_STOCK_COLORS = "miui_clipboard_stock_colors"
    const val KEY_WETYPE_CLIPBOARD_HIDE_SEARCH = "wetype_clipboard_hide_search"
    const val KEY_WETYPE_CLIPBOARD_HIDE_SOURCE = "wetype_clipboard_hide_source"
    const val KEY_WETYPE_CLIPBOARD_HIDE_SYSTEM_ATTACHMENTS = "wetype_clipboard_hide_system_attachments"

    const val DEFAULT_PERCENT = 100
    const val THEME_MONET = 5
    const val MIN_OPACITY = 70
    const val MIN_SOUND = 0
    const val SOUND_IMPORTED = 5
    const val DEFAULT_VIBRATION_DURATION = 15
    const val DEFAULT_VIBRATION_AMPLITUDE = 128
    const val DEFAULT_SWIPE_DISTANCE_DP = 28

    fun customSoundName(revision: Int): String = "custom-key-sound-${revision % 2}.wav"

    val integers = mapOf(
        KEY_OPACITY to IntPreference(MIN_OPACITY..DEFAULT_PERCENT, DEFAULT_PERCENT),
        KEY_SOUND to IntPreference(MIN_SOUND..DEFAULT_PERCENT, DEFAULT_PERCENT),
        KEY_SOUND_STYLE to IntPreference(0..SOUND_IMPORTED, 0),
        KEY_SOUND_REVISION to IntPreference(0..Int.MAX_VALUE, 0),
        KEY_SOUND_GENERATION to IntPreference(0..Int.MAX_VALUE, 0),
        KEY_VIBRATION_MODE to IntPreference(0..HapticWaveform.MODE, 0),
        KEY_VIBRATION_RELEASE_MODE to IntPreference(0..HapticWaveform.MODE, 0),
        KEY_VIBRATION_DURATION to IntPreference(1..200, DEFAULT_VIBRATION_DURATION),
        KEY_VIBRATION_AMPLITUDE to IntPreference(0..255, DEFAULT_VIBRATION_AMPLITUDE),
        KEY_KEY_CORNER to IntPreference(-1..96, -1),
        KEY_PINYIN_START_OFFSET to IntPreference(0..24, 0),
        KEY_SWIPE_DISTANCE_DP to IntPreference(12..64, DEFAULT_SWIPE_DISTANCE_DP),
        KEY_SWIPE_UP_DISTANCE_DP to IntPreference(12..64, DEFAULT_SWIPE_DISTANCE_DP),
        KEY_SWIPE_LABEL_SIZE to IntPreference(6..16, 10),
        KEY_SWIPE_LABEL_X to IntPreference(-12..12, 0),
        KEY_SWIPE_LABEL_Y to IntPreference(-12..12, 0),
        KEY_SWIPE_LABEL_COLOR to IntPreference(Int.MIN_VALUE..Int.MAX_VALUE, 0xff17684f.toInt()),
        KEY_KEY_THEME to IntPreference(0..THEME_MONET, 0),
        KEY_KEY_GAP to IntPreference(0..6, 0),
        KEY_HEIGHT_SCALE to IntPreference(85..115, 100),
        KEY_SHADOW_SCALE to IntPreference(0..200, 100),
        KEY_PRESS_SCALE to IntPreference(0..12, 0),
        KEY_MAIN_TEXT_SCALE to IntPreference(75..125, 100),
        KEY_SUB_TEXT_SCALE to IntPreference(75..125, 100),
        KEY_CANDIDATE_CORNER to IntPreference(-1..60, -1),
        KEY_CANDIDATE_THEME to IntPreference(0..4, 0),
        KEY_CANDIDATE_TEXT_SCALE to IntPreference(75..125, 100),
        KEY_CUSTOM_THEME_COLOR to IntPreference(Int.MIN_VALUE..Int.MAX_VALUE, 0xff17684f.toInt()),
        KEY_BOTTOM_BAR_HEIGHT to IntPreference(32..60, 40),
        KEY_BOTTOM_BAR_OPACITY to IntPreference(30..100, 100),
        KEY_BOTTOM_BAR_LAYOUT to IntPreference(BottomBarLayout.entries.indices, 0),
        KEY_LOG_LEVEL to IntPreference(0..2, 2),
        KEY_SECONDARY_LABEL_X to IntPreference(-12..12, 0),
        KEY_SECONDARY_LABEL_Y to IntPreference(-12..12, 0),
        KEY_BLUR_RADIUS_LIGHT to IntPreference(-1..160, -1),
        KEY_BLUR_RADIUS_DARK to IntPreference(-1..160, -1),
        KEY_CLIPBOARD_CARD_OPACITY to IntPreference(20..100, 100),
        KEY_SYSTEM_CAPACITY to IntPreference(20..500, DEFAULT_CAPACITY),
        KEY_WETYPE_CAPACITY to IntPreference(20..500, DEFAULT_CAPACITY),
        KEY_MIUI_CLIPBOARD_FILTERS to IntPreference(0..MiuiClipboardCategory.ALL, MiuiClipboardCategory.ALL),
        KEY_WETYPE_CLIPBOARD_FILTERS to IntPreference(0..MiuiClipboardCategory.ALL, MiuiClipboardCategory.ALL),
        KEY_BOTTOM_BAR_TEXT_SIZE to IntPreference(11..18, 13),
        KEY_BOTTOM_BAR_COLOR to IntPreference(Int.MIN_VALUE..Int.MAX_VALUE, 0xfff2f3f5.toInt()),
    ).withDarkAppearance()

    val flags = setOf(
        KEY_SEPARATE_DARK, KEY_DARK_CONFIGURED,
        KEY_MUTE_VIBRATION, KEY_HIDE_PHRASE_HINT, KEY_HIDE_KEY_PREVIEW, KEY_HIDE_TOOLBAR_LOGO, KEY_BOTTOM_BAR,
        KEY_BOTTOM_BAR_HAPTICS, KEY_BOTTOM_BAR_USE_COLOR, KEY_SHOW_SWIPE_LABELS, KEY_SWIPE_CUSTOM_COLOR,
        KEY_MIUI_CLIPBOARD_HIDE_SEARCH, KEY_MIUI_CLIPBOARD_HIDE_SOURCE, KEY_MIUI_CLIPBOARD_STOCK_COLORS,
        KEY_WETYPE_CLIPBOARD_HIDE_SEARCH, KEY_WETYPE_CLIPBOARD_HIDE_SOURCE, KEY_WETYPE_CLIPBOARD_HIDE_SYSTEM_ATTACHMENTS,
    )
}

internal data class IntPreference(val range: IntRange, val default: Int)

@ConsistentCopyVisibility
internal data class KeyboardSettings private constructor(
    private val integers: Map<String, Int>,
    private val flags: Set<String>,
    val swipeBindings: String,
    val swipeLabels: String,
    val swipeTexts: String,
    val waveform: String,
) {
    constructor() : this(emptyMap(), emptySet(), "", "", "", HapticWaveform.DEFAULT)

    val validWaveform: Boolean get() = HapticWaveform.parse(waveform) != null

    fun int(key: String): Int = integers[key] ?: Settings.integers.getValue(key).default

    fun flag(key: String): Boolean = key in flags

    fun withInt(key: String, value: Int): KeyboardSettings {
        val preference = Settings.integers.getValue(key)
        val normalized = value.coerceIn(preference.range)
        return copy(integers = if (normalized == preference.default) integers - key else integers + (key to normalized))
    }

    fun withFlag(key: String, enabled: Boolean): KeyboardSettings {
        require(key in Settings.flags)
        return copy(flags = if (enabled) flags + key else flags - key)
    }

    fun withSwipeBinding(key: String, action: Int): KeyboardSettings {
        require(!SwipeBindings.needsText(action))
        return checkNotNull(withSwipeAction(key, action, ""))
    }

    fun withSwipeAction(key: String, action: Int, text: String): KeyboardSettings? {
        val active = SwipeBindings.parse(swipeBindings).toMutableMap()
        if (action == 0) active.remove(key) else active[key] = action
        val texts = SwipeBindings.texts(swipeTexts).toMutableMap()
        if (SwipeBindings.needsText(action)) texts[key] = text else texts.remove(key)
        return copy(swipeBindings = SwipeBindings.encode(active), swipeTexts = SwipeBindings.encodeTexts(texts) ?: return null)
    }

    fun copySwipeScheme(t9: Boolean, source: SwipeDoublePinScheme, target: SwipeDoublePinScheme): KeyboardSettings? {
        if (source == target) return this
        val bindings = SwipeBindings.parse(swipeBindings).toMutableMap()
        val texts = SwipeBindings.texts(swipeTexts).toMutableMap()
        for (stroke in SwipeStroke.entries) {
            val from = stroke.slot(source.bindingId(t9, ""))
            val to = stroke.slot(target.bindingId(t9, ""))
            bindings.keys.removeAll { it.startsWith(to) }
            texts.keys.removeAll { it.startsWith(to) }
            for ((slot, action) in bindings.filterKeys { it.startsWith(from) }) {
                val destination = to + slot.removePrefix(from)
                bindings[destination] = action
                texts[slot]?.let { texts[destination] = it }
            }
        }
        return copy(swipeBindings = SwipeBindings.encode(bindings), swipeTexts = SwipeBindings.encodeTexts(texts) ?: return null)
    }

    fun withSwipeLabel(action: Int, label: String): KeyboardSettings {
        val labels = SwipeBindings.labels(swipeLabels).toMutableMap()
        if (label.isBlank()) labels.remove(action) else labels[action] = label
        return copy(swipeLabels = SwipeBindings.encodeLabels(labels))
    }

    fun withWaveform(value: String): KeyboardSettings = copy(waveform = value.take(HapticWaveform.MAX_LENGTH))

    fun reset(): KeyboardSettings = KeyboardSettings()
        .withInt(Settings.KEY_SOUND_REVISION, int(Settings.KEY_SOUND_REVISION))
        .withInt(Settings.KEY_SOUND_GENERATION, int(Settings.KEY_SOUND_GENERATION))

    fun saveTo(preferences: SharedPreferences): Boolean {
        val editor = preferences.edit()
        for (key in Settings.integers.keys) editor.putInt(key, int(key))
        for (key in Settings.flags) editor.putBoolean(key, flag(key))
        editor.putString(Settings.KEY_SWIPE_BINDINGS, swipeBindings)
        editor.putString(Settings.KEY_SWIPE_LABELS, swipeLabels)
        editor.putString(Settings.KEY_SWIPE_TEXTS, swipeTexts)
        editor.putString(Settings.KEY_VIBRATION_WAVEFORM, waveform)
        return editor.commit()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        for (key in Settings.integers.keys) put(key, int(key))
        for (key in Settings.flags) put(key, flag(key))
        put(Settings.KEY_SWIPE_BINDINGS, swipeBindings)
        put(Settings.KEY_SWIPE_LABELS, swipeLabels)
        put(Settings.KEY_SWIPE_TEXTS, swipeTexts)
        put(Settings.KEY_VIBRATION_WAVEFORM, waveform)
    }

    companion object {
        fun readFrom(preferences: SharedPreferences): KeyboardSettings {
            var result = KeyboardSettings()
            val sharedMask = preferences.getInt(Settings.KEY_MIUI_CLIPBOARD_FILTERS, MiuiClipboardCategory.ALL)
            for ((key, preference) in Settings.integers) {
                val default = if (key == Settings.KEY_WETYPE_CLIPBOARD_FILTERS) sharedMask else preference.default
                result = result.withInt(key, preferences.getInt(key, default))
            }
            for (key in Settings.flags) result = result.withFlag(key, preferences.getBoolean(key, false))
            val bindings = preferences.getString(Settings.KEY_SWIPE_BINDINGS, "").orEmpty()
            val labels = preferences.getString(Settings.KEY_SWIPE_LABELS, "").orEmpty()
            val waveform = preferences.getString(Settings.KEY_VIBRATION_WAVEFORM, HapticWaveform.DEFAULT) ?: HapticWaveform.DEFAULT
            return result.copy(
                swipeBindings = SwipeBindings.encode(SwipeBindings.parse(bindings)),
                swipeLabels = SwipeBindings.encodeLabels(SwipeBindings.labels(labels)),
                swipeTexts = preferences.getString(Settings.KEY_SWIPE_TEXTS, "").orEmpty(),
                waveform = waveform.takeIf { HapticWaveform.parse(it) != null } ?: HapticWaveform.DEFAULT,
            )
        }

        fun fromJson(json: JSONObject): KeyboardSettings {
            var result = KeyboardSettings()
            val sharedMask = json.optInt(Settings.KEY_MIUI_CLIPBOARD_FILTERS, MiuiClipboardCategory.ALL)
            for ((key, preference) in Settings.integers) {
                val default = if (key == Settings.KEY_WETYPE_CLIPBOARD_FILTERS) sharedMask else preference.default
                result = result.withInt(key, json.optInt(key, default))
            }
            for (key in Settings.flags) result = result.withFlag(key, json.optBoolean(key, false))
            val bindings = SwipeBindings.parse(json.optString(Settings.KEY_SWIPE_BINDINGS))
            val texts = SwipeBindings.texts(json.optString(Settings.KEY_SWIPE_TEXTS))
            require(texts.keys == bindings.filterValues(SwipeBindings::needsText).keys)
            return result.copy(
                swipeBindings = SwipeBindings.encode(bindings),
                swipeTexts = requireNotNull(SwipeBindings.encodeTexts(texts)),
                swipeLabels = SwipeBindings.encodeLabels(SwipeBindings.labels(json.optString(Settings.KEY_SWIPE_LABELS))),
                waveform = json.optString(Settings.KEY_VIBRATION_WAVEFORM, HapticWaveform.DEFAULT).take(HapticWaveform.MAX_LENGTH),
            )
        }
    }
}
