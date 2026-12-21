package app.qsmusic.feature.library

import app.qsmusic.core.model.UiText

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.model.LibraryLayout
import app.qsmusic.core.model.NeteaseProfile
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.data.lx.withLx
import app.qsmusic.core.recommend.DailyArchiveSummary
import app.qsmusic.core.recommend.RecommendationEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryFilter(private val titleKey: UiText, val source: Source? = null) {
    All(UiText.All),
    Netease(UiText.NetEase, Source.Netease),
    Spotify(UiText.Spotify, Source.Spotify),
    QQ(UiText.QqMusic, Source.QQ),
    Kugou(UiText.Kugou, Source.Kugou),
    Apple(UiText.AppleMusic, Source.AppleMusic),
    YouTube(UiText.YoutubeMusic, Source.YouTube),
    Bilibili(UiText.Bilibili, Source.Bilibili),
    Qishui(UiText.Qishui, Source.Qishui),
    Local(UiText.LocalMusic, Source.Local),
    Created(UiText.Created),
    Collected(UiText.Saved);

    val label: String get() = titleKey()
}

data class LibraryUiState(
    val profile: NeteaseProfile? = null,
    val spotifyLoggedIn: Boolean = false,
    val bilibiliLoggedIn: Boolean = false,
    val otherLoggedIn: Boolean = false,
    val recent: List<Track> = emptyList(),
    /** null while loading. */
    val playlists: List<Playlist>? = null,
    val error: String? = null,
    val layout: LibraryLayout = LibraryLayout.Grid,
    val filter: LibraryFilter = LibraryFilter.All,
    val reorderDraft: List<Playlist>? = null,
    val message: String? = null,
    val seaLibraryIds: Set<String> = emptySet(),
    val dailyArchives: List<DailyArchiveSummary> = emptyList(),
    val hiddenIds: Set<String> = emptySet(),
) {
    val anyLoggedIn: Boolean get() = profile != null || spotifyLoggedIn || otherLoggedIn

    val availableFilters: List<LibraryFilter>
        get() = buildList {
            add(LibraryFilter.All)
            val present = playlists.orEmpty().map { it.source }.toSet()
            val platforms = LibraryFilter.entries.filter { it.source != null && it.source in present }
            if (platforms.size > 1) addAll(platforms)
            add(LibraryFilter.Created)
            add(LibraryFilter.Collected)
        }

    val visible: List<Playlist>?
        get() = (reorderDraft ?: playlists)?.filter {
            if (it.id in hiddenIds) return@filter false
            if (reorderDraft != null) return@filter true
            when (filter) {
                LibraryFilter.All -> true
                LibraryFilter.Netease, LibraryFilter.Spotify, LibraryFilter.QQ, LibraryFilter.Kugou, LibraryFilter.Apple, LibraryFilter.YouTube, LibraryFilter.Bilibili, LibraryFilter.Qishui, LibraryFilter.Local -> it.source == filter.source
                LibraryFilter.Created -> !it.subscribed
                LibraryFilter.Collected -> it.subscribed
            }
        }
}

private data class Content(
    val profile: NeteaseProfile? = null,
    val spotifyLoggedIn: Boolean = false,
    val bilibiliLoggedIn: Boolean = false,
    val otherLoggedIn: Boolean = false,
    val playlists: List<Playlist>? = null,
    val error: String? = null,
    val filter: LibraryFilter = LibraryFilter.All,
    val reorderDraft: List<Playlist>? = null,
    val message: String? = null,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    account: NeteaseAccount,
    spotifyAuth: SpotifyAuth,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    kugou: app.qsmusic.core.data.kugou.KugouApi,
    apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val localMusic: app.qsmusic.core.data.local.LocalMusicRepository,
    private val localPlaylists: app.qsmusic.core.data.local.LocalPlaylistStore,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val recommend: RecommendationEngine,
    private val player: PlayerController,
) : ViewModel() {
    private val content = MutableStateFlow(Content())
    private val archives = MutableStateFlow<List<DailyArchiveSummary>>(emptyList())

    var qqAvailable: Boolean = false
        private set
    val state: StateFlow<LibraryUiState> = combine(
        combine(content, settings.settings.map { it.libraryLayout to it.hiddenPlaylists.map { h -> h.id }.toSet() }, library.localHistory) { c, l, r -> Triple(c, l, r) },
        combine(recommend.seaLibraryIds, archives) { sea, arch -> sea to arch },
    ) { (c, lh, recent), (sea, arch) ->
        LibraryUiState(c.profile, c.spotifyLoggedIn, c.bilibiliLoggedIn, c.otherLoggedIn, recent, c.playlists, c.error, lh.first, c.filter, c.reorderDraft, c.message, sea, arch, lh.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        viewModelScope.launch {
            if (localMusic.hasPermission()) runCatching { localMusic.scan() }
        }
        viewModelScope.launch {
            combine(
                account.profile,
                spotifyAuth.loggedIn,
                settings.settings,
                combine(
                    combine(qq.profile, apple.loggedIn, youtube.loggedIn, kugou.profile) { q, a, y, k -> ((q != null) to (k != null)) to (a to y) },
                    combine(bilibili.profile, bilibili.selectedFavIds, localMusic.tracks, localPlaylists.version) { bp, favs, locals, lpVer ->
                        listOf(bp != null, favs, locals.size, lpVer)
                    },
                ) { other, bili -> other to bili },
            ) { p, s, cfg, (other, biliLocal) ->
                val (qk, ay) = other
                val (qOk, kOk) = qk
                qqAvailable = qq.isLoggedIn && cfg.isFeatureEnabled(Source.QQ, PlatformFeature.Library)
                val (aOk, yOk) = ay
                val bOk = biliLocal[0] as Boolean
                val bFavs = biliLocal[1] as Set<*>
                val localCount = biliLocal[2] as Int
                val lpVer = biliLocal[3] as Int
                val localOk = (localCount > 0 || localPlaylists.hasAny()) && cfg.isFeatureEnabled(Source.Local, PlatformFeature.Library)
                listOf(
                    if (cfg.isFeatureEnabled(Source.Netease, PlatformFeature.Library)) p else null,
                    s && cfg.isFeatureEnabled(Source.Spotify, PlatformFeature.Library),
                    bOk && cfg.isFeatureEnabled(Source.Bilibili, PlatformFeature.Library),
                    (kOk && cfg.isFeatureEnabled(Source.Kugou, PlatformFeature.Library)) ||
                        (qOk && cfg.isFeatureEnabled(Source.QQ, PlatformFeature.Library)) ||
                        (aOk && cfg.isFeatureEnabled(Source.AppleMusic, PlatformFeature.Library)) ||
                        (yOk && cfg.isFeatureEnabled(Source.YouTube, PlatformFeature.Library)) ||
                        (bOk && cfg.isFeatureEnabled(Source.Bilibili, PlatformFeature.Library)) ||
                        localOk,
                    if (bOk && cfg.isFeatureEnabled(Source.Bilibili, PlatformFeature.Library)) bFavs else emptySet<String>(),
                    if (localOk) localCount else 0,
                    lpVer,
                )
            }.distinctUntilChanged().collectLatest { tuple ->
                val profile = tuple[0] as NeteaseProfile?
                val spotifyOk = tuple[1] as Boolean
                val biliOk = tuple[2] as Boolean
                val otherOk = tuple[3] as Boolean
                val any = profile != null || spotifyOk || otherOk
                content.update {
                    it.copy(
                        profile = profile,
                        spotifyLoggedIn = spotifyOk,
                        bilibiliLoggedIn = biliOk,
                        otherLoggedIn = otherOk,
                        playlists = if (!any) null else library.cachedPlaylists(),
                        error = null,
                        filter = if (it.filter.source != null) LibraryFilter.All else it.filter,
                    )
                }
                if (any) load(profile?.userId, refresh = false)
            }
        }
        viewModelScope.launch {
            library.libraryVersion.drop(1).collect {
                library.cachedPlaylists()?.let { list -> content.update { it.copy(playlists = list) } }
            }
        }
        viewModelScope.launch {
            recommend.archivesVersion.collectLatest {
                archives.value = runCatching { recommend.listDailyPlatformArchives() }.getOrDefault(emptyList())
            }
        }
    }

    fun hide(playlist: Playlist) = viewModelScope.launch {
        settings.setPlaylistHidden(app.qsmusic.core.model.HiddenPlaylist(playlist.id, playlist.name, playlist.coverUrl), true)
    }

    fun playPlaylist(playlist: Playlist, shuffle: Boolean = false, queueOnly: Boolean = false) = viewModelScope.launch {
        val tracks = runCatching { library.playlistTracks(playlist.id, refresh = false) }.getOrNull().orEmpty()
        if (tracks.isEmpty()) { say(UiText.NoPlayableSongs()); return@launch }
        if (queueOnly) {
            player.enqueue(tracks)
            say(UiText.AddedToQueue())
            return@launch
        }
        val list = if (shuffle) tracks.shuffled() else tracks
        player.playTracks(list, 0, PlayContext(playlist.name, if (playlist.isLiked) PlayContextKind.Liked else PlayContextKind.Playlist, playlist.id))
    }

    fun toggleSeaLibrary(playlist: Playlist) = viewModelScope.launch {
        val added = recommend.toggleSeaLibraryPlaylist(playlist.id)
        say(if (added) UiText.AddedToLibraryMix() else UiText.RemovedFromLibraryMix())
    }

    private suspend fun load(userId: Long?, refresh: Boolean) {
        runCatching { library.allPlaylists(userId, refresh) }
            .onSuccess { list -> content.update { it.copy(playlists = list, error = null) } }
            .onFailure { e -> content.update { it.copy(error = e.message ?: UiText.CouldnTLoad()) } }
    }

    fun retry() {
        val c = content.value
        if (c.profile == null && !c.spotifyLoggedIn && !c.otherLoggedIn) return
        content.update { it.copy(error = null) }
        viewModelScope.launch { load(c.profile?.userId, refresh = true) }
    }

    fun scanLocalMusic() = viewModelScope.launch {
        val tracks = runCatching { localMusic.scan() }.getOrDefault(emptyList())
        if (tracks.isEmpty()) {
            say("未扫描到本地音乐")
        } else {
            say("已扫描 ${tracks.size} 首本地音乐")
            load(content.value.profile?.userId, refresh = true)
        }
    }

    fun setFilter(filter: LibraryFilter) = content.update { it.copy(filter = filter) }

    fun setLayout(layout: LibraryLayout) = viewModelScope.launch { settings.setLibraryLayout(layout) }

    fun createPlaylist(source: Source, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val p = content.value.profile
        viewModelScope.launch {
            runCatching { library.createPlaylist(source, trimmed, p?.nickname, p?.userId) }
                .onSuccess { say(UiText.CreatedPlaylist(it.name)) }
                .onFailure { e -> say(UiText.CouldnTCreatePlaylist() + ": " + e.message.orEmpty()) }
        }
    }

    fun setCover(playlist: Playlist, uri: Uri) = viewModelScope.launch {
        runCatching { library.setPlaylistCover(playlist, uri) }
            .onSuccess { say(UiText.CoverUpdated()) }
            .onFailure { e -> say(UiText.CouldnTUpdateCover() + ": " + e.message.orEmpty()) }
    }

    fun rename(playlist: Playlist, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == playlist.name) return
        viewModelScope.launch {
            runCatching { library.renamePlaylist(playlist, trimmed) }
                .onFailure { e -> say(UiText.CouldnTRename() + ": " + e.message.orEmpty()) }
        }
    }

    fun remove(playlist: Playlist) = viewModelScope.launch {
        runCatching { library.removePlaylist(playlist) }
            .onSuccess { say(if (playlist.subscribed) UiText.RemovedFromLibrary() else UiText.Deleted()) }
            .onFailure { e -> say(UiText.ActionFailed() + ": " + e.message.orEmpty()) }
    }

    fun startReorder() = content.update { c ->
        c.copy(reorderDraft = c.playlists?.filter { !it.isLiked }.orEmpty())
    }

    fun moveDraft(from: Int, to: Int) = content.update { c ->
        val list = c.reorderDraft?.toMutableList() ?: return@update c
        if (from !in list.indices || to !in list.indices || from == to) return@update c
        list.add(to, list.removeAt(from))
        c.copy(reorderDraft = list)
    }

    fun cancelReorder() = content.update { it.copy(reorderDraft = null) }

    fun saveReorder() {
        val draft = content.value.reorderDraft ?: return
        val newOrder = draft
        content.update { it.copy(reorderDraft = null) }
        viewModelScope.launch {
            runCatching { library.reorder(newOrder) }
                .onSuccess { say(UiText.OrderSaved()) }
                .onFailure { e -> say(UiText.OrderSavedLocallyNeteaseSyncFailed() + ": " + e.message.orEmpty()) }
        }
    }

    fun messageShown() = content.update { it.copy(message = null) }

    private fun say(text: String) = content.update { it.copy(message = text) }
}

data class PlaylistUiState(
    val playlist: Playlist? = null,
    /** null while loading (with no local cache yet). */
    val tracks: List<Track>? = null,
    val error: String? = null,
    val currentKey: String? = null,
    val message: String? = null,
)

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val library: LibraryRepository,
    private val likes: app.qsmusic.core.data.likes.LikeRepository,
    private val player: PlayerController,
) : ViewModel() {
    private val lxId: String? = savedStateHandle["lxId"]
    private val playlistId: String = checkNotNull(savedStateHandle[PLAYLIST_ID_ARG])
    private val content = MutableStateFlow(
        PlaylistUiState(
            playlist = library.cachedPlaylist(playlistId),
            tracks = library.cachedPlaylistTracks(playlistId),
        ),
    )

    val state: StateFlow<PlaylistUiState> = combine(content, player.state.map { it.track?.key }.distinctUntilChanged()) { c, key ->
        c.copy(currentKey = key)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), content.value)

    init {
        load()
        viewModelScope.launch {
            library.libraryVersion.drop(1).collect {
                library.cachedPlaylist(playlistId)?.let { p ->
                    content.update { it.copy(playlist = p, tracks = library.cachedPlaylistTracks(playlistId) ?: it.tracks) }
                }
            }
        }
    }

    private fun load() = viewModelScope.launch {
        library.storedPlaylistTracks(playlistId)?.let { cached -> content.update { it.copy(tracks = cached) } }
        runCatching { library.playlistTracks(playlistId, refresh = true) }
            .onSuccess { tracks -> content.update { it.copy(tracks = tracks, error = null) } }
            .onFailure { e ->
                if (content.value.tracks == null) content.update { it.copy(error = e.message ?: UiText.CouldnTLoad()) }
            }
    }

    fun retry() {
        content.update { it.copy(error = null) }
        load()
    }

    suspend fun resolve(track: Track) {
        if (track.source != Source.Spotify || (track.albumId != null && track.coverUrl != null && track.artists.any { it.id.isNotBlank() })) return
        kotlinx.coroutines.delay(160)
        val full = library.resolveSpotifyTrack(playlistId, track)
        if (full != track) content.update { c -> c.copy(tracks = c.tracks?.map { if (it.key == track.key) full else it }) }
    }

    private fun needsMatch(tracks: List<Track>): Boolean {
        val allowed = player.allowedPlaybackSources()
        return tracks.isNotEmpty() && tracks.none { it.source in allowed }
    }

    fun play(tracks: List<Track>, index: Int) {
        if (tracks.isEmpty()) return
        player.playTracks(tracks.withLx(lxId), index, ctx(), sourceOverride = tracks.getOrNull(index)?.source.takeIf { lxId != null }, matchUnplayable = lxId == null && needsMatch(tracks))
    }

    fun play(index: Int) {
        val tracks = content.value.tracks ?: return
        player.playTracks(tracks.withLx(lxId), index, ctx(), sourceOverride = tracks.getOrNull(index)?.source.takeIf { lxId != null }, matchUnplayable = lxId == null && needsMatch(tracks))
    }

    fun shuffle() {
        val tracks = content.value.tracks?.takeIf { it.isNotEmpty() } ?: return
        player.playTracks(tracks.shuffled().withLx(lxId), 0, ctx(), sourceOverride = tracks.firstOrNull()?.source.takeIf { lxId != null }, matchUnplayable = lxId == null && needsMatch(tracks))
    }

    fun playNext(track: Track) { player.playNext(if (lxId == null) track else track.copy(lxId = lxId)); content.update { it.copy(message = UiText.PlayingNext()) } }
    fun enqueue(track: Track) { player.enqueue(listOf(track).withLx(lxId)); content.update { it.copy(message = UiText.AddedToQueue()) } }
    fun messageShown() = content.update { it.copy(message = null) }

    fun canAddToLibrary(): Boolean = content.value.playlist?.let(library::canAddToLibrary) == true

    fun canRemoveTrack(): Boolean = content.value.playlist?.let {
        (it.isLiked && likes.canLike(it.source)) ||
            (!it.subscribed && !it.isLiked &&
                (it.source in setOf(Source.Netease, Source.Spotify, Source.QQ) || app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(it.id)))
    } == true

    fun removeTrack(track: Track) {
        val p = content.value.playlist ?: return
        viewModelScope.launch {
            runCatching {
                if (p.isLiked) likes.unlike(track) else library.removeFromPlaylist(p.id, track)
            }
                .onSuccess {
                    content.update { c -> c.copy(tracks = c.tracks?.filterNot { it.key == track.key }, message = "已从歌单移除") }
                }
                .onFailure { e -> content.update { it.copy(message = e.message ?: UiText.ActionFailed()) } }
        }
    }

    fun canRemovePlaylist(): Boolean {
        val p = content.value.playlist ?: return false
        if (app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(p.id)) return true
        return !p.isLiked && !p.id.startsWith("local:") && !canAddToLibrary()
    }

    fun removePlaylist(onRemoved: () -> Unit) {
        val p = content.value.playlist ?: return
        viewModelScope.launch {
            runCatching { library.removePlaylist(p) }
                .onSuccess { onRemoved() }
                .onFailure { e -> content.update { it.copy(message = e.message ?: UiText.ActionFailed()) } }
        }
    }

    fun addToLibrary() {
        val p = content.value.playlist ?: return
        viewModelScope.launch {
            runCatching { library.addPlaylistToLibrary(p) }
                .onSuccess { content.update { it.copy(message = UiText.AddedToLibrary()) } }
                .onFailure { e -> content.update { it.copy(message = e.message ?: UiText.ActionFailed()) } }
        }
    }

    private fun ctx() = content.value.playlist.let { p ->
        PlayContext(p?.name ?: UiText.Playlist(), if (p?.isLiked == true) PlayContextKind.Liked else PlayContextKind.Playlist, playlistId)
    }

    companion object {
        const val PLAYLIST_ID_ARG = "playlistId"
    }
}
