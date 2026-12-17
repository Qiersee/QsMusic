package app.qsmusic.core.data.search

import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.spotify.SpotifyGateway
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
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
            val hit = withTimeoutOrNull(timeoutMs) { runCatching { searchOn(src, track) }.getOrNull() }
            if (hit != null) { cache[k] = hit; return hit }
            misses += k
        }
        return null
    }

    private suspend fun searchOn(src: Source, track: Track): Track? {
        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val queries = listOf("${track.title} $artist".trim(), "${cleanTitle(track.title)} $artist".trim()).distinct()
        for (q in queries) {
            val hits = when (src) {
                Source.Netease -> netease.searchSongs(q, limit = 10)
                Source.Spotify -> spotify.searchTracks(q)
                Source.Kugou -> kugou.searchSongs(q, 10)
                Source.QQ -> qq.searchSongs(q, 10)
                Source.AppleMusic -> apple.searchSongs(q)
                Source.YouTube -> youtube.searchSongs(q)
                Source.Bilibili -> bilibili.searchSongs(q, 10)
                Source.Qishui -> qishui.searchSongs(q, 10)
                Source.Local -> emptyList()
            }
            hits.firstOrNull { it.sameSongAs(track, 6_000) }?.let { return it }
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
