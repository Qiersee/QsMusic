package app.qsmusic.core.data

import app.qsmusic.core.data.player.*
import app.qsmusic.core.model.*
import app.qsmusic.core.model.Source.*
import org.junit.Assert.*
import org.junit.Test

class PlaybackPlanTest {
    private val settings = AppSettings(autoSwitchSource = true, playbackPriority = listOf(Kugou, QQ, Netease))
    private val song = Track(Netease, "1", "Song", listOf(Artist("1", "Artist")), "", null, 180000)

    @Test fun optInAndPinnedSources() {
        assertTrue(AppSettings().recoverySources(Netease, null).isEmpty())
        assertTrue(settings.recoverySources(Netease, Netease).isEmpty())
        assertTrue(settings.copy(pinnedSources = setOf(Netease)).recoverySources(Netease, null).isEmpty())
        assertEquals(listOf(QQ), settings.copy(pinnedSources = setOf(Netease, QQ)).recoverySources(Netease, null))
    }

    @Test fun priorityAndPlatformPermissions() {
        assertEquals(listOf(Kugou, QQ), settings.recoverySources(Netease, null))
        val restricted = settings.copy(platformFeatures = mapOf(Kugou to setOf(PlatformFeature.Playback), QQ to setOf(PlatformFeature.Search)))
        assertTrue(restricted.recoverySources(Netease, null).isEmpty())
        assertTrue(settings.recoverySources(Local, null).isEmpty())
    }

    @Test fun rejectAlternateRecordings() {
        val other = song.copy(source = QQ, title = " SONG ", durationMs = 181000)
        assertTrue(song.matchesForRecovery(other))
        assertFalse(song.matchesForRecovery(other.copy(title = "Song (Live)")))
        assertFalse(song.matchesForRecovery(other.copy(durationMs = 185000)))
        assertFalse(song.matchesForRecovery(other.copy(durationMs = 0)))
        assertFalse(song.matchesForRecovery(other.copy(artists = listOf(Artist("1","Cover")))))
    }

    @Test fun preloadDirectAudioRegardlessOfNetwork() {
        assertTrue(canPreload("kugou:abc"))
        assertTrue(canPreload("netease:abc"))
        assertFalse(canPreload("spotify:abc"))
        assertFalse(canPreload(null))
        assertTrue(mixable("local:123"))
        assertFalse(mixable("applemusic:123"))
    }

    @Test fun fadeIsSmoothBoundedAndMonotonic() {
        assertEquals(0f, fadeFraction(-1, 4000), 0f)
        assertEquals(0.5f, fadeFraction(2000, 4000), 0.001f)
        assertEquals(1f, fadeFraction(4010, 4000), 0f)
        for (i in 0L..4000L) assertTrue(fadeFraction(i,4000) <= fadeFraction(i+1,4000))
    }

    @Test fun onlyReportedAudioPropertiesAreShown() {
        assertEquals("AAC · 44.1 kHz · 256 kbps", audioLabel("audio/mp4a-latm",44100,255995))
        assertEquals("FLAC · 96 kHz", audioLabel("audio/flac",96000,-1))
        assertEquals("", audioLabel(null,-1,-1))
    }
}
