package app.qsmusic.feature.player

import app.qsmusic.core.model.*
import org.junit.Assert.*
import org.junit.Test

class PlayerMotionTest {
    @Test fun dustSweepsOnceBeforeTheCoverDrops() {
        assertEquals(0f, inlineSweep(0f), .001f)
        assertEquals(.5f, inlineSweep(.38f), .001f)
        assertEquals(1f, inlineSweep(.76f), .001f)
        assertEquals(1f, inlineSweep(1f), .001f)
    }
    @Test fun pendingPlaybackKeepsPresentationWithoutAdvancingAudioTime() {
        for (requested in listOf(false, true)) {
            val waiting = PlaybackState(isBuffering = true, playRequested = requested, positionMs = 400)
            assertEquals(requested, waiting.transportPlaying)
            assertEquals(requested, waiting.copy(isBuffering = false).transportPlaying)
            assertEquals(400L, waiting.positionNow(5000))
            assertEquals(requested, waiting.copy(isPlaying = requested, isBuffering = false).transportPlaying)
            assertFalse(waiting.copy(playRequested = false).transportPlaying)
        }
    }

    @Test fun preferencesMigrateIndependently() {
        val old = PlayerStyle().encode().split('|').take(11).joinToString("|")
        val defaults = PlayerStyle.decode(old)
        assertTrue(defaults.showPlayingFrom && defaults.showLyricsSource && defaults.dimPlayerControls)
        for (mask in 0..7) {
            val style = defaults.copy(showPlayingFrom = mask and 1 != 0, showLyricsSource = mask and 2 != 0,
                dimPlayerControls = mask and 4 != 0)
            assertEquals(style, PlayerStyle.decode(style.encode()))
        }
    }

    @Test fun gesturesRespectDirectionAndCancellation() {
        assertEquals(0, swipeDirection(.02f, 3f))
        assertEquals(0, swipeDirection(.19f, .1f))
        assertEquals(0, swipeDirection(.4f, -2f))
        assertEquals(-1, swipeDirection(-.33f, 0f))
        assertEquals(1, swipeDirection(.09f, 2f))
    }

    @Test fun followActualQueueOrder() {
        val tracks = (0..2).map { Track(Source.Local, it.toString(), "T", emptyList(), "", null, 1000) }
        val state = PlaybackState(queue = tracks, index = 0, nextIndex = 2, hasNext = true)
        assertEquals(tracks[2], state.neighbor(-1))
        assertNull(state.neighbor(1))
        assertNull(state.copy(nextIndex = 0).neighbor(-1))
        assertNull(state.copy(nextIndex = 8).neighbor(-1))
    }
}
