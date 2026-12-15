package local.wetypemiuix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class MiuiClipboardSearchTest {
    @Test
    fun appSourceSurvivesSerializationAndIsAbsentFromUnattributedRows() {
        val source = MiuiClipboardSource("com.example.browser", "浏览器")
        assertEquals("浏览器", source.label)
        assertEquals("com.example.browser", source.copy(appName = null).label)
        val local = JSONObject().put(MiuiClipboardSource.JSON_KEY, source.toJson())
        assertEquals(source, MiuiClipboardSource.fromJson(JSONObject(local.toString())))
        assertNull(MiuiClipboardSource.fromJson(JSONObject().put("deviceName", "办公电脑")))
        assertNull(MiuiClipboardSource.fromJson(local.put("isAcrossDevices", true)))
        assertTrue(MiuiClipboardSearchQuery("未知").matchesSource(null))
    }

    @Test
    fun searchFindsSecondaryAttachmentsAndAppNamesOrPackages() {
        val names = miuiClipboardFileNames(
            """[{"uriFileName":"周报.docx"},{"uriFileName":"预览.PDF"},{"text":"正文，不是附件名"}]""",
        )
        val source = MiuiClipboardSource("com.example.browser", "浏览器")
        assertEquals(listOf("周报.docx", "预览.PDF"), names)
        assertTrue(names.any(MiuiClipboardSearchQuery("pdf")::matches))
        assertTrue(MiuiClipboardSearchQuery("浏览器").matchesSource(source))
        assertTrue(MiuiClipboardSearchQuery("BROWSER").matchesSource(source))
        assertFalse(names.any(MiuiClipboardSearchQuery("正文")::matches))
    }

    @Test
    fun searchNormalizesWidthAndFindsNonAdjacentTermsInOneField() {
        val report = "周报_最终版.PDF"
        assertTrue(MiuiClipboardSearchQuery("ＰＤＦ").matches(report))
        assertTrue(MiuiClipboardSearchQuery("ｐｄｆ　周报").matches(report))
        assertTrue(MiuiClipboardSearchQuery("周最版").matches(report))
        assertTrue(MiuiClipboardSearchQuery("weeklyreport").matches("Weekly-Report.pdf"))
        assertTrue(MiuiClipboardSearchQuery("微信输入法").matchesSource(MiuiClipboardSource("com.tencent.wetype", "微信 输入法")))
        assertFalse(MiuiClipboardSearchQuery("月报 PDF").matches(report))
        assertFalse(listOf("周报.docx", "清单.pdf").any(MiuiClipboardSearchQuery("周报 PDF")::matches))
        assertFalse(MiuiClipboardSearchQuery("__").matches("WeeklyReport.pdf"))
    }

    @Test
    fun missingAndMalformedMetadataDoNotBecomeFileNames() {
        assertEquals(emptyList<String>(), miuiClipboardFileNames("""[{"uriFileName":null},{"uriFileName":" "}]"""))
        assertEquals(emptyList<String>(), miuiClipboardFileNames("""[{"uriFileName":"""))
        assertEquals(emptyList<String>(), miuiClipboardFileNames("""[{"fileUri":"content://files/some-name"}]"""))
        assertEquals(listOf("包装.pdf"), miuiClipboardFileNames("""["{\"uriFileName\":\"包装.pdf\"}"]"""))
    }
}
