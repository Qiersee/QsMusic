package app.qsmusic.core.data.kugou

import app.qsmusic.core.data.player.KugouFiles
import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.player.StreamStatus
import app.qsmusic.core.data.player.streamStatus
import app.qsmusic.core.data.log.PlaybackTrace
import app.qsmusic.core.data.log.Step
import app.qsmusic.core.data.log.failureKind
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import android.content.Context
import android.util.Base64
import app.qsmusic.core.data.artist.withCatalog
import app.qsmusic.core.model.Artist
import app.qsmusic.core.data.player.AudioVariant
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

internal fun favoriteFileIds(id: String, files: KugouFiles?): Set<String> =
    listOfNotNull(id, files?.base, files?.high, files?.lossless, files?.hires)
        .filter { it.isNotBlank() && it != "0" }.mapTo(linkedSetOf()) { it.lowercase() }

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
        return KugouProfile(uid, name, prefs.getString(KEY_AVATAR, null), false)
    }

    @Synchronized fun saveSession(userId: String, token: String, nickname: String, avatar: String?, isVip: Boolean = false) {
        membership = null
        prefs.edit()
            .putString(KEY_UID, userId)
            .putString(KEY_TOKEN, token)
            .putString(KEY_NAME, nickname)
            .putString(KEY_AVATAR, avatar)
            .remove(KEY_VIP)
            .apply()
        prefs.edit().remove("loginNeeded.$userId").apply()
        _rewards.value = storedRewards(userId)
        _profile.value = KugouProfile(userId, nickname, avatar, isVip)
    }

    @Synchronized fun logout() {
        membership = null
        prefs.edit()
            .remove(KEY_UID).remove(KEY_TOKEN).remove(KEY_NAME).remove(KEY_AVATAR).remove(KEY_VIP)
            .apply()
        _profile.value = null
        _rewards.value = KugouRewards()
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
                saveSession(uid, token, nick, pic, false)
                KugouQrStatus.Success(KugouProfile(uid, nick, pic, false))
            }
            else -> KugouQrStatus.Waiting
        }
    }

    suspend fun searchSongs(query: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val trace = PlaybackTrace(Engine.KugouApi)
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
        }.onFailure { trace.mark(Step.LOOKUP, failureKind(it)) }.getOrNull()
        if (!primary.isNullOrEmpty()) return@withContext primary

        val url = "https://mobilecdn.kugou.com/api/v3/search/song".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("keyword", query)
            .addQueryParameter("page", "1")
            .addQueryParameter("pagesize", limit.toString())
            .build().toString()
        ensureActive()
        val o = try {
            getJson(url).jsonObject
        } catch (e: IOException) {
            trace.mark(Step.LOOKUP, failureKind(e))
            throw e
        }
        val info = (o["data"] as? JsonObject)?.get("info")?.arr().orEmpty()
        info.mapNotNull { it.toMobileTrack() }
    }

    // Track.id stays stable for favourites, queues and existing cache keys.
    private val variants = object : LinkedHashMap<String, KugouFiles>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, KugouFiles>) = size > 4096
    }

    private fun catalogHash(row: JsonObject, preferBase: Boolean = true): String? {
        val files = KugouFiles.parse(row)
        val id = (if (preferBase) files.base else null) ?: files.lossless ?: files.high ?: files.base ?: return null
        synchronized(variants) {
            listOfNotNull(files.base, files.high, files.lossless, files.hires).forEach {
                val key = it.lowercase()
                if (files.high != null || files.lossless != null || variants[key] == null) variants[key] = files
            }
        }
        return id
    }

    private fun storedRewards(uid: String): KugouRewards {
        val today = rewardDay(System.currentTimeMillis())
        val status = when {
            prefs.getString("received.$uid", null) == today -> RewardStatus.Received
            prefs.getString("blocked.$uid", null) == today -> RewardStatus.OfficialApp
            prefs.getBoolean("loginNeeded.$uid", false) -> RewardStatus.Login
            else -> RewardStatus.Ready
        }
        return KugouRewards(prefs.getBoolean("auto.$uid", false), status)
    }

    private val _rewards = MutableStateFlow(profile.value?.let { storedRewards(it.userId) } ?: KugouRewards())
    val rewards = _rewards.asStateFlow()
    private val rewardLock = Mutex()

    @Synchronized fun setAutomatic(uid: String, enabled: Boolean) {
        if (profile.value?.userId != uid) return
        prefs.edit().putBoolean("auto.$uid", enabled).apply()
        _rewards.update { it.copy(automatic = enabled) }
    }

    private fun currentSession(uid: String, token: String) = prefs.getString(KEY_UID, null) == uid &&
        prefs.getString(KEY_TOKEN, null) == token && token.isNotBlank()

    suspend fun refreshRewards(uid: String) = withContext(Dispatchers.IO) {
        rewardLock.withLock {
            val token = prefs.getString(KEY_TOKEN, null) ?: return@withLock
            synchronized(this@KugouApi) {
                if (!currentSession(uid, token)) return@withLock
                _rewards.update { it.copy(status = storedRewards(uid).status) }
            }
            try { conceptMembership(uid, token) } catch (_: IOException) { }
        }
        Unit
    }

    suspend fun claimReward(uid: String, automatic: Boolean) = withContext(Dispatchers.IO) {
        rewardLock.withLock {
            val token = prefs.getString(KEY_TOKEN, null) ?: return@withLock
            val now = System.currentTimeMillis()
            val today = rewardDay(now)
            synchronized(this@KugouApi) {
                if (!currentSession(uid, token) || prefs.getBoolean("loginNeeded.$uid", false)) return@withLock
                if (!shouldClaim(automatic, prefs.getBoolean("auto.$uid", false), today,
                    prefs.getString("received.$uid", null), prefs.getString("blocked.$uid", null),
                    prefs.getLong("retry.$uid", 0), now)) return@withLock
                _rewards.update { it.copy(status = RewardStatus.Pending) }
            }
            val outcome = try {
                receiveDay(uid, token, today)
            } catch (e: IOException) {
                if ((e as? StreamStatus)?.status == 401) RewardStatus.Login else RewardStatus.Failed
            } catch (_: IllegalArgumentException) {
                RewardStatus.Failed
            }
            synchronized(this@KugouApi) {
                if (!currentSession(uid, token)) return@withLock
                val edit = prefs.edit()
                when (outcome) {
                    RewardStatus.Received -> edit.putString("received.$uid", today).remove("retry.$uid")
                    RewardStatus.OfficialApp -> edit.putString("blocked.$uid", today)
                    RewardStatus.Login -> edit.putBoolean("loginNeeded.$uid", true)
                    else -> edit.putLong("retry.$uid", now + 900_000L)
                }
                edit.apply()
                _rewards.update { it.copy(status = outcome) }
            }
            if (outcome == RewardStatus.Received) {
                synchronized(membershipLock) {
                    membership = null
                    if (currentSession(uid, token)) {
                        try { conceptMembership(uid, token) } catch (_: IOException) { }
                    }
                }
            }
        }
        Unit
    }

    private fun receiveDay(uid: String, token: String, day: String): RewardStatus {
        val time = (System.currentTimeMillis() / 1000).toString()
        val params = mapOf(
            "userid" to uid, "token" to token, "mid" to mid, "dfid" to dfid, "uuid" to "-",
            "clienttime" to time, "clientver" to CLIENTVER, "appid" to APPID,
            "receive_day" to day, "source_id" to "90139",
        )
        val endpoint = "https://gateway.kugou.com/youth/v1/recharge/receive_vip_listen_song"
        val request = Request.Builder().url(signedUrl(endpoint, params))
            .header("User-Agent", UA).header("mid", mid).header("dfid", dfid).header("clienttime", time)
            .post(okhttp3.FormBody.Builder().build()).build()
        rewardHttp.newCall(request).execute().use {
            if (!it.isSuccessful) throw kugouFailure(it.code)
            return rewardResult(json.parseToJsonElement(it.body.string()).jsonObject)
        }
    }

    private val rewardHttp by lazy { conceptHttp.newBuilder().retryOnConnectionFailure(false).build() }

    private class MembershipCache(val uid: String, val token: String, val until: Long, val value: ConceptMembership?)
    @Volatile private var membership: MembershipCache? = null
    private val membershipLock = Any()

    private fun conceptMembership(uid: String, token: String): ConceptMembership? = synchronized(membershipLock) {
        val now = android.os.SystemClock.elapsedRealtime()
        membership?.takeIf { it.uid == uid && it.token == token && now < it.until }?.let { return it.value }
        val trace = PlaybackTrace(Engine.KugouApi)
        val value = try {
            val response = conceptRequest(uid, token, null, null, null, null)
            ConceptMembership.from(response).also {
                trace.mark(Step.KG_CONCEPT, if (it == null) ResultCode.UNAVAILABLE else ResultCode.OK,
                    response.streamStatus() ?: 0)
            }
        } catch (e: IOException) {
            trace.mark(Step.KG_CONCEPT, failureKind(e), (e as? StreamStatus)?.status ?: 0)
            if (e is StreamStatus && e.status == 429) throw e
            null
        } catch (_: IllegalArgumentException) {
            trace.mark(Step.KG_CONCEPT, ResultCode.ERROR)
            null
        }
        synchronized(this) {
            if (currentSession(uid, token)) {
                val wall = System.currentTimeMillis()
                val ttl = listOfNotNull(value?.concept, value?.listening).filter { it.active }
                    .mapNotNull { it.expiresAt }.minOrNull()?.minus(wall) ?: Long.MAX_VALUE
                membership = MembershipCache(uid, token, now + minOf(ttl, if (value == null) 30_000L else 300_000L), value)
                _profile.value = _profile.value?.copy(isVip = value?.active == true)
                _rewards.update { it.copy(concept = value?.concept, listening = value?.listening) }
            }
        }
        value
    }

    private fun conceptKey(hash: String, uid: String) =
        md5(hash + "185672dd44712f60bb1736df5a377e82" + APPID + mid + uid)

    private fun conceptRequest(
        uid: String, token: String, hash: String?, tier: String?, files: KugouFiles?, vip: ConceptMembership?,
        privilegeBody: String? = null,
    ): JsonObject {
        val time = (System.currentTimeMillis() / 1000).toString()
        val params = mutableMapOf(
            "appid" to APPID, "clientver" to CLIENTVER, "clienttime" to time, "uuid" to "-",
            "mid" to mid, "dfid" to dfid, "userid" to uid, "token" to token,
        )
        val endpoint = if (privilegeBody != null) {
            "https://tracker.kugou.com/v6/priv_url"
        } else if (hash == null) {
            params["busi_type"] = "concept"
            "https://kugouvip.kugou.com/v1/get_union_vip"
        } else {
            params.putAll(mapOf(
                "hash" to hash, "quality" to requireNotNull(tier), "behavior" to "play",
                "album_audio_id" to (files?.albumAudio ?: "0"), "album_id" to (files?.album ?: "0"),
                "pid" to "411", "cmd" to "26", "pidversion" to "3001", "version" to CLIENTVER,
                "cdnBackup" to "1", "key" to conceptKey(hash, uid),
            ))
            "https://gateway.kugou.com/v5/url"
        }
        val request = Request.Builder().url(signedUrl(endpoint, params, privilegeBody.orEmpty()))
            .header("User-Agent", UA).header("mid", mid).header("dfid", dfid).header("clienttime", time)
        if (hash != null) {
            if (privilegeBody == null) request.header("x-router", "trackercdn.kugou.com")
            else request.post(privilegeBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            vip?.ticket?.let { request.header("Cookie", "vip_type=" + vip.type + "; vip_token=" + it) }
        }
        conceptHttp.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw kugouFailure(response.code)
            return json.parseToJsonElement(response.body.string()).jsonObject
        }
    }

    private val conceptHttp by lazy { http.newBuilder().followRedirects(false).build() }

    internal suspend fun audioOptions(id: String): List<app.qsmusic.core.data.player.AudioOption> {
        val files = synchronized(variants) { variants[id.lowercase()] }
        val signedIn = !prefs.getString(KEY_TOKEN, "").isNullOrBlank()
        // A queue restored after restart may no longer have its catalog row.
        // In that case only expose tiers the account endpoint actually confirms.
        val candidates = AudioQuality.entries.filter { tier ->
            when (tier) {
                AudioQuality.Standard -> true
                AudioQuality.Higher -> signedIn
                else -> signedIn && (files == null || files.hasTier(tier))
            }
        }
        val options = mutableListOf<app.qsmusic.core.data.player.AudioOption>()
        val seen = mutableSetOf<String>()
        for (q in candidates) {
            val stream = try { songVariant(id, q, playback = true) }
                catch (e: IOException) { break } ?: continue
            val actual = stream.encoding.tier
            if (actual != null && actual != q) continue
            if (actual == null && (q == AudioQuality.Higher || files == null && q != AudioQuality.Standard)) continue
            if (seen.add(stream.url)) {
                options += app.qsmusic.core.data.player.AudioOption(q, stream.encoding.bitrate)
            }
        }
        return options
    }

    suspend fun songUrl(id: String, quality: AudioQuality = AudioQuality.Lossless, playback: Boolean = false): String? =
        songVariant(id, quality, playback)?.url

    internal suspend fun songVariant(id: String, quality: AudioQuality, playback: Boolean): AudioVariant? = withContext(Dispatchers.IO) {
        val files = synchronized(variants) { variants[id.lowercase()] }
        val hash = files?.fileFor(quality) ?: id
        val uid = prefs.getString(KEY_UID, "0") ?: "0"
        val token = prefs.getString(KEY_TOKEN, "") ?: ""
        if (token.isNotBlank()) {
            if (playback && files != null && !files.hasTier(quality) &&
                (files.high != null || files.lossless != null)) return@withContext null
            val trackerUrl = try {
                val vip = conceptMembership(uid, token)
                ensureActive()
                val tier = quality.conceptTier()
                val o = conceptRequest(uid, token, hash.lowercase(), tier, files, vip)
                o.playableUrl(Step.KG_PLAY, tier) ?: run {
                    ensureActive()
                    val file = hash.lowercase()
                    val body = vip?.privilegeBody(uid, token, file, files?.albumAudio, tier, conceptKey(file, uid))
                    if (body == null) null else
                        conceptRequest(uid, token, file, tier, files, vip, body).playableUrl(Step.KG_PRIV, tier)
                }
            } catch (e: IOException) {
                if (e is StreamStatus || playback) throw e
                null
            } catch (e: IllegalArgumentException) {
                if (playback) throw IOException("KuGou: " + UiText.InvalidResponse(), e)
                null
            }
            if (trackerUrl != null) return@withContext trackerUrl
            if (playback && quality != AudioQuality.Standard && quality != AudioQuality.Higher) return@withContext null
        } else if (playback && quality != AudioQuality.Standard && quality != AudioQuality.Higher) {
            return@withContext null
        }
        ensureActive()
        val mobileHash = files?.base ?: hash
        try {
            val url = "https://m.kugou.com/app/i/getSongInfo.php".toHttpUrl().newBuilder()
                .addQueryParameter("cmd", "playInfo")
                .addQueryParameter("hash", mobileHash)
                .build().toString()
            val o = getJson(url).jsonObject
            o.playableUrl(Step.KG_MOBILE, "128")
        } catch (e: IllegalArgumentException) {
            throw IOException("KuGou: " + UiText.InvalidResponse(), e)
        }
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
            if (!path.startsWith("cloudlist.service/")) req.header("x-router", "cloudlist.service.kugou.com")
            req.post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        }
        http.newCall(req.build()).execute().use {
            if (!it.isSuccessful) throw IOException("KuGou: " + UiText.CouldnTLoadPlaylist() + " (${it.code})")
            val raw = it.body.string()
            val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: throw IOException("KuGou: " + UiText.InvalidResponse())
            val errCode = (root.str("error_code") ?: root.str("errcode"))?.toIntOrNull() ?: 0
            if (root.str("status") == "0" || errCode != 0 ||
                (path in setOf("cloudlist.service/v6/add_song", "v4/delete_songs") && root.str("status") != "1")) {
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
        val owned = mutableMapOf<String, Long>()
        for (page in 1..20) {
            val body = buildJsonObject {
                put("userid", uid); put("token", token); put("total_ver", 979)
                put("type", 2); put("page", page); put("pagesize", 30)
            }.toString()
            val data = cloudRequest("v7/get_all_list", mapOf("plat" to "1", "userid" to uid, "token" to token), body)
            val rows = (data["info"] ?: data["list"])?.arr().orEmpty()
            if (rows.isEmpty()) break
            for (row in rows.filterIsInstance<JsonObject>()) {
                val id = row.str("global_collection_id")?.takeIf { it.isNotBlank() && it != "0" } ?: continue
                val name = row.str("name") ?: row.str("listname") ?: continue
                val listId = row.str("listid")?.toLongOrNull()?.takeIf { it > 0 }
                val own = listId != null && (row.str("list_create_userid") == uid ||
                    (row.str("list_create_userid") in listOf(null, "", "0") && row.str("source") != "1"))
                if (own) owned["kg:cloud:$id"] = checkNotNull(listId)
                lists.add(app.qsmusic.core.model.Playlist(Source.Kugou, "kg:cloud:$id", name,
                    (row.str("pic") ?: row.str("imgurl"))?.replace("{size}", "400")?.https(),
                    row.str("count")?.toIntOrNull() ?: 0, row.str("nickname"),
                    isLiked = listId == 1L, subscribed = !own, acceptsTracks = own && listId != 1L))
            }
            if (rows.size < 30) break
        }
        check(currentSession(uid, token))
        ownedLists = uid to owned
        lists.distinctBy { it.id }
    }

    private fun rankTracks(rankId: String): List<Track> {
        val out = ArrayList<Track>()
        for (page in 1..4) {
            val o = getJson("https://m.kugou.com/rank/info/?rankid=$rankId&page=$page&json=true").jsonObject
            val rows = (o["songs"] as? JsonObject)?.get("list")?.arr().orEmpty().filterIsInstance<JsonObject>()
            if (rows.isEmpty()) break
            for (d in rows) {
                val hash = catalogHash(d) ?: continue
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
                val hash = catalogHash(d) ?: return@mapNotNull null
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

    @Volatile private var ownedLists = "" to emptyMap<String, Long>()

    fun fileIds(id: String): Set<String> {
        val f = synchronized(variants) { variants[id.lowercase()] }
        return favoriteFileIds(id, f)
    }

    private fun cloudRows(uid: String, token: String, list: Long): Sequence<JsonObject> = sequence {
        for (page in 1..100) {
            check(currentSession(uid, token))
            val body = buildJsonObject {
                put("userid", uid); put("token", token); put("listid", list); put("type", 0)
                put("page", page); put("pagesize", 300); put("area_code", 1); put("allplatform", 1); put("show_cover", 1)
            }
            val data = cloudRequest("v4/get_list_all_file_v3", emptyMap(), body.toString())
            val rows = (data["info"] ?: data["songs"] ?: data["list"] ?: data["files"] ?: data["file_list"])?.arr()
                ?: if (data.str("count") == "0") break else throw IOException(UiText.InvalidResponse())
            yieldAll(rows.filterIsInstance<JsonObject>())
            if (rows.size < 300) break
        }
    }

    suspend fun favoriteFiles(): Set<String> = withContext(Dispatchers.IO) {
        val uid = checkNotNull(prefs.getString(KEY_UID, null))
        val token = checkNotNull(prefs.getString(KEY_TOKEN, null))
        val ids = mutableSetOf<String>()
        for (row in cloudRows(uid, token, 1L)) {
            val hash = catalogHash(row) ?: continue
            ids.addAll(fileIds(hash))
        }
        check(currentSession(uid, token))
        ids
    }

    suspend fun editCloud(track: Track, add: Boolean, playlist: String? = null) = withContext(Dispatchers.IO) {
        require(track.source == Source.Kugou)
        val uid = checkNotNull(prefs.getString(KEY_UID, null))
        val token = checkNotNull(prefs.getString(KEY_TOKEN, null))
        val list = if (playlist == null) 1L else {
            userPlaylists()
            checkNotNull(ownedLists.takeIf { it.first == uid }?.second?.get(playlist)).also { check(it != 1L) }
        }
        val files = synchronized(variants) { variants[track.id.lowercase()] }
        val aliases = fileIds(track.id)
        val resource = if (add) buildJsonObject {
            put("name", listOf(track.artistText, track.title).filter { it.isNotBlank() }.joinToString(" - "))
            put("hash", files?.base ?: track.id); put("number", 1); put("size", 0); put("sort", 0)
            put("timelen", track.durationMs); put("bitrate", 0)
            put("album_id", files?.album?.toLongOrNull() ?: 0L); put("mixsongid", files?.albumAudio?.toLongOrNull() ?: 0L)
        } else {
            val row = cloudRows(uid, token, list).firstOrNull { row ->
                catalogHash(row)?.let { fileIds(it).any(aliases::contains) } == true
            } ?: throw IOException(UiText.ActionFailed())
            val file = row.str("fileid")?.toLongOrNull()?.takeIf { it > 0 } ?: throw IOException(UiText.InvalidResponse())
            buildJsonObject { put("fileid", file) }
        }
        val payload = buildJsonObject {
            put("userid", uid); put("token", token); put("listid", list); put("type", 0); put("list_ver", 0)
            if (add) { put("slow_upload", 1); put("scene", "false;null") }
            put("data", JsonArray(listOf(resource)))
        }
        check(currentSession(uid, token))
        if (add) cloudRequest("cloudlist.service/v6/add_song",
            mapOf("last_time" to (System.currentTimeMillis() / 1000).toString(), "last_area" to "gztx"), payload.toString())
        else cloudRequest("v4/delete_songs", emptyMap(), payload.toString())
        check(currentSession(uid, token))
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
                val hash = catalogHash(row) ?: continue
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
                val hash = catalogHash(d) ?: return@mapNotNull null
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

    private fun kugouFailure(code: Int) = StreamStatus(code, "KuGou: " + UiText.RequestFailed() + " ($code)")

    private fun JsonObject.playableUrl(step: Step, tier: String): AudioVariant? {
        val reply = conceptReply(tier)
        if (reply.url == null) {
            PlaybackTrace(Engine.KugouApi).mark(step, reply.result, reply.code)
            if (reply.code in listOf(401, 403, 429) || reply.code in 500..599) throw kugouFailure(reply.code)
        }
        return reply.url?.let { AudioVariant(it, reply.encoding) }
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
            if (!res.isSuccessful) throw kugouFailure(res.code)
            return json.parseToJsonElement(res.body.string())
        }
    }

    private fun JsonElement.toComplexTrack(): Track? {
        val o = this as? JsonObject ?: return null
        val hash = catalogHash(o, preferBase = false) ?: return null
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
        val hash = catalogHash(o, preferBase = false) ?: return null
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
