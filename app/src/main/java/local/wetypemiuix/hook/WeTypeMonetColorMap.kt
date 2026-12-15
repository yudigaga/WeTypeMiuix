package local.wetypemiuix.hook

internal enum class MonetToneRole(val systemId: Int) {
    PrimaryLight(android.R.color.system_primary_light),
    PrimaryDark(android.R.color.system_primary_dark),
    SecondaryContainerLight(android.R.color.system_secondary_container_light),
    SecondaryContainerDark(android.R.color.system_secondary_container_dark),
    SecondaryLight(android.R.color.system_secondary_light),
    SecondaryDark(android.R.color.system_secondary_dark),
    OnSurfaceLight(android.R.color.system_on_surface_light),
    OnSurfaceDark(android.R.color.system_on_surface_dark),
    SurfaceContainerLight(android.R.color.system_surface_container_light),
    SurfaceContainerDark(android.R.color.system_surface_container_dark),
    SurfaceContainerLowLight(android.R.color.system_surface_container_low_light),
    SurfaceContainerLowestLight(android.R.color.system_surface_container_lowest_light),
    SurfaceContainerHighDark(android.R.color.system_surface_container_high_dark),
    SurfaceContainerHighestDark(android.R.color.system_surface_container_highest_dark),
    Transparent(android.R.color.transparent),
}

// WeType 60201 IDs from the v27 overlay. Only White and ime_key_back_icon_color have night variants.
internal fun weTypeMonetColorRole(resourceId: Int, night: Boolean): MonetToneRole? = when (resourceId) {
    0x7f0600db, 0x7f0601d2 -> if (night) MonetToneRole.OnSurfaceDark else MonetToneRole.OnSurfaceLight

    // Emphasis colors
    0x7f060179 -> MonetToneRole.PrimaryDark
    0x7f06017a -> MonetToneRole.PrimaryLight
    0x7f060246 -> MonetToneRole.SecondaryLight
    0x7f0602d6 -> MonetToneRole.SecondaryDark
    0x7f0601f8, 0x7f060242, 0x7f060245, 0x7f06024a, 0x7f060250 -> MonetToneRole.SecondaryContainerLight
    0x7f060289, 0x7f0602d2, 0x7f0602d5, 0x7f0602da, 0x7f0602e0 -> MonetToneRole.SecondaryContainerDark

    // Foreground colors
    0x7f0601f4, 0x7f060209, 0x7f060221, 0x7f06022f, 0x7f060231, 0x7f060232,
    0x7f060233, 0x7f060234, 0x7f060235, 0x7f06024c, 0x7f060261 -> MonetToneRole.OnSurfaceLight
    0x7f060285, 0x7f06029c, 0x7f0602b4, 0x7f0602c2, 0x7f0602c4, 0x7f0602c5,
    0x7f0602c6, 0x7f0602c7, 0x7f0602c8, 0x7f0602dc, 0x7f0602f1 -> MonetToneRole.OnSurfaceDark

    // Surface elevations
    0x7f0601e1, 0x7f060204, 0x7f06021e, 0x7f060222, 0x7f060248, 0x7f060386,
    0x7f060388 -> MonetToneRole.SurfaceContainerLight
    0x7f060272, 0x7f060296, 0x7f0602b1, 0x7f0602b5, 0x7f0602d8, 0x7f06032f,
    0x7f060331 -> MonetToneRole.SurfaceContainerDark
    0x7f060237 -> MonetToneRole.SurfaceContainerLowLight
    0x7f060227, 0x7f060241, 0x7f060249, 0x7f06024b, 0x7f06025d -> MonetToneRole.SurfaceContainerLowestLight
    0x7f0602ca -> MonetToneRole.SurfaceContainerHighDark
    0x7f0602ba, 0x7f0602d1, 0x7f0602d9, 0x7f0602db, 0x7f0602ed -> MonetToneRole.SurfaceContainerHighestDark

    // Transparent layers
    0x7f0600d6, 0x7f060224, 0x7f06022b, 0x7f06022c, 0x7f060236, 0x7f060251,
    0x7f060253, 0x7f060257, 0x7f060259, 0x7f06025e, 0x7f060260, 0x7f060264,
    0x7f0602b7, 0x7f0602be, 0x7f0602bf, 0x7f0602c9, 0x7f0602e1, 0x7f0602e3,
    0x7f0602e7, 0x7f0602e9, 0x7f0602ee, 0x7f0602f0, 0x7f0602f4, 0x7f06031a,
    0x7f06031d, 0x7f060320, 0x7f060323, 0x7f060329, 0x7f06032c, 0x7f06034c,
    0x7f060371, 0x7f060374, 0x7f060377, 0x7f06037a, 0x7f060380, 0x7f060383,
    0x7f0603a3 -> MonetToneRole.Transparent

    else -> null
}

internal fun firstWeTypeMonetColor(resourceId: Int, reference: (Int) -> Int): Int? {
    var id = resourceId
    repeat(12) {
        if (!id.isWeTypeColorId()) return null
        if (weTypeMonetColorRole(id, false) != null) return id
        val next = reference(id)
        if (next == id) return null
        id = next
    }
    return null
}

internal fun Int.isWeTypeColorId(): Boolean = (this ushr 16) == 0x7f06
