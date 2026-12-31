package app.qsmusic.core.data.applemusic

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import android.content.Context
import android.util.Base64
import android.webkit.CookieManager
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import app.qsmusic.core.model.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppleMusicApi @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("apple_music", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.AppleMusicApi) }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val tokenLock = Mutex()

    private val _loggedIn = MutableStateFlow(hasUserToken())
    val loggedIn: StateFlow<Boolean> = _loggedIn

    val storefront: String get() = prefs.getString(KEY_STOREFRONT, null) ?: "cn"

    fun saveStorefront(value: String) {
        if (value.isNotBlank()) prefs.edit().putString(KEY_STOREFRONT, value.lowercase()).apply()
    }

    val cacheSession get() = if (loggedIn.value) prefs.getString("cache_session", "first") else null
    fun refreshLogin() { _loggedIn.value = hasUserToken() }

    fun logout() {
        val cm = CookieManager.getInstance()
        listOf("https://music.apple.com", "https://apple.com", "https://idmsa.apple.com").forEach { url ->
            cm.getCookie(url)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }?.forEach { name ->
                cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.apple.com")
                cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.music.apple.com")
            }
        }
        cm.flush()
        prefs.edit().putString("cache_session", java.util.UUID.randomUUID().toString()).remove(KEY_STOREFRONT).apply()
        _loggedIn.value = false
    }

    private fun hasUserToken(): Boolean =
        CookieManager.getInstance().getCookie("https://music.apple.com")?.contains("media-user-token=") == true

    private fun JsonObject.text(k: String) = (get(k) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.rows() = (get("data") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.related(k: String) = ((get("relationships") as? JsonObject)?.get(k) as? JsonObject)?.rows().orEmpty()
    private fun JsonObject.art(): String? {
        val art = get("artwork") as? JsonObject ?: return null
        return art.text("url")?.replace("{w}", art.text("width") ?: "1200")
            ?.replace("{h}", art.text("height") ?: "1200")
    }
    private fun JsonObject.credits(a: JsonObject) = related("artists").mapIndexedNotNull { index, it ->
        val id = it.text("id") ?: return@mapIndexedNotNull null
        val names = a.text("artistName").orEmpty().split(" & ", ", ", "、")
        val name = (it["attributes"] as? JsonObject)?.text("name")
            ?: if (names.size == related("artists").size) names[index] else if (index == 0) a.text("artistName") else null
        Artist("am:$id", name ?: return@mapIndexedNotNull null)
    }.ifEmpty { listOfNotNull(a.text("artistName")?.let { Artist("", it) }) }

    private fun song(row: JsonObject, album: Album? = null): Track? {
        val data = row.related("catalog").firstOrNull { it["attributes"] is JsonObject } ?: row
        val a = data["attributes"] as? JsonObject ?: return null
        val id = (a["playParams"] as? JsonObject)?.text("catalogId") ?: data.text("id") ?: return null
        return Track(Source.AppleMusic, id, a.text("name") ?: return null,
            data.credits(a).map { artist -> album?.artists?.find { artist.id.isEmpty() && it.name == artist.name } ?: artist },
            a.text("albumName") ?: album?.name.orEmpty(), a.art() ?: album?.coverUrl,
            a.text("durationInMillis")?.toLongOrNull() ?: 0,
            album?.id ?: data.related("albums").firstOrNull()?.text("id")?.let { "am:$it" })
    }

    private fun record(row: JsonObject): Album? {
        val a = row["attributes"] as? JsonObject ?: return null
        val date = runCatching { java.time.LocalDate.parse(a.text("releaseDate")).toEpochDay() * 86400000L }.getOrDefault(0L)
        return Album(Source.AppleMusic, "am:" + (row.text("id") ?: return null), a.text("name") ?: return null,
            a.art(), row.credits(a), date, a.text("trackCount")?.toIntOrNull() ?: 0,
            if (a.text("isSingle") == "true") "Single" else UiText.Album(), company = a.text("recordLabel"))
    }

    private fun profile(row: JsonObject): ArtistProfile? {
        val a = row["attributes"] as? JsonObject ?: return null
        return ArtistProfile(Source.AppleMusic, "am:" + (row.text("id") ?: return null),
            a.text("name") ?: return null, a.art(), a.art())
    }

    private suspend fun catalog(path: String) = withContext(Dispatchers.IO) {
        json.parseToJsonElement(get("https://amp-api.music.apple.com/v1/catalog/$storefront/$path")).jsonObject
    }

    private suspend fun pages(path: String): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        var next = path
        repeat(20) {
            val data = catalog(next)
            out += data.rows()
            val prefix = "/v1/catalog/$storefront/"
            next = data.text("next")?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix) ?: return out
        }
        return out
    }

    private suspend fun search(query: String, types: String): JsonObject {
        val term = java.net.URLEncoder.encode(query, "UTF-8")
        return catalog("search?term=$term&types=$types&limit=25")["results"]?.jsonObject ?: JsonObject(emptyMap())
    }

    private suspend fun lookup(entity: String, id: String? = null, term: String? = null) = withContext(Dispatchers.IO) {
        val route = if (id == null) "search" else "lookup"
        val url = "https://itunes.apple.com/$route".toHttpUrl().newBuilder()
            .addQueryParameter("country", storefront).addQueryParameter("entity", entity)
            .addQueryParameter("limit", if (id == null) "25" else "200")
        if (id != null) url.addQueryParameter("id", id) else url.addQueryParameter("term", term)
        AppleLookup(fetch(url.build().toString()))
    }

    private suspend fun <T> withLookup(primary: suspend () -> T, fallback: suspend () -> T): T =
        try { primary() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { fallback() }

    suspend fun searchSongs(query: String) = withLookup({
        search(query, "songs")["songs"]?.jsonObject?.rows().orEmpty().mapNotNull { song(it) }
    }) { lookup("song", term = query).songs() }

    suspend fun searchCatalog(query: String) = withLookup({
        val result = search(query, "artists,albums")
        result["artists"]?.jsonObject?.rows().orEmpty().mapNotNull(::profile) to
            result["albums"]?.jsonObject?.rows().orEmpty().mapNotNull(::record)
    }) {
        val albums = lookup("album", term = query)
        val artists = runCatching { lookup("musicArtist", term = query).artists() }.getOrDefault(albums.artists())
        artists to albums.albums()
    }

    suspend fun artist(id: String) = withLookup({
        profile(catalog("artists/$id").rows().first()) ?: error(UiText.ArtistNotFound())
    }) { lookup("musicArtist", id).artists().first { it.id == "am:$id" } }

    suspend fun artistAlbums(id: String) = withLookup({
        pages("artists/$id/albums?limit=100").mapNotNull(::record).sortedByDescending { it.publishTime }
    }) { lookup("album", id).albums() }

    suspend fun topSongs(id: String) = withLookup({
        catalog("artists/$id/view/top-songs").rows().mapNotNull { song(it) }
    }) { lookup("song", id).songs() }

    suspend fun album(id: String): Pair<Album, List<Track>> = withLookup({
        val album = record(catalog("albums/$id").rows().first()) ?: error(UiText.AlbumNotFound())
        album to pages("albums/$id/tracks?limit=100").filter { it.text("type") == "songs" }.mapNotNull { song(it, album) }
    }) {
        val result = lookup("song", id)
        result.albums().first { it.id == "am:$id" } to result.songs().filter { it.albumId == "am:$id" }
    }
    suspend fun songsById(ids: List<String>): List<Track> {
        val rows = catalog("songs?ids=" + ids.joinToString(",")).rows().mapNotNull { song(it) }.associateBy { it.id }
        return ids.mapNotNull { rows[it] }
    }
    internal suspend fun equivalentSongs(id: String): List<Track> {
        if (id.isEmpty() || !id.all { it in '0'..'9' }) return emptyList()
        return catalog("songs?filter%5Bequivalents%5D=$id").rows().mapNotNull { song(it) }
    }

    suspend fun details(id: String) = song(catalog("songs/$id").rows().first())

    suspend fun libraryPlaylists(): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        val body = get("https://amp-api.music.apple.com/v1/me/library/playlists?limit=100", userToken = true)
        val data = json.parseToJsonElement(body).jsonObject["data"] as? JsonArray ?: return@withContext emptyList()
        data.mapNotNull { el ->
            val id = el.jsonObject["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val a = el.jsonObject["attributes"]?.jsonObject ?: return@mapNotNull null
            val name = a["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val isLiked = name in setOf("喜爱的歌曲", "Favorite Songs", "Favourite Songs", "我喜爱的歌曲")
            app.qsmusic.core.model.Playlist(
                source = Source.AppleMusic,
                id = PLAYLIST_PREFIX + id,
                name = name,
                coverUrl = a["artwork"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull?.replace("{w}", "600")?.replace("{h}", "600"),
                trackCount = 0,
                creator = null,
                isLiked = isLiked,
                acceptsTracks = a.text("canEdit") == "true" && !isLiked,
            )
        }
    }

    suspend fun libraryPlaylistTracks(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val rawId = playlistId.removePrefix(PLAYLIST_PREFIX)
        if (rawId == CHART_ID) return@withContext publicChart()
        val isCatalog = rawId.startsWith(CATALOG_PREFIX)
        val id = rawId.removePrefix(CATALOG_PREFIX)
        val out = mutableListOf<Track>()
        var next: String? = if (isCatalog) {
            "/v1/catalog/$storefront/playlists/$id/tracks?limit=100"
        } else {
            "/v1/me/library/playlists/$id/tracks?limit=100&include=catalog"
        }
        var pages = 0
        while (next != null && pages < 20) {
            val o = json.parseToJsonElement(get("https://amp-api.music.apple.com$next", userToken = !isCatalog)).jsonObject
            o.rows().mapNotNullTo(out) { song(it) }
            next = o["next"]?.jsonPrimitive?.contentOrNull
            pages++
        }
        out
    }

    suspend fun recommendPlaylists(page: Int = 0): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        if (!loggedIn.value) return@withContext emptyList()
        runCatching {
            val body = get("https://amp-api.music.apple.com/v1/me/recommendations?limit=10&offset=${page * 10}", userToken = true)
            val groups = json.parseToJsonElement(body).jsonObject["data"] as? JsonArray ?: return@runCatching emptyList()
            val out = ArrayList<app.qsmusic.core.model.Playlist>()
            for (g in groups) {
                val contents = g.jsonObject["relationships"]?.jsonObject?.get("contents")?.jsonObject?.get("data") as? JsonArray ?: continue
                for (item in contents) {
                    val o = item.jsonObject
                    val type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (type != "playlists" && type != "library-playlists") continue
                    val id = o["id"]?.jsonPrimitive?.contentOrNull ?: continue
                    val a = o["attributes"]?.jsonObject ?: continue
                    val name = a["name"]?.jsonPrimitive?.contentOrNull ?: continue
                    val prefix = if (type == "playlists") PLAYLIST_PREFIX + CATALOG_PREFIX else PLAYLIST_PREFIX
                    out += app.qsmusic.core.model.Playlist(
                        source = Source.AppleMusic,
                        id = prefix + id,
                        name = name,
                        coverUrl = a["artwork"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull?.replace("{w}", "600")?.replace("{h}", "600"),
                        trackCount = 0,
                        creator = a["curatorName"]?.jsonPrimitive?.contentOrNull,
                    )
                }
            }
            out.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun mediaUserToken(): String? = CookieManager.getInstance().getCookie("https://music.apple.com")
        ?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("media-user-token=") }?.substringAfter('=')


    suspend fun lovedSongIds(ids: List<String>): Set<String> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptySet()
        val body = get("https://amp-api.music.apple.com/v1/me/ratings/songs?ids=${ids.joinToString(",")}", userToken = true)
        val data = json.parseToJsonElement(body).jsonObject["data"] as? kotlinx.serialization.json.JsonArray ?: return@withContext emptySet()
        data.mapNotNull { el ->
            val o = el.jsonObject
            val v = o["attributes"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            o["id"]?.jsonPrimitive?.contentOrNull?.takeIf { v == 1 }
        }.toSet()
    }

    suspend fun addTrack(playlist: String, song: String) = withContext(Dispatchers.IO) {
        val id = playlist.removePrefix(PLAYLIST_PREFIX)
        require(id.matches(Regex("p[.][A-Za-z0-9_-]+")) && song.matches(Regex("[0-9]+")))
        val data = """{"data":[{"id":"$song","type":"songs"}]}"""
        val request = Request.Builder().url("https://amp-api.music.apple.com/v1/me/library/playlists/$id/tracks")
            .header("Authorization", "Bearer ${token(forceRefresh = false)}")
            .header("Media-User-Token", mediaUserToken() ?: throw IOException(UiText.SignInTo("Apple Music")))
            .header("Origin", "https://music.apple.com").header("User-Agent", UA)
            .post(data.toRequestBody("application/json".toMediaType())).build()
        http.newCall(request).execute().use { if (!it.isSuccessful) throw IOException(UiText.ActionFailed()) }
    }

    suspend fun loveSong(id: String, love: Boolean) = withContext(Dispatchers.IO) {
        val url = "https://amp-api.music.apple.com/v1/me/ratings/songs/$id"
        val b = Request.Builder().url(url)
            .header("Authorization", "Bearer ${token(forceRefresh = false)}")
            .header("Media-User-Token", mediaUserToken() ?: throw IOException(UiText.SignInTo("Apple Music")))
            .header("Origin", "https://music.apple.com")
            .header("User-Agent", UA)
        if (love) b.put("""{"type":"rating","attributes":{"value":1}}""".toRequestBody("application/json".toMediaType())) else b.delete()
        http.newCall(b.build()).execute().use { res ->
            if (!res.isSuccessful && !(res.code == 404 && !love)) throw IOException("Apple Music: " + UiText.RequestFailed() + " (" + res.code + ")")
        }
    }

    suspend fun get(url: String, retried: Boolean = false, userToken: Boolean = false): String {
        val token = token(forceRefresh = retried)
        val builder = Request.Builder().url(url)
        if (userToken) builder.header("Media-User-Token", mediaUserToken() ?: throw IOException(UiText.SignInTo("Apple Music")))
        val req = builder
            .header("Authorization", "Bearer $token")
            .header("Origin", "https://music.apple.com")
            .header("User-Agent", UA)
            .build()
        val (code, body) = withContext(Dispatchers.IO) {
            http.newCall(req).execute().use { res -> res.code to (if (res.isSuccessful) res.body.string() else "") }
        }
        if ((code == 401 || code == 403) && !retried) return get(url, retried = true, userToken = userToken)
        if (code !in 200..299) throw IOException("Apple Music: " + UiText.RequestFailed() + " (" + code + ")")
        return body
    }

    private suspend fun token(forceRefresh: Boolean): String = tokenLock.withLock {
        val saved = prefs.getString(KEY_TOKEN, null)
        if (!forceRefresh && saved != null && expiry(saved) > System.currentTimeMillis() + 86_400_000L) return@withLock saved
        val fresh = withContext(Dispatchers.IO) { scrapeToken() }
        prefs.edit().putString(KEY_TOKEN, fresh).apply()
        fresh
    }

    suspend fun developerToken(): String = token(forceRefresh = false)

    private fun scrapeToken(): String {
        val page = fetch("https://music.apple.com/us/new")
        val scripts = Regex("""/assets/[^"']+\.js""").findAll(page).map { it.value }.distinct()
            .sortedByDescending { it.contains("index") }.toList()
        for (path in scripts) {
            val js = fetch("https://music.apple.com$path")
            Regex("""["'](eyJ[A-Za-z0-9_=-]+\.[A-Za-z0-9_=-]+\.[A-Za-z0-9_=-]+)["']""").find(js)?.let { return it.groupValues[1] }
        }
        throw IOException("Apple Music: " + UiText.MissingAccessToken())
    }

    /** Top chart songs (Apple Music Catalog if available, else public Apple RSS). */
    suspend fun topChartSongs(limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        withLookup({
            val charts = catalog("charts?types=songs&limit=$limit")["results"]?.jsonObject?.get("songs")?.let { it as? JsonArray }
            charts?.firstOrNull()?.jsonObject?.rows().orEmpty().mapNotNull { song(it) }.ifEmpty { publicChart().take(limit) }
        }) { publicChart().take(limit) }
    }

    /** Top chart & new release albums (Apple Music Catalog if available, else public Apple RSS). */
    suspend fun topChartAlbums(limit: Int = 16): List<Album> = withContext(Dispatchers.IO) {
        withLookup({
            val charts = catalog("charts?types=albums&limit=$limit")["results"]?.jsonObject?.get("albums")?.let { it as? JsonArray }
            charts?.firstOrNull()?.jsonObject?.rows().orEmpty().mapNotNull(::record).ifEmpty { publicAlbums(limit) }
        }) { publicAlbums(limit) }
    }

    private fun publicAlbums(limit: Int): List<Album> {
        val feed = json.parseToJsonElement(fetch("https://rss.marketingtools.apple.com/api/v2/$storefront/music/most-played/$limit/albums.json"))
            .jsonObject["feed"] as? JsonObject ?: return emptyList()
        val rows = (feed["results"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        return rows.mapNotNull { r ->
            val id = r.text("id") ?: return@mapNotNull null
            val name = r.text("name") ?: return@mapNotNull null
            val artist = r.text("artistName").orEmpty()
            Album(
                source = Source.AppleMusic,
                id = "am:$id",
                name = name,
                coverUrl = r.text("artworkUrl100")?.replace("100x100bb", "600x600bb"),
                artists = listOf(Artist(r.text("artistId")?.let { "am:$it" }.orEmpty(), artist.ifBlank { UiText.UnknownArtist() })),
            )
        }
    }

    private fun publicChart(): List<Track> {
        val feed = json.parseToJsonElement(fetch("https://rss.marketingtools.apple.com/api/v2/$storefront/music/most-played/100/songs.json"))
            .jsonObject["feed"] as? JsonObject ?: throw IOException("Apple Music: " + UiText.InvalidResponse())
        val rows = (feed["results"] as? kotlinx.serialization.json.JsonArray).orEmpty().filterIsInstance<JsonObject>()
        return rows.mapNotNull { r ->
            val id = r.text("id") ?: return@mapNotNull null
            val name = r.text("name") ?: return@mapNotNull null
            val artist = r.text("artistName").orEmpty()
            Track(
                Source.AppleMusic, id, name,
                listOf(Artist(r.text("artistId")?.let { "am:$it" }.orEmpty(), artist.ifBlank { UiText.UnknownArtist() })),
                "", r.text("artworkUrl100")?.replace("100x100bb", "600x600bb"), 0,
            )
        }.ifEmpty { throw IOException("Apple Music: " + UiText.NoSongs()) }
    }

    private fun fetch(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.9").build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("$url ${res.code}")
            return res.body.string()
        }
    }

    private fun expiry(jwt: String): Long = runCatching {
        val payload = String(Base64.decode(jwt.split('.')[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        (json.parseToJsonElement(payload).jsonObject["exp"]?.jsonPrimitive?.longOrNull ?: 0L) * 1000L
    }.getOrDefault(0L)

    companion object {
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val KEY_TOKEN = "token"
        private const val KEY_STOREFRONT = "storefront"
        const val PLAYLIST_PREFIX = "am:"
        private const val CATALOG_PREFIX = "cat:"
        const val CHART_ID = "chart:top"
    }
}
