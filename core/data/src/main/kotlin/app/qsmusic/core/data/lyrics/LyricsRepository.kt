package app.qsmusic.core.data.lyrics

import android.content.Context
import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.LyricsParser
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class LyricsRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val netease: NeteaseApi,
    private val kugou: KugouApi,
    private val qq: QqMusicApi,
    private val settings: SettingsRepository,
) {
    private val cache = ConcurrentHashMap<String, Lyrics>()
    private val offsetPrefs = context.getSharedPreferences("lyric_offsets", Context.MODE_PRIVATE)
    private val _offsets = MutableStateFlow(loadOffsets())

    val offsets: StateFlow<Map<String, Long>> = _offsets.asStateFlow()

    private fun loadOffsets(): Map<String, Long> =
        offsetPrefs.all.mapNotNull { (k, v) -> (v as? Number)?.toLong()?.takeIf { it != 0L }?.let { k to it } }.toMap()

    fun adjustOffset(trackKey: String, deltaMs: Long) {
        val next = ((_offsets.value[trackKey] ?: 0L) + deltaMs).coerceIn(-30_000L, 30_000L)
        if (next == 0L) {
            offsetPrefs.edit().remove(trackKey).apply()
            _offsets.update { it - trackKey }
        } else {
            offsetPrefs.edit().putLong(trackKey, next).apply()
            _offsets.update { it + (trackKey to next) }
        }
    }

    fun resetOffset(trackKey: String) {
        offsetPrefs.edit().remove(trackKey).apply()
        _offsets.update { it - trackKey }
    }
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lyricsFor(track: Track): Lyrics {
        val cfg = settings.currentSettings()
        if (!cfg.isFeatureEnabled(track.source, PlatformFeature.Lyrics)) return Lyrics.Empty
        cache[track.key]?.let { return it }
        fun allowed(src: Source) = src != track.source && cfg.isFeatureEnabled(src, PlatformFeature.Lyrics)
        val steps: List<Pair<Source?, suspend () -> Lyrics>> = listOf(
            track.source to { own(track) },
            Source.Netease to { if (allowed(Source.Netease)) borrow(track, { netease.searchSongs(it) }) { t -> netease.lyrics(t.id).let { r -> LyricsParser.fromNetease(r.lrc, r.yrc, r.translation) } } else Lyrics.Empty },
            Source.QQ to { if (allowed(Source.QQ)) borrow(track, { qq.searchSongs(it, 10) }) { t -> qq.lyrics(t.id).let { (lrc, trans) -> if (lrc != null) LyricsParser.fromNetease(lrc, null, trans) else Lyrics.Empty } } else Lyrics.Empty },
            Source.Kugou to { if (allowed(Source.Kugou)) borrow(track, { kugou.searchSongs(it, 10) }) { t -> kugou.lyrics(t.id, t.title, t.durationMs)?.let { LyricsParser.fromNetease(it, null, null) } ?: Lyrics.Empty } else Lyrics.Empty },
            null to { fetchLrclib(track) },
        )
        for ((src, step) in steps) {
            val l = runCatching { step() }.getOrDefault(Lyrics.Empty)
            if (l.lines.isNotEmpty()) {
                val tagged = l.copy(source = src)
                cache[track.key] = tagged
                return tagged
            }
        }
        return Lyrics.Empty
    }

    private suspend fun own(track: Track): Lyrics = when (track.source) {
        Source.Netease -> netease.lyrics(track.id).let { LyricsParser.fromNetease(it.lrc, it.yrc, it.translation) }
        Source.Kugou -> kugou.lyrics(track.id, track.title, track.durationMs)?.let { LyricsParser.fromNetease(it, null, null) } ?: Lyrics.Empty
        Source.QQ -> qq.lyrics(track.id).let { (lrc, trans) -> if (lrc != null) LyricsParser.fromNetease(lrc, null, trans) else Lyrics.Empty }
        Source.Spotify, Source.AppleMusic, Source.YouTube -> Lyrics.Empty
    }

    private suspend fun borrow(track: Track, search: suspend (String) -> List<Track>, lyricsOf: suspend (Track) -> Lyrics): Lyrics {
        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val queries = listOfNotNull(
            "${track.title} $artist".trim().takeIf { it.isNotBlank() },
            "${cleanTitle(track.title)} $artist".trim().takeIf { it.isNotBlank() },
        ).distinct()
        for (q in queries) {
            val hits = runCatching { search(q) }.getOrDefault(emptyList())
            val twin = hits.firstOrNull { it.isTwinOf(track, 5_000) } ?: hits.firstOrNull { it.isTwinOf(track, 20_000) } ?: continue
            val parsed = runCatching { lyricsOf(twin) }.getOrDefault(Lyrics.Empty)
            if (parsed.lines.isNotEmpty()) return parsed
        }
        return Lyrics.Empty
    }

    private suspend fun fetchLrclib(track: Track): Lyrics = withContext(Dispatchers.IO) {
        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val title = cleanTitle(track.title).ifBlank { track.title }

        val exact = runCatching {
            val url = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", artist)
                .apply {
                    if (track.album.isNotBlank()) addQueryParameter("album_name", track.album)
                    if (track.durationMs > 0) addQueryParameter("duration", (track.durationMs / 1000).toString())
                }
                .build()
            val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) null else json.parseToJsonElement(res.body.string()).jsonObject.toLyrics()
            }
        }.getOrNull()
        if (exact != null && exact.lines.isNotEmpty()) return@withContext exact

        runCatching {
            val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", artist)
                .build()
            val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use Lyrics.Empty
                val arr = json.parseToJsonElement(res.body.string()) as? JsonArray ?: return@use Lyrics.Empty
                val targetSec = track.durationMs / 1000.0
                val best = arr.mapNotNull { it as? JsonObject }
                    .filter { !it.str("syncedLyrics").isNullOrBlank() || !it.str("plainLyrics").isNullOrBlank() }
                    .minByOrNull { obj ->
                        val dur = obj["duration"]?.let { (it as? JsonPrimitive)?.doubleOrNull } ?: targetSec
                        val diff = if (targetSec > 0) abs(dur - targetSec) else 0.0

                        diff + if (obj.str("syncedLyrics").isNullOrBlank()) 100.0 else 0.0
                    }
                best?.toLyrics() ?: Lyrics.Empty
            }
        }.getOrDefault(Lyrics.Empty)
    }

    private fun JsonObject.toLyrics(): Lyrics {
        val synced = str("syncedLyrics")?.takeIf { it.isNotBlank() }
        if (synced != null) return LyricsParser.fromNetease(synced, null, null)
        val plain = str("plainLyrics")?.takeIf { it.isNotBlank() } ?: return Lyrics.Empty
        return LyricsParser.fromNetease(plain, null, null)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        private const val UA = "QsMusic/0.1 (https://qsmusic.app)"
    }
}

private fun cleanTitle(s: String): String =
    s.replace(Regex("\\s*[-–—]\\s*(Remaster|Live|Acoustic|Radio Edit|Deluxe|Single Version).*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("[（(\\[【].*?[)）\\]】]"), "")
        .trim()

private fun norm(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).lowercase()
    .replace(Regex("[（(\\[【].*?[)）\\]】]"), "").replace(Regex("[\\s\\p{Punct}·・]"), "")

private fun Track.isTwinOf(other: Track, toleranceMs: Long = 5_000): Boolean {
    if (norm(cleanTitle(title)) != norm(cleanTitle(other.title))) return false
    val mine = artists.map { norm(it.name) }.toSet()
    if (other.artists.none { norm(it.name) in mine }) return false
    return durationMs == 0L || other.durationMs == 0L || abs(durationMs - other.durationMs) < toleranceMs
}
