package local.wetypemiuix

import local.wetypemiuix.hook.weTypeMonetDrawable
import local.wetypemiuix.hook.tintMonetFrostedStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WeTypeMonetDrawableMapTest {
    @Test
    fun referenceDrawablesIncludeCandidateAndBothLogoPalettes() {
        val overrides = (0x7f080000..0x7f08ffff).map(::weTypeMonetDrawable).filter { it != 0 }
        assertEquals(30, overrides.size)
        assertEquals(30, overrides.toSet().size)
        assertEquals(R.drawable.wetype_monet_icon_candidate_tip_toast_show, weTypeMonetDrawable(0x7f08015e))
        assertEquals(R.drawable.wetype_monet_j8, weTypeMonetDrawable(0x7f080390))
        assertEquals(R.drawable.wetype_monet_j9, weTypeMonetDrawable(0x7f080391))
        assertNotEquals(weTypeMonetDrawable(0x7f0801c7), weTypeMonetDrawable(0x7f0801c8))
        assertEquals(0, weTypeMonetDrawable(0x7f080317))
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
