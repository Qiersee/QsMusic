package app.qsmusic.feature.platforms

import android.content.Context
import app.qsmusic.core.data.lx.LxSources
import app.qsmusic.core.data.lx.withLx
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.platform.PlatformHomeSnapshot
import app.qsmusic.core.data.platform.PlatformRegistry
import app.qsmusic.core.data.platform.PlatformSection
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlatformsUiState(
    val activeSource: Source = Source.Netease,
    val lxId: String? = null,
    val availableSources: List<Source> = emptyList(),
    val authMap: Map<Source, Boolean> = emptyMap(),
    val snapshots: Map<Source, PlatformHomeSnapshot> = emptyMap(),
    val loadingSources: Set<Source> = emptySet(),
    val refreshingSources: Set<Source> = emptySet(),
    val loadingMoreSources: Set<Source> = emptySet(),
    val endedMoreSources: Set<Source> = emptySet(),
) {
    val activeSnapshot: PlatformHomeSnapshot? get() = snapshots[activeSource]
    val isLoading: Boolean get() = activeSource in loadingSources && activeSnapshot == null
    val isRefreshing: Boolean get() = activeSource in refreshingSources
    val isLoadingMore: Boolean get() = activeSource in loadingMoreSources
    val hasMoreRecs: Boolean get() = activeSource !in endedMoreSources
}

@HiltViewModel
class PlatformsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val registry: PlatformRegistry,
    private val player: PlayerController,
) : ViewModel() {
    private val prefs = context.getSharedPreferences("platforms_prefs", Context.MODE_PRIVATE)
    private val loadJobs = mutableMapOf<Source, Job>()
    private val moreJobs = mutableMapOf<Source, Job>()
    private val pages = mutableMapOf<Source, Int>()
    private val scrollPositions = mutableMapOf<String, Pair<Int, Int>>()
    private val lruOrder = ArrayDeque<Source>()

    private val initialSource: Source = run {
        val saved = prefs.getString(KEY_LAST_PLATFORM, null)?.let { runCatching { Source.valueOf(it) }.getOrNull() }
        if (saved != null && saved in registry.orderedSources) saved
        else registry.orderedSources.firstOrNull { registry.isLoggedIn(it) } ?: Source.Netease
    }

    private val _state = MutableStateFlow(
        PlatformsUiState(
            activeSource = initialSource,
            lxId = prefs.getString("lx_platform", null),
            availableSources = registry.orderedSources,
            authMap = registry.orderedSources.associateWith { registry.isLoggedIn(it) },
        ),
    )
    val state: StateFlow<PlatformsUiState> = _state.asStateFlow()

    val currentTrackKey: StateFlow<String?> = player.state
        .map { it.track?.key }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        ensureLoaded(initialSource, refresh = false)
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LxSources.init(context) }
            LxSources.entries.collect { entries ->
                val selected = _state.value
                if (selected.lxId != null && entries.none { it.id == selected.lxId && it.supports(selected.activeSource) })
                    selectPlatform(selected.activeSource)
            }
        }
        viewModelScope.launch {
            registry.authStates.collect { latestAuth ->
                val prevAuth = _state.value.authMap
                val changed = latestAuth.filter { (src, ok) -> prevAuth[src] != ok }.keys
                _state.update { s ->
                    val pruned = if (changed.isEmpty()) s.snapshots else s.snapshots - changed
                    s.copy(authMap = latestAuth, snapshots = pruned)
                }
                if (_state.value.activeSource in changed) {
                    ensureLoaded(_state.value.activeSource, refresh = true)
                }
            }
        }
    }

    fun selectPlatform(source: Source, lxId: String? = null) {
        if (source == _state.value.activeSource && lxId == _state.value.lxId) return
        if (source !in _state.value.availableSources) return
        prefs.edit().putString(KEY_LAST_PLATFORM, source.name).putString("lx_platform", lxId).apply()
        _state.update { it.copy(activeSource = source, lxId = lxId) }
        ensureLoaded(source, refresh = false)
    }

    fun refreshActive() {
        ensureLoaded(_state.value.activeSource, refresh = true)
    }

    fun saveScrollPosition(source: String, index: Int, offset: Int) {
        scrollPositions[source] = index to offset
    }

    fun restoreScrollPosition(source: String): Pair<Int, Int> =
        scrollPositions[source] ?: (0 to 0)

    fun loadMoreRecommendations(source: Source) {
        val s = _state.value
        if (source in s.loadingSources || source in s.loadingMoreSources || source in s.endedMoreSources) return
        val provider = registry.provider(source) ?: return
        val snap = s.snapshots[source] ?: return
        val shelf = snap.sections.filterIsInstance<PlatformSection.PlaylistShelf>().firstOrNull() ?: return
        val nextPage = (pages[source] ?: 0) + 1
        moreJobs[source]?.cancel()
        _state.update { it.copy(loadingMoreSources = it.loadingMoreSources + source) }
        moreJobs[source] = viewModelScope.launch {
            val added = try {
                provider.loadMoreRecommendations(nextPage, shelf.playlists)
            } catch (error: Exception) {
                coroutineContext.ensureActive()
                val detail = app.qsmusic.core.data.classifyDataError(error, source)
                _state.update { cur ->
                    val current = cur.snapshots[source]
                    cur.copy(
                        loadingMoreSources = cur.loadingMoreSources - source,
                        snapshots = if (current == null) cur.snapshots
                            else cur.snapshots + (source to current.copy(errorDetail = detail)),
                    )
                }
                return@launch
            }
            coroutineContext.ensureActive()
            if (added.isEmpty()) {
                _state.update {
                    it.copy(
                        loadingMoreSources = it.loadingMoreSources - source,
                        endedMoreSources = it.endedMoreSources + source,
                    )
                }
                return@launch
            }
            pages[source] = nextPage
            _state.update { cur ->
                val latestSnap = cur.snapshots[source] ?: return@update cur.copy(loadingMoreSources = cur.loadingMoreSources - source)
                val updatedSections = latestSnap.sections.map { sec ->
                    if (sec is PlatformSection.PlaylistShelf && sec.id == shelf.id) {
                        sec.copy(playlists = (sec.playlists + added).distinctBy { it.id })
                    } else sec
                }
                cur.copy(
                    snapshots = cur.snapshots + (source to latestSnap.copy(sections = updatedSections)),
                    loadingMoreSources = cur.loadingMoreSources - source,
                )
            }
        }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0, context: PlayContext) {
        if (tracks.isEmpty()) return
        val selected = state.value
        player.playTracks(tracks.withLx(selected.lxId), startIndex.coerceIn(0, tracks.lastIndex), context,
            sourceOverride = selected.activeSource.takeIf { selected.lxId != null })
    }

    private fun ensureLoaded(source: Source, refresh: Boolean) {
        val existing = _state.value.snapshots[source]
        if (!refresh && (existing != null || loadJobs[source]?.isActive == true)) return
        val provider = registry.provider(source) ?: return
        loadJobs[source]?.cancel()
        moreJobs.remove(source)?.cancel()
        if (refresh) pages[source] = 0
        _state.update {
            it.copy(
                loadingSources = it.loadingSources + source,
                loadingMoreSources = it.loadingMoreSources - source,
                refreshingSources = if (refresh) it.refreshingSources + source else it.refreshingSources,
                endedMoreSources = if (refresh) it.endedMoreSources - source else it.endedMoreSources,
            )
        }
        loadJobs[source] = viewModelScope.launch {
            val snap = runCatching { provider.loadHome(refresh) }.also { coroutineContext.ensureActive() }.fold(
                onSuccess = { loaded ->
                    if (loaded.error != null && loaded.errorDetail == null) {
                        val detail = app.qsmusic.core.model.DiagnosticDetail(source, app.qsmusic.core.model.FailureKind.Unknown)
                        if (loaded.sections.isEmpty() && existing != null && existing.sections.isNotEmpty()) {
                            existing.copy(loggedIn = loaded.loggedIn, error = null, errorDetail = detail)
                        } else {
                            loaded.copy(error = null, errorDetail = detail)
                        }
                    } else {
                        loaded
                    }
                },
                onFailure = { e ->
                    val detail = app.qsmusic.core.data.classifyDataError(e, source)
                    if (existing != null && existing.sections.isNotEmpty()) {
                        existing.copy(loggedIn = provider.isLoggedIn(), error = null, errorDetail = detail)
                    } else {
                        PlatformHomeSnapshot(
                            source = source,
                            loggedIn = provider.isLoggedIn(),
                            sections = emptyList(),
                            error = null,
                            errorDetail = detail,
                        )
                    }
                },
            )
            lruOrder.remove(source)
            lruOrder.addLast(source)
            val evicted = if (lruOrder.size > MAX_CACHED_PLATFORMS) lruOrder.removeFirst() else null
            _state.update { cur ->
                val nextMap = buildMap {
                    putAll(cur.snapshots)
                    if (evicted != null && evicted != cur.activeSource) remove(evicted)
                    put(source, snap)
                }
                cur.copy(
                    snapshots = nextMap,
                    loadingSources = cur.loadingSources - source,
                    refreshingSources = cur.refreshingSources - source,
                )
            }
        }
    }

    private companion object {
        const val KEY_LAST_PLATFORM = "last_platform"
        const val MAX_CACHED_PLATFORMS = 5
    }
}
