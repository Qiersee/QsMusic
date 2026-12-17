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

/** Searches all services (NetEase, Spotify, KuGou, QQ Music, Apple Music, YouTube Music) in parallel and merges identical recordings. */
@Singleton
class UnifiedSearch @Inject constructor(
    private val netease: NeteaseApi,
    private val spotify: SpotifyGateway,
    private val kugou: KugouApi,
    private val qq: QqMusicApi,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
    private val bilibiliEnricher: app.qsmusic.core.data.bilibili.BilibiliMetadataEnricher,
    private val settings: SettingsRepository,
) {
    suspend fun search(query: String, onlySource: Source? = null): UnifiedResult = coroutineScope {
        val cfg = settings.currentSettings()
        fun allowed(s: Source) = if (onlySource != null) s == onlySource else cfg.isFeatureEnabled(s, PlatformFeature.Search)
        // Direct Bilibili BV/AV/b23.tv link resolution (expands multi-P parts cleanly)
        if (allowed(Source.Bilibili)) {
            val directBili = runCatching { bilibili.resolveDirectInput(query) }.getOrNull()
            if (!directBili.isNullOrEmpty()) {
                return@coroutineScope UnifiedResult(
                    hits = directBili.map { SearchHit(it) },
                    errors = emptyMap(),
                )
            }
        }
        val nJob = if (allowed(Source.Netease)) async { runCatching { netease.searchSongs(query) } } else null
        val sJob = if (allowed(Source.Spotify)) async { runCatching { spotify.searchTracks(query) } } else null
        val kJob = if (allowed(Source.Kugou)) async { runCatching { kugou.searchSongs(query) } } else null
        val qJob = if (allowed(Source.QQ)) async { runCatching { qq.searchSongs(query) } } else null
        val aJob = if (allowed(Source.AppleMusic)) async { timed { apple.searchSongs(query) } } else null
        val yJob = if (allowed(Source.YouTube)) async { timed { youtube.searchSongs(query) } } else null
        val bJob = if (allowed(Source.Bilibili)) async { timed { bilibili.searchSongs(query) } } else null
        val qsJob = if (allowed(Source.Qishui)) async { timed { qishui.searchSongs(query) } } else null
        val n = nJob?.await() ?: Result.success(emptyList())
        val s = sJob?.await() ?: Result.success(emptyList())
        val k = kJob?.await() ?: Result.success(emptyList())
        val q = qJob?.await() ?: Result.success(emptyList())
        val a = aJob?.await() ?: Result.success(emptyList())
        val y = yJob?.await() ?: Result.success(emptyList())
        val rawB = bJob?.await() ?: Result.success(emptyList())
        val qs = qsJob?.await() ?: Result.success(emptyList())
        val peers = n.getOrDefault(emptyList()) + q.getOrDefault(emptyList()) + k.getOrDefault(emptyList()) +
            s.getOrDefault(emptyList()) + a.getOrDefault(emptyList()) + y.getOrDefault(emptyList())
        val b = rawB.map { list -> list.map { t -> bilibiliEnricher.matchFromPeers(t, peers, query) } }
        val normQ = normalize(query)
        val artistMatches = peers.count { t -> t.artists.any { normalize(it.name) == normQ } }
        val titleMatches = peers.count { t -> normalize(t.title) == normQ }
        val demoteBilibili = normQ.length >= 2 && artistMatches >= 3 && artistMatches > titleMatches
        val errors = buildMap {
            n.exceptionOrNull()?.let { put(Source.Netease, it.message ?: UiText.SearchFailed()) }
            s.exceptionOrNull()?.let { put(Source.Spotify, it.message ?: UiText.SearchFailed()) }
            k.exceptionOrNull()?.let { put(Source.Kugou, it.message ?: UiText.SearchFailed()) }
            q.exceptionOrNull()?.let { put(Source.QQ, it.message ?: UiText.SearchFailed()) }
            a.exceptionOrNull()?.let { put(Source.AppleMusic, it.message ?: UiText.SearchFailed()) }
            y.exceptionOrNull()?.let { put(Source.YouTube, it.message ?: UiText.SearchFailed()) }
            b.exceptionOrNull()?.let { put(Source.Bilibili, it.message ?: UiText.SearchFailed()) }
            qs.exceptionOrNull()?.let { put(Source.Qishui, it.message ?: UiText.SearchFailed()) }
        }
        val merged = merge(
            cfg.searchPriority.map { src ->
                when (src) {
                    Source.Netease -> n
                    Source.QQ -> q
                    Source.Kugou -> k
                    Source.Spotify -> s
                    Source.AppleMusic -> a
                    Source.YouTube -> y
                    Source.Bilibili -> b
                    Source.Qishui -> qs
                    Source.Local -> Result.success(emptyList())
                }.getOrDefault(emptyList())
            },
            cfg.playbackPriority,
        )
        val ordered = if (demoteBilibili) {
            val (biliOnly, others) = merged.partition { it.primary.source == Source.Bilibili && it.alternatives.isEmpty() }
            others + biliOnly
        } else {
            merged
        }
        UnifiedResult(ordered, errors)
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
