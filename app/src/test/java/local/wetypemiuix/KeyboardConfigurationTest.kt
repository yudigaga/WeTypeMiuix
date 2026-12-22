package local.wetypemiuix

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import local.wetypemiuix.hook.shouldAllowCustomImeCall

class KeyboardConfigurationTest {
    @Test
    fun miuiAndHyperOsBuildsAreAcceptedOnlyForXiaomiVendors() {
        assertTrue(HyperOs.isMiuiOrHyperOsBuild("Xiaomi", "Redmi", "OS2.0.5.0.VMKCNXM"))
        assertTrue(HyperOs.isMiuiOrHyperOsBuild("Xiaomi", "POCO", "OS3.0.2.0.WMKMIXM"))
        assertTrue(HyperOs.isMiuiOrHyperOsBuild("Xiaomi", "Redmi", "V14.0.5.0.TMKCNXM"))
        assertFalse(HyperOs.isMiuiOrHyperOsBuild("Google", "Pixel", "OS2.0.5.0"))
        assertFalse(HyperOs.isMiuiOrHyperOsBuild("Google", "Pixel", "V14.0.5.0"))
    }

    @Test
    fun miuiPermissionsAreGrantedOnlyToTheCurrentWeTypeUid() {
        val target = "com.tencent.wetype"
        assertTrue(shouldAllowCustomImeCall(true, target, null, null))
        assertTrue(shouldAllowCustomImeCall(false, target, target, arrayOf(target)))
        assertFalse(shouldAllowCustomImeCall(false, target, target, arrayOf("other.package")))
        assertFalse(shouldAllowCustomImeCall(false, target, null, arrayOf(target)))
        assertFalse(shouldAllowCustomImeCall(false, target, "other.ime", arrayOf("other.ime")))
        assertFalse(shouldAllowCustomImeCall(false, target, target, null))
    }

    @Test
    fun swipeBindingsRetainOnlyKnownKeysAndActions() {
        val bindings = SwipeBindings.parse("q:1,2:11,0:8,!:6,a:0,b:17,qwerty_shift:13,t9_enter:14,t9_shift:13")
        assertEquals(mapOf("q" to 1, "2" to 11, "qwerty_shift" to 13, "t9_enter" to 14), bindings)
        assertEquals("2:11,q:1,qwerty_shift:13,t9_enter:14", SwipeBindings.encode(bindings))
    }

    @Test
    fun keyPreviewEditsStayInTheDraftUntilSettingsAreSaved() {
        val preferences = TestPreferences()
        val stored = KeyboardSettings().withSwipeBinding("q", 7).withSwipeLabel(7, "复制选区")
        assertTrue(stored.saveTo(preferences.value))

        val draft = stored.withSwipeBinding("q", 0).withSwipeBinding("2", 8)
            .withSwipeBinding("qwerty_delete", SwipeBindings.OPEN_MODULE_SETTINGS)
            .withSwipeBinding("t9_delete", SwipeBindings.OPEN_WETYPE_SETTINGS).withSwipeLabel(8, "粘贴")
        assertEquals(mapOf("2" to 8, "qwerty_delete" to 13, "t9_delete" to 14), SwipeBindings.parse(draft.swipeBindings))
        assertEquals("粘贴", SwipeBindings.labels(draft.swipeLabels)[8])
        assertEquals(stored, KeyboardSettings.readFrom(preferences.value))

        assertTrue(draft.saveTo(preferences.value))
        assertEquals(draft, KeyboardSettings.readFrom(preferences.value))
        assertEquals(draft, KeyboardSettings.fromJson(draft.toJson()))
    }

    @Test
    fun aPreviewSelectionCanOnlyUseKeysFromItsActiveLayout() {
        assertEquals(SwipeBindings.QWERTY, SwipePreviewLayout.Qwerty.rows.joinToString(""))
        assertEquals(SwipeBindings.T9, SwipePreviewLayout.T9.rows.joinToString(""))
        assertEquals("q", SwipePreviewLayout.Qwerty.resolveKey("q"))
        assertNull(SwipePreviewLayout.T9.resolveKey("q"))
        assertEquals("2", SwipePreviewLayout.T9.resolveKey("2"))
        assertNull(SwipePreviewLayout.Qwerty.resolveKey("2"))
        assertEquals("qwerty_enter", SwipePreviewLayout.Qwerty.resolveKey("qwerty_enter"))
        assertNull(SwipePreviewLayout.Qwerty.resolveKey("t9_enter"))
        assertEquals("t9_enter", SwipePreviewLayout.T9.resolveKey("t9_enter"))
        assertEquals(SwipeFunctionKey.bindingIds, SwipePreviewLayout.entries.filterNot { it.isDoublePin }
            .flatMap { it.gestureRows().flatten() }.map { it.id }.filter { "_" in it }.toSet())
    }

    @Test
    fun stockFunctionKeysResolveToTheRightPreviewSlots() {
        assertEquals("qwerty_chSwitch", swipeBindingKey("EnglishQwerty", "enSwitch"))
        assertEquals("qwerty_chSwitch", swipeBindingKey("ChineseQwerty", "chSwitch"))
        assertEquals("qwerty_dot", swipeBindingKey("EnglishQwerty", "at"))
        assertEquals("qwerty_delete", swipeBindingKey("EnglishQwerty", "delete"))
        assertEquals("t9_delete", swipeBindingKey("ChineseT9", "delete"))
        assertEquals("t9_newline_clear", swipeBindingKey("ChineseT9", "newline_clear"))
        assertEquals("1", swipeBindingKey("ChineseT9", "S1_key_1"))
        assertNull(swipeBindingKey("ChineseT9", "S1_recycleview"))
        assertNull(swipeBindingKey("CustomPhraseAndClipboard", "enter"))
    }

    @Test
    fun doublePinSchemesAndGeometriesResolveIndependentKeys() {
        assertEquals(listOf(1, 2, 3, 5, 4, 6, 7), SwipeDoublePinScheme.entries.map { it.hostId })
        val xiaohe = SwipeDoublePinScheme.Xiaohe
        val nature = SwipeDoublePinScheme.Natural
        assertEquals("dp26_3_q", swipeBindingKey("DoublePinQwerty", "S2_key_q", xiaohe))
        assertEquals("dp26_5_q", swipeBindingKey("DoublePinQwerty", "S2_key_q", nature))
        assertEquals("dp9_3_1", swipeBindingKey("DoublePinT9", "S1_key_1", xiaohe))
        assertEquals("dp9_3_delete", swipeBindingKey("DoublePinT9", "delete", xiaohe))
        assertEquals("dp26_3_shift", swipeBindingKey("DoublePinQwerty", "shift", xiaohe))
        assertEquals("q", swipeBindingKey("ChineseQwerty", "S2_key_q", xiaohe))
        assertNull(swipeBindingKey("DoublePinT9", "S1_key_1"))
        assertNull(swipeBindingKey("DoublePinT9", "shift", nature))
        assertNull(swipeBindingKey("DoublePinQwerty", "blank", nature))
        assertNull(SwipePreviewLayout.DoublePinQwerty.resolveKey("dp26_3_q", nature))
        assertEquals("dp26_3_q", SwipePreviewLayout.DoublePinQwerty.resolveKey("dp26_3_q", xiaohe))
    }

    @Test
    fun fullDoublePinConfigurationSurvivesSettingsAndBackupRoundTrips() {
        val bindings = SwipeDoublePinScheme.entries.flatMap { scheme ->
            SwipePreviewLayout.entries.filter { it.isDoublePin }.flatMap { layout ->
                val type = if (layout.isT9) "DoublePinT9" else "DoublePinQwerty"
                val prefix = if (layout.isT9) "S1_key_" else "S2_key_"
                layout.gestureRows(scheme).flatten().map { key ->
                    val slot = key.id.substringAfter('_').substringAfter('_')
                    val hostId = if (slot.length == 1) prefix + slot else slot
                    assertEquals(key.id, swipeBindingKey(type, hostId, scheme))
                    key.id to SwipeBindings.OPEN_MODULE_SETTINGS
                }
            }
        }.toMap() + ("q" to SwipeBindings.OPEN_WETYPE_SETTINGS)
        val encoded = SwipeBindings.encode(bindings)
        assertTrue(encoded.length > 1024)
        assertEquals(bindings, SwipeBindings.parse(encoded))
        val settings = KeyboardSettings.fromJson(org.json.JSONObject().put(Settings.KEY_SWIPE_BINDINGS, encoded))
        assertEquals(encoded, settings.swipeBindings)
        val preferences = TestPreferences()
        assertTrue(settings.saveTo(preferences.value))
        assertEquals(settings, KeyboardSettings.readFrom(preferences.value))
        assertEquals(settings, KeyboardSettings.fromJson(settings.toJson()))
    }

    @Test
    fun existingBottomBarLayoutValuesRetainTheirButtonOrder() {
        assertEquals(listOf("切换输入法", "收起键盘"), BottomBarLayout.forSetting(0).actions.map { it.label })
        assertEquals(listOf("←", "→", "全选", "剪切", "复制", "粘贴"), BottomBarLayout.forSetting(1).actions.map { it.label })
        assertEquals(listOf("常用语", "剪切板", "调节键盘"), BottomBarLayout.forSetting(2).actions.map { it.label })
    }

    @Test
    fun legacyPhraseToolbarSettingOpensNativePanels() {
        val settings = KeyboardSettings.fromJson(org.json.JSONObject().put(Settings.KEY_BOTTOM_BAR_LAYOUT, 3))
        assertEquals(BottomBarLayout.NativePanels, BottomBarLayout.forSetting(settings.int(Settings.KEY_BOTTOM_BAR_LAYOUT)))
    }

    @Test
    fun monetSelectionKeepsTheStoredManualCandidateAndCustomColor() {
        val manualColor = 0x80405577.toInt()
        val manual = KeyboardSettings().withInt(Settings.KEY_KEY_THEME, 4)
            .withInt(Settings.KEY_CANDIDATE_THEME, 4)
            .withInt(Settings.KEY_CUSTOM_THEME_COLOR, manualColor)
        val monet = manual.withInt(Settings.KEY_KEY_THEME, Settings.THEME_MONET)
        assertEquals(Settings.THEME_MONET, monet.int(Settings.KEY_KEY_THEME))
        assertEquals(4, monet.int(Settings.KEY_CANDIDATE_THEME))
        assertEquals(manualColor, monet.int(Settings.KEY_CUSTOM_THEME_COLOR))
        assertEquals(monet, KeyboardSettings.fromJson(monet.toJson()))
        assertEquals(manual, monet.withInt(Settings.KEY_KEY_THEME, 4))
    }

    @Test
    fun waveformSupportsPausesAndRejectsOutOfRangeValues() {
        assertEquals(listOf(HapticPulse(15, 128), HapticPulse(12, 0)), HapticWaveform.parse("15:128，12：0"))
        assertNull(HapticWaveform.parse("200:10, 200:0, 101:12"))
        assertNull(HapticWaveform.parse("10:-1"))
        assertNull(HapticWaveform.parse("1:1,"))
    }

    private class TestPreferences {
        private val stored = mutableMapOf<String, Any?>()
        private val pending = mutableMapOf<String, Any?>()
        private val edit = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader, arrayOf(SharedPreferences.Editor::class.java),
        ) { editor, method, arguments ->
            when (method.name) {
                "putInt", "putBoolean", "putString" -> editor.also { pending[arguments[0] as String] = arguments[1] }
                "commit" -> {
                    stored.putAll(pending)
                    pending.clear()
                    true
                }
                else -> error("Unexpected editor method ${method.name}")
            }
        } as SharedPreferences.Editor

        val value = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "edit" -> edit
                "getInt", "getBoolean", "getString" -> stored[arguments[0] as String] ?: arguments[1]
                else -> error("Unexpected preferences method ${method.name}")
            }
        } as SharedPreferences
    }
}
