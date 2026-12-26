package local.wetypemiuix

import kotlin.math.abs

internal data class SwipeCommand(val action: Int, val text: String = "")

internal class SwipeMap(bindings: Map<String, Int>, texts: Map<String, String>) {
    val byKey: Map<String, Map<SwipeStroke, SwipeCommand>>
    val hasHolds: Boolean

    init {
        val keys = mutableMapOf<String, MutableMap<SwipeStroke, SwipeCommand>>()
        var holds = false
        for ((slot, action) in bindings) {
            val stroke = SwipeStroke.entries.last { slot.startsWith(it.slot("")) }
            val key = slot.removePrefix(stroke.slot(""))
            val text = if (SwipeBindings.needsText(action)) texts[slot] ?: continue else ""
            keys.getOrPut(key) { mutableMapOf() }[stroke] = SwipeCommand(action, text)
            if (stroke.held) holds = true
        }
        byKey = keys
        hasHolds = holds
    }
}

internal enum class SwipeResult { Native, Pending, Claimed, Cancelled, Commit }

internal fun swipeTriggerPx(dp: Int, density: Float, slop: Float) = maxOf(dp * density, slop * 1.5f)

internal class SwipeTracker(
    private val commands: Map<SwipeStroke, SwipeCommand>,
    density: Float,
    private val slop: Float,
    downDp: Int,
    upDp: Int,
    private val holdMillis: Long,
) {
    val reserveHold = commands.keys.any { it.held }
    private val downThreshold = swipeTriggerPx(downDp, density, slop)
    private val upThreshold = swipeTriggerPx(upDp, density, slop)
    private val maxRebound = 6f * density
    private var finished = false
    private var claimed = false
    var stroke: SwipeStroke? = null
        private set
    val command: SwipeCommand? get() = stroke?.let(commands::get)
    val threshold: Float get() = if (stroke?.up == true) upThreshold else downThreshold

    fun update(
        deltaX: Float,
        deltaY: Float,
        elapsed: Long,
        released: Boolean,
        singlePointer: Boolean = true,
        cancelled: Boolean = false,
    ): SwipeResult {
        if (finished) return SwipeResult.Cancelled
        if (cancelled || !singlePointer) return finish(if (claimed || cancelled) SwipeResult.Cancelled else SwipeResult.Native)
        val dx = abs(deltaX)
        val dy = abs(deltaY)
        val held = reserveHold && elapsed >= holdMillis
        if (stroke == null) {
            if (dx <= slop && dy <= slop) {
                if (!released) return SwipeResult.Pending
                return finish(if (held) SwipeResult.Cancelled else SwipeResult.Native)
            }
            if (dy <= dx * 1.35f) return finish(SwipeResult.Native)
            val up = deltaY < 0f
            val direction = SwipeStroke.entries.first { it.held == held && it.up == up }
            if (direction !in commands) return finish(SwipeResult.Native)
            stroke = direction
        }
        val distance = if (stroke!!.up) -deltaY else deltaY
        if (claimed) {
            // Allow a small rebound on release, but a deliberate return cancels the entire gesture.
            val keepDistance = threshold - minOf(maxRebound, threshold * 0.25f)
            if (distance < keepDistance || dx >= distance) return finish(SwipeResult.Cancelled)
        } else {
            if (distance < -slop || dx > slop && dx >= distance) return finish(SwipeResult.Native)
            claimed = distance >= threshold && distance > dx * 1.35f
        }
        if (released) return finish(when {
            claimed -> SwipeResult.Commit
            stroke!!.held -> SwipeResult.Cancelled
            else -> SwipeResult.Native
        })
        return if (claimed) SwipeResult.Claimed else SwipeResult.Pending
    }

    private fun finish(result: SwipeResult): SwipeResult {
        finished = true
        return result
    }
}
