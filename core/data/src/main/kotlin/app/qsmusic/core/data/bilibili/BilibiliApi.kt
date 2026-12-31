package app.qsmusic.core.data.bilibili

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import android.content.Context
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.data.player.AudioEncoding
import app.qsmusic.core.data.player.AudioVariant
import app.qsmusic.core.data.player.chooseAudio
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import app.qsmusic.core.data.MemoryLru
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class BilibiliProfile(
    val uid: Long,
    val nickname: String,
    val avatarUrl: String?,
    val isVip: Boolean = false,
)

data class BiliQrCode(
    val qrcodeKey: String,
    val url: String,
)

enum class BiliQrStatus { Waiting, Scanned, Confirmed, Expired }

enum class BiliFolderKind { Fav, Season, ToView }

data class BiliFavFolder(
    val mediaId: String,
    val title: String,
    val coverUrl: String?,
    val mediaCount: Int,
    val isCreated: Boolean = true,
    val kind: BiliFolderKind = BiliFolderKind.Fav,
    val isDefault: Boolean = false,
)

data class BiliUpEntry(
    val uid: Long,
    val name: String = "",
)

enum class BiliUpOrder(val apiValue: String) {
    PubDate("pubdate"),
    Click("click"),
}

data class BiliUpPage(
    val tracks: List<Track>,
    val total: Int,
    val hasMore: Boolean,
)

@Singleton
class BilibiliApi @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("bilibili_account", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.BilibiliApi) }
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val wbiLock = Mutex()
    private var buvid: String? = null
    private var mixinKey: String? = null
    private var keyAt = 0L
    private val cidCache = MemoryLru<Long>(1024)
    private val aidCache = MemoryLru<Long>(1024)

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<BilibiliProfile?> = _profile.asStateFlow()

    private val _folders = MutableStateFlow<List<BiliFavFolder>>(emptyList())
    val folders: StateFlow<List<BiliFavFolder>> = _folders.asStateFlow()

    private val _selectedFavIds = MutableStateFlow(loadSelectedFavIds())
    val selectedFavIds: StateFlow<Set<String>> = _selectedFavIds.asStateFlow()

    private val _onlyUps = MutableStateFlow(loadUpList(KEY_ONLY_UPS))
    val onlyUps: StateFlow<List<BiliUpEntry>> = _onlyUps.asStateFlow()

    private val _blockedUps = MutableStateFlow(loadUpList(KEY_BLOCKED_UPS))
    val blockedUps: StateFlow<List<BiliUpEntry>> = _blockedUps.asStateFlow()

    val loggedIn: Boolean get() = !prefs.getString(KEY_COOKIE, null).isNullOrBlank()

    // -------------------- Account & QR Login --------------------

    suspend fun generateQrCode(): BiliQrCode = withContext(Dispatchers.IO) {
        val o = getJson("https://passport.bilibili.com/x/passport-login/web/qrcode/generate", auth = false)
        val data = o["data"] as? JsonObject ?: throw IOException("Bilibili: " + UiText.CouldnTLoadQrCode())
        val key = data.str("qrcode_key").takeIf { it.isNotBlank() } ?: throw IOException("Bilibili: " + UiText.CouldnTLoadQrCode())
        val url = data.str("url").takeIf { it.isNotBlank() } ?: throw IOException("Bilibili: " + UiText.CouldnTLoadQrCode())
        BiliQrCode(key, url)
    }

    suspend fun pollQrCode(qrcodeKey: String): BiliQrStatus = withContext(Dispatchers.IO) {
        val url = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll".toHttpUrl().newBuilder()
            .addQueryParameter("qrcode_key", qrcodeKey)
            .build().toString()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Bilibili: HTTP ${res.code}")
            val body = res.body?.string().orEmpty()
            val o = json.parseToJsonElement(body).jsonObject
            val data = o["data"] as? JsonObject ?: return@use BiliQrStatus.Expired
            when (data.int("code")) {
                86101 -> BiliQrStatus.Waiting
                86090 -> BiliQrStatus.Scanned
                86038 -> BiliQrStatus.Expired
                0 -> {
                    val cookieMap = linkedMapOf<String, String>()
                    res.headers("Set-Cookie").forEach { raw ->
                        val pair = raw.substringBefore(';').trim()
                        val k = pair.substringBefore('=')
                        val v = pair.substringAfter('=', "")
                        if (k in AUTH_COOKIES && v.isNotBlank()) cookieMap[k] = v
                    }
                    // Fallback: Bilibili also embeds SESSDATA / DedeUserID / bili_jct in data.url query params
                    data.str("url").takeIf { it.startsWith("http") }?.let { crossUrl ->
                        runCatching {
                            val parsed = crossUrl.toHttpUrl()
                            for (k in AUTH_COOKIES) {
                                val v = parsed.queryParameter(k)
                                if (!v.isNullOrBlank() && k !in cookieMap) cookieMap[k] = v
                            }
                        }
                    }
                    val cookie = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
                    if (cookie.isBlank() || "SESSDATA=" !in cookie) {
                        throw IOException("Bilibili: " + UiText.MissingAccessToken())
                    }
                    prefs.edit().putString(KEY_COOKIE, cookie).apply()
                    mixinKey = null
                    refreshProfile()
                    BiliQrStatus.Confirmed
                }
                else -> BiliQrStatus.Expired
            }
        }
    }

    suspend fun refreshProfile(): BilibiliProfile? = withContext(Dispatchers.IO) {
        if (!loggedIn) return@withContext null
        val o = runCatching { getJson("https://api.bilibili.com/x/web-interface/nav") }.getOrNull() ?: return@withContext _profile.value
        val data = o["data"] as? JsonObject ?: return@withContext _profile.value
        if (data["isLogin"]?.jsonPrimitiveOrNull()?.booleanOrNull != true) {
            return@withContext _profile.value
        }
        val uid = data["mid"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L
        val name = data.str("uname").ifBlank { "UID $uid" }
        val face = data.str("face").takeIf { it.isNotBlank() }?.https()
        val vip = data.int("vipStatus") == 1
        val prof = BilibiliProfile(uid, name, face, vip)
        prefs.edit()
            .putLong(KEY_UID, uid)
            .putString(KEY_NICKNAME, name)
            .putString(KEY_AVATAR, face)
            .putBoolean(KEY_VIP, vip)
            .apply()
        _profile.value = prof
        prof
    }

    fun logout() {
        prefs.edit()
            .remove(KEY_COOKIE)
            .remove(KEY_UID)
            .remove(KEY_NICKNAME)
            .remove(KEY_AVATAR)
            .remove(KEY_VIP)
            .apply()
        mixinKey = null
        _profile.value = null
        _folders.value = emptyList()
    }

    // -------------------- Favorites Folders as Playlists --------------------

    suspend fun loadFavFolders(): List<BiliFavFolder> = withContext(Dispatchers.IO) {
        if (!loggedIn) return@withContext emptyList()
        val uid = (_profile.value ?: refreshProfile())?.uid ?: return@withContext emptyList()
        if (uid <= 0L) return@withContext emptyList()

        val result = ArrayList<BiliFavFolder>()
        val seen = HashSet<String>()

        runCatching {
            val o = getJson("https://api.bilibili.com/x/v2/history/toview/web")
            val data = o["data"] as? JsonObject
            val count = data?.int("count") ?: 0
            val firstCover = (data?.get("list") as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.str("pic")?.takeIf { u -> u.isNotBlank() }?.https() }
            if (seen.add(TOVIEW_ID)) {
                result += BiliFavFolder(
                    mediaId = TOVIEW_ID,
                    title = "稍后再看",
                    coverUrl = firstCover,
                    mediaCount = count,
                    isCreated = true,
                    kind = BiliFolderKind.ToView,
                )
            }
        }

        // 1. User's created favorite folders
        runCatching {
            val url = "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=$uid"
            val o = getJson(url)
            val list = (o["data"] as? JsonObject)?.get("list") as? JsonArray
            list?.mapNotNull { it as? JsonObject }?.forEach { item ->
                val id = item["id"]?.jsonPrimitiveOrNull()?.contentOrNull ?: return@forEach
                if (seen.add(id)) {
                    result += BiliFavFolder(
                        mediaId = id,
                        title = item.str("title").ifBlank { "收藏夹" },
                        coverUrl = item.str("cover").takeIf { it.isNotBlank() }?.https(),
                        mediaCount = item.int("media_count"),
                        isCreated = true,
                        kind = BiliFolderKind.Fav,
                        isDefault = item.str("attr").toIntOrNull()?.and(2) == 0,
                    )
                }
            }
        }

        runCatching {
            val url = "https://api.bilibili.com/x/v3/fav/folder/collected/list?up_mid=$uid&pn=1&ps=40&platform=web"
            val o = getJson(url)
            val list = (o["data"] as? JsonObject)?.get("list") as? JsonArray
            list?.mapNotNull { it as? JsonObject }?.forEach { item ->
                val id = item["id"]?.jsonPrimitiveOrNull()?.contentOrNull ?: return@forEach
                val isSeason = item.int("type") == 21
                val key = if (isSeason) "season:$id" else id
                if (seen.add(key)) {
                    result += BiliFavFolder(
                        mediaId = key,
                        title = item.str("title").ifBlank { if (isSeason) "合集" else "收藏夹" },
                        coverUrl = item.str("cover").takeIf { it.isNotBlank() }?.https(),
                        mediaCount = item.int("media_count"),
                        isCreated = false,
                        kind = if (isSeason) BiliFolderKind.Season else BiliFolderKind.Fav,
                    )
                }
            }
        }

        _folders.value = result
        result
    }

    fun toggleFavFolder(mediaId: String) {
        val next = _selectedFavIds.value.toMutableSet()
        if (!next.add(mediaId)) next.remove(mediaId)
        prefs.edit().putStringSet(KEY_SELECTED_FAVS, next).apply()
        _selectedFavIds.value = next
    }

    suspend fun selectedPlaylists(): List<Playlist> {
        val selected = _selectedFavIds.value
        if (!loggedIn || selected.isEmpty()) return emptyList()
        val all = _folders.value.ifEmpty { loadFavFolders() }
        val creator = _profile.value?.nickname
        return all.filter { it.mediaId in selected }.map { f ->
            val pid = when (f.kind) {
                BiliFolderKind.ToView -> TOVIEW_PLAYLIST_ID
                BiliFolderKind.Season -> SEASON_PREFIX + f.mediaId.removePrefix("season:")
                BiliFolderKind.Fav -> FAV_PREFIX + f.mediaId
            }
            Playlist(
                source = Source.Bilibili,
                id = pid,
                name = f.title,
                coverUrl = f.coverUrl,
                trackCount = f.mediaCount,
                creator = creator,
                subscribed = !f.isCreated,
                isLiked = f.isDefault,
                acceptsTracks = f.isCreated && !f.isDefault && f.kind == BiliFolderKind.Fav,
            )
        }
    }

    suspend fun favTracks(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        if (playlistId == TOVIEW_PLAYLIST_ID) return@withContext toViewTracks()
        if (playlistId.startsWith(SEASON_PREFIX)) return@withContext seasonTracks(playlistId.removePrefix(SEASON_PREFIX))
        val mediaId = playlistId.removePrefix(FAV_PREFIX)
        val out = ArrayList<Track>()
        var page = 1
        while (page <= 10) {
            val url = "https://api.bilibili.com/x/v3/fav/resource/list".toHttpUrl().newBuilder()
                .addQueryParameter("media_id", mediaId)
                .addQueryParameter("pn", page.toString())
                .addQueryParameter("ps", "20")
                .addQueryParameter("platform", "web")
                .build().toString()
            val o = getJson(url)
            val data = o["data"] as? JsonObject ?: break
            val medias = data["medias"] as? JsonArray ?: break
            if (medias.isEmpty()) break
            for (el in medias) {
                val m = el as? JsonObject ?: continue
                if (m.int("attr") == 9) continue // deleted video
                val bvid = m.str("bvid").ifBlank { m.str("bv_id") }
                if (bvid.isBlank()) continue
                val title = cleanTitle(m.str("title"))
                if (title.isBlank() || title == "已失效视频") continue
                val upper = m["upper"] as? JsonObject
                val upMid = upper?.get("mid")?.jsonPrimitiveOrNull()?.contentOrNull.orEmpty()
                val upName = upper?.str("name").orEmpty().ifBlank { "UP" }
                val dur = m.int("duration").toLong().coerceAtLeast(0L) * 1000L
                val cover = m.str("cover").takeIf { it.isNotBlank() }?.https()
                val upArtist = Artist(if (upMid.isNotBlank()) UP_PREFIX + upMid else "", upName)
                out += Track(
                    source = Source.Bilibili,
                    id = bvid,
                    title = title,
                    artists = listOf(upArtist),
                    album = "bilibili",
                    coverUrl = cover,
                    durationMs = dur,
                    uploader = upArtist,
                    rawTitle = title,
                    rawCoverUrl = cover,
                )
            }
            val hasMore = data["has_more"]?.jsonPrimitiveOrNull()?.booleanOrNull == true
            if (!hasMore) break
            page++
        }
        out
    }

    private fun toViewTracks(): List<Track> {
        val o = getJson("https://api.bilibili.com/x/v2/history/toview/web")
        val list = (o["data"] as? JsonObject)?.get("list") as? JsonArray ?: return emptyList()
        return list.mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            val bvid = m.str("bvid")
            if (bvid.isBlank()) return@mapNotNull null
            val title = cleanTitle(m.str("title"))
            if (title.isBlank()) return@mapNotNull null
            val owner = m["owner"] as? JsonObject
            val upMid = owner?.get("mid")?.jsonPrimitiveOrNull()?.contentOrNull.orEmpty()
            val upName = owner?.str("name").orEmpty().ifBlank { "UP" }
            val cover = m.str("pic").takeIf { it.isNotBlank() }?.https()
            val dur = m.int("duration").toLong().coerceAtLeast(0L) * 1000L
            val upArtist = Artist(if (upMid.isNotBlank()) UP_PREFIX + upMid else "", upName)
            Track(
                source = Source.Bilibili,
                id = bvid,
                title = title,
                artists = listOf(upArtist),
                album = "bilibili",
                coverUrl = cover,
                durationMs = dur,
                uploader = upArtist,
                rawTitle = title,
                rawCoverUrl = cover,
            )
        }
    }

    private fun seasonTracks(seasonId: String): List<Track> {
        val out = ArrayList<Track>()
        var page = 1
        while (page <= 10) {
            val url = "https://api.bilibili.com/x/space/fav/season/list".toHttpUrl().newBuilder()
                .addQueryParameter("season_id", seasonId)
                .addQueryParameter("pn", page.toString())
                .addQueryParameter("ps", "20")
                .addQueryParameter("platform", "web")
                .build().toString()
            val o = getJson(url)
            val data = o["data"] as? JsonObject ?: break
            val medias = data["medias"] as? JsonArray ?: break
            if (medias.isEmpty()) break
            for (el in medias) {
                val m = el as? JsonObject ?: continue
                val bvid = m.str("bvid")
                if (bvid.isBlank()) continue
                val title = cleanTitle(m.str("title"))
                if (title.isBlank()) continue
                val upper = m["upper"] as? JsonObject
                val upMid = upper?.get("mid")?.jsonPrimitiveOrNull()?.contentOrNull.orEmpty()
                val upName = upper?.str("name").orEmpty().ifBlank { "UP" }
                val cover = m.str("cover").takeIf { it.isNotBlank() }?.https()
                val dur = m.int("duration").toLong().coerceAtLeast(0L) * 1000L
                val upArtist = Artist(if (upMid.isNotBlank()) UP_PREFIX + upMid else "", upName)
                out += Track(
                    source = Source.Bilibili,
                    id = bvid,
                    title = title,
                    artists = listOf(upArtist),
                    album = "bilibili",
                    coverUrl = cover,
                    durationMs = dur,
                    uploader = upArtist,
                    rawTitle = title,
                    rawCoverUrl = cover,
                )
            }
            if (medias.size < 20) break
            page++
        }
        return out
    }

    // -------------------- Direct BV/AV/b23.tv Link & Multi-P Expansion --------------------

    /** Resolves BV/AV ID or b23.tv / bilibili.com URL directly into playable track(s), expanding multi-P parts. */
    suspend fun resolveDirectInput(input: String): List<Track>? = withContext(Dispatchers.IO) {
        val trimmed = input.trim()
        val resolvedText = if (trimmed.contains("b23.tv/", ignoreCase = true)) {
            val urlMatch = Regex("""https?://b23\.tv/[A-Za-z0-9]+""").find(trimmed)?.value
            if (urlMatch != null) {
                runCatching {
                    val req = Request.Builder().url(urlMatch).header("User-Agent", UA).build()
                    http.newCall(req).execute().use { it.request.url.toString() }
                }.getOrDefault(trimmed)
            } else trimmed
        } else trimmed

        val bv = Regex("""\b(BV[0-9A-Za-z]{10})\b""").find(resolvedText)?.groupValues?.get(1)
        val av = if (bv == null) Regex("""(?i)\bav(\d{4,12})\b""").find(resolvedText)?.groupValues?.get(1) else null
        if (bv == null && av == null) return@withContext null

        val query = if (bv != null) "bvid=$bv" else "aid=$av"
        runCatching { expandFromViewQuery(query) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    /** Expands a Bilibili video into all its parts (if multi-P), or returns a single-element list for single-P. */
    suspend fun expandParts(trackId: String): List<Track> = withContext(Dispatchers.IO) {
        val bvid = trackId.substringBefore('#').trim()
        if (bvid.isBlank()) return@withContext emptyList()
        runCatching { expandFromViewQuery("bvid=$bvid") }.getOrDefault(emptyList())
    }

    private fun expandFromViewQuery(viewQuery: String): List<Track> {
        val o = getJson("https://api.bilibili.com/x/web-interface/view?$viewQuery")
        if (o.int("code") != 0) return emptyList()
        val d = o["data"] as? JsonObject ?: return emptyList()
        val bvid = d.str("bvid").takeIf { it.isNotBlank() } ?: return emptyList()
        val aid = d["aid"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L
        if (aid > 0L) aidCache[bvid] = aid
        val mainCid = d["cid"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L
        if (mainCid > 0L) cidCache[bvid] = mainCid

        val videoTitle = cleanTitle(d.str("title"))
        val cover = d.str("pic").takeIf { it.isNotBlank() }?.https()
        val owner = d["owner"] as? JsonObject
        val upMid = owner?.get("mid")?.jsonPrimitiveOrNull()?.contentOrNull.orEmpty()
        val upName = owner?.str("name").orEmpty().ifBlank { "UP" }
        val upArtist = Artist(if (upMid.isNotBlank()) UP_PREFIX + upMid else "", upName)

        val pages = (d["pages"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        if (pages.size <= 1) {
            val dur = d.int("duration").toLong().coerceAtLeast(0L) * 1000L
            return listOf(
                Track(
                    source = Source.Bilibili,
                    id = bvid,
                    title = videoTitle,
                    artists = listOf(upArtist),
                    album = "bilibili",
                    coverUrl = cover,
                    durationMs = dur,
                    uploader = upArtist,
                    rawTitle = videoTitle,
                    rawCoverUrl = cover,
                ),
            )
        }

        return pages.mapIndexedNotNull { idx, p ->
            val cid = p["cid"]?.jsonPrimitiveOrNull()?.longOrNull ?: return@mapIndexedNotNull null
            val partName = cleanTitle(p.str("part")).ifBlank { "P${idx + 1}" }
            val dur = p.int("duration").toLong().coerceAtLeast(0L) * 1000L
            val displayTitle = "P${idx + 1} · $partName"
            val combinedRaw = if (partName.equals(videoTitle, ignoreCase = true)) videoTitle else "$videoTitle $partName"
            Track(
                source = Source.Bilibili,
                id = "$bvid#$cid",
                title = displayTitle,
                artists = listOf(upArtist),
                album = videoTitle.ifBlank { "bilibili" },
                coverUrl = cover,
                durationMs = dur,
                uploader = upArtist,
                rawTitle = combinedRaw,
                rawCoverUrl = cover,
            )
        }
    }

    /** Optional watch history report to Bilibili (opt-in only, requires logged-in SESSDATA + bili_jct). */
    suspend fun reportHistory(trackId: String, playedSec: Int) = withContext(Dispatchers.IO) {
        if (!loggedIn || playedSec < 5) return@withContext
        val cookie = prefs.getString(KEY_COOKIE, null).orEmpty()
        val csrf = cookie.split(';').map { it.trim() }
            .firstOrNull { it.startsWith("bili_jct=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() } ?: return@withContext

        val bvid = trackId.substringBefore('#')
        val explicitCid = trackId.substringAfter('#', "").toLongOrNull()
        var aid = aidCache[bvid]
        var cid = explicitCid ?: cidCache[bvid]
        if (aid == null || cid == null) {
            runCatching {
                val view = getJson("https://api.bilibili.com/x/web-interface/view?bvid=$bvid")
                val d = view["data"] as? JsonObject
                aid = d?.get("aid")?.jsonPrimitiveOrNull()?.longOrNull
                if (cid == null) cid = d?.get("cid")?.jsonPrimitiveOrNull()?.longOrNull
                aid?.let { aidCache[bvid] = it }
                cid?.let { cidCache[bvid] = it }
            }
        }
        val finalAid = aid ?: return@withContext
        val finalCid = cid ?: return@withContext
        runCatching {
            val body = okhttp3.FormBody.Builder()
                .add("aid", finalAid.toString())
                .add("cid", finalCid.toString())
                .add("progress", playedSec.toString())
                .add("platform", "web")
                .add("csrf", csrf)
                .build()
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/v2/history/report")
                .header("User-Agent", UA)
                .header("Referer", REFERER)
                .header("Origin", "https://www.bilibili.com")
                .header("Cookie", cookieHeader(auth = true))
                .post(body)
                .build()
            http.newCall(req).execute().close()
        }
    }

    // -------------------- Custom UP UID Filter Rules --------------------

    suspend fun addOnlyUids(uids: List<Long>) {
        if (uids.isEmpty()) return
        val cur = _onlyUps.value.associateBy { it.uid }.toMutableMap()
        val blocked = _blockedUps.value.filterNot { it.uid in uids }
        var changedBlocked = blocked.size != _blockedUps.value.size
        for (uid in uids) {
            if (uid <= 0L) continue
            if (uid !in cur) {
                val name = resolveUpName(uid)
                cur[uid] = BiliUpEntry(uid, name)
            }
        }
        val next = cur.values.toList()
        saveUpList(KEY_ONLY_UPS, next)
        _onlyUps.value = next
        if (changedBlocked) {
            saveUpList(KEY_BLOCKED_UPS, blocked)
            _blockedUps.value = blocked
        }
    }

    fun removeOnlyUid(uid: Long) {
        val next = _onlyUps.value.filterNot { it.uid == uid }
        saveUpList(KEY_ONLY_UPS, next)
        _onlyUps.value = next
    }

    suspend fun addBlockedUids(uids: List<Long>) {
        if (uids.isEmpty()) return
        val cur = _blockedUps.value.associateBy { it.uid }.toMutableMap()
        val only = _onlyUps.value.filterNot { it.uid in uids }
        val changedOnly = only.size != _onlyUps.value.size
        for (uid in uids) {
            if (uid <= 0L) continue
            if (uid !in cur) {
                val name = resolveUpName(uid)
                cur[uid] = BiliUpEntry(uid, name)
            }
        }
        val next = cur.values.toList()
        saveUpList(KEY_BLOCKED_UPS, next)
        _blockedUps.value = next
        if (changedOnly) {
            saveUpList(KEY_ONLY_UPS, only)
            _onlyUps.value = only
        }
    }

    fun removeBlockedUid(uid: Long) {
        val next = _blockedUps.value.filterNot { it.uid == uid }
        saveUpList(KEY_BLOCKED_UPS, next)
        _blockedUps.value = next
    }

    suspend fun upName(uid: Long): String = resolveUpName(uid)

    suspend fun upVideos(
        uid: Long,
        order: BiliUpOrder = BiliUpOrder.PubDate,
        page: Int = 1,
        pageSize: Int = 30,
    ): BiliUpPage = withContext(Dispatchers.IO) {
        val o = signedJson(
            "https://api.bilibili.com/x/space/wbi/arc/search",
            mapOf(
                "mid" to uid.toString(),
                "ps" to pageSize.toString(),
                "pn" to page.toString(),
                "order" to order.apiValue,
            ),
        )
        val data = o["data"] as? JsonObject ?: return@withContext BiliUpPage(emptyList(), 0, false)
        val pageObj = data["page"] as? JsonObject
        val total = pageObj?.int("count") ?: 0
        val vlist = (data["list"] as? JsonObject)?.get("vlist") as? JsonArray ?: return@withContext BiliUpPage(emptyList(), total, false)
        val tracks = vlist.mapNotNull { it as? JsonObject }.mapNotNull { v ->
            val bvid = v.str("bvid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = cleanTitle(v.str("title"))
            if (title.isBlank()) return@mapNotNull null
            val author = v.str("author").ifBlank { "UID $uid" }
            val cover = v.str("pic").takeIf { it.isNotBlank() }?.https()
            val durMs = parseDurationMs(v.str("length"))
            val upArtist = Artist(UP_PREFIX + uid, author)
            Track(
                source = Source.Bilibili,
                id = bvid,
                title = title,
                artists = listOf(upArtist),
                album = "bilibili",
                coverUrl = cover,
                durationMs = durMs,
                uploader = upArtist,
                rawTitle = title,
                rawCoverUrl = cover,
            )
        }
        BiliUpPage(tracks = tracks, total = total, hasMore = page * pageSize < total && tracks.isNotEmpty())
    }

    private suspend fun resolveUpName(uid: Long): String = withContext(Dispatchers.IO) {
        runCatching {
            val o = getJson("https://api.bilibili.com/x/web-interface/card?mid=$uid", auth = false)
            ((o["data"] as? JsonObject)?.get("card") as? JsonObject)?.str("name").orEmpty()
        }.getOrDefault("")
    }

    data class BiliUpCard(
        val uid: Long,
        val name: String,
        val avatarUrl: String? = null,
    )

    /** Bilibili Music Zone official ranking (rid = 3, public). */
    suspend fun musicRanking(limit: Int = 16): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val o = runCatching {
                signedJson("https://api.bilibili.com/x/web-interface/ranking/v2", mapOf("rid" to "3", "type" to "all"))
            }.getOrElse {
                getJson("https://api.bilibili.com/x/web-interface/ranking/v2?rid=3&type=all", auth = false)
            }
            val list = (o["data"] as? JsonObject)?.get("list") as? JsonArray ?: return@withContext emptyList()
            list.take(limit).mapNotNull { (it as? JsonObject)?.toArchiveTrack() }
        }.getOrDefault(emptyList())
    }

    /** Bilibili Music sub-region feed (rid=28 Original, rid=31 Cover, rid=59 Instrumental; public). */
    suspend fun musicRegionFeed(rid: Int, limit: Int = 16): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val o = getJson("https://api.bilibili.com/x/web-interface/dynamic/region?rid=$rid&ps=$limit", auth = false)
            val list = (o["data"] as? JsonObject)?.get("archives") as? JsonArray ?: return@withContext emptyList()
            list.take(limit).mapNotNull { (it as? JsonObject)?.toArchiveTrack() }
        }.getOrDefault(emptyList())
    }

    suspend fun toViewTracks(limit: Int = 16): List<Track> = withContext(Dispatchers.IO) {
        if (!loggedIn) return@withContext emptyList()
        runCatching { favTracks(TOVIEW_PLAYLIST_ID).take(limit) }.getOrDefault(emptyList())
    }

    /** Logged-in user's recent archive watch/listen history. */
    suspend fun recentHistory(limit: Int = 16): List<Track> = withContext(Dispatchers.IO) {
        if (!loggedIn) return@withContext emptyList()
        runCatching {
            val o = getJson("https://api.bilibili.com/x/web-interface/history/cursor?type=archive&ps=$limit")
            val list = (o["data"] as? JsonObject)?.get("list") as? JsonArray ?: return@withContext emptyList()
            list.take(limit).mapNotNull { el ->
                val item = el as? JsonObject ?: return@mapNotNull null
                val hist = item["history"] as? JsonObject ?: return@mapNotNull null
                val bvid = hist.str("bvid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = item.str("title")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val upName = item.str("author_name")?.takeIf { it.isNotBlank() } ?: "Bilibili"
                val upUid = item["author_mid"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L
                val upArtist = Artist(if (upUid > 0) "$UP_PREFIX$upUid" else "", upName)
                val cover = item.str("cover")?.takeIf { it.isNotBlank() }?.https()
                val durMs = (item["duration"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L) * 1000L
                Track(
                    source = Source.Bilibili,
                    id = bvid,
                    title = title,
                    artists = listOf(upArtist),
                    album = "bilibili",
                    coverUrl = cover,
                    durationMs = durMs,
                    uploader = upArtist,
                    rawTitle = title,
                    rawCoverUrl = cover,
                )
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    /** Logged-in user's followed UP creators (with avatars). */
    suspend fun followedUps(limit: Int = 20): List<BiliUpCard> = withContext(Dispatchers.IO) {
        val mid = _profile.value?.uid ?: return@withContext emptyList()
        if (!loggedIn || mid <= 0L) return@withContext emptyList()
        runCatching {
            val o = getJson("https://api.bilibili.com/x/relation/followings?vmid=$mid&ps=$limit&pn=1")
            val list = (o["data"] as? JsonObject)?.get("list") as? JsonArray ?: return@withContext emptyList()
            list.mapNotNull { el ->
                val u = el as? JsonObject ?: return@mapNotNull null
                val uid = u["mid"]?.jsonPrimitiveOrNull()?.longOrNull ?: return@mapNotNull null
                val name = u.str("uname")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val face = u.str("face")?.takeIf { it.isNotBlank() }?.https()
                BiliUpCard(uid = uid, name = name, avatarUrl = face)
            }
        }.getOrDefault(emptyList())
    }

    private fun JsonObject.toArchiveTrack(): Track? {
        val bvid = str("bvid")?.takeIf { it.isNotBlank() } ?: return null
        val title = str("title")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val owner = this["owner"] as? JsonObject
        val upName = owner?.str("name")?.takeIf { it.isNotBlank() } ?: "Bilibili"
        val upUid = owner?.get("mid")?.jsonPrimitiveOrNull()?.longOrNull ?: 0L
        val upArtist = Artist(if (upUid > 0) "$UP_PREFIX$upUid" else "", upName)
        val cover = str("pic")?.takeIf { it.isNotBlank() }?.https()
        val durMs = (this["duration"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L) * 1000L
        return Track(
            source = Source.Bilibili,
            id = bvid,
            title = title,
            artists = listOf(upArtist),
            album = "bilibili",
            coverUrl = cover,
            durationMs = durMs,
            uploader = upArtist,
            rawTitle = title,
            rawCoverUrl = cover,
        )
    }

    // -------------------- Search & Stream --------------------

    suspend fun searchSongs(query: String, limit: Int = 25, page: Int = 1): List<Track> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isBlank()) return@withContext emptyList()
        val onlySet = _onlyUps.value.map { it.uid }.toSet()
        val blockedSet = _blockedUps.value.map { it.uid }.toSet()

        if (onlySet.isNotEmpty()) {
            val perUp = coroutineScope {
                onlySet.take(10).map { uid ->
                    async { runCatching { searchUpSpace(uid, q, page) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            if (perUp.isNotEmpty()) return@withContext perUp.distinctBy { it.id }.take(limit)
            // Fallback: global search filtered strictly to onlySet
            val global = searchGlobalVideos(q, page)
            return@withContext global.filter { it.second in onlySet }.map { it.first }.take(limit)
        }

        val global = searchGlobalVideos(q, page)
        global.filterNot { it.second in blockedSet }
            .sortedByDescending { it.third } // prioritize music category videos
            .map { it.first }
            .take(limit)
    }

    private suspend fun searchUpSpace(uid: Long, keyword: String, page: Int = 1): List<Track> {
        val o = signedJson(
            "https://api.bilibili.com/x/space/wbi/arc/search",
            mapOf("mid" to uid.toString(), "keyword" to keyword, "ps" to "20", "pn" to page.toString(), "order" to "pubdate"),
        )
        val vlist = ((o["data"] as? JsonObject)?.get("list") as? JsonObject)?.get("vlist") as? JsonArray ?: return emptyList()
        return vlist.mapNotNull { it as? JsonObject }.mapNotNull { v ->
            val bvid = v.str("bvid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = cleanTitle(v.str("title"))
            if (title.isBlank()) return@mapNotNull null
            val author = v.str("author").ifBlank { "UID $uid" }
            val cover = v.str("pic").takeIf { it.isNotBlank() }?.https()
            val durMs = parseDurationMs(v.str("length"))
            val upArtist = Artist(UP_PREFIX + uid, author)
            Track(
                source = Source.Bilibili,
                id = bvid,
                title = title,
                artists = listOf(upArtist),
                album = "bilibili",
                coverUrl = cover,
                durationMs = durMs,
                uploader = upArtist,
                rawTitle = title,
                rawCoverUrl = cover,
            )
        }
    }

    /** Returns Triple(track, uploaderMid, isMusicCategory). */
    private suspend fun searchGlobalVideos(keyword: String, page: Int = 1): List<Triple<Track, Long, Boolean>> {
        val o = signedJson(
            "https://api.bilibili.com/x/web-interface/wbi/search/type",
            mapOf("search_type" to "video", "keyword" to keyword, "page" to page.toString()),
        )
        val list = (o["data"] as? JsonObject)?.get("result") as? JsonArray ?: return emptyList()
        return list.mapNotNull { it as? JsonObject }.mapNotNull { v ->
            val bvid = v.str("bvid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = cleanTitle(v.str("title"))
            if (title.isBlank()) return@mapNotNull null
            val mid = v["mid"]?.jsonPrimitiveOrNull()?.longOrNull ?: 0L
            val author = v.str("author").ifBlank { "UP" }
            val cover = v.str("pic").takeIf { it.isNotBlank() }?.let {
                if (it.startsWith("//")) "https:$it" else it.https()
            }
            val durMs = parseDurationMs(v.str("duration"))
            val typeName = v.str("typename")
            val isMusic = typeName.contains("音乐") || typeName.contains("演奏") || typeName.contains("翻唱") ||
                typeName.contains("原创") || typeName.contains("MV", ignoreCase = true)
            val upArtist = Artist(if (mid > 0L) UP_PREFIX + mid else "", author)
            val track = Track(
                source = Source.Bilibili,
                id = bvid,
                title = title,
                artists = listOf(upArtist),
                album = "bilibili",
                coverUrl = cover,
                durationMs = durMs,
                uploader = upArtist,
                rawTitle = title,
                rawCoverUrl = cover,
            )
            Triple(track, mid, isMusic)
        }
    }

    suspend fun songUrl(trackId: String, quality: AudioQuality = AudioQuality.Lossless): String? {
        return songVariant(trackId, quality, null)?.url
    }

    internal suspend fun songVariant(trackId: String, quality: AudioQuality, budget: Int?) =
        streams(trackId).orEmpty().entries.distinctBy { it.value.second }.map { (tier, stream) ->
            AudioVariant(stream.second, AudioEncoding(tier, if (tier == AudioQuality.Lossless) "flac" else "", stream.first))
        }.chooseAudio(quality, budget)

    internal suspend fun audioOptions(id: String) = streams(id).orEmpty().entries
        .distinctBy { it.value.second }
        .map { (quality, stream) -> app.qsmusic.core.data.player.AudioOption(quality, stream.first) }

    private suspend fun streams(trackId: String): Map<AudioQuality, Pair<Int, String>>? = withContext(Dispatchers.IO) {
        val bvid = trackId.substringBefore('#')
        val explicitCid = trackId.substringAfter('#', "").toLongOrNull()
        val cid = explicitCid ?: cidCache[bvid] ?: run {
            val view = getJson("https://api.bilibili.com/x/web-interface/view?bvid=$bvid")
            if (view.int("code") != 0) return@withContext null
            val d = view["data"] as? JsonObject ?: return@withContext null
            d["aid"]?.jsonPrimitiveOrNull()?.longOrNull?.let { aidCache[bvid] = it }
            val c = d["cid"]?.jsonPrimitiveOrNull()?.longOrNull ?: return@withContext null
            cidCache[bvid] = c
            c
        }
        val fnval = if (loggedIn) "4048" else "16"
        val o = signedJson(
            "https://api.bilibili.com/x/player/wbi/playurl",
            mapOf("bvid" to bvid, "cid" to cid.toString(), "fnval" to fnval, "fnver" to "0", "fourk" to "0"),
        )
        if (o.int("code") != 0) return@withContext null
        val dash = (o["data"] as? JsonObject)?.get("dash") as? JsonObject ?: return@withContext null
        val flacAudio = (dash["flac"] as? JsonObject)?.get("audio") as? JsonObject
        val audios = (dash["audio"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .sortedByDescending { it.int("bandwidth") }

        fun variant(row: JsonObject?): Pair<Int, String>? {
            if (row == null) return null
            val url = row.str("baseUrl").ifBlank { row.str("base_url") }
            return if (url.isBlank()) null else row.int("bandwidth") to url
        }
        buildMap {
            val lossy = audios.mapNotNull { variant(it) }.distinctBy { it.second }
            lossy.lastOrNull()?.let { put(AudioQuality.Standard, it) }
            if (lossy.size > 2) put(AudioQuality.Higher, lossy[lossy.size / 2])
            if (lossy.size > 1) put(AudioQuality.Exhigh, lossy.first())
            variant(flacAudio)?.let { put(AudioQuality.Lossless, it) }
        }
    }

    private fun ownedFolders(): List<JsonObject> {
        val uid = profile.value?.uid ?: throw IOException(UiText.SignInTo(Source.Bilibili.label))
        val reply = getJson("https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=$uid")
        val folders = (reply["data"] as? JsonObject)?.get("list") as? JsonArray ?: throw IOException(UiText.InvalidResponse())
        return folders.filterIsInstance<JsonObject>()
    }

    private fun defaultFolder(folders: List<JsonObject>) = folders.singleOrNull {
        it.str("attr").toIntOrNull()?.and(2) == 0
    }?.str("id")?.takeIf { (it.toLongOrNull() ?: 0) > 0 } ?: throw IOException(UiText.InvalidResponse())

    suspend fun favoriteVideos(): Set<String> = withContext(Dispatchers.IO) {
        val folder = defaultFolder(ownedFolders())
        val videos = mutableSetOf<String>()
        for (page in 1..500) {
            val body = getJson("https://api.bilibili.com/x/v3/fav/resource/list?media_id=$folder&pn=$page&ps=20&platform=web")
            val data = body["data"] as? JsonObject ?: throw IOException(UiText.InvalidResponse())
            val rows = data["medias"] as? JsonArray ?: if (data.str("has_more") == "false") break else throw IOException(UiText.InvalidResponse())
            for (item in rows.filterIsInstance<JsonObject>()) {
                item.str("bvid").ifBlank { item.str("bv_id") }.takeIf { it.isNotBlank() }?.let(videos::add)
            }
            if (rows.size < 20 || data.str("has_more") == "false") break
        }
        videos
    }

    suspend fun editFavorite(track: Track, add: Boolean, playlist: String? = null) = withContext(Dispatchers.IO) {
        require(track.source == Source.Bilibili)
        val cookie = prefs.getString(KEY_COOKIE, null).orEmpty()
        val csrf = cookie.split(';').map(String::trim).firstOrNull { it.startsWith("bili_jct=") }
            ?.substringAfter('=')?.takeIf { it.isNotBlank() } ?: throw IOException(UiText.SignInTo(Source.Bilibili.label))
        val folders = ownedFolders()
        val folder = playlist?.removePrefix(FAV_PREFIX) ?: defaultFolder(folders)
        require(folders.any { it.str("id") == folder })
        val bv = track.id.substringBefore('#')
        require(bv.matches(Regex("BV[A-Za-z0-9]+")))
        val aid = aidCache[bv] ?: (getJson("https://api.bilibili.com/x/web-interface/view?bvid=$bv")["data"] as? JsonObject)
            ?.str("aid")?.toLongOrNull()?.takeIf { it > 0 } ?: throw IOException(UiText.InvalidResponse())
        check(cookie == prefs.getString(KEY_COOKIE, null))
        val form = okhttp3.FormBody.Builder().add("rid", aid.toString()).add("type", "2")
            .add(if (add) "add_media_ids" else "del_media_ids", folder).add("csrf", csrf).build()
        val req = Request.Builder().url("https://api.bilibili.com/x/v3/fav/resource/deal")
            .header("Cookie", cookie).header("Referer", REFERER).header("User-Agent", UA).post(form).build()
        http.newCall(req).execute().use { response ->
            if (!response.isSuccessful || json.parseToJsonElement(response.body.string()).jsonObject.str("code") != "0")
                throw IOException(UiText.ActionFailed())
        }
    }

    /** Creates a new Bilibili favorite folder and automatically selects it as a Library playlist. */
    suspend fun createFavFolder(title: String): Playlist = withContext(Dispatchers.IO) {
        val cookieStr = prefs.getString(KEY_COOKIE, null).orEmpty()
        val csrf = Regex("bili_jct=([^;]+)").find(cookieStr)?.groupValues?.getOrNull(1)
            ?: throw java.io.IOException("请先登录哔哩哔哩")
        val body = okhttp3.FormBody.Builder()
            .add("title", title.trim())
            .add("privacy", "0")
            .add("csrf", csrf)
            .build()
        val req = Request.Builder()
            .url("https://api.bilibili.com/x/v3/folder/add")
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .header("Cookie", cookieStr)
            .post(body)
            .build()
        val raw = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        val o = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: throw java.io.IOException("创建失败")
        if (o.int("code") != 0) throw java.io.IOException(o.str("message").ifBlank { "创建失败" })
        val id = (o["data"] as? JsonObject)?.get("id")?.jsonPrimitiveOrNull()?.contentOrNull
            ?: throw java.io.IOException("创建失败")
        val folder = BiliFavFolder(
            mediaId = id,
            title = title.trim(),
            coverUrl = null,
            mediaCount = 0,
            isCreated = true,
            kind = BiliFolderKind.Fav,
        )
        _folders.value = listOf(folder) + _folders.value.filterNot { it.mediaId == id }
        if (id !in _selectedFavIds.value) toggleFavFolder(id)
        Playlist(
            source = Source.Bilibili,
            id = FAV_PREFIX + id,
            name = title.trim(),
            coverUrl = null,
            trackCount = 0,
            creator = _profile.value?.nickname ?: "哔哩哔哩",
            subscribed = false,
            acceptsTracks = true,
            isLiked = false,
        )
    }

    // -------------------- WBI Signing & HTTP --------------------

    private suspend fun ensureKeys(force: Boolean = false) = wbiLock.withLock {
        if (buvid == null || force) {
            val spi = runCatching {
                getJson("https://api.bilibili.com/x/frontend/finger/spi", auth = false)["data"] as? JsonObject
            }.getOrNull()
            if (spi != null) {
                buvid = "buvid3=${spi.str("b_3")}; buvid4=${URLEncoder.encode(spi.str("b_4"), "UTF-8")}"
            }
        }
        if (mixinKey == null || force || System.currentTimeMillis() - keyAt > 6 * 3600_000L) {
            val img = (getJson("https://api.bilibili.com/x/web-interface/nav")["data"] as? JsonObject)
                ?.get("wbi_img") as? JsonObject
                ?: throw IOException("Bilibili: WBI key unavailable")
            mixinKey = Wbi.mixinKey(Wbi.keyOf(img.str("img_url")), Wbi.keyOf(img.str("sub_url")))
            keyAt = System.currentTimeMillis()
        }
    }

    private suspend fun signedJson(base: String, params: Map<String, String>): JsonObject {
        ensureKeys()
        var o = getJson(base + "?" + Wbi.sign(params, mixinKey!!, System.currentTimeMillis() / 1000))
        if (o.int("code") == -352 || o.int("code") == -412) {
            ensureKeys(force = true)
            o = getJson(base + "?" + Wbi.sign(params, mixinKey!!, System.currentTimeMillis() / 1000))
        }
        return o
    }

    private fun cookieHeader(auth: Boolean): String =
        listOfNotNull(buvid, if (auth) prefs.getString(KEY_COOKIE, null) else null)
            .filter { it.isNotBlank() }
            .joinToString("; ")

    private fun getJson(url: String, auth: Boolean = true): JsonObject {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .header("Origin", "https://www.bilibili.com")
            .apply { cookieHeader(auth).takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Bilibili: HTTP ${res.code}")
            val text = res.body?.string().orEmpty()
            return runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw IOException("Bilibili: " + UiText.InvalidResponse()) }
        }
    }

    // -------------------- Persistence Helpers --------------------

    private fun loadProfile(): BilibiliProfile? {
        if (!loggedIn) return null
        val uid = prefs.getLong(KEY_UID, 0L)
        if (uid <= 0L) return null
        return BilibiliProfile(
            uid = uid,
            nickname = prefs.getString(KEY_NICKNAME, null) ?: "UID $uid",
            avatarUrl = prefs.getString(KEY_AVATAR, null),
            isVip = prefs.getBoolean(KEY_VIP, false),
        )
    }

    private fun loadSelectedFavIds(): Set<String> =
        prefs.getStringSet(KEY_SELECTED_FAVS, emptySet()).orEmpty().toSet()

    private fun loadUpList(key: String): List<BiliUpEntry> {
        val raw = prefs.getString(key, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split('\u0002').mapNotNull { row ->
            val p = row.split('\u0001')
            val uid = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            BiliUpEntry(uid, p.getOrNull(1).orEmpty())
        }
    }

    private fun saveUpList(key: String, list: List<BiliUpEntry>) {
        val encoded = list.joinToString("\u0002") { "${it.uid}\u0001${it.name}" }
        prefs.edit().putString(key, encoded).apply()
    }

    private fun cleanTitle(raw: String): String =
        raw.replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#39;", "'")
            .trim()

    private fun parseDurationMs(raw: String): Long {
        val parts = raw.trim().split(':').mapNotNull { it.toLongOrNull() }
        val secs = when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            1 -> parts[0]
            else -> 0L
        }
        return secs * 1000L
    }

    private fun String.https(): String = if (startsWith("http://")) "https://" + removePrefix("http://") else this
    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0
    private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive

    private object Wbi {
        private val MIXIN = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4, 22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
        )
        fun keyOf(url: String) = url.substringAfterLast('/').substringBefore('.')
        fun mixinKey(img: String, sub: String): String {
            val raw = img + sub
            return MIXIN.filter { it < raw.length }.map { raw[it] }.joinToString("").take(32)
        }
        fun sign(params: Map<String, String>, mixinKey: String, wts: Long): String {
            val all = (params + ("wts" to wts.toString())).toSortedMap()
            val query = all.entries.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v.filterNot { it in "!'()*" }) }
            val md5 = MessageDigest.getInstance("MD5").digest((query + mixinKey).toByteArray()).joinToString("") { "%02x".format(it) }
            return "$query&w_rid=$md5"
        }
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%7E", "~")
    }

    companion object {
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val REFERER = "https://www.bilibili.com/"
        const val FAV_PREFIX = "bili:fav:"
        const val SEASON_PREFIX = "bili:season:"
        const val TOVIEW_ID = "__toview__"
        const val TOVIEW_PLAYLIST_ID = "bili:toview"
        const val UP_PREFIX = "bili:up:"
        private val AUTH_COOKIES = setOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid", "buvid3", "buvid4")
        private const val KEY_COOKIE = "cookie"
        private const val KEY_UID = "uid"
        private const val KEY_NICKNAME = "nickname"
        private const val KEY_AVATAR = "avatar"
        private const val KEY_VIP = "vip"
        private const val KEY_SELECTED_FAVS = "selected_favs"
        private const val KEY_ONLY_UPS = "only_ups"
        private const val KEY_BLOCKED_UPS = "blocked_ups"
    }
}
