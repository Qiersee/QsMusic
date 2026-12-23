package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.spotify.SoloistSettings.Route
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackRouteTest {
    @Test fun neverReportsAnotherTrackOrAFailureAsPlaying() {
        assertEquals("—", Route("old", "Soloist").forTrack("new"))
        assertEquals("—", Route("id", "×").forTrack("id"))
        assertEquals("—", Route().forTrack("id"))
    }

    @Test fun distinguishesActualPlaybackFromStartupAndFallback() {
        for (label in listOf("Soloist …", "Soloist", "Media3", "WebView"))
            assertEquals(label, Route("id", label).forTrack("id"))
        assertEquals("Soloist → WebView", Route("id", "WebView", "Soloist").forTrack("id"))
        assertEquals("Media3 → WebView …", Route("id", "WebView …", "Media3").forTrack("id"))
    }

    @Test fun pcmIsOnlyVisibleForMatchingSoloistTrack() {
        val pcm = SoloistSettings.Output(44100, 2, 32)
        val route = Route("id", "Soloist", output = pcm)
        assertEquals(pcm, route.outputFor("id"))
        assertEquals(null, route.outputFor("next"))
        assertEquals(null, route.copy(label = "WebView").outputFor("id"))
    }
}
