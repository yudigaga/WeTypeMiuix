package local.wetypemiuix

import local.wetypemiuix.hook.SwipeLabelLayout
import local.wetypemiuix.hook.swipeLabel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeTrackerTest {
    private fun tracker(
        strokes: List<SwipeStroke> = listOf(SwipeStroke.Down),
        down: Int = 28,
        up: Int = 44,
        density: Float = 1f,
        slop: Float = 8f,
    ) = SwipeTracker(strokes.associateWith { SwipeCommand(it.ordinal + 1) }, density, slop, down, up, 500L)

    @Test
    fun thresholdHonorsBothDistancesDensityAndTouchSlop() {
        for (dp in listOf(12, 28, 64)) {
            assertEquals(SwipeResult.Native, tracker(down = dp).update(0f, dp - 0.1f, 100, true))
            assertEquals(SwipeResult.Commit, tracker(down = dp).update(0f, dp.toFloat(), 100, true))
            val up = tracker(SwipeStroke.entries, up = dp, density = 2f)
            assertEquals(SwipeResult.Pending, up.update(0f, -2f * dp + 1f, 100, false))
            assertEquals(SwipeResult.Commit, up.update(0f, -2f * dp, 150, true))
            assertEquals(SwipeStroke.Up, up.stroke)
        }
        assertEquals(SwipeResult.Native, tracker(down = 12, slop = 10f).update(0f, 14.99f, 100, true))
    }

    @Test
    fun reboundCommitsOnceAndReturningCancelsPermanently() {
        val released = tracker()
        assertEquals(SwipeResult.Claimed, released.update(1f, 29f, 100, false))
        assertEquals(SwipeResult.Commit, released.update(1f, 27f, 145, true))
        assertEquals(SwipeResult.Cancelled, released.update(1f, 30f, 146, true))
        val returned = tracker(SwipeStroke.entries)
        assertEquals(SwipeResult.Claimed, returned.update(0f, -45f, 80, false))
        assertEquals(SwipeResult.Cancelled, returned.update(1f, -20f, 100, false))
        assertEquals(SwipeResult.Cancelled, returned.update(0f, 44f, 120, true))
        val sideways = tracker()
        assertEquals(SwipeResult.Claimed, sideways.update(0f, 28f, 50, false))
        assertEquals(SwipeResult.Cancelled, sideways.update(45f, 31f, 80, true))
    }

    @Test
    fun holdAppliesOnlyBeforeSignificantMovementAndNeverChangesAnActiveAction() {
        for (stroke in SwipeStroke.entries) {
            val tracker = tracker(SwipeStroke.entries)
            val time = if (stroke.held) 500L else 499L
            val sign = if (stroke.up) -1f else 1f
            assertEquals(SwipeResult.Pending, tracker.update(0f, sign * 3f, time - 40L, false))
            assertEquals(SwipeResult.Pending, tracker.update(0f, sign * 12f, time, false))
            assertEquals(SwipeResult.Commit, tracker.update(0f, sign * 50f, time + 250L, true))
            assertEquals(stroke, tracker.stroke)
            assertEquals(stroke.ordinal + 1, tracker.command?.action)
        }
        assertEquals(SwipeResult.Native, tracker(SwipeStroke.entries).update(0f, 2f, 150, true))
        assertEquals(SwipeResult.Cancelled, tracker(SwipeStroke.entries).update(0f, 2f, 550, true))
        assertEquals(SwipeResult.Cancelled, tracker(SwipeStroke.entries).update(0f, 12f, 550, true))
        assertFalse(tracker().reserveHold)
    }

    @Test
    fun unboundAndHorizontalPathsRemainNativeWhileInterruptedClaimsStayCancelled() {
        assertEquals(SwipeResult.Native, tracker(emptyList()).update(0f, 45f, 100, false))
        assertEquals(SwipeResult.Native, tracker().update(0f, -60f, 100, false))
        assertEquals(SwipeResult.Native, tracker().update(45f, 40f, 100, false))
        assertEquals(SwipeResult.Native, tracker().update(0f, 12f, 100, false, singlePointer = false))
        assertEquals(SwipeResult.Cancelled, tracker().update(0f, 45f, 100, true, cancelled = true))
        val interrupted = tracker(SwipeStroke.entries)
        assertEquals(SwipeResult.Claimed, interrupted.update(0f, 45f, 600, false))
        assertEquals(SwipeResult.Cancelled, interrupted.update(0f, 45f, 610, false, cancelled = true))
        assertEquals(SwipeResult.Cancelled, interrupted.update(0f, 45f, 620, true))
        val multi = tracker()
        multi.update(0f, 45f, 100, false)
        assertEquals(SwipeResult.Cancelled, multi.update(0f, 46f, 110, false, singlePointer = false))
        assertEquals(SwipeResult.Cancelled, multi.update(0f, 50f, 150, true))
    }

    @Test
    fun allFourLayoutsRetainEveryDirectionForAllSevenSchemes() {
        val bindings = buildMap {
            for (layout in SwipePreviewLayout.entries) {
                val schemes = if (layout.isDoublePin) SwipeDoublePinScheme.entries else listOf(null)
                for (scheme in schemes) {
                    for (key in layout.gestureRows(scheme).flatten()) {
                        for (stroke in SwipeStroke.entries) put(stroke.slot(key.id), SwipeBindings.LINE_END)
                    }
                }
            }
        }
        val encoded = SwipeBindings.encode(bindings)
        assertEquals(bindings, SwipeBindings.parse(encoded))
        val map = SwipeMap(bindings, emptyMap())
        assertTrue(map.hasHolds)
        assertEquals(bindings.size, map.byKey.size * 4)
        assertTrue(map.byKey.values.all { it.keys == SwipeStroke.entries.toSet() })
        val texts = bindings.keys.associateWith { "中".repeat(64) }
        assertNull(SwipeBindings.encodeTexts(texts))
        assertNull(KeyboardSettings().withSwipeAction("q", SwipeBindings.INSERT_TEXT, "🧡".repeat(65)))
        assertNull(KeyboardSettings().withSwipeAction("q", SwipeBindings.INSERT_SYMBOL, ""))
        assertThrows(IllegalArgumentException::class.java) {
            KeyboardSettings.fromJson(JSONObject().put(Settings.KEY_SWIPE_TEXTS, "a".repeat(SwipeBindings.MAX_TEXT_BYTES + 1)))
        }
    }

    @Test
    fun copyingASchemeReplacesOnlyTheDestinationLayoutAndTransfersPerKeyText() {
        val source = SwipeDoublePinScheme.Xiaohe
        val target = SwipeDoublePinScheme.Natural
        val all = SwipeStroke.entries
        var draft = KeyboardSettings().withSwipeBinding("dp26_5_q", SwipeBindings.LINE_START)
            .withSwipeBinding("q", SwipeBindings.REDO)
        draft = requireNotNull(draft.withSwipeAction("dp9_5_1", SwipeBindings.INSERT_TEXT, "旧"))
        for (stroke in all) {
            draft = requireNotNull(draft.withSwipeAction(stroke.slot("dp9_3_2"), SwipeBindings.INSERT_SYMBOL, "☆" + stroke.ordinal))
        }
        val next = requireNotNull(draft.copySwipeScheme(true, source, target))
        val map = SwipeMap(SwipeBindings.parse(next.swipeBindings), SwipeBindings.texts(next.swipeTexts))
        assertEquals(map.byKey["dp9_3_2"], map.byKey["dp9_5_2"])
        assertEquals("☆3", map.byKey["dp9_5_2"]?.get(SwipeStroke.HoldUp)?.text)
        assertNull(map.byKey["dp9_5_1"])
        assertEquals(SwipeBindings.LINE_START, map.byKey["dp26_5_q"]?.get(SwipeStroke.Down)?.action)
        assertEquals(SwipeBindings.REDO, map.byKey["q"]?.get(SwipeStroke.Down)?.action)
        assertEquals("旧", SwipeBindings.texts(draft.swipeTexts)["dp9_5_1"])
        assertEquals(next, KeyboardSettings.fromJson(next.toJson()))
    }

    @Test
    fun labelsReflectStrokeAndInvalidateAcrossSchemesStylesAndLayouts() {
        val settings = "q:1,u_q:7,hu_q:8"
        val actions = SwipeBindings.parse(settings)
        assertEquals("←", swipeLabel("q", false, actions, emptyMap()))
        assertEquals("复制·长贴", swipeLabel("q", true, actions, mapOf(8 to "贴")))
        assertNull(swipeLabel("w", true, actions, emptyMap()))
        val cached = SwipeLabelLayout("DoublePinQwerty", SwipeDoublePinScheme.Xiaohe, settings, "", 3f, 30f, false, 1, 0, 0)
        assertEquals(cached, cached.copy())
        assertNotEquals(cached, cached.copy(type = "DoublePinT9"))
        assertNotEquals(cached, cached.copy(scheme = SwipeDoublePinScheme.Natural))
        assertNotEquals(cached, cached.copy(labels = "自定义"))
        assertNotEquals(cached, cached.copy(color = 2))
        assertNotEquals(cached, cached.copy(night = true))
        assertNotEquals(cached, cached.copy(textSize = 37f))
        assertNotEquals(cached, cached.copy(offsetY = 6))
    }

    @Test
    fun lineOperationsRespectCrLfSurrogatesEmptyLinesAndFinalNewline() {
        fun remaining(text: String, cursor: Int): String {
            val line = requireNotNull(currentLine(text, cursor))
            return text.removeRange(line.removeStart, line.removeEnd)
        }
        assertEquals(SwipeLine(3, 6, 3, 8), currentLine("甲\r\n🙂乙\r\n丙", 5))
        assertEquals("甲\r\n丙", remaining("甲\r\n🙂乙\r\n丙", 5))
        assertEquals("乙", remaining("甲\r\n乙", 2))
        assertEquals("甲", remaining("甲\r\n乙", 3))
        assertEquals("甲", remaining("甲\n", 2))
        assertEquals("甲\n乙", remaining("甲\n\n乙", 2))
        assertEquals("", remaining("仅一行", 0))
        assertEquals("", remaining("", 0))
        assertNull(currentLine("abc", -1))
        assertNull(currentLine("abc", 4))
    }
}
