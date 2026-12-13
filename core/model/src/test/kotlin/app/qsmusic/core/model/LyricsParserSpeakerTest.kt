package app.qsmusic.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserSpeakerTest {

    @Test
    fun parsesDuetColonAndBracketSpeakersWithoutFalsePositives() {
        val lrc = """
            [00:01.00]作词：方文山
            [00:02.00]作曲：周杰伦
            [00:10.00]周杰伦：屋檐如悬崖 风铃如沧海
            [00:15.00]费玉清：我等燕归来
            [00:20.00]［周杰伦］时间被安排 演一场意外
            [00:25.00][费玉清]你悄然走开
            [00:30.00]合：我送你离开 千里之外
        """.trimIndent()
        val parsed = LyricsParser.fromNetease(lrc, null, null)
        assertEquals("周杰伦" to "费玉清", parsed.duetSpeakers)
        assertEquals(listOf("周杰伦", "费玉清"), parsed.speakers)

        assertNull(parsed.lines[0].speaker)
        assertNull(parsed.lines[1].speaker)

        assertEquals("周杰伦", parsed.lines[2].speaker)
        assertEquals("屋檐如悬崖 风铃如沧海", parsed.lines[2].text)
        assertEquals("费玉清", parsed.lines[3].speaker)
        assertEquals("我等燕归来", parsed.lines[3].text)
        assertEquals("周杰伦", parsed.lines[4].speaker)
        assertEquals("时间被安排 演一场意外", parsed.lines[4].text)
        assertEquals("费玉清", parsed.lines[5].speaker)
        assertEquals("你悄然走开", parsed.lines[5].text)
        assertEquals("合", parsed.lines[6].speaker)
        assertTrue(LyricsParser.isEnsembleSpeaker(parsed.lines[6].speaker!!))
    }

    @Test
    fun threeOrMoreSpeakersDisablesDuetSideBySideMode() {
        val lrc = """
            [00:10.00]A：第一句
            [00:15.00]B：第二句
            [00:20.00]C：第三句
        """.trimIndent()
        val parsed = LyricsParser.fromNetease(lrc, null, null)
        assertNull(parsed.duetSpeakers)
        assertEquals(listOf("A", "B", "C"), parsed.speakers)
        assertEquals("A", parsed.lines[0].speaker)
        assertEquals("B", parsed.lines[1].speaker)
        assertEquals("C", parsed.lines[2].speaker)
    }

    @Test
    fun normalSongWithCreditsAndNarrativeColonDoesNotTriggerSpeakers() {
        val lrc = """
            [00:01.00]作词：方文山
            [00:02.00]作曲：周杰伦
            [00:10.00]她说：再见吧
            [00:15.00]窗外的麻雀在电线杆上多嘴
        """.trimIndent()
        val parsed = LyricsParser.fromNetease(lrc, null, null)
        assertNull(parsed.duetSpeakers)
        assertTrue(parsed.speakers.isEmpty())
        assertTrue(parsed.lines.all { it.speaker == null })
    }
}
