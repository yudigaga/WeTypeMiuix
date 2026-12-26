package local.wetypemiuix

import com.miui.inputmethod.MiuiClipboardManager
import com.miui.inputmethod.ClipboardContentModel
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Proxy
import java.util.Base64
import local.wetypemiuix.hook.installMiuiClipboardRetention
import local.wetypemiuix.hook.installClipboardBatchRetentionHook
import local.wetypemiuix.hook.installClipboardRetentionWriteHook
import local.wetypemiuix.hook.refreshLocalClipboardTimes
import local.wetypemiuix.hook.rewriteWebpThumbnails
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MiuiClipboardRetentionTest {
    @Test
    fun localRetentionTimesStayUniqueAndPreserveRichContent() {
        val richContent = JSONArray().put(
            JSONObject().put("fileUri", "content://com.miui.phrase.input.provider/clipboard_file/7")
                .put("thumbImage", "image-data"),
        ).toString()
        val history = JSONArray()
            .put(JSONObject().put("content", richContent).put("time", 100L))
            .put(JSONObject().put("content", "remote").put("time", 200L).put("isAcrossDevices", true))
            .put(JSONObject().put("content", "local").put("time", 300L))

        val refreshed = JSONArray(refreshLocalClipboardTimes(history.toString(), 1_000L))

        assertEquals(999L, refreshed.getJSONObject(0).getLong("time"))
        assertEquals(200L, refreshed.getJSONObject(1).getLong("time"))
        assertEquals(998L, refreshed.getJSONObject(2).getLong("time"))
        assertEquals(richContent, refreshed.getJSONObject(0).getString("content"))
    }

    @Test
    fun webpThumbnailConversionKeepsTheFileUri() {
        val webp = byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0, 0, 0, 0, 'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte())
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
        val content = JSONArray().put(
            JSONObject().put("thumbImage", Base64.getEncoder().encodeToString(webp))
                .put("fileUri", "content://com.miui.phrase.input.provider/clipboard_file/8"),
        ).toString()

        val rewritten = JSONArray(rewriteWebpThumbnails(content) { source ->
            assertArrayEquals(webp, source)
            png
        }).getJSONObject(0)

        assertArrayEquals(png, Base64.getDecoder().decode(rewritten.getString("thumbImage")))
        assertEquals("content://com.miui.phrase.input.provider/clipboard_file/8", rewritten.getString("fileUri"))
    }

    @Test
    fun invalidAndNonWebpThumbnailsRemainUnchanged() {
        val invalid = JSONArray().put(JSONObject().put("thumbImage", "not-base64!")).toString()
        val png = JSONArray().put(
            JSONObject().put("thumbImage", Base64.getEncoder().encodeToString("PNG".encodeToByteArray())),
        ).toString()
        assertEquals(invalid, rewriteWebpThumbnails(invalid) { error("converter must not run") })
        assertEquals(png, rewriteWebpThumbnails(png) { error("converter must not run") })
        assertEquals("broken", rewriteWebpThumbnails("broken") { error("converter must not run") })
    }

    @Test
    fun providerWriteExpandsHistoryToTwoHundredEntries() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        val framework = framework(hooks)
        val method = RetentionWriter::class.java.getDeclaredMethod(
            "write", Any::class.java, Any::class.java, Any::class.java, String::class.java,
        )
        framework.installClipboardRetentionWriteHook(method)
        val history = JSONArray().apply {
            for (time in 205L downTo 1L) put(JSONObject().put("content", "old-$time").put("time", time))
        }.toString()
        var proceeds = 0
        val original = listOf<Any?>(null, null, ClipboardContentModel("new", 206L), history)
        val chain = proxy<XposedInterface.Chain> { name, arguments ->
            when (name) {
                "getExecutable" -> method
                "getThisObject" -> RetentionWriter()
                "getArgs" -> original
                "getArg" -> original[arguments.single() as Int]
                "proceed" -> {
                    proceeds++
                    if (arguments.isEmpty()) original else (arguments.single() as Array<*>).toList()
                }
                else -> error(name)
            }
        }

        val forwarded = hooks.getValue(method).intercept(chain)

        assertEquals(0, proceeds)
        val expanded = JSONArray(forwarded as String)
        assertEquals(200, expanded.length())
        assertEquals("new", expanded.getJSONObject(0).getString("content"))
        assertEquals("old-7", expanded.getJSONObject(199).getString("content"))
    }

    @Test
    fun customLimitAppliesToSuccessiveWritesAndSyncAfterReload() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        val framework = framework(hooks)
        val method = RetentionWriter::class.java.getDeclaredMethod(
            "write", Any::class.java, Any::class.java, Any::class.java, String::class.java,
        )
        var limit = 40
        framework.installClipboardRetentionWriteHook(method, capacity = { limit })
        var history = "[]"
        for (time in 1..81) {
            val args = listOf(null, null, ClipboardContentModel("text-$time", time.toLong()), history)
            val chain = proxy<XposedInterface.Chain> { name, arguments ->
                when (name) {
                    "getArg" -> args[arguments.single() as Int]
                    else -> error(name)
                }
            }
            history = hooks.getValue(method).intercept(chain) as String
        }
        assertEquals(40, JSONArray(history).length())
        assertEquals("text-42", JSONArray(history).getJSONObject(39).getString("content"))
        hooks.clear()
        framework(hooks).installClipboardBatchRetentionHook(requireNotNull(MiuiClipboardManager::class.java.classLoader)) { limit }
        limit = 20
        val batch = runBatchMerge(hooks, "tablet", true, listOf(ClipboardContentModel("tablet", 82)), history)
        assertEquals(20, batch.length())
        assertEquals("text-63", batch.getJSONObject(19).getString("content"))
        limit = 500
        val many = (83L..600L).map { ClipboardContentModel("tablet-$it", it) }
        val reloaded = runBatchMerge(hooks, "tablet", true, many, batch.toString())
        assertEquals(500, reloaded.length())
        assertEquals("tablet-600", reloaded.getJSONObject(0).getString("content"))
    }

    @Test
    fun syncingAnotherDeviceDoesNotTrimExistingHistoryToTwenty() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        framework(hooks).installClipboardBatchRetentionHook(requireNotNull(MiuiClipboardManager::class.java.classLoader))
        val history = JSONArray().apply {
            for (time in 1L..21L) put(ClipboardContentModel("local-$time", time).toJSONObject())
        }.toString()
        val incoming = listOf(ClipboardContentModel("remote-22", 22L))
        val first = runBatchMerge(hooks, "remote", true, incoming, history)
        assertEquals(22, first.length())
        assertEquals("remote-22", first.getJSONObject(0).getString("content"))
        assertEquals("local-1", first.getJSONObject(21).getString("content"))
        val second = runBatchMerge(hooks, "remote", true, listOf(ClipboardContentModel("remote-23", 23L)), first.toString())
        assertEquals(23, second.length())
        assertEquals("local-1", second.getJSONObject(22).getString("content"))
    }

    @Test
    fun batchMergeSharesTheCapacityAndKeepsNativeTemporaryItemFiltering() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        framework(hooks).installClipboardBatchRetentionHook(requireNotNull(MiuiClipboardManager::class.java.classLoader))
        val history = JSONArray().apply {
            for (time in 1L..205L) put(ClipboardContentModel("local-$time", time).toJSONObject())
        }.toString()
        val incoming = listOf(
            ClipboardContentModel("fresh-entry", 206L),
            ClipboardContentModel("remove-this-device", 207L, "remote", true),
            ClipboardContentModel("keep-other-device", 208L, "other", true),
            ClipboardContentModel("local-205", 209L),
        )
        val merged = runBatchMerge(hooks, "remote", false, incoming, history)
        val names = (0 until merged.length()).map { merged.getJSONObject(it).getString("content") }
        assertEquals(200, merged.length())
        assertEquals(listOf("local-205", "keep-other-device", "fresh-entry"), names.take(3))
        assertEquals(1, names.count { it == "local-205" })
        assertTrue("remove-this-device" !in names)
        assertEquals("local-8", names.last())
    }

    private fun runBatchMerge(
        hooks: Map<Executable, XposedInterface.Hooker>,
        device: String,
        keepTemporary: Boolean,
        incoming: List<ClipboardContentModel>,
        existing: String,
    ): JSONArray {
        val (method, hook) = hooks.entries.single()
        val args = listOf(device, keepTemporary, incoming, existing)
        val chain = proxy<XposedInterface.Chain> { name, arguments ->
            when (name) {
                "getExecutable" -> method
                "getArgs" -> args
                "getArg" -> args[arguments.single() as Int]
                "proceed" -> error("The native 20-entry merge must not run")
                else -> error(name)
            }
        }
        return JSONArray(hook.intercept(chain) as String)
    }

    @Test
    fun providerWriteRemovesOnlyOneDuplicateOfTheNewEntry() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        val framework = framework(hooks)
        val method = RetentionWriter::class.java.getDeclaredMethod(
            "write", Any::class.java, Any::class.java, Any::class.java, String::class.java,
        )
        framework.installClipboardRetentionWriteHook(method)
        val history = JSONArray()
            .put(JSONObject().put("content", "same").put("time", 3L))
            .put(JSONObject().put("content", "same").put("time", 2L))
            .put(JSONObject().put("content", "other").put("time", 1L))
            .toString()
        val original = listOf<Any?>(null, null, ClipboardContentModel("same", 4L), history)
        val chain = proxy<XposedInterface.Chain> { name, arguments ->
            when (name) {
                "getExecutable" -> method
                "getThisObject" -> RetentionWriter()
                "getArgs" -> original
                "getArg" -> original[arguments.single() as Int]
                "proceed" -> error("expanded write must replace the host method")
                else -> error(name)
            }
        }

        val expanded = JSONArray(hooks.getValue(method).intercept(chain) as String)

        assertEquals(3, expanded.length())
        assertEquals(2, (0 until expanded.length()).count { expanded.getJSONObject(it).getString("content") == "same" })
    }

    @Test
    fun providerWriteDoesNotRetryWhenTheHostThrows() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        val framework = framework(hooks)
        val method = RetentionWriter::class.java.getDeclaredMethod(
            "write", Any::class.java, Any::class.java, Any::class.java, String::class.java,
        )
        framework.installClipboardRetentionWriteHook(method)
        val original = listOf<Any?>(null, null, ClipboardContentModel("new", 2L), "broken")
        var proceeds = 0
        val chain = proxy<XposedInterface.Chain> { name, arguments ->
            when (name) {
                "getExecutable" -> method
                "getThisObject" -> RetentionWriter()
                "getArgs" -> original
                "getArg" -> original[arguments.single() as Int]
                "proceed" -> {
                    proceeds++
                    throw IllegalStateException("host failure")
                }
                else -> error(name)
            }
        }
        try {
            hooks.getValue(method).intercept(chain)
            fail("Host failure must propagate")
        } catch (expected: IllegalStateException) {
            assertEquals("host failure", expected.message)
        }
        assertEquals(1, proceeds)
    }

    @Test
    fun dynamicPhraseLoaderRegistersRetentionAndRichContentHooks() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        val framework = framework(hooks)

        framework.installMiuiClipboardRetention(
            requireNotNull(MiuiClipboardManager::class.java.classLoader),
            "com.tencent.wetype",
        )

        val names = hooks.keys.map(Executable::getName).toSet()
        assertEquals(
            setOf(
                "hasBooleanMetaData", "fromJSONObject", "toJSONObject", "isSupportUriItemFromClipboard",
                "recordClipboardData", "getNoExpiredClipboardData",
            ),
            names,
        )
        val expiry = hooks.entries.single { it.key.name == "getNoExpiredClipboardData" }
        MiuiClipboardManager.sIsCurrentImeSupportSuperClipboard = false
        val original = listOf<Any?>(null, "[]", 259_200_000L)
        val chain = proxy<XposedInterface.Chain> { method, arguments ->
            when (method) {
                "getExecutable" -> expiry.key
                "getThisObject" -> null
                "getArgs" -> original
                "getArg" -> original[arguments.single() as Int]
                "proceed" -> if (arguments.isEmpty()) original else (arguments.single() as Array<*>).toList()
                else -> error(method)
            }
        }
        val forwarded = expiry.value.intercept(chain) as List<*>
        assertEquals(0L, forwarded[2])
        assertTrue(MiuiClipboardManager.sIsCurrentImeSupportSuperClipboard)

        val manager = MiuiClipboardManager()
        MiuiClipboardManager.sIsCurrentImeSupportSuperClipboard = false
        manager.mIsSupportUriItemFromClipboard = false
        var recordProceeds = 0
        val record = hooks.entries.single { it.key.name == "recordClipboardData" }
        val recordChain = proxy<XposedInterface.Chain> { name, arguments ->
            when (name) {
                "getExecutable" -> record.key
                "getThisObject" -> manager
                "getArgs" -> listOf(null)
                "getArg" -> null
                "proceed" -> (++recordProceeds).let { Unit }
                else -> error(name)
            }
        }
        record.value.intercept(recordChain)
        assertEquals(1, recordProceeds)
        assertTrue(MiuiClipboardManager.sIsCurrentImeSupportSuperClipboard)
        assertTrue(manager.mIsSupportUriItemFromClipboard)
    }

    private fun framework(hooks: MutableMap<Executable, XposedInterface.Hooker>): XposedInterface =
        proxy { method, arguments ->
            when (method) {
                "hook" -> {
                    val target = arguments.single() as Executable
                    proxy<XposedInterface.HookBuilder> { builderMethod, builderArguments ->
                        check(builderMethod == "intercept") { builderMethod }
                        hooks[target] = builderArguments.single() as XposedInterface.Hooker
                        proxy<XposedInterface.HookHandle> { handleMethod, _ ->
                            when (handleMethod) {
                                "getExecutable" -> target
                                "unhook" -> Unit
                                else -> error(handleMethod)
                            }
                        }
                    }
                }
                "log" -> Unit
                else -> error(method)
            }
        }

    private class RetentionWriter {
        @Suppress("UNUSED_PARAMETER")
        fun write(first: Any?, second: Any?, third: Any?, history: String): String = history

        companion object {
            @JvmStatic
            @Suppress("UNUSED_PARAMETER")
            fun deleteAttachment(context: Context, content: String, database: SQLiteDatabase): Boolean = true
        }
    }

    private inline fun <reified T> proxy(crossinline dispatch: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, arguments ->
            dispatch(method.name, arguments ?: emptyArray())
        } as T
}
