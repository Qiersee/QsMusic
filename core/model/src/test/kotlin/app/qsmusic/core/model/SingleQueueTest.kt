package app.qsmusic.core.model

import org.junit.Assert.*
import org.junit.Test

class SingleQueueTest {
    private val song = Track(Source.Local, "1", "Song", emptyList(), "", null, 60_000L)
    private val one = PlaybackState(track = song, queue = listOf(song), hasPrevious = true, hasNext = true)
    private val enabled = AppSettings(dimSingleTrack = true)

    @Test fun disabledByDefaultAndDoesNotChangeTheRealQueue() {
        assertFalse(one.singleTrackLocked(AppSettings()))
        assertSame(one, one.miniControls(AppSettings()))
        assertTrue(one.singleTrackLocked(enabled))
        assertFalse(one.miniControls(enabled).hasPrevious)
        assertFalse(one.miniControls(enabled).hasNext)
        assertTrue(one.hasPrevious && one.hasNext)
    }

    @Test fun countsEntriesNotDistinctIdsOrRemainingTracks() {
        val two = one.copy(index = 1, queue = listOf(song, song))
        assertFalse(two.singleTrackLocked(enabled))
        assertSame(two, two.miniControls(enabled))
        assertFalse(PlaybackState().singleTrackLocked(enabled))
    }
}
