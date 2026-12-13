package app.qsmusic.core.recommend

import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RecommendEngineTest {

    @Test
    fun canonicalKeyUnifiesCrossPlatformSameRecording() {
        val netease = Track(
            source = Source.Netease,
            id = "123",
            title = "晴天 (Live)",
            artists = listOf(Artist("1", "周杰伦")),
            album = "叶惠美",
            coverUrl = null,
            durationMs = 269_000L,
        )
        val spotify = Track(
            source = Source.Spotify,
            id = "sp1",
            title = "晴天 - Remastered",
            artists = listOf(Artist("2", "周杰伦")),
            album = "Ye Hui Mei",
            coverUrl = null,
            durationMs = 270_000L,
        )
        val other = Track(
            source = Source.QQ,
            id = "q1",
            title = "七里香",
            artists = listOf(Artist("3", "周杰伦")),
            album = "七里香",
            coverUrl = null,
            durationMs = 299_000L,
        )
        assertEquals(TrackIdentity.canonicalKey(netease), TrackIdentity.canonicalKey(spotify))
        assertNotEquals(TrackIdentity.canonicalKey(netease), TrackIdentity.canonicalKey(other))
    }

    @Test
    fun behaviorClassifierDistinguishesValidListenFromEarlySkip() {
        assertEquals(
            BehaviorType.CompletePlay,
            BehaviorClassifier.classifyPlayback(listenedMs = 190_000L, durationMs = 220_000L, userSkipped = false, playedWithin24h = false),
        )
        assertEquals(
            BehaviorType.Replay,
            BehaviorClassifier.classifyPlayback(listenedMs = 190_000L, durationMs = 220_000L, userSkipped = false, playedWithin24h = true),
        )
        assertEquals(
            BehaviorType.EarlySkip,
            BehaviorClassifier.classifyPlayback(listenedMs = 8_000L, durationMs = 220_000L, userSkipped = true, playedWithin24h = false),
        )
        assertEquals(
            BehaviorType.SubstantialPlay,
            BehaviorClassifier.classifyPlayback(listenedMs = 60_000L, durationMs = 220_000L, userSkipped = true, playedWithin24h = false),
        )
        assertEquals(
            BehaviorType.MidSkip,
            BehaviorClassifier.classifyPlayback(listenedMs = 30_000L, durationMs = 220_000L, userSkipped = true, playedWithin24h = false),
        )
    }
}
