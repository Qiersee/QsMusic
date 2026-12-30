package app.qsmusic.navigation

import org.junit.Assert.*
import org.junit.Test

class PagePushGateTest {
    @Test fun outgoingScreenCannotPushOrInitializeTheSamePageTwice() {
        val gate = PagePushGate()
        var id = "settings"
        var pushed = 0
        repeat(3) {
            if (!gate.duplicate(id, "settings/font")) {
                pushed++
                id = "font$pushed"
                gate.committed(id, "settings/font")
            }
        }
        assertEquals(1, pushed)
        assertFalse(gate.duplicate("settings", "settings/font"))
    }

    @Test fun fullArgumentsAndEntryIdentityMatter() {
        val gate = PagePushGate()
        gate.committed("first", "album/1?source=local")
        assertTrue(gate.duplicate("first", "album/1?source=local"))
        assertFalse(gate.duplicate("first", "album/2?source=local"))
        assertFalse(gate.duplicate("first", "album/1?source=other"))
        assertFalse(gate.duplicate("library", "album/1?source=local"))
        assertFalse(gate.duplicate(null, "album/1?source=local"))
    }
}
