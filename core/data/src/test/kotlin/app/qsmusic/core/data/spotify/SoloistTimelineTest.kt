package app.qsmusic.core.data.spotify

import org.junit.*
import org.junit.Assert.*

class SoloistTimelineTest {
    private val a = "a".repeat(22)
    private val b = "b".repeat(22)
    @After fun clear() { SoloistTimeline.clear() }

    @Test fun onlyNaturalMatchingTransitionIsConsumedOnce() {
        SoloistTimeline.update("spotify:$a", "spotify:$b", false)
        SoloistTimeline.transitioned("spotify:$b", false)
        assertFalse(SoloistTimeline.consume(a, b))
        SoloistTimeline.transitioned("spotify:$b", true)
        assertTrue(SoloistTimeline.consume(a, b))
        assertFalse(SoloistTimeline.consume(a, b))
    }
    @Test fun excludesRepeatSleepAndMixedSources() {
        for (key in listOf(null, "spotify:$a", "youtube:$b", "spotify:bad")) {
            SoloistTimeline.update("spotify:$a", key, false)
            assertNull(SoloistTimeline.next(a))
        }
        SoloistTimeline.update("spotify:$a", "spotify:$b", true)
        assertNull(SoloistTimeline.next(a))
    }
    @Test fun positionExpiresAndCannotCrossTracks() {
        val p = AudiblePosition(a, 500, 100)
        assertEquals(600L, p.now(200))
        assertTrue(p.valid(a, 200))
        assertFalse(p.valid(a, 2010))
        assertFalse(p.valid(b, 200))
    }
    @Test fun onlyReportsConfirmedLosslessDepth() {
        val out = SoloistSettings.Output(48000, 2, 32, "lossless", 24)
        assertEquals(24, out.depth)
        assertNull(out.copy(tier = "high").depth)
        assertNull(out.copy(sourceBits = 32).depth)
        assertNull(out.copy(sourceBits = 0).depth)
    }
}
