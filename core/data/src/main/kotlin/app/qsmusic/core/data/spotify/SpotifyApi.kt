package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import app.qsmusic.core.model.Album
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.ArtistSongOrder
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.TrackPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Spotify Web API。
 * 兼容 2026 年 2 月后的接口变动：搜索 limit 最多 10、歌单曲目优先走 `/items`（失败回退 `/tracks`）、
 * 收藏优先走 `/me/tracks` 并在 403/404 时回退 `/me/library`；艺人页不依赖已移除的 `top-tracks`，
 * 通过艺人全部专辑与单曲展开完整曲目列表。
 *
 * 约定：Spotify 的艺人 / 专辑 / 歌单 ID 在模型层带 `spotify:` 前缀（如 `spotify:xxx`、`spotify:liked`），
 * 与网易云纯数字 ID 天然隔离，可共用同一套路由与详情页；[Track.id] 保持原始 Spotify track id。
 */
@Singleton
class SpotifyApi @Inject constructor(private val auth: SpotifyAuth) {
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.SpotifyApi) }
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun me(): SpotifyProfile {
        val o = get("/me").jsonObject
        return SpotifyProfile(
            id = o.str("id") ?: "",
            name = o.str("display_name") ?: o.str("id") ?: "Spotify",
            avatarUrl = o["images"]?.arr()?.firstOrNull()?.jsonObject?.str("url"),
            premium = spotifyPremium(o.str("product")),
        )
    }

    suspend fun searchTracks(query: String): List<Track> {
        val url = "$BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("type", "track")
            .addQueryParameter("limit", "10")
            .addQueryParameter("market", "from_token")
            .build()
        val items = request(Request.Builder().url(url).get())?.jsonObject?.get("tracks")?.jsonObject?.get("items")?.arr().orEmpty()
        return items.mapNotNull { it.toTrack() }
    }

    suspend fun searchArtists(query: String): List<ArtistProfile> {
        val url = "$BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("type", "artist")
            .addQueryParameter("limit", "10")
            .build()
        val items = request(Request.Builder().url(url).get())?.jsonObject?.get("artists")?.jsonObject?.get("items")?.arr().orEmpty()
        return items.mapNotNull { it.toArtistProfile() }
    }

    /** 搜专辑（艺人 / 专辑页「切换源」用）。 */
    suspend fun searchAlbums(query: String): List<Album> {
        val url = "$BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("type", "album")
            .addQueryParameter("limit", "10")
            .build()
        val items = request(Request.Builder().url(url).get())?.jsonObject?.get("albums")?.jsonObject?.get("items")?.arr().orEmpty()
        return items.mapNotNull { it.toAlbum() }
    }

    suspend fun artistProfile(rawId: String): ArtistProfile {
        val id = stripPrefix(rawId)
        val o = get("/artists/$id").jsonObject
        return o.toArtistProfile() ?: throw IOException(UiText.CouldnTLoadArtist())
    }

    suspend fun artistAlbums(rawId: String): List<Album> = coroutineScope {
        val id = stripPrefix(rawId)
        // Spotify /artists/{id}/albums limit 上限为 10；把 album 和 single 分组并行翻页拉全，
        // 避免热门艺人的单曲被专辑截断或混在一起失序，最后严格按发行时间降序 + 曲目数降序排序。
        suspend fun fetchGroup(group: String): List<Album> {
            val list = mutableListOf<Album>()
            var nextUrl: String? = "$BASE/artists/$id/albums".toHttpUrl().newBuilder()
                .addQueryParameter("include_groups", group)
                .addQueryParameter("limit", "10")
                .build().toString()
            var pages = 0
            while (nextUrl != null && pages < 15) {
                val o = request(Request.Builder().url(nextUrl).get())?.jsonObject ?: break
                o["items"]?.arr().orEmpty().mapNotNullTo(list) { it.toAlbum() }
                nextUrl = o.str("next")
                pages++
            }
            return list
        }
        val albumsJob = async { runCatching { fetchGroup("album") }.getOrDefault(emptyList()) }
        val singlesJob = async { runCatching { fetchGroup("single") }.getOrDefault(emptyList()) }
        val merged = albumsJob.await() + singlesJob.await()
        merged
            .sortedWith(compareByDescending<Album> { it.publishTime }.thenByDescending { it.trackCount }.thenBy { it.name.lowercase() })
            .distinctBy { it.name.lowercase().trim() + "|" + (it.publishTime / 86_400_000L) }
    }

    suspend fun album(rawId: String): Pair<Album, List<Track>> {
        val id = stripPrefix(rawId)
        val o = get("/albums/$id").jsonObject
        val album = o.toAlbum() ?: throw IOException(UiText.CouldnTLoadAlbum())
        val tracks = mutableListOf<Track>()
        val tracksObj = o["tracks"]?.jsonObject
        tracksObj?.get("items")?.arr().orEmpty().mapNotNullTo(tracks) { it.toTrack(albumFallback = album) }
        var nextUrl = tracksObj?.str("next")
        var pages = 0
        while (nextUrl != null && pages < 10) {
            val page = request(Request.Builder().url(nextUrl).get())?.jsonObject ?: break
            page["items"]?.arr().orEmpty().mapNotNullTo(tracks) { it.toTrack(albumFallback = album) }
            nextUrl = page.str("next")
            pages++
        }
        return album to tracks
    }

    private val artistSnapshots = app.qsmusic.core.data.MemoryLru<SpotifyOpenWeb.ArtistSnapshot>(64).reclaimable()
    private val artistPopularSearch = app.qsmusic.core.data.MemoryLru<List<Track>>(64).reclaimable()

    private suspend fun artistSnapshot(id: String): SpotifyOpenWeb.ArtistSnapshot {
        artistSnapshots[id]?.let { return it }
        return coroutineScope {
            val pageJob = async(Dispatchers.IO) { optional { SpotifyOpenWeb.artistPage(publicPage("artist/$id"), id) } ?: SpotifyOpenWeb.ArtistSnapshot() }
            val embedJob = async(Dispatchers.IO) { optional { SpotifyOpenWeb.embedArtist(publicPage("embed/artist/$id"), id) }.orEmpty() }
            val page = pageJob.await()
            val merged = SpotifyOpenWeb.mergeArtistTopTracks(page.topTracks, embedJob.await())
            // 为 Top 6–10 补齐封面与艺人 ID（走公开 embed/track，不消耗 OAuth 配额）。
            val enriched = merged.map { t ->
                if (t.coverUrl != null && t.durationMs > 0) async { t } else async { optional { trackDetails(t) } ?: t }
            }.map { it.await() }
            val snap = SpotifyOpenWeb.ArtistSnapshot(topTracks = enriched, popularAlbumIds = page.popularAlbumIds)
            if (snap.topTracks.isNotEmpty() || snap.popularAlbumIds.isNotEmpty()) artistSnapshots[id] = snap
            snap
        }
    }

    private suspend fun searchArtistPopularTracks(id: String, artistName: String?): List<Track> {
        if (artistName.isNullOrBlank()) return emptyList()
        artistPopularSearch[id]?.let { return it }
        val prefixed = withPrefix(id)
        val out = coroutineScope {
            listOf(0, 10, 20).map { off ->
                async {
                    optional {
                        val url = "$BASE/search".toHttpUrl().newBuilder()
                            .addQueryParameter("q", "artist:\"$artistName\"")
                            .addQueryParameter("type", "track")
                            .addQueryParameter("limit", "10")
                            .addQueryParameter("offset", off.toString())
                            .build()
                        request(Request.Builder().url(url).get())?.jsonObject
                            ?.get("tracks")?.jsonObject?.get("items")?.arr().orEmpty()
                            .mapNotNull { it.toTrack() }
                            .filter { t -> t.artists.any { it.id == prefixed || it.name.equals(artistName, ignoreCase = true) } }
                    }.orEmpty()
                }
            }.flatMap { it.await() }.distinctBy { it.id }
        }
        if (out.isNotEmpty()) artistPopularSearch[id] = out
        return out
    }

    /**
     * 艺人全部歌曲排序修复。
     * - 热门（Hot）：
     *   1) 优先从 Spotify 公开艺人页 + 嵌入页读取官方 Top 10 热歌（绕开 2026 Web API 移除 /top-tracks 的限制）；
     *   2) 辅以 Spotify 搜索 `artist:"<name>"` 的原生热度排序结果；
     *   3) 剩余专辑优先按官方 `popularReleasesAlbums` 热门发行顺序展开，再按正式专辑 + 发行时间降序。
     * - 最新（Time）：严格按发行时间降序展开（不前置热歌）。
     * - 翻页按专辑实际曲目数累计定位，避免错位重复抓取。
     */
    suspend fun artistSongs(
        rawId: String,
        albums: List<Album>,
        order: ArtistSongOrder,
        offset: Int,
        artistName: String? = null,
    ): TrackPage = coroutineScope {
        val id = stripPrefix(rawId)
        val snapshot = if (order == ArtistSongOrder.Hot) artistSnapshot(id) else null
        val popRank = snapshot?.popularAlbumIds?.withIndex()?.associate { (i, aid) -> aid to i }.orEmpty()
        val orderedAlbums = when (order) {
            ArtistSongOrder.Time -> albums.sortedWith(
                compareByDescending<Album> { it.publishTime }.thenBy { it.isSingleOrEp }.thenBy { it.name.lowercase() },
            )
            ArtistSongOrder.Hot -> albums.sortedWith(
                compareBy<Album> { popRank[it.id] ?: Int.MAX_VALUE }
                    .thenBy { it.isSingleOrEp }
                    .thenByDescending { it.publishTime }
                    .thenByDescending { it.trackCount },
            )
        }
        val tracks = mutableListOf<Track>()
        val leadCount = if (order == ArtistSongOrder.Hot) {
            if (offset == 0) {
                val top = snapshot?.topTracks.orEmpty().ifEmpty {
                    optional {
                        val url = "$BASE/artists/$id/top-tracks".toHttpUrl().newBuilder().addQueryParameter("market", "US").build()
                        request(Request.Builder().url(url).get())?.jsonObject?.get("tracks")?.arr().orEmpty().mapNotNull { it.toTrack() }
                    }.orEmpty()
                }
                val resolvedName = artistName?.takeIf { it.isNotBlank() }
                    ?: top.firstOrNull()?.artists?.firstOrNull { it.id == withPrefix(id) }?.name
                    ?: albums.firstOrNull()?.artists?.firstOrNull { it.id == withPrefix(id) }?.name
                val searchPop = searchArtistPopularTracks(id, resolvedName)
                tracks.addAll(top)
                tracks.addAll(searchPop)
                tracks.distinctBy { it.key }.size
            } else {
                (snapshot?.topTracks.orEmpty() + artistPopularSearch[id].orEmpty()).distinctBy { it.key }.size
            }
        } else 0
        val targetOffset = (offset - leadCount).coerceAtLeast(0)
        var acc = 0
        var startAlbumIdx = orderedAlbums.size
        for (i in orderedAlbums.indices) {
            if (acc >= targetOffset) {
                startAlbumIdx = i
                break
            }
            acc += orderedAlbums[i].trackCount.coerceAtLeast(1)
        }
        val batchSize = 6
        val slice = orderedAlbums.drop(startAlbumIdx).take(batchSize)
        for (a in slice) {
            runCatching { album(a.id).second }.getOrNull()?.let(tracks::addAll)
        }
        val hasMore = startAlbumIdx + slice.size < orderedAlbums.size
        TrackPage(
            tracks = tracks.distinctBy { it.key },
            total = orderedAlbums.sumOf { it.trackCount.coerceAtLeast(1) },
            hasMore = hasMore,
        )
    }

    suspend fun userPlaylists(): List<Playlist> {
        val myId = auth.profile.value?.id?.takeIf { it.isNotBlank() } ?: runCatching { me().also(auth::saveProfile).id }.getOrNull().orEmpty()
        val out = mutableListOf<Playlist>()
        // 置顶虚拟歌单：Spotify 已点赞的歌曲（先查一次总数，失败也保留入口）。
        val likedCount = runCatching {
            val url = "$BASE/me/tracks".toHttpUrl().newBuilder().addQueryParameter("limit", "1").build()
            request(Request.Builder().url(url).get())?.jsonObject?.get("total")?.jsonPrimitive?.intOrNull ?: 0
        }.getOrDefault(0)
        out += Playlist(
            source = Source.Spotify,
            id = LIKED_PLAYLIST_ID,
            name = UiText.LikedSongs(),
            coverUrl = null,
            trackCount = likedCount,
            creator = auth.profile.value?.name ?: "Spotify",
            isLiked = true,
            subscribed = false,
        )
        var nextUrl: String? = "$BASE/me/playlists".toHttpUrl().newBuilder().addQueryParameter("limit", "50").build().toString()
        var pages = 0
        while (nextUrl != null && pages < 6) {
            val o = request(Request.Builder().url(nextUrl).get())?.jsonObject ?: break
            o["items"]?.arr().orEmpty().mapNotNullTo(out) { it.toPlaylist(myId) }
            nextUrl = o.str("next")
            pages++
        }
        return out
    }

    suspend fun playlistTracks(rawId: String): List<Track> {
        if (rawId == LIKED_PLAYLIST_ID) return likedTracks(maxPages = 200)
        val id = stripPrefix(rawId)
        val primary = "$BASE/playlists/$id/items?limit=100&market=from_token"
        val fallback = "$BASE/playlists/$id/tracks?limit=100&market=from_token"
        val result = try {
            fetchPagedTracks(primary) { fetchPagedTracks(fallback) }
        } catch (e: PlaylistUnavailable) {
            if (!id.matches(Regex("[a-zA-Z0-9]{22}"))) throw e
            return embeddedTracks(id).ifEmpty { throw e }
        }
        return if (result.isEmpty() && id.startsWith("37i9dQ")) embeddedTracks(id) else result
    }

    private suspend fun embeddedTracks(id: String) = withContext(Dispatchers.IO) {
        coroutineScope {
            val page = async { optional { SpotifyOpenWeb.playlistPage(publicPage("playlist/$id"), id) }.orEmpty() }
            val embed = optional { SpotifyOpenWeb.tracks(publicPage("embed/playlist/$id"), id) }.orEmpty()
            SpotifyOpenWeb.mergeTracks(embed, page.await())
        }
    }

    private val details = app.qsmusic.core.data.MemoryLru<Track>(600).reclaimable()
    @Volatile private var retryAfter = 0L
    internal suspend fun relink(track: Track): Track? {
        if (!auth.loggedIn.value || !track.id.matches(Regex("[a-zA-Z0-9]{22}")) || System.currentTimeMillis() < retryAfter) return null
        val item = get("/tracks/${track.id}?market=from_token") as? JsonObject ?: return null
        if ((item["linked_from"] as? JsonObject)?.str("id") != track.id || item.str("is_playable") == "false") return null
        return item.toTrack()
    }

    suspend fun trackDetails(track: Track): Track {
        if (!track.id.matches(Regex("[a-zA-Z0-9]{22}"))) return track
        if (track.albumId != null && track.coverUrl != null && track.artists.any { it.id.isNotBlank() }) return track
        details[track.id]?.let { return it }
        // Web API 限流或没登录时，改读公开的单曲嵌入页拿封面和艺人，不再原样返回（以前整张歌单都只剩歌单封面）。
        val apiTrack = if (System.currentTimeMillis() < retryAfter || !auth.loggedIn.value) null
            else optional { get("/tracks/${track.id}?market=from_token").toTrack() }
        val full = apiTrack ?: optional {
            withContext(Dispatchers.IO) { SpotifyOpenWeb.embedTrack(publicPage("embed/track/${track.id}"), track) }
        } ?: optional {
            withContext(Dispatchers.IO) { SpotifyOpenWeb.trackPage(publicPage("track/${track.id}"), track) }
        } ?: return track
        details[track.id] = full
        return full
    }

    private class PlaylistUnavailable(message: String) : IOException(message)
    internal class DeviceUnavailable : IOException("Spotify: " + UiText.PlayerNotReady())

    private fun isPlaylistRequest(builder: Request.Builder): Boolean {
        return builder.build().url.encodedPath.startsWith("/v1/playlists/")
    }

    suspend fun likedTracks(maxPages: Int = 10): List<Track> {
        val out = mutableListOf<Track>()
        var nextUrl: String? = "$BASE/me/tracks?limit=50&market=from_token"
        var pages = 0
        while (nextUrl != null && pages < maxPages) {
            val o = request(Request.Builder().url(nextUrl).get())?.jsonObject ?: break
            o["items"]?.arr().orEmpty().forEach { entry ->
                val obj = entry as? JsonObject ?: return@forEach
                (obj["track"] ?: obj["item"])?.toTrack()?.let(out::add)
            }
            nextUrl = o.str("next")
            pages++
        }
        return out
    }

    suspend fun likedTrackIds(): Set<String> = likedTracks(maxPages = 8).mapTo(mutableSetOf()) { it.id }

    suspend fun likeTrack(trackId: String, like: Boolean) {
        val url = "$BASE/me/tracks".toHttpUrl().newBuilder().addQueryParameter("ids", trackId).build()
        val builder = if (like) Request.Builder().url(url).put("".toRequestBody(JSON)) else Request.Builder().url(url).delete()
        try {
            request(builder)
        } catch (e: IOException) {
            // 2026 新收藏端点兜底
            val libUrl = "$BASE/me/library".toHttpUrl().newBuilder().addQueryParameter("uris", "spotify:track:$trackId").build()
            val libReq = if (like) Request.Builder().url(libUrl).put("".toRequestBody(JSON)) else Request.Builder().url(libUrl).delete()
            request(libReq)
        }
    }

    suspend fun createPlaylist(name: String): Playlist {
        val body = buildJsonObject {
            put("name", name)
            put("public", false)
        }.toString().toRequestBody(JSON)
        val myId = auth.profile.value?.id?.takeIf { it.isNotBlank() } ?: me().also(auth::saveProfile).id
        val o = try {
            request(Request.Builder().url("$BASE/me/playlists").post(body))?.jsonObject
        } catch (_: IOException) {
            request(Request.Builder().url("$BASE/users/$myId/playlists").post(body))?.jsonObject
        } ?: throw IOException(UiText.CouldnTCreatePlaylist())
        return o.toPlaylist(myId) ?: throw IOException(UiText.CouldnTCreatePlaylist())
    }

    suspend fun renamePlaylist(rawId: String, name: String) {
        val id = stripPrefix(rawId)
        val body = buildJsonObject { put("name", name) }.toString().toRequestBody(JSON)
        request(Request.Builder().url("$BASE/playlists/$id").put(body))
    }

    suspend fun uploadPlaylistCover(rawId: String, base64Jpeg: String) {
        val id = stripPrefix(rawId)
        val body = base64Jpeg.toRequestBody("image/jpeg".toMediaType())
        request(Request.Builder().url("$BASE/playlists/$id/images").put(body))
    }

    /** 关注别人的歌单（加入资料库）。 */
    suspend fun followPlaylist(rawId: String) {
        val id = stripPrefix(rawId)
        request(Request.Builder().url("$BASE/playlists/$id/followers").put("".toRequestBody(JSON)))
    }

    suspend fun removePlaylist(rawId: String) {
        val id = stripPrefix(rawId)
        request(Request.Builder().url("$BASE/playlists/$id/followers").delete())
    }

    suspend fun addToPlaylist(rawPlaylistId: String, trackId: String) {
        val id = stripPrefix(rawPlaylistId)
        val body = buildJsonObject { putJsonArray("uris") { add(JsonPrimitive("spotify:track:$trackId")) } }.toString().toRequestBody(JSON)
        try {
            request(Request.Builder().url("$BASE/playlists/$id/items").post(body))
        } catch (_: IOException) {
            request(Request.Builder().url("$BASE/playlists/$id/tracks").post(body))
        }
    }

    suspend fun removeFromPlaylist(rawPlaylistId: String, trackId: String) {
        val id = stripPrefix(rawPlaylistId)
        val body = buildJsonObject {
            putJsonArray("items") { add(buildJsonObject { put("uri", "spotify:track:$trackId") }) }
            putJsonArray("tracks") { add(buildJsonObject { put("uri", "spotify:track:$trackId") }) }
        }.toString().toRequestBody(JSON)
        try {
            request(Request.Builder().url("$BASE/playlists/$id/items").delete(body))
        } catch (_: IOException) {
            request(Request.Builder().url("$BASE/playlists/$id/tracks").delete(body))
        }
    }

    private val publicHttp = http.newBuilder().callTimeout(7, TimeUnit.SECONDS).build()

    private suspend fun publicPage(path: String) = withContext(Dispatchers.IO) {
        if (auth.clientId.isBlank()) return@withContext ""
        publicHttp.newCall(Request.Builder().url("https://open.spotify.com/$path").build()).execute().use {
            if (it.isSuccessful) it.body.string() else ""
        }
    }

    suspend fun recommendPlaylists(): List<Playlist> = coroutineScope {
        if (!auth.loggedIn.value) return@coroutineScope emptyList()
        val public = async(Dispatchers.IO) {
            try { SpotifyOpenWeb.home(publicPage("")) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        }
        val contexts = async {
            val ids = linkedSetOf<String>()
            fun addContext(obj: JsonObject) {
                val ctx = obj["context"] as? JsonObject ?: return
                val uri = ctx.str("uri") ?: return
                if (uri.startsWith("spotify:playlist:37i9dQ")) ids.add(uri.substringAfterLast(':'))
            }
            optional { get("/me/player").jsonObject }?.let(::addContext)
            if (auth.canReadRecent) {
                optional { get("/me/player/recently-played?limit=50").jsonObject }?.get("items")?.arr()
                    ?.filterIsInstance<JsonObject>()?.forEach(::addContext)
            }
            ids
        }
        val saved = mutableListOf<Playlist>()
        val myId = auth.profile.value?.id.orEmpty()
        for (offset in 0 until 300 step 50) {
            val page = optional { get("/me/playlists?limit=50&offset=$offset").jsonObject } ?: break
            page["items"]?.arr().orEmpty().filterIsInstance<JsonObject>()
                .filter { (it["owner"] as? JsonObject)?.str("id") == "spotify" }
                .mapNotNullTo(saved) { it.toPlaylist(myId) }
            if (page.str("next") == null) break
        }
        val extra = contexts.await().filter { id -> saved.none { it.id == withPrefix(id) } }
            .take(3).map { id -> async {
                optional {
                    val item = get("/playlists/$id").jsonObject
                    if ((item["owner"] as? JsonObject)?.str("id") == "spotify") item.toPlaylist(myId) else null
                }
            } }.mapNotNull { it.await() }
        SpotifyOpenWeb.rank(saved + extra, public.await())
    }

    private suspend fun <T> optional(block: suspend () -> T): T? {
        return try { block() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    suspend fun artistFollowed(rawId: String): Boolean {
        val id = stripPrefix(rawId)
        val url = "$BASE/me/following/contains".toHttpUrl().newBuilder()
            .addQueryParameter("type", "artist")
            .addQueryParameter("ids", id)
            .build()
        return request(Request.Builder().url(url).get())?.arr()?.firstOrNull()?.jsonPrimitive?.booleanOrNull == true
    }

    suspend fun setArtistFollowed(rawId: String, follow: Boolean) {
        val id = stripPrefix(rawId)
        val url = "$BASE/me/following".toHttpUrl().newBuilder()
            .addQueryParameter("type", "artist")
            .addQueryParameter("ids", id)
            .build()
        val req = if (follow) Request.Builder().url(url).put("".toRequestBody(JSON)) else Request.Builder().url(url).delete()
        request(req)
    }

    suspend fun albumSubscribed(rawId: String): Boolean {
        val id = stripPrefix(rawId)
        val url = "$BASE/me/albums/contains".toHttpUrl().newBuilder().addQueryParameter("ids", id).build()
        return request(Request.Builder().url(url).get())?.arr()?.firstOrNull()?.jsonPrimitive?.booleanOrNull == true
    }

    suspend fun setAlbumSubscribed(rawId: String, subscribe: Boolean) {
        val id = stripPrefix(rawId)
        val url = "$BASE/me/albums".toHttpUrl().newBuilder().addQueryParameter("ids", id).build()
        val req = if (subscribe) Request.Builder().url(url).put("".toRequestBody(JSON)) else Request.Builder().url(url).delete()
        request(req)
    }

    /** 在网页播放器设备上播放一首歌。 */
    suspend fun upcoming(): List<Track> {
        val data = request(Request.Builder().url("$BASE/me/player/queue").get()) as? JsonObject ?: return emptyList()
        return data["queue"]?.arr().orEmpty().filter { (it as? JsonObject)?.str("type") == "track" }.mapNotNull { it.toTrack() }
    }

    suspend fun play(deviceId: String, trackId: String, positionMs: Long) {
        val body = buildJsonObject {
            putJsonArray("uris") { add(JsonPrimitive("spotify:track:$trackId")) }
            put("position_ms", positionMs.coerceAtLeast(0))
        }
        val url = "$BASE/me/player/play".toHttpUrl().newBuilder().addQueryParameter("device_id", deviceId).build()
        request(Request.Builder().url(url).put(body.toString().toRequestBody(JSON)))
    }

    private suspend fun fetchPagedTracks(initialUrl: String, onNotFound: (suspend () -> List<Track>)? = null): List<Track> {
        val out = mutableListOf<Track>()
        var nextUrl: String? = initialUrl
        var pages = 0
        while (nextUrl != null && pages < 10) {
            val o = try {
                request(Request.Builder().url(nextUrl).get())?.jsonObject ?: break
            } catch (e: IOException) {
                if (e is PlaylistUnavailable && pages == 0 && onNotFound != null) return onNotFound()
                throw e
            }
            o["items"]?.arr().orEmpty().forEach { entry ->
                val obj = entry as? JsonObject ?: return@forEach
                (obj["item"] ?: obj["track"] ?: obj).toTrack()?.let(out::add)
            }
            nextUrl = o.str("next")
            pages++
        }
        return out
    }

    private suspend fun get(path: String): JsonElement =
        request(Request.Builder().url("$BASE$path").get()) ?: throw IOException("Spotify: " + UiText.EmptyResponse())

    private suspend fun request(builder: Request.Builder, retried: Boolean = false): JsonElement? = withContext(Dispatchers.IO) {
        val token = auth.accessToken() ?: throw IOException("Spotify: " + UiText.SignedOut())
        val response = try {
            http.newCall(builder.header("Authorization", "Bearer $token").build()).execute()
        } catch (e: IOException) {
            throw IOException("Spotify: " + UiText.ConnectionFailed() + " (" + e.javaClass.simpleName + ")", e)
        }
        response.use {
            val text = it.body.string()
            when {
                it.code == 401 && !retried -> { auth.invalidate(); return@withContext request(builder, retried = true) }
                it.code == 403 && text.contains("PREMIUM", true) -> throw IOException(UiText.SpotifyPremiumRequiredForPlayback())
                it.code == 403 && text.contains("scope", true) -> throw IOException(UiText.SignOutAndBackInToSpotify())
                it.code == 404 && text.contains("device", true) -> throw DeviceUnavailable()
                it.code in listOf(403, 404) && isPlaylistRequest(builder) -> throw PlaylistUnavailable("Spotify: " + UiText.CouldnTLoadPlaylist() + " (" + it.code + ")")
                it.code == 429 -> {
                    retryAfter = System.currentTimeMillis() + (it.header("Retry-After")?.toLongOrNull() ?: 60L) * 1000L
                    throw IOException("Spotify: " + UiText.TooManyRequestsTryLater())
                }
                !it.isSuccessful -> {
                    val detail = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.str("message") }.getOrNull()
                    throw IOException(if (detail.isNullOrBlank()) "Spotify: " + UiText.RequestFailed() + " (" + it.code + ")" else "Spotify: " + UiText.RequestFailed() + " (" + it.code.toString() + ": " + detail + ")")
                }
            }
            if (text.isBlank()) null else json.parseToJsonElement(text)
        }
    }

    private fun JsonElement.toTrack(albumFallback: Album? = null): Track? {
        val o = this as? JsonObject ?: return null
        val id = o.str("id") ?: return null
        val album = o["album"]?.jsonObject
        val images = album?.get("images")?.arr().orEmpty().mapNotNull { it as? JsonObject }
        val rawAlbumId = album?.str("id")
        return Track(
            source = Source.Spotify,
            id = id,
            title = o.str("name") ?: return null,
            artists = o["artists"]?.arr().orEmpty().mapNotNull { el ->
                val a = el as? JsonObject ?: return@mapNotNull null
                val aid = a.str("id").orEmpty()
                Artist(if (aid.isNotBlank()) withPrefix(aid) else "", a.str("name") ?: "")
            },
            album = album?.str("name") ?: albumFallback?.name.orEmpty(),
            coverUrl = images.firstOrNull()?.str("url") ?: albumFallback?.coverUrl,
            durationMs = o["duration_ms"]?.jsonPrimitive?.longOrNull ?: 0,
            albumId = rawAlbumId?.let(::withPrefix) ?: albumFallback?.id,
        )
    }

    private fun JsonElement.toArtistProfile(): ArtistProfile? {
        val o = this as? JsonObject ?: return null
        val id = o.str("id") ?: return null
        val images = o["images"]?.arr().orEmpty().mapNotNull { it as? JsonObject }
        val img = images.firstOrNull()?.str("url")
        val genres = o["genres"]?.arr().orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return ArtistProfile(
            source = Source.Spotify,
            id = withPrefix(id),
            name = o.str("name") ?: return null,
            avatarUrl = img,
            coverUrl = img,
            description = genres.takeIf { it.isNotEmpty() }?.joinToString(" · "),
        )
    }

    private fun JsonElement.toAlbum(): Album? {
        val o = this as? JsonObject ?: return null
        val id = o.str("id") ?: return null
        val images = o["images"]?.arr().orEmpty().mapNotNull { it as? JsonObject }
        val type = when (o.str("album_type")?.lowercase()) {
            "single" -> "Single"
            "compilation" -> UiText.Compilation()
            else -> UiText.Album()
        }
        return Album(
            source = Source.Spotify,
            id = withPrefix(id),
            name = o.str("name") ?: return null,
            coverUrl = images.firstOrNull()?.str("url"),
            artists = o["artists"]?.arr().orEmpty().mapNotNull { el ->
                val a = el as? JsonObject ?: return@mapNotNull null
                val aid = a.str("id").orEmpty()
                Artist(if (aid.isNotBlank()) withPrefix(aid) else "", a.str("name") ?: "")
            },
            publishTime = parseReleaseDate(o.str("release_date")),
            trackCount = o["total_tracks"]?.jsonPrimitive?.intOrNull ?: 0,
            type = type,
            company = o.str("label"),
        )
    }

    private fun JsonElement.toPlaylist(myId: String): Playlist? {
        val o = this as? JsonObject ?: return null
        val id = o.str("id") ?: return null
        val owner = o["owner"]?.jsonObject
        val ownerId = owner?.str("id").orEmpty()
        val images = o["images"]?.arr().orEmpty().mapNotNull { it as? JsonObject }
        val count = (o["items"] ?: o["tracks"])?.let { it as? JsonObject }?.get("total")?.jsonPrimitive?.intOrNull ?: 0
        return Playlist(
            source = Source.Spotify,
            id = withPrefix(id),
            name = o.str("name") ?: return null,
            coverUrl = images.firstOrNull()?.str("url"),
            trackCount = count,
            creator = owner?.str("display_name") ?: ownerId.ifBlank { null },
            isLiked = false,
            subscribed = myId.isNotBlank() && ownerId.isNotBlank() && ownerId != myId,
            description = o.str("description")?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun recentlyPlayed(limit: Int = 15): List<Track> = runCatching {
        get("/me/player/recently-played?limit=$limit").jsonObject["items"]?.arr().orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("track")?.toTrack() }
            .distinctBy { it.id }
    }.getOrDefault(emptyList())

    suspend fun topTracks(limit: Int = 15): List<Track> = runCatching {
        get("/me/top/tracks?limit=$limit&time_range=short_term").jsonObject["items"]?.arr().orEmpty()
            .mapNotNull { it.toTrack() }
            .distinctBy { it.id }
    }.getOrDefault(emptyList())

    suspend fun topArtists(limit: Int = 16): List<ArtistProfile> = runCatching {
        get("/me/top/artists?limit=$limit&time_range=medium_term").jsonObject["items"]?.arr().orEmpty()
            .mapNotNull { it.toArtistProfile() }
            .distinctBy { it.id }
    }.getOrDefault(emptyList())

    suspend fun savedAlbums(limit: Int = 16): List<Album> = runCatching {
        get("/me/albums?limit=$limit").jsonObject["items"]?.arr().orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("album")?.toAlbum() }
            .distinctBy { it.id }
    }.getOrDefault(emptyList())

    suspend fun newReleases(limit: Int = 16): List<Album> = runCatching {
        get("/browse/new-releases?limit=$limit").jsonObject["albums"]?.jsonObject?.get("items")?.arr().orEmpty()
            .mapNotNull { it.toAlbum() }
            .distinctBy { it.id }
    }.getOrDefault(emptyList())

    private fun parseReleaseDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return runCatching {
            val parts = raw.split('-')
            val y = parts[0].toInt()
            val m = parts.getOrNull(1)?.toInt() ?: 1
            val d = parts.getOrNull(2)?.toInt() ?: 1
            LocalDate.of(y, m, d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.arr(): JsonArray? = this as? JsonArray ?: runCatching { jsonArray }.getOrNull()

    companion object {
        const val PREFIX = "spotify:"
        const val LIKED_PLAYLIST_ID = "${PREFIX}liked"
        fun isSpotifyId(id: String): Boolean = id.startsWith(PREFIX)
        fun withPrefix(id: String): String = if (id.startsWith(PREFIX)) id else PREFIX + id
        fun stripPrefix(id: String): String = id.removePrefix(PREFIX)

        private const val BASE = "https://api.spotify.com/v1"
        private val JSON = "application/json".toMediaType()
    }
}
