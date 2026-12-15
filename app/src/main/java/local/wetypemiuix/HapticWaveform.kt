package local.wetypemiuix

internal data class HapticPulse(val milliseconds: Long, val intensity: Int)

internal object HapticWaveform {
    const val MODE = 5
    const val DEFAULT = "15:128, 12:0, 15:64"
    const val MAX_LENGTH = 80

    fun parse(value: String): List<HapticPulse>? {
        if (value.isBlank() || value.length > MAX_LENGTH) return null
        val entries = value.replace('，', ',').replace('：', ':').split(',')
        if (entries.size !in 1..8) return null
        val pulses = entries.map { entry ->
            val parts = entry.split(':', limit = 2)
            if (parts.size != 2) return null
            val duration = parts[0].trim().toLongOrNull() ?: return null
            val intensity = parts[1].trim().toIntOrNull() ?: return null
            if (duration !in 1L..200L || intensity !in 0..255) return null
            HapticPulse(duration, intensity)
        }
        return pulses.takeIf { it.sumOf(HapticPulse::milliseconds) <= 500L }
    }
}
