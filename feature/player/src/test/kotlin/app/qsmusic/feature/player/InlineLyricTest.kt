package app.qsmusic.feature.player

import app.qsmusic.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Test

class InlineLyricTest {
    @Test fun coverDropsOnlyAtEdgesAndHoldsShortBreaks() {
        val lyrics = Lyrics(listOf(LyricLine(1000, 1000, "A"), LyricLine(3200, 800, "B")), false)
        assertEquals(listOf("", "A", "A", "A", "B", ""), listOf(0L, 1000L, 2000L, 3199L, 3200L, 4000L).map(InlineTimeline(lyrics)::at))
        assertEquals("", InlineTimeline(Lyrics.Empty).at(500))
        for (text in listOf("纯音乐，请欣赏", "  ")) assertEquals("", InlineTimeline(Lyrics(listOf(LyricLine(0, 1000, text)), false)).at(500))
    }

    @Test fun preferLeadDuringOverlapAndUseAbsoluteWordTimes() {
        val lyrics = Lyrics(listOf(LyricLine(0, 6000, "A", listOf(LyricWord(1000, 1500, "A"))),
            LyricLine(1500, 500, "B")), true, backingLines = setOf(1))
        assertEquals("", InlineTimeline(lyrics).at(999))
        assertEquals("A", InlineTimeline(lyrics).at(1550))
        assertEquals("", InlineTimeline(lyrics).at(2500))
    }
    @Test fun eightSecondsInclusiveAndOneMillisecondBeyond() {
        fun atGap(duration: Long) = InlineTimeline(Lyrics(listOf(
            LyricLine(1000, 12000, "A", listOf(LyricWord(1500, 500, "A"))),
            LyricLine(2500, 100, " "),
            LyricLine(3000, 100, ""),
            LyricLine(2000 + duration, 2000, "B"),
        ), true))
        val short = atGap(8000)
        val long = atGap(8001)
        assertEquals("A", short.at(9999))
        assertEquals("B", short.at(10000))
        assertEquals("", long.at(10000))
        assertEquals("", long.at(2000))
        assertEquals("B", long.at(10001))
        assertEquals("", short.at(12000))
        assertEquals("A", short.at(2000))
        assertEquals("", short.at(1499))
    }
}
