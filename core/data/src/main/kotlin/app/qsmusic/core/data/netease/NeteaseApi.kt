package app.qsmusic.core.data.netease

import app.qsmusic.core.data.player.mediaUrl
import app.qsmusic.core.data.player.streamStatus

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import app.qsmusic.core.model.Album
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.ArtistSongOrder
import app.qsmusic.core.model.TrackPage
import app.qsmusic.core.model.NeteaseProfile
import app.qsmusic.core.model.QrCheck
import app.qsmusic.core.model.QrStatus
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.net.Proxy
import java.net.URLEncoder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

class NeteaseException(val code: Int, message: String) : IOException(message)

data class NeteaseLyrics(val lrc: String?, val translation: String?, val yrc: String?)

/**
 * Minimal NetEase Cloud Music client. Uses the same encrypted endpoints as the official
 * web/desktop clients, with the user's own login cookie.
 */
@Singleton
class NeteaseApi @Inject constructor(private val cookieJar: PersistentCookieJar) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // 网易云必须直连：用户为 Spotify 开的代理会让请求从海外出口发出，触发风控或区域限制。
    private val client = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.NeteaseApi) }
        .cookieJar(cookieJar)
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    // eapi requests build their own Cookie header, but cookies the server sets (NMTID, MUSIC_U after
    // QR login) must still be saved.
    private val eapiClient = client.newBuilder().cookieJar(object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = cookieJar.saveFromResponse(url, cookies)
        override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
    }).build()

    val isLoggedIn: Boolean get() = cookieJar.valueOf("MUSIC_U") != null

    private val sessionLock = Mutex()

    /**
     * Guests need an anonymous token (MUSIC_A) or NetEase answers search and login calls with
     * risk-control errors such as 50000005. Done once; the token lives in the cookie jar.
     */
    private suspend fun ensureSession() {
        if (cookieJar.valueOf("MUSIC_U") != null || cookieJar.valueOf("MUSIC_A") != null) return
        sessionLock.withLock {
            if (cookieJar.valueOf("MUSIC_U") != null || cookieJar.valueOf("MUSIC_A") != null) return
            runCatching {
                rawWeapi(ANONYMOUS_PATH, buildJsonObject { put("username", NeteaseCrypto.anonymousUsername()) })
            }
        }
    }

    fun logout() = cookieJar.clear()

    // ---------------------------------------------------------------- transport

    private suspend fun weapi(path: String, body: JsonObject): JsonObject {
        if (path != ANONYMOUS_PATH) ensureSession()
        return rawWeapi(path, body)
    }

    private suspend fun rawWeapi(path: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val csrf = cookieJar.valueOf("__csrf").orEmpty()
        val payload = JsonObject(body + ("csrf_token" to JsonPrimitive(csrf)))
        val form = NeteaseCrypto.weapi(payload.toString())
        weapiRoute.call(client) { base ->
            Request.Builder()
                .url("$base/weapi/$path?csrf_token=$csrf")
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://music.163.com/")
                .header("Origin", "https://music.163.com")
                .post(FormBody.Builder().add("params", form.params).add("encSecKey", form.encSecKey).build())
                .build()
        }
    }

    /**
     * 仿照社区 NeteaseCloudMusicApi（api-enhanced）伪装成网易云 PC 客户端。
     * weapi 的扫码检查会被风控拒绝（8821），PC 客户端的 eapi 请求带全套设备 Cookie 则不会。
     */
    private val deviceId: String = randomHex(32).uppercase()
    private val ntesNuid: String = randomHex(32)
    private val wnmcid: String = buildString {
        repeat(6) { append("abcdefghijklmnopqrstuvwxyz"[(0..25).random()]) }
        append(".${System.currentTimeMillis()}.01.0")
    }

    private suspend fun eapi(apiPath: String, body: JsonObject): JsonObject {
        ensureSession()
        return rawEapi(apiPath, body)
    }

    private suspend fun rawEapi(apiPath: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val jar = cookieJar.loadForRequest("https://interface.music.163.com/".toHttpUrl()).associate { it.name to it.value }
        val header = buildMap {
            put("osver", "Microsoft-Windows-10-Professional-build-19045-64bit")
            put("deviceId", deviceId)
            put("os", "pc")
            put("appver", PC_APP_VERSION)
            put("versioncode", "140")
            put("mobilename", "")
            put("buildver", (System.currentTimeMillis() / 1000).toString())
            put("resolution", "1920x1080")
            put("__csrf", jar["__csrf"].orEmpty())
            put("channel", "netease")
            put("requestId", "${System.currentTimeMillis()}_${(0..999).random().toString().padStart(4, '0')}")
            jar["MUSIC_U"]?.let { put("MUSIC_U", it) }
            if (jar["MUSIC_U"] == null) jar["MUSIC_A"]?.let { put("MUSIC_A", it) }
            jar["NMTID"]?.let { put("NMTID", it) }
        }
        val payload = JsonObject(
            body + ("header" to JsonObject(header.mapValues { JsonPrimitive(it.value) })) + ("e_r" to JsonPrimitive(false)),
        )
        val params = NeteaseCrypto.eapi(apiPath, payload.toString())
        val cookies = header + mapOf(
            "__remember_me" to "true",
            "ntes_kaola_ad" to "1",
            "_ntes_nuid" to ntesNuid,
            "_ntes_nnid" to "$ntesNuid,${System.currentTimeMillis()}",
            "WNMCID" to wnmcid,
            "WEVNSM" to "1.0.0",
        )
        val cookieHeader = cookies.entries.joinToString("; ") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        eapiRoute.call(eapiClient) { base ->
            Request.Builder()
                .url("$base/eapi/${apiPath.removePrefix("/api/")}")
                .header("User-Agent", PC_CLIENT_UA)
                .header("Cookie", cookieHeader)
                .post(FormBody.Builder().add("params", params).build())
                .build()
        }
    }

    /**
     * 用户手机上 music.163.com 的 TLS 握手会被掐断（SSLHandshakeException: connection closed）。
     * 每类接口准备几条线路：HTTPS、备用域名、明文 HTTP（参数本身已加密）。连接层失败就换下一条，
     * 并记住最后成功的那条，下次直接从它开始。
     */
    private inner class Route(private val bases: List<String>) {
        @Volatile private var preferred = 0

        fun call(client: OkHttpClient, build: (base: String) -> Request): JsonObject {
            val failures = mutableListOf<String>()
            for (step in bases.indices) {
                val index = (preferred + step) % bases.size
                val base = bases[index]
                val response = try {
                    client.newCall(build(base)).execute()
                } catch (e: IOException) {
                    failures += "${base.substringAfter("://")}${if (base.startsWith("http:")) "(http)" else ""}：${e.javaClass.simpleName}"
                    continue
                }
                preferred = index
                return parse(response)
            }
            throw NeteaseException(-1, "NetEase: " + UiText.ConnectionFailed() + ": " + failures.joinToString("；"))
        }
    }

    private val weapiRoute = Route(listOf("https://music.163.com"))
    private val eapiRoute = Route(
        listOf(
            "https://interfacepc.music.163.com",
            "https://interface.music.163.com",
            "https://interface3.music.163.com",
        ),
    )

    private fun parse(response: okhttp3.Response): JsonObject = response.use {
        val text = response.body.string()
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw NeteaseException(response.code, "NetEase: " + UiText.InvalidResponse() + " (" + text.take(120) + ")") }
        val code = obj.int("code") ?: response.code
        if (code != 200 && code !in QR_CODES) {
            throw NeteaseException(code, obj.str("message") ?: obj.str("msg") ?: "NetEase: " + UiText.RequestFailed() + " (" + code + ")")
        }
        obj
    }

    // ---------------------------------------------------------------- login

    /** Returns the content to encode into the login QR code. */
    suspend fun createQrLogin(): Pair<String, String> {
        val res = eapi("/api/login/qrcode/unikey", buildJsonObject { put("type", 3) })
        val key = res.str("unikey") ?: throw NeteaseException(-1, UiText.MissingQrKey())
        return key to "https://music.163.com/login?codekey=$key"
    }

    suspend fun checkQrLogin(key: String): QrCheck {
        val res = eapi("/api/login/qrcode/client/login", buildJsonObject { put("key", key); put("type", 3) })
        val status = when (res.int("code")) {
            801 -> QrStatus.Waiting
            802 -> QrStatus.Scanned
            803 -> QrStatus.Confirmed
            800 -> QrStatus.Expired
            else -> QrStatus.Unknown
        }
        return QrCheck(status, res.str("message"))
    }

    suspend fun profile(): NeteaseProfile? {
        val res = weapi("w/nuser/account/get", JsonObject(emptyMap()))
        val profile = res.obj("profile") ?: return null
        val account = res.obj("account")
        return NeteaseProfile(
            userId = profile.long("userId") ?: return null,
            nickname = profile.str("nickname").orEmpty(),
            avatarUrl = profile.str("avatarUrl"),
            vipType = account?.int("vipType") ?: profile.int("vipType") ?: 0,
        )
    }

    // ---------------------------------------------------------------- content

    suspend fun searchSongs(keyword: String, limit: Int = 30, offset: Int = 0): List<Track> {
        // 网页端 cloudsearch/get/web 对未登录用户返回 50000005，改走桌面客户端的 eapi 接口。
        val res = eapi("/api/cloudsearch/pc", buildJsonObject {
            put("s", keyword); put("type", 1); put("limit", limit); put("offset", offset); put("total", true)
        })
        return res.obj("result")?.arr("songs")?.mapNotNull { it.toTrack() }.orEmpty()
    }

    suspend fun userPlaylists(userId: Long): List<Playlist> {
        val res = weapi("user/playlist", buildJsonObject {
            put("uid", userId); put("limit", 1000); put("offset", 0); put("includeVideo", true)
        })
        return res.arr("playlist")?.mapNotNull { el ->
            val p = el.jsonObject
            Playlist(
                source = Source.Netease,
                id = p.long("id")?.toString() ?: return@mapNotNull null,
                name = p.str("name").orEmpty(),
                coverUrl = p.str("coverImgUrl"),
                trackCount = p.int("trackCount") ?: 0,
                creator = p.obj("creator")?.str("nickname"),
                isLiked = p.int("specialType") == 5,
                creatorId = p.obj("creator")?.long("userId"),
                subscribed = p.bool("subscribed") ?: false,
                description = p.str("description")?.takeIf { it.isNotBlank() },
            )
        }.orEmpty()
    }

    suspend fun playlistTracks(playlistId: String): List<Track> {
        val detail = weapi("v6/playlist/detail", buildJsonObject {
            put("id", playlistId); put("n", 100000); put("s", 8)
        })
        val playlist = detail.obj("playlist") ?: return emptyList()
        val ids = playlist.arr("trackIds")?.mapNotNull { it.jsonObject.long("id") }.orEmpty()
        val inline = playlist.arr("tracks")?.mapNotNull { it.toTrack() }.orEmpty()
        if (ids.size <= inline.size) return inline
        // Large playlists only return the first tracks inline; fetch the rest by id.
        return ids.chunked(500).flatMap { songDetails(it) }
    }

    suspend fun songDetails(ids: List<Long>): List<Track> =
        detailRows(ids).arr("songs")?.mapNotNull { it.toTrack() }.orEmpty()

    private suspend fun detailRows(ids: List<Long>): JsonObject {
        val c = JsonArray(ids.map { JsonObject(mapOf("id" to JsonPrimitive(it))) })
        return weapi("v3/song/detail", buildJsonObject { put("c", c.toString()) })
    }

    internal suspend fun audioOptions(id: String): List<app.qsmusic.core.data.player.AudioOption> {
        val value = id.toLongOrNull() ?: return emptyList()
        val data = detailRows(listOf(value))
        val row = data.arr("songs")?.filterIsInstance<JsonObject>()?.firstOrNull { it.long("id") == value }
            ?: return emptyList()
        val limit = data.arr("privileges")?.filterIsInstance<JsonObject>()?.firstOrNull { it.long("id") == value }
        return app.qsmusic.core.data.player.neteaseOptions(row, limit)
    }

    internal suspend fun replacements(track: Track): List<Track> {
        val id = track.id.toLongOrNull() ?: return emptyList()
        val song = detailRows(listOf(id)).arr("songs")?.filterIsInstance<JsonObject>()
            ?.firstOrNull { it.long("id") == id } ?: return emptyList()
        val ids = replacementIds(id, song)
        if (ids.isEmpty()) return emptyList()
        val result = detailRows(ids)
        val unavailable = result.arr("privileges")?.filterIsInstance<JsonObject>()
            ?.filter { (it.int("st") ?: 0) < 0 }?.mapNotNull { it.long("id") }.orEmpty()
        return result.arr("songs")?.filterIsInstance<JsonObject>()?.filter {
            it.long("id") in ids && it.long("id") !in unavailable
        }?.mapNotNull { it.toTrack() }.orEmpty()
    }

    internal suspend fun recordingCandidates(query: String): List<Track> {
        val res = eapi("/api/cloudsearch/pc", buildJsonObject {
            put("s", query); put("type", 1); put("limit", 40); put("offset", 0); put("total", true)
        })
        return res.obj("result")?.arr("songs")?.filterIsInstance<JsonObject>()?.filter {
            (it.obj("privilege")?.int("st") ?: 0) >= 0 && it.obj("noCopyrightRcmd") == null
        }?.mapNotNull { it.toTrack() }.orEmpty()
    }

    /** Resolves a playable stream URL. Returns null when the song is unavailable to this account. */
    suspend fun songUrl(id: String, level: String = "lossless"): String? {
        if (id.toLongOrNull()?.let { it > 0 } != true) return null
        val res = weapi("song/enhance/player/url/v1", buildJsonObject {
            put("ids", "[$id]")
            put("level", level)
            put("encodeType", if (level == "lossless" || level == "hires") "flac" else "mp3")
        })
        return res.playableSongUrl(id)
    }

    suspend fun lyrics(id: String): NeteaseLyrics {
        val res = eapi("/api/song/lyric/v1", buildJsonObject {
            put("id", id); put("cp", false); put("tv", 0); put("lv", 0); put("rv", 0)
            put("kv", 0); put("yv", 0); put("ytv", 0); put("yrv", 0)
        })
        return NeteaseLyrics(
            lrc = res.obj("lrc")?.str("lyric")?.takeIf { it.isNotBlank() },
            translation = res.obj("tlyric")?.str("lyric")?.takeIf { it.isNotBlank() },
            yrc = res.obj("yrc")?.str("lyric")?.takeIf { it.isNotBlank() },
        )
    }

    // ---------------------------------------------------------------- home 

    /** Today's 30 recommended songs. Needs a login. */
    suspend fun dailySongs(): List<Track> {
        val res = weapi("v3/discovery/recommend/songs", JsonObject(emptyMap()))
        return res.obj("data")?.arr("dailySongs")?.mapNotNull { it.toTrack() }.orEmpty()
    }

    /** Songs this account played recently, newest first. Needs a login. */
    suspend fun recentSongs(limit: Int = 100): List<Track> {
        val res = weapi("play-record/song/list", buildJsonObject { put("limit", limit) })
        return res.obj("data")?.arr("list")?.mapNotNull { (it as? JsonObject)?.get("data")?.toTrack() }.orEmpty()
    }

    // ---------------------------------------------------------------- artists 

    suspend fun searchArtists(keyword: String, limit: Int = 3): List<ArtistProfile> {
        val res = eapi("/api/cloudsearch/pc", buildJsonObject {
            put("s", keyword); put("type", 100); put("limit", limit); put("offset", 0); put("total", true)
        })
        return res.obj("result")?.arr("artists")?.mapNotNull { el ->
            val a = el as? JsonObject ?: return@mapNotNull null
            ArtistProfile(
                source = Source.Netease,
                id = a.long("id")?.toString() ?: return@mapNotNull null,
                name = a.str("name").orEmpty(),
                avatarUrl = (a.str("img1v1Url") ?: a.str("picUrl"))?.https(),
                coverUrl = a.str("picUrl")?.https(),
                songCount = a.int("musicSize") ?: 0,
                albumCount = a.int("albumSize") ?: 0,
            )
        }.orEmpty()
    }

    /** 搜专辑（艺人 / 专辑页「切换源」用）。 */
    suspend fun searchAlbums(keyword: String, limit: Int = 5): List<Album> {
        val res = eapi("/api/cloudsearch/pc", buildJsonObject {
            put("s", keyword); put("type", 10); put("limit", limit); put("offset", 0); put("total", true)
        })
        return res.obj("result")?.arr("albums")?.mapNotNull { (it as? JsonObject)?.toAlbum() }.orEmpty()
    }

    suspend fun artistProfile(id: String): ArtistProfile {
        val res = eapi("/api/artist/head/info/get", buildJsonObject { put("id", id) })
        val a = res.obj("data")?.obj("artist") ?: throw NeteaseException(-1, UiText.ArtistNotFound())
        return ArtistProfile(
            source = Source.Netease,
            id = id,
            name = a.str("name").orEmpty(),
            avatarUrl = (a.str("avatar") ?: a.str("cover"))?.https(),
            coverUrl = (a.str("cover") ?: a.str("avatar"))?.https(),
            description = a.str("briefDesc")?.takeIf { it.isNotBlank() },
            songCount = a.int("musicSize") ?: 0,
            albumCount = a.int("albumSize") ?: 0,
        )
    }

    /** Every song of an artist, [limit] at a time, by popularity or newest first. */
    suspend fun artistSongs(id: String, order: ArtistSongOrder, offset: Int, limit: Int = 100): TrackPage {
        val res = eapi("/api/v1/artist/songs", buildJsonObject {
            put("id", id); put("private_cloud", "true"); put("work_type", 1)
            put("order", if (order == ArtistSongOrder.Time) "time" else "hot")
            put("offset", offset); put("limit", limit)
        })
        val tracks = res.arr("songs")?.mapNotNull { it.toTrack() }.orEmpty()
        return TrackPage(tracks, total = res.int("total") ?: tracks.size, hasMore = res.bool("more") ?: false)
    }

    // ---------------------------------------------------------------- library editing 

    /** Deletes a playlist the account created. */
    suspend fun deletePlaylist(id: String) {
        weapi("playlist/remove", buildJsonObject { put("ids", "[$id]") })
    }

    // 艺人页的星标（收藏艺人）和专辑页的「+」（收藏专辑）。写法照社区 api-enhanced 的
    // artist_sub / album_sub（weapi）和 *_detail_dynamic（eapi，返回当前是否已收藏）。
    suspend fun artistFollowed(id: String): Boolean =
        eapi("/api/artist/detail/dynamic", buildJsonObject { put("id", id) }).bool("followed") ?: false

    suspend fun setArtistFollowed(id: String, follow: Boolean) {
        weapi(if (follow) "artist/sub" else "artist/unsub", buildJsonObject { put("artistId", id); put("artistIds", "[$id]") })
    }

    suspend fun albumSubscribed(id: String): Boolean =
        eapi("/api/album/detail/dynamic", buildJsonObject { put("id", id) }).bool("isSub") ?: false

    suspend fun setAlbumSubscribed(id: String, subscribe: Boolean) {
        weapi(if (subscribe) "album/sub" else "album/unsub", buildJsonObject { put("id", id) })
    }

    suspend fun subscribedAlbums(limit: Int = 50): List<Album> = runCatching {
        eapi("/api/album/sublist", buildJsonObject { put("limit", limit); put("offset", 0) })
            .arr("data")
            ?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o.long("id")?.toString() ?: o.str("id") ?: return@mapNotNull null
                val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artists = o.arr("artists")?.mapNotNull { a ->
                    val ao = a as? JsonObject ?: return@mapNotNull null
                    val an = ao.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    Artist(id = ao.long("id")?.toString().orEmpty(), name = an)
                }.orEmpty()
                Album(
                    id = id,
                    name = name,
                    artists = artists,
                    coverUrl = o.str("picUrl"),
                    trackCount = o.int("size") ?: 0,
                    publishTime = o.long("subTime") ?: 0L,
                    source = Source.Netease,
                )
            }.orEmpty()
    }.getOrDefault(emptyList())

    /** 收藏别人的歌单。 */
    suspend fun subscribePlaylist(id: String) {
        eapi("/api/playlist/subscribe", buildJsonObject { put("id", id) })
    }

    /** Removes someone else's playlist from the library. */
    suspend fun unsubscribePlaylist(id: String) {
        eapi("/api/playlist/unsubscribe", buildJsonObject { put("id", id) })
    }

    suspend fun renamePlaylist(id: String, name: String) {
        eapi("/api/playlist/update/name", buildJsonObject { put("id", id); put("name", name) })
    }

    suspend fun createPlaylist(name: String, creator: String? = null, creatorId: Long? = null): Playlist {
        val res = eapi("/api/playlist/create", buildJsonObject {
            put("name", name); put("privacy", 0); put("type", "NORMAL")
        })
        val p = res.obj("playlist")
        val id = p?.long("id")?.toString() ?: res.long("id")?.toString()
            ?: throw IOException(UiText.CouldnTCreatePlaylist())
        return Playlist(
            source = Source.Netease,
            id = id,
            name = p?.str("name") ?: name,
            coverUrl = p?.str("coverImgUrl"),
            trackCount = 0,
            creator = creator,
            creatorId = creatorId,
        )
    }

    /** Saves the order of the account's own playlists (NetEase keeps it server side). */
    suspend fun reorderPlaylists(ids: List<String>) {
        weapi("playlist/order/update", buildJsonObject { put("ids", ids.joinToString(",", "[", "]")) })
    }

    // ---------------------------------------------------------------- 收藏歌曲、听歌上报、推荐歌单、歌单增删歌曲

    /** Ids of every song in the account's 我喜欢的音乐. */
    suspend fun likedSongIds(userId: Long): Set<String> =
        eapi("/api/song/like/get", buildJsonObject { put("uid", userId) }).arr("ids")
            ?.mapNotNull { (it as? JsonPrimitive)?.content }?.toSet().orEmpty()

    /**
     * 收藏/取消收藏到「我喜欢的音乐」。
     * 优先走 PC 端 eapi `/api/radio/like`（比 weapi 更不易风控）；若仍被风控或失败且已知喜欢歌单 ID，
     * 自动兜底直接操作「我喜欢的音乐」歌单（`/api/playlist/manipulate/tracks`）。
     */
    suspend fun likeSong(id: String, like: Boolean, likedPlaylistId: String? = null) {
        val primary = runCatching {
            eapi("/api/radio/like", buildJsonObject {
                put("alg", "itembased"); put("trackId", id); put("like", like); put("time", "3")
            })
        }
        if (primary.isSuccess) return
        if (!likedPlaylistId.isNullOrBlank()) {
            editPlaylistTracks(likedPlaylistId, add = like, ids = listOf(id))
            return
        }
        throw primary.exceptionOrNull()!!
    }

    /** Reports a play so it shows up in NetEase's 最近播放 and 听歌排行 (community api-enhanced scrobble). */
    suspend fun scrobble(id: String, sourceId: String?, seconds: Long) {
        val log = buildJsonObject {
            put("action", "play")
            put("json", buildJsonObject {
                put("download", 0); put("end", "playend"); put("id", id); put("sourceId", sourceId.orEmpty())
                put("time", seconds); put("type", "song"); put("wifi", 0); put("source", "list")
                put("mainsite", "1"); put("mainsiteWeb", "1")
            })
        }
        weapi("feedback/weblog", buildJsonObject { put("logs", JsonArray(listOf(log)).toString()) })
    }

    /** NetEase's own daily recommended playlists (首页「推荐歌单」). Needs a login. */
    suspend fun morePlaylists(page: Int): List<Playlist> {
        val result = weapi("playlist/list", buildJsonObject {
            put("cat", "全部"); put("order", "hot"); put("limit", 30); put("offset", (page - 1) * 30)
        })
        return result.arr("playlists").orEmpty().filterIsInstance<JsonObject>().mapNotNull { p ->
            Playlist(Source.Netease, p.long("id")?.toString() ?: return@mapNotNull null,
                p.str("name") ?: return@mapNotNull null, p.str("coverImgUrl")?.https(),
                p.int("trackCount") ?: 0, p.obj("creator")?.str("nickname"))
        }
    }

    suspend fun recommendPlaylists(): List<Playlist> {
        val res = weapi("v1/discovery/recommend/resource", JsonObject(emptyMap()))
        return res.arr("recommend")?.mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            Playlist(
                source = Source.Netease,
                id = p.long("id")?.toString() ?: return@mapNotNull null,
                name = p.str("name").orEmpty(),
                coverUrl = p.str("picUrl")?.https(),
                trackCount = p.int("trackcount") ?: p.int("trackCount") ?: 0,
                creator = p.obj("creator")?.str("nickname"),
                description = p.str("copywriter")?.takeIf { it.isNotBlank() },
            )
        }.orEmpty()
    }

    /** Adds songs to / removes songs from one of the account's playlists. */
    suspend fun editPlaylistTracks(playlistId: String, add: Boolean, ids: List<String>) {
        eapi("/api/playlist/manipulate/tracks", buildJsonObject {
            put("op", if (add) "add" else "del"); put("pid", playlistId)
            put("trackIds", ids.joinToString(",", "[", "]")); put("imme", "true")
        })
    }

    // ---------------------------------------------------------------- albums 

    suspend fun artistAlbums(artistId: String, limit: Int = 100): List<Album> {
        val res = weapi("artist/albums/$artistId", buildJsonObject { put("limit", limit); put("offset", 0); put("total", true) })
        return res.arr("hotAlbums")?.mapNotNull { (it as? JsonObject)?.toAlbum() }.orEmpty()
    }

    suspend fun album(id: String): Pair<Album, List<Track>> {
        val res = weapi("v1/album/$id", JsonObject(emptyMap()))
        val album = res.obj("album")?.toAlbum() ?: throw NeteaseException(-1, UiText.AlbumNotFound())
        val tracks = res.arr("songs")?.mapNotNull { it.toTrack() }.orEmpty()
            .map { if (it.coverUrl == null) it.copy(coverUrl = album.coverUrl) else it }
        return album to tracks
    }

    private fun JsonObject.toAlbum(): Album? = Album(
        source = Source.Netease,
        id = long("id")?.toString() ?: return null,
        name = str("name").orEmpty(),
        coverUrl = (str("picUrl") ?: str("blurPicUrl"))?.https(),
        artists = (arr("artists") ?: obj("artist")?.let { JsonArray(listOf(it)) })?.mapNotNull { el ->
            val a = el as? JsonObject ?: return@mapNotNull null
            Artist(a.long("id")?.toString().orEmpty(), a.str("name").orEmpty())
        }.orEmpty(),
        publishTime = long("publishTime") ?: 0L,
        trackCount = int("size") ?: 0,
        type = str("type"),
        description = str("description")?.takeIf { it.isNotBlank() },
        company = str("company")?.takeIf { it.isNotBlank() },
    )

    private fun String.https() = replace("http://", "https://")

    /** Personal FM / Roaming tracks. Needs a login. */
    suspend fun personalFm(): List<Track> {
        val res = weapi("v1/radio/get", JsonObject(emptyMap()))
        return res.arr("data").orEmpty().mapNotNull { it.toTrack() }
    }

    /** High-quality curated playlists (public). */
    suspend fun highQualityPlaylists(limit: Int = 16): List<Playlist> {
        val res = weapi(
            "playlist/highquality/list",
            buildJsonObject {
                put("cat", "全部")
                put("limit", limit)
                put("lasttime", 0)
                put("total", true)
            },
        )
        return res.arr("playlists").orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            Playlist(
                source = Source.Netease,
                id = o.long("id")?.toString() ?: return@mapNotNull null,
                name = o.str("name").orEmpty(),
                coverUrl = o.str("coverImgUrl")?.https(),
                trackCount = o.int("trackCount") ?: 0,
                creator = o.obj("creator")?.str("nickname"),
            )
        }
    }

    /** New song releases (public). */
    suspend fun newSongs(limit: Int = 15): List<Track> {
        val res = weapi("v1/discovery/new/songs", buildJsonObject { put("areaId", 0); put("total", true) })
        return res.arr("data").orEmpty().take(limit).mapNotNull { it.toTrack() }
    }

    /** New album releases (public). */
    suspend fun newAlbums(limit: Int = 16): List<Album> {
        val res = weapi(
            "album/new",
            buildJsonObject {
                put("area", "ALL")
                put("limit", limit)
                put("offset", 0)
                put("total", true)
            },
        )
        return res.arr("albums").orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.long("id")?.toString() ?: return@mapNotNull null
            val artists = o.arr("artists").orEmpty().mapNotNull { a ->
                val ao = a as? JsonObject ?: return@mapNotNull null
                Artist(ao.long("id")?.toString().orEmpty(), ao.str("name").orEmpty())
            }
            Album(
                source = Source.Netease,
                id = id,
                name = o.str("name").orEmpty(),
                coverUrl = o.str("picUrl")?.https(),
                artists = artists,
                publishTime = o.long("publishTime") ?: 0L,
                trackCount = o.int("size") ?: 0,
                type = o.str("type"),
                company = o.str("company"),
            )
        }
    }

    /** Top popular artists (public). */
    suspend fun topArtists(limit: Int = 16): List<ArtistProfile> {
        val res = weapi("artist/top", buildJsonObject { put("limit", limit); put("offset", 0); put("total", true) })
        return res.arr("artists").orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.long("id")?.toString() ?: return@mapNotNull null
            val img = (o.str("img1v1Url") ?: o.str("picUrl"))?.https()
            ArtistProfile(
                source = Source.Netease,
                id = id,
                name = o.str("name").orEmpty(),
                avatarUrl = img,
                coverUrl = o.str("picUrl")?.https() ?: img,
                songCount = o.int("musicSize") ?: 0,
            )
        }
    }

    /**
     * 听歌识曲（社区 api-enhanced 的 `audio_match`）。[fingerprint] 是 afp 生成的 3 秒指纹。
     * 返回匹配到的歌和它在原曲里的起点（毫秒）。
     */
    suspend fun audioMatch(fingerprint: String, durationSec: Int): List<Pair<Track, Long>> = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (scheme in listOf("https", "http")) {
            val url = "$scheme://interface.music.163.com/api/music/audio/match".toHttpUrl().newBuilder()
                .addQueryParameter("sessionId", randomHex(16))
                .addQueryParameter("algorithmCode", "shazam_v2")
                .addQueryParameter("duration", durationSec.toString())
                .addQueryParameter("rawdata", fingerprint)
                .addQueryParameter("times", "1")
                .addQueryParameter("decrypt", "1")
                .build()
            try {
                val text = client.newCall(Request.Builder().url(url).header("User-Agent", DESKTOP_UA).get().build())
                    .execute().use { it.body.string() }
                val data = json.parseToJsonElement(text).jsonObject.obj("data") ?: return@withContext emptyList()
                return@withContext data.arr("result").orEmpty().mapNotNull { r ->
                    val o = r as? JsonObject ?: return@mapNotNull null
                    val track = o["song"]?.toTrack() ?: return@mapNotNull null
                    track to (o.long("startTime") ?: 0L)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw IOException("NetEase: " + UiText.ConnectionFailed() + " (" + last?.javaClass?.simpleName + ")", last)
    }

    // ---------------------------------------------------------------- parsing helpers

    private fun JsonElement.toTrack(): Track? {
        val o = this as? JsonObject ?: return null
        val album = o.obj("al") ?: o.obj("album")
        val artists = (o.arr("ar") ?: o.arr("artists"))?.map {
            val a = it.jsonObject
            Artist(id = a.long("id")?.toString().orEmpty(), name = a.str("name").orEmpty())
        }.orEmpty()
        return Track(
            source = Source.Netease,
            id = o.long("id")?.toString() ?: return null,
            title = o.str("name").orEmpty(),
            artists = artists,
            album = album?.str("name").orEmpty(),
            coverUrl = album?.str("picUrl")?.replace("http://", "https://"),
            durationMs = o.long("dt") ?: o.long("duration") ?: 0L,
            albumId = album?.long("id")?.takeIf { it > 0 }?.toString(),
        )
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.obj(key: String) = this[key] as? JsonObject
    private fun JsonObject.arr(key: String) = (this[key] as? JsonArray)?.jsonArray

    private companion object {
        val QR_CODES = setOf(800, 801, 802, 803)
        const val ANONYMOUS_PATH = "register/anonimous"
        const val PC_APP_VERSION = "3.1.17.204416"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val PC_CLIENT_UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.164 NeteaseMusicDesktop/3.1.17.204416 Safari/537.36"
    }
}

private fun randomHex(length: Int): String =
    buildString(length) { repeat(length) { append("0123456789abcdef"[(0..15).random()]) } }

internal fun JsonObject.playableSongUrl(id: String): String? {
    val rows = this["data"] as? JsonArray ?: return null
    val row = rows.asSequence().filterIsInstance<JsonObject>().firstOrNull {
        (it["id"] as? JsonPrimitive)?.contentOrNull == id
    } ?: (rows.singleOrNull() as? JsonObject)?.takeIf { "id" !in it } ?: return null

    val code = (row["code"] as? JsonPrimitive)?.intOrNull
    val failure = row.streamStatus() ?: code?.takeIf { it == 301 || it == 50000005 }
    if (failure != null) throw NeteaseException(failure, "NetEase: " + UiText.RequestFailed() + " ($failure)")
    if ("code" in row && code != 200) return null

    // A preview may have a valid URL but must never enter the full-track cache.
    val trial = row["freeTrialInfo"]
    if (trial != null && (trial !is JsonPrimitive || (trial.content != "null" && trial.content != "false"))) return null
    return row.mediaUrl()
}

internal fun replacementIds(id: Long, song: JsonObject): List<Long> {
    val hint = song["noCopyrightRcmd"] as? JsonObject ?: return emptyList()
    val suggested = (hint["songId"] as? JsonPrimitive)?.longOrNull
    return listOfNotNull(suggested?.takeIf { it > 0 && it != id })
}
