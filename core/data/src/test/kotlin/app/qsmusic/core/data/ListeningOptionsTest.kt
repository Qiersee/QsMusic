package app.qsmusic.core.data

import app.qsmusic.core.data.player.canOffload
import app.qsmusic.core.data.player.bufferTargetUs
import app.qsmusic.core.data.player.exposesAudioFormat
import app.qsmusic.core.data.player.preloadSeconds
import app.qsmusic.core.data.settings.ThemeFile
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.Personalization
import org.junit.Assert.*
import org.junit.Test

class ListeningOptionsTest {
    @Test fun preloadYieldsToCurrentTrack() {
        assertEquals(0, preloadSeconds(600000, true))
        assertEquals(6, preloadSeconds(600000, false))
        assertEquals(4, preloadSeconds(0, false))
        assertEquals(4, preloadSeconds(1500000, false))
        assertEquals(3, preloadSeconds(5000000, false))
    }

    @Test fun offloadRespectsSignalProcessing() {
        val prefs = AppSettings(powerSaving = true, loudnessNormalization = false, eqEnabled = false)
        assertTrue(prefs.canOffload())
        assertFalse(prefs.copy(powerSaving = false).canOffload())
        assertFalse(prefs.copy(crossfadeSec = 4).canOffload())
        assertFalse(prefs.copy(loudnessNormalization = true).canOffload())
        assertFalse(prefs.copy(eqEnabled = true).canOffload())
    }

    @Test fun selectedTracksExcludeWebPlayerPlaceholders() {
        assertTrue(exposesAudioFormat("bilibili:video", "audio/mp4a-latm"))
        assertTrue(exposesAudioFormat("youtube:video", "audio/opus"))
        assertFalse(exposesAudioFormat("youtube:video", "audio/raw"))
        assertFalse(exposesAudioFormat("spotify:track", "audio/raw"))
        assertFalse(exposesAudioFormat("applemusic:track", "audio/raw"))
    }

    @Test fun adaptsBufferToSpeedAndBandwidth() {
        assertEquals(50000000L, bufferTargetUs(5000000, 1.5f))
        assertEquals(45000000L, bufferTargetUs(1000000, 1f))
        assertEquals(30000000L, bufferTargetUs(0, 1f))
        assertEquals(18000000L, bufferTargetUs(6000000, 1f))
    }

    @Test fun darkToneIsOptInAndRoundTripsWithoutChangingTheSeed() {
        val vivid = Personalization(accent = "1CB7E4")
        assertFalse(vivid.softenDarkAccent)
        val soft = vivid.copy(softenDarkAccent = true)
        val json = ThemeFile.encode(soft)
        assertEquals(soft, ThemeFile.decode(json))
        val legacy = json.replace("\"softenDarkAccent\":true,", "")
        assertEquals(vivid, ThemeFile.decode(legacy))
    }

    @Test fun themeRoundTrip() {
        val theme = Personalization(accent = "9245AB", player = app.qsmusic.core.model.PlayerStyle(compactCover = true))
        val text = ThemeFile.encode(theme)
        assertEquals(theme, ThemeFile.decode(text))
        for (bad in listOf("{}", text.replace("theme.1", "theme.2"), text + " ".repeat(65536))) {
            assertTrue(runCatching { ThemeFile.decode(bad) }.isFailure)
        }
    }
}
