package app.qsmusic.feature.player

import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.LyricWord
import app.qsmusic.core.model.Lyrics
import org.junit.Assert.*
import org.junit.Test

class VocalTimelineTest {
    @Test fun sharedIntervalMatchesAllSingersThroughOverlapsAndSeeks() {
        val t = timeline(LyricLine(5000, 3000, "a"), LyricLine(5000, 1000, "b"),
            LyricLine(5400, 4000, "harmony"), LyricLine(12500, 100, "d"), harmony = setOf(2))
        for (time in (13000L downTo 0L step 7) + t.rows.flatMap { listOf(it.atMs - 1, it.atMs, it.endMs - 1, it.endMs) }) {
            val interval = t.intervalAt(time)
            for (i in t.rows.indices) assertEquals(t.rows[i].singing(time), t.singingIn(i, interval))
        }
    }

    @Test fun sharedIntervalHandlesSparseClocksAndEmptyTimeline() {
        val empty = timeline()
        assertEquals(-1, empty.intervalAt(Long.MAX_VALUE))
        val t = timeline(LyricLine(500, 450, "one"), LyricLine(1000, 600, "two"))
        assertEquals(t.intervalAt(500), t.intervalAt(949))
        assertNotEquals(t.intervalAt(949), t.intervalAt(950))
        assertEquals(1, t.highlightIn(t.intervalAt(1000)))
        assertEquals(0, t.anchorIn(t.intervalAt(500)))
    }

    @Test fun denseTouchingLinesKeepExactBoundariesInBothSeekDirections() {
        val lines = Array(2000) { i -> LyricLine(i * 500L, 500L, "Line $i") }
        val t = timeline(*lines)
        for (i in lines.indices.reversed()) {
            val start = i * 500L
            assertEquals(i - 1, t.highlightAt(start - 1))
            assertEquals(i, t.highlightAt(start))
            assertEquals(i, t.anchorAt(start + 499L))
        }
    }

    private fun timeline(vararg lines: LyricLine, harmony: Set<Int> = emptySet()) =
        VocalTimeline(Lyrics(lines.toList(), true, "First" to "Second", backingLines = harmony), LyricAlignment.Start)

    @Test fun concurrentPartsKeepIndependentDurations() {
        val t = timeline(
            LyricLine(100, 3200, "a", speaker = "First"),
            LyricLine(600, 3800, "b", speaker = "Second"),
            LyricLine(1300, 7200, "c", speaker = "First"),
            LyricLine(4000, 2000, "d", speaker = "First"), harmony = setOf(2))
        assertEquals(-1, t.anchorAt(99))
        assertEquals(0, t.anchorAt(1600))
        assertEquals(3, t.rows.count { it.singing(2200) })
        assertTrue(t.stacked.all { it })
        assertEquals(1, t.anchorAt(3300))
        assertEquals(3, t.anchorAt(4700))
        assertEquals(2, t.rows.count { it.singing(5200) })
        assertEquals(LyricAlignment.End, t.rows[1].align)
        assertTrue(t.rows[2].backing)
        assertNull(t.rows[2].label)
        assertEquals(3, t.anchorAt(7100))
        assertEquals(2, t.highlightAt(7100))
        assertEquals(2, t.highlightAt(8600))
        assertTrue(t.rows[2].singing(7100))
        assertEquals(0, t.anchorAt(2600))
    }

    @Test fun lrcVoicesWithIdenticalTimestampsDoNotDisappear() {
        val t = timeline(LyricLine(500, 0, "a"), LyricLine(500, 3200, "b"), LyricLine(3700, 500, "c"))
        assertEquals(0, t.anchorAt(500))
        assertEquals(2, t.rows.count { it.singing(3200) })
        assertEquals(2, t.anchorAt(3700))
    }

    @Test fun introAndInstrumentalFollowLastVoiceNotFixedLineLength() {
        val t = timeline(LyricLine(5000, 3000, "a"),
            LyricLine(6500, 12000, "b", listOf(LyricWord(6500, 5000, "b"))),
            LyricLine(18800, 1300, "c"), harmony = setOf(1))
        assertEquals(5, t.rows.size)
        assertEquals(0, t.anchorAt(0))
        assertNull(t.rows.first().line)
        assertEquals(1, t.anchorAt(6000))
        assertEquals(2, t.anchorAt(10000))
        assertEquals(3, t.anchorAt(14000))
        assertNull(t.rows[3].line)
        assertTrue(t.rows[3].atMs >= 11500)
        assertEquals(4, t.anchorAt(18800))
    }

    @Test fun aTallWrappedPhraseFollowsItsActualVisualRows() {
        val wrap = VocalWrap(longArrayOf(0, 700, 1250, 4800), intArrayOf(0, 75, 150, 225, 300))
        assertEquals(0, wrap.offset(5000, 340))
        assertEquals(0, wrap.offset(699, 140))
        assertTrue(wrap.offset(700, 140) in 1..75)
        assertTrue(wrap.offset(1700, 140) in 76..150)
        assertEquals(160, wrap.offset(4800, 140))
        assertEquals(0, wrap.offset(400, 140))
    }

    @Test fun shortPausesNeverInsertDots() {
        val t = timeline(LyricLine(3900, 1000, "a"), LyricLine(9600, 400, "b"))
        assertEquals(2, t.rows.size)
        assertEquals(0, t.anchorAt(8200))
        assertEquals(-1, timeline().anchorAt(9999))
    }

    @Test fun theRenderedWordsCoverExactlyTheOriginalString() {
        val words = listOf(LyricWord(0, 500, "  Soft "), LyricWord(500, 1800, "light"), LyricWord(2300, 10, "!"))
        val text = "Soft light!"
        val ranges = sungRanges(LyricLine(0, 2310, text, words))
        assertEquals(text, ranges.joinToString("") { text.substring(it.from, it.until) })
        assertTrue(ranges[1].last)
        assertTrue(ranges[1].hold > 0)
        assertTrue(sungRanges(LyricLine(0, 2300, "Different words", words)).isEmpty())
    }

    @Test fun emphasisIsBoundedAndSelective() {
        fun strength(text: String, duration: Long): Float =
            sungRanges(LyricLine(0, duration, text, listOf(LyricWord(0, duration, text)))).single().hold
        assertTrue(strength("风", 1600) > strength("风", 1000))
        assertTrue(strength("home", 4000) > 0f)
        assertEquals(0f, strength("go", 500), 0f)
        assertEquals(0f, strength("one long phrase", 4000), 0f)
        assertEquals(0f, strength("…", 3000), 0f)
        assertEquals(0f, strength("长长的一行歌词", 5000), 0f)
        assertTrue(holdEnvelope(1500, 1500, true) > holdEnvelope(1500, 1500, false))
        for (ms in -500L..6000L step 5) {
            assertTrue(holdEnvelope(ms, 4500, true) in 0f..1f)
            assertTrue(kotlin.math.abs(holdDrift(ms)) < .011f)
        }
        assertEquals(0f, holdEnvelope(4800, 4500, true), 0f)
    }

    @Test fun revealAndTravelAreSeekable() {
        for (ms in 0..600 step 2) {
            for (n in 1..5) {
                assertTrue(rippleLag(ms.toFloat(), n) in 0f..11.26f)
                assertTrue(rippleLag(ms.toFloat(), n) >= rippleLag(ms.toFloat(), n - 1) - 1f)
            }
            assertTrue(interludePulse(ms / 600f, ms / 100f, 1) in 0f..1f)
        }
        assertEquals(0f, rippleLag(600f, 4), 0f)
    }

    @Test fun sweepNeverBacktracksOrLeaksIntoAPause() {
        val text = "abcdef"
        val times = listOf(100L to 300L, 435L to 400L, 795L to 300L, 795L to 350L,
            2250L to 0L, 2670L to 420L)
        val line = LyricLine(100, 3000, text, times.mapIndexed { i, (t, d) -> LyricWord(t, d, text[i].toString()) })
        val clock = SweepClock(sungRanges(line), FloatArray(7) { it * 40f }, 16f)
        var previous = Float.NEGATIVE_INFINITY
        for (ms in 0L..3300L) {
            val edge = clock.edge(ms)
            assertTrue(edge >= previous)
            previous = edge
        }
        assertEquals(40f, clock.edge(435), .01f)
        assertEquals(80f, clock.edge(795), .01f)
        assertEquals(168f, clock.edge(1600), .01f)
        assertEquals(16f, clock.inset(4), .01f)
        assertEquals(32f, clock.inset(5), .01f)
        assertEquals(280f, clock.edge(3100), .01f)
        assertEquals(40f, clock.edge(435), .01f)
    }

    @Test fun malformedWordOrderFallsBackToUnsplitText() {
        val line = LyricLine(0, 1000, "风起", listOf(LyricWord(700, 300, "风"), LyricWord(50, 300, "起")))
        assertTrue(sungRanges(line).isEmpty())
    }
}
