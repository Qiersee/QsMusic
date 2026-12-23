package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class SpotifyMediaTest {
    private val id = "A".repeat(22)
    private fun row(key: String, rate: Int, kind: String = "AUDIO") =
        """{"file_id":"$key","bitrate":$rate,"track_type":"$kind"}"""
    private fun media(a: String, b: String = "") =
        """{"media":{"spotify:track:$id":{"item":{"manifest":{"file_ids_mp4":[$a],"file_ids_mp4_dual":[$b]}}}}}"""

    @Test fun onlyRequestedTrackCanPlay() {
        val body = media(row("ab", 128000))
        assertNull(SpotifyMedia.manifest(body, "B".repeat(22)))
        assertNull(SpotifyMedia.manifest("""{"preview_url":"https://example.org"}""", id))
    }

    @Test fun bestAudioIgnoresVideoAndInvalidPaths() {
        val body = media(listOf(row("ab",128000),row("ff",256000),row("bb",256000,"VIDEO")).joinToString())
        assertTrue(SpotifyMedia.manifest(body,id)!!.endsWith("/ff/audio.m3u8"))
        assertNull(SpotifyMedia.manifest(media(row("../ab",128000)),id))
        assertNull(SpotifyMedia.manifest(media(row("bb",256000,"VIDEO")),id))
    }

    @Test fun permitsAlternativeContainer() {
        assertTrue(SpotifyMedia.manifest(media("",row("dd",128000)),id)!!.endsWith("/dd/audio.m3u8"))
    }

    @Test fun noCredentialsForSegmentsOrOtherHosts() {
        val manifest = SpotifyMedia.manifest(media(row("ab",128000)),id)!!
        assertTrue(SpotifyMedia.needsToken(SpotifyMedia.LICENSE.toHttpUrl(),manifest))
        assertTrue(SpotifyMedia.needsToken(manifest.toHttpUrl(),manifest))
        assertFalse(SpotifyMedia.needsToken("${SpotifyMedia.ORIGIN}/segment".toHttpUrl(),manifest))
        assertFalse(SpotifyMedia.needsToken(manifest.replace("spotify.com","spotify.com.example.org").toHttpUrl(),manifest))
        assertFalse(SpotifyMedia.needsToken((SpotifyMedia.LICENSE + "?redirect=1").toHttpUrl(),manifest))
    }

    @Test fun malformedTrackFailsBeforeRequest() {
        assertEquals("spclient.wg.spotify.com",SpotifyMedia.metadata(id).host)
        assertThrows(NativePlayback.Rejected::class.java) { SpotifyMedia.metadata("../bad") }
    }
}
