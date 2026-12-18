package app.qsmusic.core.data.kugou

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import android.content.Context
import android.util.Base64
import app.qsmusic.core.data.artist.withCatalog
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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import java.io.IOException
import java.net.Proxy
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class KugouProfile(val userId: String, val nickname: String, val avatarUrl: String?, val isVip: Boolean)

sealed interface KugouQrStatus {
    data object Waiting : KugouQrStatus
    data object Scanned : KugouQrStatus
    data object Expired : KugouQrStatus
    data class Success(val profile: KugouProfile) : KugouQrStatus
    data class Failed(val message: String) : KugouQrStatus
}

@Singleton
class KugouApi @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("kugou_auth", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.KugouApi) }
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private val mid: String = prefs.getString(KEY_MID, null) ?: md5(UUID.randomUUID().toString()).also {
        prefs.edit().putString(KEY_MID, it).apply()
    }
    private val dfid: String
        get() = prefs.getString(KEY_DFID, "-") ?: "-"

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<KugouProfile?> = _profile.asStateFlow()

    val isLoggedIn: Boolean get() = !prefs.getString(KEY_TOKEN, null).isNullOrBlank()

    private fun loadProfile(): KugouProfile? {
        val uid = prefs.getString(KEY_UID, null) ?: return null
        val name = prefs.getString(KEY_NAME, null) ?: return null
        return KugouProfile(uid, name, prefs.getString(KEY_AVATAR, null), prefs.getBoolean(KEY_VIP, false))
    }

    fun saveSession(userId: String, token: String, nickname: String, avatar: String?, isVip: Boolean = true) {
        prefs.edit()
            .putString(KEY_UID, userId)
            .putString(KEY_TOKEN, token)
            .putString(KEY_NAME, nickname)
            .putString(KEY_AVATAR, avatar)
            .putBoolean(KEY_VIP, isVip)
            .apply()
        _profile.value = KugouProfile(userId, nickname, avatar, isVip)
    }

    fun logout() {
        prefs.edit()
            .remove(KEY_UID).remove(KEY_TOKEN).remove(KEY_NAME).remove(KEY_AVATAR).remove(KEY_VIP)
            .apply()
        _profile.value = null
    }

    suspend fun createQrKey(): Pair<String, String> = withContext(Dispatchers.IO) {
        val params = mutableMapOf(
            "appid" to APPID,
            "clientver" to CLIENTVER,
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "mid" to mid,
            "uuid" to mid,
            "dfid" to dfid,
            "plat" to "4",
            "type" to "1",
            "qrcode_txt" to "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=$APPID&",
        )
        val url = signedUrl("https://login-user.kugou.com/v2/qrcode", params)
        val o = getJson(url).jsonObject
        val data = o["data"] as? JsonObject ?: throw IOException("KuGou: " + UiText.CouldnTLoadQrCode())
        val key = data.str("qrcode") ?: throw IOException("KuGou: " + UiText.CouldnTLoadQrCode())
        val qrUrl = "https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=$key"
        key to qrUrl
    }

    suspend fun checkQr(key: String): KugouQrStatus = withContext(Dispatchers.IO) {
        val params = mutableMapOf(
            "appid" to APPID,
            "clientver" to CLIENTVER,
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "mid" to mid,
            "uuid" to mid,
            "dfid" to dfid,
            "plat" to "4",
            "qrcode" to key,
        )
        val url = signedUrl("https://login-user.kugou.com/v2/get_userinfo_qrcode", params)
        val o = runCatching { getJson(url).jsonObject }.getOrElse { return@withContext KugouQrStatus.Failed(it.message ?: UiText.NetworkError()) }
        val data = o["data"] as? JsonObject ?: return@withContext KugouQrStatus.Waiting
        when (data["status"]?.jsonPrimitiveOrNull()?.intOrNull ?: 1) {
            0 -> KugouQrStatus.Expired
            1 -> KugouQrStatus.Waiting
            2 -> KugouQrStatus.Scanned
            4 -> {
                val uid = data.str("userid").orEmpty()
                val token = data.str("token").orEmpty()
                val nick = data.str("nickname") ?: UiText.KugouUser()
                val pic = data.str("pic")?.replace("{size}", "240")
                if (uid.isBlank() || token.isBlank()) return@withContext KugouQrStatus.Failed(UiText.MissingCredentials())
                saveSession(uid, token, nick, pic, true)
                KugouQrStatus.Success(KugouProfile(uid, nick, pic, true))
            }
            else -> KugouQrStatus.Waiting
        }
    }

    suspend fun searchSongs(query: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val primary = runCatching {
            val params = mutableMapOf(
                "appid" to APPID,
                "clientver" to CLIENTVER,
                "clienttime" to (System.currentTimeMillis() / 1000).toString(),
                "mid" to mid,
                "uuid" to mid,
                "dfid" to dfid,
                "keyword" to query,
                "page" to "1",
                "pagesize" to limit.toString(),
                "platform" to "AndroidFilter",
                "userid" to (prefs.getString(KEY_UID, "0") ?: "0"),
            )
            val o = getJson(signedUrl("https://complexsearch.kugou.com/v2/search/song", params)).jsonObject
            val lists = (o["data"] as? JsonObject)?.get("lists")?.arr().orEmpty()
            lists.mapNotNull { it.toComplexTrack() }
        }.getOrNull()
        if (!primary.isNullOrEmpty()) return@withContext primary

        val url = "https://mobilecdn.kugou.com/api/v3/search/song".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("keyword", query)
            .addQueryParameter("page", "1")
            .addQueryParameter("pagesize", limit.toString())
            .build().toString()
        val o = getJson(url).jsonObject
        val info = (o["data"] as? JsonObject)?.get("info")?.arr().orEmpty()
        info.mapNotNull { it.toMobileTrack() }
    }

    suspend fun songUrl(hash: String, quality: AudioQuality = AudioQuality.Lossless): String? = withContext(Dispatchers.IO) {
        val uid = prefs.getString(KEY_UID, "0") ?: "0"
        val token = prefs.getString(KEY_TOKEN, "") ?: ""
        val qParam = when (quality) {
            AudioQuality.HiRes -> "high"
            AudioQuality.Lossless -> "flac"
            AudioQuality.Exhigh -> "320"
            AudioQuality.Higher, AudioQuality.Standard -> "128"
        }
        if (token.isNotBlank()) {
            val trackerUrl = runCatching {
                val key = md5("${hash.lowercase()}57ae12eb6890223e355ccfcb74edf70d$APPID$mid$uid")
                val params = mutableMapOf(
                    "appid" to APPID,
                    "clientver" to CLIENTVER,
                    "clienttime" to (System.currentTimeMillis() / 1000).toString(),
                    "mid" to mid,
                    "uuid" to mid,
                    "dfid" to dfid,
                    "userid" to uid,
                    "token" to token,
                    "hash" to hash.lowercase(),
                    "key" to key,
                    "quality" to qParam,
                    "pid" to "2",
                    "behavior" to "play",
                    "vipType" to "6",
                    "version" to CLIENTVER,
                )
                val o = getJson(signedUrl("https://tracker.kugou.com/v5/url", params)).jsonObject
                o["url"]?.arr()?.firstOrNull()?.jsonPrimitiveOrNull()?.contentOrNull
                    ?: o.str("url")
            }.getOrNull()
            if (!trackerUrl.isNullOrBlank()) return@withContext trackerUrl
        }

        runCatching {
            val url = "https://m.kugou.com/app/i/getSongInfo.php".toHttpUrl().newBuilder()
                .addQueryParameter("cmd", "playInfo")
                .addQueryParameter("hash", hash)
                .build().toString()
            val o = getJson(url).jsonObject
            o.str("url")?.takeIf { it.isNotBlank() }
                ?: o.str("backup_url")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun recommendPlaylists(page: Int = 0): List<app.qsmusic.core.model.Playlist> = withContext(Dispatchers.IO) {
        runCatching {
            val o = getJson("https://m.kugou.com/plist/index&json=true" + if (page == 0) "" else "&page=${page + 1}").jsonObject
            val info = (o["plist"] as? JsonObject)?.get("list")?.let { it as? JsonObject }?.get("info")?.arr().orEmpty()
            info.mapNotNull { el ->
                val d = el as? JsonObject ?: return@mapNotNull null
                val sid = d["specialid"]?.jsonPrimitiveOrNull()?.contentOrNull ?: return@mapNotNull null
                val name = d.str("specialname") ?: return@mapNotNull null
                val cover = d.str("imgurl")?.replace("{size}", "400")?.https()
                val cnt = d["songcount"]?.jsonPrimitiveOrNull()?.intOrNull ?: 0
                app.qsmusic.core.model.Playlist(
                    source = Source.Kugou,
                    id = PLAYLIST_PREFIX + sid,
                    name = name,
                    coverUrl = cover,
                    trackCount = cnt,
                    creator = d.str("nickname"),
                )
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun cloudRequest(path: String, params: Map<String, String>, body: String? = null): JsonObject {
        val ts = (System.currentTimeMillis() / 1000).toString()
        val uid = prefs.getString(KEY_UID, null)?.takeIf { it.isNotBlank() }
        val tok = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }
        val defaults = buildMap {
            put("appid", APPID)
            put("clientver", CLIENTVER)
            put("mid", mid)
            put("dfid", dfid)
            put("clienttime", ts)
            put("uuid", "-")
            if (uid != null) put("userid", uid)
            if (tok != null) put("token", tok)
        }
        val args = defaults + params
        val req = Request.Builder()
            .url(signedUrl("https://gateway.kugou.com/$path", args, body.orEmpty()))
            .header("User-Agent", UA)
            .header("mid", mid)
            .header("dfid", dfid)
            .header("clienttime", ts)
            .header("kg-rc", "1")
            .header("kg-thash", "5d816a0")
            .header("kg-rec", "1")
            .header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
        if (body != null) {
            req.header("x-router", "cloudlist.service.kugou.com")
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        }
        http.newCall(req.build()).execute().use {
            if (!it.isSuccessful) throw IOException("KuGou: " + UiText.CouldnTLoadPlaylist() + " (${it.code})")
            val raw = it.body.string()
            val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: throw IOException("KuGou: " + UiText.InvalidResponse())
            val errCode = (root.str("error_code") ?: root.str("errcode"))?.toIntOrNull() ?: 0
            if (root.str("status") == "0" || errCode != 0) {
                val msg = root.str("errmsg") ?: root.str("error") ?: root.str("msg")
                throw IOException("KuGou: " + (msg?.takeIf { s -> s.isNotBlank() } ?: UiText.EmptyResponse()) + if (errCode != 0) " ($errCode)" else "")
            }
            return root["data"] as? JsonObject ?: root
        }
    }

    suspend fun userPlaylists() = withContext(Dispatchers.IO) {
        val uid = prefs.getString(KEY_UID, null) ?: error("KuGou: " + UiText.SignedOut())
        val token = prefs.getString(KEY_TOKEN, null) ?: error("KuGou: " + UiText.SignedOut())
        val lists = mutableListOf<app.qsmusic.core.model.Playlist>()
        for (page in 1..20) {
            val body = buildJsonObject {
                put("userid", uid); put("token", token); put("total_ver", 979)
                put("type", 2); put("page", page); put("pagesize", 30)
            }.toString()
            val data = cloudRequest("v7/get_all_list", mapOf("plat" to "1", "userid" to uid, "token" to token), body)
            val rows = (data["info"] ?: data["list"])?.arr().orEmpty()
            if (rows.isEmpty()) break
            for (row in rows.filterIsInstance<JsonObject>()) {
                val id = row.str("global_collection_id")?.takeIf { it.isNotBlank() } ?: continue
                val name = row.str("name") ?: row.str("listname") ?: continue
                lists.add(app.qsmusic.core.model.Playlist(Source.Kugou, "kg:cloud:$id", name,
                    (row.str("pic") ?: row.str("imgurl"))?.replace("{size}", "400")?.https(),
                    row.str("count")?.toIntOrNull() ?: 0, row.str("nickname"),
                    isLiked = name in setOf("我喜欢", "我喜欢的音乐", "我的收藏") || row.str("listid") == "1"))
            }
            if (rows.size < 30) break
        }
        lists.distinctBy { it.id }
    }

    private fun rankTracks(rankId: String): List<Track> {
        val out = ArrayList<Track>()
        for (page in 1..4) {
            val o = getJson("https://m.kugou.com/rank/info/?rankid=$rankId&page=$page&json=true").jsonObject
            val rows = (o["songs"] as? JsonObject)?.get("list")?.arr().orEmpty().filterIsInstance<JsonObject>()
            if (rows.isEmpty()) break
            for (d in rows) {
                val hash = d.str("hash")?.takeIf { it.isNotBlank() } ?: continue
                val raw = d.str("filename") ?: continue
                val parts = raw.split(" - ", limit = 2)
                val singer = if (parts.size == 2) parts[0].trim() else ""
                val title = d.str("songname")?.takeIf { it.isNotBlank() } ?: if (parts.size == 2) parts[1].trim() else raw.trim()
                val artists = singer.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }.map { Artist("", it) }
                val cover = (d.str("album_sizable_cover") ?: (d["trans_param"] as? JsonObject)?.str("union_cover"))
                    ?.replace("{size}", "400")?.https()
                val dur = (d["duration"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L) * 1000L
                out += Track(
                    Source.Kugou, hash, title, artists.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) }, "", cover, dur,
                ).withCatalog()
            }
        }
        if (out.isEmpty()) throw IOException("KuGou: " + UiText.NoSongs())
        return out.distinctBy { it.id }
    }

    /** KuGou new song releases (public mobile feed). */
    suspend fun newSongs(limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val o = getJson("https://m.kugou.com/?json=true").jsonObject
            val rows = o["data"]?.arr().orEmpty().filterIsInstance<JsonObject>()
            rows.take(limit).mapNotNull { d ->
                val hash = d.str("hash")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val raw = d.str("filename") ?: return@mapNotNull null
                val parts = raw.split(" - ", limit = 2)
                val singer = if (parts.size == 2) parts[0].trim() else ""
                val title = d.str("songname")?.takeIf { it.isNotBlank() } ?: if (parts.size == 2) parts[1].trim() else raw.trim()
                val artists = singer.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }.map { Artist("", it) }
                val cover = (d.str("album_sizable_cover") ?: (d["trans_param"] as? JsonObject)?.str("union_cover"))
                    ?.replace("{size}", "400")?.https()
                val dur = (d["duration"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L) * 1000L
                Track(
                    Source.Kugou, hash, title, artists.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) }, "", cover, dur,
                ).withCatalog()
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun cloudTracks(id: String): List<Track> {
        val songs = mutableListOf<Track>()
        for (page in 0 until 50) {
            val data = cloudRequest("pubsongs/v2/get_other_list_file_nofilt", mapOf(
                "global_collection_id" to id,
                "begin_idx" to (page * 100).toString(),
                "pagesize" to "100",
                "area_code" to "1",
                "plat" to "1",
                "type" to "1",
                "mode" to "1",
                "personal_switch" to "1",
                "extend_fields" to "abtags,hot_cmt,popularization",
            ))
            val rows = (data["songs"] ?: data["info"] ?: data["list"])?.arr()
                ?: if ((data.str("count")?.toIntOrNull() ?: 0) == 0) break else throw IOException("KuGou: " + UiText.InvalidResponse())
            if (rows.isEmpty()) break
            for (row in rows.filterIsInstance<JsonObject>()) {
                val hash = row.str("hash")?.takeIf { it.isNotBlank() } ?: continue
                val fullName = row.str("name") ?: row.str("filename").orEmpty()
                val title = row.str("songname")?.takeIf { it.isNotBlank() }
                    ?: if (" - " in fullName) fullName.substringAfter(" - ").trim() else fullName.trim()
                if (title.isBlank()) continue
                val singerList = row["singerinfo"]?.arr().orEmpty()
                    .filterIsInstance<JsonObject>()
                    .mapNotNull { s -> s.str("name")?.takeIf { it.isNotBlank() }?.let { Artist("", it) } }
                val fallbackSinger = row.str("singername")?.takeIf { it.isNotBlank() }
                    ?: if (" - " in fullName) fullName.substringBefore(" - ").trim() else ""
                val artists = singerList.ifEmpty {
                    fallbackSinger.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }.map { Artist("", it) }
                }.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) }
                val album = (row["albuminfo"] as? JsonObject)?.str("name")?.takeIf { it.isNotBlank() }
                    ?: row.str("album_name")?.takeIf { it.isNotBlank() }
                    ?: row.str("remark").orEmpty()
                val cover = (row.str("cover") ?: (row["trans_param"] as? JsonObject)?.str("union_cover"))
                    ?.replace("{size}", "400")?.https()
                val durationMs = row.str("timelen")?.toLongOrNull()?.takeIf { it > 0L }
                    ?: ((row.str("duration")?.toLongOrNull() ?: 0L) * 1000L)
                songs.add(Track(Source.Kugou, hash, title, artists, album, cover, durationMs).withCatalog())
            }
            if (rows.size < 100) break
        }
        return songs.distinctBy { it.id }
    }

    suspend fun playlistTracks(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val sid = playlistId.removePrefix(PLAYLIST_PREFIX)
        if (sid.startsWith("cloud:")) return@withContext cloudTracks(sid.removePrefix("cloud:"))
        if (sid.startsWith(RANK_PREFIX)) return@withContext rankTracks(sid.removePrefix(RANK_PREFIX))
        runCatching {
            val o = getJson("https://m.kugou.com/plist/list/$sid?json=true").jsonObject
            val info = (o["list"] as? JsonObject)?.get("list")?.let { it as? JsonObject }?.get("info")?.arr().orEmpty()
            info.mapNotNull { el ->
                val d = el as? JsonObject ?: return@mapNotNull null
                val hash = d.str("hash")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val raw = d.str("filename") ?: return@mapNotNull null
                val parts = raw.split(" - ", limit = 2)
                val singer = if (parts.size == 2) parts[0].trim() else ""
                val title = if (parts.size == 2) parts[1].trim() else raw.trim()
                val dur = (d["duration"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L) * 1000L
                val artists = singer.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }.map { Artist("", it) }
                Track(
                    source = Source.Kugou,
                    id = hash,
                    title = title,
                    artists = artists.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) },
                    album = d.str("remark").orEmpty(),
                    coverUrl = null,
                    durationMs = dur,
                ).withCatalog()
            }
        }.getOrDefault(emptyList())
    }

    suspend fun lyrics(hash: String, title: String, durationMs: Long): String? = withContext(Dispatchers.IO) {
        runCatching {
            val searchUrl = "https://krcs.kugou.com/search".toHttpUrl().newBuilder()
                .addQueryParameter("ver", "1")
                .addQueryParameter("man", "yes")
                .addQueryParameter("client", "mobi")
                .addQueryParameter("hash", hash)
                .addQueryParameter("keyword", title)
                .apply { if (durationMs > 0) addQueryParameter("duration", durationMs.toString()) }
                .build().toString()
            val sObj = getJson(searchUrl).jsonObject
            val cand = sObj["candidates"]?.arr()?.firstOrNull() as? JsonObject ?: return@runCatching null
            val id = cand.str("id") ?: return@runCatching null
            val accesskey = cand.str("accesskey") ?: return@runCatching null
            val dlUrl = "https://krcs.kugou.com/download".toHttpUrl().newBuilder()
                .addQueryParameter("ver", "1")
                .addQueryParameter("client", "android")
                .addQueryParameter("id", id)
                .addQueryParameter("accesskey", accesskey)
                .addQueryParameter("fmt", "lrc")
                .addQueryParameter("charset", "utf8")
                .build().toString()
            val dObj = getJson(dlUrl).jsonObject
            val content = dObj.str("content") ?: return@runCatching null
            String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun signedUrl(base: String, params: Map<String, String>, body: String = ""): String {
        val sorted = params.toSortedMap()
        val raw = sorted.entries.joinToString("") { "${it.key}=${it.value}" }
        val sig = md5("$AND_SALT$raw$body$AND_SALT")
        val builder = base.toHttpUrl().newBuilder()
        sorted.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        builder.addQueryParameter("signature", sig)
        return builder.build().toString()
    }

    private fun getJson(url: String): JsonElement {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("dfid", dfid)
            .header("mid", mid)
            .get()
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("KuGou: " + UiText.RequestFailed() + " (" + res.code + ")")
            return json.parseToJsonElement(res.body.string())
        }
    }

    private fun JsonElement.toComplexTrack(): Track? {
        val o = this as? JsonObject ?: return null
        val hash = o.str("SQFileHash")?.takeIf { it.isNotBlank() }
            ?: o.str("HQFileHash")?.takeIf { it.isNotBlank() }
            ?: o.str("FileHash")?.takeIf { it.isNotBlank() }
            ?: return null
        val title = o.str("SongName") ?: o.str("FileName") ?: return null
        val singer = o.str("SingerName").orEmpty()
        val album = o.str("AlbumName").orEmpty()
        val dur = (o["Duration"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L) * 1000L
        val cover = o.str("Image")?.replace("{size}", "400")?.https()
        val artists = singer.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }.map { Artist("", it) }
        return Track(
            source = Source.Kugou,
            id = hash,
            title = title,
            artists = artists.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) },
            album = album,
            coverUrl = cover,
            durationMs = dur,
        ).withCatalog()
    }

    private fun JsonElement.toMobileTrack(): Track? {
        val o = this as? JsonObject ?: return null
        val hash = o.str("sqhash")?.takeIf { it.isNotBlank() }
            ?: o.str("320hash")?.takeIf { it.isNotBlank() }
            ?: o.str("hash")?.takeIf { it.isNotBlank() }
            ?: return null
        val title = o.str("songname") ?: o.str("filename") ?: return null
        val singer = o.str("singername").orEmpty()
        val album = o.str("album_name").orEmpty()
        val dur = (o["duration"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L) * 1000L
        val artists = singer.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }.map { Artist("", it) }
        return Track(
            source = Source.Kugou,
            id = hash,
            title = title,
            artists = artists.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) },
            album = album,
            coverUrl = null,
            durationMs = dur,
        ).withCatalog()
    }

    private fun md5(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive
    private fun JsonElement.arr(): JsonArray? = this as? JsonArray
    private fun String.https(): String = if (startsWith("http://")) "https://" + removePrefix("http://") else this

    companion object {
        const val PLAYLIST_PREFIX = "kg:"
        const val RANK_PREFIX = "rank:"
        private const val APPID = "3116"
        private const val CLIENTVER = "11440"
        private const val AND_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"
        private const val UA = "Android12-1070-11440-130-0-NetMusic-wifi"

        private const val KEY_MID = "mid"
        private const val KEY_DFID = "dfid"
        private const val KEY_UID = "uid"
        private const val KEY_TOKEN = "token"
        private const val KEY_NAME = "name"
        private const val KEY_AVATAR = "avatar"
        private const val KEY_VIP = "vip"
    }
}
