package app.qsmusic.core.data

import app.qsmusic.core.data.player.*
import app.qsmusic.core.model.AudioQuality.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AudioCatalogTest {
    private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject
    private val song = json("""{"l":{"br":128000},"m":null,"h":{"br":320000},"sq":{"br":838000},"hr":{"br":1720000}}""")
    private val audio = StreamInfo("qq:track", "audio/mpeg", null, 44100, 320000, 2, -1, -1)

    @Test fun unavailableTiersAreNotOffered() {
        val privilege = json("""{"pl":320000,"plLevel":"exhigh","st":0}""")
        assertEquals(listOf(Standard, Exhigh), neteaseOptions(song, privilege).map { it.quality })
        assertTrue(neteaseOptions(song, json("""{"pl":0,"st":0}""")).isEmpty())
        assertTrue(neteaseOptions(song, json("""{"pl":999000,"st":-200}""")).isEmpty())
        assertTrue(neteaseOptions(song, null).isEmpty())
    }

    @Test fun oneChoicePerAvailableBitrate() {
        val options = neteaseOptions(json("""{"l":{"br":128000},"m":{"br":128000},"h":{"br":0}}"""),
            json("""{"pl":320000}"""))
        assertEquals(listOf(AudioOption(Standard, 128000)), options)
        assertEquals("128 kbps", options.single().rate)
    }

    @Test fun detectedFormatOverridesRequestedQuality() {
        val options = neteaseOptions(song, json("""{"pl":999000,"plLevel":"lossless"}"""))
        assertEquals(Exhigh, options.selectedTier(HiRes, audio)?.quality)
        assertEquals(Standard, options.selectedTier(HiRes, audio.copy(bitrate = 127800))?.quality)
        assertEquals(Lossless, options.selectedTier(Standard, audio.copy(mime = "audio/flac", bitrate = -1))?.quality)
        assertEquals("MP3 · 44.1 kHz · 320 kbps", audio.label)
        assertEquals("MP3", audio.copy(sampleRate = -1, bitrate = -1).label)
        assertNull(emptyList<AudioOption>().selectedTier(Standard, null))
    }
}
