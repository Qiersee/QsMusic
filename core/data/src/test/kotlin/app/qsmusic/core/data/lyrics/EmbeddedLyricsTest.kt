package app.qsmusic.core.data.lyrics

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class EmbeddedLyricsTest {
    private fun int(n: Int) = ByteBuffer.allocate(4).putInt(n).array()
    private fun atom(type: String, body: ByteArray) =
        int(body.size + 8) + type.toByteArray(Charsets.ISO_8859_1) + body

    @Test fun id3UsltRetainsTimingAndRejectsTruncation() {
        val body = byteArrayOf(3) + "eng\u0000[00:03.00]test".toByteArray()
        val frame = "USLT".toByteArray() + int(body.size) + byteArrayOf(0,0) + body
        val tag = "ID3".toByteArray() + byteArrayOf(3,0,0) + int(frame.size) + frame
        assertEquals(3000L, embeddedLines(EmbeddedLyrics.read(tag.inputStream())!!)!!.lines.single().startMs)
        assertNull(EmbeddedLyrics.read(tag.copyOf(tag.size - 2).inputStream()))
        assertNull(EmbeddedLyrics.read(byteArrayOf(73,68,51,4,0,0,127,127,127,127).inputStream()))
    }

    @Test fun flacCommentDoesNotInventTimestamps() {
        val field = "LYRICS=One\nTwo".toByteArray()
        val comments = int(0) + int(1).reversedArray() + int(field.size).reversedArray() + field
        val tag = "fLaC".toByteArray() + int(0x04000000 + comments.size) + comments
        val lyric = embeddedLines(EmbeddedLyrics.read(tag.inputStream())!!)!!
        assertTrue(lyric.untimed)
        assertEquals(-1, lyric.indexAt(0))
        assertEquals(listOf("One", "Two"), lyric.lines.map { it.text })
    }

    @Test fun m4aSkipsMediaPayloadAndLimitsTagSizes() {
        var tag = atom("data", int(1) + int(0) + "sample".toByteArray())
        tag = atom("ilst", atom("©lyr", tag))
        tag = atom("moov", atom("udta", atom("meta", int(0) + tag)))
        val file = atom("ftyp", "M4A ".toByteArray()) + atom("mdat", ByteArray(120)) + tag
        assertEquals("sample", EmbeddedLyrics.read(file.inputStream()))
        assertNull(EmbeddedLyrics.read(file.copyOf(file.size - 1).inputStream()))
        assertNull(embeddedLines(""))
    }
}
