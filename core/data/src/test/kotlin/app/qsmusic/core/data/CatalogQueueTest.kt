package app.qsmusic.core.data

import app.qsmusic.core.data.applemusic.AppleLookup
import app.qsmusic.core.data.artist.RelatedCatalog
import app.qsmusic.core.data.library.mixPlatformQueues
import app.qsmusic.core.data.spotify.SpotifyOpenWeb
import app.qsmusic.core.model.*
import org.junit.Assert.*
import org.junit.Test

class CatalogQueueTest {
    @Test fun albumAndSongShareAppleCatalogIds() {
        val response = AppleLookup("""{"results":[
            {"wrapperType":"collection","collectionId":23,"collectionName":"唱片","artistId":5,"artistName":"歌手"},
            {"kind":"song","trackName":"歌曲","trackId":123,"artistId":5,"artistName":"歌手","collectionId":23,"trackTimeMillis":30000},
            {"kind":"music-video","trackName":"片段","trackId":456}
        ]}""")
        val song = response.songs().single()
        assertEquals("123", song.id)
        assertEquals("am:23", song.albumId)
        assertEquals(response.albums().single().id, song.albumId)
        assertEquals("am:5", song.artists.single().id)
        assertEquals(30000L, song.durationMs)
    }

    @Test fun routeKeysRoundTripUnicode() {
        val key = RelatedCatalog.key(Source.Kugou, "A/B: C?", "歌手 & 组合")
        assertFalse(key.contains("/"))
        assertEquals(listOf("A/B: C?", "歌手 & 组合", ""), RelatedCatalog.fields(key))
    }

    @Test fun mixPreservesQueueOrderAndSkipsDuplicateIds() {
        fun song(s: Source, id: String) = Track(s, id, id, emptyList(), "", null, 200000)
        val a = song(Source.AppleMusic, "1")
        val b = song(Source.Spotify, "1")
        val c = song(Source.Spotify, "2")
        assertEquals(listOf(b,a,c), mixPlatformQueues(listOf(listOf(b,c,b), emptyList(), listOf(a))))
        assertEquals(listOf(b,c), mixPlatformQueues(listOf(listOf(b,c))))
        assertTrue(mixPlatformQueues(emptyList()).isEmpty())
    }

    @Test fun personalPlaylistsPrecedeEditorialAndPublicRows() {
        fun list(id: String) = Playlist(Source.Spotify, id, id, null, 0, "Spotify")
        val daily = list("Daily Mix 3")
        val weekly = list("每週新發現")
        val editorial = (1..8).map { list("editorial$it") }
        val ranked = SpotifyOpenWeb.rank(editorial + daily + weekly, listOf(daily, list("radio")))
        assertEquals(listOf(daily, weekly), ranked.take(2))
        assertEquals(1, ranked.count { it == daily })
        assertTrue(ranked.contains(list("radio")))
    }
}
