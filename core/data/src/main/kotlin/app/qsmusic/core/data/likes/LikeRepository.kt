package app.qsmusic.core.data.likes

import app.qsmusic.core.model.UiText

import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.spotify.SpotifyApi
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.recommend.BehaviorType
import app.qsmusic.core.recommend.RecommendationEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LikeRepository @Inject constructor(
    private val netease: NeteaseApi,
    private val spotify: SpotifyApi,
    private val library: app.qsmusic.core.data.library.LibraryRepository,
    private val account: NeteaseAccount,
    private val settings: app.qsmusic.core.data.settings.SettingsRepository,
    private val cache: app.qsmusic.core.data.library.LibraryCache,
    private val spotifyAuth: SpotifyAuth,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    private val kugou: app.qsmusic.core.data.kugou.KugouApi,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val recommend: RecommendationEngine,
    @AppScope private val scope: CoroutineScope,
) {
    val qqLoggedIn: Boolean get() = qq.isLoggedIn
    val likeSources = listOf(Source.Netease, Source.Spotify, Source.QQ, Source.AppleMusic, Source.YouTube)

    fun canLike(source: Source) = source in likeSources

    private val locks = Source.entries.associateWith { Mutex() }
    private val _reading = MutableStateFlow<Set<Source>>(emptySet())
    val reading = _reading.asStateFlow()
    private val syncing = Mutex()

    suspend fun refreshApple(ids: List<String>) {
        if (ids.isEmpty() || !apple.loggedIn.value) return
        val src = Source.AppleMusic
        val owner = library.owner(src)
        locks.getValue(src).withLock {
            val loved = runCatching { apple.lovedSongIds(ids) }.getOrNull() ?: return
            if (library.owner(src) != owner) return
            val changes = ids.associate { "applemusic:$it" to (it in loved) }
            _liked.update { cur -> cur - changes.keys + changes.filterValues { it }.keys }
            cache.changeLikes(owner, changes)
        }
    }
    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    val liked: StateFlow<Set<String>> = _liked.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var observing = false
    fun observe() {
        if (observing) return
        observing = true
        scope.launch {
            val accounts = combine(account.profile, spotifyAuth.loggedIn, apple.loggedIn, youtube.loggedIn) { _, _, _, _ ->
                likeSources.map(library::owner)
            }
            combine(accounts, qq.profile, kugou.profile) { _, _, _ -> Source.entries.map(library::owner) }
                .distinctUntilChanged().collect { sync(false) }
        }
    }

    suspend fun sync(refresh: Boolean) = syncing.withLock {
        if (refresh && netease.isLoggedIn && account.profile.value == null) {
            kotlinx.coroutines.withTimeoutOrNull(10000L) { account.profile.first { it != null } }
        }
        val owners = Source.entries.associateWith(library::owner)
        val cfg = settings.currentSettings()
        val active = owners.filter { (src, id) ->
            !id.endsWith(":guest") && cfg.isFeatureEnabled(src, app.qsmusic.core.model.PlatformFeature.Library)
        }
        _reading.value = active.keys
        try {
            for ((src, key) in owners) {
                locks.getValue(src).withLock {
                    val saved = if (src in active) cache.liked(key) else emptySet()
                    if (library.owner(src) == key) replace(src, saved)
                }
            }
            if (active.isEmpty()) { library.allPlaylists(account.profile.value?.userId, refresh); return@withLock }
            runCatching { library.allPlaylists(account.profile.value?.userId, refresh) }
            kotlinx.coroutines.supervisorScope {
                for ((src, owner) in active) launch {
                    try {
                        locks.getValue(src).withLock {
                            if (owner != library.owner(src)) return@launch
                            val p = library.allLikedPlaylists().firstOrNull { it.source == src }
                            val tracks = p?.let { runCatching { library.playlistTracks(it.id, refresh = true) }.getOrNull() }
                            val ids = when {
                                src == Source.Netease -> netease.likedSongIds(account.profile.value?.userId ?: return@launch)
                                tracks != null -> tracks.mapTo(mutableSetOf()) { it.id }
                                src == Source.Spotify -> spotify.likedTrackIds()
                                src == Source.YouTube -> youtube.likedVideoIds()
                                else -> return@launch
                            }
                            if (owner != library.owner(src)) return@launch
                            val keys = ids.mapTo(mutableSetOf()) { "${src.name.lowercase()}:$it" }
                            cache.replaceLikes(owner, keys)
                            replace(src, keys)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { /* Network errors leave the last account snapshot intact. */ }
                    finally { _reading.update { it - src } }
                }
            }
        } finally { _reading.value = emptySet() }
    }

    private fun replace(src: Source, keys: Set<String>) {
        val prefix = src.name.lowercase() + ":"
        _liked.update { cur -> cur.filterNot { it.startsWith(prefix) }.toSet() + keys }
    }

    fun isLiked(track: Track) = track.key in _liked.value

    fun toggle(track: Track) {
        if (!canLike(track.source)) return
        val owner = library.owner(track.source)
        if (owner.endsWith(":guest")) { _error.value = UiText.SignInTo(track.source.label); return }
        val key = track.key
        val like = key !in _liked.value
        _liked.update { if (like) it + key else it - key }
        scope.launch {
            locks.getValue(track.source).withLock {
                if (library.owner(track.source) != owner) return@launch
                runCatching {
                    when (track.source) {
                        Source.Netease -> {
                            val likedPid = account.profile.value?.userId?.let { uid ->
                                runCatching { library.likedPlaylist(uid)?.id }.getOrNull()
                            }
                            netease.likeSong(track.id, like, likedPid)
                        }
                        Source.QQ -> qq.editSong(track, like)
                        Source.Spotify -> spotify.likeTrack(track.id, like)
                        Source.AppleMusic -> apple.loveSong(track.id, like)
                        Source.YouTube -> youtube.likeSong(track.id, like)
                        Source.Kugou, Source.Bilibili, Source.Qishui, Source.Local -> Unit
                    }
                }.onSuccess {
                    if (owner != library.owner(track.source)) return@launch
                    cache.changeLikes(owner, mapOf(key to like))
                    _liked.update { if (like) it + key else it - key }
                    library.updateLikedTracks(track, like)
                    recommend.recordExplicitFeedback(track, if (like) BehaviorType.ExplicitLike else BehaviorType.ExplicitUnlike)
                }.onFailure { e ->
                    _liked.update { if (like) it - key else it + key }
                    _error.value = e.message
                }
            }
        }
    }

    suspend fun unlike(track: Track) {
        if (!canLike(track.source)) return
        val owner = library.owner(track.source)
        if (owner.endsWith(":guest")) throw java.io.IOException(UiText.SignInTo(track.source.label))
        val key = track.key
        _liked.update { it - key }
        locks.getValue(track.source).withLock {
            if (library.owner(track.source) != owner) return
            try {
                when (track.source) {
                    Source.Netease -> {
                        val likedPid = account.profile.value?.userId?.let { uid ->
                            runCatching { library.likedPlaylist(uid)?.id }.getOrNull()
                        }
                        netease.likeSong(track.id, false, likedPid)
                    }
                    Source.QQ -> qq.editSong(track, false)
                    Source.Spotify -> spotify.likeTrack(track.id, false)
                    Source.AppleMusic -> apple.loveSong(track.id, false)
                    Source.YouTube -> youtube.likeSong(track.id, false)
                    Source.Kugou, Source.Bilibili, Source.Qishui, Source.Local -> Unit
                }
                if (owner != library.owner(track.source)) return
                cache.changeLikes(owner, mapOf(key to false))
                _liked.update { it - key }
                library.updateLikedTracks(track, false)
                recommend.recordExplicitFeedback(track, BehaviorType.ExplicitUnlike)
            } catch (e: Throwable) {
                _liked.update { it + key }
                throw e
            }
        }
    }

    fun clearError() { _error.value = null }
}
