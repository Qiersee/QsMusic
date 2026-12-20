package app.qsmusic.core.data.qishui

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import android.content.Context
import android.util.Base64
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class QishuiProfile(
    val uid: String,
    val nickname: String,
    val avatarUrl: String? = null,
)

data class QishuiQrSession(
    val token: String,
    val douyinScanUrl: String,
    val qishuiScanUrl: String,
    val deviceId: String,
    val installId: String,
    val cookies: Map<String, String>,
)

data class QishuiQrPollSpec(
    val token: String,
    val postUrl: String,
    val getUrl: String,
    val body: String,
    val cookies: Map<String, String>,
    val headers: Map<String, String>,
)

@Singleton
class QishuiApi @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("qishui_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.QishuiApi) }
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .build()

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<QishuiProfile?> = _profile.asStateFlow()

    private val _loggedIn = MutableStateFlow(!prefs.getString(KEY_COOKIE, null).isNullOrBlank())
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    private val lyricCache = LinkedHashMap<String, Pair<String?, String?>>(32, 0.75f, true)

    fun saveCookie(rawCookie: String) {
        val cleaned = rawCookie.trim()
        if (cleaned.isBlank()) return
        prefs.edit().putString(KEY_COOKIE, cleaned).apply()
        _loggedIn.value = true
    }

    suspend fun refreshProfile(): QishuiProfile? = withContext(Dispatchers.IO) {
        if (!hasCookie()) {
            _loggedIn.value = false
            _profile.value = null
            return@withContext null
        }
        runCatching {
            val res = upstream("/luna/pc/me", mapOf("aid" to "386088"))
            val user = res.obj("my_info")
                ?: res.obj("user")
                ?: res.obj("user_info")
                ?: res.obj("data")?.obj("my_info")
                ?: res.obj("data")?.obj("user_info")
                ?: res.obj("profile")
                ?: return@runCatching null
            val uid = user.str("id") ?: user.str("uid") ?: return@runCatching null
            val nick = user.str("nickname") ?: user.str("name") ?: "汽水用户"
            val avatar = extractUrl(user["url_avatar"] ?: user["avatar_url"] ?: user["medium_avatar_url"])
            QishuiProfile(uid, nick, avatar).also { p ->
                prefs.edit()
                    .putString(KEY_UID, p.uid)
                    .putString(KEY_NAME, p.nickname)
                    .putString(KEY_AVATAR, p.avatarUrl)
                    .apply()
                _profile.value = p
                _loggedIn.value = true
            }
        }.getOrNull() ?: _profile.value
    }

    fun logout() {
        prefs.edit().remove(KEY_COOKIE).remove(KEY_UID).remove(KEY_NAME).remove(KEY_AVATAR).apply()
        _profile.value = null
        _loggedIn.value = false
        synchronized(lyricCache) { lyricCache.clear() }
    }

    fun hasCookie(): Boolean = !prefs.getString(KEY_COOKIE, null).isNullOrBlank()

    suspend fun createQrSession(): QishuiQrSession = withContext(Dispatchers.IO) {
        val (deviceId, installId) = stableDeviceIds()
        val search = passportQuery(
            mapOf(
                "device_id" to deviceId,
                "install_id" to installId,
                "did" to deviceId,
                "iid" to installId,
                "next" to API_BASE,
                "need_logo" to "false",
                "need_short_url" to "false",
                "is_frontier" to "false",
            ),
        )
        val req = Request.Builder()
            .url("$API_BASE/passport/web/get_qrcode/?$search")
            .header("User-Agent", PASSPORT_UA)
            .header("Accept", "application/json, text/javascript")
            .build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: throw IOException("get_qrcode HTTP ${resp.code}")
            val data = root.obj("data") ?: root
            val token = data.str("token")?.takeIf { it.isNotBlank() }
                ?: throw IOException(root.str("message") ?: "get_qrcode failed (${resp.code})")
            val cookies = LinkedHashMap<String, String>()
            for (sc in resp.headers("Set-Cookie")) {
                val pair = sc.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq > 0) cookies[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
            }
            val passportUrl = data.str("qrcode_index_url")?.takeIf { it.isNotBlank() }
                ?: data.str("web_url")?.takeIf { it.isNotBlank() }
                ?: ""
            val urlToken = runCatching { passportUrl.toHttpUrl().queryParameter("token") }.getOrNull()
            val effectiveToken = urlToken?.takeIf { it.isNotBlank() } ?: token
            val qishuiUrl = "$SCAN_LOGIN_BASE?token=${urlEnc(effectiveToken)}&os=Windows&computer_name=QsMusic"
            QishuiQrSession(
                token = token,
                douyinScanUrl = passportUrl.ifBlank { qishuiUrl },
                qishuiScanUrl = qishuiUrl,
                deviceId = deviceId,
                installId = installId,
                cookies = cookies,
            )
        }
    }

    fun buildQrPollSpec(session: QishuiQrSession, verifyTicket: String? = null): QishuiQrPollSpec {
        val queryExtras = linkedMapOf(
            "device_id" to session.deviceId,
            "install_id" to session.installId,
            "did" to session.deviceId,
            "iid" to session.installId,
        )
        if (!verifyTicket.isNullOrBlank()) {
            queryExtras["verify_ticket"] = verifyTicket
        }
        val search = passportQuery(queryExtras)
        val extraParams = linkedMapOf(
            "need_logo" to "false",
            "need_short_url" to "false",
            "is_frontier" to "false",
            "token" to session.token,
            "is_new_login" to "1",
            "next" to API_BASE,
        )
        if (!verifyTicket.isNullOrBlank()) {
            extraParams["verify_ticket"] = verifyTicket
        }
        val body = extraParams.entries.joinToString("&") { (k, v) -> "$k=${urlEnc(v)}" }
        val getUrl = "$API_BASE/passport/web/check_qrconnect/?$search&$body"
        val headers = linkedMapOf(
            "Accept" to "application/json, text/javascript",
            "Content-Type" to "application/x-www-form-urlencoded",
            "x-tt-passport-csrf-token" to (session.cookies["passport_csrf_token"].orEmpty()),
        )
        return QishuiQrPollSpec(
            token = session.token,
            postUrl = "$API_BASE/passport/web/check_qrconnect/?$search",
            getUrl = getUrl,
            body = body,
            cookies = session.cookies,
            headers = headers,
        )
    }

    private fun stableDeviceIds(): Pair<String, String> {
        val did = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.length >= 15 }
            ?: randomDigits(16).also { prefs.edit().putString(KEY_DEVICE_ID, it).apply() }
        val iid = prefs.getString(KEY_INSTALL_ID, null)?.takeIf { it.length >= 14 }
            ?: randomDigits(15).also { prefs.edit().putString(KEY_INSTALL_ID, it).apply() }
        return did to iid
    }

    private fun passportQuery(extra: Map<String, String>): String {
        val now = System.currentTimeMillis()
        val params = linkedMapOf(
            "passport_jssdk_version" to "2.4.13",
            "passport_jssdk_type" to "normal",
            "is_from_ttaccountsdk" to "1",
            "aid" to "386088",
            "language" to "zh",
            "account_sdk_source" to "web",
            "account_sdk_source_info" to "",
            "p_js_v" to "2.4.13",
            "p_js_t" to "pro",
            "p_zt" to "3.3.5",
            "p_ver" to "1.0.29",
            "request_host" to "app://resources",
            "p_bd" to "1.0.0.41",
            "biz_trace_id" to (now + Random.nextInt(1000)).toString(),
            "is_new_login" to "1",
            "is_from_iesaccountsaas" to "1",
            "device_id" to now.toString(),
            "install_id" to (now + 1).toString(),
            "did" to now.toString(),
            "iid" to (now + 1).toString(),
            "device_platform" to "PC",
            "version_code" to "3.3.0",
        )
        params.putAll(extra)
        return params.entries.joinToString("&") { (k, v) -> "$k=${urlEnc(v)}" }
    }

    private fun randomDigits(length: Int): String = buildString(length) {
        append(Random.nextInt(1, 9))
        repeat(length - 1) { append(Random.nextInt(0, 10)) }
    }

    fun pickSessionCookieString(vararg rawCookieHeaders: String?): String? {
        val jar = parseCookies(*rawCookieHeaders)
        val filtered = LinkedHashMap<String, String>()
        for (name in WEB_SESSION_COOKIE_NAMES) {
            jar[name]?.let { filtered[name] = it }
        }
        if (filtered["sessionid"].isNullOrBlank() && !filtered["sessionid_ss"].isNullOrBlank()) {
            filtered["sessionid"] = filtered["sessionid_ss"]!!
        }
        if (filtered["sessionid"].isNullOrBlank()) return null
        return filtered.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    suspend fun followPassportRedirects(
        redirectUrl: String,
        vararg seedCookieHeaders: String?,
    ): String? = withContext(Dispatchers.IO) {
        val jar = parseCookies(*seedCookieHeaders)
        val noRedirectHttp = http.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        var current: okhttp3.HttpUrl? = runCatching {
            if (redirectUrl.startsWith("http", ignoreCase = true)) redirectUrl.toHttpUrl()
            else API_BASE.toHttpUrl().resolve(redirectUrl)
        }.getOrNull()
        var hops = 0
        while (current != null && hops < 8) {
            val cookieStr = jar.entries.joinToString("; ") { (k, v) -> "$k=$v" }
            val reqBuilder = Request.Builder()
                .url(current)
                .header("User-Agent", WEB_UA)
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
            if (cookieStr.isNotBlank()) reqBuilder.header("Cookie", cookieStr)
            val nextUrl: okhttp3.HttpUrl? = runCatching {
                noRedirectHttp.newCall(reqBuilder.build()).execute().use { resp ->
                    val newKeys = mutableListOf<String>()
                    for (sc in resp.headers("Set-Cookie")) {
                        val pair = sc.substringBefore(';').trim()
                        val eq = pair.indexOf('=')
                        if (eq > 0) {
                            val k = pair.substring(0, eq).trim()
                            val v = pair.substring(eq + 1).trim()
                            if (k.isNotEmpty() && v.isNotEmpty()) {
                                jar[k] = v
                                newKeys += k
                            }
                        }
                    }
                    app.qsmusic.core.data.log.AppLogger.i(
                        "QishuiQr",
                        "redirect hop=$hops host=${resp.request.url.host} code=${resp.code} setCookies=$newKeys hasLoc=${!resp.header("Location").isNullOrBlank()}",
                    )
                    val loc = resp.header("Location")
                    if (resp.code in 300..399 && !loc.isNullOrBlank()) {
                        resp.request.url.resolve(loc)
                    } else {
                        null
                    }
                }
            }.getOrNull()
            current = nextUrl
            hops++
        }
        val merged = jar.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        pickSessionCookieString(merged)
    }

    private fun parseCookies(vararg rawCookieHeaders: String?): LinkedHashMap<String, String> {
        val jar = LinkedHashMap<String, String>()
        for (raw in rawCookieHeaders) {
            if (raw.isNullOrBlank()) continue
            for (part in raw.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val k = part.substring(0, eq).trim()
                val v = part.substring(eq + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) jar[k] = v
            }
        }
        return jar
    }

    private fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    suspend fun userPlaylists(): List<Playlist> = withContext(Dispatchers.IO) {
        if (!hasCookie()) return@withContext emptyList()
        val out = ArrayList<Playlist>()
        var cursor = ""
        for (page in 0 until 8) {
            val params = buildMap {
                put("aid", "386088")
                put("count", "50")
                if (cursor.isNotBlank()) put("cursor", cursor)
            }
            val res = runCatching { upstream("/luna/pc/me/playlist", params) }.getOrNull() ?: break
            val list = res.arr("playlists")
                ?: res.obj("data")?.arr("playlists")
                ?: res.arr("items")
                ?: break
            if (list.isEmpty()) break
            for (el in list) {
                val o = el as? JsonObject ?: continue
                (o.obj("playlist") ?: o).toPlaylist()?.let(out::add)
            }
            val next = res.str("next_cursor") ?: res.obj("data")?.str("next_cursor")
            val hasMore = res.bool("has_more") ?: res.obj("data")?.bool("has_more") ?: !next.isNullOrBlank()
            if (!hasMore || next.isNullOrBlank() || next == cursor) break
            cursor = next
        }
        // Merge collected playlists from /luna/pc/me/collection/mixed
        runCatching {
            val mixed = upstream("/luna/pc/me/collection/mixed", mapOf("aid" to "386088"))
            val items = mixed.arr("mixed_collections") ?: mixed.obj("data")?.arr("mixed_collections").orEmpty()
            for (el in items) {
                val o = el as? JsonObject ?: continue
                o.obj("playlist")?.toPlaylist()?.let(out::add)
            }
        }
        val list = out.distinctBy { it.id }
        app.qsmusic.core.data.log.AppLogger.i("QishuiApi", "userPlaylists count=${list.size}")
        list
    }

    suspend fun recommendPlaylists(count: Int = 16): List<Playlist> = withContext(Dispatchers.IO) {
        val body = """{"count":${count.coerceIn(4, 30)}}"""
        val res = runCatching { postLuna("/luna/discover/mix", body, sendCookie = false) }
            .onFailure { app.qsmusic.core.data.log.AppLogger.w("QishuiApi", "recommendPlaylists failed: ${it.message}") }
            .getOrNull() ?: return@withContext emptyList()
        val out = ArrayList<Playlist>()
        val blocks = res.arr("inner_block") ?: res.obj("data")?.arr("inner_block").orEmpty()
        for (b in blocks) {
            val bo = b as? JsonObject ?: continue
            val resources = bo.arr("resources").orEmpty()
            for (r in resources) {
                val ro = r as? JsonObject ?: continue
                val pl = ro.obj("entity")?.obj("playlist") ?: ro.obj("playlist") ?: continue
                pl.toPlaylist()?.let(out::add)
            }
        }
        val list = out.distinctBy { it.id }
        app.qsmusic.core.data.log.AppLogger.i("QishuiApi", "recommendPlaylists count=${list.size}")
        list
    }

    suspend fun radioTracks(radioId: String = DEFAULT_RADIO_ID, count: Int = 16): List<Track> = withContext(Dispatchers.IO) {
        val body = """{"radio_id":"$radioId","count":${count.coerceIn(4, 30)},"cursor":""}"""
        val res = runCatching { postLuna("/luna/feed/radio/tracks", body, sendCookie = false) }
            .onFailure { app.qsmusic.core.data.log.AppLogger.w("QishuiApi", "radioTracks failed: ${it.message}") }
            .getOrNull() ?: return@withContext emptyList()
        val out = ArrayList<Track>()
        val items = res.arr("items") ?: res.obj("data")?.arr("items").orEmpty()
        for (el in items) {
            val o = el as? JsonObject ?: continue
            val trackObj = o.obj("entity")?.obj("track_wrapper")?.obj("track")
                ?: o.obj("entity")?.obj("track")
                ?: o.obj("track")
                ?: o
            trackObj.toTrack()?.let(out::add)
        }
        val list = out.distinctBy { it.id }
        app.qsmusic.core.data.log.AppLogger.i("QishuiApi", "radioTracks count=${list.size}")
        list
    }

    suspend fun playlistTracks(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        if (playlistId.startsWith(RADIO_PREFIX)) {
            val radioId = playlistId.removePrefix(RADIO_PREFIX).ifBlank { DEFAULT_RADIO_ID }
            return@withContext radioTracks(radioId, count = 20)
        }
        val rawId = playlistId.removePrefix(PLAYLIST_PREFIX)
        if (rawId.isBlank()) return@withContext emptyList()
        val out = ArrayList<Track>()
        if (hasCookie()) {
            var cursor = ""
            for (page in 0 until 10) {
                val params = buildMap {
                    put("playlist_id", rawId)
                    put("count", "50")
                    if (cursor.isNotBlank()) put("cursor", cursor)
                }
                val res = runCatching { upstream("/luna/pc/playlist/detail", params) }.getOrNull() ?: break
                val media = res.arr("media_resources")
                    ?: res.obj("data")?.arr("media_resources")
                    ?: res.arr("tracks")
                    ?: res.obj("data")?.arr("tracks")
                    ?: break
                if (media.isEmpty()) break
                for (el in media) {
                    val o = el as? JsonObject ?: continue
                    val trackObj = o.obj("entity")?.obj("track_wrapper")?.obj("track")
                        ?: o.obj("entity")?.obj("track")
                        ?: o.obj("track")
                        ?: o
                    trackObj.toTrack()?.let(out::add)
                }
                val next = res.str("next_cursor") ?: res.obj("data")?.str("next_cursor")
                val hasMore = res.bool("has_more") ?: res.obj("data")?.bool("has_more") ?: !next.isNullOrBlank()
                if (!hasMore || next.isNullOrBlank() || next == cursor) break
                cursor = next
            }
        }
        if (out.isEmpty()) {
            var cursor = ""
            for (page in 0 until 6) {
                val cursorPart = if (cursor.isNotBlank()) ""","cursor":"$cursor"""" else ""
                val body = """{"playlist_id":"$rawId","count":50$cursorPart}"""
                val res = runCatching { postLuna("/luna/playlist/detail", body) }.getOrNull() ?: break
                val media = res.arr("media_resources") ?: res.obj("data")?.arr("media_resources") ?: break
                if (media.isEmpty()) break
                for (el in media) {
                    val o = el as? JsonObject ?: continue
                    val trackObj = o.obj("entity")?.obj("track_wrapper")?.obj("track")
                        ?: o.obj("entity")?.obj("track")
                        ?: o.obj("track")
                        ?: o
                    trackObj.toTrack()?.let(out::add)
                }
                val next = res.str("next_cursor") ?: res.obj("data")?.str("next_cursor")
                if (next.isNullOrBlank() || next == cursor) break
                cursor = next
            }
        }
        out.distinctBy { it.id }
    }

    suspend fun searchSongs(query: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isBlank()) return@withContext emptyList()
        val params = mapOf(
            "q" to q,
            "search_method" to "input",
            "cursor" to "0",
            "count" to limit.toString(),
            "aid" to "386088",
        )
        val out = ArrayList<Track>()
        for (path in listOf("/luna/pc/search/track", "/luna/pc/search/block", "/luna/pc/search/mixed")) {
            val res = runCatching { upstream(path, params) }.getOrNull() ?: continue
            collectTracks(res, out)
            if (out.isNotEmpty()) break
        }
        out.distinctBy { it.id }.take(limit)
    }

    suspend fun songUrl(trackId: String, quality: AudioQuality = AudioQuality.Lossless): String? {
        val options = streams(trackId) ?: return null
        val key = when (quality) {
            AudioQuality.Standard -> AudioQuality.Standard
            AudioQuality.Higher, AudioQuality.Exhigh -> AudioQuality.Exhigh
            else -> AudioQuality.Lossless
        }
        return (options[key] ?: options[AudioQuality.Exhigh] ?: options.values.firstOrNull())?.second
    }

    internal suspend fun audioOptions(id: String) = streams(id).orEmpty().entries
        .distinctBy { it.value.second }
        .map { (quality, stream) -> app.qsmusic.core.data.player.AudioOption(quality, stream.first) }

    private suspend fun streams(trackId: String): Map<AudioQuality, Pair<Int, String>>? = withContext(Dispatchers.IO) {
        val res = fetchTrackV2(trackId) ?: return@withContext null
        cacheLyricsFromTrackV2(trackId, res)
        val track = res.obj("track_player")?.obj("track")
            ?: res.obj("data")?.obj("track_player")?.obj("track")
            ?: res.obj("track")
            ?: res.obj("data")?.obj("track")
        val candidates = ArrayList<Pair<Int, String>>()
        fun addCandidate(raw: String?, bitrate: Int) {
            if (raw.isNullOrBlank()) return
            var url = raw.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = runCatching { String(Base64.decode(url, Base64.DEFAULT), Charsets.UTF_8) }.getOrNull() ?: return
                if (!url.startsWith("http://") && !url.startsWith("https://")) return
            }
            candidates += bitrate to url
        }
        track?.obj("audio_info")?.arr("play_info_list").orEmpty().forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            addCandidate(o.str("main_play_url"), o.int("bitrate") ?: 0)
        }
        track?.arr("play_info_list").orEmpty().forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            addCandidate(o.str("main_play_url"), o.int("bitrate") ?: 0)
        }
        // Walk video_model (may be JSON string) for signed audio stream URLs
        var model: JsonElement? = res.obj("track_player")?.get("video_model")
            ?: res.obj("data")?.obj("track_player")?.get("video_model")
        var depth = 0
        while (model is JsonPrimitive && model.isString && depth < 3) {
            model = runCatching { json.parseToJsonElement(model.content) }.getOrNull()
            depth++
        }
        fun walk(el: JsonElement?) {
            when (el) {
                is JsonObject -> {
                    val u = el.str("main_url") ?: el.str("main_play_url")
                    if (!u.isNullOrBlank()) {
                        val br = el.obj("video_meta")?.int("bitrate") ?: el.int("bitrate") ?: 0
                        addCandidate(u, br)
                    }
                    el.values.forEach(::walk)
                }
                is JsonArray -> el.forEach(::walk)
                else -> Unit
            }
        }
        walk(model)
        if (candidates.isEmpty()) return@withContext null
        val sorted = candidates.distinctBy { it.second }.distinctBy { it.first }.sortedByDescending { it.first }
        mapOf(
            AudioQuality.Standard to sorted.last(),
            AudioQuality.Exhigh to sorted[sorted.size / 2],
            AudioQuality.Lossless to sorted.first(),
        )
    }

    suspend fun lyrics(trackId: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        synchronized(lyricCache) { lyricCache[trackId] }?.let { return@withContext it }
        val fromV2 = fetchTrackV2(trackId)?.let { cacheLyricsFromTrackV2(trackId, it) }
        if (fromV2?.first != null) return@withContext fromV2
        // Fallback: H5 SEO track endpoint (works without login)
        val seo = runCatching { getLuna("/luna/h5/seo_track", mapOf("track_id" to trackId)) }.getOrNull()
            ?: return@withContext (null to null)
        cacheLyricsFromTrackV2(trackId, seo)
    }

    private fun postLuna(path: String, jsonBody: String, sendCookie: Boolean = false): JsonObject {
        val cookie = if (sendCookie) prefs.getString(KEY_COOKIE, null).orEmpty() else ""
        val req = Request.Builder()
            .url("$LUNA_API_BASE$path")
            .post(jsonBody.toRequestBody(JSON_MEDIA))
            .header("User-Agent", LUNA_APP_UA)
            .header("Accept", "application/json")
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("Qishui Luna HTTP ${resp.code}")
            return json.parseToJsonElement(raw).jsonObject
        }
    }

    private fun getLuna(path: String, params: Map<String, String>): JsonObject {
        val cookie = prefs.getString(KEY_COOKIE, null).orEmpty()
        val url = "$LUNA_API_BASE$path".toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", WEB_UA)
            .header("Accept", "application/json")
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("Qishui Luna HTTP ${resp.code}")
            return json.parseToJsonElement(raw).jsonObject
        }
    }

    private fun JsonObject.toPlaylist(): Playlist? {
        val id = str("id") ?: str("playlist_id") ?: return null
        val title = str("title") ?: str("name") ?: return null
        val cover = extractUrl(this["url_cover"] ?: this["cover_url"] ?: this["cover"] ?: this["coverURL"])
        val count = int("count_tracks") ?: int("track_count") ?: int("song_count") ?: 0
        val owner = obj("owner")?.str("nickname") ?: str("creator")
        val isLiked = str("type") == "favorite" || title in setOf("我喜欢的音乐", "我喜欢的", "收藏的音乐")
        return Playlist(
            source = Source.Qishui,
            id = PLAYLIST_PREFIX + id,
            name = title,
            coverUrl = cover,
            trackCount = count,
            creator = owner,
            isLiked = isLiked,
        )
    }

    private fun cacheLyricsFromTrackV2(trackId: String, res: JsonObject): Pair<String?, String?> {
        val lyricObj = res.obj("lyric")
            ?: res.obj("data")?.obj("lyric")
            ?: res.obj("track_player")?.obj("lyric")
            ?: res.obj("data")?.obj("track_player")?.obj("lyric")
        val content = lyricObj?.str("content")?.takeIf { it.isNotBlank() }
        val trans = lyricObj?.obj("translations")?.str("cn")?.takeIf { it.isNotBlank() }
        val pair = content to trans
        if (content != null) {
            synchronized(lyricCache) {
                lyricCache[trackId] = pair
                if (lyricCache.size > 48) lyricCache.remove(lyricCache.keys.first())
            }
        }
        return pair
    }

    private fun fetchTrackV2(trackId: String): JsonObject? {
        val cookie = prefs.getString(KEY_COOKIE, null).orEmpty()
        val url = "$API_BASE/luna/pc/track_v2".toHttpUrl().newBuilder()
            .addQueryParameter("track_id", trackId)
            .addQueryParameter("media_type", "track")
            .addQueryParameter("aid", "386088")
            .addQueryParameter("device_platform", "web")
            .addQueryParameter("channel", "pc_web")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_UA)
            .header("Referer", "https://luna-web.douyin.com/")
            .header("Accept", "application/json, text/plain, */*")
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                json.parseToJsonElement(res.body.string()).jsonObject
            }
        }.getOrNull()
    }

    private fun upstream(path: String, extra: Map<String, String> = emptyMap()): JsonObject {
        val cookie = prefs.getString(KEY_COOKIE, null).orEmpty()
        val b = "$API_BASE$path".toHttpUrl().newBuilder()
            .addQueryParameter("aid", "386088")
            .addQueryParameter("iid", "27960026095955")
            .addQueryParameter("version_code", "30020100")
        extra.forEach { (k, v) -> b.setQueryParameter(k, v) }
        val req = Request.Builder()
            .url(b.build())
            .header("User-Agent", LUNA_PC_UA)
            .header("Accept", "application/json, text/plain, */*")
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .get()
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Qishui HTTP ${res.code}")
            return json.parseToJsonElement(res.body.string()).jsonObject
        }
    }

    private fun collectTracks(el: JsonElement, out: MutableList<Track>) {
        when (el) {
            is JsonObject -> {
                val trackObj = el.obj("track")
                if (trackObj != null && trackObj.str("id") != null && trackObj.str("name") != null) {
                    trackObj.toTrack()?.let(out::add)
                } else if (el.str("id") != null && el.str("name") != null && el["artists"] != null && el["duration"] != null) {
                    el.toTrack()?.let(out::add)
                }
                el.values.forEach { collectTracks(it, out) }
            }
            is JsonArray -> el.forEach { collectTracks(it, out) }
            else -> Unit
        }
    }

    private fun JsonObject.toTrack(): Track? {
        val id = str("id")?.takeIf { it.isNotBlank() } ?: return null
        val name = str("name")?.takeIf { it.isNotBlank() } ?: return null
        val artists = arr("artists").orEmpty().mapNotNull { el ->
            val a = el as? JsonObject ?: return@mapNotNull null
            val aname = a.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Artist(a.str("id")?.takeIf { it.isNotBlank() }?.let { "qs:$it" }.orEmpty(), aname)
        }.ifEmpty { listOf(Artist("", UiText.UnknownArtist())) }
        val albumObj = obj("album")
        val albumName = albumObj?.str("name").orEmpty()
        val cover = extractUrl(albumObj?.get("url_cover") ?: this["url_cover"] ?: albumObj?.get("cover"))
        val dur = long("duration") ?: 0L
        return Track(
            source = Source.Qishui,
            id = id,
            title = name,
            artists = artists,
            album = albumName,
            coverUrl = cover,
            durationMs = dur,
        )
    }

    private fun extractUrl(el: JsonElement?): String? {
        when (el) {
            is JsonPrimitive -> return el.contentOrNull?.takeIf { it.startsWith("http") }
            is JsonObject -> {
                val urls = el.arr("urls")
                val uri = el.str("uri")
                val template = el.str("template")
                val firstUrl = urls?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
                if (!firstUrl.isNullOrBlank() && !uri.isNullOrBlank()) {
                    val base = firstUrl.trimEnd('/')
                    val suffix = template?.replace("{template_prefix}", "")?.replace("{width}", "600")?.replace("{height}", "600")
                        ?: "~c5_600x600.jpeg"
                    return "$base/$uri$suffix"
                }
                return firstUrl ?: el.str("url")
            }
            else -> return null
        }
    }

    private fun loadProfile(): QishuiProfile? {
        val uid = prefs.getString(KEY_UID, null) ?: return null
        val name = prefs.getString(KEY_NAME, null) ?: return null
        return QishuiProfile(uid, name, prefs.getString(KEY_AVATAR, null))
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    companion object {
        private const val API_BASE = "https://api.qishui.com"
        private const val LUNA_API_BASE = "https://beta-luna.douyin.com"
        private const val SCAN_LOGIN_BASE = "https://bff-pc.qishui.com/light/invoke/scan_login"
        private const val LUNA_APP_UA = "Luna/19.1.0 Android"
        private const val LUNA_PC_UA = "LunaPC/3.0.0(290101097)"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        const val DEFAULT_RADIO_ID = "676100069"
        const val RADIO_PREFIX = "qs:radio:"
        const val PASSPORT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "SodaMusic/3.3.0 Chrome/136.0.7103.59 Electron/36.4.0 Safari/537.36"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_INSTALL_ID = "install_id"
        private val WEB_SESSION_COOKIE_NAMES = listOf(
            "sessionid", "sessionid_ss", "sid_guard", "sid_tt", "uid_tt", "uid_tt_ss",
            "ssid_ucp_v1", "sid_ucp_v1", "passport_csrf_token", "ttwid", "odin_tt", "n_mh",
            "passport_assist_user", "session_tlb_tag", "uid",
        )
        private const val MAC_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"
        private const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_UID = "uid"
        private const val KEY_NAME = "name"
        private const val KEY_AVATAR = "avatar"
        const val PLAYLIST_PREFIX = "qs:"
    }
}
