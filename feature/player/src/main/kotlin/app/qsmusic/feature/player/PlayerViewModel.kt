package app.qsmusic.feature.player

import app.qsmusic.core.model.SoundScenes
import app.qsmusic.core.model.PhoneNotices.Kind as NoticeKind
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
import app.qsmusic.core.data.search.sameSongAs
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
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerViewModel @Inject constructor(
    private val player: PlayerController,
    private val lyrics: LyricsRepository,
    private val likes: LikeRepository,
    private val library: LibraryRepository,
    private val account: NeteaseAccount,
    private val spotifyApi: app.qsmusic.core.data.spotify.SpotifyApi,
    private val spotifyAuth: SpotifyAuth,
    private val settingsRepository: SettingsRepository,
    private val songInfo: app.qsmusic.core.data.artist.SongInfoRepository,
    private val unifiedSearch: UnifiedSearch,
    private val playlistMatcher: app.qsmusic.core.data.search.TrackMatcher,
    private val saver: app.qsmusic.core.data.artwork.CoverSaver,
    private val motionArtwork: MotionArtworkRepository,
    private val appleMusic: app.qsmusic.core.data.applemusic.AppleMusicApi,
    youtubeStreams: app.qsmusic.core.data.youtube.YouTubeStreams,
    private val youtubeMusic: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val catalog: app.qsmusic.core.data.player.AudioCatalog,
    val alignment: app.qsmusic.core.data.alignment.LyricAlignment,
    val vocal: app.qsmusic.core.data.vocal.VocalSeparationManager,
    private val offlineCache: app.qsmusic.core.data.offline.OfflineCache,
) : ViewModel() {
    internal val youtubeModes = youtubeStreams.modes
    val state: StateFlow<PlaybackState> = player.state
    val vocalState: StateFlow<app.qsmusic.core.data.vocal.VocalSeparationState> = vocal.state
    fun toggleLyricConversion() {
        val target = settings.value.lyricScriptTarget.toggled()
        viewModelScope.launch { settingsRepository.setLyricScriptTarget(target) }
    }
    fun setTranslationVisible(visible: Boolean) {
        viewModelScope.launch { settingsRepository.setShowTranslation(visible) }
    }

    fun toggleVocal() = vocal.toggle()
    fun setVocalEnabled(enabled: Boolean) = vocal.setEnabled(enabled)
    fun setVocalLevel(level: Float) = vocal.setLevel(level)
    fun setAccompanimentLevel(level: Float) = vocal.setAccompanimentLevel(level)
    fun applyVocalPreset(preset: app.qsmusic.core.data.vocal.VocalPreset) = vocal.applyPreset(preset)
    fun setVocalPreferUltra(prefer: Boolean) = vocal.setPreferUltra(prefer)
    val vocalThreadChoices get() = vocal.threadChoices
    fun setVocalThreads(count: Int) = vocal.setThreads(count)
    fun previewScenes(value: SoundScenes?) = settingsRepository.previewScenes(value)
    fun saveScenes(value: SoundScenes) {
        viewModelScope.launch { settingsRepository.setScenes(value) }
    }

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val wifiNetwork = settingsRepository.wifiNetwork
    val sleepTimer: StateFlow<Int?> = player.sleepTimer
    val liked: StateFlow<Set<String>> = likes.liked
    val lyricOffsets: StateFlow<Map<String, Long>> = lyrics.offsets
    val lyricProviders: StateFlow<Map<String, LyricsRepository.LyricProvider>> = lyrics.preferredProviders
    val customLyricsVersion: StateFlow<Int> = lyrics.customVersion

    fun adjustLyricOffset(trackKey: String, deltaMs: Long) = lyrics.adjustOffset(trackKey, deltaMs)
    fun resetLyricOffset(trackKey: String) = lyrics.resetOffset(trackKey)
    fun setLyricProvider(trackKey: String, provider: LyricsRepository.LyricProvider) = lyrics.setProvider(trackKey, provider)
    fun hasCustomLyrics(trackKey: String): Boolean = lyrics.hasCustomLyrics(trackKey)
    fun getCustomLrcText(trackKey: String): String = lyrics.getCustomLrcText(trackKey)
    suspend fun searchLyricsCandidates(query: String): List<LyricsRepository.LyricSearchCandidate> =
        runCatching { lyrics.searchCandidates(query) }.getOrDefault(emptyList())

    suspend fun searchLyricsCandidatesWithStatus(query: String): app.qsmusic.core.data.lyrics.CandidateSearchResult =
        try {
            lyrics.searchCandidatesWithStatus(query)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            app.qsmusic.core.data.lyrics.CandidateSearchResult.Failed(app.qsmusic.core.data.classifyDataError(e))
        }

    suspend fun applyLyricCandidateWithResult(
        trackKey: String,
        candidate: LyricsRepository.LyricSearchCandidate,
    ): app.qsmusic.core.data.lyrics.LyricApplyResult = try {
        lyrics.applyCandidateWithResult(trackKey, candidate)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        app.qsmusic.core.data.lyrics.LyricApplyResult.Failed(app.qsmusic.core.data.classifyDataError(e, candidate.source))
    }

    suspend fun saveCustomLrcWithResult(
        trackKey: String,
        rawLrc: String,
    ): app.qsmusic.core.data.lyrics.LyricImportResult =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            lyrics.saveCustomLrcWithResult(trackKey, rawLrc)
        }

    suspend fun importTimedLyricsWithResult(
        trackKey: String,
        uri: android.net.Uri,
    ): app.qsmusic.core.data.lyrics.LyricImportResult = try {
        lyrics.importTimedWithResult(trackKey, uri)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        app.qsmusic.core.data.lyrics.LyricImportResult.UnreadableFile
    }

    fun restoreAutoLyrics(trackKey: String, message: String) {
        lyrics.clearCustomLyrics(trackKey)
        notifyUser(NoticeKind.Lyrics, message)
    }

    fun applyLyricCandidate(trackKey: String, candidate: LyricsRepository.LyricSearchCandidate) {
        viewModelScope.launch {
            val res = runCatching { lyrics.applyCandidate(trackKey, candidate) }.getOrDefault(Lyrics.Empty)
            notifyUser(NoticeKind.Lyrics, if (res.lines.isNotEmpty()) "已应用歌词" else "该候选暂无可用歌词")
        }
    }

    fun saveCustomLrc(trackKey: String, rawLrc: String) {
        viewModelScope.launch {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                lyrics.saveCustomLrc(trackKey, rawLrc)
            }
            notifyUser(NoticeKind.Lyrics, if (res.lines.isNotEmpty()) "已保存自定义歌词" else "歌词内容为空或无法解析")
        }
    }

    fun importTimedLyrics(trackKey: String, uri: android.net.Uri, saved: String, invalid: String) {
        viewModelScope.launch {
            val ok = try {
                lyrics.importTimed(trackKey, uri)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { false }
            notifyUser(NoticeKind.Lyrics, if (ok) saved else invalid)
        }
    }

    fun clearCustomLyrics(trackKey: String) {
        lyrics.clearCustomLyrics(trackKey)
        notifyUser(NoticeKind.Lyrics, "已恢复自动匹配歌词")
    }

    fun hasMoreBiliParts(): Boolean = player.hasMoreBiliParts()
    fun skipRemainingBiliParts() {
        player.skipRemainingBiliParts()
        notifyUser(NoticeKind.Skip, "已跳过本视频剩余分 P")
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

    data class PlayerMessage(val text: String, val kind: NoticeKind)
    private fun notifyUser(kind: NoticeKind, text: String) { _message.value = PlayerMessage(text, kind) }
    private val _message = MutableStateFlow<PlayerMessage?>(null)
    val message: StateFlow<PlayerMessage?> = _message.asStateFlow()

    init {
        likes.observe()
        player.connect()
        viewModelScope.launch { alignment.observePlayback(state, lyrics) }
        viewModelScope.launch {
            account.profile.collect { p -> if (p != null) runCatching { library.allPlaylists(p.userId) } }
        }
        viewModelScope.launch {
            spotifyAuth.loggedIn.collect { ok -> if (ok) runCatching { library.allPlaylists(account.profile.value?.userId) } }
        }
        viewModelScope.launch { likes.error.collect { e -> if (e != null) { notifyUser(NoticeKind.Error, UiText.CouldnTSaveFavorite() + ": " + e); likes.clearError() } } }
    }

    fun songInfo(track: Track, config: AppSettings) = songInfo.details(track, config)

    suspend fun fetchLyricsWithResult(track: Track): app.qsmusic.core.data.lyrics.LyricsFetchResult {
        var fetchOutcome: app.qsmusic.core.data.lyrics.LyricsFetchResult? = null
        val aligned = alignment.show(track, customEditedAt = lyrics.customEditTime(track.key)) {
            val res = try {
                lyrics.fetchLyrics(track)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                app.qsmusic.core.data.lyrics.LyricsFetchResult.Failed(
                    app.qsmusic.core.data.classifyDataError(e, track.source),
                    lyrics.preferredProviders.value[track.key] ?: LyricsRepository.LyricProvider.Auto,
                )
            }
            fetchOutcome = res
            (res as? app.qsmusic.core.data.lyrics.LyricsFetchResult.Found)?.lyrics ?: Lyrics.Empty
        }
        return when {
            aligned.lines.isNotEmpty() -> app.qsmusic.core.data.lyrics.LyricsFetchResult.Found(aligned)
            else -> fetchOutcome ?: app.qsmusic.core.data.lyrics.LyricsFetchResult.NotFound
        }
    }

    suspend fun lyricsFor(track: Track): Lyrics =
        (fetchLyricsWithResult(track) as? app.qsmusic.core.data.lyrics.LyricsFetchResult.Found)?.lyrics ?: Lyrics.Empty

    suspend fun motionArtFor(track: Track): MotionArtworkRepository.MotionArt? = motionArtwork.find(track)

    suspend fun catalogTrack(t: Track): Track {
        if (t.source == Source.Spotify) return spotifyApi.trackDetails(t)
        if (t.source != Source.AppleMusic || (t.albumId != null && t.artists.any { it.id.isNotBlank() })) return t
        return runCatching { appleMusic.details(t.id) }.getOrNull() ?: t
    }
    val cacheProgress: StateFlow<Map<String, Float>> = offlineCache.caching
    val cacheVersion: StateFlow<Int> = offlineCache.version
    fun canCache(t: Track) = t.source.supportsCache
    fun cachedAudio(t: Track) = offlineCache.cachedAudio(t.source, t.id)
    fun cacheNow(t: Track, failure: String) {
        if (offlineCache.cacheNow(t) { notifyUser(NoticeKind.Error, failure) }) {
            notifyUser(NoticeKind.Offline, UiText.CachingSong())
        } else if (t.key !in cacheProgress.value) notifyUser(NoticeKind.Error, failure)
    }
    fun removeFromCache(t: Track) {
        offlineCache.removeFromCache(t)
        notifyUser(NoticeKind.Offline, UiText.RemovedFromCache())
    }

    fun saveCover(t: Track) {
        viewModelScope.launch {
            notifyUser(NoticeKind.Download, runCatching { saver.save(t.source, t.album.ifBlank { t.title }, t.coverUrl ?: error(UiText.NoAlbumCover())) }
                .getOrElse { UiText.CouldnTSaveCover() })
        }
    }

    fun togglePlayPause() = player.togglePlayPause()
    fun next() = player.next()
    fun previous() = player.previous()
    fun seekTo(positionMs: Long) = player.seekTo(positionMs)
    fun playAt(index: Int) = player.playAt(index)
    fun removeAt(index: Int) = player.removeAt(index)
    fun move(from: Int, to: Int) = player.move(from, to)
    val queueVersion: StateFlow<Long> = player.queueVersion
    val canEditQueue: StateFlow<Boolean> = player.canEditQueue
    fun createQueueClearSnapshot(): app.qsmusic.core.data.player.QueueClearSnapshot? =
        player.createQueueClearSnapshot()
    fun clearOtherTracks(
        snapshot: app.qsmusic.core.data.player.QueueClearSnapshot,
        onOutcome: (app.qsmusic.core.data.player.QueueClearOutcome) -> Unit,
    ) {
        viewModelScope.launch {
            onOutcome(player.clearOtherTracks(snapshot))
        }
    }
    fun showMessage(text: String) {
        notifyUser(NoticeKind.Music, text)
    }
    fun toggleShuffle() = player.toggleShuffle()
    fun cycleRepeat() = player.cycleRepeat()
    private var queueJob: kotlinx.coroutines.Job? = null
    fun normalMode(shuffle: Boolean, repeat: app.qsmusic.core.model.RepeatMode) {
        queueJob?.cancel()
        player.normalMode(shuffle, repeat)
    }
    fun toggleHeartMode() {
        queueJob?.cancel()
        player.toggleHeartMode { notifyUser(NoticeKind.Favorite, it) }
    }
    fun platformQueue() {
        if (queueJob?.isActive == true) {
            queueJob?.cancel()
            notifyUser(NoticeKind.Playlist, UiText.LoadingCanceled())
            return
        }
        if (state.value.context?.kind == PlayContextKind.PlatformQueue) {
            normalMode(false, app.qsmusic.core.model.RepeatMode.Off)
            notifyUser(NoticeKind.Playlist, UiText.ServiceMixOff())
            return
        }
        queueJob = viewModelScope.launch {
            val cfg = settingsRepository.currentSettings()
            val seed = state.value.track
            val sources = cfg.playbackPriority.filter { it in player.allowedPlaybackSources() && (cfg.pinnedSources.isEmpty() || it in cfg.pinnedSources) }
            notifyUser(NoticeKind.Playlist, UiText.LoadingQueuesAndPlaylists())
            val tracks = runCatching { library.platformQueue(sources, seed) }.getOrDefault(emptyList())
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (state.value.track?.key != seed?.key || settings.value.pinnedSources != cfg.pinnedSources) return@launch
            if (tracks.isEmpty()) {
                notifyUser(NoticeKind.Playlist, UiText.NoQueuesOrPlaylistsAvailable())
                return@launch
            }
            val label = tracks.map { it.source }.distinct().singleOrNull()?.label ?: UiText.MixedSources()
            player.playTracks(tracks, context = app.qsmusic.core.model.PlayContext(label, PlayContextKind.PlatformQueue))
            notifyUser(NoticeKind.Playlist, UiText.ServiceMix() + " · " + label + " · " + UiText.SongCount(tracks.size))
        }
    }
    fun clearError() = player.clearError()
    fun retryFailedCurrentTrack(operationId: Long, trackKey: String): Boolean =
        player.retryFailedCurrentTrack(operationId, trackKey)
    fun dismissFailure(operationId: Long) = player.dismissFailure(operationId)
    fun consumeNotice(id: Long) = player.consumeNotice(id)

    fun effectiveQuality(s: AppSettings): AudioQuality =
        settingsRepository.effectiveQuality(s)

    suspend fun availableQuality(track: Track) = catalog.options(track)

    fun automaticQuality(s: AppSettings) = settingsRepository.automatic(s)

    fun switchQuality(track: Track, quality: AudioQuality?) {
        if (track.key != state.value.track?.key) return
        viewModelScope.launch {
            settingsRepository.rememberQualityForCurrentNetwork(quality)
            if (track.key == state.value.track?.key) player.switchStreamQuality(track.key)
        }
    }

    fun setSleepTimer(minutes: Int?) {
        player.setSleepTimer(minutes)
        notifyUser(NoticeKind.Settings, when (minutes) {
            null -> UiText.SleepTimerOff()
            0 -> UiText.PausingAfterThisSong()
            else -> UiText.PausingInMin(minutes)
        })
    }

    fun shareLyricsText(track: Track, lyrics: Lyrics?): String {
        val body = lyrics?.lines?.joinToString("\n") { l ->
            if (!l.translation.isNullOrBlank()) "${l.text}\n${l.translation}" else l.text
        }.orEmpty()
        return if (body.isBlank()) shareText(track) else "${track.title} - ${track.artistText}\n\n$body"
    }

    fun togglePinnedSource(source: Source) = viewModelScope.launch {
        val cur = settings.value.pinnedSources
        settingsRepository.setPinnedSources(if (source in cur) cur - source else cur + source)
    }

    fun clearPinnedSources() = viewModelScope.launch { settingsRepository.setPinnedSources(emptySet()) }

    fun pinnableSources(): List<Source> = settings.value.playbackPriority.filter { it in player.allowedPlaybackSources() }

    fun otherSourceOf(source: Source): Source = if (source == Source.Netease) Source.Spotify else Source.Netease

    fun otherSourcesOf(source: Source): List<Source> = Source.entries.filter { it != source && it != Source.Local }

    fun isSourceLoggedIn(source: Source): Boolean = when (source) {
        Source.Netease -> account.profile.value != null
        Source.Spotify -> spotifyAuth.loggedIn.value
        Source.AppleMusic -> appleMusic.loggedIn.value
        Source.YouTube -> youtubeMusic.loggedIn.value
        Source.QQ -> likes.qqLoggedIn
        Source.Kugou, Source.Bilibili, Source.Qishui -> likes.loggedIn(source)
        Source.Local -> true
    }

    fun switchLx(track: Track, entry: app.qsmusic.core.data.lx.LxEntry) {
        viewModelScope.launch {
            val match = if (entry.supports(track.source)) track else
                app.qsmusic.core.data.lx.LxSources.platforms.keys.filter(entry::supports)
                    .firstNotNullOfOrNull { findMatchingTrack(track, it) }
            if (match == null) notifyUser(NoticeKind.Error, UiText.NoMatchOn(entry.name))
            else player.replaceCurrentTrack(match.copy(lxId = entry.id))
        }
    }

    fun switchSource(track: Track, target: Source = otherSourceOf(track.source)) {
        if (target == Source.Spotify && !spotifyAuth.loggedIn.value) {
            notifyUser(NoticeKind.Account, UiText.SignInToInSettings("Spotify"))
            return
        }
        if (target == Source.AppleMusic && !appleMusic.loggedIn.value) {
            notifyUser(NoticeKind.Account, UiText.SignInToInSettings("Apple Music"))
            return
        }
        viewModelScope.launch {
            val match = findMatchingTrack(track, target)
            if (match == null) {
                notifyUser(NoticeKind.Error, UiText.NoMatchOn(target.label))
            } else {
                player.replaceCurrentTrack(match)
                notifyUser(NoticeKind.Music, UiText.SwitchedTo(target.label))
            }
        }
    }

    fun syncLikeToOtherPlatform(track: Track) {
        val target = otherSourceOf(track.source)
        if (!isSourceLoggedIn(target)) {
            notifyUser(NoticeKind.Account, UiText.SignInTo(target.label))
            return
        }
        viewModelScope.launch {
            val match = findMatchingTrack(track, target)
            if (match == null) {
                notifyUser(NoticeKind.Error, UiText.NoMatchOn(target.label))
            } else {
                if (!likes.isLiked(match)) likes.toggle(match)
                notifyUser(NoticeKind.Favorite, UiText.LikedOn(target.label))
            }
        }
    }

    private suspend fun findMatchingTrack(track: Track, target: Source): Track? {
        val q = "${track.title} ${track.artists.firstOrNull()?.name.orEmpty()}".trim()
        val result = runCatching { unifiedSearch.search(q) }.getOrNull() ?: return null
        return result.hits.flatMap { it.all }.firstOrNull { it.source == target }
    }

    fun isLiked(track: Track, saved: Set<String>) = likes.isLiked(track, saved)

    fun toggleLike(track: Track) {
        when (track.source) {
            Source.Netease -> if (account.profile.value == null) { notifyUser(NoticeKind.Account, UiText.SignInTo(UiText.NetEaseMusic())); return }
            Source.Spotify -> if (!spotifyAuth.loggedIn.value) { notifyUser(NoticeKind.Account, UiText.SignInTo("Spotify")); return }
            Source.AppleMusic -> if (!appleMusic.loggedIn.value) { notifyUser(NoticeKind.Account, UiText.SignInTo("Apple Music")); return }
            Source.YouTube -> if (!youtubeMusic.loggedIn.value) { notifyUser(NoticeKind.Account, UiText.SignInTo("YouTube Music")); return }
            Source.QQ -> if (!isSourceLoggedIn(Source.QQ)) { notifyUser(NoticeKind.Account, UiText.SignInTo(UiText.QqMusic())); return }
            Source.Kugou, Source.Bilibili -> if (!isSourceLoggedIn(track.source)) { notifyUser(NoticeKind.Account, UiText.SignInTo(track.source.label)); return }
            Source.Qishui, Source.Local -> { notifyUser(NoticeKind.Favorite, UiText.HoldTheStarToLikeOnOther()); return }
        }
        likes.toggle(track)
    }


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
            val found = others.associateWith { src ->
                all.firstOrNull { it.source == src && it.sameSongAs(track, 6_000) }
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
        if (!isSourceLoggedIn(source)) { notifyUser(NoticeKind.Account, UiText.SignInTo(source.label)); return }
        val t = targets[source] ?: run { notifyUser(NoticeKind.Error, UiText.NoMatchOn(source.label)); return }
        likes.toggle(t)
    }

    fun playlistDestinations(): List<Playlist> {
        val prefs = settings.value
        val enabled = Source.entries.filterTo(mutableSetOf()) { source ->
            source == Source.Local || (prefs.isFeatureEnabled(source, app.qsmusic.core.model.PlatformFeature.Library)
                && isSourceLoggedIn(source))
        }
        return library.cachedPlaylists().orEmpty()
            .filter { it.source in enabled && it.isWritableDestination() && (!it.acceptsTracks || library.ownsCurrentList(it)) }
            .distinctBy { it.source to it.id }
    }

    fun removablePlaylist(track: Track): Playlist? {
        val ctx = state.value.context ?: return null
        if (ctx.kind != PlayContextKind.Playlist && ctx.kind != PlayContextKind.Liked) return null
        val id = ctx.sourceId ?: return null
        return library.cachedPlaylist(id)?.takeIf {
            (it.isLiked && likes.canLike(it.source)) ||
                (it.isWritableDestination() && it.source !in setOf(Source.AppleMusic, Source.YouTube) &&
                    (it.source == track.source || app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(it.id)))
        }
    }

    fun addToPlaylist(playlist: Playlist, track: Track) {
        viewModelScope.launch {
            val owner = likes.accountKey(playlist.source)
            val match = if (playlist.source == Source.Local || playlist.source == track.source) track
                else playlistMatcher.find(track, listOf(playlist.source))?.takeIf { it.source == playlist.source }
            if (match == null) {
                notifyUser(NoticeKind.Error, UiText.NoMatchOn(playlist.source.label))
                return@launch
            }
            // A lookup can outlive a sign-out, removal or library refresh.
            val target = playlistDestinations().firstOrNull { it.source == playlist.source && it.id == playlist.id }
            if (target == null || owner != likes.accountKey(playlist.source)) {
                notifyUser(NoticeKind.Error, UiText.ActionFailed())
                return@launch
            }
            try {
                library.addToPlaylist(target.id, match)
                notifyUser(NoticeKind.Playlist, UiText.AddedTo(target.name))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notifyUser(NoticeKind.Error, UiText.ActionFailed())
            }
        }
    }

    fun removeFromPlaylist(playlist: Playlist, track: Track) = edit(UiText.RemovedFrom(playlist.name)) {
        if (playlist.isLiked) likes.unlike(track) else library.removeFromPlaylist(playlist.id, track)
    }

    val previousQueues get() = player.previousQueues

    fun restoreQueue(id: String, version: Long, unavailable: String) {
        player.restoreQueue(id, version) { notifyUser(NoticeKind.Error, unavailable) }
    }

    fun enqueue(track: Track) { player.enqueue(listOf(track)); notifyUser(NoticeKind.Playlist, UiText.AddedToQueue()) }

    fun playNext(track: Track) { player.playNext(track); notifyUser(NoticeKind.Music, UiText.PlayingNext()) }

    fun consumeMessage() { _message.value = null }

    private fun edit(done: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }
                .onSuccess { notifyUser(NoticeKind.Done, done) }
                .onFailure { notifyUser(NoticeKind.Error, it.message ?: UiText.ActionFailed()) }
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
