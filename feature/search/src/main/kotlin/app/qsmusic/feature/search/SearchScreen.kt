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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import app.qsmusic.core.designsystem.component.GlassMenuButton
import app.qsmusic.core.designsystem.component.LargeTitle
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.TrackRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.SearchHit
import app.qsmusic.core.model.Source
import app.qsmusic.core.data.lx.LxSources
import app.qsmusic.core.data.lx.LxEntry
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val filter: SearchFilter = SearchFilter.All,
    val lx: LxEntry? = null,
    val loading: Boolean = false,
    val hits: List<SearchHit> = emptyList(),
    val errors: Map<Source, String> = emptyMap(),
    val searched: Boolean = false,
    val artists: List<ArtistProfile> = emptyList(),
    val history: List<String> = emptyList(),
    val loadingMoreBili: Boolean = false,
    val hasMoreBili: Boolean = false,
) {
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
    private val _state = MutableStateFlow(SearchUiState(history = loadHistory()))
    val state: StateFlow<SearchUiState> = _state.asStateFlow()
    val spotifyConnected: StateFlow<Boolean> = spotify.connected
    val enabledSearchSources: StateFlow<Set<Source>> = settings.settings
        .map { cfg -> Source.entries.filter { cfg.isFeatureEnabled(it, PlatformFeature.Search) }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Source.entries.toSet())
    val currentKey: StateFlow<String?> = player.state.map { it.track?.key }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private var job: Job? = null
    private var moreBiliJob: Job? = null
    private var biliPage: Int = 1
    private var lockedSource: Source? = null

    fun setLockedSource(source: Source?) {
        if (lockedSource == source) return
        lockedSource = source
        val f = SearchFilter.entries.firstOrNull { it.source == source } ?: SearchFilter.All
        _state.update { it.copy(filter = f, lx = null) }
    }

    fun onQueryChange(q: String) {
        if (q.isEmpty()) job?.cancel()
        _state.update { s ->
            if (q.isEmpty()) s.copy(query = "", loading = false, searched = false, hits = emptyList(), artists = emptyList(), albums = emptyList(), errors = emptyMap())
            else s.copy(query = q)
        }
    }

    fun onKind(kind: ResultKind) = _state.update { it.copy(kind = kind) }

    fun onLx(entry: LxEntry?) {
        val previous = state.value
        _state.update { it.copy(filter = SearchFilter.All, lx = entry) }
        if (previous.lx?.source != entry?.source && (previous.searched || previous.loading)) search()
    }
    fun onFilterChange(f: SearchFilter) {
        val previous = state.value
        _state.update { it.copy(filter = f, lx = null) }
        if (previous.lx != null && (previous.searched || previous.loading)) search()
    }

    fun searchQuery(q: String) {
        _state.update { it.copy(query = q) }
        search()
    }

    fun search() {
        val q = state.value.query.trim()
        if (q.isEmpty()) return
        val updatedHistory = recordHistory(q)
        job?.cancel()
        moreBiliJob?.cancel()
        biliPage = 1
        _state.update { it.copy(loading = true, history = updatedHistory, loadingMoreBili = false, hasMoreBili = false) }
        job = viewModelScope.launch {
            val cfg = settings.currentSettings()
            val scoped = lockedSource ?: _state.value.lx?.source
            val sources = if (scoped != null) listOf(scoped) else cfg.searchPriority.filter { cfg.isFeatureEnabled(it, PlatformFeature.Search) }
            val catalog = async { artistRepository.catalog(q, sources) }
            val result = search.search(q, onlySource = scoped)
            val rows = artistRepository.relatedResults(result.hits.flatMap { it.all })
            val (people, discs) = catalog.await()
            val matching = (people + rows.first).filter { it.matches(q) && (scoped == null || it.source == scoped) }.sortedBy { sources.indexOf(it.source) }
            val albums = (discs + rows.second.filter { it.name.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) } })
                .filter { scoped == null || it.source == scoped }
                .distinctBy { it.id }.sortedWith(compareBy({ !it.name.equals(q, true) }, { sources.indexOf(it.source) }))
            val biliEnabled = if (scoped != null) scoped == Source.Bilibili else cfg.isFeatureEnabled(Source.Bilibili, PlatformFeature.Search)
            val biliCount = result.hits.flatMap { it.all }.count { it.source == Source.Bilibili }
            _state.update {
                it.copy(
                    loading = false,
                    hits = result.hits,
                    errors = result.errors,
                    searched = true,
                    artists = matching,
                    albums = albums,
                    hasMoreBili = biliEnabled && biliCount >= 10,
                )
            }
            // Background-enrich ALL loaded un-enriched Bilibili hits smoothly without cap
            val pendingBili = result.hits.flatMap { it.all }
                .filter { it.source == Source.Bilibili && !it.isEnriched }
                .distinctBy { it.id }
            enrichBilibiliTracks(pendingBili)
        }
    }

    private fun enrichBilibiliTracks(tracks: List<app.qsmusic.core.model.Track>) {
        for (bt in tracks) {
            viewModelScope.launch {
                val enriched = runCatching { bilibiliEnricher.enrich(bt) }.getOrDefault(bt)
                if (enriched != bt) {
                    _state.update { cur ->
                        cur.copy(
                            hits = cur.hits.map { h ->
                                val np = if (h.primary.source == Source.Bilibili && h.primary.id == enriched.id) enriched else h.primary
                                val na = h.alternatives.map { a -> if (a.source == Source.Bilibili && a.id == enriched.id) enriched else a }
                                if (np === h.primary && na == h.alternatives) h else SearchHit(np, na)
                            },
                        )
                    }
                }
            }
        }
    }

    fun loadMoreBilibili() {
        val s = _state.value
        val q = s.query.trim()
        if (q.isEmpty() || s.loading || s.loadingMoreBili || !s.hasMoreBili) return
        if (s.filter != SearchFilter.All && s.filter != SearchFilter.Bilibili) return
        moreBiliJob = viewModelScope.launch {
            _state.update { it.copy(loadingMoreBili = true) }
            val nextPage = biliPage + 1
            val more = runCatching { bilibiliApi.searchSongs(q, limit = 20, page = nextPage) }.getOrDefault(emptyList())
            if (more.isEmpty()) {
                _state.update { it.copy(loadingMoreBili = false, hasMoreBili = false) }
                return@launch
            }
            biliPage = nextPage
            val existingIds = _state.value.hits.flatMap { it.all }.filter { it.source == Source.Bilibili }.map { it.id }.toSet()
            val peers = _state.value.hits.flatMap { it.all }.filter { it.source != Source.Bilibili }
            val fresh = more.filterNot { it.id in existingIds }.map { bilibiliEnricher.matchFromPeers(it, peers, q) }
            if (fresh.isNotEmpty()) {
                _state.update { cur ->
                    cur.copy(
                        hits = cur.hits + fresh.map { SearchHit(it) },
                        loadingMoreBili = false,
                        hasMoreBili = more.size >= 10,
                    )
                }
                enrichBilibiliTracks(fresh.filterNot { it.isEnriched })
            } else {
                _state.update { it.copy(loadingMoreBili = false, hasMoreBili = false) }
            }
        }
    }

    fun removeHistory(q: String) {
        val updated = _state.value.history.filterNot { it == q }
        saveHistory(updated)
        _state.update { it.copy(history = updated) }
    }

    fun clearHistory() {
        saveHistory(emptyList())
        _state.update { it.copy(history = emptyList()) }
    }

    fun play(hit: SearchHit) {
        val preferred = state.value.filter.source
        val track = preferred?.let { s -> hit.all.firstOrNull { it.source == s } }
            ?: hit.all.firstOrNull { it.source == Source.Netease }
            ?: hit.primary
        player.playTracks(listOf(track), 0, app.qsmusic.core.model.PlayContext(UiText.Search(), app.qsmusic.core.model.PlayContextKind.Search),
            sourceOverride = track.source.takeIf { track.lxId != null })
    }

    private fun loadHistory(): List<String> =
        prefs.getString(KEY_ITEMS, "").orEmpty().split(SEP).filter { it.isNotBlank() }

    private fun recordHistory(q: String): List<String> {
        val next = (listOf(q) + _state.value.history.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_HISTORY)
        saveHistory(next)
        return next
    }

    private fun saveHistory(list: List<String>) {
        prefs.edit().putString(KEY_ITEMS, list.joinToString(SEP)).apply()
    }

    private companion object {
        const val KEY_ITEMS = "items"
        const val SEP = "\u001F"
        const val MAX_HISTORY = 20
    }
}

/** Only show an artist when the query is (part of) their name, so song searches stay uncluttered. */
private fun ArtistProfile.matches(query: String): Boolean {
    val a = name.lowercase().filterNot { it.isWhitespace() }
    val q = query.lowercase().filterNot { it.isWhitespace() }
    return a.isNotEmpty() && (q.contains(a) || a.contains(q))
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
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    LaunchedEffect(enabledSources, lockedSource) {
        if (lockedSource == null && lockedLxId == null) {
            val activeSource = state.filter.source
            if (activeSource != null && activeSource !in enabledSources) vm.onFilterChange(SearchFilter.All)
        }
    }

    LaunchedEffect(state.kind, state.filter) { listState.scrollToItem(0) }
    LaunchedEffect(listState, state.visibleHits.size, state.hasMoreBili) {
        androidx.compose.runtime.snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last to info.totalItemsCount
        }.distinctUntilChanged().collect { (last, total) ->
            if (state.searched && state.hasMoreBili && total > 0 && last >= total - 6) {
                vm.loadMoreBilibili()
            }
        }
    }
    val showFloatingSearch by remember { derivedStateOf { listState.firstVisibleItemIndex >= 2 } }
    var floatingExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(showFloatingSearch) { if (!showFloatingSearch) floatingExpanded = false }

    val pageBackdrop = rememberLayerBackdrop()
    BoxWithConstraints(Modifier.fillMaxSize().background(Qs.colors.background)) {
        val floatMaxWidth = (maxWidth - 140.dp).coerceAtLeast(160.dp)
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
                Row(
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Qs.colors.fill)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_search), null, tint = Qs.colors.secondaryLabel, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f)) {
                        if (state.query.isEmpty()) {
                            Text(
                                (lockedSource?.label ?: state.lx?.name)?.let { UiText.SearchInPlatform(it) } ?: UiText.SongsArtistsAlbums(),
                                color = Qs.colors.secondaryLabel,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        BasicTextField(
                            value = state.query,
                            onValueChange = vm::onQueryChange,
                            singleLine = true,
                            visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
                            cursorBrush = SolidColor(Qs.colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (state.query.isNotEmpty()) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = UiText.Clear(),
                            tint = Qs.colors.secondaryLabel,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { vm.onQueryChange("") }
                                .padding(4.dp)
                                .size(16.dp),
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(10.dp)) }
            if (!state.loading && !state.searched && state.history.isNotEmpty()) {
                item(key = "history") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                UiText.RecentSearches(),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Qs.colors.label,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                UiText.ClearAll(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Qs.colors.secondaryLabel,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = vm::clearHistory)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.history.forEach { term ->
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Qs.colors.fill)
                                        .clickable { focus.clearFocus(); vm.searchQuery(term) }
                                        .padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        term,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Qs.colors.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        painterResource(R.drawable.ic_close),
                                        contentDescription = UiText.Delete(),
                                        tint = Qs.colors.tertiaryLabel,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { vm.removeHistory(term) }
                                            .padding(2.dp)
                                            .size(13.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            state.errors.filterKeys { state.filter.source == null || it == state.filter.source }
                .filterValues { state.kind == ResultKind.All || state.kind == ResultKind.Songs }
                .forEach { (source, message) ->
                item {
                    Text(
                        "${source.label}：$message",
                        style = MaterialTheme.typography.bodySmall,
                        color = Qs.colors.accent,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
            if (state.loading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Qs.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    }
                }
            } else if (state.searched && state.visibleHits.isEmpty() && state.visibleArtists.isEmpty() && state.visibleAlbums.isEmpty()) {
                item { EmptyState(UiText.NoResults(), "") }
            }
            if (!state.loading) {
                items(state.visibleAlbums, key = { "album:" + it.id }) { album ->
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
                items(state.visibleArtists, key = { "artist:" + it.id }) { artist ->
                    Box(Modifier.animateItem()) { ArtistRow(artist) { state.lx?.let { onLxArtist?.invoke(artist.id, it.id) } ?: onOpenArtist(artist) } }
                }
            }
            items(state.visibleHits, key = { it.primary.key }) { hit ->
                Box(Modifier.animateItem()) {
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
                                onClick = { vm.play(hit) },
                            )
                        }
                    } else {
                        TrackRow(
                            track = hit.primary,
                            sources = hit.sources,
                            isCurrent = hit.all.any { it.key == currentKey },
                            onClick = { vm.play(hit) },
                        )
                    }
                }
            }
            if (state.loadingMoreBili) {
                item(key = "loadingMoreBili") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Qs.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showFloatingSearch,
            enter = fadeIn() + scaleIn(initialScale = 0.8f, animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f)),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = contentPadding.calculateTopPadding() + 12.dp, start = 16.dp),
        ) {
            ExpandableGlassSearch(
                backdrop = pageBackdrop,
                expanded = floatingExpanded,
                query = state.query,
                onQueryChange = vm::onQueryChange,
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
