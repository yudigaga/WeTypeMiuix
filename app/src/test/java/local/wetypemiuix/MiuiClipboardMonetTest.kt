package local.wetypemiuix

import local.wetypemiuix.hook.MiuiClipboardMonetPalette
import local.wetypemiuix.hook.MonetToneRole
import local.wetypemiuix.hook.miuiClipboardMonetPalette
import org.junit.Assert.assertEquals
import org.junit.Test

class MiuiClipboardMonetTest {
    @Test
    fun clipboardUsesSeparateLightTonesForSurfacesAndActions() {
        assertEquals(
            MiuiClipboardMonetPalette(
                panel = MonetToneRole.SurfaceContainerLight.systemId,
                card = MonetToneRole.SurfaceContainerLowestLight.systemId,
                control = MonetToneRole.SurfaceContainerLowLight.systemId,
                selected = MonetToneRole.SecondaryContainerLight.systemId,
                text = MonetToneRole.OnSurfaceLight.systemId,
                secondaryText = MonetToneRole.SecondaryLight.systemId,
                accent = MonetToneRole.PrimaryLight.systemId,
            ),
            miuiClipboardMonetPalette(night = false, MonetToneRole::systemId),
        )
    }

    @Test
    fun everyClipboardRoleSwitchesToItsDarkCounterpart() {
        assertEquals(
            MiuiClipboardMonetPalette(
                panel = MonetToneRole.SurfaceContainerDark.systemId,
                card = MonetToneRole.SurfaceContainerHighestDark.systemId,
                control = MonetToneRole.SurfaceContainerHighDark.systemId,
                selected = MonetToneRole.SecondaryContainerDark.systemId,
                text = MonetToneRole.OnSurfaceDark.systemId,
                secondaryText = MonetToneRole.SecondaryDark.systemId,
                accent = MonetToneRole.PrimaryDark.systemId,
            ),
            miuiClipboardMonetPalette(night = true, MonetToneRole::systemId),
        )
    }
}
