package app.qsmusic.core.data.spotify

import org.junit.Assert.*
import org.junit.Test

class SoloistProgressTest {
    private val progress = SoloistProgress("new", 800).apply { resume(100) }

    @Test fun shortAndLongAudioQueuesUseTheSameClock() {
        assertEquals(4812L, heardPosition(5000, 200, 12, 8000))
        assertEquals(4500L, heardPosition(5000, 500, 0, 8000))
        assertEquals(4499L, heardPosition(5000, 501, 0, 8000))
        assertEquals(0L, heardPosition(1000, 3500, 0, 8000))
        assertEquals(8000L, heardPosition(8000, 0, 60, 8000))
    }

    @Test fun coldTimeoutFallsBackOnce() {
        assertNull(progress.fallback(9099))
        assertEquals(800L, progress.fallback(9100))
        assertNull(progress.fallback(9101, true))
    }
    @Test fun oldTrackCannotConfirmStart() {
        assertFalse(progress.sample("old", 100, 8000))
        assertEquals(800L, progress.fallback(9100))
    }
    @Test fun pauseAndResume() {
        progress.pause()
        assertNull(progress.fallback(90000, true))
        assertFalse(progress.sample("new", 900, 90001))
        progress.resume(91000)
        assertNull(progress.fallback(99999))
        assertEquals(800L, progress.fallback(100000))
    }
    @Test fun staleUpdatesDoNotExtendTimeout() {
        assertTrue(progress.sample("new", 1000, 500))
        assertFalse(progress.sample("new", 1000, 5500))
        assertEquals(1000L, progress.fallback(6500))
    }
    @Test fun disconnectUsesLastAudiblePosition() {
        val progress = SoloistProgress("new", 0).apply { resume(100) }
        assertTrue(progress.sample("new", 23000, 500))
        assertEquals(23000L, progress.fallback(600, true))
    }
    @Test fun seekRejectsOldPosition() {
        val progress = SoloistProgress("new", 0).apply { resume(100) }
        assertTrue(progress.sample("new", 22000, 500))
        progress.seek(900, 600)
        assertFalse(progress.sample("new", 22100, 700))
        assertTrue(progress.sample("new", 1000, 800))
        assertEquals(1000L, progress.fallback(6800))
    }
    @Test fun stoppedTrackNeverRestarts() {
        progress.close()
        progress.resume(5000)
        assertFalse(progress.sample("new", 700, 6000))
        assertNull(progress.fallback(7000, true))
    }

    @Test fun shortBackwardSeekIgnoresOldProgress() {
        progress.seek(10000, 600)
        assertFalse(progress.sample("new", 12700, 700))
        assertTrue(progress.sample("new", 10500, 1100))
    }

    @Test fun shortForwardSeekIgnoresOldProgress() {
        progress.seek(10000, 600)
        assertFalse(progress.sample("new", 7900, 700))
        assertTrue(progress.sample("new", 10200, 850))
    }

    @Test fun resumeWaitsForRestoredPositionAndUsesLatestSeek() {
        val p = SoloistProgress("new", 65000).apply { resume(0) }
        assertFalse(p.sample("new", 200, 700))
        p.pause()
        p.seek(30000, 1000)
        p.seek(54000, 1200)
        p.resume(30000)
        assertFalse(p.sample("new", 65000, 30100))
        assertTrue(p.sample("new", 54100, 30200))
    }
}
