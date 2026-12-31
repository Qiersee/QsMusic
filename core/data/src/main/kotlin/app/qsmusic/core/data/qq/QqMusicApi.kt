package app.qsmusic.core.data.qq

import kotlinx.coroutines.ensureActive

import app.qsmusic.core.data.player.AudioVariant
import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import android.content.Context
import app.qsmusic.core.data.player.AudioOption
import kotlinx.coroutines.currentCoroutineContext
import app.qsmusic.core.data.artist.withCatalog
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.data.artist.RelatedCatalog
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.TrackPage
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class QqProfile(val uin: String, val nickname: String, val vip: Boolean = false, val expired: Boolean = false)

@Singleton
class QqMusicApi @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("qq_music_auth", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.QqMusicApi) }
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private val media = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, QqMedia>(512, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, QqMedia>?) = size > 3000
        }
    )
    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<QqProfile?> = _profile.asStateFlow()

    val isLoggedIn: Boolean get() = profile.value?.expired == false && !prefs.getString(KEY_COOKIE, null).isNullOrBlank()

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

    suspend fun searchArtists(query: String) = searchRows(query, 20, 1, "singer").mapNotNull { el ->
        val row = el as? JsonObject ?: return@mapNotNull null
        val mid = row.field("singerMID", "mid") ?: return@mapNotNull null
        val name = row.field("singerName", "name") ?: return@mapNotNull null
        ArtistProfile(Source.QQ, RelatedCatalog.key(Source.QQ, name, native = mid), name,
            portrait(mid), null, songCount = row.num("songNum")?.toIntOrNull() ?: 0,
            albumCount = row.num("albumNum")?.toIntOrNull() ?: 0)
    }

    private fun portrait(mid: String) = "https://y.gtimg.cn/music/photo_new/T001R500x500M000$mid.jpg"

    private fun albumRow(row: JsonObject, artistMid: String = ""): Album? {
        val mid = row.field("albumMID", "albumMid", "mid") ?: return null
        val name = row.field("albumName", "name") ?: return null
        fun singer(name: String, mid: String) = Artist(RelatedCatalog.key(Source.QQ, name, native = mid), name)
        val singers = (row["singer_list"] ?: row["singer"])?.arr().orEmpty().filterIsInstance<JsonObject>().mapNotNull {
            singer(it.field("name") ?: return@mapNotNull null, it.field("mid").orEmpty())
        }.ifEmpty { listOfNotNull(row.field("singerName")?.let { singer(it, row.field("singerMID") ?: artistMid) }) }
        val time = runCatching {
            java.time.LocalDate.parse(row.field("publishDate", "publicTime")).atStartOfDay(java.time.ZoneOffset.UTC)
                .toInstant().toEpochMilli()
        }.getOrDefault(0L)
        return Album(Source.QQ, RelatedCatalog.key(Source.QQ, name, native = mid),
            name, "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg", singers,
            publishTime = time, trackCount = row.field("song_count", "totalNum")?.toIntOrNull() ?: 0)
    }

    suspend fun searchAlbums(query: String) = searchRows(query, 20, 2, "album")
        .filterIsInstance<JsonObject>().mapNotNull { albumRow(it) }

    suspend fun artistAlbums(mid: String) = withContext(Dispatchers.IO) {
        collectQqPages<Album>(30, { it.id }) { offset ->
            currentCoroutineContext().ensureActive()
            val data = call("music.musichallAlbum.AlbumListServer", "GetAlbumList", buildJsonObject {
                put("singerMid", mid)
                put("begin", offset)
                put("number", 30)
                put("order", 1)
            })
            val rows = data["albumList"]?.arr().orEmpty().filterIsInstance<JsonObject>()
            rows.mapNotNull { albumRow(it, mid) } to data.num("total")?.toIntOrNull()?.let { offset + rows.size < it }
        }
    }

    private fun singerData(mid: String, offset: Int, count: Int, hot: Boolean) =
        call("music.web_singer_info_svr", "get_singer_detail_info", buildJsonObject {
            put("singermid", mid)
            put("sin", offset)
            put("num", count)
            put("sort", if (hot) 5 else 2)
        })

    suspend fun artist(id: String, mid: String, name: String) = withContext(Dispatchers.IO) {
        val data = singerData(mid, 0, 1, true)
        ArtistProfile(Source.QQ, id, name, portrait(mid), null, data.field("singer_brief"),
            data.num("total_song")?.toIntOrNull() ?: 0, data.num("total_album")?.toIntOrNull() ?: 0)
    }

    suspend fun singerPage(mid: String, offset: Int, hot: Boolean) = withContext(Dispatchers.IO) {
        val data = singerData(mid, offset, 60, hot)
        val rows = data["songlist"]?.arr().orEmpty().mapNotNull { it.toTrack() }
        val total = data.num("total_song")?.toIntOrNull() ?: (offset + rows.size)
        TrackPage(rows, total, rows.isNotEmpty() && offset + rows.size < total)
    }

    suspend fun catalogSongs(mid: String, album: Boolean) = withContext(Dispatchers.IO) {
        if (!album) return@withContext singerPage(mid, 0, true).tracks
        collectQqPages<Track>(100, { it.id }) { offset ->
            currentCoroutineContext().ensureActive()
            val data = call("music.musichallAlbum.AlbumSongList", "GetAlbumSongList", buildJsonObject {
                put("albumMid", mid)
                put("albumID", 0)
                put("num", 100)
                put("begin", offset)
                put("order", 2)
            })
            val rows = data["songList"]?.arr().orEmpty()
            rows.mapNotNull { it.toTrack() } to data.num("totalNum")?.toIntOrNull()?.let { offset + rows.size < it }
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

    private fun call(module: String, method: String, params: JsonObject, owner: String? = null): JsonObject {
        val cookie = prefs.getString(KEY_COOKIE, null)
        if (owner != null && (owner != profile.value?.uin || cookie.isNullOrBlank())) throw IOException(UiText.SignedOut())
        val root = postMusicu(buildJsonObject {
            putJsonObject("comm") {
                put("ct", 24)
                put("cv", 10000)
                put("uin", owner ?: profile.value?.uin ?: "0")
                put("format", "json")
            }
            putJsonObject("req") {
                put("module", module)
                put("method", method)
                put("param", params)
            }
        }, cookie)
        val req = root.obj("req")
        val data = req?.obj("data")
        val error = listOfNotNull(root.num("code"), req?.num("code"), data?.num("code"),
            data?.field("retcode", "retCode")).firstOrNull { it != "0" }
        if (owner != null && cookie != prefs.getString(KEY_COOKIE, null)) throw IOException(UiText.SignedOut())
        if (error != null || data == null) throw IOException("QQ Music: " + UiText.RequestFailed() + " (" + (error ?: "-") + ")")
        return data
    }

    private fun metadata(mid: String, extended: Boolean = false): QqMedia {
        val saved = media[mid]
        if (saved != null && (!extended || saved.hires != null || saved.aac192 != null)) return saved
        val row = runCatching {
            call("music.pf_song_detail_svr", "get_song_detail_yqq", buildJsonObject { put("song_mid", mid) })
                .obj("track_info")?.let(QqMedia::parse)
        }.getOrNull()
        if (row == null || row.mid != mid) return saved ?: QqMedia(mid, mid, null, 0)
        media[mid] = row
        return row
    }

    private val probe by lazy {
        http.newBuilder().callTimeout(2500, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false)
            .followRedirects(false).build()
    }

    private fun confirmed(file: String, stream: AudioVariant): Boolean {
        if (!file.isExtendedQq()) return true
        val url = stream.url.toHttpUrlOrNull() ?: return false
        if (!url.isHttps || !url.host.endsWith(".qqmusic.qq.com") || url.username.isNotEmpty() ||
            url.password.isNotEmpty()) return false
        val request = Request.Builder().url(url).header("Range", "bytes=0-41")
            .header("Accept-Encoding", "identity").build()
        return try {
            probe.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val input = response.body.source()
                input.request(42) && qqHeaderMatches(file, input.readByteArray(42))
            }
        } catch (_: IOException) { false }
    }

    private suspend fun streams(mid: String, quality: AudioQuality): Map<String, AudioVariant> {
        val extended = isLoggedIn && quality >= AudioQuality.Higher
        val song = metadata(mid, extended)
        currentCoroutineContext().ensureActive()
        val files = song.variants(quality, extended)
        val uin = profile.value?.uin ?: "0"
        val data = call("vkey.GetVkeyServer", "CgiGetVkey", buildJsonObject {
            put("guid", "10000")
            putJsonArray("songmid") { files.forEach { add(JsonPrimitive(mid)) } }
            putJsonArray("filename") { files.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("songtype") { files.forEach { add(JsonPrimitive(song.type)) } }
            put("uin", uin)
            put("loginflag", if (uin == "0") 0 else 1)
            put("platform", "20")
        })
        return qqVariants(data, files)
    }

    suspend fun songUrl(songMid: String, quality: AudioQuality = AudioQuality.Lossless): String? =
        songVariant(songMid, quality)?.url

    internal suspend fun songVariant(songMid: String, quality: AudioQuality) = withContext(Dispatchers.IO) {
        streams(songMid, quality).entries.firstOrNull { (file, variant) ->
            currentCoroutineContext().ensureActive()
            confirmed(file, variant)
        }?.value
    }

    internal suspend fun audioOptions(id: String) = withContext(Dispatchers.IO) {
        streams(id, AudioQuality.HiRes).mapNotNull { (file, stream) ->
            currentCoroutineContext().ensureActive()
            if (!confirmed(file, stream)) return@mapNotNull null
            stream.encoding.tier?.let { AudioOption(it, stream.encoding.bitrate) }
        }.distinctBy { it.quality }.reversed()
    }

    suspend fun lyrics(songMid: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val data = runCatching {
            call("music.musichallSong.PlayLyricInfo", "GetPlayLyricInfo", buildJsonObject {
                put("songMid", songMid)
                put("type", media[songMid]?.type ?: 0)
                put("crypt", 0)
                put("qrc", 0)
                put("trans", 1)
            })
        }.getOrNull()
        val original = decodeQqLrc(data?.str("lyric"))
        val translation = decodeQqLrc(data?.str("trans"))
        if (original != null) return@withContext original to translation
        currentCoroutineContext().ensureActive()
        val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("songmid", songMid).addQueryParameter("format", "json")
            .addQueryParameter("nobase64", "0").build()
        val backup = runCatching { getJson(url.toString()) }.getOrNull()
        decodeQqLrc(backup?.str("lyric")) to (decodeQqLrc(backup?.str("trans")) ?: translation)
    }

    // A public profile can fail independently of a valid login. Only the authenticated
    // identity response can verify an existing browser session or explicitly reject it.
    private data class LoginCheck(val confirmed: Boolean, val code: String?, val vip: Int?)

    private fun checkIdentity(cookie: String, uin: String): LoginCheck {
        val root = postMusicu(buildJsonObject {
            putJsonObject("comm") {
                put("ct", 24); put("cv", 10000); put("uin", uin); put("format", "json")
            }
            putJsonObject("req") {
                put("module", "VipLogin.VipLoginInter")
                put("method", "vip_login_base")
                putJsonObject("param") {}
            }
        }, cookie)
        val request = root.obj("req")
        val data = request?.obj("data")
        val identity = data?.obj("identity")
        val code = listOfNotNull(root.num("code"), request?.num("code"), data?.num("code"),
            data?.field("retcode", "retCode")).firstOrNull { it != "0" }
        val confirmed = code == null && QqSession.verified(uin, identity?.num("uin"),
            identity?.num("musicid"), data?.num("uin"), data?.num("musicid"))
        return LoginCheck(confirmed, code, identity?.num("vip")?.toIntOrNull()?.takeIf { confirmed })
    }

    suspend fun verifyBrowserSession(cookie: String, uin: String) = withContext(Dispatchers.IO) {
        checkIdentity(cookie, uin).confirmed
    }

    suspend fun refreshProfile() = withContext(Dispatchers.IO) {
        val user = profile.value ?: return@withContext
        val session = prefs.getString(KEY_COOKIE, null) ?: return@withContext
        val auth = runCatching { checkIdentity(session, user.uin) }.getOrNull()
        val vip = auth?.vip
        currentCoroutineContext().ensureActive()
        val result = runCatching {
            getJson("https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg?cid=205360838&userid=" +
                user.uin + "&loginUin=" + user.uin + "&format=json&g_tk=5381")
        }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (_profile.value !== user || prefs.getString(KEY_COOKIE, null) != session) return@withContext
        val name = result?.obj("data")?.obj("creator")?.field("nick", "nickname")
        _profile.value = user.copy(nickname = name ?: user.nickname,
            vip = vip?.let { it > 0 } ?: user.vip,
            expired = QqSession.expired(user.expired, auth?.code, verifiedIdentity = auth?.confirmed == true))
    }

    private suspend fun createdRows(uin: String): List<JsonObject> {
        val response = runCatching {
            call("music.musicasset.PlaylistBaseRead", "GetPlaylistByUin", buildJsonObject { put("uin", uin) }, uin)
        }.getOrNull()
        val modern = response?.get("v_playlist")?.arr()?.filterIsInstance<JsonObject>()
        if (!modern.isNullOrEmpty() && modern.any { it.field("dirId", "dirid") == "201" }) return modern
        return try {
            collectQqPages(100, { it.field("tid", "dirid").orEmpty() }) { start ->
                currentCoroutineContext().ensureActive()
                val o = getJson("https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?hostuin=$uin&sin=$start&size=100&g_tk=5381&loginUin=$uin&format=json")
                val rows = o.obj("data")?.get("disslist")?.arr() ?: throw IOException(UiText.CouldnTLoadPlaylist())
                rows.filterIsInstance<JsonObject>() to null
            }.ifEmpty { modern.orEmpty() }
        } catch (e: IOException) { modern ?: throw e }
    }

    suspend fun createPlaylist(name: String): Playlist = withContext(Dispatchers.IO) {
        val owner = profile.value?.uin ?: throw IOException(UiText.SignedOut())
        val response = call("music.musicasset.PlaylistBaseWrite", "AddPlaylist",
            buildJsonObject { put("dirName", name.trim()) }, owner)
        val id = response.obj("result")?.num("tid")?.toLongOrNull()?.takeIf { it > 0 }
            ?: throw IOException(UiText.RequestFailed())
        Playlist(Source.QQ, PLAYLIST_PREFIX + id, name.trim(), null, 0, null)
    }

    suspend fun editSong(track: Track, add: Boolean, playlist: String? = null) = withContext(Dispatchers.IO) {
        require(track.source == Source.QQ)
        val owner = profile.value?.uin?.takeIf { isLoggedIn } ?: throw IOException(UiText.SignInTo(UiText.QqMusic()))
        val tid = playlist?.removePrefix(PLAYLIST_PREFIX)?.toLongOrNull() ?: 0L
        val dir = if (playlist == null) 201 else {
            require(tid > 0)
            createdRows(owner).firstOrNull { it.field("tid", "id", "dissid") == tid.toString() }
                ?.field("dirId", "dirid")?.toIntOrNull()?.takeIf { it > 0 && it != 201 }
                ?: throw IOException(UiText.CouldnTLoadPlaylist())
        }
        val song = metadata(track.id)
        if (song.id == null) throw IOException(UiText.RequestFailed())
        currentCoroutineContext().ensureActive()
        val response = call("music.musicasset.PlaylistDetailWrite", if (add) "AddSonglist" else "DelSonglist",
            song.editParams(dir, tid), owner)
        if (response.num("retCode") != "0") throw IOException(UiText.RequestFailed())
    }

    suspend fun userPlaylists(): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        val uin = prefs.getString(KEY_UIN, null) ?: return@withContext emptyList()
        val created = runCatching {
            createdRows(uin).mapNotNull { d ->
                val tid = d.field("tid", "id", "dissid")?.takeUnless { it == "0" } ?: return@mapNotNull null
                val name = d.field("diss_name", "dirName", "title", "name") ?: return@mapNotNull null
                Playlist(Source.QQ, PLAYLIST_PREFIX + tid, name,
                    d.field("diss_cover", "picUrl", "cover", "bigpicUrl")?.replace("http://", "https://"),
                    d.field("song_cnt", "songNum", "songnum")?.toIntOrNull() ?: 0, null,
                    isLiked = d.field("dirid", "dirId") == "201")
            }
        }
        currentCoroutineContext().ensureActive()
        val collected = runCatching {
            collectQqPages(100, { it.id }) { start ->
                currentCoroutineContext().ensureActive()
                val o = getJson("https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?ct=20&cid=205360956&userid=$uin&reqtype=3&sin=$start&ein=" + (start + 99) + "&format=json")
                val rows = o.obj("data")?.get("cdlist")?.arr() ?: throw IOException(UiText.CouldnTLoadPlaylist())
                rows.filterIsInstance<JsonObject>().mapNotNull { d ->
                    val id = d.field("dissid") ?: return@mapNotNull null
                    Playlist(Source.QQ, PLAYLIST_PREFIX + id, d.field("dissname") ?: return@mapNotNull null,
                        d.field("logo")?.replace("http://", "https://"),
                        d.num("songnum")?.toIntOrNull() ?: 0, d.str("nickname"), subscribed = true)
                } to null
            }
        }
        currentCoroutineContext().ensureActive()
        if (created.isFailure && collected.isFailure) throw IOException("QQ Music: " + UiText.CouldnTLoadPlaylist())
        (created.getOrDefault(emptyList()) + collected.getOrDefault(emptyList())).distinctBy { it.id }
    }

    suspend fun playlistTracks(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val id = playlistId.removePrefix(PLAYLIST_PREFIX)
        if (id.startsWith(TOPLIST_PREFIX)) return@withContext toplistTracks(id.removePrefix(TOPLIST_PREFIX))
        val uin = prefs.getString(KEY_UIN, "0") ?: "0"
        val tid = id.toLongOrNull() ?: throw IOException(UiText.NoSongs())
        var received = false
        try {
            return@withContext collectQqPages<Track>(100, { it.id }) { start ->
                currentCoroutineContext().ensureActive()
                val data = call("music.srfDissInfo.DissInfo", "CgiGetDiss", buildJsonObject {
                    put("disstid", tid)
                    put("song_begin", start)
                    put("song_num", 100)
                    put("orderlist", true)
                    put("onlysonglist", false)
                })
                val rows = data["songlist"]?.arr() ?: throw IOException(UiText.NoSongs())
                val total = data.num("total_song_num")?.toIntOrNull()
                val more = when (data.num("hasmore")) {
                    "1", "true" -> true
                    "0", "false" -> false
                    else -> total?.let { start + rows.size < it }
                }
                val page = rows.mapNotNull { it.toTrack() }
                if (page.size != rows.size && more == true) throw IOException(UiText.NoSongs())
                received = true
                page to more
            }
        } catch (e: IOException) {
            if (received) throw e
        }
        currentCoroutineContext().ensureActive()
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

    suspend fun recommendPlaylists(): List<Playlist> = withContext(Dispatchers.IO) {
        val feed = runCatching {
            val data = call("music.recommend.RecommendFeed", "get_recommend_feed", buildJsonObject {
                put("page", 1)
                put("s_num", 0)
                put("direction", 0)
                putJsonArray("v_cache") {}
            })
            fun JsonObject.rows(key: String) = this[key]?.arr().orEmpty().filterIsInstance<JsonObject>()
            data.rows("v_shelf").flatMap { it.rows("v_niche") }.flatMap { it.rows("v_card") }.mapNotNull { card ->
                if (card.num("type") != "500") return@mapNotNull null
                val id = card.num("id")?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                Playlist(Source.QQ, PLAYLIST_PREFIX + id, card.field("title") ?: return@mapNotNull null,
                    card.field("cover")?.replace("http://", "https://"), 0, null)
            }
        }.getOrDefault(emptyList())
        if (feed.isNotEmpty()) return@withContext feed.distinctBy { it.id }
        currentCoroutineContext().ensureActive()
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

    private fun postMusicu(payload: JsonObject, cookie: String? = prefs.getString(KEY_COOKIE, null)): JsonObject {
        val reqBuilder = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("User-Agent", UA)
            .post(payload.toString().toRequestBody(JSON))
        cookie?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Cookie", it) }
        http.newCall(reqBuilder.build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("QQ Music: " + UiText.RequestFailed() + " (" + res.code + ")")
            return json.parseToJsonElement(res.body.string()).jsonObject
        }
    }

    private fun JsonElement.toTrack(): Track? {
        val o = (this as? JsonObject)?.songRow() ?: return null
        val item = QqMedia.parse(o) ?: return null
        val mid = item.mid
        val title = o.field("title", "name", "songname") ?: return null
        if (o.obj("file") != null || item.file != mid) media[mid] = item
        val album = o.obj("album")
        val albumMid = album?.field("mid") ?: o.field("albummid")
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
            album = album?.field("name", "title") ?: o.field("albumname").orEmpty(),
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
