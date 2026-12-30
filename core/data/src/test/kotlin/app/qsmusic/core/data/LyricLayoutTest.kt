package app.qsmusic.core.data

import app.qsmusic.core.model.DisplayOptions
import app.qsmusic.core.model.PlayerStyle
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class LyricLayoutTest {
    @Test fun spacingSurvivesSettingsRoundTrip() {
        for (gap in 2..36) {
            val style = PlayerStyle(lineGap = gap)
            assertEquals(style, PlayerStyle.decode(style.encode()))
        }
        assertEquals(16, PlayerStyle.decode(PlayerStyle(lineGap = 37).encode()).lineGap)
    }

    @Test fun lyricsDefaultsAndSavedSizes() {
        assertEquals(110, PlayerStyle.decode(null).lyricSize)
        assertEquals(32, PlayerStyle().lineGap * 2)
        assertEquals((80..150 step 5).toList(), PlayerStyle.sizes.toList())
        for (size in PlayerStyle.sizes) {
            val old = PlayerStyle(lyricSize = size, lineGap = 11)
            assertEquals(old, PlayerStyle.decode(old.encode()))
        }
    }

    @Test fun oldPlayerSettingsRetainManualSpacingAndClampRetiredSizes() {
        for (size in listOf(80, 90, 100, 110, 120, 135, 150, 160, 175, 185, 200)) {
            val saved = PlayerStyle(lyricSize = size, lineGap = 11, compactCover = true, trackBlur = false)
            val old = PlayerStyle.decode(saved.encode().split('|').take(9).joinToString("|"))
            assertEquals(saved.copy(lyricSize = minOf(size, 150), adaptiveLyricGap = false), old)
            assertEquals(22, old.lyricGapDp(140))
            assertEquals(old, PlayerStyle.decode(old.encode()))
        }
    }

    @Test fun automaticSpacingIsBoundedAndKeepsTheManualValue() {
        val style = PlayerStyle.decode(null)
        assertTrue(style.adaptiveLyricGap)
        assertEquals(30, style.lyricGapDp(100))
        assertEquals((24..38).toList(), PlayerStyle.sizes.map { style.copy(lyricSize = it).lyricGapDp(100) })
        assertEquals(20, style.copy(lyricSize = 80).lyricGapDp(60))
        assertEquals(44, style.copy(lyricSize = 150).lyricGapDp(140))
        val manual = PlayerStyle(lineGap = 27, adaptiveLyricGap = false)
        val auto = PlayerStyle.decode(manual.copy(adaptiveLyricGap = true).encode())
        assertEquals(30, auto.lyricGapDp(100))
        assertEquals(54, auto.copy(adaptiveLyricGap = false).lyricGapDp(100))
    }

    @Test fun pausedControlsAreIndependentOfSpacingAndDefaultToHiding() {
        assertTrue(PlayerStyle.decode(null).hidePausedLyricControls)
        val style = PlayerStyle(lyricSize = 115, adaptiveLyricGap = false, hidePausedLyricControls = false)
        assertEquals(style, PlayerStyle.decode(style.encode()))
    }

    @Test fun tiltedRowsStayOrderedAtBothEdges() {
        for (tilt in -12..12) for (start in listOf(0, 30, 90)) for (curve in listOf(25, 100, 300)) {
            val options = DisplayOptions(tilt = tilt, start = start, curve = curve)
            for (edge in listOf(0f, 1f)) {
                var previous = 0.0
                for (step in 0..100) {
                    val offset = (edge - options.lyricPivot) * sin(Math.toRadians(options.angle(step / 100f).toDouble()))
                    assertTrue(offset >= previous)
                    previous = offset
                }
            }
        }
    }
}
