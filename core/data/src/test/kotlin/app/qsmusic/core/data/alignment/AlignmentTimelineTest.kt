package app.qsmusic.core.data.alignment

import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.LyricWord
import app.qsmusic.core.model.Lyrics
import org.junit.Assert.*
import org.junit.Test

class AlignmentTimelineTest {
    private val timeline = AlignmentTimeline
    private fun row(at: Long) = LyricLine(at, 900, "夏", translation = "Summer", speaker = "A")
    private fun sung(at: Long) = row(at).copy(words = listOf(LyricWord(at, 900, "夏")))

    @Test fun punctuationAndOverlappingReleasesNeverDelayNextWord() {
        val words = timeline.words("「风， 风」", intArrayOf(1, 2, 3, 4, 5, 6), intArrayOf(1, 4), 1,
            intArrayOf(0, 500, 700), intArrayOf(0, 790, 1500), 1200)
        assertEquals(listOf(LyricWord(500, 200, "「风， "), LyricWord(700, 500, "风」")), words)
    }

    @Test fun coincidentAsideAndVoiceShareOneHighlight() {
        val words = timeline.words("Oh hi!", intArrayOf(2, 3, 5, 6), intArrayOf(0, 2), 0,
            intArrayOf(50, 50), intArrayOf(70, 900), 1500)
        assertEquals(listOf(LyricWord(50, 850, "Oh hi!")), words)
    }

    @Test fun missingOrReversedUnitsDoNotReceiveInventedTimes() {
        for (second in listOf(-1, 100)) {
            assertTrue(timeline.words("你好", intArrayOf(1, 2), intArrayOf(0, 1), 0,
                intArrayOf(200, second), intArrayOf(300, 500), 900).isEmpty())
        }
    }

    @Test fun localDriftRespectsBothAnchors() {
        val source = listOf(row(1000), row(2000), row(3000))
        val result = timeline.reconcile(source, listOf(sung(1900), row(0), sung(4100)), true, 6000)!!
        assertEquals(listOf(1900L, 3000L, 4100L), result.map { it.startMs })
        assertTrue(result[1].words.isEmpty())
        assertEquals("Summer", result[1].translation)
        assertEquals("A", result[1].speaker)
    }

    @Test fun untimedInputBecomesSeekableOnReload() {
        val plain = Lyrics(listOf(row(0), row(0)), false, untimed = true)
        assertFalse(timeline.hasAnchors(plain.lines))
        val result = timeline.restore(plain, listOf(sung(1000), sung(3000)))!!
        assertFalse(result.untimed)
        assertTrue(result.isWordSynced)
        assertEquals(1, result.indexAt(3050))
    }

    @Test fun corruptedCacheCannotReplaceSource() {
        assertNull(timeline.restore(Lyrics.Empty, listOf(sung(1000), sung(900))))
        assertNull(timeline.restore(Lyrics.Empty, listOf(sung(1000).copy(text = "冬"))))
        assertNull(timeline.restore(Lyrics.Empty, listOf(row(0))))
        assertNull(timeline.restore(Lyrics.Empty, listOf(sung(1000).copy(durationMs = 200))))
    }

    @Test fun sparseUntimedAndReversedPredictionsAreRejected() {
        assertNull(timeline.reconcile(List(20) { row(it * 1000L) }, listOf(sung(0)) + List(19) { row(0) }, true, 20000))
        assertNull(timeline.reconcile(List(8) { row(0) }, listOf(sung(0)) + List(7) { row(0) }, false, 5000))
        assertNull(timeline.reconcile(List(2) { row(0) }, listOf(sung(1000), sung(100)), false, 5000))
    }

    @Test fun trailingUntrustedPhraseCannotJumpBeforePreviousVoice() {
        val result = timeline.reconcile(listOf(row(0), row(0)), listOf(sung(1500), row(500)), false, 3000)!!
        assertEquals(2400L, result.last().startMs)
        assertEquals(600L, result.last().durationMs)
        assertTrue(result.last().words.isEmpty())
    }
}
