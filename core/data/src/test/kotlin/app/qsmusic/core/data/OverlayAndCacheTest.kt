package app.qsmusic.core.data

import app.qsmusic.core.data.offline.audioTrackKey
import app.qsmusic.core.data.offline.cacheTier
import app.qsmusic.core.data.offline.fillResource
import app.qsmusic.core.data.player.overlayWords
import app.qsmusic.core.data.player.showLyricsWindow
import app.qsmusic.core.data.player.PhoneSurface
import app.qsmusic.core.model.AudioQuality.*
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.data.player.overlayGlowRadius
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.ThemeMode
import app.qsmusic.core.model.floatingColors
import app.qsmusic.core.model.LyricWord
import org.junit.Assert.*
import org.junit.Test

class OverlayAndCacheTest {
    @Test fun defaultHidesInsideTheAppExceptForTheFloatingLyricsEditor() {
        val enabled = AppSettings(desktopLyrics = true, desktopLyricsLocked = true)
        assertTrue(enabled.hideLyricsInApp)
        assertFalse(enabled.showLyricsWindow(PhoneSurface.App))
        assertTrue(enabled.showLyricsWindow(PhoneSurface.FloatingLyricsSettings))
        assertTrue(enabled.showLyricsWindow(PhoneSurface.Background))
        assertTrue(enabled.desktopLyricsLocked)
    }

    @Test fun editorRespectsMasterSwitchAndExplicitShowEverywhere() {
        val everywhere = AppSettings(desktopLyrics = true, hideLyricsInApp = false)
        for (surface in PhoneSurface.entries) {
            assertTrue(everywhere.showLyricsWindow(surface))
            assertFalse(everywhere.copy(desktopLyrics = false).showLyricsWindow(surface))
            assertFalse(AppSettings().showLyricsWindow(surface))
        }
    }

    @Test fun wordTimingUsesOffsetsInOriginalShapedText() {
        val line = LyricLine(100, 1800, "你，你 🎵", listOf(
            LyricWord(100, 300, "你"), LyricWord(500, 500, "你 "), LyricWord(1100, 800, "🎵")
        ))
        val words = overlayWords(line)
        assertEquals(listOf(0, 2, 4), words.map { it.start })
        assertEquals(listOf(1, 3, 6), words.map { it.end })
        assertEquals(0f, words[1].fraction(400), 0.001f)
        assertEquals(.5f, words[1].fraction(750), 0.001f)
        assertEquals(1f, words[1].fraction(1200), 0.001f)
    }

    @Test fun badWordTimingDoesNotInventASweep() {
        val line = LyricLine(0, 400, "ab")
        assertTrue(overlayWords(line).isEmpty())
        for (word in listOf(LyricWord(30, 30, "z"), LyricWord(60, 0, "b"), LyricWord(20, 10, "b"))) {
            assertTrue(overlayWords(line.copy(words = listOf(LyricWord(30, 20, "a"), word))).isEmpty())
        }
    }

    @Test fun cacheFillUsesAnIndependentSlotButTheSameMaintenanceIdentity() {
        val base = "kugou/abc@more/xyz@Lossless"
        val fill = fillResource(base)
        assertNotEquals(base, fill)
        assertEquals("kugou:abc@more/xyz", audioTrackKey(fill))
        assertEquals(audioTrackKey(base), audioTrackKey(fill))
        assertNotEquals(fill, fillResource("kugou/abc@more/xyz@Standard"))
        assertNotEquals(fill, fillResource("netease/abc@more/xyz@Lossless"))
    }

    @Test fun automaticAndManualPlaybackOverridesAreSharedWithTheWriter() {
        assertEquals(Exhigh, cacheTier(Exhigh, true, true, HiRes))
        assertEquals(Exhigh, cacheTier(Exhigh, false, false, HiRes))
        assertEquals(HiRes, cacheTier(Exhigh, false, true, HiRes))
        assertEquals(Exhigh, cacheTier(Exhigh, false, true, null))
    }

    @Test fun floatingColorsDefaultToUnchangedAndInvertIndependently() {
        val base = AppSettings()
        assertEquals(base.floatingColors(false), base.floatingColors(true))
        val text = base.copy(floatingInvertText = true)
        assertEquals(0xff000000.toInt(), text.floatingColors(false).text)
        assertTrue(text.floatingColors(false).lightBackdrop)
        assertFalse(text.floatingColors(true).lightBackdrop)
        assertEquals(base.floatingLyricShadowColor, text.floatingColors(false).shadow)
        val shadow = base.copy(floatingInvertShadow = true).floatingColors(false)
        assertEquals(0xb8ffffff.toInt(), shadow.shadow)
        assertEquals(base.floatingLyricColor, shadow.text)
    }

    @Test fun editedSwatchRoundTripsAndForcedModeWinsOverSystem() {
        val settings = AppSettings(floatingInvertText = true, floatingInvertShadow = true,
            floatingLyricColor = 0xb8112233.toInt(), themeMode = ThemeMode.Light)
        val palette = settings.floatingColors(true)
        assertEquals(0xb8eeddcc.toInt(), palette.text)
        assertEquals(palette, settings.floatingColors(false))
        assertEquals(settings.floatingLyricColor, palette.storeText(palette.text))
        assertEquals(settings.floatingLyricShadowColor, palette.storeShadow(palette.shadow))
        val red = 0xffff375f.toInt()
        assertEquals(red, settings.copy(floatingLyricColor = palette.storeText(red)).floatingColors(false).text)
        assertEquals(settings.floatingLyricColor, settings.copy(themeMode = ThemeMode.Dark).floatingColors(false).text)
    }

    @Test fun haloRisesAndFadesBeforeTheNextWord() {
        for (t in listOf(-1f, 0f, 1f, 2f)) assertEquals(0f, overlayGlowRadius(t, 40f), 0f)
        assertTrue(overlayGlowRadius(.5f, 40f) > overlayGlowRadius(.25f, 40f))
        assertEquals(overlayGlowRadius(.25f, 40f), overlayGlowRadius(.75f, 40f), .001f)
    }
}
