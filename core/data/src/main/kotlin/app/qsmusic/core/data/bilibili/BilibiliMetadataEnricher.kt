package app.qsmusic.core.data.bilibili

import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Enriches Bilibili video tracks with clean song title, official artist(s), album, and square cover
 * matched from music platforms (NetEase / QQ / KuGou), while preserving the original uploader & raw title.
 */
@Singleton
class BilibiliMetadataEnricher @Inject constructor(
    private val netease: NeteaseApi,
    private val qq: QqMusicApi,
    private val kugou: KugouApi,
    private val settings: SettingsRepository,
) {
    private data class EnrichedMeta(
        val title: String,
        val artists: List<Artist>,
        val album: String,
        val albumId: String?,
        val coverUrl: String?,
    )

    private val cache = ConcurrentHashMap<String, EnrichedMeta>()
    private val misses = ConcurrentHashMap.newKeySet<String>()
    private val slots = Semaphore(6)

    /** Fast, zero-network enrichment using peer tracks already returned by other platforms during search. */
    fun matchFromPeers(track: Track, peers: List<Track>, query: String = ""): Track {
        if (track.source != Source.Bilibili) return track
        cache[track.id]?.let { return apply(track, it) }
        val raw = track.rawTitle ?: track.title
        val normRaw = norm(raw)
        if (normRaw.isBlank()) return track
        val normQuery = norm(query)

        val best = peers
            .asSequence()
            .filter { it.source != Source.Bilibili }
            .mapNotNull { peer ->
                val score = scorePeer(normRaw, track.durationMs, peer, normQuery)
                if (score > 0) peer to score else null
            }
            .maxByOrNull { it.second }
            ?.first ?: return track

        val meta = best.toEnriched()
        cache[track.id] = meta
        return apply(track, meta)
    }

    /** Returns cached enriched version if already resolved, otherwise the original track. */
    fun cached(track: Track): Track {
        if (track.source != Source.Bilibili) return track
        return cache[track.id]?.let { apply(track, it) } ?: track
    }

    /** Resolves clean song metadata from other music platforms, cached per bvid. */
    suspend fun enrich(track: Track): Track {
        if (track.source != Source.Bilibili) return track
        cache[track.id]?.let { return apply(track, it) }
        if (track.id in misses) return track

        val raw = track.rawTitle ?: track.title
        val normRaw = norm(raw)
        if (normRaw.length < 2) {
            misses += track.id
            return track
        }

        val candidates = extractQueries(raw)
        if (candidates.isEmpty()) {
            misses += track.id
            return track
        }

        var anySucceeded = false
        val resolved = slots.withPermit {
            cache[track.id]?.let { return@withPermit it }
            if (track.id in misses) return@withPermit null
            withContext(Dispatchers.IO) {
                val cfg = settings.currentSettings()
                val order = cfg.searchPriority.filter {
                    it in setOf(Source.Netease, Source.QQ, Source.Kugou) &&
                        cfg.isFeatureEnabled(it, PlatformFeature.Search)
                }.ifEmpty { listOf(Source.Netease, Source.QQ, Source.Kugou) }

                for (q in candidates) {
                    val normQ = norm(q)
                    for (src in order) {
                        val outcome = withTimeoutOrNull(4_500L) {
                            runCatching {
                                when (src) {
                                    Source.Netease -> netease.searchSongs(q, limit = 8)
                                    Source.QQ -> qq.searchSongs(q, 8)
                                    Source.Kugou -> kugou.searchSongs(q, 8)
                                    else -> emptyList()
                                }
                            }
                        }
                        if (outcome?.isSuccess == true) anySucceeded = true
                        val hits = outcome?.getOrNull().orEmpty()

                        val best = hits.mapNotNull { peer ->
                            val s = scorePeer(normRaw, track.durationMs, peer, normQ)
                            if (s >= 25) peer to s else null
                        }.maxByOrNull { it.second }?.first

                        if (best != null) return@withContext best.toEnriched()
                    }
                }
                null
            }
        }

        if (resolved != null) {
            cache[track.id] = resolved
            return apply(track, resolved)
        }
        if (anySucceeded) misses += track.id
        return track
    }

    private fun Track.toEnriched() = EnrichedMeta(
        title = title,
        artists = artists,
        album = album,
        albumId = albumId,
        coverUrl = coverUrl,
    )

    private fun apply(track: Track, meta: EnrichedMeta): Track = track.copy(
        title = meta.title,
        artists = meta.artists.ifEmpty { track.artists },
        album = meta.album.ifBlank { track.album },
        albumId = meta.albumId ?: track.albumId,
        coverUrl = meta.coverUrl ?: track.coverUrl,
        uploader = track.uploader ?: track.artists.firstOrNull(),
        rawTitle = track.rawTitle ?: track.title,
        rawCoverUrl = track.rawCoverUrl ?: track.coverUrl,
    )

    private fun scorePeer(normRaw: String, biliDurationMs: Long, peer: Track, normQuery: String): Int {
        val normTitle = norm(cleanSongTitle(peer.title))
        if (normTitle.length < 2) return 0
        if (normTitle !in normRaw) return 0

        var score = 20
        if (normTitle.length >= 4) score += 8
        if (normQuery.isNotBlank() && (normTitle == normQuery || normQuery in normTitle)) score += 12

        val artistMatch = peer.artists.any { a ->
            val na = norm(a.name)
            na.length >= 2 && na in normRaw
        }
        if (artistMatch) score += 35

        if (biliDurationMs > 0L && peer.durationMs > 0L) {
            val diff = abs(biliDurationMs - peer.durationMs)
            if (diff <= 15_000L) score += 15
            else if (diff <= 35_000L) score += 6
            else if (!artistMatch && diff > 90_000L) return 0
        }

        // Short 2-char titles without artist match or close duration are too ambiguous
        if (normTitle.length <= 2 && !artistMatch && score < 35) return 0
        return score
    }

    /** Extracts 1–2 high-signal search queries from noisy Bilibili video titles. */
    private fun extractQueries(raw: String): List<String> {
        val out = LinkedHashSet<String>()

        val quoted = Regex("""[《「『]([^》」』]{1,40})[》」』]""").find(raw)
        if (quoted != null) {
            val song = quoted.groupValues[1].trim()
            val before = stripNoise(raw.substring(0, quoted.range.first))
            val after = stripNoise(raw.substring(quoted.range.last + 1))
            val artist = extractLikelyArtist(before).ifBlank { extractLikelyArtist(after) }
            if (song.isNotBlank() && artist.isNotBlank()) out += "$song $artist"
            if (song.isNotBlank()) out += song
        }

        val cleaned = stripBracketsAndTags(raw)
        val dashParts = cleaned.split(Regex("""\s*[-–—|｜/]\s*"""))
            .map { stripNoise(it) }
            .filter { it.length in 1..30 }
        if (dashParts.size >= 2) {
            out += "${dashParts[0]} ${dashParts[1]}"
        }

        // 3. Fallback: cleaned title if reasonably compact
        val compact = stripNoise(cleaned)
        if (compact.length in 2..32) out += compact

        return out.take(2)
    }

    private fun stripBracketsAndTags(s: String): String =
        s.replace(Regex("""[【\[（(][^】\]）)]*[】\]）)]"""), " ")
            .replace(Regex("""(?i)\b(hi-?res|flac|4k|8k|60fps|hd|mv|pv|live|official|audio|video|cover|hq|sq|dolby|atmos|aac|mp3|1080p)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun stripNoise(s: String): String =
        stripBracketsAndTags(s)
            .replace(Regex("""(无损音质|无损|纯享版|纯享|现场版|现场|高音质|高清|官方|完整版|录音棚|试听|翻唱|伴奏|歌词版|动态歌词|环绕声|全景声|大声听|耳机党|戴上耳机)"""), " ")
            .replace(Regex("""^.*[听看享]\s+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun extractLikelyArtist(segment: String): String {
        val tokens = segment.split(Regex("""[\s,，、·/]+""")).filter { it.length in 2..16 }
        return tokens.lastOrNull().orEmpty()
    }

    private fun cleanSongTitle(s: String): String =
        s.replace(Regex("""[（(\[【].*?[)）\]】]"""), "").trim()

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKC)
            .lowercase()
            .replace(Regex("""[\s\p{Punct}·・《》「」『』【】（）()]"""), "")
}
