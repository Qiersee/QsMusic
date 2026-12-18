package app.qsmusic.core.data.recognize

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

enum class RecognizeProvider(private val titleKey: UiText) { Shazam(UiText.Shazam);

    val label: String get() = titleKey()
}

data class RecognizedSong(
    val title: String,
    val artists: List<String>,
    val album: String,
    val coverUrl: String?,
    val providers: Set<RecognizeProvider>,
    val track: Track? = null,
    val appleMusicId: String? = null,
    val isrc: String? = null,
    val offsetMs: Long = 0,
) {
    val artistText: String get() = artists.joinToString(" / ")

    fun asQuery(): Track = track ?: Track(
        source = Source.AppleMusic, id = appleMusicId ?: "shazam:$title", title = title,
        artists = artists.map { Artist("", it) }, album = album, coverUrl = coverUrl, durationMs = 0,
    )
}

@Singleton
class SongRecognizer @Inject constructor() {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.SongRecognizer) }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    data class ProviderResult(val provider: RecognizeProvider, val songs: List<RecognizedSong>, val error: String? = null)

    suspend fun recognize(pcm: ShortArray, providers: Set<RecognizeProvider>): List<ProviderResult> = coroutineScope {
        providers.map { p ->
            async {
                try {
                    val songs = when (p) {
                        RecognizeProvider.Shazam -> shazam(pcm)
                    }
                    ProviderResult(p, songs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ProviderResult(p, emptyList(), e.message ?: e.javaClass.simpleName)
                }
            }
        }.map { it.await() }
    }

    fun merge(results: List<RecognizedSong>): List<RecognizedSong> {
        val out = mutableListOf<RecognizedSong>()
        for (song in results) {
            val i = out.indexOfFirst { same(it, song) }
            if (i < 0) { out += song; continue }
            val old = out[i]
            out[i] = old.copy(
                providers = old.providers + song.providers,
                track = old.track ?: song.track,
                coverUrl = old.coverUrl?.takeIf { old.providers.contains(RecognizeProvider.Shazam) } ?: song.coverUrl ?: old.coverUrl,
                appleMusicId = old.appleMusicId ?: song.appleMusicId,
                isrc = old.isrc ?: song.isrc,
                album = old.album.ifBlank { song.album },
            )
        }
        return out.sortedByDescending { it.providers.size }
    }

    private fun same(a: RecognizedSong, b: RecognizedSong): Boolean {
        if (norm(a.title) != norm(b.title)) return false
        val mine = a.artists.flatMap(::splitArtists).toSet()
        return b.artists.flatMap(::splitArtists).any { it in mine }
    }

    private fun splitArtists(s: String) = s.split(Regex("[,，&/、]|\\s+(feat\\.?|ft\\.?|x|and)\\s+", RegexOption.IGNORE_CASE))
        .map(::norm).filter { it.isNotEmpty() }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace(Regex("[（(\\[【].*?[)）\\]】]"), "").replace(Regex("[\\s\\p{Punct}·・]"), "")

    private suspend fun shazam(pcm: ShortArray): List<RecognizedSong> = withContext(Dispatchers.Default) {

        val take = minOf(pcm.size, ShazamSignature.SAMPLE_RATE * 12)
        val sig = ShazamSignature().apply { feed(pcm.copyOfRange(pcm.size - take, pcm.size)) }
        val now = System.currentTimeMillis()
        val body = buildJsonObject {
            putJsonObject("geolocation") { put("altitude", 300); put("latitude", 45); put("longitude", 2) }
            putJsonObject("signature") { put("samplems", sig.durationMs); put("timestamp", now); put("uri", sig.uri()) }
            put("timestamp", now)
            put("timezone", java.util.TimeZone.getDefault().id)
        }.toString()
        val url = "https://amp.shazam.com/discovery/v5/en/US/android/-/tag/" +
            UUID.randomUUID().toString().uppercase(Locale.ROOT) + "/" + UUID.randomUUID() +
            "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"
        val text = withContext(Dispatchers.IO) {
            http.newCall(
                Request.Builder().url(url)
                    .header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Build/AP2A.240805.005)")
                    .header("Content-Language", "en_US")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build(),
            ).execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("Shazam: " + UiText.RequestFailed() + " (" + r.code + ")")
                r.body.string()
            }
        }
        val root = json.parseToJsonElement(text).jsonObject
        val track = root["track"] as? JsonObject ?: return@withContext emptyList()
        val offset = ((root["matches"] as? JsonArray)?.firstOrNull() as? JsonObject)
            ?.str("offset")?.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: 0L
        val images = track["images"] as? JsonObject
        val cover = (images?.str("coverarthq") ?: images?.str("coverart"))
            ?.replace(Regex("/\\d+x\\d+(cc|bb)?\\.jpg$"), "/1000x1000cc.jpg")
        val meta = ((track["sections"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("metadata") as? JsonArray
        val album = meta?.mapNotNull { it as? JsonObject }?.firstOrNull { it.str("title") == "Album" }?.str("text").orEmpty()
        val appleId = ((track["hub"] as? JsonObject)?.get("actions") as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { it.str("type") == "applemusicplay" }?.str("id")
        listOf(
            RecognizedSong(
                title = track.str("title") ?: return@withContext emptyList(),
                artists = listOfNotNull(track.str("subtitle")),
                album = album,
                coverUrl = cover,
                providers = setOf(RecognizeProvider.Shazam),
                appleMusicId = appleId,
                isrc = track.str("isrc"),
                offsetMs = offset,
            ),
        )
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
