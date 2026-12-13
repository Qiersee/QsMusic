package app.qsmusic.core.data.search

import app.qsmusic.core.model.UiText

import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyGateway
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.SearchHit
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class UnifiedResult(
    val hits: List<SearchHit>,
    val errors: Map<Source, String>,
)

@Singleton
class UnifiedSearch @Inject constructor(
    private val netease: NeteaseApi,
    private val spotify: SpotifyGateway,
    private val kugou: KugouApi,
    private val qq: QqMusicApi,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val settings: SettingsRepository,
) {
    suspend fun search(query: String): UnifiedResult = coroutineScope {
        val cfg = settings.currentSettings()
        val nJob = if (cfg.isFeatureEnabled(Source.Netease, PlatformFeature.Search)) async { runCatching { netease.searchSongs(query) } } else null
        val sJob = if (cfg.isFeatureEnabled(Source.Spotify, PlatformFeature.Search)) async { runCatching { spotify.searchTracks(query) } } else null
        val kJob = if (cfg.isFeatureEnabled(Source.Kugou, PlatformFeature.Search)) async { runCatching { kugou.searchSongs(query) } } else null
        val qJob = if (cfg.isFeatureEnabled(Source.QQ, PlatformFeature.Search)) async { runCatching { qq.searchSongs(query) } } else null

        val aJob = if (cfg.isFeatureEnabled(Source.AppleMusic, PlatformFeature.Search)) async { timed { apple.searchSongs(query) } } else null
        val yJob = if (cfg.isFeatureEnabled(Source.YouTube, PlatformFeature.Search)) async { timed { youtube.searchSongs(query) } } else null
        val n = nJob?.await() ?: Result.success(emptyList())
        val s = sJob?.await() ?: Result.success(emptyList())
        val k = kJob?.await() ?: Result.success(emptyList())
        val q = qJob?.await() ?: Result.success(emptyList())
        val a = aJob?.await() ?: Result.success(emptyList())
        val y = yJob?.await() ?: Result.success(emptyList())
        val errors = buildMap {
            n.exceptionOrNull()?.let { put(Source.Netease, it.message ?: UiText.SearchFailed()) }
            s.exceptionOrNull()?.let { put(Source.Spotify, it.message ?: UiText.SearchFailed()) }
            k.exceptionOrNull()?.let { put(Source.Kugou, it.message ?: UiText.SearchFailed()) }
            q.exceptionOrNull()?.let { put(Source.QQ, it.message ?: UiText.SearchFailed()) }
            a.exceptionOrNull()?.let { put(Source.AppleMusic, it.message ?: UiText.SearchFailed()) }
            y.exceptionOrNull()?.let { put(Source.YouTube, it.message ?: UiText.SearchFailed()) }
        }
        UnifiedResult(

            merge(
                cfg.searchPriority.map { src ->
                    when (src) {
                        Source.Netease -> n
                        Source.QQ -> q
                        Source.Kugou -> k
                        Source.Spotify -> s
                        Source.AppleMusic -> a
                        Source.YouTube -> y
                    }.getOrDefault(emptyList())
                },
                cfg.playbackPriority,
            ),
            errors,
        )
    }

    private suspend fun timed(block: suspend () -> List<Track>): Result<List<Track>> =
        runCatching { kotlinx.coroutines.withTimeout(8_000) { block() } }
            .recoverCatching { e -> if (e is kotlinx.coroutines.TimeoutCancellationException) throw java.io.IOException(UiText.ConnectionTimedOut()) else throw e }

    private fun merge(lists: List<List<Track>>, playback: List<Source>): List<SearchHit> {
        val groups = mutableListOf<MutableList<Track>>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                val track = list.getOrNull(i) ?: continue
                val existing = groups.firstOrNull { g -> g.none { it.source == track.source } && g.first().isSameSongAs(track) }
                if (existing != null) existing += track else groups += mutableListOf(track)
            }
        }
        return groups.map { g ->
            val sorted = g.sortedBy { t -> playback.indexOf(t.source).let { if (it < 0) Int.MAX_VALUE else it } }
            SearchHit(sorted.first(), sorted.drop(1))
        }
    }

    private fun Track.isSameSongAs(other: Track): Boolean {
        if (normalize(title) != normalize(other.title)) return false
        val mine = artists.map { normalize(it.name) }.toSet()
        val theirs = other.artists.map { normalize(it.name) }.toSet()
        if (mine.intersect(theirs).isEmpty()) return false
        return durationMs == 0L || other.durationMs == 0L || abs(durationMs - other.durationMs) < 5_000
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC)
            .lowercase()
            .replace(Regex("[（(\\[【].*?[)）\\]】]"), "")
            .replace(Regex("[\\s\\p{Punct}·・]"), "")
}
