package app.qsmusic.core.data.artwork

import app.qsmusic.core.data.applemusic.AppleMusicApi
import android.content.Context
import android.util.Base64
import android.util.Log
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MotionArtworkRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val apple: AppleMusicApi,
) {
    data class MotionArt(
        val squareUrl: String?,
        val tallUrl: String?,

        val bgColor: Long?,

        val inCover: Boolean = false,
    )

    private val prefs = context.getSharedPreferences("motion_artwork", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val memory = HashMap<String, MotionArt?>()

    suspend fun find(track: Track): MotionArt? {
        val album = track.album.trim()
        val artist = track.artists.firstOrNull()?.name?.trim().orEmpty()
        if (album.isEmpty() || artist.isEmpty()) return null
        val key = "${norm(artist)}|${norm(album)}"
        synchronized(memory) { if (memory.containsKey(key)) return memory[key] }
        cached(key)?.let { (hit, art) -> if (hit) { synchronized(memory) { memory[key] = art }; return art } }
        val result = withContext(Dispatchers.IO) {
            runCatching { lookup(artist, album, track.artists.map { it.name }) }
                .onFailure { Log.w(TAG, "lookup failed", it) }
        }

        val art = result.getOrElse { return null }
        synchronized(memory) { memory[key] = art }
        store(key, art)
        return art
    }

    private suspend fun lookup(artist: String, album: String, allArtists: List<String>): MotionArt? {
        val storefronts = if (hasCjk(artist) || hasCjk(album)) listOf("cn", "us") else listOf("us", "cn")
        var found: MotionArt? = null
        for (sf in storefronts) {
            val hits = search(sf, "$artist $album")
            found = hits.firstOrNull { matches(it, album, allArtists) }?.third ?: continue
            break
        }
        return found
    }

    private suspend fun search(storefront: String, term: String): List<Triple<String, String, MotionArt>> {
        val url = "https://amp-api.music.apple.com/v1/catalog/$storefront/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("types", "albums")
            .addQueryParameter("limit", "8")
            .addQueryParameter("extend", "editorialVideo")
            .build()
        val body = apple.get(url.toString())
        val data = json.parseToJsonElement(body).jsonObject["results"]?.jsonObject
            ?.get("albums")?.jsonObject?.get("data") as? JsonArray ?: return emptyList()
        return data.mapNotNull { el ->
            val attrs = el.jsonObject["attributes"]?.jsonObject ?: return@mapNotNull null
            val video = attrs["editorialVideo"]?.jsonObject ?: return@mapNotNull null
            fun url(k: String) = video[k]?.jsonObject?.get("video")?.jsonPrimitive?.contentOrNull
            val square = url("motionDetailSquare") ?: url("motionSquareVideo1x1")
            val tall = url("motionDetailTall") ?: url("motionTallVideo3x4")
            if (square == null && tall == null) return@mapNotNull null
            val bg = (video["motionDetailSquare"] ?: video["motionDetailTall"])?.jsonObject
                ?.get("previewFrame")?.jsonObject?.get("bgColor")?.jsonPrimitive?.contentOrNull
                ?.toLongOrNull(16)?.let { 0xFF000000L or it }
            Triple(
                attrs["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                attrs["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                MotionArt(square, tall, bg),
            )
        }
    }

    private fun matches(hit: Triple<String, String, MotionArt>, album: String, artists: List<String>): Boolean {
        val a = norm(stripEdition(album))
        val h = norm(stripEdition(hit.first))
        if (a.isEmpty() || h.isEmpty()) return false
        val albumOk = a == h || (a.length >= 4 && (h.startsWith(a) || a.startsWith(h)))
        val hitArtist = norm(hit.second)
        val artistOk = artists.any { n -> norm(n).let { it.isNotEmpty() && (hitArtist.contains(it) || it.contains(hitArtist)) } }
        return albumOk && artistOk
    }

    private fun cached(key: String): Pair<Boolean, MotionArt?>? {
        val raw = prefs.getString("a:$key", null) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(raw).jsonObject
            val at = o["t"]?.jsonPrimitive?.longOrNull ?: 0L
            val none = o["none"]?.jsonPrimitive?.contentOrNull == "1"
            if (none && o["v"]?.jsonPrimitive?.contentOrNull != "2") return null
            val ttl = if (none) NONE_TTL else HIT_TTL
            if (System.currentTimeMillis() - at > ttl) return null
            if (none) true to null
            else true to MotionArt(
                o["s"]?.jsonPrimitive?.contentOrNull,
                o["l"]?.jsonPrimitive?.contentOrNull,
                o["c"]?.jsonPrimitive?.longOrNull,
                inCover = o["i"]?.jsonPrimitive?.contentOrNull == "1",
            )
        }.getOrNull()
    }

    private fun store(key: String, art: MotionArt?) {
        val o = buildMap<String, kotlinx.serialization.json.JsonElement> {
            put("t", kotlinx.serialization.json.JsonPrimitive(System.currentTimeMillis()))
            put("v", kotlinx.serialization.json.JsonPrimitive("2"))
            if (art == null) put("none", kotlinx.serialization.json.JsonPrimitive("1"))
            else {
                art.squareUrl?.let { put("s", kotlinx.serialization.json.JsonPrimitive(it)) }
                art.tallUrl?.let { put("l", kotlinx.serialization.json.JsonPrimitive(it)) }
                art.bgColor?.let { put("c", kotlinx.serialization.json.JsonPrimitive(it)) }
                if (art.inCover) put("i", kotlinx.serialization.json.JsonPrimitive("1"))
            }
        }
        prefs.edit().putString("a:$key", JsonObject(o).toString()).apply()
    }

    private companion object {
        const val TAG = "MotionArtwork"
        const val HIT_TTL = 14L * 86_400_000L
        const val NONE_TTL = 5L * 86_400_000L

        fun hasCjk(s: String) = s.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }

        fun stripEdition(s: String) = s
            .replace(Regex("""\s*[(\[（【][^)\]）】]*(deluxe|edition|remaster|version|expanded|anniversary|live|explicit|版)[^)\]）】]*[)\]）】]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+-\s+(single|ep)$""", RegexOption.IGNORE_CASE), "")

        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    }
}
