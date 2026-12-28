package app.qsmusic.core.data.artwork

import app.qsmusic.core.data.MemoryLru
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

    data class ArtistArt(
        val videoUrl: String?,
        val logoUrl: String?,
        val logoAspect: Float = 0f,
        val bgColor: Long? = null,
    )

    private val prefs = context.getSharedPreferences("motion_artwork", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    // A cached negative result differs from a miss. Keep the same expiry as the disk entry.
    private data class Entry<T>(val art: T?, val until: Long)
    private val memory = MemoryLru<Entry<MotionArt>>(128).reclaimable()
    private val artistMemory = MemoryLru<Entry<ArtistArt>>(64).reclaimable()

    suspend fun find(track: Track): MotionArt? {
        val album = track.album.trim()
        val artist = track.artists.firstOrNull()?.name?.trim().orEmpty()
        if (album.isEmpty() || artist.isEmpty()) return null
        val key = "${norm(artist)}|${norm(album)}"
        memory[key]?.takeIf { it.until >= System.currentTimeMillis() }?.let { return it.art }
        withContext(Dispatchers.IO) { cached(key) }?.let { memory[key] = it; return it.art }
        val result = withContext(Dispatchers.IO) {
            runCatching { lookup(artist, album, track.artists.map { it.name }) }
                .onFailure { Log.w(TAG, "lookup failed", it) }
        }
        val art = result.getOrElse { return null }
        memory[key] = Entry(art, System.currentTimeMillis() + if (art == null) NONE_TTL else HIT_TTL)
        withContext(Dispatchers.IO) { store(key, art) }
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

    private fun cached(key: String): Entry<MotionArt>? {
        val raw = prefs.getString("a:$key", null) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(raw).jsonObject
            val at = o["t"]?.jsonPrimitive?.longOrNull ?: 0L
            val none = o["none"]?.jsonPrimitive?.contentOrNull == "1"
            if (none && o["v"]?.jsonPrimitive?.contentOrNull != "2") return null
            val ttl = if (none) NONE_TTL else HIT_TTL
            if (System.currentTimeMillis() - at > ttl) return null
            Entry(if (none) null else MotionArt(
                o["s"]?.jsonPrimitive?.contentOrNull,
                o["l"]?.jsonPrimitive?.contentOrNull,
                o["c"]?.jsonPrimitive?.longOrNull,
                inCover = o["i"]?.jsonPrimitive?.contentOrNull == "1",
            ), at + ttl)
        }.getOrNull()
    }

    suspend fun findArtist(name: String, appleArtistId: String? = null): ArtistArt? {
        val cleanName = name.trim()
        val appleId = appleArtistId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanName.isEmpty() && appleId == null) return null
        val key = appleId?.let { "id:$it" } ?: "name:${norm(cleanName)}"
        artistMemory[key]?.takeIf { it.until >= System.currentTimeMillis() }?.let { return it.art }
        withContext(Dispatchers.IO) { cachedArtist(key) }?.let { artistMemory[key] = it; return it.art }
        val result = withContext(Dispatchers.IO) {
            runCatching { lookupArtist(cleanName, appleId) }
                .onFailure { Log.w(TAG, "artist lookup failed", it) }
        }
        val art = result.getOrElse { return null }
        artistMemory[key] = Entry(art, System.currentTimeMillis() + if (art == null) NONE_TTL else HIT_TTL)
        withContext(Dispatchers.IO) { storeArtist(key, art) }
        return art
    }

    private suspend fun lookupArtist(name: String, appleId: String?): ArtistArt? {
        val storefronts = if (hasCjk(name)) listOf("cn", "us") else listOf("us", "cn")
        var best: ArtistArt? = null
        for (sf in storefronts) {
            val found = if (appleId != null) {
                fetchArtistById(sf, appleId)
            } else {
                searchArtist(sf, name)
            }
            if (found != null) {
                best = mergeArtistArt(best, found)
                if (best.videoUrl != null && best.logoUrl != null) break
            }
        }
        return best
    }

    private fun mergeArtistArt(a: ArtistArt?, b: ArtistArt): ArtistArt {
        if (a == null) return b
        return ArtistArt(
            videoUrl = a.videoUrl ?: b.videoUrl,
            logoUrl = a.logoUrl ?: b.logoUrl,
            logoAspect = if (a.logoUrl != null) a.logoAspect else b.logoAspect,
            bgColor = a.bgColor ?: b.bgColor,
        )
    }

    private suspend fun fetchArtistById(storefront: String, id: String): ArtistArt? {
        val url = "https://amp-api.music.apple.com/v1/catalog/$storefront/artists/$id".toHttpUrl().newBuilder()
            .addQueryParameter("extend", "editorialVideo,editorialArtwork")
            .build()
        val body = runCatching { apple.get(url.toString()) }.getOrNull() ?: return null
        val obj = (json.parseToJsonElement(body).jsonObject["data"] as? JsonArray)?.firstOrNull()?.jsonObject ?: return null
        return parseArtistArt(obj["attributes"]?.jsonObject ?: return null)
    }

    private suspend fun searchArtist(storefront: String, name: String): ArtistArt? {
        val url = "https://amp-api.music.apple.com/v1/catalog/$storefront/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", name)
            .addQueryParameter("types", "artists")
            .addQueryParameter("limit", "6")
            .addQueryParameter("extend", "editorialVideo,editorialArtwork")
            .build()
        val body = runCatching { apple.get(url.toString()) }.getOrNull() ?: return null
        val data = json.parseToJsonElement(body).jsonObject["results"]?.jsonObject
            ?.get("artists")?.jsonObject?.get("data") as? JsonArray ?: return null
        val target = norm(name)
        val exact = data.firstOrNull { el ->
            val n = el.jsonObject["attributes"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            norm(n) == target
        } ?: data.firstOrNull { el ->
            val n = el.jsonObject["attributes"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val nn = norm(n)
            nn.isNotEmpty() && target.length >= 2 && (nn.contains(target) || target.contains(nn))
        } ?: return null
        return parseArtistArt(exact.jsonObject["attributes"]?.jsonObject ?: return null)
    }

    private fun parseArtistArt(attrs: JsonObject): ArtistArt? {
        val ev = attrs["editorialVideo"]?.jsonObject
        fun vid(k: String) = ev?.get(k)?.jsonObject?.get("video")?.jsonPrimitive?.contentOrNull
        val videoUrl = vid("motionArtistSquare1x1")
            ?: vid("motionArtistFullscreen16x9")
            ?: vid("motionArtistWide16x9")
        val videoNode = ev?.get("motionArtistSquare1x1")?.jsonObject
            ?: ev?.get("motionArtistFullscreen16x9")?.jsonObject
            ?: ev?.get("motionArtistWide16x9")?.jsonObject
        val bg = videoNode?.get("previewFrame")?.jsonObject?.get("bgColor")?.jsonPrimitive?.contentOrNull
            ?.toLongOrNull(16)?.let { 0xFF000000L or it }

        val ea = attrs["editorialArtwork"]?.jsonObject
        val logoObj = ea?.get("musicContentColorLogoTrimmed")?.jsonObject
        val logoW = logoObj?.get("width")?.jsonPrimitive?.longOrNull?.toInt() ?: 0
        val logoH = logoObj?.get("height")?.jsonPrimitive?.longOrNull?.toInt() ?: 0
        val logoAspect = if (logoW > 0 && logoH > 0) logoW.toFloat() / logoH.toFloat() else 0f
        val logoUrl = logoObj?.get("url")?.jsonPrimitive?.contentOrNull?.let { tpl ->
            val targetW = 1200
            val targetH = if (logoAspect > 0f) (targetW / logoAspect).toInt().coerceIn(200, 1200) else 600
            tpl.replace("{w}", targetW.toString())
                .replace("{h}", targetH.toString())
                .replace(Regex("\\.jpg$", RegexOption.IGNORE_CASE), ".png")
        }
        if (videoUrl == null && logoUrl == null) return null
        return ArtistArt(videoUrl = videoUrl, logoUrl = logoUrl, logoAspect = logoAspect, bgColor = bg)
    }

    private fun cachedArtist(key: String): Entry<ArtistArt>? {
        val raw = prefs.getString("ar:$key", null) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(raw).jsonObject
            val at = o["t"]?.jsonPrimitive?.longOrNull ?: 0L
            val none = o["none"]?.jsonPrimitive?.contentOrNull == "1"
            val ttl = if (none) NONE_TTL else HIT_TTL
            if (System.currentTimeMillis() - at > ttl) return null
            Entry(if (none) null else ArtistArt(
                videoUrl = o["v"]?.jsonPrimitive?.contentOrNull,
                logoUrl = o["g"]?.jsonPrimitive?.contentOrNull,
                logoAspect = o["r"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f,
                bgColor = o["c"]?.jsonPrimitive?.longOrNull,
            ), at + ttl)
        }.getOrNull()
    }

    private fun storeArtist(key: String, art: ArtistArt?) {
        val o = buildMap<String, kotlinx.serialization.json.JsonElement> {
            put("t", kotlinx.serialization.json.JsonPrimitive(System.currentTimeMillis()))
            if (art == null) put("none", kotlinx.serialization.json.JsonPrimitive("1"))
            else {
                art.videoUrl?.let { put("v", kotlinx.serialization.json.JsonPrimitive(it)) }
                art.logoUrl?.let { put("g", kotlinx.serialization.json.JsonPrimitive(it)) }
                if (art.logoAspect > 0f) put("r", kotlinx.serialization.json.JsonPrimitive(art.logoAspect.toString()))
                art.bgColor?.let { put("c", kotlinx.serialization.json.JsonPrimitive(it)) }
            }
        }
        prefs.edit().putString("ar:$key", JsonObject(o).toString()).apply()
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
