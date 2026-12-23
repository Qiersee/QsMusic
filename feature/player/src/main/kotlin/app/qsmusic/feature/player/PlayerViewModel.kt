package app.qsmusic.feature.player

import app.qsmusic.core.model.UiText

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.artwork.MotionArtworkRepository
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.likes.LikeRepository
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.data.search.UnifiedSearch
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.PlaybackState
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.supportsCache
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Playback state and controls for the mini player and the now-playing card (activity-scoped). */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val player: PlayerController,
    private val lyrics: LyricsRepository,
    private val likes: LikeRepository,
    private val library: LibraryRepository,
    private val account: NeteaseAccount,
    private val spotifyApi: app.qsmusic.core.data.spotify.SpotifyApi,
    private val spotifyAuth: SpotifyAuth,
    private val settingsRepository: SettingsRepository,
    private val unifiedSearch: UnifiedSearch,
    private val saver: app.qsmusic.core.data.artwork.CoverSaver,
    private val motionArtwork: MotionArtworkRepository,
    private val appleMusic: app.qsmusic.core.data.applemusic.AppleMusicApi,
    youtubeStreams: app.qsmusic.core.data.youtube.YouTubeStreams,
    private val youtubeMusic: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val catalog: app.qsmusic.core.data.player.AudioCatalog,
    val alignment: app.qsmusic.core.data.alignment.LyricAlignment,
    private val offlineCache: app.qsmusic.core.data.offline.OfflineCache,
) : ViewModel() {
    internal val youtubeModes = youtubeStreams.modes
    val state: StateFlow<PlaybackState> = player.state
    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val sessionQuality: StateFlow<AudioQuality?> = settingsRepository.sessionQuality
    val sleepTimer: StateFlow<Int?> = player.sleepTimer
    val liked: StateFlow<Set<String>> = likes.liked
    /** 按音源 + 歌曲 ID 持久化的歌词时间偏移表（ms）。 */
    val lyricOffsets: StateFlow<Map<String, Long>> = lyrics.offsets
    /** 按曲目持久化的手动歌词源选择。 */
    val lyricProviders: StateFlow<Map<String, LyricsRepository.LyricProvider>> = lyrics.preferredProviders
    val customLyricsVersion: StateFlow<Int> = lyrics.customVersion

    fun adjustLyricOffset(trackKey: String, deltaMs: Long) = lyrics.adjustOffset(trackKey, deltaMs)
    fun resetLyricOffset(trackKey: String) = lyrics.resetOffset(trackKey)
    fun setLyricProvider(trackKey: String, provider: LyricsRepository.LyricProvider) = lyrics.setProvider(trackKey, provider)
    fun hasCustomLyrics(trackKey: String): Boolean = lyrics.hasCustomLyrics(trackKey)
    fun getCustomLrcText(trackKey: String): String = lyrics.getCustomLrcText(trackKey)
    suspend fun searchLyricsCandidates(query: String): List<LyricsRepository.LyricSearchCandidate> =
        runCatching { lyrics.searchCandidates(query) }.getOrDefault(emptyList())

    fun applyLyricCandidate(trackKey: String, candidate: LyricsRepository.LyricSearchCandidate) {
        viewModelScope.launch {
            val res = runCatching { lyrics.applyCandidate(trackKey, candidate) }.getOrDefault(Lyrics.Empty)
            _message.value = if (res.lines.isNotEmpty()) "已应用歌词" else "该候选暂无可用歌词"
        }
    }

    fun saveCustomLrc(trackKey: String, rawLrc: String) {
        viewModelScope.launch {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                lyrics.saveCustomLrc(trackKey, rawLrc)
            }
            _message.value = if (res.lines.isNotEmpty()) "已保存自定义歌词" else "歌词内容为空或无法解析"
        }
    }

    fun importTimedLyrics(trackKey: String, uri: android.net.Uri, saved: String, invalid: String) {
        viewModelScope.launch {
            val ok = try {
                lyrics.importTimed(trackKey, uri)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { false }
            _message.value = if (ok) saved else invalid
        }
    }

    fun clearCustomLyrics(trackKey: String) {
        lyrics.clearCustomLyrics(trackKey)
        _message.value = "已恢复自动匹配歌词"
    }

    fun hasMoreBiliParts(): Boolean = player.hasMoreBiliParts()
    fun skipRemainingBiliParts() {
        player.skipRemainingBiliParts()
        _message.value = "已跳过本视频剩余分 P"
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setKeepScreenOn(enabled) }
    }

    fun setLyricEffects(value: Boolean) = viewModelScope.launch { settingsRepository.setLyricEffects(value) }
    fun setLyricSweep(value: Boolean) = viewModelScope.launch { settingsRepository.setLyricSweep(value) }
    fun setLyricRebound(value: Boolean) = viewModelScope.launch { settingsRepository.setLyricRebound(value) }

    fun setDesktopLyrics(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDesktopLyrics(enabled) }
    }
    fun availableLyricProviders(): List<LyricsRepository.LyricProvider> {
        val cfg = settings.value
        return buildList {
            add(LyricsRepository.LyricProvider.Auto)
            if (cfg.isFeatureEnabled(Source.Netease, app.qsmusic.core.model.PlatformFeature.Lyrics)) add(LyricsRepository.LyricProvider.Netease)
            if (cfg.isFeatureEnabled(Source.QQ, app.qsmusic.core.model.PlatformFeature.Lyrics)) add(LyricsRepository.LyricProvider.QQ)
            if (cfg.isFeatureEnabled(Source.Kugou, app.qsmusic.core.model.PlatformFeature.Lyrics)) add(LyricsRepository.LyricProvider.Kugou)
            add(LyricsRepository.LyricProvider.Lrclib)
        }
    }

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        likes.observe()
        player.connect()
        viewModelScope.launch {
            account.profile.collect { p -> if (p != null) runCatching { library.allPlaylists(p.userId) } }
        }
        viewModelScope.launch {
            spotifyAuth.loggedIn.collect { ok -> if (ok) runCatching { library.allPlaylists(account.profile.value?.userId) } }
        }
        viewModelScope.launch { likes.error.collect { e -> if (e != null) { _message.value = UiText.CouldnTSaveFavorite() + ": " + e; likes.clearError() } } }
    }

    suspend fun lyricsFor(track: Track): Lyrics =
        alignment.show(track, customEditedAt = lyrics.customEditTime(track.key)) {
            try {
                lyrics.lyricsFor(track)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) { Lyrics.Empty }
        }

    /** Apple Music 动态封面（没有就是 null）。 */
    suspend fun motionArtFor(track: Track): MotionArtworkRepository.MotionArt? = motionArtwork.find(track)

    suspend fun catalogTrack(t: Track): Track {
        if (t.source == Source.Spotify) return spotifyApi.trackDetails(t)
        if (t.source != Source.AppleMusic || (t.albumId != null && t.artists.any { it.id.isNotBlank() })) return t
        return runCatching { appleMusic.details(t.id) }.getOrNull() ?: t
    }
    // 边听边存 / 立即缓存。
    val cacheProgress: StateFlow<Map<String, Float>> = offlineCache.caching
    val cacheVersion: StateFlow<Int> = offlineCache.version
    fun canCache(t: Track) = t.source.supportsCache
    fun cachedQuality(t: Track): AudioQuality? = offlineCache.cachedQuality(t.source, t.id)
    fun cacheNow(t: Track) {
        if (offlineCache.cacheNow(t)) _message.value = UiText.CachingSong()
    }
    fun removeFromCache(t: Track) {
        offlineCache.removeFromCache(t)
        _message.value = UiText.RemovedFromCache()
    }

    fun saveCover(t: Track) {
        viewModelScope.launch {
            _message.value = runCatching { saver.save(t.source, t.album.ifBlank { t.title }, t.coverUrl ?: error(UiText.NoAlbumCover())) }
                .getOrElse { UiText.CouldnTSaveCover() }
        }
    }

    fun togglePlayPause() = player.togglePlayPause()
    fun next() = player.next()
    fun previous() = player.previous()
    fun seekTo(positionMs: Long) = player.seekTo(positionMs)
    fun playAt(index: Int) = player.playAt(index)
    fun removeAt(index: Int) = player.removeAt(index)
    fun move(from: Int, to: Int) = player.move(from, to)
    fun toggleShuffle() = player.toggleShuffle()
    fun cycleRepeat() = player.cycleRepeat()
    private var queueJob: kotlinx.coroutines.Job? = null
    fun normalMode(shuffle: Boolean, repeat: app.qsmusic.core.model.RepeatMode) {
        queueJob?.cancel()
        player.normalMode(shuffle, repeat)
    }
    fun toggleHeartMode() {
        queueJob?.cancel()
        player.toggleHeartMode { _message.value = it }
    }
    fun platformQueue() {
        if (queueJob?.isActive == true) {
            queueJob?.cancel()
            _message.value = UiText.LoadingCanceled()
            return
        }
        if (state.value.context?.kind == PlayContextKind.PlatformQueue) {
            normalMode(false, app.qsmusic.core.model.RepeatMode.Off)
            _message.value = UiText.ServiceMixOff()
            return
        }
        queueJob = viewModelScope.launch {
            val cfg = settingsRepository.currentSettings()
            val seed = state.value.track
            val sources = cfg.playbackPriority.filter { it in player.allowedPlaybackSources() && (cfg.pinnedSources.isEmpty() || it in cfg.pinnedSources) }
            _message.value = UiText.LoadingQueuesAndPlaylists()
            val tracks = runCatching { library.platformQueue(sources, seed) }.getOrDefault(emptyList())
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (state.value.track?.key != seed?.key || settings.value.pinnedSources != cfg.pinnedSources) return@launch
            if (tracks.isEmpty()) {
                _message.value = UiText.NoQueuesOrPlaylistsAvailable()
                return@launch
            }
            val label = tracks.map { it.source }.distinct().singleOrNull()?.label ?: UiText.MixedSources()
            player.playTracks(tracks, context = app.qsmusic.core.model.PlayContext(label, PlayContextKind.PlatformQueue))
            _message.value = UiText.ServiceMix() + " · " + label + " · " + UiText.SongCount(tracks.size)
        }
    }
    fun clearError() = player.clearError()

    // —— 音质切换与睡眠定时 ——
    fun effectiveQuality(s: AppSettings, override: AudioQuality?): AudioQuality =
        override ?: settingsRepository.effectiveQuality(s)

    suspend fun availableQuality(track: Track) = catalog.options(track)

    fun switchQuality(track: Track, quality: AudioQuality) {
        if (track.key != state.value.track?.key) return
        viewModelScope.launch {
            settingsRepository.rememberQualityForCurrentNetwork(quality)
            if (track.key == state.value.track?.key) player.reloadCurrentTrack()
        }
    }

    fun setSleepTimer(minutes: Int?) {
        player.setSleepTimer(minutes)
        _message.value = when (minutes) {
            null -> UiText.SleepTimerOff()
            0 -> UiText.PausingAfterThisSong()
            else -> UiText.PausingInMin(minutes)
        }
    }

    fun shareLyricsText(track: Track, lyrics: Lyrics?): String {
        val body = lyrics?.lines?.joinToString("\n") { l ->
            if (!l.translation.isNullOrBlank()) "${l.text}\n${l.translation}" else l.text
        }.orEmpty()
        return if (body.isBlank()) shareText(track) else "${track.title} - ${track.artistText}\n\n$body"
    }

    // —— 固定音源（可多选；多个时按默认播放优先级取第一个找得到的） ——
    fun togglePinnedSource(source: Source) = viewModelScope.launch {
        val cur = settings.value.pinnedSources
        settingsRepository.setPinnedSources(if (source in cur) cur - source else cur + source)
    }

    fun clearPinnedSources() = viewModelScope.launch { settingsRepository.setPinnedSources(emptySet()) }

    fun pinnableSources(): List<Source> = settings.value.playbackPriority.filter { it in player.allowedPlaybackSources() }

    // —— 4 平台换源 & 长按收藏同步 ——
    fun otherSourceOf(source: Source): Source = if (source == Source.Netease) Source.Spotify else Source.Netease

    fun otherSourcesOf(source: Source): List<Source> = Source.entries.filter { it != source && it != Source.Local }

    fun isSourceLoggedIn(source: Source): Boolean = when (source) {
        Source.Netease -> account.profile.value != null
        Source.Spotify -> spotifyAuth.loggedIn.value
        Source.AppleMusic -> appleMusic.loggedIn.value
        Source.YouTube -> youtubeMusic.loggedIn.value
        Source.QQ -> likes.qqLoggedIn
        Source.Kugou, Source.Bilibili, Source.Qishui, Source.Local -> true
    }

    fun switchLx(track: Track, entry: app.qsmusic.core.data.lx.LxEntry) {
        viewModelScope.launch {
            val match = if (entry.supports(track.source)) track else
                app.qsmusic.core.data.lx.LxSources.platforms.keys.filter(entry::supports)
                    .firstNotNullOfOrNull { findMatchingTrack(track, it) }
            if (match == null) _message.value = UiText.NoMatchOn(entry.name)
            else player.replaceCurrentTrack(match.copy(lxId = entry.id))
        }
    }

    fun switchSource(track: Track, target: Source = otherSourceOf(track.source)) {
        if (target == Source.Spotify && !spotifyAuth.loggedIn.value) {
            _message.value = UiText.SignInToInSettings("Spotify")
            return
        }
        if (target == Source.AppleMusic && !appleMusic.loggedIn.value) {
            _message.value = UiText.SignInToInSettings("Apple Music")
            return
        }
        viewModelScope.launch {
            val match = findMatchingTrack(track, target)
            if (match == null) {
                _message.value = UiText.NoMatchOn(target.label)
            } else {
                player.replaceCurrentTrack(match)
                _message.value = UiText.SwitchedTo(target.label)
            }
        }
    }

    fun syncLikeToOtherPlatform(track: Track) {
        val target = otherSourceOf(track.source)
        if (!isSourceLoggedIn(target)) {
            _message.value = UiText.SignInTo(target.label)
            return
        }
        viewModelScope.launch {
            val match = findMatchingTrack(track, target)
            if (match == null) {
                _message.value = UiText.NoMatchOn(target.label)
            } else {
                if (!likes.isLiked(match)) likes.toggle(match)
                _message.value = UiText.LikedOn(target.label)
            }
        }
    }

    fun syncToOtherPlaylist(track: Track, playlist: Playlist) {
        viewModelScope.launch {
            val match = if (track.source == playlist.source) track else findMatchingTrack(track, playlist.source)
            if (match == null) {
                _message.value = UiText.NoMatchOn(playlist.source.label)
            } else {
                runCatching { library.addToPlaylist(playlist.id, match) }
                    .onSuccess { _message.value = UiText.SyncedTo(playlist.name) }
                    .onFailure { _message.value = it.message ?: UiText.SyncFailed() }
            }
        }
    }

    private suspend fun findMatchingTrack(track: Track, target: Source): Track? {
        val q = "${track.title} ${track.artists.firstOrNull()?.name.orEmpty()}".trim()
        val result = runCatching { unifiedSearch.search(q) }.getOrNull() ?: return null
        return result.hits.flatMap { it.all }.firstOrNull { it.source == target }
    }

    // —— 双平台星标收藏与「…」菜单 ——
    fun toggleLike(track: Track) {
        when (track.source) {
            Source.Netease -> if (account.profile.value == null) { _message.value = UiText.SignInTo(UiText.NetEaseMusic()); return }
            Source.Spotify -> if (!spotifyAuth.loggedIn.value) { _message.value = UiText.SignInTo("Spotify"); return }
            Source.AppleMusic -> if (!appleMusic.loggedIn.value) { _message.value = UiText.SignInTo("Apple Music"); return }
            Source.YouTube -> if (!youtubeMusic.loggedIn.value) { _message.value = UiText.SignInTo("YouTube Music"); return }
            Source.QQ -> if (!isSourceLoggedIn(Source.QQ)) { _message.value = UiText.SignInTo(UiText.QqMusic()); return }
            Source.Kugou, Source.Bilibili, Source.Qishui, Source.Local -> { _message.value = UiText.HoldTheStarToLikeOnOther(); return }
        }
        likes.toggle(track)
    }

    // —— 长按星标，逐个平台收藏 / 取消收藏 ——

    /** 每个可收藏平台上对应的那首：不在 map 里 = 还在找，值为 null = 没找到。 */
    private val _likeTargets = MutableStateFlow<Map<Source, Track?>>(emptyMap())
    val readingLikes = likes.reading
    val likeTargets: StateFlow<Map<Source, Track?>> = _likeTargets.asStateFlow()
    val likeSources: List<Source> get() = likes.likeSources
    private var likeJob: kotlinx.coroutines.Job? = null

    fun prepareLikeTargets(track: Track) {
        likeJob?.cancel()
        _likeTargets.value = emptyMap()
        val others = likes.likeSources.filter { it != track.source && isSourceLoggedIn(it) }
        _likeTargets.value = likes.likeSources.filterNot(::isSourceLoggedIn).associateWith { null }
        likeJob = viewModelScope.launch {
            if (likes.canLike(track.source) && isSourceLoggedIn(track.source)) {
                launch {
                    if (track.source == Source.AppleMusic) likes.refreshApple(listOf(track.id))
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    _likeTargets.value = _likeTargets.value + (track.source to track)
                }
            }
            if (others.isEmpty()) return@launch
            val q = "${track.title} ${track.artists.firstOrNull()?.name.orEmpty()}".trim()
            val all = runCatching { unifiedSearch.search(q) }.getOrNull()?.hits?.flatMap { it.all }.orEmpty()
            fun norm(s: String) = s.lowercase().replace(Regex("""[\s\p{P}\p{S}]"""), "")
            val found = others.associateWith { src ->
                all.firstOrNull { it.source == src && norm(it.title) == norm(track.title) } ?: all.firstOrNull { it.source == src }
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            _likeTargets.value = _likeTargets.value + (found - Source.AppleMusic)
            if (Source.AppleMusic in found) {
                found[Source.AppleMusic]?.let { likes.refreshApple(listOf(it.id)) }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _likeTargets.value = _likeTargets.value + (Source.AppleMusic to found[Source.AppleMusic])
            }
        }
    }

    fun toggleLikeOn(source: Source) {
        val targets = _likeTargets.value
        if (source !in targets || source in readingLikes.value) return
        if (!isSourceLoggedIn(source)) { _message.value = UiText.SignInTo(source.label); return }
        val t = targets[source] ?: run { _message.value = UiText.NoMatchOn(source.label); return }
        likes.toggle(t)
    }

    /** 自己创建的同平台歌单 + 全部本地自定义歌单（本地歌单支持混排任意平台歌曲）。 */
    fun ownPlaylists(source: Source): List<Playlist> =
        library.cachedPlaylists().orEmpty().filter {
            !it.subscribed && !it.isLiked &&
                (it.source == source || app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(it.id))
        }

    /** 正在播放的歌单是自己创建的同平台歌单、平台喜欢歌单或本地自定义歌单，才能「从歌单中移除」。 */
    fun removablePlaylist(track: Track): Playlist? {
        val ctx = state.value.context ?: return null
        if (ctx.kind != PlayContextKind.Playlist && ctx.kind != PlayContextKind.Liked) return null
        val id = ctx.sourceId ?: return null
        return library.cachedPlaylist(id)?.takeIf {
            (it.isLiked && likes.canLike(it.source)) ||
                (!it.subscribed && !it.isLiked &&
                    (it.source == track.source || app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(it.id)))
        }
    }

    fun addToPlaylist(playlist: Playlist, track: Track) = edit(UiText.AddedTo(playlist.name)) { library.addToPlaylist(playlist.id, track) }

    fun removeFromPlaylist(playlist: Playlist, track: Track) = edit(UiText.RemovedFrom(playlist.name)) {
        if (playlist.isLiked) likes.unlike(track) else library.removeFromPlaylist(playlist.id, track)
    }

    fun enqueue(track: Track) { player.enqueue(listOf(track)); _message.value = UiText.AddedToQueue() }

    fun playNext(track: Track) { player.playNext(track); _message.value = UiText.PlayingNext() }

    fun consumeMessage() { _message.value = null }

    private fun edit(done: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }
                .onSuccess { _message.value = done }
                .onFailure { _message.value = it.message ?: UiText.ActionFailed() }
        }
    }

    fun shareText(track: Track): String = when (track.source) {
        Source.Netease -> "${track.title} - ${track.artistText} https://music.163.com/song?id=${track.id}"
        Source.Spotify -> "${track.title} - ${track.artistText} https://open.spotify.com/track/${track.id}"
        Source.Kugou -> "${track.title} - ${track.artistText}"
        Source.QQ -> "${track.title} - ${track.artistText} https://y.qq.com/n/ryqq/songDetail/${track.id}"
        Source.AppleMusic -> "${track.title} - ${track.artistText} https://music.apple.com/song/${track.id}"
        Source.YouTube -> "${track.title} - ${track.artistText} https://music.youtube.com/watch?v=${track.id}"
        Source.Bilibili -> "${track.title} - ${track.artistText} https://www.bilibili.com/video/${track.id.substringBefore('#')}"
        Source.Qishui -> "${track.title} - ${track.artistText} https://music.douyin.com/qishui/share/track?track_id=${track.id}"
        Source.Local -> "${track.title} - ${track.artistText}"
    }
}
