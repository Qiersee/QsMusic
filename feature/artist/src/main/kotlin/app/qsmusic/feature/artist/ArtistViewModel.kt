package app.qsmusic.feature.artist

import app.qsmusic.core.model.UiText

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.artist.ArtistRepository
import app.qsmusic.core.data.artwork.MotionArtworkRepository
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.ArtistSongOrder
import app.qsmusic.core.model.Track
import app.qsmusic.core.data.lx.withLx
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ArtistUiState(
    val profile: ArtistProfile? = null,
    val order: ArtistSongOrder = ArtistSongOrder.Hot,
    /** null until the first page arrives. */
    val tracks: List<Track>? = null,
    val total: Int = 0,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val errorDetail: app.qsmusic.core.model.DiagnosticDetail? = null,
    val currentKey: String? = null,
)

/**
 * The full catalogue of one artist (QsMusic pain point: Spotify only lists the top 10).
 * Songs arrive 100 at a time; the list asks for the next page when it scrolls to the end.
 */
@HiltViewModel
class ArtistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val artists: ArtistRepository,
    private val player: PlayerController,
) : ViewModel() {
    private val lxId: String? = savedStateHandle["lxId"]
    private val artistId: String = checkNotNull(savedStateHandle[ARTIST_ID_ARG])
    private val content = MutableStateFlow(ArtistUiState(profile = artists.cachedProfile(artistId)))
    private var pageJob: Job? = null
    private var nextOffset = 0

    val state: StateFlow<ArtistUiState> = combine(content, player.state.map { it.track?.key }.distinctUntilChanged()) { c, key -> c.copy(currentKey = key) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), content.value)

    init {
        viewModelScope.launch {
            runCatching { artists.profile(artistId) }.onSuccess { p -> content.update { it.copy(profile = p) } }
        }
        loadPage(reset = true)
    }

    fun setOrder(order: ArtistSongOrder) {
        if (order == content.value.order) return
        content.update { it.copy(order = order, tracks = null, total = 0, hasMore = false, error = null, errorDetail = null) }
        loadPage(reset = true)
    }

    fun loadMore() {
        val s = content.value
        if (!s.hasMore || s.loadingMore || s.tracks == null || s.errorDetail != null) return
        loadPage(reset = false)
    }

    fun retry() = loadPage(reset = content.value.tracks == null)

    private fun loadPage(reset: Boolean) {
        if (!reset && pageJob?.isActive == true) return
        if (reset) pageJob?.cancel()
        val order = content.value.order
        val offset = if (reset) 0 else nextOffset
        content.update { it.copy(loadingMore = true, error = null, errorDetail = null) }
        pageJob = viewModelScope.launch {
            runCatching { artists.songs(artistId, order, offset) }
                .also { coroutineContext.ensureActive() }
                .onSuccess { page ->
                    // The provider counts rows, including duplicates across adjacent pages.
                    nextOffset = offset + page.tracks.size
                    content.update { s ->
                        if (s.order != order) return@update s
                        val merged = (if (reset) emptyList() else s.tracks.orEmpty()) + page.tracks
                        // The same song can show up on two pages when the ranking shifts; keep the first.
                        s.copy(tracks = merged.distinctBy { it.key }, total = page.total, hasMore = page.hasMore && page.tracks.isNotEmpty(), loadingMore = false)
                    }
                }
                .onFailure { e ->
                    val detail = app.qsmusic.core.data.classifyDataError(e, artists.source(artistId))
                    content.update { it.copy(loadingMore = false, error = UiText.CouldnTLoad(), errorDetail = detail) }
                }
        }
    }

    private fun ctx() = PlayContext(content.value.profile?.name ?: UiText.Artists(), PlayContextKind.Artist)

    fun play(index: Int) = content.value.tracks?.let {
        player.playTracks(it.withLx(lxId), index, ctx(), sourceOverride = it.getOrNull(index)?.source ?: artists.source(artistId))
    }

    fun shuffle() = content.value.tracks?.takeIf { it.isNotEmpty() }?.let {
        player.playTracks(it.shuffled().withLx(lxId), 0, ctx(), sourceOverride = artists.source(artistId))
    }

    companion object { const val ARTIST_ID_ARG = "artistId" }
}

data class ArtistOverviewState(
    val profile: ArtistProfile? = null,
    val topSongs: List<Track>? = null,
    val albums: List<Album>? = null,
    val error: String? = null,
    val errorDetail: app.qsmusic.core.model.DiagnosticDetail? = null,
    val currentKey: String? = null,
    val followed: Boolean? = null,
    val message: String? = null,
    val artistArt: MotionArtworkRepository.ArtistArt? = null,
    val animatedArtwork: Boolean = true,
) {
    val latest: Album? get() = albums?.maxByOrNull { it.publishTime }?.takeIf { it.publishTime > 0 }
    val fullAlbums: List<Album> get() = albums.orEmpty().filterNot { it.isSingleOrEp }.sortedByDescending { it.publishTime }
    val singles: List<Album> get() = albums.orEmpty().filter { it.isSingleOrEp }.sortedByDescending { it.publishTime }

    fun caption(track: Track): String {
        val year = albums?.firstOrNull { it.id == track.albumId }?.publishTime?.takeIf { it > 0 }?.let { UiText.Year(releaseYearOf(it)) }
        return listOfNotNull(track.album.takeIf { it.isNotBlank() }, year).joinToString(" · ")
    }
}

@HiltViewModel
class ArtistOverviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val artists: ArtistRepository,
    private val player: PlayerController,
    private val motionArtwork: MotionArtworkRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val lxId: String? = savedStateHandle["lxId"]
    private val artistId: String = checkNotNull(savedStateHandle[ArtistViewModel.ARTIST_ID_ARG])
    private val content = MutableStateFlow(ArtistOverviewState(profile = artists.cachedProfile(artistId)))
    private var artLoadedFor: String? = null

    val state: StateFlow<ArtistOverviewState> = combine(
        content,
        player.state.map { it.track?.key }.distinctUntilChanged(),
        settings.settings.map { it.animatedArtwork }.distinctUntilChanged(),
    ) { c, key, animated -> c.copy(currentKey = key, animatedArtwork = animated) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), content.value)

    init {
        content.value.profile?.name?.let(::loadArtistArt)
        load()
    }

    private fun load() {
        viewModelScope.launch {
            runCatching { artists.profile(artistId) }.onSuccess { p ->
                content.update { it.copy(profile = p) }
                loadArtistArt(p.name)
            }
        }
        viewModelScope.launch {
            runCatching { artists.songs(artistId, ArtistSongOrder.Hot, 0) }
                .onSuccess { page -> content.update { it.copy(topSongs = page.tracks.distinctBy { song -> song.key }.take(20), error = null, errorDetail = null) } }
                .onFailure { e ->
                    val detail = app.qsmusic.core.data.classifyDataError(e, artists.source(artistId))
                    content.update { cur ->
                        cur.copy(
                            topSongs = cur.topSongs ?: emptyList(),
                            error = UiText.CouldnTLoad(),
                            errorDetail = detail,
                        )
                    }
                }
        }
        viewModelScope.launch {
            runCatching { artists.albums(artistId) }
                .onSuccess { list -> content.update { it.copy(albums = list.distinctBy { album -> album.id }) } }
                .onFailure { content.update { it.copy(albums = emptyList()) } }
        }
        viewModelScope.launch {
            if (artists.writable(artistId)) runCatching { artists.followed(artistId) }.onSuccess { f -> content.update { it.copy(followed = f) } }
        }
    }

    private fun loadArtistArt(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank() || artLoadedFor == trimmed) return
        artLoadedFor = trimmed
        val appleId = artistId.takeIf { it.startsWith("am:") }?.removePrefix("am:")
        viewModelScope.launch {
            runCatching { motionArtwork.findArtist(trimmed, appleArtistId = appleId) }
                .onSuccess { art -> if (art != null) content.update { it.copy(artistArt = art) } }
        }
    }

    fun retry() {
        content.update { it.copy(error = null, errorDetail = null, topSongs = null) }
        load()
    }

    private fun ctx() = PlayContext(content.value.profile?.name ?: UiText.Artists(), PlayContextKind.Artist)

    fun playTop(index: Int) = content.value.topSongs?.let {
        player.playTracks(it.withLx(lxId), index, ctx(), sourceOverride = it.getOrNull(index)?.source ?: artists.source(artistId))
    }

    fun shuffleTop() = content.value.topSongs?.takeIf { it.isNotEmpty() }?.let {
        player.playTracks(it.shuffled().withLx(lxId), 0, ctx(), sourceOverride = artists.source(artistId))
    }

    fun playNext(track: Track) { player.playNext(if (lxId == null) track else track.copy(lxId = lxId)); content.update { it.copy(message = UiText.PlayingNext()) } }

    fun enqueue(track: Track) { player.enqueue(listOf(track).withLx(lxId)); content.update { it.copy(message = UiText.AddedToQueue()) } }

    fun switchTargets(): List<app.qsmusic.core.model.Source> {
        val here = artists.source(artistId)
        return artists.infoSources() - here
    }

    fun switchSource(target: app.qsmusic.core.model.Source, open: (String) -> Unit) {
        val name = content.value.profile?.name ?: return
        viewModelScope.launch {
            runCatching { artists.findArtistOn(target, name) }
                .onSuccess { id -> if (id != null) open(id) else content.update { it.copy(message = UiText.ArtistNotFoundOn(target.label)) } }
                .onFailure { e -> content.update { it.copy(message = UiText.CouldnTSwitchSource() + ": " + (e.message ?: UiText.NetworkError())) } }
        }
    }

    fun toggleFollow() {
        val now = content.value.followed ?: false
        content.update { it.copy(followed = !now) }
        viewModelScope.launch {
            runCatching { artists.setFollowed(artistId, !now) }
                .onSuccess { content.update { it.copy(message = if (!now) UiText.ArtistSaved() else UiText.RemovedFromFavorites()) } }
                .onFailure { e -> content.update { it.copy(followed = now, message = UiText.ActionFailed() + ": " + (e.message ?: UiText.SignInTo(UiText.NetEaseMusic()))) } }
        }
    }

    fun messageShown() = content.update { it.copy(message = null) }
}

data class AlbumUiState(
    val album: Album? = null,
    val tracks: List<Track>? = null,
    val error: String? = null,
    val errorDetail: app.qsmusic.core.model.DiagnosticDetail? = null,
    val currentKey: String? = null,
    val more: List<Album> = emptyList(),
    val subscribed: Boolean? = null,
    val message: String? = null,
)

@HiltViewModel
class AlbumViewModel @Inject constructor(
    private val saver: app.qsmusic.core.data.artwork.CoverSaver,
    savedStateHandle: SavedStateHandle,
    private val artists: ArtistRepository,
    private val library: app.qsmusic.core.data.library.LibraryRepository,
    private val player: PlayerController,
) : ViewModel() {
    private val lxId: String? = savedStateHandle["lxId"]
    private val albumId: String = checkNotNull(savedStateHandle[ALBUM_ID_ARG])
    private val content = MutableStateFlow(AlbumUiState(album = artists.cachedAlbum(albumId)))

    val state: StateFlow<AlbumUiState> = combine(content, player.state.map { it.track?.key }.distinctUntilChanged()) { c, key -> c.copy(currentKey = key) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), content.value)

    init {
        load()
        viewModelScope.launch {
            if (artists.writable(albumId)) runCatching { artists.albumSubscribed(albumId) }.onSuccess { s -> content.update { it.copy(subscribed = s) } }
        }
    }

    private fun load() = viewModelScope.launch {
        runCatching { artists.album(albumId) }
            .onSuccess { (album, tracks) ->
                content.update { it.copy(album = album, tracks = tracks, error = null, errorDetail = null) }
                val artistId = album.artists.firstOrNull { it.id.isNotBlank() }?.id ?: return@onSuccess
                runCatching { artists.albums(artistId) }
                    .onSuccess { list -> content.update { it.copy(more = list.filter { a -> a.id != albumId }.distinctBy { a -> a.id }) } }
            }
            .onFailure { e ->
                val detail = app.qsmusic.core.data.classifyDataError(e, artists.source(albumId))
                content.update { it.copy(error = UiText.CouldnTLoad(), errorDetail = detail) }
            }
    }

    fun retry() {
        content.update { it.copy(error = null, errorDetail = null) }
        load()
    }

    fun saveCover() {
        val album = content.value.album ?: return
        val url = album.coverUrl ?: return
        viewModelScope.launch {
            val message = runCatching { saver.save(album.source, album.name, url) }.getOrElse { UiText.CouldnTSaveCover() }
            content.update { it.copy(message = message) }
        }
    }

    private fun ctx() = PlayContext(content.value.album?.name ?: UiText.Album(), PlayContextKind.Album, albumId)

    fun play(index: Int) = content.value.tracks?.let {
        player.playTracks(it.withLx(lxId), index, ctx().copy(albumOrder = true), sourceOverride = it.getOrNull(index)?.source ?: artists.source(albumId))
    }

    fun shuffle() = content.value.tracks?.takeIf { it.isNotEmpty() }?.let {
        player.playTracks(it.shuffled().withLx(lxId), 0, ctx(), sourceOverride = artists.source(albumId))
    }

    fun playNext(track: Track) { player.playNext(if (lxId == null) track else track.copy(lxId = lxId)); content.update { it.copy(message = UiText.PlayingNext()) } }

    fun enqueue(track: Track) { player.enqueue(listOf(track).withLx(lxId)); content.update { it.copy(message = UiText.AddedToQueue()) } }

    fun switchTargets(): List<app.qsmusic.core.model.Source> {
        val here = artists.source(albumId)
        return artists.infoSources() - here
    }

    fun switchSource(target: app.qsmusic.core.model.Source, open: (String) -> Unit) {
        val album = content.value.album ?: return
        viewModelScope.launch {
            runCatching { artists.findAlbumOn(target, album) }
                .onSuccess { id -> if (id != null) open(id) else content.update { it.copy(message = UiText.AlbumNotFoundOn(target.label)) } }
                .onFailure { e -> content.update { it.copy(message = UiText.CouldnTSwitchSource() + ": " + (e.message ?: UiText.NetworkError())) } }
        }
    }

    fun toggleSubscribe() {
        val now = content.value.subscribed ?: false
        val album = content.value.album
        content.update { it.copy(subscribed = !now) }
        viewModelScope.launch {
            runCatching { artists.setAlbumSubscribed(albumId, !now) }
                .onSuccess {
                    if (album != null) library.onAlbumSubscribedChanged(album, !now)
                    content.update { it.copy(message = if (!now) UiText.AddedToLibrary() else UiText.RemovedFromLibrary()) }
                }
                .onFailure { e -> content.update { it.copy(subscribed = now, message = UiText.ActionFailed() + ": " + (e.message ?: UiText.SignInTo(UiText.NetEaseMusic()))) } }
        }
    }

    fun messageShown() = content.update { it.copy(message = null) }

    companion object { const val ALBUM_ID_ARG = "albumId" }
}
