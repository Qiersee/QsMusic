package app.qsmusic.core.data.lyrics

import app.qsmusic.core.model.UiText
import app.qsmusic.core.data.classifyDataError
import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.booleanOrNull

import app.qsmusic.core.data.search.cleanTitle
import app.qsmusic.core.data.search.sameSongAs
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
    @ApplicationContext private val context: Context,
    private val netease: NeteaseApi,
    private val kugou: KugouApi,
    private val qq: QqMusicApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
    private val settings: SettingsRepository,
) {
    enum class LyricProvider(val source: Source?) {
        Auto(null), Netease(Source.Netease), QQ(Source.QQ), Kugou(Source.Kugou), Lrclib(null);

        val label: String get() = when (this) {
            Auto -> UiText.Automatic()
            Lrclib -> "LRCLIB"
            else -> requireNotNull(source).label
        }
    }

    private val cache = MemoryLru<Lyrics>(48, 24000) { lyrics -> lyrics.lines.sumOf { 1 + it.words.size } }.reclaimable()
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

    suspend fun importTimedWithResult(trackKey: String, uri: android.net.Uri): LyricImportResult = withContext(Dispatchers.IO) {
        if (uri.scheme != "content") return@withContext LyricImportResult.UnreadableFile
        val raw = try {
            resolver.openInputStream(uri)?.use(::readLyricText)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        coroutineContext.ensureActive()
        LyricImportValidator.importRawText(
            rawText = raw,
            persist = { clean, parsed -> storeLyricsChecked(trackKey, clean, parsed) },
        )
    }

    suspend fun importTimed(trackKey: String, uri: android.net.Uri): Boolean =
        importTimedWithResult(trackKey, uri) is LyricImportResult.Saved

    fun saveCustomLrcWithResult(trackKey: String, rawLrc: String): LyricImportResult =
        LyricImportValidator.importRawText(
            rawText = rawLrc,
            persist = { clean, parsed -> storeLyricsChecked(trackKey, clean, parsed) },
        )

    fun saveCustomLrc(trackKey: String, rawLrc: String): Lyrics =
        when (val res = saveCustomLrcWithResult(trackKey, rawLrc)) {
            is LyricImportResult.Saved -> res.lyrics
            else -> Lyrics.Empty
        }

    private fun storeLyricsChecked(key: String, text: String, lyrics: Lyrics, translation: String? = null): Boolean {
        val ok = customPrefs.edit()
            .putString(key, text)
            .putString("translation/$key", translation)
            .putString("provider/$key", lyrics.source?.name)
            .putLong("savedAt/$key", System.currentTimeMillis())
            .commit()
        if (ok) {
            cache[key] = lyrics
            _customVersion.update { it + 1 }
        }
        return ok
    }

    private fun storeLyrics(key: String, text: String, lyrics: Lyrics, translation: String? = null) {
        storeLyricsChecked(key, text, lyrics, translation)
    }

    fun clearCustomLyrics(trackKey: String) {
        cache.remove(trackKey)
        customPrefs.edit().remove(trackKey).remove("translation/$trackKey").remove("provider/$trackKey").remove("savedAt/$trackKey").apply()
        _customVersion.update { it + 1 }
    }

    suspend fun searchCandidatesWithStatus(query: String): CandidateSearchResult = coroutineScope {
        val q = query.trim()
        if (q.isBlank()) return@coroutineScope CandidateSearchResult.Success(emptyList())
        suspend fun runSource(src: Source, block: suspend () -> List<Track>): Pair<List<Track>?, app.qsmusic.core.model.DiagnosticDetail?> =
            try {
                block() to null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null to classifyDataError(e, src)
            }
        val nJob = async { runSource(Source.Netease) { netease.searchSongs(q, limit = 8) } }
        val qJob = async { runSource(Source.QQ) { qq.searchSongs(q, 8) } }
        val kJob = async { runSource(Source.Kugou) { kugou.searchSongs(q, 8) } }
        val results = listOf(nJob.await(), qJob.await(), kJob.await())
        val succeeded = results.mapNotNull { it.first }
        if (succeeded.isEmpty()) {
            val firstFailure = results.firstNotNullOfOrNull { it.second }
                ?: app.qsmusic.core.model.DiagnosticDetail(kind = app.qsmusic.core.model.FailureKind.Unknown)
            return@coroutineScope CandidateSearchResult.Failed(firstFailure)
        }
        val candidates = succeeded.flatten().map { t ->
            LyricSearchCandidate(t.source, t.id, t.title, t.artistText, t.album, t.durationMs)
        }
        CandidateSearchResult.Success(candidates)
    }

    suspend fun searchCandidates(query: String): List<LyricSearchCandidate> =
        when (val res = searchCandidatesWithStatus(query)) {
            is CandidateSearchResult.Success -> res.candidates
            is CandidateSearchResult.Failed -> emptyList()
        }

    suspend fun applyCandidateWithResult(trackKey: String, candidate: LyricSearchCandidate): LyricApplyResult {
        return try {
            val (raw, translation) = when (candidate.source) {
                Source.Netease -> {
                    val result = netease.lyrics(candidate.id)
                    val yrc = result.yrc
                    if (!yrc.isNullOrBlank()) {
                        val parsed = parseTimedLyrics(yrc, result.translation)
                        if (parsed.isWordSynced) {
                            val tagged = parsed.copy(source = Source.Netease)
                            return if (storeLyricsChecked(trackKey, yrc, tagged, result.translation)) {
                                LyricApplyResult.Applied(tagged)
                            } else {
                                LyricApplyResult.Failed(app.qsmusic.core.model.DiagnosticDetail(Source.Netease, app.qsmusic.core.model.FailureKind.Unknown))
                            }
                        }
                    }
                    result.lrc to result.translation
                }
                Source.QQ -> qq.lyrics(candidate.id)
                Source.Kugou -> kugou.lyrics(candidate.id, candidate.title, candidate.durationMs) to null
                else -> return LyricApplyResult.EmptyCandidate
            }
            if (raw.isNullOrBlank()) return LyricApplyResult.EmptyCandidate
            val parsed = parseTimedLyrics(raw, translation)
            if (parsed.lines.isEmpty()) return LyricApplyResult.EmptyCandidate
            val tagged = parsed.copy(source = candidate.source)
            if (storeLyricsChecked(trackKey, raw, tagged, translation)) {
                LyricApplyResult.Applied(tagged)
            } else {
                LyricApplyResult.Failed(app.qsmusic.core.model.DiagnosticDetail(candidate.source, app.qsmusic.core.model.FailureKind.Unknown))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LyricApplyResult.Failed(classifyDataError(e, candidate.source))
        }
    }

    suspend fun applyCandidate(trackKey: String, candidate: LyricSearchCandidate): Lyrics =
        when (val res = applyCandidateWithResult(trackKey, candidate)) {
            is LyricApplyResult.Applied -> res.lyrics
            else -> Lyrics.Empty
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

    private data class StepFetch(val lyrics: Lyrics = Lyrics.Empty, val instrumental: Boolean = false)

    suspend fun fetchLyrics(track: Track): LyricsFetchResult {
        cache[track.key]?.let { return LyricsFetchResult.Found(it) }
        customPrefs.getString(track.key, null)?.takeIf { it.isNotBlank() }?.let { raw ->
            val provider = customPrefs.getString("provider/${track.key}", null)
            val parsed = parseTimedLyrics(raw, customPrefs.getString("translation/${track.key}", null))
                .copy(source = Source.entries.firstOrNull { it.name == provider })
            if (parsed.lines.isNotEmpty()) {
                cache[track.key] = parsed
                return LyricsFetchResult.Found(parsed)
            }
        }
        val cfg = settings.currentSettings()
        if (PlatformFeature.Lyrics in track.source.supportedFeatures() &&
            !cfg.isFeatureEnabled(track.source, PlatformFeature.Lyrics)
        ) return LyricsFetchResult.SourceDisabled(track.source)

        val preferred = _preferredProviders.value[track.key] ?: LyricProvider.Auto
        if (preferred != LyricProvider.Auto) {
            return try {
                val step = fetchFromProviderDetailed(track, preferred)
                when {
                    step.lyrics.lines.isNotEmpty() -> {
                        val tagged = step.lyrics.copy(source = preferred.source)
                        cache[track.key] = tagged
                        LyricsFetchResult.Found(tagged)
                    }
                    step.instrumental -> LyricsFetchResult.Instrumental
                    else -> LyricsFetchResult.NotFound
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LyricsFetchResult.Failed(classifyDataError(e, preferred.source), preferred)
            }
        }

        // User imports and a deliberately selected provider take precedence over tags.
        if (track.source == Source.Local) {
            val id = track.id.toLongOrNull()
            val embedded = if (id == null) null else withContext(Dispatchers.IO) {
                val uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                try {
                    context.contentResolver.openInputStream(uri)?.use { EmbeddedLyrics.read(it.buffered()) }
                        ?.let { embeddedLines(it) }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
            }
            if (embedded != null) {
                cache[track.key] = embedded
                return LyricsFetchResult.Found(embedded)
            }
        }
        fun allowed(src: Source) = src != track.source && cfg.isFeatureEnabled(src, PlatformFeature.Lyrics)
        val steps = buildList<Pair<Source?, suspend () -> StepFetch>> {
            if (track.source in setOf(Source.Netease, Source.Kugou, Source.QQ, Source.Qishui)) {
                add(track.source to { ownDetailed(track) })
            }
            if (allowed(Source.Netease)) {
                add(Source.Netease to { borrowFromDetailed(track, Source.Netease, track.source in setOf(Source.Spotify, Source.AppleMusic, Source.YouTube)) })
            }
            if (allowed(Source.QQ)) {
                add(Source.QQ to { borrowFromDetailed(track, Source.QQ) })
            }
            if (allowed(Source.Kugou)) {
                add(Source.Kugou to { borrowFromDetailed(track, Source.Kugou) })
            }
            add(null to { fetchLrclibDetailed(track) })
        }

        var sawInstrumental = false
        var lastFailure: app.qsmusic.core.model.DiagnosticDetail? = null
        for ((src, step) in steps) {
            try {
                val res = step()
                if (res.lyrics.lines.isNotEmpty()) {
                    val tagged = res.lyrics.copy(source = src)
                    cache[track.key] = tagged
                    return LyricsFetchResult.Found(tagged)
                }
                if (res.instrumental) sawInstrumental = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastFailure = classifyDataError(e, src)
            }
        }
        return when {
            sawInstrumental -> LyricsFetchResult.Instrumental
            lastFailure != null -> LyricsFetchResult.Failed(lastFailure, LyricProvider.Auto)
            else -> LyricsFetchResult.NotFound
        }
    }

    suspend fun lyricsFor(track: Track): Lyrics =
        (fetchLyrics(track) as? LyricsFetchResult.Found)?.lyrics ?: Lyrics.Empty

    private suspend fun fetchFromProviderDetailed(track: Track, provider: LyricProvider): StepFetch = when (provider) {
        LyricProvider.Auto -> StepFetch()
        LyricProvider.Lrclib -> fetchLrclibDetailed(track)
        LyricProvider.Netease -> if (track.source == Source.Netease) ownDetailed(track) else borrowFromDetailed(track, Source.Netease)
        LyricProvider.QQ -> if (track.source == Source.QQ) ownDetailed(track) else borrowFromDetailed(track, Source.QQ)
        LyricProvider.Kugou -> if (track.source == Source.Kugou) ownDetailed(track) else borrowFromDetailed(track, Source.Kugou)
    }

    private suspend fun borrowFromDetailed(track: Track, target: Source, preferWords: Boolean = false): StepFetch = when (target) {
        Source.Netease -> borrowDetailed(track, preferWords, { netease.searchSongs(it) }) { t ->
            netease.lyrics(t.id).let { r -> StepFetch(decodeNetease(r.lrc, r.yrc, r.translation), r.instrumental) }
        }
        Source.QQ -> borrowDetailed(track, preferWords, { qq.searchSongs(it, 10) }) { t ->
            qq.lyrics(t.id).let { (lrc, trans) -> StepFetch(parseTimedLyrics(lrc.orEmpty(), trans)) }
        }
        Source.Kugou -> borrowDetailed(track, preferWords, { kugou.searchSongs(it, 10) }) { t ->
            StepFetch(kugou.lyrics(t.id, t.title, t.durationMs)?.let { parseTimedLyrics(it) } ?: Lyrics.Empty)
        }
        else -> StepFetch()
    }

    private suspend fun ownDetailed(track: Track): StepFetch = when (track.source) {
        Source.Netease -> netease.lyrics(track.id).let { StepFetch(decodeNetease(it.lrc, it.yrc, it.translation), it.instrumental) }
        Source.Kugou -> StepFetch(kugou.lyrics(track.id, track.title, track.durationMs)?.let { parseTimedLyrics(it) } ?: Lyrics.Empty)
        Source.QQ -> qq.lyrics(track.id).let { (lrc, trans) -> StepFetch(parseTimedLyrics(lrc.orEmpty(), trans)) }
        Source.Qishui -> qishui.lyrics(track.id).let { (lrc, trans) -> StepFetch(parseTimedLyrics(lrc.orEmpty(), trans)) }
        Source.Spotify, Source.AppleMusic, Source.YouTube, Source.Bilibili, Source.Local -> StepFetch()
    }

    private suspend fun borrowDetailed(
        track: Track,
        preferWords: Boolean,
        search: suspend (String) -> List<Track>,
        lyricsOf: suspend (Track) -> StepFetch,
    ): StepFetch {
        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val queries = listOfNotNull(
            "${track.title} $artist".trim().takeIf { it.isNotBlank() },
            "${cleanTitle(track.title)} $artist".trim().takeIf { it.isNotBlank() },
        ).distinct()
        var lastError: Exception? = null
        var anySucceeded = false
        var sawInstrumental = false
        for (q in queries) {
            val hits = try {
                val h = search(q)
                anySucceeded = true
                h
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                continue
            }
            val close = hits.filter { it.sameSongAs(track, 5000) }
            val twin = close.firstOrNull() ?: hits.firstOrNull { it.sameSongAs(track, 20000) } ?: continue
            val fetched = try {
                lyricsOf(twin)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                continue
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (fetched.instrumental) sawInstrumental = true
            val parsed = fetched.lyrics
            if (preferWords && !parsed.isWordSynced && track.durationMs > 0) {
                val alternatives = close.drop(1).filter {
                    it.durationMs > 0 && kotlin.math.abs(track.durationMs - it.durationMs) <= 3000
                }.distinctBy { it.id }.sortedBy { kotlin.math.abs(track.durationMs - it.durationMs) }
                val match = kotlinx.coroutines.withTimeoutOrNull(2500L) {
                    alternatives.take(2).firstNotNullOfOrNull { alt ->
                        val candidate = runCatching { lyricsOf(alt).lyrics }.getOrNull()
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        candidate?.takeIf { it.isWordSynced && it.lines.any { line -> line.words.isNotEmpty() } }
                    }
                }
                if (match != null) return StepFetch(match)
            }
            if (parsed.lines.isNotEmpty()) return StepFetch(parsed)
        }
        if (!anySucceeded && lastError != null) throw lastError
        return StepFetch(Lyrics.Empty, instrumental = sawInstrumental)
    }

    private suspend fun fetchLrclibDetailed(track: Track): StepFetch = withContext(Dispatchers.IO) {
        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val title = cleanTitle(track.title).ifBlank { track.title }
        var lastError: Exception? = null
        var sawInstrumental = false
        try {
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
                if (res.isSuccessful) {
                    val obj = json.parseToJsonElement(res.body.string()).jsonObject
                    if ((obj["instrumental"] as? JsonPrimitive)?.booleanOrNull == true) sawInstrumental = true
                    val parsed = obj.toLyrics()
                    if (parsed.lines.isNotEmpty()) return@withContext StepFetch(parsed)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e
        }

        try {
            val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", artist)
                .build()
            val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    if (res.code >= 500 || res.code == 429) throw java.io.IOException("HTTP ${res.code}")
                    return@withContext StepFetch(Lyrics.Empty, instrumental = sawInstrumental)
                }
                val arr = json.parseToJsonElement(res.body.string()) as? JsonArray
                    ?: return@withContext StepFetch(Lyrics.Empty, instrumental = sawInstrumental)
                val targetSec = track.durationMs / 1000.0
                val best = arr.mapNotNull { it as? JsonObject }
                    .filter { !it.str("syncedLyrics").isNullOrBlank() || !it.str("plainLyrics").isNullOrBlank() }
                    .minByOrNull { obj ->
                        val dur = obj["duration"]?.let { (it as? JsonPrimitive)?.doubleOrNull } ?: targetSec
                        val diff = if (targetSec > 0) abs(dur - targetSec) else 0.0
                        diff + if (obj.str("syncedLyrics").isNullOrBlank()) 100.0 else 0.0
                    }
                val parsed = best?.toLyrics() ?: Lyrics.Empty
                if (parsed.lines.isNotEmpty()) return@withContext StepFetch(parsed)
                if (arr.any { (it as? JsonObject)?.get("instrumental")?.let { p -> (p as? JsonPrimitive)?.booleanOrNull } == true }) {
                    sawInstrumental = true
                }
                return@withContext StepFetch(Lyrics.Empty, instrumental = sawInstrumental)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (sawInstrumental) return@withContext StepFetch(Lyrics.Empty, instrumental = true)
            throw (lastError ?: e)
        }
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
