package app.qsmusic.feature.player

import org.junit.Assert.*
import org.junit.Test

class LyricPlaybackClockTest {
    @Test fun speedMatchesTransportBetweenSamplesAndDuringPendingSeek() {
        for (rate in listOf(0.88f, 1f, 1.12f)) {
            val state = app.qsmusic.core.model.PlaybackState(
                positionMs = 1000, sampledAt = 1000, isPlaying = true, playbackSpeed = rate,
            )
            val clock = LyricPlaybackClock()
            clock.update(1000, 1000, 1000, true, 30000, speed = rate)
            val expected = 1000L + Math.round(500f * rate)
            assertEquals(expected, state.positionNow(1500))
            assertEquals(1000L, state.positionNow(999))
            assertEquals(1000L, state.copy(isPlaying = false).positionNow(1500))
            assertEquals(1200L, state.copy(durationMs = 1200).positionNow(1500))
            clock.seek(10000, 1000)
            assertEquals(expected + 9000, clock.update(1500, 999, 1000, true, 30000, speed = rate))
        }
    }

    @Test fun jitterDoesNotReplayAnEarlierSyllable() {
        for (step in listOf(8L, 11L, 16L, 33L)) {
            val clock = LyricPlaybackClock()
            var previous = 0L
            for (t in 0L..8000L step step) {
                val jitter = if ((t / 250) % 2 == 0L) 0L else -145L
                val shown = clock.update(t, t, t + jitter, true, 12000)
                assertTrue(shown >= previous)
                assertTrue(shown - previous <= step * 1.25 + 1)
                previous = shown
            }
        }
    }

    @Test fun explicitSeekOverridesOldSamplesAndAllowsBackwardReplay() {
        val clock = LyricPlaybackClock()
        clock.update(1000, 1000, 15000, true, 30000)
        clock.seek(2000, 1100)
        assertEquals(2020L, clock.update(1120, 1000, 15120, true, 30000))
        assertEquals(2100L, clock.update(1200, 1200, 2100, true, 30000))
        clock.seek(25000, 1300)
        assertEquals(25000L, clock.update(1300, 1300, 2200, true, 30000))
        assertEquals(2200L, clock.update(2700, 2700, 2200, true, 30000))
    }

    @Test fun pauseAndRepeat() {
        val clock = LyricPlaybackClock()
        clock.update(0, 0, 18000, true, 20000)
        assertEquals(18000L, clock.update(10, 10, 17960, false, 20000))
        assertEquals(18000L, clock.update(210, 210, 17960, false, 20000))
        clock.update(230, 230, 18000, true, 20000)
        assertTrue(clock.update(250, 250, 0, true, 20000) >= 18000)
        assertEquals(260L, clock.update(510, 510, 260, true, 20000))
    }

    @Test fun repeatedTransportSamplesHoldTheFrameUntilAudioMoves() {
        val clock = LyricPlaybackClock()
        var previous = 0L
        for (t in 0L..3000L step 10L) {
            val sampled = t / 500 * 500
            val shown = clock.update(t, sampled, 5000 + t - sampled, true, 10000, 5000)
            assertTrue(shown >= previous)
            if (t >= 500) assertEquals(previous, shown)
            previous = shown
        }
        assertTrue(clock.update(3500, 3500, 6000, true, 10000, 6000) > previous)
    }

    @Test fun oneLateSampleDoesNotRewindEvenIfItLastsHalfASecond() {
        val clock = LyricPlaybackClock()
        clock.update(0, 0, 8000, true, 20000)
        for (t in 500L..990L step 10L) {
            assertEquals(8000 + t, clock.update(t, 500, 6000 + t, true, 20000, 6500))
        }
        assertEquals(9000L, clock.update(1000, 1000, 9000, true, 20000))
    }

}
