package app.qsmusic.core.data.alignment

import org.junit.Assert.*
import org.junit.Test

class TimingTest {
    @Test fun referenceNeedsTitleArtistAndDuration() {
        val a = app.qsmusic.core.model.Track(app.qsmusic.core.model.Source.Spotify, "1", "Music",
            listOf(app.qsmusic.core.model.Artist("2", "Duet")), "", null, 200000)
        val b = a.copy(source = app.qsmusic.core.model.Source.Local, id = "3", durationMs = 201000)
        assertTrue(Timing.sameRecording(a, b))
        assertFalse(Timing.sameRecording(a, b.copy(title = "Music (Live)")))
        assertFalse(Timing.sameRecording(a, b.copy(artists = emptyList())))
        assertFalse(Timing.sameRecording(a, b.copy(durationMs = 0)))
        assertFalse(Timing.sameRecording(a, b.copy(durationMs = 202000)))
    }

    @Test fun japaneseIsNotMandarin() {
        assertTrue(Timing.hasHan("音楽を聴く"))
        assertTrue(Timing.hasKana("音楽を聴く"))
        assertTrue(Timing.hasKana("キミ"))
        assertNull(Timing.model("音楽を聴く"))
        assertFalse(Timing.hasKana("音乐"))
        assertEquals(AlignmentModel.Mandarin, Timing.model("音乐"))
    }

    @Test fun chinesePreservesPunctuationAndTiming() {
        val words = Timing.words("《你，好》", AlignmentModel.Mandarin,
            listOf(Boundary("你", 1100, 1200), Boundary("好", 1300, 1550)))
        assertEquals(listOf("《你，", "好》"), words.map { it.text })
        assertEquals(1300L, words.last().startMs)
        assertEquals(250L, words.last().durationMs)
    }

    @Test fun englishKeepsOriginalCaseAndSpacing() {
        val words = Timing.words("Don’t go!", AlignmentModel.English,
            listOf(Boundary("don't", 0, 300), Boundary("go", 300, 500)))
        assertEquals(listOf("Don’t ", "go!"), words.map { it.text })
    }

    @Test fun rejectMismatchesAndOverlaps() {
        val a = Boundary("one", 1, 10)
        val b = Boundary("two", 9, 12)
        for (bounds in listOf(listOf(a), listOf(a, b), listOf(a, a.copy(start = 11, end = 13)))) {
            assertTrue(Timing.words("one two", AlignmentModel.English, bounds).isEmpty())
        }
        assertNull(Timing.model("…"))
        assertEquals(AlignmentModel.Mandarin, Timing.model("好"))
        assertEquals(AlignmentModel.English, Timing.model("Hello"))
    }
}
