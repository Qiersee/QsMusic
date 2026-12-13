package app.qsmusic.core.data

import app.qsmusic.core.data.player.PlaybackProgress
import app.qsmusic.core.data.player.PlaybackProgress.Action
import app.qsmusic.core.data.spotify.SpotifyOpenWeb
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ExternalPlaybackTest {
    @Test fun frozenSamplesDoNotHideStall() {
        val p = PlaybackProgress()
        p.start(10, 45000)
        assertFalse(p.sample(15, 1000))
        assertTrue(p.sample(100, 45100))
        assertFalse(p.sample(8000, 45100))
        assertEquals(Action.WAIT, p.check(10099, 30000))
        assertEquals(Action.RELOAD, p.check(10100, 30000))
        assertEquals(45100L, p.position)
        assertFalse(p.sample(9500, 49000))
        assertEquals(Action.PAUSE, p.check(40100, 30000))
    }

    @Test fun newTrackResetsRecoveryBudget() {
        val p = PlaybackProgress()
        p.start(1, 0)
        assertEquals(Action.RELOAD, p.check(45001, 45000))
        p.start(46000, 0)
        assertFalse(p.sample(45999, 30000))
        assertEquals(Action.RELOAD, p.check(91000, 45000))
    }

    @Test fun mixShelvesAndIgnoreNonPlaylists() {
        fun item(id: String) = """{"uri":"spotify:playlist:${id.repeat(22)}","title":"$id"}"""
        val json = """{"home":{"data":{"sections":[{"items":[${item("a")},${item("b")},{}]},{"items":[${item("c")},${item("a")}]}]}}}"""
        val html = """<script id="initialState" type="text/plain">${Base64.getEncoder().encodeToString(json.toByteArray())}</script>"""
        assertEquals(listOf("a","c","b"), SpotifyOpenWeb.home(html).map { it.name })
        assertTrue(SpotifyOpenWeb.home("<html/>").isEmpty())
    }

    @Test fun embedRequiresMatchingPlaylistAndPlayableDuration() {
        val id = "a".repeat(22)
        val html = """<script id="__NEXT_DATA__">{"props":{"pageProps":{"state":{"data":{"entity":{"uri":"spotify:playlist:$id","trackList":[{"uri":"spotify:track:$id","title":"Example","duration":123456},{"uri":"spotify:track:$id","title":"Missing duration"}]}}}}}}</script>"""
        assertTrue(SpotifyOpenWeb.tracks(html, "other").isEmpty())
        assertEquals(123456L, SpotifyOpenWeb.tracks(html, id).single().durationMs)
    }
}
