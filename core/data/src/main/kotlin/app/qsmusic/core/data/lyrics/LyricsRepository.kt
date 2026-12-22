package app.qsmusic.core.data.lyrics

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import android.content.Context
import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.supportedFeatures
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
import app.qsmusic.core.data.MemoryLru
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
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
    private val settings: SettingsRepository,
) {
    enum class LyricProvider(val source: Source?, val label: String) {
        Auto(null, "自动"),
        Netease(Source.Netease, "网易云音乐"),
        QQ(Source.QQ, "QQ音乐"),
        Kugou(Source.Kugou, "酷狗音乐"),
        Lrclib(null, "LRCLIB"),
    }

    private val cache = MemoryLru<Lyrics>(48, 24000) { lyrics -> lyrics.lines.sumOf { 1 + it.words.size } }
    private val offsetPrefs = context.getSharedPreferences("lyric_offsets", Context.MODE_PRIVATE)
    private val providerPrefs = context.getSharedPreferences("lyric_providers", Context.MODE_PRIVATE)
    private val customPrefs = context.getSharedPreferences("custom_lyrics", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val _offsets = MutableStateFlow(loadOffsets())
    private val _preferredProviders = MutableStateFlow(loadProviders())
    private val _customVersion = MutableStateFlow(0)
    val offsets: StateFlow<Map<String, Long>> = _offsets.asStateFlow()
    val preferredProviders: StateFlow<Map<String, LyricProvider>> = _preferredProviders.asStateFlow()
    /** Bumps whenever custom lyrics are saved or cleared so PlayerViewModel reloads live. */
    val customVersion: StateFlow<Int> = _customVersion.asStateFlow()

    data class LyricSearchCandidate(
        val source: Source,
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
    )

    fun hasCustomLyrics(trackKey: String): Boolean = !customPrefs.getString(trackKey, null).isNullOrBlank()

    fun customEditTime(trackKey: String): Long = customPrefs.getLong("savedAt/$trackKey", 0L)

    fun getCustomLrcText(trackKey: String): String = customPrefs.getString(trackKey, null).orEmpty()

    suspend fun importTimed(trackKey: String, uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        if (uri.scheme != "content") return@withContext false
        val raw = resolver.openInputStream(uri)?.use(::readLyricText) ?: return@withContext false
        coroutineContext.ensureActive()
        saveCustomLrc(trackKey, raw).lines.isNotEmpty()
    }

    fun saveCustomLrc(trackKey: String, rawLrc: String): Lyrics {
        val text = rawLrc.trim()
        if (text.isBlank()) {
            clearCustomLyrics(trackKey)
            return Lyrics.Empty
        }
        val parsed = parseTimedLyrics(text)
        if (parsed.lines.isNotEmpty()) storeLyrics(trackKey, text, parsed)
        return parsed
    }

    private fun storeLyrics(key: String, text: String, lyrics: Lyrics, translation: String? = null) {
        customPrefs.edit().putString(key, text).putString("translation/$key", translation)
            .putString("provider/$key", lyrics.source?.name)
            .putLong("savedAt/$key", System.currentTimeMillis()).apply()
        cache[key] = lyrics
        _customVersion.update { it + 1 }
    }

    fun clearCustomLyrics(trackKey: String) {
        cache.remove(trackKey)
        customPrefs.edit().remove(trackKey).remove("translation/$trackKey").remove("provider/$trackKey").remove("savedAt/$trackKey").apply()
        _customVersion.update { it + 1 }
    }

    suspend fun searchCandidates(query: String): List<LyricSearchCandidate> = coroutineScope {
        val q = query.trim()
        if (q.isBlank()) return@coroutineScope emptyList()
        val nJob = async { runCatching { netease.searchSongs(q, limit = 8) }.getOrDefault(emptyList()) }
        val qJob = async { runCatching { qq.searchSongs(q, 8) }.getOrDefault(emptyList()) }
        val kJob = async { runCatching { kugou.searchSongs(q, 8) }.getOrDefault(emptyList()) }
        (nJob.await() + qJob.await() + kJob.await()).map { t ->
            LyricSearchCandidate(t.source, t.id, t.title, t.artistText, t.album, t.durationMs)
        }
    }

    suspend fun applyCandidate(trackKey: String, candidate: LyricSearchCandidate): Lyrics {
        val (raw, translation) = when (candidate.source) {
            Source.Netease -> {
                val result = netease.lyrics(candidate.id)
                val yrc = result.yrc
                if (!yrc.isNullOrBlank()) {
                    val parsed = parseTimedLyrics(yrc, result.translation)
                    if (parsed.isWordSynced) {
                        val tagged = parsed.copy(source = Source.Netease)
                        storeLyrics(trackKey, yrc, tagged, result.translation)
                        return tagged
                    }
                }
                result.lrc to result.translation
            }
            Source.QQ -> qq.lyrics(candidate.id)
            Source.Kugou -> kugou.lyrics(candidate.id, candidate.title, candidate.durationMs) to null
            else -> return Lyrics.Empty
        }
        if (raw.isNullOrBlank()) return Lyrics.Empty
        val parsed = parseTimedLyrics(raw, translation)
        if (parsed.lines.isEmpty()) return Lyrics.Empty
        val tagged = parsed.copy(source = candidate.source)
        storeLyrics(trackKey, raw, tagged, translation)
        return tagged
    }

    private fun decodeNetease(lrc: String?, yrc: String?, translation: String?): Lyrics {
        if (!yrc.isNullOrBlank()) {
            val words = parseTimedLyrics(yrc, translation)
            if (words.isWordSynced) return words
        }
        return parseTimedLyrics(lrc.orEmpty(), translation)
    }

    private fun loadProviders(): Map<String, LyricProvider> =
        providerPrefs.all.mapNotNull { (k, v) ->
            (v as? String)?.let { name -> LyricProvider.entries.firstOrNull { it.name == name } }?.let { k to it }
        }.toMap()

    fun setProvider(trackKey: String, provider: LyricProvider) {
        cache.remove(trackKey)
        if (provider == LyricProvider.Auto) {
            providerPrefs.edit().remove(trackKey).apply()
            _preferredProviders.update { it - trackKey }
        } else {
            providerPrefs.edit().putString(trackKey, provider.name).apply()
            _preferredProviders.update { it + (trackKey to provider) }
        }
    }

    internal fun reloadPreferences() {
        cache.clear()
        _offsets.value = loadOffsets()
        _preferredProviders.value = loadProviders()
        _customVersion.update { it + 1 }
    }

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
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.LyricsRepository) }
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lyricsFor(track: Track): Lyrics {
        val cfg = settings.currentSettings()
        if (PlatformFeature.Lyrics in track.source.supportedFeatures() &&
            !cfg.isFeatureEnabled(track.source, PlatformFeature.Lyrics)
        ) return Lyrics.Empty
        cache[track.key]?.let { return it }
        customPrefs.getString(track.key, null)?.takeIf { it.isNotBlank() }?.let { raw ->
            val provider = customPrefs.getString("provider/${track.key}", null)
            val parsed = parseTimedLyrics(raw, customPrefs.getString("translation/${track.key}", null))
                .copy(source = Source.entries.firstOrNull { it.name == provider })
            if (parsed.lines.isNotEmpty()) {
                cache[track.key] = parsed
                return parsed
            }
        }
        val preferred = _preferredProviders.value[track.key] ?: LyricProvider.Auto
        if (preferred != LyricProvider.Auto) {
            val picked = runCatching { fetchFromProvider(track, preferred) }.getOrDefault(Lyrics.Empty)
            if (picked.lines.isNotEmpty()) {
                val tagged = picked.copy(source = preferred.source)
                cache[track.key] = tagged
                return tagged
            }
            return Lyrics.Empty
        }
        fun allowed(src: Source) = src != track.source && cfg.isFeatureEnabled(src, PlatformFeature.Lyrics)
        val steps: List<Pair<Source?, suspend () -> Lyrics>> = listOf(
            track.source to { own(track) },
            Source.Netease to { if (allowed(Source.Netease)) borrowFrom(track, Source.Netease, track.source in setOf(Source.Spotify, Source.AppleMusic, Source.YouTube)) else Lyrics.Empty },
            Source.QQ to { if (allowed(Source.QQ)) borrowFrom(track, Source.QQ) else Lyrics.Empty },
            Source.Kugou to { if (allowed(Source.Kugou)) borrowFrom(track, Source.Kugou) else Lyrics.Empty },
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

    private suspend fun fetchFromProvider(track: Track, provider: LyricProvider): Lyrics = when (provider) {
        LyricProvider.Auto -> Lyrics.Empty
        LyricProvider.Lrclib -> fetchLrclib(track)
        LyricProvider.Netease -> if (track.source == Source.Netease) own(track) else borrowFrom(track, Source.Netease)
        LyricProvider.QQ -> if (track.source == Source.QQ) own(track) else borrowFrom(track, Source.QQ)
        LyricProvider.Kugou -> if (track.source == Source.Kugou) own(track) else borrowFrom(track, Source.Kugou)
    }

    private suspend fun borrowFrom(track: Track, target: Source, preferWords: Boolean = false): Lyrics = when (target) {
        Source.Netease -> borrow(track, preferWords, { netease.searchSongs(it) }) { t -> netease.lyrics(t.id).let { r -> decodeNetease(r.lrc, r.yrc, r.translation) } }
        Source.QQ -> borrow(track, preferWords, { qq.searchSongs(it, 10) }) { t -> qq.lyrics(t.id).let { (lrc, trans) -> parseTimedLyrics(lrc.orEmpty(), trans) } }
        Source.Kugou -> borrow(track, preferWords, { kugou.searchSongs(it, 10) }) { t -> kugou.lyrics(t.id, t.title, t.durationMs)?.let { parseTimedLyrics(it) } ?: Lyrics.Empty }
        else -> Lyrics.Empty
    }

    private suspend fun own(track: Track): Lyrics = when (track.source) {
        Source.Netease -> netease.lyrics(track.id).let { decodeNetease(it.lrc, it.yrc, it.translation) }
        Source.Kugou -> kugou.lyrics(track.id, track.title, track.durationMs)?.let { parseTimedLyrics(it) } ?: Lyrics.Empty
        Source.QQ -> qq.lyrics(track.id).let { (lrc, trans) -> parseTimedLyrics(lrc.orEmpty(), trans) }
        Source.Qishui -> qishui.lyrics(track.id).let { (lrc, trans) -> parseTimedLyrics(lrc.orEmpty(), trans) }
        Source.Spotify, Source.AppleMusic, Source.YouTube, Source.Bilibili, Source.Local -> Lyrics.Empty
    }

    private suspend fun borrow(track: Track, preferWords: Boolean, search: suspend (String) -> List<Track>, lyricsOf: suspend (Track) -> Lyrics): Lyrics {
        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val queries = listOfNotNull(
            "${track.title} $artist".trim().takeIf { it.isNotBlank() },
            "${cleanTitle(track.title)} $artist".trim().takeIf { it.isNotBlank() },
        ).distinct()
        for (q in queries) {
            val hits = runCatching { search(q) }.getOrDefault(emptyList())
            val close = hits.filter { it.isTwinOf(track, 5000) }
            val twin = close.firstOrNull() ?: hits.firstOrNull { it.isTwinOf(track, 20000) } ?: continue
            val parsed = runCatching { lyricsOf(twin) }.getOrDefault(Lyrics.Empty)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (preferWords && !parsed.isWordSynced && track.durationMs > 0) {
                val alternatives = close.drop(1).filter {
                    it.durationMs > 0 && kotlin.math.abs(track.durationMs - it.durationMs) <= 3000
                }.distinctBy { it.id }.sortedBy { kotlin.math.abs(track.durationMs - it.durationMs) }
                val match = kotlinx.coroutines.withTimeoutOrNull(2500L) {
                    alternatives.take(2).firstNotNullOfOrNull { alt ->
                        val candidate = runCatching { lyricsOf(alt) }.getOrNull()
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        candidate?.takeIf { it.isWordSynced && it.lines.any { line -> line.words.isNotEmpty() } }
                    }
                }
                if (match != null) return match
            }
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
        if (synced != null) return parseTimedLyrics(synced)
        val plain = str("plainLyrics")?.takeIf { it.isNotBlank() } ?: return Lyrics.Empty
        return parseTimedLyrics(plain)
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
