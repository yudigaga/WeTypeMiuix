package local.wetypemiuix.hook

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable

internal data class MiuiClipboardMonetPalette(
    val panel: Int,
    val card: Int,
    val control: Int,
    val selected: Int,
    val text: Int,
    val secondaryText: Int,
    val accent: Int,
) {
    val cardTint by lazy {
        ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(selected, selected, card),
        )
    }
    fun tabBackground(radius: Float) = StateListDrawable().apply {
        fun accentSurface() = GradientDrawable().apply {
            cornerRadius = radius
            setColor(selected)
        }
        addState(intArrayOf(android.R.attr.state_selected), accentSurface())
        addState(intArrayOf(android.R.attr.state_pressed), accentSurface())
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }
    val tabText by lazy {
        ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
            intArrayOf(text, secondaryText),
        )
    }
}

internal fun miuiClipboardMonetPalette(night: Boolean, color: (MonetToneRole) -> Int): MiuiClipboardMonetPalette {
    fun tone(light: MonetToneRole, dark: MonetToneRole) = color(if (night) dark else light)
    return MiuiClipboardMonetPalette(
        panel = tone(MonetToneRole.SurfaceContainerLight, MonetToneRole.SurfaceContainerDark),
        card = tone(MonetToneRole.SurfaceContainerLowestLight, MonetToneRole.SurfaceContainerHighestDark),
        control = tone(MonetToneRole.SurfaceContainerLowLight, MonetToneRole.SurfaceContainerHighDark),
        selected = tone(MonetToneRole.SecondaryContainerLight, MonetToneRole.SecondaryContainerDark),
        text = tone(MonetToneRole.OnSurfaceLight, MonetToneRole.OnSurfaceDark),
        secondaryText = tone(MonetToneRole.SecondaryLight, MonetToneRole.SecondaryDark),
        accent = tone(MonetToneRole.PrimaryLight, MonetToneRole.PrimaryDark),
    )
}
