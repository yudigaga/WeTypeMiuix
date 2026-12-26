package local.wetypemiuix

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import local.wetypemiuix.hook.KeyPress
import local.wetypemiuix.hook.KeyboardHeightScale
import local.wetypemiuix.hook.MonetColorTable
import local.wetypemiuix.hook.MonetToneRole
import local.wetypemiuix.hook.PRESS_MS
import local.wetypemiuix.hook.RELEASE_MS
import local.wetypemiuix.hook.appearanceInt
import local.wetypemiuix.hook.keyInset
import local.wetypemiuix.hook.scaledKeyboardHeight
import local.wetypemiuix.hook.scaledShadow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardAppearanceTest {
    @Test
    fun oldBackupRemainsSharedUntilDarkAppearanceIsEdited() {
        val settings = KeyboardSettings.fromJson(JSONObject("""{"key_theme":5,"key_corner":42,"keyboard_opacity":81}"""))
        assertFalse(settings.flag(Settings.KEY_SEPARATE_DARK))
        val shared = preferences(settings)
        assertEquals(Settings.THEME_MONET, shared.appearanceInt(Settings.KEY_KEY_THEME, true))
        assertEquals(0, shared.appearanceInt(Settings.KEY_PRESS_SCALE, true))
        assertEquals(0, shared.appearanceInt(Settings.KEY_KEY_GAP, false))
        assertEquals(100, shared.appearanceInt(Settings.KEY_HEIGHT_SCALE, true))
        assertEquals(100, shared.appearanceInt(Settings.KEY_SHADOW_SCALE, true))
        val separate = settings.separateDarkAppearance(true)
        assertEquals(42, preferences(separate).appearanceInt(Settings.KEY_KEY_CORNER, true))
        val updated = separate.withAppearancePreset(AppearancePreset.Mint, true)
            .withInt(appearanceKey(Settings.KEY_HEIGHT_SCALE, true), 113)
        val restored = KeyboardSettings.fromJson(JSONObject(updated.toJson().toString()))
        assertEquals(updated, restored)
        val prefs = preferences(restored)
        assertEquals(81, prefs.appearanceInt(Settings.KEY_OPACITY, true))
        assertEquals(113, prefs.appearanceInt(Settings.KEY_HEIGHT_SCALE, true))
        assertEquals(100, prefs.appearanceInt(Settings.KEY_HEIGHT_SCALE, false))
        assertEquals(Settings.THEME_MONET, prefs.appearanceInt(Settings.KEY_KEY_THEME, false))
        assertEquals(1, prefs.appearanceInt(Settings.KEY_KEY_THEME, true))
        val merged = restored.separateDarkAppearance(false)
        assertEquals(Settings.THEME_MONET, preferences(merged).appearanceInt(Settings.KEY_KEY_THEME, true))
        assertEquals(updated, merged.separateDarkAppearance(true))
    }

    @Test
    fun presetsOnlyEditTheSelectedKeyAndCandidateStyles() {
        val initial = KeyboardSettings().withInt(Settings.KEY_HEIGHT_SCALE, 94)
            .withInt(Settings.KEY_CUSTOM_THEME_COLOR, 0x51fcf8f1)
            .withSwipeBinding("a", 7).separateDarkAppearance(true)
        for (preset in AppearancePreset.entries) {
            val edited = initial.withAppearancePreset(preset, false)
            assertEquals(preset.color, edited.int(Settings.KEY_KEY_THEME))
            assertEquals(preset.press, edited.int(Settings.KEY_PRESS_SCALE))
            assertEquals(0, preferences(edited).appearanceInt(Settings.KEY_KEY_THEME, true))
            assertEquals(initial, edited.withAppearancePreset(AppearancePreset.Original, false))
        }
    }

    @Test
    fun geometryUsesHostBoundsAndPreservesUnchangedDefaults() {
        assertEquals(840, scaledKeyboardHeight(840, 100, 500, 800))
        assertEquals(690, scaledKeyboardHeight(600, 115, 500, 800))
        assertEquals(800, scaledKeyboardHeight(780, 115, 500, 800))
        assertEquals(500, scaledKeyboardHeight(510, 85, 500, 800))
        assertEquals(600, scaledKeyboardHeight(600, 85, 0, 0))
        assertEquals(0, keyInset(0f, 42))
        assertEquals(3, keyInset(6f, 42))
        assertEquals(2, keyInset(18f, 8))
        assertEquals(0, scaledShadow(0x78112233, 0))
        assertEquals(0x3c112233, scaledShadow(0x78112233, 50))
        assertEquals(0x78112233, scaledShadow(0x78112233, 100))
        assertEquals(0xff112233.toInt(), scaledShadow(0x90112233.toInt(), 200))
    }

    @Test
    fun modeChangesOnlyInvalidateLayoutWhenTheHeightChanges() {
        val scale = KeyboardHeightScale(95, 110, night = true)
        assertEquals(110, scale.percent)
        assertFalse(scale.switchMode(true))
        assertTrue(scale.switchMode(false))
        assertEquals(95, scale.percent)
        assertFalse(scale.switchMode(false))
        assertTrue(scale.switchMode(true))
        assertEquals(110, scale.percent)
        assertFalse(KeyboardHeightScale(104, 104, night = false).switchMode(true))
    }

    @Test
    fun rapidPressReversalStartsFromTheVisibleScaleAndStopsAnimating() {
        val press = KeyPress(true, 0L, 0f)
        val progress = press.fraction(25)
        assertTrue(progress > 0f && progress < 1f)
        assertFalse(press.finished(25))
        assertTrue(press.finished(PRESS_MS.toLong()))
        assertEquals(1f, press.fraction(1000), 0f)
        val release = KeyPress(false, 25, progress)
        assertEquals(progress, release.fraction(25), 0f)
        assertTrue(release.fraction(46) < progress)
        assertTrue(release.finished(25L + RELEASE_MS))
        assertEquals(0f, release.fraction(25L + RELEASE_MS), 0f)
    }

    @Test
    fun changingTheSystemPaletteRefreshesColorsOncePerRoleAndIconTable() {
        var toneReads = 0
        var iconReads = 0
        fun table(seed: Int) = MonetColorTable({ toneReads++; it.ordinal + seed }, { iconReads++; it + seed })
        val original = table(0)
        val role = MonetToneRole.SurfaceContainerLight
        val colors = original.platformColors
        repeat(100) {
            assertSame(colors, original.platformColors)
            assertEquals(role.ordinal, original.color(role))
        }
        assertEquals(1, toneReads)
        assertEquals(5, iconReads)
        val refreshed = table(7)
        assertNotEquals(colors, refreshed.platformColors)
        assertEquals(role.ordinal + 7, refreshed.color(role))
        assertEquals(2, toneReads)
        assertEquals(10, iconReads)
    }

    private fun preferences(settings: KeyboardSettings) = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java),
    ) { _, method, args ->
        val key = args!![0] as String
        when (method.name) {
            "getInt" -> settings.int(key)
            "getBoolean" -> settings.flag(key)
            else -> error(method.name)
        }
    } as SharedPreferences
}
