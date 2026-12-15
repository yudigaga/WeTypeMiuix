package local.wetypemiuix

import local.wetypemiuix.hook.shortcutBarSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutBarSlotTest {
    @Test fun fitsBetweenTheLogoAndTools() {
        assertEquals(43 until 249, shortcutBarSlot(12, 390, 40, 252, 3, 168))
    }

    @Test fun clampsTheSlotToTheVisibleCandidateArea() {
        assertEquals(23 until 287, shortcutBarSlot(20, 290, 0, 400, 3, 168))
    }

    @Test fun declinesTheSlotWhenTheToolsLeaveTooLittleRoom() {
        assertNull(shortcutBarSlot(0, 280, 42, 160, 3, 168))
    }
}
