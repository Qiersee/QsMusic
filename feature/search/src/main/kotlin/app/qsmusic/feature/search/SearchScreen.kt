package app.qsmusic.feature.search

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.qsmusic.core.designsystem.component.RecoveryActionButton
import app.qsmusic.core.designsystem.component.RecoveryActionSpec
import app.qsmusic.core.designsystem.component.RecoveryFooter
import app.qsmusic.core.designsystem.component.RecoveryFullState
import app.qsmusic.core.designsystem.component.RecoveryInlineBanner
import app.qsmusic.core.designsystem.component.localizedFailureTitle
import app.qsmusic.core.designsystem.component.qsFocusRing
import app.qsmusic.core.designsystem.component.rememberReducedMotion
import app.qsmusic.feature.search.R as SearchR
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.qsmusic.core.designsystem.component.ExpandableGlassSearch
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.qsBackdropSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.artist.ArtistRepository
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.data.search.UnifiedSearch
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyGateway
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.EmptyState
import app.qsmusic.core.designsystem.component.LargeTitle
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.TrackRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.SearchHit
import app.qsmusic.core.model.Source
import app.qsmusic.core.data.lx.LxSources
import app.qsmusic.core.data.lx.LxEntry
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class SearchFilter(private val titleKey: UiText, val source: Source?) {
    All(UiText.All, null),
    Netease(UiText.NetEase, Source.Netease),
    Spotify(UiText.Spotify, Source.Spotify),
    Kugou(UiText.Kugou, Source.Kugou),
    QQ(UiText.QqMusic, Source.QQ),
    AppleMusic(UiText.AppleMusic, Source.AppleMusic),
    YouTube(UiText.YoutubeMusic, Source.YouTube),
    Bilibili(UiText.Bilibili, Source.Bilibili),
    Qishui(UiText.Qishui, Source.Qishui),
    Local(UiText.LocalMusic, Source.Local);

    val label: String get() = titleKey()
}

enum class ResultKind(private val titleKey: UiText) { All(UiText.AllTypes), Songs(UiText.Songs), Albums(UiText.Albums), Artists(UiText.Artists);

    val label: String get() = titleKey()
}

data class SearchUiState(
    val kind: ResultKind = ResultKind.All,
    val albums: List<app.qsmusic.core.model.Album> = emptyList(),
    val query: String = "",
    val submittedQuery: String = "",
    val filter: SearchFilter = SearchFilter.All,
    val lockedSource: Source? = null,
    val lx: LxEntry? = null,
    val loading: Boolean = false,
    val showLoadingIndicator: Boolean = false,
    val canCancelSearch: Boolean = false,
    val hits: List<SearchHit> = emptyList(),
    val previewSize: Int = 0,
    val previewStopped: Boolean = false,
    val errors: Map<Source, String> = emptyMap(),
    val searched: Boolean = false,
    val directResolved: Boolean = false,
    val outcomeUnknown: Boolean = false,
    val artists: List<ArtistProfile> = emptyList(),
    val history: List<String> = emptyList(),
    val attemptedSongSources: List<Source> = emptyList(),
    val succeededSongSources: Set<Source> = emptySet(),
    val succeededSongTracks: Map<Source, List<app.qsmusic.core.model.Track>> = emptyMap(),
    val songFailures: Map<Source, DiagnosticDetail> = emptyMap(),
    val attemptedCatalogSources: List<Source> = emptyList(),
    val succeededCatalogSources: Set<Source> = emptySet(),
    val catalogFailures: Map<Source, DiagnosticDetail> = emptyMap(),
    val retryingFailed: Boolean = false,
    val loadingMoreBili: Boolean = false,
    val hasMoreBili: Boolean = false,
    val biliMoreError: DiagnosticDetail? = null,
    val pendingBiliRetryPage: Int? = null,
) {
    val hasClearableFilter: Boolean
        get() = kind != ResultKind.All || (lockedSource == null && (filter != SearchFilter.All || lx != null))

    val visibleAlbums get() = when (kind) {
        ResultKind.All, ResultKind.Albums -> albums.filter { (lx?.supports(it.source) ?: (filter.source == null || it.source == filter.source)) }
            .let { if (kind == ResultKind.All) it.take(4) else it }
        else -> emptyList()
    }
    val visibleHits: List<SearchHit>
        get() = if (kind == ResultKind.Artists || kind == ResultKind.Albums) emptyList() else when (val s = filter.source) {
            null -> if (lx == null) hits else hits.mapNotNull { hit ->
                hit.all.firstOrNull { lx.supports(it.source) }?.let { SearchHit(it.copy(lxId = lx.id)) }
            }
            else -> hits.mapNotNull { hit ->
                val match = hit.all.firstOrNull { it.source == s } ?: return@mapNotNull null
                SearchHit(match)
            }
        }

    val visibleArtists: List<ArtistProfile>
        get() = if (kind == ResultKind.Songs || kind == ResultKind.Albums) emptyList() else
            artists.filter { (lx?.supports(it.source) ?: (filter.source == null || it.source == filter.source)) }
                .let { if (kind == ResultKind.All) it.take(4) else it }
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val search: UnifiedSearch,
    private val player: PlayerController,
    private val artistRepository: ArtistRepository,
    private val settings: SettingsRepository,
    private val bilibiliApi: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val bilibiliEnricher: app.qsmusic.core.data.bilibili.BilibiliMetadataEnricher,
    spotify: SpotifyGateway,
) : ViewModel() {
    private val prefs = context.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    private val controller = SearchSessionController(
        scope = viewModelScope,
        initialHistory = loadHistory(),
        resolveSources = { scoped, _ ->
            val cfg = settings.currentSettings()
            val sources = if (scoped != null) {
                listOf(scoped).filter { it != Source.Local }
            } else {
                cfg.searchPriority.filter { it != Source.Local && cfg.isFeatureEnabled(it, PlatformFeature.Search) }
            }
            val biliEnabled = if (scoped != null) scoped == Source.Bilibili else cfg.isFeatureEnabled(Source.Bilibili, PlatformFeature.Search)
            SearchSessionController.SearchSourceConfig(
                sources = sources,
                searchPriority = cfg.searchPriority,
                playbackPriority = cfg.playbackPriority,
                bilibiliEnabled = biliEnabled,
            )
        },
        querySongSources = { q, sources, allowDirect, onSongs ->
            search.searchSources(q, sources, allowDirectLink = allowDirect, onSongs = onSongs)
        },
        queryCatalogSources = { q, sources ->
            artistRepository.catalogWithStatus(q, sources)
        },
        relatedFromTracks = { tracks -> artistRepository.relatedResults(tracks) },
        mergeTracks = { q, map, sp, pp -> search.merge(q, map, sp, pp) },
        matchBilibiliPeer = { track, peers, q -> bilibiliEnricher.matchFromPeers(track, peers, q) },
        enrichBilibiliTrack = { track -> bilibiliEnricher.enrich(track) },
        loadBilibiliPage = { q, page -> bilibiliApi.searchSongs(q, limit = 20, page = page) },
        persistHistory = ::saveHistory,
    )

    val state: StateFlow<SearchUiState> = controller.state
    val spotifyConnected: StateFlow<Boolean> = spotify.connected
    val enabledSearchSources: StateFlow<Set<Source>> = settings.settings
        .map { cfg -> Source.entries.filter { cfg.isFeatureEnabled(it, PlatformFeature.Search) }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Source.entries.toSet())
    val currentKey: StateFlow<String?> = player.state.map { it.track?.key }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setLockedSource(source: Source?) = controller.setLockedSource(source)
    fun onQueryChange(q: String) = controller.onQueryChange(q)
    fun onKind(kind: ResultKind) = controller.onKind(kind)
    fun onLx(entry: LxEntry?) = controller.onLx(entry)
    fun onFilterChange(f: SearchFilter) = controller.onFilterChange(f)
    fun clearActiveFilter() = controller.clearActiveFilter()
    fun searchQuery(q: String) = controller.searchQuery(q)
    fun search() = controller.search()
    fun retryAll() = controller.retryAll()
    fun retryFailedSources() = controller.retryFailedSources()
    fun cancelSearch() = controller.cancelSearch()
    fun loadMoreBilibili() = controller.loadMoreBilibili(manualRetry = false)
    fun retryMoreBilibili() = controller.loadMoreBilibili(manualRetry = true)
    fun removeHistory(q: String) = controller.removeHistory(q)
    fun clearHistory() = controller.clearHistory()

    fun play(hit: SearchHit) {
        val preferred = state.value.filter.source
        val track = preferred?.let { s -> hit.all.firstOrNull { it.source == s } }
            ?: hit.all.firstOrNull { it.source == Source.Netease }
            ?: hit.primary
        player.playTracks(
            listOf(track),
            0,
            app.qsmusic.core.model.PlayContext(UiText.Search(), app.qsmusic.core.model.PlayContextKind.Search),
            sourceOverride = track.source.takeIf { track.lxId != null },
        )
    }

    private fun loadHistory(): List<String> =
        prefs.getString(KEY_ITEMS, "").orEmpty().split(SEP).filter { it.isNotBlank() }

    private fun saveHistory(list: List<String>) {
        prefs.edit().putString(KEY_ITEMS, list.joinToString(SEP)).apply()
    }

    private companion object {
        const val KEY_ITEMS = "items"
        const val SEP = "\u001F"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    contentPadding: PaddingValues,
    onOpenArtist: (ArtistProfile) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onOpenRecognize: () -> Unit = {},
    lockedSource: Source? = null,
    lockedLxId: String? = null,
    onLxAlbum: (String, String) -> Unit = { id, _ -> onOpenAlbum(id) },
    onLxArtist: ((String, String) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onOpenPlatformsSettings: (() -> Unit)? = null,
    vm: SearchViewModel = hiltViewModel(),
) {
    LaunchedEffect(lockedSource) { vm.setLockedSource(lockedSource) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lxContext = androidx.compose.ui.platform.LocalContext.current
    val entries by LxSources.entries.collectAsStateWithLifecycle()
    val sources = entries.filter { it.active && it.enabled.isNotEmpty() }
    LaunchedEffect(lxContext, entries, state.lx, lockedSource, lockedLxId) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LxSources.init(lxContext) }
        if (lockedLxId != null) {
            val selected = LxSources.entries.value.find { it.id == lockedLxId && it.active && it.enabled.isNotEmpty() }
            if (selected == null) onBack?.invoke() else if (state.lx != selected) vm.onLx(selected)
            return@LaunchedEffect
        }
        state.lx?.let { old ->
            val current = LxSources.entries.value.find { it.id == old.id && it.active && it.enabled.isNotEmpty() && lockedSource == null }
            if (old != current) vm.onLx(current)
        }
    }
    val enabledSources by vm.enabledSearchSources.collectAsStateWithLifecycle()
    val currentKey by vm.currentKey.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val reducedMotion = rememberReducedMotion()
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    LaunchedEffect(enabledSources, lockedSource) {
        if (lockedSource == null && lockedLxId == null) {
            val activeSource = state.filter.source
            if (activeSource != null && activeSource !in enabledSources) vm.onFilterChange(SearchFilter.All)
        }
    }

    LaunchedEffect(state.kind, state.filter) { listState.scrollToItem(0) }
    // Share one filtered list between pagination, status and rows. Editing the
    // next query must not rebuild the previous result set on every keystroke.
    val visibleSongs = remember(state.hits, state.kind, state.filter, state.lx) { state.visibleHits }
    val visibleAlbums = remember(state.albums, state.kind, state.filter, state.lx) { state.visibleAlbums }
    val visibleArtists = remember(state.artists, state.kind, state.filter, state.lx) { state.visibleArtists }
    LaunchedEffect(listState, state.searched, visibleSongs.size, state.hasMoreBili, state.biliMoreError, state.kind, state.filter, state.lx) {
        androidx.compose.runtime.snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last to info.totalItemsCount
        }.distinctUntilChanged().collect { (last, total) ->
            if (state.searched && state.hasMoreBili && state.biliMoreError == null && total > 0 && last >= total - 6) {
                vm.loadMoreBilibili()
            }
        }
    }
    // Platform searches have an extra row above the title for the back button.
    val searchIndex = if (onBack == null) 1 else 2
    val showFloatingSearch by remember(listState, searchIndex) {
        derivedStateOf { listState.firstVisibleItemIndex > searchIndex }
    }
    val floatingVisibility = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    floatingVisibility.targetState = showFloatingSearch
    var floatingExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(showFloatingSearch) { if (!showFloatingSearch) floatingExpanded = false }

    val pageBackdrop = rememberLayerBackdrop()
    val searchFieldFocus = remember { FocusRequester() }
    var restoreMainInput by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = floatingExpanded) {
        focus.clearFocus()
        floatingExpanded = false
    }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(restoreMainInput) {
        if (restoreMainInput) listState.scrollToItem(0)
    }
    LaunchedEffect(state.loading, state.submittedQuery) {
        if (state.loading) listState.scrollToItem(0)
    }
    var focusSearchFieldAfterHistoryDelete by remember { mutableStateOf(false) }
    LaunchedEffect(focusSearchFieldAfterHistoryDelete, state.history.size) {
        if (focusSearchFieldAfterHistoryDelete && state.history.isEmpty()) {
            focusSearchFieldAfterHistoryDelete = false
            runCatching { searchFieldFocus.requestFocus() }
        }
    }

    val outcome = remember(
        state.loading,
        state.showLoadingIndicator,
        state.canCancelSearch,
        state.searched,
        state.directResolved,
        state.outcomeUnknown,
        state.previewStopped,
        state.kind,
        state.filter,
        state.lockedSource,
        state.lx,
        state.hits,
        state.artists,
        state.albums,
        state.attemptedSongSources,
        state.succeededSongSources,
        state.songFailures,
        state.attemptedCatalogSources,
        state.succeededCatalogSources,
        state.catalogFailures,
        state.retryingFailed,
    ) { evaluateSearchOutcome(state, visibleSongs.size + visibleAlbums.size + visibleArtists.size) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Qs.colors.background)) {
        val floatStart = if (onBack != null) 72.dp else 16.dp
        val actionsWidth = if (lockedSource == null && lockedLxId == null) 100.dp else 50.dp
        val floatMaxWidth = (maxWidth - floatStart - actionsWidth - 24.dp).coerceAtLeast(44.dp)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().qsBackdropSource(pageBackdrop).background(Qs.colors.background),
            contentPadding = contentPadding,
        ) {
            if (onBack != null) {
                item { Spacer(Modifier.height(52.dp)) }
            }
            item {
                val titleText = (lockedSource?.label ?: state.lx?.name)?.let { UiText.SearchInPlatform(it) } ?: UiText.Search()
                LargeTitle(titleText, Modifier.padding(end = if (lockedSource == null && lockedLxId == null) 52.dp else 16.dp), thin = true)
            }
            item {
                // Request focus only after the lazy item is placed and the outgoing editor is gone.
                if (restoreMainInput && !showFloatingSearch && floatingVisibility.isIdle && state.query.isEmpty()) {
                    LaunchedEffect(Unit) {
                        androidx.compose.runtime.withFrameNanos { }
                        if (restoreMainInput && state.query.isEmpty()) {
                            searchFieldFocus.requestFocus()
                            keyboard?.show()
                            restoreMainInput = false
                        }
                    }
                }
                val searchHint = (lockedSource?.label ?: state.lx?.name)?.let { UiText.SearchInPlatform(it) } ?: UiText.SongsArtistsAlbums()
                app.qsmusic.core.designsystem.component.QsSearchField(
                    value = state.query,
                    onValueChange = { restoreMainInput = false; vm.onQueryChange(it) },
                    placeholder = searchHint,
                    focusRequester = searchFieldFocus,
                    canFocus = !showFloatingSearch,
                    refocusOnClear = true,
                    onClear = { vm.onQueryChange("") },
                    onSearch = { focus.clearFocus(); vm.search() },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
                )
            }
            item { Spacer(Modifier.height(10.dp)) }
            if (!state.loading && !state.searched && state.history.isNotEmpty()) {
                item(key = "history") {
                    var pendingFocusTerm by remember { mutableStateOf<String?>(null) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                UiText.RecentSearches(),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Qs.colors.label,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .qsFocusRing(RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Button) {
                                        focusSearchFieldAfterHistoryDelete = true
                                        vm.clearHistory()
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    UiText.ClearAll(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Qs.colors.secondaryLabel,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.history.forEachIndexed { idx, term ->
                                val chipFocus = remember(term) { FocusRequester() }
                                val deleteDesc = stringResource(SearchR.string.search_delete_history, term)
                                LaunchedEffect(pendingFocusTerm, state.history) {
                                    if (pendingFocusTerm == term) {
                                        pendingFocusTerm = null
                                        runCatching { chipFocus.requestFocus() }
                                    }
                                }
                                // Keep the original compact inset. Reserve the close action before
                                // measuring the term so even a long query cannot push it off-screen.
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Qs.colors.fill),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .weight(1f, fill = false)
                                            .clip(RoundedCornerShape(topStart = 50.dp, bottomStart = 50.dp))
                                            .qsFocusRing(RoundedCornerShape(topStart = 50.dp, bottomStart = 50.dp))
                                            .focusRequester(chipFocus)
                                            .clickable(role = Role.Button) { focus.clearFocus(); vm.searchQuery(term) }
                                            .padding(start = 14.dp, end = 2.dp, top = 7.dp, bottom = 7.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            term,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Qs.colors.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .size(width = 29.dp, height = 30.dp)
                                            .clip(CircleShape)
                                            .qsFocusRing(CircleShape)
                                            .clickable(role = Role.Button) {
                                                val remaining = state.history.filterNot { it == term }
                                                val nextTerm = remaining.getOrNull(idx) ?: remaining.getOrNull(idx - 1)
                                                pendingFocusTerm = nextTerm
                                                if (nextTerm == null) focusSearchFieldAfterHistoryDelete = true
                                                vm.removeHistory(term)
                                            }
                                            .semantics { contentDescription = deleteDesc },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_close),
                                            contentDescription = null,
                                            tint = Qs.colors.tertiaryLabel,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Keep the early rows above late catalog cards and the loading indicator.
            val earlyRows = if (state.kind == ResultKind.All && state.filter == SearchFilter.All && state.lx == null)
                state.previewSize.coerceAtMost(visibleSongs.size) else 0
            val shownFirst = if (state.loading || state.previewStopped) visibleSongs.size else earlyRows
            val slowPreview = outcome is SearchOutcomeState.Loading && outcome.showIndicator && shownFirst > 0
            val showPreviewStatus = slowPreview || outcome is SearchOutcomeState.StoppedWithResults
            // The default bottom bar and player occupy two rows. Follow the same
            // three-song boundary as partial-result recovery, without dropping hits.
            val beforeStatus = if (showPreviewStatus) minOf(shownFirst, 3) else shownFirst
            items(visibleSongs.subList(0, beforeStatus), key = { it.primary.key }) { hit ->
                Box(Modifier.animateItem()) {
                    SearchHitRow(hit = hit, currentKey = currentKey, onClick = { vm.play(hit) })
                }
            }
            if (showPreviewStatus) {
                item(key = "search_preview_status") {
                    val canStop = outcome is SearchOutcomeState.Loading && outcome.canCancel
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (slowPreview && !reducedMotion) {
                            CircularProgressIndicator(color = Qs.colors.action, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        }
                        Text(
                            stringResource(if (slowPreview) SearchR.string.search_slow_hint else SearchR.string.search_stopped_with_results),
                            style = MaterialTheme.typography.bodySmall,
                            color = Qs.colors.secondaryLabel,
                            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        if (!slowPreview || canStop) {
                            RecoveryActionButton(
                                label = stringResource(if (canStop) R.string.recovery_cancel else R.string.recovery_retry),
                                onClick = if (canStop) vm::cancelSearch else vm::retryAll,
                                textOnly = canStop,
                                modifier = Modifier.widthIn(max = 136.dp),
                            )
                        }
                    }
                }
            }
            if (beforeStatus < shownFirst) {
                items(visibleSongs.subList(beforeStatus, shownFirst), key = { it.primary.key }) { hit ->
                    Box(Modifier.animateItem()) {
                        SearchHitRow(hit = hit, currentKey = currentKey, onClick = { vm.play(hit) })
                    }
                }
            }
            when (outcome) {
                is SearchOutcomeState.Loading -> {
                    if (outcome.showIndicator && !slowPreview) {
                        item(key = "search_loading") {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (!reducedMotion) {
                                    CircularProgressIndicator(color = Qs.colors.action, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                                }
                                if (reducedMotion || outcome.canCancel) {
                                    Text(
                                        stringResource(SearchR.string.search_slow_hint),
                                        style = if (reducedMotion) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                                        color = Qs.colors.secondaryLabel,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    )
                                }
                                if (outcome.canCancel) {
                                    RecoveryActionButton(
                                        label = stringResource(R.string.recovery_cancel),
                                        onClick = vm::cancelSearch,
                                        textOnly = true,
                                    )
                                }
                            }
                        }
                    }
                }
                SearchOutcomeState.StoppedWithResults -> Unit
                SearchOutcomeState.NoEnabledSources -> {
                    item(key = "search_no_sources") {
                        RecoveryFullState(
                            title = stringResource(SearchR.string.search_no_enabled_sources),
                            showBrokenWave = false,
                            primaryAction = onOpenPlatformsSettings?.takeIf { lockedSource == null && lockedLxId == null }?.let { openSettings ->
                                RecoveryActionSpec(
                                    label = stringResource(SearchR.string.search_choose_platforms),
                                    onClick = openSettings,
                                )
                            },
                        )
                    }
                }
                is SearchOutcomeState.AllFailed -> {
                    item(key = "search_all_failed") {
                        RecoveryFullState(
                            title = localizedFailureTitle(outcome.primaryDetail.kind),
                            showBrokenWave = shouldShowSearchBrokenWave(outcome),
                            primaryAction = RecoveryActionSpec(
                                label = stringResource(R.string.recovery_retry),
                                onClick = vm::retryAll,
                                primary = true,
                            ),
                            diagnostics = outcome.diagnostics,
                        )
                    }
                }
                is SearchOutcomeState.PartialEmptyWithFailures -> {
                    item(key = "search_partial_empty") {
                        RecoveryFullState(
                            title = stringResource(SearchR.string.search_partial_empty_title),
                            message = stringResource(SearchR.string.search_partial_empty_subtitle),
                            showBrokenWave = shouldShowSearchBrokenWave(outcome),
                            primaryAction = RecoveryActionSpec(
                                label = stringResource(SearchR.string.search_retry_unfinished),
                                onClick = vm::retryFailedSources,
                                primary = true,
                            ),
                            busy = outcome.retryingFailed,
                            diagnostics = outcome.diagnostics,
                        )
                    }
                }
                is SearchOutcomeState.FilteredEmpty -> {
                    item(key = "search_filtered_empty") {
                        RecoveryFullState(
                            title = stringResource(SearchR.string.search_filtered_empty_title),
                            message = if (outcome.hasFailures) stringResource(SearchR.string.search_filtered_incomplete_note) else null,
                            showBrokenWave = false,
                            primaryAction = RecoveryActionSpec(
                                label = stringResource(R.string.recovery_clear_filter),
                                onClick = vm::clearActiveFilter,
                                primary = true,
                            ),
                            secondaryAction = if (outcome.hasFailures) RecoveryActionSpec(
                                label = stringResource(SearchR.string.search_retry_unfinished),
                                onClick = vm::retryFailedSources,
                            ) else null,
                            busy = outcome.retryingFailed,
                            diagnostics = outcome.diagnostics,
                        )
                    }
                }
                is SearchOutcomeState.TrueEmpty -> {
                    item(key = "search_true_empty") {
                        val emptyTitle = stringResource(
                            when (outcome.kind) {
                                ResultKind.All -> SearchR.string.search_true_empty_all
                                ResultKind.Songs -> SearchR.string.search_true_empty_songs
                                ResultKind.Albums -> SearchR.string.search_true_empty_albums
                                ResultKind.Artists -> SearchR.string.search_true_empty_artists
                            },
                        )
                        EmptyState(emptyTitle, "")
                    }
                }
                is SearchOutcomeState.Unknown -> {
                    if (!outcome.hasItems) {
                        item(key = "search_unknown_empty") {
                            RecoveryFullState(
                                title = stringResource(SearchR.string.search_unknown_outcome),
                                showBrokenWave = false,
                                primaryAction = if (outcome.failedSources.isNotEmpty()) RecoveryActionSpec(
                                    label = stringResource(R.string.recovery_retry),
                                    onClick = vm::retryFailedSources,
                                ) else null,
                                diagnostics = outcome.diagnostics,
                            )
                        }
                    }
                }
                SearchOutcomeState.Idle,
                is SearchOutcomeState.PartialSuccess,
                SearchOutcomeState.Complete,
                -> Unit
            }

            if (!state.loading) {
                items(visibleAlbums, key = { "album:" + it.id }) { album ->
                    Row(Modifier.animateItem().fillMaxWidth().clickable { state.lx?.let { onLxAlbum(album.id, it.id) } ?: onOpenAlbum(album.id) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Artwork(album.coverUrl, 56.dp, corner = 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(album.name, color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(UiText.Album() + " · " + album.artists.joinToString(" / ") { it.name }, color = Qs.colors.secondaryLabel,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        PlatformLogo(album.source, size = 16.dp, color = Qs.colors.secondaryLabel)
                    }
                }
                items(visibleArtists, key = { "artist:" + it.id }) { artist ->
                    Box(Modifier.animateItem()) { ArtistRow(artist) { state.lx?.let { onLxArtist?.invoke(artist.id, it.id) } ?: onOpenArtist(artist) } }
                }

                val split = if (outcome is SearchOutcomeState.PartialSuccess ||
                    (outcome is SearchOutcomeState.Unknown && outcome.hasItems)) {
                    maxOf(shownFirst, minOf(3, visibleSongs.size))
                } else visibleSongs.size
                val headHits = visibleSongs.subList(shownFirst, split)
                val tailHits = visibleSongs.subList(split, visibleSongs.size)

                items(headHits, key = { it.primary.key }) { hit ->
                    Box(Modifier.animateItem()) {
                        SearchHitRow(hit = hit, currentKey = currentKey, onClick = { vm.play(hit) })
                    }
                }

                if (outcome is SearchOutcomeState.PartialSuccess) {
                    item(key = "search_partial_banner") {
                        val failedCount = outcome.failedSources.size
                        val bannerTitle = pluralStringResource(SearchR.plurals.search_platforms_unresponsive, failedCount, failedCount)
                        val actionLabel = pluralStringResource(SearchR.plurals.search_retry_failed_platforms, failedCount, failedCount)
                        RecoveryInlineBanner(
                            title = bannerTitle,
                            action = RecoveryActionSpec(
                                label = actionLabel,
                                onClick = vm::retryFailedSources,
                            ),
                            busy = outcome.retryingFailed,
                            diagnostics = outcome.diagnostics,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                } else if (outcome is SearchOutcomeState.Unknown && outcome.hasItems) {
                    item(key = "search_unknown_banner") {
                        RecoveryInlineBanner(
                            title = stringResource(SearchR.string.search_unknown_outcome),
                            action = if (outcome.failedSources.isNotEmpty()) RecoveryActionSpec(
                                label = stringResource(R.string.recovery_retry),
                                onClick = vm::retryFailedSources,
                            ) else null,
                            busy = state.retryingFailed,
                            diagnostics = outcome.diagnostics,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                }

                items(tailHits, key = { it.primary.key }) { hit ->
                    Box(Modifier.animateItem()) {
                        SearchHitRow(hit = hit, currentKey = currentKey, onClick = { vm.play(hit) })
                    }
                }
            }

            if (state.loadingMoreBili) {
                item(key = "loadingMoreBili") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                        if (!reducedMotion) {
                            CircularProgressIndicator(color = Qs.colors.action, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        } else {
                            Text(stringResource(SearchR.string.search_slow_hint), style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
                        }
                    }
                }
            } else if (state.biliMoreError != null && state.hasMoreBili && !state.loading) {
                item(key = "biliMoreError") {
                    RecoveryFooter(
                        message = stringResource(R.string.recovery_load_more_failed),
                        retryLabel = stringResource(R.string.recovery_retry),
                        onRetry = vm::retryMoreBilibili,
                        diagnostics = listOf(state.biliMoreError!!),
                    )
                }
            }
        }
        AnimatedVisibility(
            visibleState = floatingVisibility,
            enter = fadeIn() + scaleIn(initialScale = 0.8f, animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f)),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = contentPadding.calculateTopPadding() + 12.dp, start = floatStart),
        ) {
            ExpandableGlassSearch(
                backdrop = pageBackdrop,
                expanded = floatingExpanded,
                refocusAfterClear = false,
                query = state.query,
                onQueryChange = { value ->
                    if (value.isEmpty()) {
                        focus.clearFocus()
                        floatingExpanded = false
                        restoreMainInput = true
                    }
                    vm.onQueryChange(value)
                },
                onExpandedChange = { floatingExpanded = it },
                maxWidth = floatMaxWidth,
                placeholder = UiText.SongsArtistsAlbums(),
                onSearch = { focus.clearFocus(); vm.search(); floatingExpanded = false },
            )
        }
        if (onBack != null) {
            app.qsmusic.core.designsystem.component.GlassIconButton(
                backdrop = pageBackdrop,
                icon = R.drawable.ic_back,
                contentDescription = UiText.Back(),
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).padding(top = contentPadding.calculateTopPadding() + 12.dp, start = 16.dp),
            )
        }
        app.qsmusic.core.designsystem.component.GlassActionCapsule(
            backdrop = pageBackdrop,
            actions = buildList {
                if (lockedSource == null && lockedLxId == null) {
                    add(app.qsmusic.core.designsystem.component.GlassAction(R.drawable.ic_recognize, UiText.IdentifyMusic(), onClick = onOpenRecognize))
                }
                add(
                    app.qsmusic.core.designsystem.component.GlassAction(
                        R.drawable.ic_more,
                        UiText.FilterResults(),
                        menu = {
                            buildList {
                                add(
                                    MorphMenuItem(UiText.Type() + " · " + state.kind.label, children = ResultKind.entries.map { k ->
                                        MorphMenuItem(k.label, checked = k == state.kind) { vm.onKind(k) }
                                    }) {},
                                )
                                if (lockedSource == null && lockedLxId == null) {
                                    add(
                                        MorphMenuItem(UiText.Source() + " · " + (state.lx?.name ?: state.filter.label), children = SearchFilter.entries
                                            .filter { it.source == null || it.source in enabledSources }
                                            .map { f -> MorphMenuItem(f.label, checked = state.lx == null && f == state.filter) { vm.onFilterChange(f) } } +
                                            sources.map { entry ->
                                                MorphMenuItem(entry.name, checked = state.lx?.id == entry.id) { vm.onLx(entry) }
                                            }) {},
                                    )
                                }
                            }
                        },
                    ),
                )
            },
            modifier = Modifier.align(Alignment.TopEnd).padding(top = contentPadding.calculateTopPadding() + 12.dp, end = 16.dp),
        )
    }
}

@Composable
private fun SearchHitRow(
    hit: SearchHit,
    currentKey: String?,
    onClick: () -> Unit,
) {
    if (hit.primary.source == Source.Bilibili) {
        AnimatedContent(
            targetState = hit.primary,
            transitionSpec = { fadeIn(tween(340)) togetherWith fadeOut(tween(200)) },
            label = "biliSearchFade",
        ) { shown ->
            TrackRow(
                track = shown,
                sources = hit.sources,
                isCurrent = hit.all.any { it.key == currentKey },
                onClick = onClick,
            )
        }
    } else {
        TrackRow(
            track = hit.primary,
            sources = hit.sources,
            isCurrent = hit.all.any { it.key == currentKey },
            onClick = onClick,
        )
    }
}

@Composable
private fun ArtistRow(artist: ArtistProfile, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(artist.avatarUrl, 56.dp, corner = 28.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(artist.name, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                PlatformLogo(artist.source, size = 13.dp, color = Qs.colors.secondaryLabel)
                Text(
                    UiText.Artists() + if (artist.songCount > 0) " · " + UiText.SongCount(artist.songCount) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = Qs.colors.secondaryLabel,
                )
            }
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Qs.colors.tertiaryLabel)
    }
}
