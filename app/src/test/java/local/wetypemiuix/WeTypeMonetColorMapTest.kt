package local.wetypemiuix

import local.wetypemiuix.hook.MonetToneRole
import local.wetypemiuix.hook.firstWeTypeMonetColor
import local.wetypemiuix.hook.weTypeMonetColorRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeTypeMonetColorMapTest {
    @Test
    fun v27Maps101ColorsWithTwoNightOverrides() {
        val hostColors = 0x7f060000..0x7f06ffff
        assertEquals(101, hostColors.count { weTypeMonetColorRole(it, night = false) != null })
        assertEquals(101, hostColors.count { weTypeMonetColorRole(it, night = true) != null })
        assertEquals(listOf(0x7f0600db, 0x7f0601d2), hostColors.filter {
            weTypeMonetColorRole(it, night = false) != weTypeMonetColorRole(it, night = true)
        })
        for (textColor in listOf(0x7f0600db, 0x7f0601d2)) {
            assertEquals(MonetToneRole.OnSurfaceLight, weTypeMonetColorRole(textColor, night = false))
            assertEquals(MonetToneRole.OnSurfaceDark, weTypeMonetColorRole(textColor, night = true))
        }
    }

    @Test
    fun stockLightAndDarkResourcesKeepTheirOwnRoles() {
        val expected = mapOf(
            0x7f060179 to MonetToneRole.PrimaryDark,
            0x7f06017a to MonetToneRole.PrimaryLight,
            0x7f0601e1 to MonetToneRole.SurfaceContainerLight,
            0x7f060227 to MonetToneRole.SurfaceContainerLowestLight,
            0x7f060237 to MonetToneRole.SurfaceContainerLowLight,
            0x7f060246 to MonetToneRole.SecondaryLight,
            0x7f060272 to MonetToneRole.SurfaceContainerDark,
            0x7f0602ba to MonetToneRole.SurfaceContainerHighestDark,
            0x7f0602ca to MonetToneRole.SurfaceContainerHighDark,
            0x7f0602d6 to MonetToneRole.SecondaryDark,
        )
        expected.forEach { (id, role) ->
            assertEquals(role, weTypeMonetColorRole(id, night = false))
            assertEquals(role, weTypeMonetColorRole(id, night = true))
        }
    }

    @Test
    fun aliasesCanUseDistinctRolesAndUnmappedColorsStayUnmapped() {
        // Stock aliases fa and gh both reference h0. v27 gives them separate roles.
        assertEquals(MonetToneRole.SecondaryContainerLight, weTypeMonetColorRole(0x7f0601f8, night = false))
        assertEquals(MonetToneRole.Transparent, weTypeMonetColorRole(0x7f060224, night = false))
        assertEquals(MonetToneRole.SurfaceContainerLowLight, weTypeMonetColorRole(0x7f060237, night = false))
        assertEquals(MonetToneRole.SecondaryContainerDark, weTypeMonetColorRole(0x7f060289, night = true))
        assertEquals(MonetToneRole.Transparent, weTypeMonetColorRole(0x7f0602b7, night = true))
        assertNull(weTypeMonetColorRole(0x7f060000, night = false))
        assertNull(weTypeMonetColorRole(android.R.color.system_primary_light, night = true))
    }

    @Test
    fun resourceResolutionStopsAtTheFirstMappedReference() {
        val references = mapOf(
            0x7f060284 to 0x7f0601f8,
            0x7f0601f8 to 0x7f060237,
            0x7f060224 to 0x7f060237,
            0x7f060380 to 0x7f060227,
            0x7f060001 to 0x7f060002,
            0x7f060002 to 0x7f060001,
        )
        val reference: (Int) -> Int = { references[it] ?: 0 }
        assertEquals(0x7f0601f8, firstWeTypeMonetColor(0x7f060284, reference))
        assertEquals(0x7f060224, firstWeTypeMonetColor(0x7f060224, reference))
        assertEquals(0x7f060380, firstWeTypeMonetColor(0x7f060380, reference))
        assertNull(firstWeTypeMonetColor(0x7f060001, reference))
        assertNull(firstWeTypeMonetColor(android.R.color.system_primary_light, reference))
    }
}
