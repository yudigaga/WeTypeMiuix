package local.wetypemiuix

import local.wetypemiuix.hook.HookFeature
import local.wetypemiuix.hook.WeTypeVersion
import local.wetypemiuix.hook.attachmentUris
import local.wetypemiuix.hook.soundBankId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleIntegrationTest {
    @Test
    fun hostVersionMatchesBothTheNameAndTheSharedCode() {
        val old = requireNotNull(WeTypeVersion.resolve("4.0.2", 60201L))
        val current = requireNotNull(WeTypeVersion.resolve("4.0.5", 60201L))
        assertEquals(WeTypeVersion.V402, old)
        assertEquals(WeTypeVersion.V405, current)
        assertEquals("com.tencent.wetype.plugin.hld.utils.h1", old.settingsClass)
        assertEquals("com.tencent.wetype.plugin.hld.utils.n1", current.settingsClass)
        assertEquals("com.tencent.wetype.plugin.hld.utils.l1", old.metricsClass)
        assertEquals("com.tencent.wetype.plugin.hld.utils.r1", current.metricsClass)
        assertNull(WeTypeVersion.resolve("4.0.3", 60201L))
        assertNull(WeTypeVersion.resolve("4.0.5", 60202L))
        assertNull(WeTypeVersion.resolve(null, 60201L))
    }

    @Test
    fun historyLimitsStayIndependentInBackups() {
        val original = KeyboardSettings.fromJson(JSONObject())
        assertEquals(200, original.int(Settings.KEY_SYSTEM_CAPACITY))
        assertEquals(200, original.int(Settings.KEY_WETYPE_CAPACITY))
        val custom = original.withInt(Settings.KEY_SYSTEM_CAPACITY, 12).withInt(Settings.KEY_WETYPE_CAPACITY, 999)
        assertEquals(20, custom.int(Settings.KEY_SYSTEM_CAPACITY))
        assertEquals(500, custom.int(Settings.KEY_WETYPE_CAPACITY))
        assertEquals(custom, KeyboardSettings.fromJson(custom.toJson()))
        assertEquals(original, custom.reset())
    }

    @Test
    fun sharedAttachmentDetectionIncludesJsonAndStringItems() {
        val first = JSONObject().put("fileUri", "content://files/1")
        val second = JSONObject().put("fileUri", "content://files/2")
        val mixed = JSONArray().put(first).put(second.toString()).put(first)
        assertEquals(setOf("content://files/1", "content://files/2"), attachmentUris(mixed.toString()))
        assertTrue(attachmentUris(null).isEmpty())
        assertTrue(attachmentUris("plain text").isEmpty())
    }

    @Test
    fun statusOnlyMarksReportedFeaturesReady() {
        val expected = listOf(HookFeature.Clipboard, HookFeature.Monet)
        assertEquals("尚未收到初始化结果", hookSummary(0, expected))
        assertEquals("已安装 · 微信剪贴板\n未安装 · Monet", hookSummary(1 or HookFeature.Clipboard.bit, expected))
        assertFalse(hookSummary(1 or HookFeature.Clipboard.bit or HookFeature.Monet.bit, expected).contains("未安装"))
        assertEquals(HookFeature.entries.size, HookFeature.entries.distinctBy { it.bit }.size)
    }

    @Test
    fun onlyImportedSamplesDependOnTheSelectedFileRevision() {
        assertEquals(0, soundBankId(0, 4))
        assertEquals(0, soundBankId(3, 1))
        assertEquals(-1, soundBankId(4, 2))
        assertEquals(-1, soundBankId(4, 3))
        assertEquals(0, soundBankId(Settings.SOUND_IMPORTED, 0))
        assertEquals(5, soundBankId(Settings.SOUND_IMPORTED, 5))
        assertEquals(6, soundBankId(Settings.SOUND_IMPORTED, 6))
    }

    @Test
    fun mixedChangesShowWhenEachGroupWillTakeEffect() {
        val before = KeyboardSettings()
        assertNull(applyHint(before, before))
        val draft = before.withInt(Settings.KEY_OPACITY, 85)
            .withInt(Settings.KEY_SWIPE_DISTANCE_DP, 34).withInt(Settings.KEY_KEY_CORNER, 16)
            .withInt(Settings.KEY_SYSTEM_CAPACITY, 80).withFlag(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SOURCE, true)
        val hint = requireNotNull(applyHint(before, draft))
        for (message in listOf("重新打开键盘", "下一次操作", "重启微信输入法", "写入或清理", "重新打开剪贴板")) {
            assertTrue(hint, message in hint)
        }
    }
}
