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
