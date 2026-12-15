package local.wetypemiuix

import local.wetypemiuix.hook.MonetToneRole
import local.wetypemiuix.hook.miuiBottomMonetColors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MiuiBottomMonetTest {
    @Test
    fun bottomBarUsesKeyboardPaletteAndNativeIconOpacity() {
        val lightColors = mapOf(
            MonetToneRole.SurfaceContainerLight to 0xfff5ecee.toInt(),
            MonetToneRole.OnSurfaceLight to 0xff22191c.toInt(),
            MonetToneRole.PrimaryLight to 0xff944457.toInt(),
        )
        val light = miuiBottomMonetColors(false, 0x99000000.toInt(), 0x1e000000, lightColors::getValue)
        assertArrayEquals(arrayOf<Any>(true, 0xfff5ecee.toInt(), 0x9922191c.toInt(), 0x1e944457), light.arguments())

        val darkColors = mapOf(
            MonetToneRole.SurfaceContainerDark to 0xff231b1d.toInt(),
            MonetToneRole.OnSurfaceDark to 0xfff4e4e7.toInt(),
            MonetToneRole.PrimaryDark to 0xfff0a9ba.toInt(),
        )
        val dark = miuiBottomMonetColors(true, 0xccffffff.toInt(), 0x23ffffff, darkColors::getValue)
        assertEquals(0xff231b1d.toInt(), dark.surface)
        assertEquals(0xccf4e4e7.toInt(), dark.icon)
        assertEquals(0x23f0a9ba, dark.pressedIcon)
    }
}
