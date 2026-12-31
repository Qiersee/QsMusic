package app.qsmusic.core.data.qq

import app.qsmusic.core.model.AudioQuality
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class QqCatalogTest {
    private fun row(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test fun usesMediaMidAndKeepsSongIdentity() {
        val media = QqMedia.parse(row("""{"songInfo":{"id":93,"mid":"song","file":{"media_mid":"audio"}}}""").songRow())!!
        assertEquals("song", media.mid)
        assertEquals("F000audio.flac", media.variants(AudioQuality.Lossless).first())
        assertEquals(listOf("M500audio.mp3", "C400audio.m4a"), media.variants(AudioQuality.Standard))
    }

    @Test fun extendedTiersRequirePositiveSizesAndOptIn() {
        val song = QqMedia.parse(row("""{"mid":"m","file":{"media_mid":"x","size_hires":101,"size_192aac":"23"}}"""))!!
        assertEquals(listOf("RS01x.flac","F000x.flac","M800x.mp3","C600x.m4a","M500x.mp3","C400x.m4a"),
            song.variants(AudioQuality.HiRes, true))
        assertFalse(song.variants(AudioQuality.HiRes).any { it.isExtendedQq() })
        assertEquals("C600x.m4a", song.variants(AudioQuality.Higher, true).first())
        assertFalse(song.variants(AudioQuality.Standard, true).any { it.isExtendedQq() })
        assertFalse(song.copy(hires = null, aac192 = false).variants(AudioQuality.HiRes, true).any { it.isExtendedQq() })
    }

    @Test fun newTiersAreNotInferredFromPositionsOrDuplicateUrls() {
        val files = listOf("RS01x.flac", "F000x.flac", "C600x.m4a")
        val result = qqVariants(row("""{"midurlinfo":[
            {"filename":"RS01x.flac","result":0,"purl":"a?a=2"},
            {"filename":"F000x.flac","result":0,"purl":"a?a=1"},
            {"filename":"C600x.m4a","result":0,"purl":"b"}]}"""), files)
        assertEquals(listOf(AudioQuality.Lossless, AudioQuality.Higher), result.values.map { it.encoding.tier })
        assertTrue(qqVariants(row("""{"midurlinfo":[{"result":0,"purl":"unknown"}]}"""), files).isEmpty())
        assertTrue(qqVariants(row("""{"midurlinfo":[{"filename":"RS01x.flac","result":104003,"purl":"a"}]}"""), files).isEmpty())
    }

    @Test fun onlyHighDepthFlacHeadersQualify() {
        val head = ByteArray(42)
        "fLaC".toByteArray().copyInto(head)
        head[7] = 34
        head[18] = 0x17
        head[19] = 0x70
        head[20] = 3
        head[21] = 0x70
        assertTrue(qqHeaderMatches("RS01x.flac", head))
        assertFalse(qqHeaderMatches("RS01x.flac", head.copyOf(21)))
        head[20] = 2
        head[21] = 0xf0.toByte()
        assertFalse(qqHeaderMatches("RS01x.flac", head))
        assertFalse(qqHeaderMatches("C600x.m4a", head))
        "ftyp".toByteArray().copyInto(head, 4)
        assertTrue(qqHeaderMatches("C600x.m4a", head))
    }

    @Test fun supportsLegacyPlaylistFields() {
        val item = QqMedia.parse(row("""{"songid":"91","songmid":"abc","strMediaMid":"def","songtype":5}"""))!!
        assertEquals("def", item.file)
        assertEquals(91L, item.id)
        val params = item.editParams(201, 0)
        assertEquals("201", params.field("dirId"))
        val song = params.getValue("v_songInfo").jsonArray.single().jsonObject
        assertEquals("91", song.field("songId"))
        assertEquals("5", song.field("songType"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesEditWithoutSongId() {
        QqMedia("a", "b", null, 0).editParams(201, 0)
    }

    @Test fun filtersDeniedFilesAndPreservesPreferenceOrder() {
        val data = row("""{"sip":["http://example.org/"],"midurlinfo":[
            {"filename":"low","purl":"/l"},{"filename":"denied","result":104003,"purl":"x"},
            {"filename":"high","purl":"https://example.org/h"},{"filename":"missing","purl":""}]}""")
        val result = qqUrls(data, listOf("denied", "high", "missing", "low"))
        assertEquals(listOf("https://example.org/h", "https://example.org/l"), result.values.toList())
    }

    @Test fun handlesPlainAndEncodedLyricsIndependently() {
        val line = "[00:01.23]Hello"
        assertEquals(line, decodeQqLrc(line))
        assertEquals(line, decodeQqLrc(Base64.getEncoder().encodeToString(line.toByteArray())))
        assertNull(decodeQqLrc("???"))
    }

    @Test fun respectsActualPageSizesAndOverlappingItems() = runBlocking {
        val list = collectQqPages<String>(100, { it }) { offset ->
            when (offset) {
                0 -> listOf("a", "b") to true
                2 -> listOf("b", "c") to true
                4 -> listOf("d") to false
                else -> error("offset")
            }
        }
        assertEquals(listOf("a", "b", "c", "d"), list)
    }

    @Test(expected = IOException::class)
    fun rejectsIncompleteSnapshot() {
        runBlocking { collectQqPages<String>(1, { it }) { listOf("a") to true } }
    }
}
