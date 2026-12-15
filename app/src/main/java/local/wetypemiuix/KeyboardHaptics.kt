package local.wetypemiuix

import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View

internal fun playKeyboardHaptic(
    view: View,
    mode: Int,
    duration: Int,
    amplitude: Int,
    release: Boolean = false,
    waveform: String = HapticWaveform.DEFAULT,
): Boolean {
    if (mode == 2) {
        val effect = if (release) HapticFeedbackConstants.KEYBOARD_RELEASE else HapticFeedbackConstants.KEYBOARD_PRESS
        view.performHapticFeedback(effect)
        return true
    }

    val pulseMillis = duration.coerceIn(1, 200).toLong()
    val intensity = amplitude.coerceIn(0, 255)
    if (mode != HapticWaveform.MODE && intensity == 0) return true

    val vibrator = view.context.getSystemService(Vibrator::class.java) ?: return false
    if (!vibrator.hasVibrator()) return false
    val effect = when (mode) {
        1 -> VibrationEffect.createOneShot(pulseMillis, intensity)
        3 -> if (Build.VERSION.SDK_INT >= 31 &&
            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
        ) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, intensity / 255f)
                .compose()
        } else {
            VibrationEffect.createOneShot(pulseMillis, intensity)
        }
        4 -> VibrationEffect.createWaveform(
            longArrayOf(pulseMillis, 12, pulseMillis), intArrayOf(intensity, 0, intensity / 2), -1,
        )
        HapticWaveform.MODE -> {
            val pulses = HapticWaveform.parse(waveform) ?: return false
            if (pulses.all { it.intensity == 0 }) return true
            VibrationEffect.createWaveform(
                pulses.map(HapticPulse::milliseconds).toLongArray(), pulses.map(HapticPulse::intensity).toIntArray(), -1,
            )
        }
        else -> return false
    }
    vibrate(vibrator, effect)
    return true
}

@Suppress("DEPRECATION")
private fun vibrate(vibrator: Vibrator, effect: VibrationEffect) {
    if (Build.VERSION.SDK_INT >= 33) {
        vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
    } else {
        vibrator.vibrate(effect, keyboardFeedbackAudioAttributes)
    }
}

internal val keyboardFeedbackAudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()
