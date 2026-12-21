package app.qsmusic.core.data.player

import org.junit.Assert.*
import org.junit.Test

class WebPlaybackWakeTest {
    @Test fun onlyResumeAfterSustainedStall() {
        assertFalse(WebPlaybackWake.stalled(5000, 5000, 1800, 90000))
        assertTrue(WebPlaybackWake.stalled(5000, 5000, 2500, 90000))
        assertTrue(WebPlaybackWake.stalled(5000, 5000, 2500, 0))
    }

    @Test fun advancingAndFinishingAreNotStalls() {
        assertFalse(WebPlaybackWake.stalled(1000, 3500, 2500, 90000))
        assertFalse(WebPlaybackWake.stalled(88000, 1000, 2500, 90000))
        assertFalse(WebPlaybackWake.stalled(89400, 89400, 2500, 90000))
    }
}
