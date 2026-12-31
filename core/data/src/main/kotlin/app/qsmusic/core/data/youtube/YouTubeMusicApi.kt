package app.qsmusic.core.data.youtube

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import app.qsmusic.core.data.artist.withCatalog
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class YouTubeMusicApi @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context,
) {
    private val prefs = context.getSharedPreferences("youtube_auth", android.content.Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.YouTubeMusicApi) }
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private val _loggedIn = kotlinx.coroutines.flow.MutableStateFlow(hasLogin())
    val loggedIn: kotlinx.coroutines.flow.StateFlow<Boolean> = _loggedIn

    val cacheSession get() = if (loggedIn.value) prefs.getString("cache_session", "first") else null
    fun refreshLogin() { _loggedIn.value = hasLogin() }

    fun confirmLogin() {
        prefs.edit().putBoolean(KEY_CONFIRMED, true).apply()
        _loggedIn.value = true
    }

    fun logout() {
        val cm = android.webkit.CookieManager.getInstance()
        listOf("https://music.youtube.com", "https://www.youtube.com", "https://accounts.google.com", "https://www.google.com").forEach { url ->
            cm.getCookie(url)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }?.forEach { name ->
                cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.youtube.com")
                cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.google.com")
            }
        }
        cm.flush()
        prefs.edit().putString("cache_session", java.util.UUID.randomUUID().toString()).remove(KEY_CONFIRMED).apply()
        _loggedIn.value = false
    }

    private fun hasLogin(): Boolean = prefs.getBoolean(KEY_CONFIRMED, false) || runCatching {
        listOf("https://music.youtube.com", "https://www.youtube.com").any { u ->
            android.webkit.CookieManager.getInstance().getCookie(u)?.let { it.contains("SAPISID=") } == true
        }
    }.getOrDefault(false)

    suspend fun searchSongs(query: String) = searchRows(query, SONGS_FILTER).mapNotNull(::parseSong).distinctBy { it.id }

    suspend fun searchAlbums(query: String) = searchRows(query, SONGS_FILTER.replace("QII", "QIY")).mapNotNull { row ->
        val id = row.path("navigationEndpoint", "browseEndpoint", "browseId") ?: return@mapNotNull null
        val columns = row["flexColumns"] as? JsonArray ?: return@mapNotNull null
        fun runs(i: Int) = (columns.getOrNull(i)?.jsonObject?.pathEl("musicResponsiveListItemFlexColumnRenderer", "text", "runs") as? JsonArray)
            .orEmpty().filterIsInstance<JsonObject>()
        val title = runs(0).firstOrNull()?.text() ?: return@mapNotNull null
        val artists = runs(1).filter { it.pageType() == "MUSIC_PAGE_TYPE_ARTIST" }.map {
            Artist(app.qsmusic.core.data.artist.RelatedCatalog.key(Source.YouTube, it.text(), native =
                it.path("navigationEndpoint", "browseEndpoint", "browseId").orEmpty()), it.text())
        }
        val thumb = (row.pathEl("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray)
            ?.lastOrNull()?.jsonObject?.path("url")?.let(::bigThumb)
        app.qsmusic.core.model.Album(Source.YouTube, app.qsmusic.core.data.artist.RelatedCatalog.key(Source.YouTube, title, native = id),
            title, thumb, artists)
    }

    private suspend fun searchRows(query: String, filter: String) = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", WEB_REMIX_VERSION)
                    put("hl", "zh-CN")
                    put("gl", "US")
                }
            }
            put("query", query)
            put("params", filter)
        }
        val res = post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false", body, WEB_UA, mapOf("Origin" to "https://music.youtube.com"))
        val items = ArrayList<JsonObject>()
        collect(res, "musicResponsiveListItemRenderer", items)
        items
    }

    suspend fun catalogSongs(id: String): List<Track> = withContext(Dispatchers.IO) {
        val items = mutableListOf<JsonObject>()
        collect(browse(id), "musicResponsiveListItemRenderer", items)
        items.mapNotNull(::parseSong).distinctBy { it.id }
    }

    private fun parseSong(item: JsonObject): Track? {
        val columns = item["flexColumns"] as? JsonArray ?: return null
        fun runs(i: Int): List<JsonObject> = (columns.getOrNull(i)?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject?.get("runs") as? JsonArray)?.map { it.jsonObject }.orEmpty()
        val titleRuns = runs(0)
        val title = titleRuns.joinToString("") { it.text() }.ifBlank { return null }
        val videoId = item["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: titleRuns.firstNotNullOfOrNull { it.path("navigationEndpoint", "watchEndpoint", "videoId") }
            ?: return null
        val meta = runs(1)
        val artists = meta.filter { it.pageType() == "MUSIC_PAGE_TYPE_ARTIST" }
            .map { Artist(it.path("navigationEndpoint", "browseEndpoint", "browseId").orEmpty(), it.text()) }
            .ifEmpty { meta.firstOrNull()?.let { listOf(Artist("", it.text())) }.orEmpty() }
        val albumRun = meta.firstOrNull { it.pageType() == "MUSIC_PAGE_TYPE_ALBUM" }
        val durationText = meta.map { it.text() }.lastOrNull { Regex("""^\d{1,2}(:\d{2}){1,2}$""").matches(it) }
            ?: (item.pathEl("fixedColumns") as? JsonArray)?.firstOrNull()?.jsonObject
                ?.pathEl("musicResponsiveListItemFixedColumnRenderer", "text", "runs")?.let { (it as? JsonArray)?.firstOrNull()?.jsonObject?.text() }
        val duration = durationText?.let(::parseDuration) ?: 0L
        val thumbs = item.pathEl("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray
        val cover = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull?.let(::bigThumb)
        return Track(
            source = Source.YouTube,
            id = videoId,
            title = title,
            artists = artists,
            album = albumRun?.text().orEmpty(),
            coverUrl = cover,
            durationMs = duration,
        ).withCatalog(albumRun?.path("navigationEndpoint", "browseEndpoint", "browseId").orEmpty())
    }


    suspend fun userPlaylists(): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        val res = browse("FEmusic_liked_playlists")
        val items = ArrayList<JsonObject>()
        collect(res, "musicTwoRowItemRenderer", items)
        items.mapNotNull { item ->
            val browseId = item.path("navigationEndpoint", "browseEndpoint", "browseId") ?: return@mapNotNull null
            if (!browseId.startsWith("VL")) return@mapNotNull null
            val title = (item.pathEl("title", "runs") as? JsonArray)?.joinToString("") { it.jsonObject.text() }?.ifBlank { null } ?: return@mapNotNull null
            val subtitle = (item.pathEl("subtitle", "runs") as? JsonArray)?.map { it.jsonObject.text() }.orEmpty()
            val count = subtitle.firstNotNullOfOrNull { Regex("""([\d,]+)\s*(songs|song|首)""").find(it)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() } ?: 0
            val thumbs = item.pathEl("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray
            app.qsmusic.core.model.Playlist(
                source = Source.YouTube,
                id = PLAYLIST_PREFIX + browseId.removePrefix("VL"),
                name = title,
                coverUrl = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull?.let(::bigThumb),
                trackCount = count,
                creator = subtitle.getOrNull(2)?.takeIf { it.isNotBlank() },
                isLiked = browseId == "VLLM",
                acceptsTracks = browseId.startsWith("VLPL") && (item.path("isEditable") == "true" ||
                    item["menu"]?.toString()?.contains("playlistEditEndpoint") == true ||
                    item["menu"]?.toString()?.contains("editPlaylistEndpoint") == true),
            )
        }.distinctBy { it.id }
    }

    @Volatile private var homeContinuation: String? = null

    suspend fun recommendPlaylists(page: Int = 0): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        runCatching {
            val res = if (page == 0) browse("FEmusic_home") else browse(null, homeContinuation ?: return@withContext emptyList())
            homeContinuation = findContinuation(res)
            val items = ArrayList<JsonObject>()
            collect(res, "musicTwoRowItemRenderer", items)
            items.mapNotNull { item ->
                val browseId = item.path("navigationEndpoint", "browseEndpoint", "browseId") ?: return@mapNotNull null
                if (!browseId.startsWith("VL")) return@mapNotNull null
                val title = (item.pathEl("title", "runs") as? JsonArray)?.joinToString("") { it.jsonObject.text() }?.ifBlank { null } ?: return@mapNotNull null
                val subtitle = (item.pathEl("subtitle", "runs") as? JsonArray)?.map { it.jsonObject.text() }.orEmpty()
                val thumbs = item.pathEl("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray
                app.qsmusic.core.model.Playlist(
                    source = Source.YouTube,
                    id = PLAYLIST_PREFIX + browseId.removePrefix("VL"),
                    name = title,
                    coverUrl = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull?.let(::bigThumb),
                    trackCount = 0,
                    creator = subtitle.joinToString("").takeIf { it.isNotBlank() },
                )
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    data class YtHomeShelf(
        val title: String,
        val tracks: List<Track> = emptyList(),
        val playlists: List<app.qsmusic.core.model.Playlist> = emptyList(),
        val albums: List<Album> = emptyList(),
        val artists: List<ArtistProfile> = emptyList(),
    )

    /** Parses authentic dynamic shelves from FEmusic_home (Quick Picks, Mixed for you, New releases, Albums, Artists). */
    suspend fun homeShelves(): List<YtHomeShelf> = withContext(Dispatchers.IO) {
        runCatching {
            val res = browse("FEmusic_home")
            homeContinuation = findContinuation(res)
            val shelves = ArrayList<JsonObject>()
            collect(res, "musicCarouselShelfRenderer", shelves)
            shelves.mapNotNull { shelf ->
                val title = (shelf.pathEl("header", "musicCarouselShelfBasicHeaderRenderer", "title", "runs") as? JsonArray)
                    ?.joinToString("") { it.jsonObject.text() }
                    ?.trim()
                    ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val contents = shelf["contents"] as? JsonArray ?: return@mapNotNull null
                val tracks = ArrayList<Track>()
                val playlists = ArrayList<app.qsmusic.core.model.Playlist>()
                val albums = ArrayList<Album>()
                val artists = ArrayList<ArtistProfile>()
                for (entry in contents) {
                    val obj = entry as? JsonObject ?: continue
                    val listItem = obj["musicResponsiveListItemRenderer"] as? JsonObject
                    if (listItem != null) {
                        parseSong(listItem)?.let(tracks::add)
                        continue
                    }
                    val twoRow = obj["musicTwoRowItemRenderer"] as? JsonObject ?: continue
                    val itemTitle = (twoRow.pathEl("title", "runs") as? JsonArray)?.firstOrNull()?.jsonObject?.text()?.takeIf { it.isNotBlank() } ?: continue
                    val browseId = twoRow.path("navigationEndpoint", "browseEndpoint", "browseId") ?: continue
                    val thumbs = twoRow.pathEl("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray
                    val cover = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull?.let(::bigThumb)
                    val subRuns = (twoRow.pathEl("subtitle", "runs") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
                    val subText = subRuns.joinToString("") { it.text() }
                    when {
                        browseId.startsWith("VL") -> playlists += app.qsmusic.core.model.Playlist(
                            source = Source.YouTube,
                            id = PLAYLIST_PREFIX + browseId.removePrefix("VL"),
                            name = itemTitle,
                            coverUrl = cover,
                            trackCount = 0,
                            creator = subText.takeIf { it.isNotBlank() },
                        )
                        browseId.startsWith("MPREb_") -> {
                            val artistList = subRuns.filter { it.pageType() == "MUSIC_PAGE_TYPE_ARTIST" }
                                .map { Artist("yt:" + it.path("navigationEndpoint", "browseEndpoint", "browseId").orEmpty(), it.text()) }
                                .ifEmpty {
                                    subText.split("•").lastOrNull()?.trim()?.takeIf { it.isNotBlank() }?.let { listOf(Artist("", it)) }.orEmpty()
                                }
                            albums += Album(Source.YouTube, "yt:$browseId", itemTitle, cover, artistList)
                        }
                        browseId.startsWith("UC") -> artists += ArtistProfile(
                            source = Source.YouTube,
                            id = "yt:$browseId",
                            name = itemTitle,
                            avatarUrl = cover,
                            coverUrl = cover,
                        )
                    }
                }
                if (tracks.isEmpty() && playlists.isEmpty() && albums.isEmpty() && artists.isEmpty()) null
                else YtHomeShelf(
                    title = title,
                    tracks = tracks.distinctBy { it.id },
                    playlists = playlists.distinctBy { it.id },
                    albums = albums.distinctBy { it.id },
                    artists = artists.distinctBy { it.id },
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun playlistTracks(playlistId: String, maxPages: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val out = ArrayList<Track>()
        var res = browse("VL" + playlistId.removePrefix(PLAYLIST_PREFIX))
        var pages = 0
        while (true) {
            val items = ArrayList<JsonObject>()
            collect(res, "musicResponsiveListItemRenderer", items)
            items.mapNotNullTo(out, ::parseSong)
            val token = findContinuation(res) ?: break
            if (++pages >= maxPages) break
            res = browse(null, token)
        }
        out.distinctBy { it.id }
    }


    suspend fun likedVideoIds(): Set<String> = playlistTracks(PLAYLIST_PREFIX + "LM", maxPages = 5).map { it.id }.toSet()

    suspend fun addTrack(playlist: String, video: String) = withContext(Dispatchers.IO) {
        val id = playlist.removePrefix(PLAYLIST_PREFIX)
        require(id.matches(Regex("PL[A-Za-z0-9_-]+")))
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") { put("clientName", "WEB_REMIX"); put("clientVersion", WEB_REMIX_VERSION) }
            }
            put("playlistId", id)
            put("actions", JsonArray(listOf(buildJsonObject {
                put("action", "ACTION_ADD_VIDEO"); put("addedVideoId", video)
            })))
        }
        val result = post("https://music.youtube.com/youtubei/v1/browse/edit_playlist?prettyPrint=false", body, WEB_UA, authHeaders())
        check(result.path("status") == "STATUS_SUCCEEDED" && result["error"] == null)
    }

    suspend fun likeSong(videoId: String, like: Boolean) = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", WEB_REMIX_VERSION)
                }
            }
            putJsonObject("target") { put("videoId", videoId) }
        }
        post("https://music.youtube.com/youtubei/v1/like/${if (like) "like" else "removelike"}?prettyPrint=false", body, WEB_UA, authHeaders())
        Unit
    }

    private fun findContinuation(el: JsonElement): String? {
        when (el) {
            is JsonObject -> {
                (el["continuationCommand"] as? JsonObject)?.get("token")?.jsonPrimitive?.contentOrNull?.let { return it }
                (el["nextContinuationData"] as? JsonObject)?.get("continuation")?.jsonPrimitive?.contentOrNull?.let { return it }
                for (v in el.values) findContinuation(v)?.let { return it }
            }
            is JsonArray -> for (v in el) findContinuation(v)?.let { return it }
            else -> Unit
        }
        return null
    }

    suspend fun radio(seed: String): List<Track> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", WEB_REMIX_VERSION)
                    put("hl", "zh-CN")
                }
            }
            put("videoId", seed)
            put("playlistId", "RDAMVM$seed")
        }
        val headers = runCatching { authHeaders() }.getOrDefault(mapOf("Origin" to "https://music.youtube.com"))
        val data = post("https://music.youtube.com/youtubei/v1/next?prettyPrint=false", body, WEB_UA, headers)
        val rows = mutableListOf<JsonObject>()
        collect(data, "playlistPanelVideoRenderer", rows)
        rows.mapNotNull { row ->
            val id = row.path("videoId")?.takeUnless { it == seed } ?: return@mapNotNull null
            fun first(k: String) = (row.pathEl(k, "runs") as? JsonArray)?.firstOrNull()?.jsonObject?.text()
            val title = first("title") ?: return@mapNotNull null
            val thumb = (row.pathEl("thumbnail", "thumbnails") as? JsonArray)?.lastOrNull()?.jsonObject?.path("url")
            Track(Source.YouTube, id, title, listOf(Artist("", first("shortBylineText").orEmpty())), "",
                thumb, first("lengthText")?.let(::parseDuration) ?: 0L).withCatalog()
        }.distinctBy { it.id }
    }

    private fun browse(browseId: String?, continuation: String? = null): JsonObject {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", WEB_REMIX_VERSION)
                    put("hl", "zh-CN")
                    put("gl", "US")
                }
            }
            browseId?.let { put("browseId", it) }
            continuation?.let { put("continuation", it) }
        }
        val headers = runCatching { authHeaders() }.getOrElse { if (browseId != "FEmusic_liked_playlists" && browseId != "VLLM") mapOf("Origin" to "https://music.youtube.com") else throw it }
        return post("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false", body, WEB_UA, headers)
    }

    private fun authHeaders(): Map<String, String> {
        val cookie = android.webkit.CookieManager.getInstance().getCookie("https://music.youtube.com") ?: throw IOException(UiText.SignInTo("YouTube Music"))
        val jar = cookie.split(';').associate { it.substringBefore('=').trim() to it.substringAfter('=', "").trim() }
        val sapisid = jar["SAPISID"] ?: jar["__Secure-3PAPISID"] ?: throw IOException(UiText.SignInTo("YouTube Music"))
        val ts = System.currentTimeMillis() / 1000
        val origin = "https://music.youtube.com"
        val hash = java.security.MessageDigest.getInstance("SHA-1").digest("$ts $sapisid $origin".toByteArray()).joinToString("") { "%02x".format(it) }
        return mapOf(
            "Cookie" to cookie,
            "Authorization" to "SAPISIDHASH ${ts}_$hash",
            "Origin" to origin,
            "X-Origin" to origin,
            "X-Goog-AuthUser" to "0",
        )
    }

    private fun post(url: String, body: JsonObject, ua: String, headers: Map<String, String>): JsonObject {
        val req = Request.Builder().url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", ua)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("YouTube: " + UiText.RequestFailed() + " (" + res.code + ")")
            return json.parseToJsonElement(res.body.string()).jsonObject
        }
    }

    private fun collect(el: JsonElement, key: String, out: MutableList<JsonObject>) {
        when (el) {
            is JsonObject -> el.forEach { (k, v) -> if (k == key && v is JsonObject) out += v else collect(v, key, out) }
            is JsonArray -> el.forEach { collect(it, key, out) }
            else -> Unit
        }
    }

    private fun JsonObject.text() = this["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
    private fun JsonObject.pageType() = path(
        "navigationEndpoint", "browseEndpoint", "browseEndpointContextSupportedConfigs",
        "browseEndpointContextMusicConfig", "pageType",
    )
    private fun JsonObject.pathEl(vararg keys: String): JsonElement? {
        var cur: JsonElement? = this
        for (k in keys) cur = (cur as? JsonObject)?.get(k) ?: return null
        return cur
    }
    private fun JsonObject.path(vararg keys: String): String? = (pathEl(*keys) as? JsonPrimitive)?.contentOrNull

    companion object {
        const val PLAYLIST_PREFIX = "yt:"
        private const val KEY_CONFIRMED = "confirmed"
        const val WEB_REMIX_VERSION = "1.20251201.01.00"
        const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val SONGS_FILTER = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"

        fun parseDuration(s: String): Long = s.split(':').fold(0L) { acc, p -> acc * 60 + (p.toLongOrNull() ?: 0) } * 1000

        fun bigThumb(url: String) = url.replace(Regex("""=w\d+-h\d+[^/]*$"""), "=w1200-h1200-l90-rj")
    }
}
