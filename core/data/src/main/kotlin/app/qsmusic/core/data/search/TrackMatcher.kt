package app.qsmusic.core.data.search

import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.spotify.SpotifyGateway
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.data.player.bestRecording
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
class TrackMatcher @Inject constructor(
    private val netease: NeteaseApi,
    private val spotify: SpotifyGateway,
    private val kugou: KugouApi,
    private val qq: QqMusicApi,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
) {
    private val cache = ConcurrentHashMap<String, Track>()
    private val misses = ConcurrentHashMap.newKeySet<String>()

    suspend fun find(track: Track, targets: List<Source>, timeoutMs: Long = 6_000): Track? {
        if (track.source in targets) return track
        for (src in targets) {
            val k = "${track.key}>${src.name}"
            cache[k]?.let { return it }
            if (k in misses) continue
            val hit = try {
                withTimeoutOrNull(timeoutMs) {
                    searchOn(src, track).also { if (it == null) misses += k }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (hit != null) { cache[k] = hit; return hit }
        }
        return null
    }

    private suspend fun lookup(block: suspend () -> Track?): Track? = try {
        withTimeoutOrNull(2600L) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun alternative(
        track: Track, targets: List<Source>, tried: Set<String>, searchOrigin: Boolean,
    ): Track? = withTimeoutOrNull(9000L) {
        for (target in targets) {
            if (target == track.source) {
                val linked = lookup {
                    val versions = when (target) {
                        Source.Netease -> netease.replacements(track)
                        Source.Spotify -> listOfNotNull(spotify.relink(track))
                        Source.AppleMusic -> apple.equivalentSongs(track.id)
                        else -> emptyList()
                    }
                    track.bestRecording(versions, target, tried)
                }
                if (linked != null) return@withTimeoutOrNull linked
                if (!searchOrigin) continue
            }
            val hit = lookup { searchOn(target, track, tried) }
            if (hit != null) return@withTimeoutOrNull hit
        }
        null
    }

    private suspend fun searchOn(src: Source, track: Track, tried: Set<String>? = null): Track? {
        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val queries = buildList {
            add("${track.title} $artist".trim())
            add("${cleanTitle(track.title)} $artist".trim())
            // Some title-only results are absent from an artist-qualified query. Still enforce
            // the same recording checks and exclude the IDs already attempted.
            if (tried != null && src == Source.Qishui && track.source == src) add(track.title.trim())
        }.filter(String::isNotBlank).distinct()
        for (q in queries) {
            val hits = when (src) {
                Source.Netease -> if (tried != null) netease.recordingCandidates(q) else netease.searchSongs(q, limit = 10)
                Source.Spotify -> spotify.searchTracks(q)
                Source.Kugou -> kugou.searchSongs(q, 10)
                Source.QQ -> qq.searchSongs(q, 10)
                Source.AppleMusic -> apple.searchSongs(q)
                Source.YouTube -> youtube.searchSongs(q)
                Source.Bilibili -> bilibili.searchSongs(q, 10)
                Source.Qishui -> if (tried != null && track.source == src) qishui.recordingCandidates(q) else qishui.searchSongs(q, 10)
                Source.Local -> emptyList()
            }
            val hit = if (tried == null) hits.firstOrNull { it.sameSongAs(track, 6_000) }
                else track.bestRecording(hits, src, tried)
            if (hit != null) return hit
        }
        return null
    }
}

internal fun cleanTitle(s: String): String =
    s.replace(Regex("\\s*[-–—]\\s*(Remaster|Live|Acoustic|Radio Edit|Deluxe|Single Version).*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("[（(\\[【].*?[)）\\]】]"), "")
        .trim()

private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
    .replace(Regex("[（(\\[【].*?[)）\\]】]"), "").replace(Regex("[\\s\\p{Punct}·・]"), "")

fun Track.sameSongAs(other: Track, toleranceMs: Long): Boolean {
    if (norm(cleanTitle(title)) != norm(cleanTitle(other.title))) return false
    val mine = artists.map { norm(it.name) }.toSet()
    if (other.artists.none { norm(it.name) in mine }) return false
    return durationMs == 0L || other.durationMs == 0L || abs(durationMs - other.durationMs) < toleranceMs
}
