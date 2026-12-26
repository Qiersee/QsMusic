package app.qsmusic.core.data.search

import app.qsmusic.core.data.classifyDataError
import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyGateway
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.SearchHit
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import kotlin.math.abs
import javax.inject.Inject
import javax.inject.Singleton

data class UnifiedResult(
    val hits: List<SearchHit>,
    val errors: Map<Source, String>,
)

data class SourceSearchOutcome(
    val attemptedSources: List<Source>,
    val succeededTracks: Map<Source, List<Track>>,
    val failedSources: Map<Source, DiagnosticDetail>,
    val directResolved: Boolean = false,
    val directHits: List<SearchHit> = emptyList(),
)

fun mergeUnifiedTracks(
    query: String,
    succeededTracks: Map<Source, List<Track>>,
    searchPriority: List<Source>,
    playbackPriority: List<Source>,
    matchBilibili: (Track, List<Track>, String) -> Track = { track, _, _ -> track },
): List<SearchHit> {
    val peers = listOf(Source.Netease, Source.QQ, Source.Kugou, Source.Spotify, Source.AppleMusic, Source.YouTube)
        .flatMap { succeededTracks[it].orEmpty() }
    val normQ = normalizeName(query)
    val artistMatches = peers.count { t -> t.artists.any { normalizeName(it.name) == normQ } }
    val titleMatches = peers.count { t -> normalizeName(t.title) == normQ }
    val demoteBilibili = normQ.length >= 2 && artistMatches >= 3 && artistMatches > titleMatches
    val orderedSources = (searchPriority + succeededTracks.keys).distinct()
    val lists = orderedSources.map { source ->
        val tracks = succeededTracks[source].orEmpty()
        if (source == Source.Bilibili) tracks.map { matchBilibili(it, peers, query) }
        else tracks
    }
    val merged = mergeBySong(lists, playbackPriority)
    return if (demoteBilibili) {
        val (biliOnly, others) = merged.partition { it.primary.source == Source.Bilibili && it.alternatives.isEmpty() }
        others + biliOnly
    } else {
        merged
    }
}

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
    suspend fun searchSources(
        query: String,
        sources: List<Source>,
        allowDirectLink: Boolean = true,
        onSongs: (Source, List<Track>) -> Unit = { _, _ -> },
    ): SourceSearchOutcome = coroutineScope {
        val targets = sources.filter { it != Source.Local }.distinct()
        if (targets.isEmpty()) {
            return@coroutineScope SourceSearchOutcome(
                attemptedSources = emptyList(),
                succeededTracks = emptyMap(),
                failedSources = emptyMap(),
            )
        }
        // Direct Bilibili BV/AV/b23.tv link resolution (expands multi-P parts cleanly)
        if (allowDirectLink && Source.Bilibili in targets) {
            val directBili = try {
                bilibili.resolveDirectInput(query)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (!directBili.isNullOrEmpty()) {
                return@coroutineScope SourceSearchOutcome(
                    attemptedSources = listOf(Source.Bilibili),
                    succeededTracks = mapOf(Source.Bilibili to directBili),
                    failedSources = emptyMap(),
                    directResolved = true,
                    directHits = directBili.map { SearchHit(it) },
                )
            }
        }
        val result = querySources(
            targets,
            timeoutMs = {
                when (it) {
                    Source.AppleMusic, Source.YouTube, Source.Bilibili, Source.Qishui -> 8_000L
                    else -> null
                }
            },
        ) { source ->
            when (source) {
                Source.Netease -> netease.searchSongs(query)
                Source.Spotify -> spotify.searchTracks(query)
                Source.Kugou -> kugou.searchSongs(query)
                Source.QQ -> qq.searchSongs(query)
                Source.AppleMusic -> apple.searchSongs(query)
                Source.YouTube -> youtube.searchSongs(query)
                Source.Bilibili -> bilibili.searchSongs(query)
                Source.Qishui -> qishui.searchSongs(query)
                Source.Local -> emptyList()
            }.also { tracks -> if (tracks.isNotEmpty()) onSongs(source, tracks) }
        }
        val failures = result.failures.mapValues { (source, failure) ->
            classifyDataError(failure, source)
        }
        SourceSearchOutcome(
            attemptedSources = targets,
            succeededTracks = result.values,
            failedSources = failures,
        )
    }

    fun merge(
        query: String,
        succeededTracks: Map<Source, List<Track>>,
        searchPriority: List<Source>,
        playbackPriority: List<Source>,
    ): List<SearchHit> = mergeUnifiedTracks(
        query = query,
        succeededTracks = succeededTracks,
        searchPriority = searchPriority,
        playbackPriority = playbackPriority,
        matchBilibili = { track, peers, q -> bilibiliEnricher.matchFromPeers(track, peers, q) },
    )

    suspend fun search(query: String, onlySource: Source? = null): UnifiedResult = coroutineScope {
        val cfg = settings.currentSettings()
        val sources = if (onlySource != null) listOf(onlySource)
        else Source.entries.filter { it != Source.Local && cfg.isFeatureEnabled(it, PlatformFeature.Search) }
        val outcome = searchSources(query, sources, allowDirectLink = true)
        if (outcome.directResolved) {
            return@coroutineScope UnifiedResult(hits = outcome.directHits, errors = emptyMap())
        }
        val hits = merge(query, outcome.succeededTracks, cfg.searchPriority, cfg.playbackPriority)
        val errors = outcome.failedSources.mapValues { (_, detail) ->
            if (detail.kind == FailureKind.Timeout) UiText.ConnectionTimedOut()
            else UiText.SearchFailed()
        }
        UnifiedResult(hits, errors)
    }
}

private fun mergeBySong(lists: List<List<Track>>, playback: List<Source>): List<SearchHit> {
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
    if (normalizeName(title) != normalizeName(other.title)) return false
    val mine = artists.map { normalizeName(it.name) }.toSet()
    val theirs = other.artists.map { normalizeName(it.name) }.toSet()
    if (mine.intersect(theirs).isEmpty()) return false
    return durationMs == 0L || other.durationMs == 0L || abs(durationMs - other.durationMs) < 5_000
}

private fun normalizeName(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase()
        .replace(Regex("[（(\\[【].*?[)）\\]】]"), "")
        .replace(Regex("[\\s\\p{Punct}·・]"), "")

private data class SearchResults(val values: Map<Source, List<Track>>, val failures: Map<Source, Throwable>)

private suspend fun querySources(
    targets: List<Source>,
    timeoutMs: (Source) -> Long?,
    query: suspend (Source) -> List<Track>,
): SearchResults = coroutineScope {
    val tasks = targets.map { source ->
        async {
            val result = try {
                val limit = timeoutMs(source)
                val tracks = if (limit == null) query(source)
                    else withTimeoutOrNull(limit) { query(source) }
                        ?: throw app.qsmusic.core.data.SourceTimeoutException(limit)
                Result.success(tracks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            source to result
        }
    }
    val successes = linkedMapOf<Source, List<Track>>()
    val failures = linkedMapOf<Source, Throwable>()
    for ((source, result) in tasks.awaitAll()) result.fold({ successes[source] = it }, { failures[source] = it })
    SearchResults(successes, failures)
}
