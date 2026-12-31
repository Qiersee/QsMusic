package app.qsmusic.core.data.library

import app.qsmusic.core.model.UiText

import android.content.Context
import android.net.Uri
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyApi
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.recommend.BehaviorType
import app.qsmusic.core.recommend.RecommendationEngine
import app.qsmusic.core.recommend.TrackIdentity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** The user's playlists (NetEase + Spotify), daily picks, history, local track cache and custom covers. */
@Singleton
class LibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cache: LibraryCache,
    private val account: app.qsmusic.core.data.netease.NeteaseAccount,
    private val netease: NeteaseApi,
    private val spotify: SpotifyApi,
    private val spotifyAuth: SpotifyAuth,
    private val memory: app.qsmusic.core.data.player.PlaybackMemory,
    private val settings: SettingsRepository,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    private val kugou: app.qsmusic.core.data.kugou.KugouApi,
    private val appleEngine: app.qsmusic.core.data.applemusic.AppleMusicEngine,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
    private val localMusic: app.qsmusic.core.data.local.LocalMusicRepository,
    private val localPlaylists: app.qsmusic.core.data.local.LocalPlaylistStore,
    private val recommend: RecommendationEngine,
    @app.qsmusic.core.data.di.AppScope private val appScope: kotlinx.coroutines.CoroutineScope,
) {
    fun ownsCurrentList(list: Playlist): Boolean = sessions[list.source] == owner(list.source) &&
        cachedPlaylists().orEmpty().any { it.source == list.source && it.id == list.id && it.acceptsTracks && !it.subscribed && !it.isLiked }

    internal fun owner(src: Source): String = src.name + ":" + (when (src) {
        Source.Spotify -> spotifyAuth.sessionKey
        Source.AppleMusic -> apple.cacheSession
        Source.YouTube -> youtube.cacheSession
        Source.Netease -> account.profile.value?.userId?.toString()
        Source.QQ -> qq.profile.value?.uin
        Source.Kugou -> kugou.profile.value?.userId
        Source.Bilibili -> bilibili.profile.value?.uid?.let { uid ->
            "$uid:" + bilibili.selectedFavIds.value.sorted().joinToString(",")
        }
        Source.Qishui -> if (qishui.loggedIn.value) qishui.profile.value?.uid ?: "session" else null
        Source.Local -> if (localMusic.hasPermission() || localPlaylists.hasAny()) "device" else null
    } ?: "guest")

    private val listLock = kotlinx.coroutines.sync.Mutex()
    private val sessions = ConcurrentHashMap<Source, String>()
    private fun bucket(id: String): String {
        val src = when (id.substringBefore(':')) {
            "spotify" -> Source.Spotify
            "am" -> Source.AppleMusic
            "yt" -> Source.YouTube
            "kg" -> Source.Kugou
            "qq" -> Source.QQ
            "bili" -> Source.Bilibili
            "qs" -> Source.Qishui
            "local" -> Source.Local
            else -> Source.Netease
        }
        return "tracks:${owner(src)}:$id"
    }

    private fun useLists(src: Source, list: List<Playlist>?) {
        when (src) {
            Source.Spotify -> spotifyOrdered = list
            Source.AppleMusic -> appleOrdered = list
            Source.YouTube -> youtubeOrdered = list
            Source.QQ -> qqOrdered = list
            Source.Netease -> neteaseOrdered = list
            Source.Kugou -> kugouOrdered = list
            Source.Bilibili -> bilibiliOrdered = list
            Source.Qishui -> qishuiOrdered = list
            Source.Local -> localOrdered = list
        }
        list?.forEach { playlists[it.id] = it }
    }

    private suspend fun persist(src: Source) {
        val owner = owner(src)
        if (owner.endsWith(":guest")) return
        val list = mergedPlaylists().orEmpty().filter { it.source == src }.map { playlists[it.id] ?: it }
        useLists(src, list)
        cache.saveLists("lists:$owner", list)
    }
    private val coverPrefs = context.getSharedPreferences("playlist_covers", Context.MODE_PRIVATE)
    private val namePrefs = context.getSharedPreferences("playlist_names", Context.MODE_PRIVATE)
    private val albumPrefs = context.getSharedPreferences("saved_albums_cache", Context.MODE_PRIVATE)
    private val albumJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val orderPrefs = context.getSharedPreferences("library_order", Context.MODE_PRIVATE)
    private fun localOrder(): List<String> = orderPrefs.getString("ids", null)?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
    private val coverDir: File by lazy { File(context.filesDir, "covers").apply { mkdirs() } }

    private val _savedAlbums = kotlinx.coroutines.flow.MutableStateFlow<List<app.qsmusic.core.model.Album>>(
        runCatching {
            albumPrefs.getString("items", null)?.let {
                albumJson.decodeFromString<List<app.qsmusic.core.model.Album>>(it)
            }
        }.getOrNull().orEmpty(),
    )
    val savedAlbumsFlow: kotlinx.coroutines.flow.StateFlow<List<app.qsmusic.core.model.Album>> = _savedAlbums
    private val albumLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var albumsLoaded = false

    @Volatile private var recommended: Pair<LocalDate, List<Playlist>>? = null
    @Volatile private var recommendationOwners: Map<Source, String> = emptyMap()
    @Volatile private var recommendedByPlatform: Pair<LocalDate, Map<Source, List<Playlist>>>? = null

    suspend fun recommendPlaylists(refresh: Boolean = false): List<Playlist> {
        val today = LocalDate.now()
        recommended?.takeIf { !refresh && it.first == today }?.let { return it.second }
        return netease.recommendPlaylists().also { list -> list.forEach { playlists.putIfAbsent(it.id, it) }; recommended = today to list }
    }

    fun cachedRecommendPlaylists(): List<Playlist>? = recommended?.takeIf { it.first == LocalDate.now() }?.second

    suspend fun recommendPlaylistsByPlatform(refresh: Boolean = false): Map<Source, List<Playlist>> = kotlinx.coroutines.supervisorScope {
        val today = LocalDate.now()
        val cfg = settings.currentSettings()
        val owners = Source.entries.associateWith(::owner)
        val session = spotifyAuth.sessionKey
        val cached = if (refresh) emptyMap() else cachedRecommendPlaylistsByPlatform()
        val jobs = linkedMapOf<Source, kotlinx.coroutines.Deferred<List<Playlist>>>()
        fun want(src: Source) = refresh || src !in cached
        if (want(Source.Netease) && cfg.isFeatureEnabled(Source.Netease, PlatformFeature.Library) && netease.isLoggedIn) {
            jobs[Source.Netease] = async { runCatching { recommendPlaylists(refresh) }.getOrDefault(emptyList()) }
        }
        if (want(Source.Spotify) && cfg.isFeatureEnabled(Source.Spotify, PlatformFeature.Library) && spotifyAuth.loggedIn.value) {
            jobs[Source.Spotify] = async { runCatching { spotify.recommendPlaylists() }.getOrDefault(emptyList()) }
        }
        if (want(Source.QQ) && cfg.isFeatureEnabled(Source.QQ, PlatformFeature.Library)) {
            jobs[Source.QQ] = async { runCatching { qq.recommendPlaylists() }.getOrDefault(emptyList()) }
        }
        if (want(Source.Kugou) && cfg.isFeatureEnabled(Source.Kugou, PlatformFeature.Playback)) {
            jobs[Source.Kugou] = async { runCatching { kugou.recommendPlaylists() }.getOrDefault(emptyList()) }
        }
        if (want(Source.AppleMusic) && cfg.isFeatureEnabled(Source.AppleMusic, PlatformFeature.Library) && apple.loggedIn.value) {
            jobs[Source.AppleMusic] = async { runCatching { apple.recommendPlaylists() }.getOrDefault(emptyList()) }
        }
        if (want(Source.YouTube) && cfg.isFeatureEnabled(Source.YouTube, PlatformFeature.Library)) {
            jobs[Source.YouTube] = async { runCatching { youtube.recommendPlaylists() }.getOrDefault(emptyList()) }
        }
        if (want(Source.Qishui) && cfg.isFeatureEnabled(Source.Qishui, PlatformFeature.Library)) {
            jobs[Source.Qishui] = async { runCatching { qishui.recommendPlaylists(16) }.getOrDefault(emptyList()) }
        }
        val out = LinkedHashMap<Source, List<Playlist>>(cached)
        for ((src, job) in jobs) {
            val online = runCatching { job.await() }.getOrDefault(emptyList())
            if (owners[src] != owner(src)) continue
            val bucket = "recommend:" + owners.getValue(src)
            val list = if (online.isNotEmpty()) {
                cache.saveLists(bucket, online)
                online
            } else cache.lists(bucket).orEmpty()
            if (list.isNotEmpty()) {
                list.forEach { playlists.putIfAbsent(it.id, it) }
                out[src] = list
            }
        }
        if (session != spotifyAuth.sessionKey) out.remove(Source.Spotify)
        recommendationOwners = owners
        recommendedByPlatform = today to out
        out
    }

    suspend fun refreshPlatformRecommendations(src: Source): List<Playlist> {
        val session = owner(src)
        val online = when (src) {
            Source.Netease -> if (netease.isLoggedIn) recommendPlaylists(refresh = true) else emptyList()
            Source.Spotify -> if (spotifyAuth.loggedIn.value) spotify.recommendPlaylists() else emptyList()
            Source.QQ -> qq.recommendPlaylists()
            Source.Kugou -> kugou.recommendPlaylists()
            Source.AppleMusic -> if (apple.loggedIn.value) apple.recommendPlaylists() else emptyList()
            Source.YouTube -> youtube.recommendPlaylists()
            Source.Qishui -> qishui.recommendPlaylists(16)
            Source.Bilibili, Source.Local -> emptyList()
        }
        if (owner(src) != session) return emptyList()
        if (online.isEmpty()) return emptyList()
        online.forEach { playlists.putIfAbsent(it.id, it) }
        cache.saveLists("recommend:$session", online)
        val prev = recommendedByPlatform?.second.orEmpty()
        recommendedByPlatform = LocalDate.now() to (prev + (src to online))
        return online
    }

    suspend fun moreRecommendations(src: Source, page: Int, existing: List<Playlist>): List<Playlist> {
        val session = owner(src)
        val incoming = when (src) {
            Source.Netease -> netease.morePlaylists(page)
            Source.Spotify -> spotify.recommendPlaylists()
            Source.QQ -> qq.morePlaylists(page)
            Source.Kugou -> kugou.recommendPlaylists(page)
            Source.AppleMusic -> apple.recommendPlaylists(page)
            Source.YouTube -> youtube.recommendPlaylists(page)
            Source.Qishui -> qishui.recommendPlaylists(16)
            Source.Bilibili, Source.Local -> emptyList()
        }
        if (owner(src) != session) return emptyList()
        val seen = existing.mapTo(hashSetOf()) { it.id }
        val added = incoming.filter { seen.add(it.id) }
        if (added.isNotEmpty()) {
            added.forEach { playlists.putIfAbsent(it.id, it) }
            cache.saveLists("recommend:$session", existing + added)
        }
        return added
    }

    suspend fun savedRecommendations(): Map<Source, List<Playlist>> {
        val result = mutableMapOf<Source, List<Playlist>>()
        for (src in Source.entries) {
            val key = owner(src)
            val saved = cache.lists("recommend:$key") ?: continue
            if (key != owner(src)) continue
            saved.forEach { playlists.putIfAbsent(it.id, it) }
            result[src] = saved
        }
        return result
    }

    fun cachedRecommendPlaylistsByPlatform(): Map<Source, List<Playlist>> =
        recommendedByPlatform?.takeIf { it.first == LocalDate.now() }?.second.orEmpty().let {
            it.filterKeys { src -> recommendationOwners[src] == owner(src) }
        }

    fun allLikedPlaylists(): List<Playlist> = mergedPlaylists().orEmpty().filter { it.isLiked }

    suspend fun buildSeaLibraryPool(): List<Track> = kotlinx.coroutines.supervisorScope {
        val cfg = settings.currentSettings()
        val all = mergedPlaylists().orEmpty()
        val extraIds = recommend.seaLibraryIds.value
        val targetPlaylists = all.filter { p ->
            cfg.isFeatureEnabled(p.source, PlatformFeature.Playback) && (p.isLiked || p.id in extraIds)
        }
        if (targetPlaylists.isEmpty()) return@supervisorScope emptyList()
        val jobs = targetPlaylists.map { p ->
            async {
                p.isLiked to runCatching { playlistTracks(p.id, refresh = false) }.getOrDefault(emptyList())
            }
        }
        val pool = ArrayList<Track>()
        for (job in jobs) {
            val (isLiked, list) = runCatching { job.await() }.getOrNull() ?: continue
            if (list.isNotEmpty()) {
                recommend.ingestCandidates(list, baselineBoost = if (isLiked) 1.5 else 0.5, markLiked = isLiked)
                pool += list
            }
        }
        pool.distinctBy { TrackIdentity.canonicalKey(it) }.shuffled()
    }

    /** Use an actual upcoming queue when available, then the platform's own daily or playlist feed. */
    suspend fun platformQueue(sources: List<Source>, seed: Track?): List<Track> = kotlinx.coroutines.supervisorScope {
        val jobs = sources.map { src -> async {
            val queue = runCatching {
                when (src) {
                    Source.Spotify -> spotify.upcoming()
                    Source.AppleMusic -> appleEngine.upcoming()
                    Source.YouTube -> if (seed?.source == src) youtube.radio(seed.id) else emptyList()
                    Source.Netease -> if (netease.isLoggedIn) dailySongs() else emptyList()
                    Source.Qishui -> qishui.radioTracks(count = 20)
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
            if (queue.isNotEmpty()) return@async queue
            val lists = cachedRecommendPlaylistsByPlatform()[src]?.takeIf { it.isNotEmpty() } ?: runCatching {
                when (src) {
                    Source.Spotify -> spotify.recommendPlaylists()
                    Source.AppleMusic -> apple.recommendPlaylists()
                    Source.YouTube -> youtube.recommendPlaylists()
                    Source.Netease -> recommendPlaylists()
                    Source.QQ -> qq.recommendPlaylists()
                    Source.Kugou -> kugou.recommendPlaylists()
                    Source.Qishui -> qishui.recommendPlaylists(16)
                    Source.Bilibili, Source.Local -> emptyList()
                }
            }.getOrDefault(emptyList())
            for (p in lists.take(2)) {
                val tracks = runCatching { playlistTracks(p.id, refresh = false) }.getOrDefault(emptyList())
                if (tracks.isNotEmpty()) return@async tracks.take(40)
            }
            emptyList()
        } }
        mixPlatformQueues(jobs.map { it.await() })
    }

    suspend fun todayPlatformRecommendations(refresh: Boolean = false): List<Track> = kotlinx.coroutines.supervisorScope {
        val today = LocalDate.now().toString()
        if (!refresh) {
            recommend.getDailyPlatformArchive(today)?.takeIf { it.isNotEmpty() }?.let { cached ->
                return@supervisorScope cached
            }
        }
        val cfg = settings.currentSettings()
        val jobs = ArrayList<kotlinx.coroutines.Deferred<List<Track>>>()
        if (cfg.isFeatureEnabled(Source.Netease, PlatformFeature.Playback) && netease.isLoggedIn) {
            jobs += async { runCatching { dailySongs(refresh) }.getOrDefault(emptyList()) }
        }
        val byPlatform = recommendPlaylistsByPlatform(refresh)
        val orderedSources = cfg.playbackPriority.filter { it in byPlatform.keys } +
            byPlatform.keys.filter { it !in cfg.playbackPriority }
        for (src in orderedSources) {
            if (src == Source.Netease) continue
            if (!cfg.isFeatureEnabled(src, PlatformFeature.Playback)) continue
            val primary = byPlatform[src]?.firstOrNull() ?: continue
            jobs += async { runCatching { playlistTracks(primary.id, refresh = false).take(30) }.getOrDefault(emptyList()) }
        }
        val merged = jobs.flatMap { runCatching { it.await() }.getOrDefault(emptyList()) }
        if (merged.isNotEmpty()) {
            recommend.ingestCandidates(merged, baselineBoost = 0.45)
        }
        recommend.getOrUpdateDailyPlatformArchive(merged, today)
    }

    suspend fun smartDailyRecommendations(forceRefresh: Boolean = false): List<Track> {
        val cfg = settings.currentSettings()
        val allowed = Source.entries.filter { cfg.isFeatureEnabled(it, PlatformFeature.Playback) }.toSet()
        val seeds = buildList {
            addAll(memory.history.value)
            cachedDailySongs()?.let { addAll(it) }
            recommend.getDailyPlatformArchive(LocalDate.now().toString())?.let { addAll(it) }
        }
        val liked = allLikedPlaylists().flatMap { p -> storedPlaylistTracks(p.id).orEmpty().take(80) }
        if (liked.isNotEmpty()) runCatching { recommend.ingestCandidates(liked, baselineBoost = 0.3, markLiked = true) }
        if (forceRefresh || recommend.cachedDailySmartPlaylist() == null) {
            val names = runCatching { recommend.topArtistNames(4) }.getOrDefault(emptyList())
            val discovered = kotlinx.coroutines.coroutineScope {
                names.map { name -> async { runCatching { netease.searchSongs(name, limit = 12) }.getOrDefault(emptyList()) } }.flatMap { it.await() }
            }.filter { it.durationMs >= 60_000 }
            if (discovered.isNotEmpty()) runCatching { recommend.ingestCandidates(discovered, baselineBoost = 0.12) }
        }
        val result = recommend.dailySmartPlaylist(
            allowedSources = allowed,
            playbackPriority = cfg.playbackPriority,
            forceRefresh = forceRefresh,
            fallbackSeeds = seeds,
        )
        return result
    }

    fun mergeRecent(remote: List<Track>?): List<Track> = (memory.history.value + remote.orEmpty()).distinctBy { it.key }

    val localHistory get() = memory.history

    private val playlists = ConcurrentHashMap<String, Playlist>()
    private val tracks = app.qsmusic.core.data.MemoryLru<List<Track>>(32, 12_000) { it.size }.reclaimable()
    @Volatile private var daily: Pair<LocalDate, List<Track>>? = null
    @Volatile private var recent: List<Track>? = null

    internal fun notifyBackupRestored() { _libraryVersion.value++ }
    private val _libraryVersion = kotlinx.coroutines.flow.MutableStateFlow(0)
    val libraryVersion: kotlinx.coroutines.flow.StateFlow<Int> = _libraryVersion
    @Volatile private var neteaseOrdered: List<Playlist>? = null
    @Volatile private var kugouOrdered: List<Playlist>? = null
    @Volatile private var spotifyOrdered: List<Playlist>? = null
    @Volatile private var qqOrdered: List<Playlist>? = null
    @Volatile private var appleOrdered: List<Playlist>? = null
    @Volatile private var youtubeOrdered: List<Playlist>? = null
    @Volatile private var bilibiliOrdered: List<Playlist>? = null
    @Volatile private var qishuiOrdered: List<Playlist>? = null
    @Volatile private var localOrdered: List<Playlist>? = null

    private fun applyCustomStyle(p: Playlist): Playlist {
        if (p.isLiked) return p
        var out = p
        val customName = namePrefs.getString(p.id, null)?.takeIf { it.isNotBlank() }
        if (customName != null) out = out.copy(name = customName)
        val path = coverPrefs.getString(p.id, null)
        if (path != null && File(path).exists()) {
            out = out.copy(coverUrl = Uri.fromFile(File(path)).toString())
        }
        return out
    }

    fun hasCustomStyle(playlistId: String): Boolean {
        if (namePrefs.contains(playlistId)) return true
        val path = coverPrefs.getString(playlistId, null)
        return path != null && File(path).exists()
    }

    private fun replaceInLists(updated: Playlist) {
        playlists[updated.id] = updated
        when (updated.source) {
            Source.Spotify -> spotifyOrdered = spotifyOrdered?.map { if (it.id == updated.id) updated else it }
            Source.Netease -> neteaseOrdered = neteaseOrdered?.map { if (it.id == updated.id) updated else it }
            Source.QQ -> qqOrdered = qqOrdered?.map { if (it.id == updated.id) updated else it }
            Source.Kugou -> kugouOrdered = kugouOrdered?.map { if (it.id == updated.id) updated else it }
            Source.AppleMusic -> appleOrdered = appleOrdered?.map { if (it.id == updated.id) updated else it }
            Source.YouTube -> youtubeOrdered = youtubeOrdered?.map { if (it.id == updated.id) updated else it }
            Source.Bilibili -> bilibiliOrdered = bilibiliOrdered?.map { if (it.id == updated.id) updated else it }
            Source.Qishui -> qishuiOrdered = qishuiOrdered?.map { if (it.id == updated.id) updated else it }
            Source.Local -> localOrdered = localOrdered?.map { if (it.id == updated.id) updated else it }
        }
    }

    private fun mergedPlaylists(): List<Playlist>? {
        val n = neteaseOrdered
        val s = spotifyOrdered
        val q = qqOrdered
        val a = appleOrdered
        val y = youtubeOrdered
        if (n == null && s == null && q == null && a == null && y == null && kugouOrdered == null && bilibiliOrdered == null && qishuiOrdered == null && localOrdered == null) return null
        val raw = (localOrdered.orEmpty() + n.orEmpty() + s.orEmpty() + q.orEmpty() + a.orEmpty() + y.orEmpty() + kugouOrdered.orEmpty() + bilibiliOrdered.orEmpty() + qishuiOrdered.orEmpty()).map(::applyCustomStyle)
        val likedOrder = orderPrefs.getString("likedIds", null)?.split("\n").orEmpty()
        val liked = raw.filter { it.isLiked }.sortedBy { p -> likedOrder.indexOf(p.id).takeIf { it >= 0 } ?: Int.MAX_VALUE }
        val others = raw.filterNot { it.isLiked }
        val order = localOrder()
        if (order.isEmpty()) return liked + others
        val rank = order.withIndex().associate { it.value to it.index }
        val (known, fresh) = others.partition { it.id in rank }
        return liked + fresh + known.sortedBy { rank.getValue(it.id) }
    }

    suspend fun allPlaylists(neteaseUserId: Long?, refresh: Boolean = false): List<Playlist> = listLock.withLock {
        val cfg = settings.currentSettings()
        val jobs = mutableListOf<Source>()
        for (src in Source.entries) {
            val key = owner(src)
            if (key.endsWith(":guest") || !cfg.isFeatureEnabled(src, PlatformFeature.Library) ||
                (src == Source.Netease && neteaseUserId == null)) {
                sessions.remove(src)
                useLists(src, null)
                continue
            }
            if (sessions[src] != key) {
                useLists(src, null)
                val saved = cache.lists("lists:$key")
                if (key != owner(src)) continue
                useLists(src, saved)
                if (saved != null) _libraryVersion.update { it + 1 }
            }
            if (refresh || sessions[src] != key) jobs.add(src)
        }
        coroutineScope {
            val results = jobs.map { src -> async {
                val key = owner(src)
                runCatching {
                    val fresh = when (src) {
                        Source.Spotify -> spotify.userPlaylists()
                        Source.Netease -> netease.userPlaylists(checkNotNull(neteaseUserId))
                        Source.QQ -> qq.userPlaylists()
                        Source.AppleMusic -> apple.libraryPlaylists()
                        Source.YouTube -> youtube.userPlaylists()
                        Source.Kugou -> kugou.userPlaylists()
                        Source.Bilibili -> bilibili.selectedPlaylists()
                        Source.Qishui -> qishui.userPlaylists()
                        Source.Local -> localPlaylists.playlists() + listOfNotNull(localMusic.playlistOrNull())
                    }
                    if (owner(src) == key) {
                        cache.saveLists("lists:$key", fresh)
                        if (owner(src) == key) {
                            useLists(src, fresh)
                            sessions[src] = key
                        }
                    }
                }
            } }.map { it.await() }
            if (mergedPlaylists().isNullOrEmpty()) results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        }
        _libraryVersion.update { it + 1 }
        mergedPlaylists().orEmpty()
    }

    suspend fun userPlaylists(userId: Long, refresh: Boolean = false): List<Playlist> = allPlaylists(userId, refresh)

    fun cachedPlaylists(): List<Playlist>? = mergedPlaylists()

    private val coverLock = kotlinx.coroutines.sync.Mutex()

    suspend fun setPlaylistCover(playlist: Playlist, sourceUri: Uri): Pair<Playlist, Boolean> = withContext(Dispatchers.IO) {
        coverLock.withLock {
            val upload = playlist.source == Source.Spotify && !playlist.subscribed && !playlist.isLiked
            var payload: String? = null
            val file = stageCover(coverDir, {
                context.contentResolver.openInputStream(sourceUri) ?: throw java.io.IOException(UiText.CanTReadSelectedImage())
            }) { candidate ->
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(candidate.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw java.io.IOException(UiText.CanTReadSelectedImage())
                val options = android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = coverSampleSize(bounds.outWidth, bounds.outHeight, if (upload) 640 else 128)
                }
                val preview = android.graphics.BitmapFactory.decodeFile(candidate.path, options)
                    ?: throw java.io.IOException(UiText.CanTReadSelectedImage())
                try {
                    if (upload) payload = runCatching { encodeCover(preview) }.getOrNull()
                } finally {
                    preview.recycle()
                }
            }
            var committed = false
            try {
                ensureActive()
                val old = coverPrefs.getString(playlist.id, null)
                if (!coverPrefs.edit().putString(playlist.id, file.absolutePath).commit()) {
                    coverPrefs.edit().putString(playlist.id, old).apply()
                    throw java.io.IOException(UiText.CanTReadSelectedImage())
                }
                committed = true
                val updated = playlist.copy(coverUrl = Uri.fromFile(file).toString())
                // Keep the unmodified playlist in the platform cache so reset can reveal it again.
                _libraryVersion.update { it + 1 }
                old?.let { path -> runCatching { File(path).takeIf { it.parentFile == coverDir }?.delete() } }
                val uploaded = payload?.let {
                    try {
                        spotify.uploadPlaylistCover(playlist.id, it)
                        true
                    } catch (e: Exception) {
                        ensureActive()
                        false
                    }
                } ?: false
                updated to uploaded
            } finally {
                if (!committed) file.delete()
            }
        }
    }

    private fun encodeCover(bmp: android.graphics.Bitmap): String {
        val scale = minOf(1f, 640f / maxOf(bmp.width, bmp.height))
        val scaled = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(
            bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true,
        ) else bmp
        try {
            val out = java.io.ByteArrayOutputStream()
            for (quality in 85 downTo 35 step 10) {
                out.reset()
                check(scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out))
                if (out.size() <= 180_000) break
            }
            return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        } finally {
            if (scaled !== bmp) scaled.recycle()
        }
    }

    suspend fun restorePlaylistStyle(playlist: Playlist, neteaseUserId: Long?): Playlist {
        withContext(Dispatchers.IO) {
            coverLock.withLock {
                val old = coverPrefs.getString(playlist.id, null)
                if (!coverPrefs.edit().remove(playlist.id).commit()) {
                    coverPrefs.edit().putString(playlist.id, old).apply()
                    throw java.io.IOException(UiText.CanTReadSelectedImage())
                }
                namePrefs.edit().remove(playlist.id).apply()
                old?.let { path -> runCatching { File(path).takeIf { it.parentFile == coverDir }?.delete() } }
            }
        }
        if (playlist.source != Source.Local) {
            runCatching { allPlaylists(neteaseUserId, refresh = true) }
        }
        val restored = playlists[playlist.id]?.let(::applyCustomStyle) ?: playlist
        _libraryVersion.update { it + 1 }
        return restored
    }

    suspend fun loadSavedAlbums(neteaseUserId: Long?, refresh: Boolean = false): List<app.qsmusic.core.model.Album> = albumLock.withLock {
        if (albumsLoaded && !refresh && _savedAlbums.value.isNotEmpty()) return _savedAlbums.value
        val cfg = settings.currentSettings()
        val fetched = coroutineScope {
            val neteaseJob = if (neteaseUserId != null && cfg.isFeatureEnabled(Source.Netease, PlatformFeature.Library)) {
                async { runCatching { netease.subscribedAlbums(50) }.getOrNull() }
            } else null
            val spotifyJob = if (spotifyAuth.loggedIn.value && cfg.isFeatureEnabled(Source.Spotify, PlatformFeature.Library)) {
                async { runCatching { spotify.savedAlbums(50) }.getOrNull() }
            } else null
            val net = neteaseJob?.await()
            val sp = spotifyJob?.await()
            if (net == null && sp == null) null else (net.orEmpty() + sp.orEmpty())
        }
        if (fetched != null) {
            albumsLoaded = true
            _savedAlbums.value = fetched
            runCatching { albumPrefs.edit().putString("items", albumJson.encodeToString(fetched)).apply() }
            _libraryVersion.update { it + 1 }
        }
        _savedAlbums.value
    }

    fun onAlbumSubscribedChanged(album: app.qsmusic.core.model.Album, subscribed: Boolean) {
        val current = _savedAlbums.value
        val next = if (subscribed) {
            listOf(album) + current.filterNot { it.id == album.id && it.source == album.source }
        } else {
            current.filterNot { it.id == album.id && it.source == album.source }
        }
        _savedAlbums.value = next
        runCatching { albumPrefs.edit().putString("items", albumJson.encodeToString(next)).apply() }
        _libraryVersion.update { it + 1 }
    }

    suspend fun createPlaylist(source: Source, name: String, neteaseCreator: String? = null, neteaseUserId: Long? = null): Playlist {
        val created = when (source) {
            Source.Local -> withContext(Dispatchers.IO) { localPlaylists.create(name) }
            Source.Netease -> netease.createPlaylist(name, neteaseCreator, neteaseUserId)
            Source.Spotify -> spotify.createPlaylist(name)
            Source.Bilibili -> bilibili.createFavFolder(name)
            Source.QQ -> qq.createPlaylist(name)
            Source.Kugou, Source.AppleMusic, Source.YouTube, Source.Qishui -> throw java.io.IOException(UiText.CanTCreatePlaylistsOn(source.label))
        }
        playlists[created.id] = created
        when (source) {
            Source.Local -> {
                localOrdered = localPlaylists.playlists() + listOfNotNull(localMusic.playlistOrNull())
                sessions[Source.Local] = owner(Source.Local)
            }
            Source.Netease -> {
                val cur = neteaseOrdered.orEmpty()
                val idx = cur.indexOfFirst { !it.isLiked }.takeIf { it >= 0 } ?: cur.size
                neteaseOrdered = cur.toMutableList().apply { add(idx, created) }
            }
            Source.Spotify -> {
                val cur = spotifyOrdered.orEmpty()
                val idx = cur.indexOfFirst { !it.isLiked }.takeIf { it >= 0 } ?: cur.size
                spotifyOrdered = cur.toMutableList().apply { add(idx, created) }
            }
            Source.Bilibili -> {
                sessions[Source.Bilibili] = owner(Source.Bilibili)
                val cur = bilibiliOrdered.orEmpty()
                bilibiliOrdered = listOf(created) + cur.filterNot { it.id == created.id }
            }
            Source.QQ -> qqOrdered = listOf(created) + qqOrdered.orEmpty().filterNot { it.id == created.id }
            Source.Kugou, Source.AppleMusic, Source.YouTube, Source.Qishui -> Unit
        }
        persist(source)
        _libraryVersion.update { it + 1 }
        return created
    }

    suspend fun addToPlaylist(playlistId: String, track: Track) {
        if (app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(playlistId)) {
            val updatedTracks = withContext(Dispatchers.IO) {
                check(localPlaylists.addTrack(playlistId, track))
                localPlaylists.tracks(playlistId)
            }
            tracks[bucket(playlistId)] = updatedTracks
            localOrdered = localPlaylists.playlists() + listOfNotNull(localMusic.playlistOrNull())
            localOrdered?.forEach { playlists[it.id] = it }
            recommend.recordExplicitFeedback(track, BehaviorType.AddToPlaylist)
            _libraryVersion.update { it + 1 }
            return
        }
        if (playlistId.startsWith(app.qsmusic.core.data.qq.QqMusicApi.PLAYLIST_PREFIX)) {
            qq.editSong(track, true, playlistId)
        } else if (track.source in setOf(Source.Kugou, Source.Bilibili, Source.YouTube, Source.AppleMusic)) {
            val list = checkNotNull(cachedPlaylist(playlistId))
            check(list.source == track.source && ownsCurrentList(list))
            val accountKey = owner(track.source)
            when (track.source) {
                Source.Kugou -> kugou.editCloud(track, true, playlistId)
                Source.Bilibili -> bilibili.editFavorite(track, true, playlistId)
                Source.YouTube -> youtube.addTrack(playlistId, track.id)
                Source.AppleMusic -> apple.addTrack(playlistId, track.id)
                else -> error(UiText.ActionFailed())
            }
            check(accountKey == owner(track.source))
        } else if (SpotifyApi.isSpotifyId(playlistId)) {
            spotify.addToPlaylist(playlistId, track.id)
        } else {
            require(track.source == Source.Netease && playlistId.toLongOrNull() != null)
            netease.editPlaylistTracks(playlistId, add = true, ids = listOf(track.id))
        }
        recommend.recordExplicitFeedback(track, BehaviorType.AddToPlaylist)
        tracks.remove(bucket(playlistId))
        cache.invalidate(bucket(playlistId))
        playlists[playlistId]?.let { playlists[playlistId] = it.copy(trackCount = it.trackCount + 1) }
        playlists[playlistId]?.let { persist(it.source) }
        _libraryVersion.update { it + 1 }
    }

    suspend fun removeFromPlaylist(playlistId: String, track: Track) {
        if (app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(playlistId)) {
            val updatedTracks = withContext(Dispatchers.IO) {
                check(localPlaylists.removeTrack(playlistId, track))
                localPlaylists.tracks(playlistId)
            }
            tracks[bucket(playlistId)] = updatedTracks
            localOrdered = localPlaylists.playlists() + listOfNotNull(localMusic.playlistOrNull())
            localOrdered?.forEach { playlists[it.id] = it }
            _libraryVersion.update { it + 1 }
            return
        }
        if (playlistId.startsWith(app.qsmusic.core.data.qq.QqMusicApi.PLAYLIST_PREFIX)) {
            qq.editSong(track, false, playlistId)
        } else if (track.source == Source.Kugou || track.source == Source.Bilibili) {
            val list = checkNotNull(cachedPlaylist(playlistId))
            check(list.source == track.source && ownsCurrentList(list))
            val accountKey = owner(track.source)
            if (track.source == Source.Kugou) kugou.editCloud(track, false, playlistId)
            else bilibili.editFavorite(track, false, playlistId)
            check(accountKey == owner(track.source))
        } else if (SpotifyApi.isSpotifyId(playlistId)) {
            spotify.removeFromPlaylist(playlistId, track.id)
        } else {
            require(track.source == Source.Netease && playlistId.toLongOrNull() != null)
            netease.editPlaylistTracks(playlistId, add = false, ids = listOf(track.id))
        }
        storedPlaylistTracks(playlistId)?.let { list ->
            val updated = list.filterNot { it.key == track.key }
            tracks[bucket(playlistId)] = updated
            cache.saveTracks(bucket(playlistId), updated)
        }
        playlists[playlistId]?.let { playlists[playlistId] = it.copy(trackCount = (it.trackCount - 1).coerceAtLeast(0)) }
        playlists[playlistId]?.let { persist(it.source) }
        _libraryVersion.update { it + 1 }
    }

    fun inLibrary(id: String): Boolean = mergedPlaylists()?.any { it.id == id } == true

    fun canAddToLibrary(playlist: Playlist): Boolean = when (playlist.source) {
        Source.Netease -> account.profile.value != null && playlist.creatorId != account.profile.value?.userId
        Source.Spotify -> spotifyAuth.loggedIn.value
        else -> false
    } && !inLibrary(playlist.id) && !playlist.id.startsWith("local:")

    suspend fun addPlaylistToLibrary(playlist: Playlist) {
        when (playlist.source) {
            Source.Netease -> netease.subscribePlaylist(playlist.id)
            Source.Spotify -> spotify.followPlaylist(playlist.id)
            else -> return
        }
        allPlaylists(account.profile.value?.userId, refresh = true)
    }

    /** Deletes an own playlist, or removes a collected one from the library. */
    suspend fun removePlaylist(playlist: Playlist) {
        when (playlist.source) {
            Source.Spotify -> {
                spotify.removePlaylist(playlist.id)
                spotifyOrdered = spotifyOrdered?.filterNot { it.id == playlist.id }
            }
            Source.Netease -> {
                if (playlist.subscribed) netease.unsubscribePlaylist(playlist.id) else netease.deletePlaylist(playlist.id)
                neteaseOrdered = neteaseOrdered?.filterNot { it.id == playlist.id }
            }
            Source.Local -> {
                if (app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(playlist.id)) {
                    withContext(Dispatchers.IO) { localPlaylists.delete(playlist.id) }
                    localOrdered = localPlaylists.playlists() + listOfNotNull(localMusic.playlistOrNull())
                }
            }
            Source.Kugou, Source.QQ, Source.AppleMusic, Source.YouTube, Source.Bilibili, Source.Qishui -> Unit
        }
        playlists.remove(playlist.id)
        tracks.remove(bucket(playlist.id))
        cache.invalidate(bucket(playlist.id))
        persist(playlist.source)
        _libraryVersion.update { it + 1 }
    }

    suspend fun renamePlaylist(playlist: Playlist, name: String): Boolean {
        var uploaded = false
        when {
            playlist.source == Source.Local && app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(playlist.id) -> {
                withContext(Dispatchers.IO) { localPlaylists.rename(playlist.id, name) }?.let { renamed ->
                    playlists[playlist.id] = renamed
                    localOrdered = localPlaylists.playlists() + listOfNotNull(localMusic.playlistOrNull())
                }
            }
            playlist.source == Source.Spotify && !playlist.subscribed && !playlist.isLiked -> {
                val ok = runCatching { spotify.renamePlaylist(playlist.id, name) }.isSuccess
                if (ok) {
                    namePrefs.edit().remove(playlist.id).apply()
                    uploaded = true
                } else {
                    namePrefs.edit().putString(playlist.id, name).apply()
                }
                replaceInLists(playlist.copy(name = name))
            }
            playlist.source == Source.Netease && !playlist.subscribed && !playlist.isLiked -> {
                val ok = runCatching { netease.renamePlaylist(playlist.id, name) }.isSuccess
                if (ok) {
                    namePrefs.edit().remove(playlist.id).apply()
                    uploaded = true
                } else {
                    namePrefs.edit().putString(playlist.id, name).apply()
                }
                replaceInLists(playlist.copy(name = name))
            }
            else -> {
                namePrefs.edit().putString(playlist.id, name).apply()
                replaceInLists(playlist.copy(name = name))
            }
        }
        persist(playlist.source)
        _libraryVersion.update { it + 1 }
        return uploaded
    }

    /** Saves a new order for NetEase own playlists. */
    fun orderLocally(items: List<Playlist>, liked: Boolean) {
        val key = if (liked) "likedIds" else "ids"
        val old = orderPrefs.getString(key, null)?.split("\n").orEmpty()
        orderPrefs.edit().putString(key, (items.map { it.id } + old).distinct().joinToString("\n")).apply()
        _libraryVersion.update { it + 1 }
    }

    suspend fun reorder(newOrder: List<Playlist>) {
        orderPrefs.edit().putString("ids", newOrder.joinToString("\n") { it.id }).apply()
        _libraryVersion.update { it + 1 }
        val netLiked = neteaseOrdered.orEmpty().filter { it.isLiked && !it.subscribed }.map { it.id }
        val netCreated = netLiked + newOrder.filter { it.source == Source.Netease && !it.subscribed && !it.isLiked }.map { it.id }
        if (netCreated.size > 2 && netCreated != neteaseOrdered.orEmpty().filter { !it.subscribed }.map { it.id }) {
            netease.reorderPlaylists(netCreated)
        }
    }

    suspend fun charts(network: Boolean): List<Pair<Playlist, List<Track>>> = kotlinx.coroutines.supervisorScope {
        val cfg = settings.currentSettings()
        val defs = CHARTS.filter { p -> cfg.isFeatureEnabled(p.source, PlatformFeature.Playback) }
        defs.map { p ->
            async {
                val stored = storedPlaylistTracks(p.id)
                val list = if (network) {
                    runCatching { playlistTracks(p.id, refresh = true) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: stored
                } else stored
                list?.takeIf { it.isNotEmpty() }?.let {
                    val chart = p.copy(coverUrl = it.firstNotNullOfOrNull { t -> t.coverUrl }, trackCount = it.size)
                    playlists[chart.id] = chart
                    chart to it
                }
            }
        }.mapNotNull { it.await() }
    }

    /** A playlist seen earlier in this session. */
    fun cachedPlaylist(id: String): Playlist? = playlists[id]?.let(::applyCustomStyle)

    fun cachedPlaylistTracks(id: String) = tracks[bucket(id)]

    suspend fun storedPlaylistTracks(id: String): List<Track>? {
        val key = bucket(id)
        tracks[key]?.let { return it }
        val stored = if (app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(id)) {
            withContext(Dispatchers.IO) { localPlaylists.tracks(id) }
        } else cache.tracks(key)
        return stored?.takeIf { key == bucket(id) }?.let { tracks.putIfAbsent(key, it) }
    }

    private val detailSlots = kotlinx.coroutines.sync.Semaphore(3)

    private val detailJobs = ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    private fun fillSpotifyDetails(id: String, list: List<Track>) {
        val missing = list.filter { it.coverUrl == null || it.artists.none { a -> a.id.isNotBlank() } }
        if (missing.isEmpty()) return
        val ownerKey = bucket(id)
        val job = appScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var changed = 0
            for (t in missing) {
                if (bucket(id) != ownerKey) break
                if (resolveSpotifyTrack(id, t) != t && ++changed % 12 == 0) _libraryVersion.update { it + 1 }
            }
            if (changed % 12 != 0) _libraryVersion.update { it + 1 }
        }
        if (detailJobs.putIfAbsent(ownerKey, job) == null) {
            job.invokeOnCompletion { detailJobs.remove(ownerKey, job) }
            job.start()
        } else job.cancel()
    }

    suspend fun resolveSpotifyTrack(id: String, track: Track): Track {
        val key = bucket(id)
        detailSlots.acquire()
        val full = try { spotify.trackDetails(track) } finally { detailSlots.release() }
        if (full == track || key != bucket(id)) return track
        tracks.updateIfPresent(key) { list ->
            val first = list.indexOfFirst { it.id == track.id }
            if (first < 0) list else list.toMutableList().apply {
                for (i in first until size) if (this[i].id == track.id) this[i] = full
            }
        }
        cache.updateTrack(key, full)
        return full
    }

    suspend fun updateLikedTracks(track: Track, liked: Boolean) {
        val p = allLikedPlaylists().firstOrNull { it.source == track.source }
        val key = if (p == null) "favorites:" + owner(track.source) else bucket(p.id)
        val previous = if (p == null) cache.tracks(key).orEmpty() else storedPlaylistTracks(p.id).orEmpty()
        val aliases = if (track.source == Source.Kugou) kugou.fileIds(track.id) else emptySet()
        val updated = (if (liked) listOf(track) else emptyList()) + previous.filterNot {
            when (track.source) {
                Source.Kugou -> it.source == track.source && it.id.lowercase() in aliases
                Source.Bilibili -> it.key.substringBefore('#') == track.key.substringBefore('#')
                else -> it.key == track.key
            }
        }
        cache.saveTracks(key, updated)
        tracks[key] = updated
        if (p == null) return
        playlists[p.id] = p.copy(trackCount = updated.size)
        persist(p.source)
        _libraryVersion.update { it + 1 }
    }

    suspend fun playlistTracks(id: String, refresh: Boolean = true): List<Track> {
        val key = bucket(id)
        if (!refresh) storedPlaylistTracks(id)?.let { return it }
        val fromSource = when {
            SpotifyApi.isSpotifyId(id) -> spotify.playlistTracks(id)
            id.startsWith(app.qsmusic.core.data.qq.QqMusicApi.PLAYLIST_PREFIX) -> qq.playlistTracks(id)
            id.startsWith(app.qsmusic.core.data.kugou.KugouApi.PLAYLIST_PREFIX) -> kugou.playlistTracks(id)
            id.startsWith(app.qsmusic.core.data.applemusic.AppleMusicApi.PLAYLIST_PREFIX) -> apple.libraryPlaylistTracks(id)
            id.startsWith(app.qsmusic.core.data.youtube.YouTubeMusicApi.PLAYLIST_PREFIX) -> youtube.playlistTracks(id)
            id.startsWith(app.qsmusic.core.data.bilibili.BilibiliApi.FAV_PREFIX) ||
                id.startsWith(app.qsmusic.core.data.bilibili.BilibiliApi.SEASON_PREFIX) ||
                id == app.qsmusic.core.data.bilibili.BilibiliApi.TOVIEW_PLAYLIST_ID -> bilibili.favTracks(id)
            id.startsWith(app.qsmusic.core.data.qishui.QishuiApi.PLAYLIST_PREFIX) -> qishui.playlistTracks(id)
            id == app.qsmusic.core.data.local.LocalMusicRepository.LOCAL_PLAYLIST_ID -> {
                when (val outcome = localMusic.scanWithOutcome()) {
                    is app.qsmusic.core.data.local.LocalScanOutcome.Success -> outcome.tracks
                    app.qsmusic.core.data.local.LocalScanOutcome.PermissionDenied -> {
                        tracks.remove(key)
                        throw SecurityException()
                    }
                    is app.qsmusic.core.data.local.LocalScanOutcome.Failed -> {
                        throw app.qsmusic.core.data.local.LocalScanFailedException(outcome.detail)
                    }
                }
            }
            app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(id) -> localPlaylists.tracks(id)
            else -> netease.playlistTracks(id)
        }
        val fresh = if (SpotifyApi.isSpotifyId(id)) {
            val previous = if (fromSource.any { it.albumId == null })
                storedPlaylistTracks(id).orEmpty().asSequence().filter { it.albumId != null }.associateBy { it.id }
            else emptyMap()
            fromSource.map { if (it.albumId == null) previous[it.id] ?: it else it }
        } else fromSource
        if (bucket(id) != key) return emptyList()
        tracks[key] = fresh
        withContext(Dispatchers.IO) {
            cache.saveTracks(key, fresh)
            val liked = playlists[id]?.isLiked == true
            runCatching { recommend.ingestCandidates(fresh, baselineBoost = if (liked) 1.5 else 0.15, markLiked = liked) }
        }
        if (SpotifyApi.isSpotifyId(id)) fillSpotifyDetails(id, fresh)
        return fresh
    }

    private companion object {
        val CHARTS = listOf(
            Playlist(Source.Netease, "19723756", "飙升榜", null, 0, null),
            Playlist(Source.QQ, "qq:top:26", "热歌榜", null, 0, null),
            Playlist(Source.Kugou, "kg:rank:8888", "TOP500", null, 0, null),
            Playlist(Source.Netease, "3778678", "热歌榜", null, 0, null),
            Playlist(Source.QQ, "qq:top:62", "飙升榜", null, 0, null),
            Playlist(Source.Netease, "3779629", "新歌榜", null, 0, null),
            Playlist(Source.QQ, "qq:top:27", "新歌榜", null, 0, null),
            Playlist(Source.Spotify, "spotify:37i9dQZEVXbMDoHdffPZTY", "Top 50 - Global", null, 0, null),
            Playlist(Source.AppleMusic, "am:chart:top", "热门歌曲排行", null, 0, null),
            Playlist(Source.YouTube, "yt:PL4fGSI1pDJn5kI81J1fYWK5eZRl1zJ5kM", "Top 100 Music Videos Global", null, 0, null),
        )
    }


    suspend fun likedPlaylist(userId: Long): Playlist? {
        val list = neteaseOrdered ?: allPlaylists(userId).filter { it.source == Source.Netease }
        return list.firstOrNull { it.isLiked } ?: list.firstOrNull()
    }

    fun cachedSpotifyLikedPlaylist(): Playlist? = spotifyOrdered?.firstOrNull { it.isLiked }

    /** Today's recommendations; NetEase changes them once a day, so one fetch per day is enough. */
    suspend fun dailySongs(refresh: Boolean = false): List<Track> {
        val today = LocalDate.now()
        daily?.takeIf { !refresh && it.first == today }?.let { return it.second }
        return netease.dailySongs().also { daily = today to it }
    }

    fun cachedDailySongs(): List<Track>? = daily?.takeIf { it.first == LocalDate.now() }?.second

    suspend fun recentSongs(refresh: Boolean = false): List<Track> {
        if (!refresh) recent?.let { return mergeRecent(it) }
        val remote = runCatching { netease.recentSongs() }.getOrElse { e -> if (memory.history.value.isEmpty()) throw e else emptyList() }
        recent = remote
        return mergeRecent(remote)
    }

    fun cachedRemoteRecent(): List<Track>? = recent

    fun cachedRecentSongs(): List<Track>? = recent?.let(::mergeRecent) ?: memory.history.value.takeIf { it.isNotEmpty() }
}
