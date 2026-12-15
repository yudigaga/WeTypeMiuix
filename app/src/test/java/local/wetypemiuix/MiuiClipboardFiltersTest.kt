package local.wetypemiuix

import local.wetypemiuix.hook.clipboardIdentityIndex
import local.wetypemiuix.hook.projectClipboardRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.json.JSONObject

class MiuiClipboardFiltersTest {
    @Test
    fun linksAndAttachmentTypesHaveDistinctTabs() {
        val items = listOf(
            Entry(10, "笔记"), Entry(2, "口令"), Entry(3, "网址"),
            Entry(11, "截图"), Entry(12, "图文"), Entry(18, "文档"),
            Entry(21, "视频"), Entry(22, "TXT 附件"),
        )

        val rows = MiuiClipboardCategory.entries.map { category ->
            projectClipboardRows(items, category) { (it as Entry).type }.map { (it as Entry).label }
        }

        assertEquals(listOf(listOf("笔记", "口令"), listOf("截图", "图文"), listOf("文档", "视频", "TXT 附件"), listOf("网址")), rows)
    }

    @Test
    fun deletingAVisibleDuplicateResolvesTheExactRowInTheFullHistory() {
        val text = Entry(10, "文本")
        val firstImage = Entry(11, "同名图片")
        val file = Entry(18, "PDF")
        val secondImage = Entry(11, "同名图片")
        val source = mutableListOf(text, firstImage, file, secondImage)
        val visible = projectClipboardRows(source, MiuiClipboardCategory.Image) { (it as Entry).type }
        val selected = visible[1]

        assertSame(secondImage, source.removeAt(clipboardIdentityIndex(source, selected)))
        assertEquals(listOf(text, firstImage, file), source)
        assertEquals(-1, clipboardIdentityIndex(source, selected))
    }

    @Test
    fun selectedTabsRoundTripAndKeepAllAsTheFirstTab() {
        val key = Settings.KEY_MIUI_CLIPBOARD_FILTERS
        assertEquals(listOf(null) + MiuiClipboardCategory.entries, MiuiClipboardCategory.tabs(KeyboardSettings().int(key)))

        val settings = KeyboardSettings().withInt(key, MiuiClipboardCategory.Image.bit or MiuiClipboardCategory.Link.bit)
        val restored = KeyboardSettings.fromJson(settings.toJson())
        assertEquals(listOf(null, MiuiClipboardCategory.Image, MiuiClipboardCategory.Link), MiuiClipboardCategory.tabs(restored.int(key)))
        assertEquals(listOf<MiuiClipboardCategory?>(null), MiuiClipboardCategory.tabs(restored.withInt(key, 0).int(key)))
    }

    @Test
    fun olderSharedFilterIsInheritedButLaterEditsAreIndependent() {
        val system = Settings.KEY_MIUI_CLIPBOARD_FILTERS
        val weType = Settings.KEY_WETYPE_CLIPBOARD_FILTERS
        val originalMask = MiuiClipboardCategory.Image.bit or MiuiClipboardCategory.File.bit
        val imported = KeyboardSettings.fromJson(JSONObject().put(system, originalMask))
        assertEquals(originalMask, imported.int(system))
        assertEquals(originalMask, imported.int(weType))

        val customized = imported.withInt(system, 0).withFlag(Settings.KEY_MIUI_CLIPBOARD_HIDE_SEARCH, true)
        val restored = KeyboardSettings.fromJson(customized.toJson())
        assertEquals(0, restored.int(system))
        assertEquals(originalMask, restored.int(weType))
        assertEquals(true, restored.flag(Settings.KEY_MIUI_CLIPBOARD_HIDE_SEARCH))
        assertEquals(false, restored.flag(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SEARCH))
    }

    private data class Entry(val type: Int, val label: String)
}
