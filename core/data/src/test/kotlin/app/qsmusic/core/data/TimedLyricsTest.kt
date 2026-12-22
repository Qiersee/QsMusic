package app.qsmusic.core.data

import app.qsmusic.core.data.lyrics.parseTimedLyrics
import app.qsmusic.core.data.lyrics.readLyricText
import app.qsmusic.core.data.lyrics.withHarmonyTags
import org.junit.Assert.*
import org.junit.Test

class TimedLyricsTest {
    @Test fun localFileEncodingsYieldTheSameLyrics() {
        val raw = "[00:01.00]风吹过了山谷\n[00:03.00]月光"
        val variants = listOf(
            raw.toByteArray(Charsets.UTF_8), ("\uFEFF" + raw).toByteArray(Charsets.UTF_8),
            ("\uFEFF" + raw).toByteArray(Charsets.UTF_16LE), ("\uFEFF" + raw).toByteArray(Charsets.UTF_16BE),
            raw.toByteArray(charset("GB18030")),
        )
        for (bytes in variants) {
            val decoded = readLyricText(bytes.inputStream())
            assertEquals(raw, decoded)
            assertEquals("月光", parseTimedLyrics(requireNotNull(decoded)).lines.last().text)
        }
    }

    @Test fun invalidAndOversizedFilesFailBeforeStorage() {
        val corrupt = "[00:01]song".toByteArray() + 0xff.toByte()
        val inputs = listOf(corrupt, byteArrayOf(-1, -2, 45), byteArrayOf(-17, -69, -65, -27),
            "[00:00]junk\u0000data".toByteArray(), ByteArray(1_600_000), ByteArray(525_000) { 65 })
        for (input in inputs) assertNull(readLyricText(input.inputStream()))
    }

    @Test fun synchronizedVoicesDoNotFlattenIntoOneString() {
        val lyrics = parseTimedLyrics("""
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <head><metadata>
                <ttm:agent xml:id="v1"><ttm:name>Ada</ttm:name></ttm:agent>
                <ttm:agent xml:id="v2"><ttm:name>Bea</ttm:name></ttm:agent>
              </metadata></head>
              <body><div>
                <p begin="00:01.20" end="4.5s" ttm:agent="v1"><span begin="1.2s" end="1800ms">One </span><span begin="1.8s" end="4s">more</span>
                  <span ttm:role="x-bg"><span begin="2s" end="4.2s">Again</span></span>
                  <span ttm:role="x-translation">再一次</span>
                  <span ttm:role="x-roman">zai</span>
                </p>
                <p begin="00:00:03.5" dur="2s" ttm:agent="v2">回答</p>
              </div></body>
            </tt>
        """.trimIndent())
        assertEquals("Ada" to "Bea", lyrics.duetSpeakers)
        assertEquals(listOf("One more", "Again", "回答"), lyrics.lines.map { it.text })
        assertEquals(listOf(1200L, 2000L, 3500L), lyrics.lines.map { it.startMs })
        assertEquals(listOf(4500L, 4200L, 5500L), lyrics.lines.map { it.endMs })
        assertEquals(setOf(1), lyrics.backingLines)
        assertEquals("再一次", lyrics.lines.first().translation)
        assertEquals(2200L, lyrics.lines.first().words[1].durationMs)
        assertEquals(2000L, lyrics.lines[1].words.single().startMs)
    }

    @Test fun localYrcRetainsWordTimingAndTranslation() {
        val lyrics = parseTimedLyrics("\uFEFF[1200,2100](1200,300,0)月(1500,1800,0)光", "[00:01.2]Moonlight")
        assertTrue(lyrics.isWordSynced)
        assertEquals(1800L, lyrics.lines.single().words.last().durationMs)
        assertEquals("Moonlight", lyrics.lines.single().translation)
    }

    @Test fun enhancedLrcAndOrdinaryLinesCanBeMixed() {
        val lyrics = parseTimedLyrics("[00:01.00]<00:01.00>Keep <00:01.30>going<00:03.00>\n[00:04.00]Again")
        assertEquals("Keep going", lyrics.lines.first().text)
        assertEquals(listOf(300L, 1700L), lyrics.lines.first().words.map { it.durationMs })
        assertTrue(lyrics.lines.last().words.isEmpty())
    }

    @Test fun simultaneousHarmonyIsDifferentFromCredits() {
        val lyrics = parseTimedLyrics("[00:00]和声：某某\n[00:03]主旋律\n[00:03]【和声】轻声\n[00:06]尾声").withHarmonyTags()
        assertEquals(setOf(2), lyrics.backingLines)
        assertEquals("轻声", lyrics.lines[2].text)
        assertEquals("和声：某某", lyrics.lines.first().text)
    }

    @Test fun unsafeOrUntimedInputCannotReplaceALyric() {
        for (raw in listOf("<!DOCTYPE tt [<!ENTITY x SYSTEM 'file:///tmp/missing'>]><tt/>",
            "<tt><body><p>hello</p></body></tt>", "<tt><body>", "", "untimed plain text", "x".repeat(525000))) {
            assertTrue(parseTimedLyrics(raw).lines.isEmpty())
        }
    }

    @Test fun enhancedSingerPrefixesKeepTheirWordBoundaries() {
        val parsed = parseTimedLyrics(
            "[00:01.00]A: <00:01.00>One <00:01.50>more<00:02.50>\n" +
            "[00:03.00]B: <00:03.00>Two<00:05.00>",
        )
        assertEquals("A" to "B", parsed.duetSpeakers)
        assertEquals("One more", parsed.lines.first().text)
        assertEquals(listOf("One ", "more"), parsed.lines.first().words.map { it.text })
        assertEquals(2_000L, parsed.lines.last().words.single().durationMs)
    }

    @Test fun blankTimestampMarksRealInstrumentalGap() {
        val lrc = parseTimedLyrics("[00:04.10]One\n[00:06.20]\n\n[00:17.00]Two")
        assertEquals(2, lrc.lines.size)
        assertEquals(6200L, lrc.lines.first().endMs)
        assertEquals(17000L, lrc.lines.last().startMs)
    }

    @Test fun untimedHarmonyInheritsItsParentWithoutLosingExplicitBreaks() {
        val parsed = parseTimedLyrics("""
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                <body><p begin="1s" dur="4s">One<br/>two<span ttm:role="x-bg">Ah</span>
                <span ttm:role="x-translation">一<br/>二</span></p></body>
            </tt>
        """.trimIndent())
        assertEquals(2, parsed.lines.size)
        assertEquals("One\ntwo", parsed.lines.first().text)
        assertEquals("一\n二", parsed.lines.first().translation)
        assertEquals(5000L, parsed.lines.last().endMs)
        assertEquals(0, parsed.leadIndexAt(3200))
        assertEquals(1, parsed.indexAt(3200))
    }

    @Test fun overlappingHarmonyOnlyTakesOverAfterLeadFinishes() {
        val parsed = parseTimedLyrics("""
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                <body><p begin="2s" end="5s">One<span ttm:role="x-bg" begin="3s" end="6s">Oh</span></p></body>
            </tt>
        """.trimIndent())
        assertEquals(-1, parsed.leadIndexAt(1000))
        assertEquals(0, parsed.leadIndexAt(4900))
        assertEquals(1, parsed.leadIndexAt(5200))
    }
}
