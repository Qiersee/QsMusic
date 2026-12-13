package app.qsmusic.core.data

import app.qsmusic.core.data.spotify.SpotifyOpenWeb
import app.qsmusic.core.model.*
import org.junit.Assert.*
import org.junit.Test

class SpotifyPlaylistTest {
    private val list = "L".repeat(22)
    private val id = "s".repeat(22)
    private val artist = "a".repeat(22)
    private val album = "b".repeat(22)
    private val stub = Track(Source.Spotify, id, "Test", emptyList(), "", null, 178999)
    private fun page(key: String, entity: String) =
        """<script id="initialState">{"entities":{"items":{"$key":$entity}}}</script>"""

    @Test fun playlistDetailsUseTrackIdentityAndLargestCover() {
        val entry = """{"uri":"spotify:track:$id","identityTrait":{"name":"Test","contentHierarchyParent":{"uri":"spotify:album:$album","identityTrait":{"name":"Record"}},"contributors":{"items":[{"name":"Singer","uri":"spotify:artist:$artist"}]}},"visualIdentityTrait":{"squareCoverImage":{"image":{"data":{"sources":[{"url":"large","maxWidth":640},{"url":"small","maxWidth":64}]}}}}}"""
        val html = page("spotify:playlist:$list", """{"content":{"items":[{"itemV3":{"data":$entry}}]}}""")
        val full = SpotifyOpenWeb.playlistPage(html, list)
        val missing = stub.copy(id = "t".repeat(22))
        val merged = SpotifyOpenWeb.mergeTracks(listOf(missing, stub, stub), full)
        assertEquals(missing, merged.first())
        assertEquals(3, merged.size)
        assertEquals("large", merged.last().coverUrl)
        assertEquals("spotify:$album", merged.last().albumId)
        assertEquals("spotify:$artist", merged.last().artists.single().id)
        assertEquals(178999L, merged.last().durationMs)
    }

    @Test fun embedNeverUsesPlaylistImageForSong() {
        val html = """<script id="__NEXT_DATA__">{"props":{"pageProps":{"state":{"data":{"entity":{"uri":"spotify:playlist:$list","coverArt":{"sources":[{"url":"wrong"}]},"trackList":[{"uri":"spotify:track:$id","title":"Test","duration":111}]}}}}}}</script>"""
        assertNull(SpotifyOpenWeb.tracks(html, list).single().coverUrl)
    }

    @Test fun trackPageDoesNotUseUnrelatedEntities() {
        val data = """{"albumOfTrack":{"uri":"spotify:album:$album","name":"Record","coverArt":{"sources":[{"width":640,"url":"art"}]}},"firstArtist":{"items":[{"uri":"spotify:artist:$artist","profile":{"name":"Singer"}}]}}"""
        val html = page("spotify:track:$id", data)
        assertEquals("Singer", SpotifyOpenWeb.trackPage(html, stub)?.artistText)
        assertEquals("art", SpotifyOpenWeb.trackPage(html, stub)?.coverUrl)
        assertNull(SpotifyOpenWeb.trackPage(html, stub.copy(id = "other")))
    }
}
