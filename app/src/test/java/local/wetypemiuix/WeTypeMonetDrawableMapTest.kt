package local.wetypemiuix

import local.wetypemiuix.hook.WeTypeVersion
import local.wetypemiuix.hook.monetDrawableKey
import local.wetypemiuix.hook.tintMonetFrostedStop
import local.wetypemiuix.hook.weTypeMonetDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WeTypeMonetDrawableMapTest {
    @Test
    fun referenceDrawablesIncludeCandidateAndBothLogoPalettes() {
        for (version in WeTypeVersion.entries) {
            val overrides = (0x7f080000..0x7f08ffff).map { weTypeMonetDrawable(version.monetDrawableKey(it)) }
                .filter { it != 0 }
            assertEquals(30, overrides.size)
            assertEquals(30, overrides.toSet().size)
        }
        assertEquals(R.drawable.wetype_monet_icon_candidate_tip_toast_show, weTypeMonetDrawable(0x7f08015e))
        assertEquals(R.drawable.wetype_monet_j8, weTypeMonetDrawable(0x7f080390))
        assertEquals(R.drawable.wetype_monet_j9, weTypeMonetDrawable(0x7f080391))
        assertNotEquals(weTypeMonetDrawable(0x7f0801c7), weTypeMonetDrawable(0x7f0801c8))
        assertEquals(0, weTypeMonetDrawable(0x7f080317))
    }

    @Test
    fun sameDrawableIdCanMeanDifferentKeysOrSurfaces() {
        fun icon(version: WeTypeVersion, id: Int) = weTypeMonetDrawable(version.monetDrawableKey(id))
        val old = WeTypeVersion.V402
        val current = WeTypeVersion.V405
        assertEquals(R.drawable.wetype_monet_icon_keys_capslock_dark, icon(old, 0x7f0801c3))
        assertEquals(R.drawable.wetype_monet_icon_keys_back, icon(current, 0x7f0801c3))
        assertEquals(R.drawable.wetype_monet_cs, icon(current, 0x7f0800a7))
        assertEquals(R.drawable.wetype_monet_icon_candidate_tip_toast_show, icon(current, 0x7f080161))
        assertEquals(R.drawable.wetype_monet_j8, icon(current, 0x7f080399))
        assertEquals(R.drawable.wetype_monet_j9, icon(current, 0x7f08039a))
        assertEquals(0, icon(current, 0x7f0800a5))
        assertEquals(0, icon(current, 0x7f080390))
        assertEquals(0x7f080387, current.monetDrawableKey(0x7f080390))
        assertEquals(0x7f080316, current.monetDrawableKey(0x7f080319))
        assertEquals(0x7f080319, old.monetDrawableKey(0x7f080319))
    }

    @Test
    fun frostedTintRetainsOpacityAndDistinctStops() {
        val warm = 0xff6d222b.toInt()
        val dim = tintMonetFrostedStop(0xb31f2227.toInt(), warm, night = true)
        val bright = tintMonetFrostedStop(0xe633353a.toInt(), warm, night = true)
        assertEquals(0xb3, dim ushr 24)
        assertEquals(0xe6, bright ushr 24)
        assertNotEquals(dim and 0xffffff, bright and 0xffffff)
        assertEquals(0xb3322228.toInt(), dim)
    }
}
