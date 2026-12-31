package app.qsmusic.core.data

import app.qsmusic.core.data.artist.SongInfo
import app.qsmusic.core.data.artist.matchesEdition
import app.qsmusic.core.data.player.overlayDelay
import app.qsmusic.core.data.player.overlayPosition
import app.qsmusic.core.model.*
import org.junit.Assert.*
import org.junit.Test

class SongInfoTest {
    private val original = Track(Source.Local, "23", "Echo", listOf(Artist("", "Q")), "River", null, 150_000)
    private val match = original.copy(source = Source.Netease, id = "42")
    private val album = Album(Source.Netease, "2", "River", null, match.artists,
        1704038400000L, description = "Notes")

    @Test fun metadataRequiresSameRecording() {
        assertTrue(original.matchesEdition(match))
        assertFalse(original.matchesEdition(match.copy(album = "Tour")))
        assertFalse(original.matchesEdition(match.copy(title = "Echo (Live)")))
        assertFalse(original.matchesEdition(match.copy(artists = listOf(Artist("1", "Z")))))
        assertFalse(original.matchesEdition(match.copy(durationMs = 160_000)))
    }

    @Test fun catalogCanFillGapsButCannotReplaceKnownYearOrAlbum() {
        val initial = SongInfo("River", "Q")
        val filled = initial.withAlbum(album)
        assertEquals(2024, filled.year)
        assertEquals("Notes", filled.description)
        assertEquals(setOf(Source.Netease), filled.sources)
        assertEquals(initial, initial.withAlbum(album.copy(name = "Other")))
        assertEquals(initial.copy(year = 2000), initial.copy(year = 2000).withAlbum(album))
        assertEquals("Notes", filled.withAlbum(album.copy(description = "Other")).description)
    }

    @Test fun gapsUseAudioTimeAndPlaybackRate() {
        assertEquals(150L, overlayDelay(350, 650, 2f))
        assertEquals(600L, overlayDelay(350, 650, .5f))
        assertEquals(1L, overlayDelay(350, 351, 2f))
        assertNull(overlayDelay(650, 350, 1f))
        assertNull(overlayDelay(350, 650, 0f))
        val buffering = PlaybackState(isPlaying = true, isBuffering = true, positionMs = 350)
        assertEquals(310L, buffering.overlayPosition(-40))
        assertEquals(400L, buffering.copy(isPlaying = false, isBuffering = false).overlayPosition(50))
    }
}
