package app.qsmusic.core.data.player

import org.junit.Assert.*
import org.junit.Test

class TrackFadeTest {
    @Test fun constantPowerAcrossBothSidesOfHandoff() {
        var last = 0f
        for (ms in 0L..4000L) {
            val fraction = fadeFraction(ms, 4000L)
            val a = TrackFade.gain(1f - fraction)
            val b = TrackFade.gain(fraction)
            assertTrue(b >= last)
            assertEquals(1f, a * a + b * b, 0.00001f)
            last = b
        }
        assertEquals(0f, TrackFade.gain(0f), 0f)
        assertEquals(1f, last, 0f)
        assertEquals(0.707107f, TrackFade.gain(0.5f), 0.00001f)
    }

    @Test fun metadataChangesAtActualAudibleMidpoint() {
        assertFalse(TrackFade.promote(1500, 3001))
        assertTrue(TrackFade.promote(1501, 3001))
        assertFalse(TrackFade.promote(1, 0))
    }

    @Test fun noPartialOrLateFade() {
        assertTrue(TrackFade.ready(4000, 4000, 6000, 5000))
        assertFalse(TrackFade.ready(4000, 4000, 6000, 4999))
        assertFalse(TrackFade.ready(4000, 4000, 4900, 6000))
        assertFalse(TrackFade.ready(1999, 4000, 9000, 9000))
        assertFalse(TrackFade.ready(4001, 4000, 9000, 9000))
        assertTrue(TrackFade.ready(2000, 4000, 9000, 3000))
    }

    @Test fun onlyAdjacentOrderedAlbumEntriesAreProtected() {
        assertFalse(TrackFade.eligible("qq:1", "qq:2", "qq:1", false))
        assertTrue(TrackFade.eligible("qq:1", "qq:2", "qq:1", true))
        assertTrue(TrackFade.eligible("local:1", "qq:2", "qq:1", false))
        assertFalse(TrackFade.eligible("qq:1", "qq:1", null, true))
        assertFalse(TrackFade.eligible("spotify:1", "qq:1", null, false))
        assertTrue(TrackFade.eligible("qishui:1", "netease:1", null, false))
    }
}
