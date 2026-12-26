package app.qsmusic.feature.search

import app.qsmusic.core.data.artist.CatalogSearchOutcome
import app.qsmusic.core.data.lx.LxEntry
import app.qsmusic.core.data.search.SourceSearchOutcome
import app.qsmusic.core.data.search.mergeUnifiedTracks
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.SearchHit
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.data.search.sameSongAs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SearchOutcomeState {
    data object Idle : SearchOutcomeState
    data class Loading(val showIndicator: Boolean, val canCancel: Boolean) : SearchOutcomeState
    data object StoppedWithResults : SearchOutcomeState
    data object NoEnabledSources : SearchOutcomeState
    data class AllFailed(
        val primaryDetail: DiagnosticDetail,
        val diagnostics: List<DiagnosticDetail>,
    ) : SearchOutcomeState

    data class PartialSuccess(
        val failedSources: List<Source>,
        val diagnostics: List<DiagnosticDetail>,
        val retryingFailed: Boolean,
    ) : SearchOutcomeState

    data class PartialEmptyWithFailures(
        val failedSources: List<Source>,
        val diagnostics: List<DiagnosticDetail>,
        val retryingFailed: Boolean,
    ) : SearchOutcomeState

    data class FilteredEmpty(
        val hasFailures: Boolean,
        val failedSources: List<Source>,
        val diagnostics: List<DiagnosticDetail>,
        val retryingFailed: Boolean,
    ) : SearchOutcomeState

    data class TrueEmpty(val kind: ResultKind) : SearchOutcomeState
    data class Unknown(
        val hasItems: Boolean,
        val failedSources: List<Source>,
        val diagnostics: List<DiagnosticDetail>,
    ) : SearchOutcomeState

    data object Complete : SearchOutcomeState
}

fun mergeRetryHitsPreservingOrder(
    existingHits: List<SearchHit>,
    query: String,
    newlySucceededTracks: Map<Source, List<Track>>,
    searchPriority: List<Source>,
    playbackPriority: List<Source>,
    matchBilibili: (Track, List<Track>, String) -> Track = { t, _, _ -> t },
): List<SearchHit> {
    if (newlySucceededTracks.isEmpty()) return existingHits
    val existingPeers = existingHits.flatMap { it.all }.filter { it.source != Source.Bilibili }
    val updated = existingHits.map { it.primary to it.alternatives.toMutableList() }.toMutableList()
    val unmatchedBySource = linkedMapOf<Source, MutableList<Track>>()

    for ((source, tracks) in newlySucceededTracks) {
        val normalized = if (source == Source.Bilibili) {
            tracks.map { matchBilibili(it, existingPeers, query) }
        } else tracks
        for (track in normalized) {
            val idx = updated.indexOfFirst { (primary, alts) ->
                val all = listOf(primary) + alts
                all.none { it.source == track.source } &&
                    primary.sameSongAs(track, 5_000L)
            }
            if (idx >= 0) {
                updated[idx].second.add(track)
            } else {
                unmatchedBySource.getOrPut(source) { mutableListOf() }.add(track)
            }
        }
    }

    val preserved = updated.map { (primary, alts) -> SearchHit(primary, alts.toList()) }
    if (unmatchedBySource.isEmpty()) return preserved
    val freshHits = mergeUnifiedTracks(
        query = query,
        succeededTracks = unmatchedBySource,
        searchPriority = searchPriority,
        playbackPriority = playbackPriority,
        matchBilibili = matchBilibili,
    )
    return preserved + freshHits
}

/** Keep displayed recording keys stable even if a late provider supplies a higher-priority equivalent. */
internal fun preservePreviewOrder(preview: List<SearchHit>, complete: List<SearchHit>): List<SearchHit> {
    if (preview.isEmpty()) return complete
    val rest = complete.toMutableList()
    val pinned = preview.mapNotNull { row ->
        val index = rest.indexOfFirst { hit -> hit.all.any { it.key == row.primary.key } }
        if (index < 0) return@mapNotNull null
        val hit = rest.removeAt(index)
        val primary = hit.all.first { it.key == row.primary.key }
        SearchHit(primary, hit.all.filterNot { it.key == primary.key })
    }
    return pinned + rest
}

fun evaluateSearchOutcome(state: SearchUiState): SearchOutcomeState =
    evaluateSearchOutcome(state, state.visibleHits.size + state.visibleArtists.size + state.visibleAlbums.size)

internal fun evaluateSearchOutcome(state: SearchUiState, visibleCount: Int): SearchOutcomeState {
    if (state.loading) {
        return SearchOutcomeState.Loading(
            showIndicator = state.showLoadingIndicator,
            canCancel = state.canCancelSearch,
        )
    }
    if (!state.searched) return SearchOutcomeState.Idle
    if (state.previewStopped) return SearchOutcomeState.StoppedWithResults
    if (state.attemptedSongSources.isEmpty() && state.attemptedCatalogSources.isEmpty() && !state.directResolved) {
        return SearchOutcomeState.NoEnabledSources
    }

    val activeSource = state.filter.source
    val lx = state.lx
    fun matchesScope(source: Source): Boolean = when {
        lx != null -> lx.supports(source)
        activeSource != null -> source == activeSource
        else -> true
    }

    val rawTotalCount = state.hits.size + state.artists.size + state.albums.size

    val relevantSongAttempted = if (state.kind == ResultKind.All || state.kind == ResultKind.Songs) {
        state.attemptedSongSources.filter(::matchesScope)
    } else emptyList()
    val relevantCatalogAttempted = if (state.kind != ResultKind.Songs) {
        state.attemptedCatalogSources.filter(::matchesScope)
    } else emptyList()

    val relevantSongSucceeded = if (state.kind == ResultKind.All || state.kind == ResultKind.Songs) {
        state.succeededSongSources.filter(::matchesScope)
    } else emptyList()
    val relevantCatalogSucceeded = if (state.kind != ResultKind.Songs) {
        state.succeededCatalogSources.filter(::matchesScope)
    } else emptyList()

    val relevantFailures = linkedMapOf<Source, DiagnosticDetail>()
    if (state.kind == ResultKind.All || state.kind == ResultKind.Songs) {
        state.songFailures.filterKeys(::matchesScope).forEach { (s, d) -> relevantFailures[s] = d }
    }
    if (state.kind != ResultKind.Songs) {
        state.catalogFailures.filterKeys(::matchesScope).forEach { (s, d) -> relevantFailures.putIfAbsent(s, d) }
    }

    val failedList = relevantFailures.keys.toList()
    val diagnostics = relevantFailures.values.toList()
    val anyRelevantAttempted = (relevantSongAttempted + relevantCatalogAttempted).distinct()
    val anyRelevantSucceeded = (relevantSongSucceeded + relevantCatalogSucceeded).distinct()

    if (state.outcomeUnknown) {
        return SearchOutcomeState.Unknown(
            hasItems = visibleCount > 0,
            failedSources = failedList,
            diagnostics = diagnostics,
        )
    }

    if (visibleCount > 0) {
        return if (failedList.isNotEmpty()) {
            SearchOutcomeState.PartialSuccess(
                failedSources = failedList,
                diagnostics = diagnostics,
                retryingFailed = state.retryingFailed,
            )
        } else {
            SearchOutcomeState.Complete
        }
    }

    val hasClearableFilter = state.hasClearableFilter
    if (rawTotalCount > 0 && hasClearableFilter) {
        val allFailures = (state.songFailures + state.catalogFailures)
        return SearchOutcomeState.FilteredEmpty(
            hasFailures = allFailures.isNotEmpty(),
            failedSources = allFailures.keys.toList(),
            diagnostics = allFailures.values.toList(),
            retryingFailed = state.retryingFailed,
        )
    }

    if (anyRelevantAttempted.isNotEmpty() && anyRelevantSucceeded.isEmpty() && failedList.isNotEmpty()) {
        val primary = pickPrimaryDiagnostic(diagnostics)
        return SearchOutcomeState.AllFailed(primaryDetail = primary, diagnostics = diagnostics)
    }

    if (failedList.isNotEmpty()) {
        return SearchOutcomeState.PartialEmptyWithFailures(
            failedSources = failedList,
            diagnostics = diagnostics,
            retryingFailed = state.retryingFailed,
        )
    }

    if (anyRelevantAttempted.isEmpty() && !state.directResolved) {
        return if (rawTotalCount > 0 && hasClearableFilter) {
            SearchOutcomeState.FilteredEmpty(false, emptyList(), emptyList(), state.retryingFailed)
        } else {
            SearchOutcomeState.TrueEmpty(state.kind)
        }
    }

    return SearchOutcomeState.TrueEmpty(state.kind)
}

internal fun shouldShowSearchBrokenWave(outcome: SearchOutcomeState): Boolean =
    outcome is SearchOutcomeState.AllFailed

private fun pickPrimaryDiagnostic(details: List<DiagnosticDetail>): DiagnosticDetail {
    if (details.isEmpty()) return DiagnosticDetail(kind = FailureKind.Unknown)
    val distinctKinds = details.map { it.kind }.distinct()
    if (distinctKinds.size == 1) return DiagnosticDetail(kind = distinctKinds.first())
    val priority = listOf(
        FailureKind.Network,
        FailureKind.Timeout,
        FailureKind.ServerUnavailable,
        FailureKind.RateLimited,
        FailureKind.AuthExpired,
        FailureKind.AuthRequired,
    )
    val chosen = priority.firstOrNull { it in distinctKinds } ?: FailureKind.Unknown
    return DiagnosticDetail(kind = chosen)
}

internal fun ArtistProfile.matchesSearchQuery(query: String): Boolean {
    val a = name.lowercase().filterNot { it.isWhitespace() }
    val q = query.lowercase().filterNot { it.isWhitespace() }
    return a.isNotEmpty() && (q.contains(a) || a.contains(q))
}

class SearchSessionController(
    private val scope: CoroutineScope,
    initialHistory: List<String> = emptyList(),
    private val resolveSources: suspend (locked: Source?, lx: LxEntry?) -> SearchSourceConfig,
    private val querySongSources: suspend (query: String, sources: List<Source>, allowDirectLink: Boolean, onSongs: (Source, List<Track>) -> Unit) -> SourceSearchOutcome,
    private val queryCatalogSources: suspend (query: String, sources: List<Source>) -> CatalogSearchOutcome,
    private val relatedFromTracks: (List<Track>) -> Pair<List<ArtistProfile>, List<Album>>,
    private val mergeTracks: (String, Map<Source, List<Track>>, List<Source>, List<Source>) -> List<SearchHit>,
    private val matchBilibiliPeer: (Track, List<Track>, String) -> Track = { t, _, _ -> t },
    private val enrichBilibiliTrack: suspend (Track) -> Track = { it },
    private val loadBilibiliPage: suspend (query: String, page: Int) -> List<Track> = { _, _ -> emptyList() },
    private val persistHistory: (List<String>) -> Unit = {},
    private val slowIndicatorDelayMs: Long = 300L,
    private val cancelHintDelayMs: Long = 3_000L,
) {
    data class SearchSourceConfig(
        val sources: List<Source>,
        val searchPriority: List<Source>,
        val playbackPriority: List<Source>,
        val bilibiliEnabled: Boolean,
    )

    private val _state = MutableStateFlow(SearchUiState(history = initialHistory))
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var activeGeneration: Long = 0L
    private var searchJob: Job? = null
    private var retryJob: Job? = null
    private var moreBiliJob: Job? = null
    private val enrichJobs = mutableListOf<Job>()
    private var slowTimerJob: Job? = null
    private var cancelTimerJob: Job? = null
    private var biliPage: Int = 1
    private var lockedSource: Source? = null
    private var lastConfig: SearchSourceConfig? = null

    private fun nextGeneration(): Long {
        activeGeneration += 1L
        return activeGeneration
    }

    private fun cancelInFlightJobs() {
        searchJob?.cancel()
        retryJob?.cancel()
        moreBiliJob?.cancel()
        enrichJobs.forEach { it.cancel() }
        enrichJobs.clear()
        slowTimerJob?.cancel()
        cancelTimerJob?.cancel()
        searchJob = null
        retryJob = null
        moreBiliJob = null
        slowTimerJob = null
        cancelTimerJob = null
    }

    fun setLockedSource(source: Source?) {
        if (lockedSource == source) return
        lockedSource = source
        val f = SearchFilter.entries.firstOrNull { it.source == source } ?: SearchFilter.All
        val hadSearch = _state.value.searched || _state.value.loading
        if (hadSearch) {
            nextGeneration()
            cancelInFlightJobs()
        }
        _state.update {
            it.copy(
                lockedSource = source,
                filter = f,
                lx = null,
            )
        }
        if (hadSearch && _state.value.submittedQuery.isNotBlank()) {
            submit(queryOverride = _state.value.submittedQuery, recordInHistory = false)
        }
    }

    fun onQueryChange(q: String) {
        if (q.isEmpty()) {
            nextGeneration()
            cancelInFlightJobs()
            biliPage = 1
            _state.update { s ->
                s.copy(
                    query = "",
                    submittedQuery = "",
                    previewStopped = false,
                    previewSize = 0,
                    loading = false,
                    showLoadingIndicator = false,
                    canCancelSearch = false,
                    searched = false,
                    directResolved = false,
                    outcomeUnknown = false,
                    hits = emptyList(),
                    artists = emptyList(),
                    albums = emptyList(),
                    errors = emptyMap(),
                    attemptedSongSources = emptyList(),
                    succeededSongSources = emptySet(),
                    succeededSongTracks = emptyMap(),
                    songFailures = emptyMap(),
                    attemptedCatalogSources = emptyList(),
                    succeededCatalogSources = emptySet(),
                    catalogFailures = emptyMap(),
                    retryingFailed = false,
                    loadingMoreBili = false,
                    hasMoreBili = false,
                    biliMoreError = null,
                    pendingBiliRetryPage = null,
                )
            }
        } else {
            _state.update { it.copy(query = q) }
        }
    }

    fun onKind(kind: ResultKind) = _state.update { it.copy(kind = kind) }

    fun onLx(entry: LxEntry?) {
        val previous = _state.value
        val scopeChanged = previous.lx?.source != entry?.source
        _state.update { it.copy(filter = SearchFilter.All, lx = entry) }
        if (scopeChanged && (previous.searched || previous.loading) && previous.submittedQuery.isNotBlank()) {
            submit(queryOverride = previous.submittedQuery, recordInHistory = false)
        }
    }

    fun onFilterChange(f: SearchFilter) {
        val previous = _state.value
        _state.update { it.copy(filter = f, lx = null) }
        if (previous.lx != null && (previous.searched || previous.loading) && previous.submittedQuery.isNotBlank()) {
            submit(queryOverride = previous.submittedQuery, recordInHistory = false)
        }
    }

    fun clearActiveFilter() {
        val cur = _state.value
        val nextFilter = lockedSource?.let { src -> SearchFilter.entries.firstOrNull { it.source == src } } ?: SearchFilter.All
        val lxCleared = cur.lx != null && lockedSource == null
        _state.update {
            it.copy(
                kind = ResultKind.All,
                filter = nextFilter,
                lx = if (lockedSource == null) null else it.lx,
            )
        }
        if (lxCleared && cur.submittedQuery.isNotBlank()) {
            submit(queryOverride = cur.submittedQuery, recordInHistory = false)
        }
    }

    fun searchQuery(q: String) {
        _state.update { it.copy(query = q) }
        submit(recordInHistory = true)
    }

    fun search() = submit(recordInHistory = true)

    fun retryAll() {
        val q = _state.value.submittedQuery.ifBlank { _state.value.query.trim() }
        if (q.isEmpty() || _state.value.loading) return
        submit(queryOverride = q, recordInHistory = false)
    }

    fun cancelSearch() {
        if (!_state.value.loading && !_state.value.retryingFailed) return
        nextGeneration()
        cancelInFlightJobs()
        _state.update {
            it.copy(
                loading = false,
                showLoadingIndicator = false,
                canCancelSearch = false,
                retryingFailed = false,
                previewStopped = it.loading && it.previewSize > 0,
            )
        }
    }

    private fun submit(queryOverride: String? = null, recordInHistory: Boolean) {
        val q = (queryOverride ?: _state.value.query).trim()
        if (q.isEmpty()) return
        val gen = nextGeneration()
        cancelInFlightJobs()
        biliPage = 1
        val updatedHistory = if (recordInHistory) recordHistory(q) else _state.value.history

        _state.update {
            it.copy(
                submittedQuery = q,
                previewStopped = false,
                loading = true,
                searched = false,
                hits = emptyList(),
                previewSize = 0,
                artists = emptyList(),
                albums = emptyList(),
                attemptedSongSources = emptyList(),
                succeededSongSources = emptySet(),
                succeededSongTracks = emptyMap(),
                songFailures = emptyMap(),
                attemptedCatalogSources = emptyList(),
                succeededCatalogSources = emptySet(),
                catalogFailures = emptyMap(),
                showLoadingIndicator = slowIndicatorDelayMs <= 0L,
                canCancelSearch = false,
                history = updatedHistory,
                directResolved = false,
                outcomeUnknown = false,
                retryingFailed = false,
                loadingMoreBili = false,
                hasMoreBili = false,
                biliMoreError = null,
                pendingBiliRetryPage = null,
            )
        }

        if (slowIndicatorDelayMs > 0L) {
            slowTimerJob = scope.launch {
                delay(slowIndicatorDelayMs)
                if (activeGeneration == gen && _state.value.loading) {
                    _state.update { it.copy(showLoadingIndicator = true) }
                }
            }
        }
        if (cancelHintDelayMs > 0L) {
            cancelTimerJob = scope.launch {
                delay(cancelHintDelayMs)
                if (activeGeneration == gen && _state.value.loading) {
                    _state.update { it.copy(canCancelSearch = true) }
                }
            }
        }

        searchJob = scope.launch {
            val scoped = lockedSource ?: _state.value.lx?.source
            val cfg = resolveSources(scoped, _state.value.lx)
            if (activeGeneration != gen) return@launch
            lastConfig = cfg
            val sources = cfg.sources

            if (sources.isEmpty()) {
                slowTimerJob?.cancel()
                cancelTimerJob?.cancel()
                _state.update {
                    it.copy(
                        loading = false,
                        showLoadingIndicator = false,
                        canCancelSearch = false,
                        searched = true,
                        hits = emptyList(),
                        artists = emptyList(),
                        albums = emptyList(),
                        errors = emptyMap(),
                        attemptedSongSources = emptyList(),
                        succeededSongSources = emptySet(),
                        succeededSongTracks = emptyMap(),
                        songFailures = emptyMap(),
                        attemptedCatalogSources = emptyList(),
                        succeededCatalogSources = emptySet(),
                        catalogFailures = emptyMap(),
                        hasMoreBili = false,
                    )
                }
                return@launch
            }

            val catalogDeferred = async {
                try {
                    queryCatalogSources(q, sources)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    CatalogSearchOutcome(
                        artists = emptyList(),
                        albums = emptyList(),
                        attemptedSources = sources,
                        succeededSources = emptySet(),
                        failedSources = sources.associateWith { DiagnosticDetail(it, FailureKind.Unknown) },
                    )
                }
            }
            // Coalesce nearby providers; a fast complete response skips the preview entirely.
            // Callbacks run in the query scope on the controller dispatcher.
            val early = linkedMapOf<Source, List<Track>>()
            var previewJob: Job? = null
            val songOutcome = try {
                querySongSources(q, sources, true) { source, tracks ->
                    if (activeGeneration == gen && tracks.isNotEmpty()) {
                        early[source] = tracks
                        if (previewJob == null) previewJob = launch {
                            delay(100)
                            if (activeGeneration == gen && _state.value.loading) {
                                val snapshot = early.toMap()
                                val preview = mergeTracks(q, snapshot, cfg.searchPriority, cfg.playbackPriority).take(5)
                                _state.update { current ->
                                    current.copy(
                                        hits = preview,
                                        previewSize = preview.size,
                                        searched = preview.isNotEmpty(),
                                        attemptedSongSources = sources,
                                        succeededSongSources = snapshot.keys,
                                        succeededSongTracks = snapshot,
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SourceSearchOutcome(
                    attemptedSources = sources,
                    succeededTracks = emptyMap(),
                    failedSources = sources.associateWith { DiagnosticDetail(it, FailureKind.Unknown) },
                )
            }
            // Providers do not all emit progress (direct links in particular).
            // Let songs appear while the catalog is pending, even without a callback.
            previewJob?.cancel()
            if (activeGeneration != gen) return@launch
            val mergedHits = if (songOutcome.directResolved) songOutcome.directHits else
                preservePreviewOrder(
                    _state.value.hits,
                    mergeTracks(q, songOutcome.succeededTracks, cfg.searchPriority, cfg.playbackPriority),
                )
            if (mergedHits.isNotEmpty() && !catalogDeferred.isCompleted && _state.value.hits.isEmpty()) {
                previewJob = launch preview@{
                    // Preserve the fast path when the catalog is ready on the next dispatch.
                    delay(100)
                    if (activeGeneration != gen || !_state.value.loading) return@preview
                    val preview = mergedHits.take(5)
                    _state.update {
                        it.copy(
                            hits = preview,
                            previewSize = preview.size,
                            searched = true,
                            attemptedSongSources = songOutcome.attemptedSources,
                            succeededSongSources = songOutcome.succeededTracks.keys,
                            succeededSongTracks = songOutcome.succeededTracks,
                        )
                    }
                }
            }
            val catalogOutcome = catalogDeferred.await()
            previewJob?.cancel()
            if (activeGeneration != gen) return@launch

            slowTimerJob?.cancel()
            cancelTimerJob?.cancel()

            val related = relatedFromTracks(mergedHits.flatMap { it.all })
            val matchingArtists = (catalogOutcome.artists + related.first)
                .filter { it.matchesSearchQuery(q) && (scoped == null || it.source == scoped) }
                .distinctBy { it.id }
                .sortedBy { srcIndex(sources, it.source) }
            val matchingAlbums = (
                catalogOutcome.albums + related.second.filter {
                    it.name.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) }
                }
            )
                .filter { scoped == null || it.source == scoped }
                .distinctBy { it.id }
                .sortedWith(compareBy({ !it.name.equals(q, true) }, { srcIndex(sources, it.source) }))

            val biliCount = songOutcome.succeededTracks[Source.Bilibili]?.size ?: 0
            _state.update {
                it.copy(
                    loading = false,
                    showLoadingIndicator = false,
                    canCancelSearch = false,
                    searched = true,
                    directResolved = songOutcome.directResolved,
                    hits = mergedHits,
                    artists = matchingArtists,
                    albums = matchingAlbums,
                    errors = emptyMap(),
                    attemptedSongSources = songOutcome.attemptedSources,
                    succeededSongSources = songOutcome.succeededTracks.keys,
                    succeededSongTracks = songOutcome.succeededTracks,
                    songFailures = songOutcome.failedSources,
                    attemptedCatalogSources = catalogOutcome.attemptedSources,
                    succeededCatalogSources = catalogOutcome.succeededSources,
                    catalogFailures = catalogOutcome.failedSources,
                    hasMoreBili = !songOutcome.directResolved && cfg.bilibiliEnabled && biliCount >= 10,
                )
            }

            val pendingBili = mergedHits.flatMap { it.all }
                .filter { it.source == Source.Bilibili && !it.isEnriched }
                .distinctBy { it.id }
            launchBiliEnrichment(gen, pendingBili)
        }
    }

    fun retryFailedSources() {
        val cur = _state.value
        if (cur.loading || cur.retryingFailed || !cur.searched) return
        val q = cur.submittedQuery.trim()
        if (q.isEmpty()) return

        val filterSource = cur.filter.source
        val lx = cur.lx
        fun inScope(s: Source): Boolean = when {
            lx != null -> lx.supports(s)
            filterSource != null -> s == filterSource
            else -> true
        }
        val songFailedToRetry = cur.songFailures.keys.filter(::inScope)
        val catalogFailedToRetry = cur.catalogFailures.keys.filter(::inScope)
        if (songFailedToRetry.isEmpty() && catalogFailedToRetry.isEmpty()) return

        val gen = activeGeneration
        _state.update { it.copy(retryingFailed = true) }
        retryJob?.cancel()
        retryJob = scope.launch {
            try {
                val scoped = lockedSource ?: _state.value.lx?.source
                val cfg = lastConfig ?: resolveSources(scoped, _state.value.lx)
                if (activeGeneration != gen) return@launch

                val songDeferred = if (songFailedToRetry.isNotEmpty()) {
                    async {
                        try {
                            querySongSources(q, songFailedToRetry, false) { _, _ -> }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            SourceSearchOutcome(
                                attemptedSources = songFailedToRetry,
                                succeededTracks = emptyMap(),
                                failedSources = songFailedToRetry.associateWith { DiagnosticDetail(it, FailureKind.Unknown) },
                            )
                        }
                    }
                } else null

                val catalogDeferred = if (catalogFailedToRetry.isNotEmpty()) {
                    async {
                        try {
                            queryCatalogSources(q, catalogFailedToRetry)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            CatalogSearchOutcome(
                                artists = emptyList(),
                                albums = emptyList(),
                                attemptedSources = catalogFailedToRetry,
                                succeededSources = emptySet(),
                                failedSources = catalogFailedToRetry.associateWith { DiagnosticDetail(it, FailureKind.Unknown) },
                            )
                        }
                    }
                } else null

                val songOutcome = songDeferred?.await()
                val catalogOutcome = catalogDeferred?.await()
                if (activeGeneration != gen) return@launch

                var newlyAddedBili: List<Track> = emptyList()
                _state.update { latest ->
                    if (activeGeneration != gen) return@update latest
                    val nextSucceededSongTracks = linkedMapOf<Source, List<Track>>().apply {
                        putAll(latest.succeededSongTracks)
                        songOutcome?.succeededTracks?.forEach { (s, list) -> put(s, list) }
                    }
                    val nextSongFailures = linkedMapOf<Source, DiagnosticDetail>().apply {
                        putAll(latest.songFailures)
                        songOutcome?.succeededTracks?.keys?.forEach { remove(it) }
                        songOutcome?.failedSources?.forEach { (s, d) -> put(s, d) }
                    }
                    val nextHits = if (songOutcome != null && songOutcome.succeededTracks.isNotEmpty()) {
                        if (latest.hits.isEmpty()) {
                            mergeTracks(q, nextSucceededSongTracks, cfg.searchPriority, cfg.playbackPriority)
                        } else {
                            mergeRetryHitsPreservingOrder(
                                existingHits = latest.hits,
                                query = q,
                                newlySucceededTracks = songOutcome.succeededTracks,
                                searchPriority = cfg.searchPriority,
                                playbackPriority = cfg.playbackPriority,
                                matchBilibili = matchBilibiliPeer,
                            )
                        }
                    } else latest.hits

                    newlyAddedBili = songOutcome?.succeededTracks?.get(Source.Bilibili).orEmpty()
                        .filterNot { it.isEnriched }

                    val nextCatalogSucceeded = latest.succeededCatalogSources + catalogOutcome?.succeededSources.orEmpty()
                    val nextCatalogFailures = linkedMapOf<Source, DiagnosticDetail>().apply {
                        putAll(latest.catalogFailures)
                        catalogOutcome?.succeededSources?.forEach { remove(it) }
                        catalogOutcome?.failedSources?.forEach { (s, d) -> put(s, d) }
                    }
                    val related = relatedFromTracks(songOutcome?.succeededTracks?.values?.flatten().orEmpty())
                    val extraArtists = (catalogOutcome?.artists.orEmpty() + related.first)
                        .filter { it.matchesSearchQuery(q) && (scoped == null || it.source == scoped) }
                    val extraAlbums = (
                        catalogOutcome?.albums.orEmpty() + related.second.filter {
                            it.name.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) }
                        }
                    ).filter { scoped == null || it.source == scoped }

                    val nextArtists = (latest.artists + extraArtists).distinctBy { it.id }
                    val nextAlbums = (latest.albums + extraAlbums).distinctBy { it.id }
                    val biliCount = nextSucceededSongTracks[Source.Bilibili]?.size ?: 0

                    latest.copy(
                        retryingFailed = false,
                        hits = nextHits,
                        artists = nextArtists,
                        albums = nextAlbums,
                        succeededSongSources = nextSucceededSongTracks.keys,
                        succeededSongTracks = nextSucceededSongTracks,
                        songFailures = nextSongFailures,
                        succeededCatalogSources = nextCatalogSucceeded,
                        catalogFailures = nextCatalogFailures,
                        hasMoreBili = latest.hasMoreBili || (cfg.bilibiliEnabled && biliCount >= 10),
                    )
                }

                if (newlyAddedBili.isNotEmpty()) {
                    launchBiliEnrichment(gen, newlyAddedBili.distinctBy { it.id })
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (activeGeneration == gen) {
                    _state.update { it.copy(retryingFailed = false) }
                }
            }
        }
    }

    private fun launchBiliEnrichment(gen: Long, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val pending = mutableMapOf<String, Track>()
        var flush: Job? = null
        enrichJobs += scope.launch {
            for (bt in tracks) launch enrich@{
                val enriched = try {
                    enrichBilibiliTrack(bt)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    bt
                }
                if (activeGeneration != gen || enriched == bt) return@enrich
                pending[enriched.id] = enriched
                if (flush?.isActive != true) flush = launch {
                    delay(50)
                    if (activeGeneration == gen) {
                        val batch = pending.toMap()
                        pending.clear()
                        fun updated(t: Track) = if (t.source == Source.Bilibili) batch[t.id] ?: t else t
                        _state.update { cur ->
                            cur.copy(hits = cur.hits.map { hit ->
                                val primary = updated(hit.primary)
                                val alternatives = hit.alternatives.map(::updated)
                                if (primary === hit.primary && alternatives == hit.alternatives) hit
                                else SearchHit(primary, alternatives)
                            })
                        }
                    }
                }
            }
        }
    }

    fun loadMoreBilibili(manualRetry: Boolean = false) {
        val s = _state.value
        val q = s.submittedQuery.trim()
        if (q.isEmpty() || s.loading || s.loadingMoreBili || !s.hasMoreBili) return
        if (!manualRetry && s.biliMoreError != null) return
        if (s.filter != SearchFilter.All && s.filter != SearchFilter.Bilibili) return
        if (s.kind != ResultKind.All && s.kind != ResultKind.Songs) return
        if (s.lx?.supports(Source.Bilibili) == false) return
        val gen = activeGeneration
        val targetPage = s.pendingBiliRetryPage ?: (biliPage + 1)

        _state.update { it.copy(loadingMoreBili = true, biliMoreError = null) }
        moreBiliJob?.cancel()
        moreBiliJob = scope.launch {
            val outcome = try {
                Result.success(loadBilibiliPage(q, targetPage))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (activeGeneration != gen) return@launch

            outcome.fold(
                onSuccess = { more ->
                    if (more.isEmpty()) {
                        _state.update {
                            if (activeGeneration != gen) return@update it
                            it.copy(
                                loadingMoreBili = false,
                                hasMoreBili = false,
                                biliMoreError = null,
                                pendingBiliRetryPage = null,
                            )
                        }
                        return@launch
                    }
                    biliPage = targetPage
                    val existingIds = _state.value.hits.flatMap { it.all }
                        .filter { it.source == Source.Bilibili }.map { it.id }.toSet()
                    val peers = _state.value.hits.flatMap { it.all }.filter { it.source != Source.Bilibili }
                    val fresh = more.distinctBy { it.id }.filterNot { it.id in existingIds }.map { matchBilibiliPeer(it, peers, q) }
                    _state.update { cur ->
                        if (activeGeneration != gen) return@update cur
                        cur.copy(
                            hits = if (fresh.isNotEmpty()) cur.hits + fresh.map { SearchHit(it) } else cur.hits,
                            loadingMoreBili = false,
                            hasMoreBili = more.size >= 10 && fresh.isNotEmpty(),
                            biliMoreError = null,
                            pendingBiliRetryPage = null,
                        )
                    }
                    if (fresh.isNotEmpty()) {
                        launchBiliEnrichment(gen, fresh.filterNot { it.isEnriched })
                    }
                },
                onFailure = { err ->
                    val detail = app.qsmusic.core.data.classifyDataError(err, Source.Bilibili)
                    _state.update { cur ->
                        if (activeGeneration != gen) return@update cur
                        cur.copy(
                            loadingMoreBili = false,
                            hasMoreBili = true,
                            biliMoreError = detail,
                            pendingBiliRetryPage = targetPage,
                        )
                    }
                },
            )
        }
    }

    fun removeHistory(q: String) {
        val updated = _state.value.history.filterNot { it == q }
        persistHistory(updated)
        _state.update { it.copy(history = updated) }
    }

    fun clearHistory() {
        persistHistory(emptyList())
        _state.update { it.copy(history = emptyList()) }
    }

    private fun recordHistory(q: String): List<String> {
        val next = (listOf(q) + _state.value.history.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_HISTORY)
        persistHistory(next)
        return next
    }

    private fun srcIndex(sources: List<Source>, s: Source): Int {
        val i = sources.indexOf(s)
        return if (i >= 0) i else Int.MAX_VALUE
    }

    companion object {
        const val MAX_HISTORY = 20
    }
}
