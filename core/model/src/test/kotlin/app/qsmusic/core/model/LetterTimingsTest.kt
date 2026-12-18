package app.qsmusic.core.model

import org.junit.Assert.*
import org.junit.Test

class LetterTimingsTest {
    @Test fun preservesTextAndWordBoundaries() {
        val word = LyricWord(120, 503, "  L’e\u0301té! ")
        val letters = letterTimings(word)
        assertEquals(4, letters.size)
        assertEquals(word.text, letters.joinToString("") { it.text })
        assertEquals(120L, letters.first().startMs)
        assertEquals(623L, letters.last().let { it.startMs + it.durationMs })
        assertTrue(letters.zipWithNext().all { (a,b) -> a.startMs + a.durationMs == b.startMs })
    }

    @Test fun skipsOtherScriptsAndUntimedWords() {
        for (word in listOf(LyricWord(0, 100, "中文"), LyricWord(0, 0, "hello"), LyricWord(0, 100, "🎶"))) {
            assertEquals(listOf(word), letterTimings(word))
        }
    }

    @Test fun singleLetterUsesTheSameLiftButMixedScriptsStayIntact() {
        assertTrue(supportsLetterWave(LyricWord(0, 500, "I ")))
        assertFalse(supportsLetterWave(LyricWord(0, 500, "你Hi")))
        assertEquals(1f, letterLight(500, 500, 0, 1), 0f)
    }

    @Test fun liftOverlapsAndEndsEvenForHeldNotes() {
        for (duration in listOf(120L, 350L, 4000L)) {
            val end = minOf(duration, 420L)
            val left = letterLift(end / 2, duration, 0f)
            val right = letterLift(end / 2, duration, 1f)
            assertTrue(left > right && right > 0f && left < 1f)
            assertEquals(0f, letterLift(0, duration, 0f), 0f)
            assertEquals(1f, letterLift(end, duration, 1f), 0f)
        }
    }

    @Test fun lightMovesAcrossTheEntireWordWithoutReversing() {
        for (count in listOf(2, 5, 17)) {
            for (index in 0 until count) {
                var previous = 0f
                for (t in 0L..501L) {
                    val light = letterLight(t, 501, index, count)
                    assertTrue(light in previous..1f)
                    if (index > 0) assertTrue(light <= letterLight(t, 501, index - 1, count))
                    previous = light
                }
                assertEquals(1f, previous, 0f)
            }
        }
    }
}
