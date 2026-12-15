package local.wetypemiuix

import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import kotlin.math.roundToInt
import local.wetypemiuix.hook.MonetToneRole

internal data class KeyPalette(
    val surface: Int,
    val label: Int,
    val border: Int,
    val pressOverlay: Int,
    val shadow: Int,
    val candidate: Int,
)

internal fun keyboardBackdrop(night: Boolean): Int = if (night) 0xff1a1d22.toInt() else 0xfff8f9fb.toInt()

internal data class KeyboardMonetPalette(
    val backdrop: Int,
    val keys: KeyPalette,
    val functionKeySurface: Int,
    val candidateLabel: Int,
)

internal fun keyboardMonetPalette(context: Context, night: Boolean): KeyboardMonetPalette {
    fun tone(light: MonetToneRole, dark: MonetToneRole) = monetToneColor(context.resources, if (night) dark else light)
    val backdrop = tone(MonetToneRole.SurfaceContainerLight, MonetToneRole.SurfaceContainerDark)
    val key = tone(MonetToneRole.SurfaceContainerLowestLight, MonetToneRole.SurfaceContainerHighestDark)
    val function = tone(MonetToneRole.SecondaryContainerLight, MonetToneRole.SecondaryContainerDark)
    val text = tone(MonetToneRole.OnSurfaceLight, MonetToneRole.OnSurfaceDark)
    val pressed = tone(MonetToneRole.SurfaceContainerLowLight, MonetToneRole.SurfaceContainerHighDark)
    return KeyboardMonetPalette(
        backdrop = backdrop,
        keys = KeyPalette(key, text, blend(key, text, 0.16f), pressed, 0x24000000, function),
        functionKeySurface = function,
        candidateLabel = text,
    )
}

@Suppress("DEPRECATION")
internal fun monetToneColor(resources: Resources, role: MonetToneRole): Int {
    if (role == MonetToneRole.Transparent) return Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 34) {
        try {
            // WeType's MMResources forwards this overload to the original platform resources.
            return resources.getColor(role.systemId)
        } catch (_: Resources.NotFoundException) {
            // Use the earlier system tonal palette when named surface roles are unavailable.
        }
    }
    val (tonalId, fallback) = when (role) {
        MonetToneRole.PrimaryLight -> android.R.color.system_accent1_600 to 0xff475e9b
        MonetToneRole.PrimaryDark -> android.R.color.system_accent1_200 to 0xffaebffc
        MonetToneRole.SecondaryContainerLight -> android.R.color.system_accent2_100 to 0xffdfe5f5
        MonetToneRole.SecondaryContainerDark -> android.R.color.system_accent2_700 to 0xff424d69
        MonetToneRole.SecondaryLight -> android.R.color.system_accent2_600 to 0xff535e79
        MonetToneRole.SecondaryDark -> android.R.color.system_accent2_200 to 0xffbbc7ea
        MonetToneRole.OnSurfaceLight -> android.R.color.system_neutral1_900 to 0xff1c202a
        MonetToneRole.OnSurfaceDark -> android.R.color.system_neutral1_100 to 0xffe6e9f4
        MonetToneRole.SurfaceContainerLight -> android.R.color.system_neutral2_100 to 0xffeeeef5
        MonetToneRole.SurfaceContainerDark -> android.R.color.system_neutral2_900 to 0xff242630
        MonetToneRole.SurfaceContainerLowLight -> android.R.color.system_neutral1_50 to 0xfff3f4fa
        MonetToneRole.SurfaceContainerLowestLight -> android.R.color.system_neutral1_0 to 0xffffffff
        MonetToneRole.SurfaceContainerHighDark -> android.R.color.system_neutral2_800 to 0xff30333e
        MonetToneRole.SurfaceContainerHighestDark -> android.R.color.system_neutral2_700 to 0xff353845
        MonetToneRole.Transparent -> return Color.TRANSPARENT
    }
    if (Build.VERSION.SDK_INT >= 31) {
        try {
            return resources.getColor(tonalId)
        } catch (_: Resources.NotFoundException) {
            // Some builds may omit dynamic colors altogether.
        }
    }
    return fallback.toInt()
}

internal fun keyboardPalette(theme: Int, night: Boolean, customColor: Int): KeyPalette {
    val backdrop = keyboardBackdrop(night)
    val surface = when (theme) {
        1 -> if (night) 0xff173e34.toInt() else 0xffd8f1e8.toInt()
        2 -> if (night) 0xff25364e.toInt() else 0xffdbebfc.toInt()
        3 -> if (night) 0xff51343f.toInt() else 0xfff9e4e8.toInt()
        else -> customColor
    }
    val apparentSurface = blend(backdrop, surface, Color.alpha(surface) / 255f)
    val label = if (Color.luminance(apparentSurface) > 0.179f) 0xff101417.toInt() else 0xfff7fafc.toInt()
    return KeyPalette(
        surface = surface,
        label = label,
        border = blend(apparentSurface, label, 0.24f),
        pressOverlay = (label and 0x00ffffff) or 0x22000000,
        shadow = (blend(apparentSurface, Color.BLACK, 0.5f) and 0x00ffffff) or 0x55000000,
        candidate = blend(backdrop, apparentSurface, if (night) 0.36f else 0.28f),
    )
}

private fun blend(background: Int, foreground: Int, amount: Float): Int {
    fun channel(base: Int, accent: Int) = (base + (accent - base) * amount).roundToInt()
    return Color.rgb(
        channel(Color.red(background), Color.red(foreground)),
        channel(Color.green(background), Color.green(foreground)),
        channel(Color.blue(background), Color.blue(foreground)),
    )
}
