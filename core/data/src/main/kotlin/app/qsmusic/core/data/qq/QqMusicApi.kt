package app.qsmusic.core.data.qq

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import android.content.Context
import android.util.Base64
import app.qsmusic.core.data.artist.withCatalog
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class QqProfile(val uin: String, val nickname: String)

@Singleton
class QqMusicApi @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("qq_music_auth", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.QqMusicApi) }
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<QqProfile?> = _profile.asStateFlow()

    val isLoggedIn: Boolean get() = !prefs.getString(KEY_COOKIE, null).isNullOrBlank()

    private fun loadProfile(): QqProfile? {
        val uin = prefs.getString(KEY_UIN, null) ?: return null
        return QqProfile(uin, prefs.getString(KEY_NAME, null) ?: "QQ $uin")
    }

    fun saveCookie(cookie: String, uin: String, nickname: String? = null) {
        val cleanUin = uin.removePrefix("o").trimStart('0').ifBlank { uin }
        val name = nickname?.takeIf { it.isNotBlank() } ?: "QQ $cleanUin"
        prefs.edit()
            .putString(KEY_COOKIE, cookie)
            .putString(KEY_UIN, cleanUin)
            .putString(KEY_NAME, name)
            .apply()
        _profile.value = QqProfile(cleanUin, name)
    }

    fun logout() {
        prefs.edit().clear().apply()
        _profile.value = null
    }

    suspend fun searchSongs(query: String, limit: Int = 20): List<Track> = searchRows(query, limit, 0, "song").mapNotNull { it.toTrack() }

    suspend fun searchAlbums(query: String) = searchRows(query, 20, 2, "album").mapNotNull { el ->
        val row = el as? JsonObject ?: return@mapNotNull null
        val mid = row.str("albumMID") ?: row.str("albumMid") ?: row.str("mid") ?: return@mapNotNull null
        val name = row.str("albumName") ?: row.str("name") ?: return@mapNotNull null
        val singers = row["singer"]?.arr().orEmpty().filterIsInstance<JsonObject>().mapNotNull { s ->
            val n = s.str("name") ?: return@mapNotNull null
            Artist(app.qsmusic.core.data.artist.RelatedCatalog.key(Source.QQ, n, native = s.str("mid").orEmpty()), n)
        }
        app.qsmusic.core.model.Album(Source.QQ, app.qsmusic.core.data.artist.RelatedCatalog.key(Source.QQ, name, native = mid),
            name, "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg", singers)
    }

    suspend fun catalogSongs(mid: String, album: Boolean) = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            putJsonObject("comm") { put("ct", 24); put("cv", 10000) }
            putJsonObject("req") {
                put("method", if (album) "GetAlbumSongList" else "get_singer_detail_info")
                put("module", if (album) "music.musichallAlbum.AlbumSongList" else "music.web_singer_info_svr")
                putJsonObject("param") {
                    put("num", 100)
                    if (album) {
                        put("albumMid", mid); put("albumID", 0); put("begin", 0); put("order", 2)
                    } else {
                        put("singermid", mid); put("sin", 0); put("sort", 5)
                    }
                }
            }
        }
        val data = postMusicu(payload).obj("req")?.obj("data")
        (data?.get("songList") ?: data?.get("songlist") ?: data?.get("list"))?.arr().orEmpty().mapNotNull {
            val row = it as? JsonObject ?: return@mapNotNull null
            (row.obj("songInfo") ?: row.obj("musicData") ?: row).toTrack()
        }
    }

    private suspend fun searchRows(query: String, limit: Int, type: Int, field: String): List<JsonElement> = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            putJsonObject("comm") { put("ct", "19"); put("cv", "1859"); put("uin", "0") }
            putJsonObject("req") {
                put("method", "DoSearchForQQMusicDesktop")
                put("module", "music.search.SearchCgiService")
                putJsonObject("param") {
                    put("grp", 1)
                    put("num_per_page", limit)
                    put("page_num", 1)
                    put("query", query)
                    put("search_type", type)
                }
            }
        }
        val root = postMusicu(payload)
        val list = root.obj("req")?.obj("data")?.obj("body")?.obj(field)?.get("list")?.arr().orEmpty()
        list
    }

    suspend fun songUrl(songMid: String, quality: AudioQuality = AudioQuality.Lossless): String? = withContext(Dispatchers.IO) {
        val uin = prefs.getString(KEY_UIN, "0") ?: "0"
        val candidates = when (quality) {
            AudioQuality.HiRes, AudioQuality.Lossless -> listOf("F000$songMid.flac", "M800$songMid.mp3", "M500$songMid.mp3", "C400$songMid.m4a")
            AudioQuality.Exhigh -> listOf("M800$songMid.mp3", "M500$songMid.mp3", "C400$songMid.m4a")
            AudioQuality.Higher, AudioQuality.Standard -> listOf("M500$songMid.mp3", "C400$songMid.m4a")
        }
        for (filename in candidates) {
            val url = runCatching { requestVkey(songMid, filename, uin) }.getOrNull()
            if (!url.isNullOrBlank()) return@withContext url
        }
        null
    }

    private fun requestVkey(songMid: String, filename: String, uin: String): String? {
        val payload = buildJsonObject {
            putJsonObject("comm") { put("uin", uin); put("format", "json"); put("ct", 24); put("cv", 0) }
            putJsonObject("req") {
                put("module", "vkey.GetVkeyServer")
                put("method", "CgiGetVkey")
                putJsonObject("param") {
                    put("guid", "10000")
                    putJsonArray("songmid") { add(JsonPrimitive(songMid)) }
                    putJsonArray("filename") { add(JsonPrimitive(filename)) }
                    putJsonArray("songtype") { add(JsonPrimitive(0)) }
                    put("uin", uin)
                    put("loginflag", if (uin != "0") 1 else 0)
                    put("platform", "20")
                }
            }
        }
        val data = postMusicu(payload).obj("req")?.obj("data") ?: return null
        val sip = data["sip"]?.arr()?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull } ?: "https://ws.stream.qqmusic.qq.com/"
        val purl = (data["midurlinfo"]?.arr()?.firstOrNull() as? JsonObject)?.str("purl")?.takeIf { it.isNotBlank() } ?: return null
        return if (purl.startsWith("http")) purl else sip.replace("http://", "https://") + purl
    }

    suspend fun lyrics(songMid: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg".toHttpUrl().newBuilder()
                .addQueryParameter("songmid", songMid)
                .addQueryParameter("format", "json")
                .addQueryParameter("nobase64", "0")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://y.qq.com/")
                .header("User-Agent", UA)
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null to null
                val o = json.parseToJsonElement(res.body.string()).jsonObject
                val lrc = o.str("lyric")?.takeIf { it.isNotBlank() }?.let { String(Base64.decode(it, Base64.DEFAULT), Charsets.UTF_8) }
                val trans = o.str("trans")?.takeIf { it.isNotBlank() }?.let { String(Base64.decode(it, Base64.DEFAULT), Charsets.UTF_8) }
                lrc to trans
            }
        }.getOrDefault(null to null)
    }

    suspend fun userPlaylists(): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        val uin = prefs.getString(KEY_UIN, null) ?: return@withContext emptyList()
        val created = runCatching {
            val o = getJson("https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?hostuin=$uin&sin=0&size=200&g_tk=5381&loginUin=$uin&format=json")
            o.obj("data")?.get("disslist")?.arr().orEmpty().mapNotNull { el ->
                val d = el as? JsonObject ?: return@mapNotNull null
                val tid = d.num("tid")?.takeIf { it != "0" } ?: return@mapNotNull null
                val name = d.str("diss_name") ?: return@mapNotNull null
                val isLiked = d.num("dirid") == "201" || name == "我喜欢" || name == "我最爱听"
                app.qsmusic.core.model.Playlist(
                    source = Source.QQ, id = PLAYLIST_PREFIX + tid,
                    name = name,
                    coverUrl = d.str("diss_cover")?.replace("http://", "https://")?.takeIf { it.isNotBlank() },
                    trackCount = d.num("song_cnt")?.toIntOrNull() ?: 0, creator = null,
                    isLiked = isLiked,
                )
            }
        }
        val collected = runCatching {
            val o = getJson("https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?ct=20&cid=205360956&userid=$uin&reqtype=3&sin=0&ein=100&format=json")
            o.obj("data")?.get("cdlist")?.arr().orEmpty().mapNotNull { el ->
                val d = el as? JsonObject ?: return@mapNotNull null
                val id = d.num("dissid") ?: return@mapNotNull null
                app.qsmusic.core.model.Playlist(
                    source = Source.QQ, id = PLAYLIST_PREFIX + id,
                    name = d.str("dissname") ?: return@mapNotNull null,
                    coverUrl = d.str("logo")?.replace("http://", "https://")?.takeIf { it.isNotBlank() },
                    trackCount = d.num("songnum")?.toIntOrNull() ?: 0, creator = d.str("nickname"), subscribed = true,
                )
            }
        }
        if (created.isFailure && collected.isFailure) throw IOException("QQ Music: " + UiText.CouldnTLoadPlaylist())
        (created.getOrDefault(emptyList()) + collected.getOrDefault(emptyList())).distinctBy { it.id }
    }

    suspend fun playlistTracks(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val id = playlistId.removePrefix(PLAYLIST_PREFIX)
        if (id.startsWith(TOPLIST_PREFIX)) return@withContext toplistTracks(id.removePrefix(TOPLIST_PREFIX))
        val uin = prefs.getString(KEY_UIN, "0") ?: "0"
        val o = getJson("https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$id&format=json&g_tk=5381&loginUin=$uin")
        val songs = (o["cdlist"]?.arr()?.firstOrNull() as? JsonObject)?.get("songlist")?.arr()
            ?: throw IOException("QQ Music: " + UiText.NoSongs())
        songs.mapNotNull { it.toTrack() }
    }

    suspend fun morePlaylists(page: Int) = withContext(Dispatchers.IO) {
        val start = (page - 1) * 30
        val data = getJson("https://c.y.qq.com/splcloud/fcgi-bin/fcg_get_diss_by_tag.fcg?categoryId=10000000&sortId=5&sin=$start&ein=${start + 29}&format=json&platform=yqq.json&g_tk=5381")
        data.obj("data")?.get("list")?.arr().orEmpty().filterIsInstance<JsonObject>().mapNotNull { p ->
            app.qsmusic.core.model.Playlist(Source.QQ, PLAYLIST_PREFIX + (p.num("dissid") ?: return@mapNotNull null),
                p.str("dissname") ?: return@mapNotNull null, p.str("imgurl")?.replace("http://", "https://"),
                0, p.obj("creator")?.str("name"))
        }
    }

    suspend fun recommendPlaylists(): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        runCatching {
            val uin = prefs.getString(KEY_UIN, "0") ?: "0"
            val payload = buildJsonObject {
                putJsonObject("comm") { put("ct", 24); put("uin", uin) }
                putJsonObject("recomPlaylist") {
                    put("method", "get_hot_recommend")
                    put("module", "playlist.HotRecommendServer")
                    putJsonObject("param") { put("async", 1); put("cmd", 2) }
                }
            }
            val root = postMusicu(payload)
            root.obj("recomPlaylist")?.obj("data")?.get("v_hot")?.arr().orEmpty().mapNotNull { el ->
                val d = el as? JsonObject ?: return@mapNotNull null
                val id = d.num("content_id") ?: return@mapNotNull null
                val name = d.str("title") ?: return@mapNotNull null
                app.qsmusic.core.model.Playlist(
                    source = Source.QQ,
                    id = PLAYLIST_PREFIX + id,
                    name = name,
                    coverUrl = d.str("cover")?.replace("http://", "https://")?.takeIf { it.isNotBlank() },
                    trackCount = 0,
                    creator = d.str("username"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun getJson(url: String): JsonObject {
        val b = Request.Builder().url(url).header("Referer", "https://y.qq.com/").header("User-Agent", UA).get()
        prefs.getString(KEY_COOKIE, null)?.takeIf { it.isNotBlank() }?.let { b.header("Cookie", it) }
        http.newCall(b.build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("QQ Music: " + UiText.RequestFailed() + " (" + res.code + ")")
            val text = res.body.string().trim().let { t -> if (t.startsWith("{")) t else t.substringAfter('(').substringBeforeLast(')') }
            return json.parseToJsonElement(text).jsonObject
        }
    }

    private fun JsonObject.num(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun toplistTracks(topId: String): List<Track> {
        val payload = buildJsonObject {
            putJsonObject("comm") { put("ct", 24); put("cv", 0) }
            putJsonObject("detail") {
                put("module", "musicToplist.ToplistInfoServer")
                put("method", "GetDetail")
                putJsonObject("param") { put("topId", topId.toInt()); put("offset", 0); put("num", 100); put("period", "") }
            }
        }
        val songs = postMusicu(payload).obj("detail")?.obj("data")?.get("songInfoList")?.arr()
            ?: throw IOException("QQ Music: " + UiText.NoSongs())
        return songs.mapNotNull { it.toTrack() }
    }

    /** New song releases via QQ musicu (public). */
    suspend fun newSongs(limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                putJsonObject("comm") { put("ct", 24); put("cv", 0) }
                putJsonObject("req") {
                    put("module", "newsong.NewSongServer")
                    put("method", "get_new_song_info")
                    putJsonObject("param") { put("type", 5) }
                }
            }
            val list = postMusicu(payload).obj("req")?.obj("data")?.get("songlist")?.arr().orEmpty()
            list.take(limit).mapNotNull { it.toTrack() }
        }.getOrDefault(emptyList())
    }

    /** New album releases via QQ musicu (public). */
    suspend fun newAlbums(limit: Int = 16): List<Album> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                putJsonObject("comm") { put("ct", 24); put("cv", 0) }
                putJsonObject("req") {
                    put("module", "newalbum.NewAlbumServer")
                    put("method", "get_new_album_info")
                    putJsonObject("param") { put("area", 1); put("sin", 0); put("num", limit) }
                }
            }
            val list = postMusicu(payload).obj("req")?.obj("data")?.get("albums")?.arr().orEmpty()
            list.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val mid = o.str("mid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = o.str("name") ?: return@mapNotNull null
                val singers = o["singers"]?.arr().orEmpty().mapNotNull { s ->
                    val so = s as? JsonObject ?: return@mapNotNull null
                    Artist(so.str("mid").orEmpty(), so.str("name") ?: return@mapNotNull null)
                }
                Album(
                    source = Source.QQ,
                    id = "qq:$mid",
                    name = name,
                    coverUrl = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg",
                    artists = singers.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) },
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun postMusicu(payload: JsonObject): JsonObject {
        val reqBuilder = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("User-Agent", UA)
            .post(payload.toString().toRequestBody(JSON))
        prefs.getString(KEY_COOKIE, null)?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Cookie", it) }
        http.newCall(reqBuilder.build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("QQ Music: " + UiText.RequestFailed() + " (" + res.code + ")")
            return json.parseToJsonElement(res.body.string()).jsonObject
        }
    }

    private fun JsonElement.toTrack(): Track? {
        val o = this as? JsonObject ?: return null
        val mid = o.str("mid")?.takeIf { it.isNotBlank() } ?: return null
        val title = o.str("title") ?: o.str("name") ?: return null
        val album = o.obj("album")
        val albumMid = album?.str("mid")?.takeIf { it.isNotBlank() }
        val cover = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R500x500M000$it.jpg" }
        val singers = o["singer"]?.arr().orEmpty().mapNotNull { el ->
            val s = el as? JsonObject ?: return@mapNotNull null
            Artist(s.str("mid").orEmpty(), s.str("name") ?: return@mapNotNull null)
        }
        val dur = (o["interval"]?.let { (it as? JsonPrimitive)?.longOrNull } ?: 0L) * 1000L
        return Track(
            source = Source.QQ,
            id = mid,
            title = title,
            artists = singers.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) },
            album = album?.str("name").orEmpty(),
            coverUrl = cover,
            durationMs = dur,
        ).withCatalog(albumMid.orEmpty())
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.arr(): JsonArray? = this as? JsonArray

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_UIN = "uin"
        private const val KEY_NAME = "name"
        const val PLAYLIST_PREFIX = "qq:"
        const val TOPLIST_PREFIX = "top:"
    }
}
