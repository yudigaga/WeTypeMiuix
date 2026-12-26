package local.wetypemiuix

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import local.wetypemiuix.hook.ClipboardEntry
import local.wetypemiuix.hook.ClipboardMarks
import local.wetypemiuix.hook.ClipboardResults
import local.wetypemiuix.hook.ClipboardSelection
import local.wetypemiuix.hook.WeTypeAttachmentPreview
import local.wetypemiuix.hook.WeTypeClipboardAttachment
import local.wetypemiuix.hook.removeClipboardEntry
import local.wetypemiuix.hook.clipboardStorageBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardActionsTest {
    private val browser = MiuiClipboardSource("com.example.web", "浏览器")
    private fun text(value: String, time: Long, source: MiuiClipboardSource? = null) =
        ClipboardEntry(Any(), MiuiClipboardCategory.Text, value, time, source, time.toString())

    private fun file(time: Long, vararg files: ClipboardFile, synced: Boolean = false) =
        ClipboardEntry(Any(), MiuiClipboardCategory.File, files.first().name, time, null, "", files.toList(), synced = synced)

    @Test
    fun attachmentArrivalReplaysTheActiveSearchWithoutMatchingRawUris() {
        val reports = file(3, ClipboardFile("图.png", "content://private/path", 10), ClipboardFile("周报_最终版.PDF", null, null))
        val note = text("会议纪要 １２３", 1, browser)
        val url = ClipboardEntry(Any(), MiuiClipboardCategory.Link, "https://host.example/page", 2, null, "2")
        val search = ClipboardResults()
        search.replace(listOf(note, url))
        search.search("纪要123")
        assertEquals(listOf(note), search.visible)
        search.search("host.example")
        assertEquals(listOf(url), search.visible)
        search.search("浏览器")
        assertEquals(listOf(note), search.visible)
        search.search("example.web")
        assertEquals(listOf(note), search.visible)
        search.search("周报 ｐｄｆ")
        assertTrue(search.visible.isEmpty())
        search.replace(listOf(reports, url, note))
        assertEquals(listOf(reports), search.visible)
        search.search("private")
        assertTrue(search.visible.isEmpty())
        search.search("")
        assertEquals(listOf(reports, url, note), search.visible)
    }

    @Test
    fun mixedHistoryKeepsTheCurrentSearchWhenMoreAttachmentsArrive() {
        val documents = (1L..100L).map { file(it, ClipboardFile("计划_$it.PDF", "content://doc/$it", it)) }
        val notes = (101L..200L).map { text("采购清单 $it", it, browser) }
        val search = ClipboardResults()
        search.replace(notes)
        search.search("计划 ｐｄｆ")
        assertTrue(search.visible.isEmpty())
        search.replace(notes + documents)
        assertEquals(documents, search.visible)
        search.search("采购清单")
        assertEquals(notes, search.visible)
        search.search("com.example.web")
        assertEquals(notes, search.visible)
        search.search("")
        assertEquals(200, search.visible.size)
    }

    @Test
    fun multiSelectPreservesSelectionOrderAndCleansOnlyTheOutput() {
        val one = text("  一\n  \n二  ", 1)
        val two = text("三\r\n\r\n四", 2)
        val selection = ClipboardSelection()
        selection.toggle(two)
        selection.toggle(one)
        assertEquals("三\r\n\r\n四\n  一\n  \n二  ", selection.text())
        assertEquals("三\n四\n  一\n二  ", selection.text(stripBlankLines = true))
        assertEquals("  一\n  \n二  ", one.title)
        selection.toggle(two)
        selection.toggle(two)
        assertEquals(1, selection.order(one))
        assertEquals(2, selection.order(two))
        selection.toggle(file(3, ClipboardFile("图.png", null, 10)))
        assertNull(selection.text())
    }

    @Test
    fun deletionResolvesLiveIdentityAfterInsertionAndKeepsFailedRowsSelected() {
        val sameTitle = text("相同", 1)
        val selected = text("相同", 2)
        val missing = text("已失效", 3)
        val attachment = WeTypeClipboardAttachment(
            Any(), MiuiClipboardCategory.File, "借用.pdf", listOf("借用.pdf"), null, 4, null,
            WeTypeAttachmentPreview("application/pdf", 9, null, null),
        )
        val borrowed = ClipboardEntry(Any(), attachment.category, attachment.title, 4, null, "m", attachment = attachment)
        val selection = ClipboardSelection()
        val live = mutableListOf(sameTitle.record, selected.record, borrowed.record)
        selection.toggle(selected)
        selection.toggle(missing)
        selection.toggle(borrowed)
        val incoming = Any()
        live.add(0, incoming)
        selection.confirming = true
        val removed = selection.deleteConfirmed { row ->
            removeClipboardEntry(row, { live }) { current -> live.removeAt(current) === row.record }
        }
        assertEquals(listOf(selected), removed)
        assertEquals(listOf(incoming, sameTitle.record, borrowed.record), live)
        assertEquals(listOf(missing, borrowed), selection.selected)
        assertFalse(removeClipboardEntry(sameTitle, { live }) { true })
        assertFalse(removeClipboardEntry(missing, { live }) { error("stale record") })
    }

    @Test
    fun deletionRequiresFreshConfirmationAfterCancelOrSelectionChange() {
        val selection = ClipboardSelection()
        selection.toggle(text("一", 1))
        selection.confirming = true
        selection.confirming = false
        assertTrue(selection.deleteConfirmed { error("cancelled") }.isEmpty())
        selection.confirming = true
        selection.toggle(text("二", 2))
        assertTrue(selection.deleteConfirmed { error("selection changed") }.isEmpty())
        assertEquals(2, selection.selected.size)
    }

    @Test
    fun storageTotalsDeduplicateLocalUrisAndDistinguishUnknownSizes() {
        val files = miuiClipboardFiles("""[{"uriFileName":"报告.pdf","fileUri":"content://local/1","dataSize":100},{"uriFileName":"图.png","fileUri":"content://local/2","dataSize":25}]""")
        val rows = listOf(file(1, *files.toTypedArray()), file(2, files[0]), file(3, ClipboardFile("远端", null, 70), synced = true))
        assertEquals(125L to false, clipboardStorageBytes(rows))
        assertEquals(125L to true, clipboardStorageBytes(rows + file(4, ClipboardFile("未知", null, null))))
        assertNotEquals(file(1, files[0]).key, file(1, files[0].copy(uri = "content://local/2")).key)
    }

    @Test
    fun pinsAndFavoritesSurviveReloadAndCombineWithPackageFiltering() {
        val data = mutableMapOf<String, Any>()
        val prefs = preferences(data)
        val first = text("原文内容", 1, browser)
        val second = text("原文内容", 2, browser.copy(packageName = "com.other.web"))
        val third = text("本机", 3)
        val rows = listOf(first, second, third)
        ClipboardMarks(prefs).apply {
            toggle(listOf(second), pin = true)
            toggle(listOf(first, second), pin = false)
        }
        assertFalse(data.toString().contains("原文内容"))
        val marks = ClipboardMarks(prefs)
        assertTrue(marks.favorite(text("原文内容", 1, browser)))
        assertFalse(marks.favorite(text("编辑后", 1, browser)))
        assertSame(second, marks.project(rows).first())
        assertSame(first, rows.first())
        marks.onlyFavorites = true
        assertEquals(listOf(second, first), marks.project(rows))
        marks.sourcePackage = browser.packageName
        assertEquals(listOf(first), marks.project(rows))
        marks.sourcePackage = ""
        assertTrue(marks.project(rows).isEmpty())
        marks.onlyFavorites = false
        assertEquals(listOf(third), marks.project(rows))
        marks.deleted(listOf(second))
        val restored = ClipboardMarks(prefs)
        assertFalse(restored.pinned(second))
        assertFalse(restored.favorite(second))
        assertTrue(restored.favorite(first))
    }

    private fun preferences(data: MutableMap<String, Any>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader, arrayOf(SharedPreferences.Editor::class.java),
        ) { receiver, method, args ->
            when (method.name) {
                "putStringSet" -> receiver.also { data[args[0] as String] = args[1] }
                "apply" -> null
                else -> error(method.name)
            }
        }
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "edit" -> editor
                "getStringSet" -> data[args[0] as String] ?: args[1]
                else -> error(method.name)
            }
        } as SharedPreferences
    }
}
