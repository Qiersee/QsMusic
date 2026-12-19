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
        assertEquals(11, PlayerStyle.decode(PlayerStyle(lineGap = 37).encode()).lineGap)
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
