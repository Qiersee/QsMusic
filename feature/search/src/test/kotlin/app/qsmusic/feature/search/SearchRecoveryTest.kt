package app.qsmusic.feature.search

import app.qsmusic.core.data.artist.CatalogSearchOutcome
import app.qsmusic.core.data.search.SourceSearchOutcome
import app.qsmusic.core.data.search.mergeUnifiedTracks
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class SearchRecoveryTest {
    private suspend fun awaitUntil(
        description: String,
        timeoutMs: Long = 3_000L,
        predicate: () -> Boolean,
    ) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                yield()
                delay(5)
            }
        }
        assertTrue("Condition not met: $description", predicate())
    }

    private fun track(source: Source, id: String, title: String, artist: String = "Singer", durationMs: Long = 200_000L) =
        Track(source, id, title, listOf(Artist("a_$artist", artist)), "Alb", null, durationMs)

    private val defaultPriority = listOf(Source.Netease, Source.QQ, Source.Spotify, Source.Bilibili)

    private fun emptyCatalog(sources: List<Source>) =
        CatalogSearchOutcome(emptyList(), emptyList(), sources, sources.toSet(), emptyMap())

    @Test
    fun f1_allFailedNeverShowsTrueEmptyAndZeroEnabledShowsNoSources() = runBlocking {
        // All offline -> AllFailed, NOT TrueEmpty
        val offline = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.Netease, Source.QQ), defaultPriority, defaultPriority, false)
            },
            querySongSources = { _, sources, _, _ ->
                SourceSearchOutcome(
                    attemptedSources = sources,
                    succeededTracks = emptyMap(),
                    failedSources = sources.associateWith { DiagnosticDetail(it, FailureKind.Network) },
                )
            },
            queryCatalogSources = { _, sources ->
                CatalogSearchOutcome(emptyList(), emptyList(), sources, emptySet(), sources.associateWith { DiagnosticDetail(it, FailureKind.Network) })
            },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
            slowIndicatorDelayMs = 0L,
            cancelHintDelayMs = 0L,
        )
        offline.searchQuery("rain")
        awaitUntil("offline search finishes as AllFailed") {
            !offline.state.value.loading && evaluateSearchOutcome(offline.state.value) is SearchOutcomeState.AllFailed
        }
        val out = evaluateSearchOutcome(offline.state.value)
        assertTrue(out is SearchOutcomeState.AllFailed)
        assertEquals(FailureKind.Network, (out as SearchOutcomeState.AllFailed).primaryDetail.kind)
        assertEquals("rain", offline.state.value.submittedQuery)

        // Zero enabled sources -> NoEnabledSources, zero calls made
        var calls = 0
        val noneEnabled = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(emptyList(), defaultPriority, defaultPriority, false)
            },
            querySongSources = { _, _, _, _ -> calls++; SourceSearchOutcome(emptyList(), emptyMap(), emptyMap()) },
            queryCatalogSources = { _, _ -> calls++; emptyCatalog(emptyList()) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
            slowIndicatorDelayMs = 0L,
            cancelHintDelayMs = 0L,
        )
        noneEnabled.searchQuery("rain")
        awaitUntil("no-enabled-sources finishes") {
            !noneEnabled.state.value.loading && evaluateSearchOutcome(noneEnabled.state.value) == SearchOutcomeState.NoEnabledSources
        }
        assertEquals(0, calls)
        assertEquals(SearchOutcomeState.NoEnabledSources, evaluateSearchOutcome(noneEnabled.state.value))
    }

    @Test
    fun f1_cancelSlowSearchProducesNoError() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.Netease), defaultPriority, defaultPriority, false)
            },
            querySongSources = { _, sources, _, _ ->
                gate.await()
                SourceSearchOutcome(sources, mapOf(Source.Netease to emptyList()), emptyMap())
            },
            queryCatalogSources = { _, sources -> emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
            slowIndicatorDelayMs = 10L,
            cancelHintDelayMs = 20L,
        )
        ctrl.searchQuery("slow")
        awaitUntil("slow search shows cancel hint") { ctrl.state.value.loading && ctrl.state.value.canCancelSearch }
        assertTrue(ctrl.state.value.loading)
        assertTrue(ctrl.state.value.canCancelSearch)
        ctrl.cancelSearch()
        awaitUntil("cancelled search returns to Idle") { !ctrl.state.value.loading }
        assertFalse(ctrl.state.value.loading)
        assertEquals(SearchOutcomeState.Idle, evaluateSearchOutcome(ctrl.state.value))
        assertTrue(ctrl.state.value.songFailures.isEmpty())
    }

    @Test
    fun f2_partialRetryOnlyCallsFailedSourcePreservesOrderAndHistory() = runBlocking {
        val callCounts = mutableMapOf(Source.Netease to 0, Source.QQ to 0, Source.Spotify to 0)
        val historyWrites = mutableListOf<List<String>>()
        var spotifyAttempt = 0
        val a1 = track(Source.Netease, "n1", "Quiet", "Jay", 210_000L)
        val a2 = track(Source.Netease, "n2", "Alpha", "Jay", 190_000L)
        val cDup = track(Source.Spotify, "s1", "Quiet", "Jay", 210_000L)
        val cNew = track(Source.Spotify, "s2", "Gamma", "Jay", 180_000L)
        // Put Spotify FIRST in playbackPriority to verify retry preserves already-visible primary Netease version!
        val playbackPriority = listOf(Source.Spotify, Source.Netease, Source.QQ)

        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(
                    listOf(Source.Netease, Source.QQ, Source.Spotify),
                    defaultPriority,
                    playbackPriority,
                    false,
                )
            },
            querySongSources = { _, sources, _, _ ->
                val ok = linkedMapOf<Source, List<Track>>()
                val fail = linkedMapOf<Source, DiagnosticDetail>()
                for (s in sources) {
                    callCounts[s] = (callCounts[s] ?: 0) + 1
                    when (s) {
                        Source.Netease -> ok[s] = listOf(a1, a2)
                        Source.QQ -> ok[s] = emptyList()
                        Source.Spotify -> {
                            spotifyAttempt++
                            if (spotifyAttempt == 1) fail[s] = DiagnosticDetail(s, FailureKind.Timeout)
                            else ok[s] = listOf(cDup, cNew)
                        }
                        else -> Unit
                    }
                }
                SourceSearchOutcome(sources, ok, fail)
            },
            queryCatalogSources = { _, sources -> emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
            persistHistory = { historyWrites.add(it) },
            slowIndicatorDelayMs = 0L,
            cancelHintDelayMs = 0L,
        )

        ctrl.searchQuery("quiet")
        awaitUntil("partial search completes") {
            !ctrl.state.value.loading && evaluateSearchOutcome(ctrl.state.value) is SearchOutcomeState.PartialSuccess
        }
        assertEquals(1, historyWrites.size)
        val partial = evaluateSearchOutcome(ctrl.state.value)
        assertTrue(partial is SearchOutcomeState.PartialSuccess)
        assertEquals(listOf(Source.Spotify), (partial as SearchOutcomeState.PartialSuccess).failedSources)
        assertEquals(listOf("netease:n1", "netease:n2"), ctrl.state.value.visibleHits.map { it.primary.key })

        // Rapid double-tap on retry -> only ONE effective request to Spotify
        ctrl.retryFailedSources()
        ctrl.retryFailedSources()
        awaitUntil("retry finishes as Complete") {
            !ctrl.state.value.retryingFailed && evaluateSearchOutcome(ctrl.state.value) == SearchOutcomeState.Complete
        }

        assertEquals(1, callCounts[Source.Netease])
        assertEquals(1, callCounts[Source.QQ])
        assertEquals(2, callCounts[Source.Spotify])
        assertEquals(1, historyWrites.size) // History did NOT duplicate!
        assertEquals(SearchOutcomeState.Complete, evaluateSearchOutcome(ctrl.state.value))
        // Original order & primary version preserved, duplicate merged as alternative, new song appended
        val hits = ctrl.state.value.visibleHits
        assertEquals(listOf("netease:n1", "netease:n2", "spotify:s2"), hits.map { it.primary.key })
        assertEquals(listOf(Source.Netease, Source.Spotify), hits[0].sources)

        // Second F2 case: A & B succeeded empty, C failed -> PartialEmptyWithFailures (never TrueEmpty)
        val partialEmptyCtrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.Netease, Source.QQ, Source.Spotify), defaultPriority, defaultPriority, false)
            },
            querySongSources = { _, sources, _, _ ->
                SourceSearchOutcome(
                    attemptedSources = sources,
                    succeededTracks = mapOf(Source.Netease to emptyList(), Source.QQ to emptyList()),
                    failedSources = mapOf(Source.Spotify to DiagnosticDetail(Source.Spotify, FailureKind.Timeout)),
                )
            },
            queryCatalogSources = { _, sources -> emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
            slowIndicatorDelayMs = 0L,
            cancelHintDelayMs = 0L,
        )
        partialEmptyCtrl.searchQuery("nothing")
        awaitUntil("partial-empty completes") {
            !partialEmptyCtrl.state.value.loading && evaluateSearchOutcome(partialEmptyCtrl.state.value) is SearchOutcomeState.PartialEmptyWithFailures
        }
        val pe = evaluateSearchOutcome(partialEmptyCtrl.state.value)
        assertTrue(pe is SearchOutcomeState.PartialEmptyWithFailures)
    }

    @Test
    fun f3_staleResponseAndEnrichmentFromACannotPolluteBOrClearedState() = runBlocking {
        val gateA = CompletableDeferred<Unit>()
        val enrichGateA = CompletableDeferred<Unit>()
        val trackA = track(Source.Bilibili, "bvA", "Old A")
        val trackB = track(Source.Netease, "nB", "Fresh B")
        val artistA = ArtistProfile(Source.Netease, "arA", "Artist A", null, null)
        val albumB = Album(Source.Netease, "alB", "Album B", null, listOf(Artist("arB", "Artist B")))

        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.Netease, Source.Bilibili), defaultPriority, defaultPriority, true)
            },
            querySongSources = { q, sources, _, _ ->
                if (q == "A") {
                    gateA.await()
                    SourceSearchOutcome(sources, mapOf(Source.Bilibili to listOf(trackA)), emptyMap())
                } else {
                    SourceSearchOutcome(sources, mapOf(Source.Netease to listOf(trackB)), emptyMap())
                }
            },
            queryCatalogSources = { q, sources ->
                if (q == "A") {
                    gateA.await()
                    CatalogSearchOutcome(listOf(artistA), emptyList(), sources, sources.toSet(), emptyMap())
                } else {
                    CatalogSearchOutcome(emptyList(), listOf(albumB), sources, sources.toSet(), emptyMap())
                }
            },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
            enrichBilibiliTrack = { t ->
                enrichGateA.await()
                t.copy(title = "Enriched Old A", rawTitle = t.title)
            },
            slowIndicatorDelayMs = 0L,
            cancelHintDelayMs = 0L,
        )

        ctrl.searchQuery("A")
        awaitUntil("A starts loading") { ctrl.state.value.loading && ctrl.state.value.submittedQuery == "A" }
        ctrl.onQueryChange("") // Clear
        assertTrue(ctrl.state.value.hits.isEmpty())
        ctrl.searchQuery("B")
        awaitUntil("B search completes with Fresh B") {
            !ctrl.state.value.loading && ctrl.state.value.submittedQuery == "B" && ctrl.state.value.hits.size == 1
        }

        // Now release stale A results and enrichment after B already completed
        gateA.complete(Unit)
        enrichGateA.complete(Unit)
        delay(30)

        assertEquals("B", ctrl.state.value.submittedQuery)
        assertEquals(listOf("netease:nB"), ctrl.state.value.hits.map { it.primary.key })
        assertTrue(ctrl.state.value.artists.isEmpty())
        assertEquals(listOf("alB"), ctrl.state.value.albums.map { it.id })

        // Filtered empty check: switch to Artists when only Song+Album exist -> FilteredEmpty + Clear filter restores
        ctrl.onKind(ResultKind.Artists)
        assertTrue(evaluateSearchOutcome(ctrl.state.value) is SearchOutcomeState.FilteredEmpty)
        ctrl.clearActiveFilter()
        assertEquals(ResultKind.All, ctrl.state.value.kind)
        assertEquals(SearchOutcomeState.Complete, evaluateSearchOutcome(ctrl.state.value))
    }

    @Test
    fun fastSongsStayPlayableAndKeepPositionWhenSlowSourceAndCatalogFinish() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val catalog = CompletableDeferred<Unit>()
        val fast = track(Source.QQ, "fast", "Fast")
        val slow = track(Source.Netease, "slow", "Slow")
        val same = track(Source.Netease, "same", "Fast")
        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.Netease, Source.QQ), defaultPriority, defaultPriority, false)
            },
            querySongSources = { _, sources, _, publish ->
                publish(Source.QQ, listOf(fast))
                release.await()
                SourceSearchOutcome(sources, mapOf(Source.Netease to listOf(slow, same), Source.QQ to listOf(fast)), emptyMap())
            },
            queryCatalogSources = { _, sources -> catalog.await(); emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
        )
        ctrl.searchQuery("Fast")
        awaitUntil("first source visible before either gate opens") { ctrl.state.value.hits.isNotEmpty() }
        assertTrue(ctrl.state.value.loading)
        assertEquals("fast", ctrl.state.value.hits.single().primary.id)
        release.complete(Unit)
        ctrl.onQueryChange("draft")
        catalog.complete(Unit)
        awaitUntil("catalog merged") { !ctrl.state.value.loading }
        assertEquals(listOf("fast", "slow"), ctrl.state.value.hits.map { it.primary.id })
        assertEquals("same", ctrl.state.value.hits.first().alternatives.single().id)
        assertEquals("draft", ctrl.state.value.query)
        assertEquals("Fast", ctrl.state.value.submittedQuery)
        assertEquals(listOf("Fast"), ctrl.state.value.history)
    }

    @Test
    fun clearingOrReplacingQueryDiscardsScheduledPreviewAndLateResults() = runBlocking {
        val blocked = CompletableDeferred<Unit>()
        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.QQ), defaultPriority, defaultPriority, false)
            },
            querySongSources = { q, sources, _, publish ->
                val tracks = listOf(track(Source.QQ, q, q))
                publish(Source.QQ, tracks)
                if (q != "B") blocked.await()
                SourceSearchOutcome(sources, mapOf(Source.QQ to tracks), emptyMap())
            },
            queryCatalogSources = { _, sources -> emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
        )
        ctrl.searchQuery("A")
        awaitUntil("A preview") { ctrl.state.value.previewSize == 1 }
        ctrl.onQueryChange("")
        assertTrue(ctrl.state.value.hits.isEmpty())
        assertEquals(0, ctrl.state.value.previewSize)
        ctrl.searchQuery("C")
        yield()
        ctrl.searchQuery("B")
        blocked.complete(Unit)
        awaitUntil("B complete") { !ctrl.state.value.loading }
        assertEquals("B", ctrl.state.value.hits.single().primary.title)
        assertEquals(0, ctrl.state.value.previewSize)
    }

    @Test
    fun f4_paginationFailureKeepsPage1StopsAutoRetryAndRetriesPage2Once() = runBlocking {
        val page1 = (1..12).map { track(Source.Bilibili, "bv_$it", "Bili $it") }
        val page2 = listOf(track(Source.Bilibili, "bv_12", "Bili 12"), track(Source.Bilibili, "bv_13", "Bili 13"), track(Source.Bilibili, "bv_13", "Bili 13"))
        var page2Calls = 0

        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.Bilibili), defaultPriority, defaultPriority, true)
            },
            querySongSources = { _, sources, _, _ ->
                SourceSearchOutcome(sources, mapOf(Source.Bilibili to page1), emptyMap())
            },
            queryCatalogSources = { _, sources -> emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
            loadBilibiliPage = { _, page ->
                if (page == 2) {
                    page2Calls++
                    if (page2Calls == 1) throw SocketTimeoutException("timeout")
                    page2
                } else emptyList()
            },
            slowIndicatorDelayMs = 0L,
            cancelHintDelayMs = 0L,
        )

        ctrl.searchQuery("bili")
        awaitUntil("page 1 loads 12 Bilibili tracks") { !ctrl.state.value.loading && ctrl.state.value.hits.size == 12 }
        assertEquals(12, ctrl.state.value.hits.size)
        assertTrue(ctrl.state.value.hasMoreBili)

        ctrl.onKind(ResultKind.Albums)
        ctrl.loadMoreBilibili()
        yield()
        assertEquals(0, page2Calls)
        ctrl.onKind(ResultKind.All)
        // Trigger page 2 -> fails
        ctrl.loadMoreBilibili(manualRetry = false)
        awaitUntil("page 2 fails with Timeout") {
            !ctrl.state.value.loadingMoreBili && ctrl.state.value.biliMoreError?.kind == FailureKind.Timeout
        }
        assertEquals(12, ctrl.state.value.hits.size)
        assertTrue(ctrl.state.value.hasMoreBili) // Must NOT falsely mark end-of-list!
        assertEquals(FailureKind.Timeout, ctrl.state.value.biliMoreError?.kind)
        assertEquals(2, ctrl.state.value.pendingBiliRetryPage)

        // Auto-scroll load must NOT auto-fire while error is shown
        ctrl.loadMoreBilibili(manualRetry = false)
        yield()
        delay(15)
        assertEquals(1, page2Calls)

        // Manual retry fires page 2 once, deduplicates bv_12, appends bv_13
        ctrl.loadMoreBilibili(manualRetry = true)
        awaitUntil("manual retry appends bv_13") {
            !ctrl.state.value.loadingMoreBili && ctrl.state.value.hits.size == 13
        }
        assertEquals(2, page2Calls)
        assertNull(ctrl.state.value.biliMoreError)
        assertEquals(13, ctrl.state.value.hits.size)
        assertEquals("bilibili:bv_13", ctrl.state.value.hits.last().primary.key)
    }

    @Test
    fun songFailureDoesNotHideSuccessfulAlbumsInAlbumCategory() = runBlocking {
        val alb = Album(Source.Netease, "al1", "Blue", null, listOf(Artist("ar1", "Joni")))
        val state = SearchUiState(
            query = "blue",
            submittedQuery = "blue",
            searched = true,
            kind = ResultKind.Albums,
            albums = listOf(alb),
            attemptedSongSources = listOf(Source.Netease),
            songFailures = mapOf(Source.Netease to DiagnosticDetail(Source.Netease, FailureKind.Network)),
            attemptedCatalogSources = listOf(Source.Netease),
            succeededCatalogSources = setOf(Source.Netease),
        )
        assertEquals(SearchOutcomeState.Complete, evaluateSearchOutcome(state))
        assertEquals(1, state.visibleAlbums.size)
        assertFalse(state.songFailures.isEmpty()) // Song failure stays tracked for Songs/All tab without hiding Albums
    }

    @Test
    fun t8_brokenWaveOnlyShownOnAllFailedAcrossAllFourSearchOutcomes() = runBlocking {
        val allFailedState = SearchUiState(
            query = "q",
            submittedQuery = "q",
            searched = true,
            attemptedSongSources = listOf(Source.Netease, Source.QQ),
            succeededSongSources = emptySet(),
            songFailures = mapOf(
                Source.Netease to DiagnosticDetail(Source.Netease, FailureKind.Network),
                Source.QQ to DiagnosticDetail(Source.QQ, FailureKind.Timeout),
            ),
        )
        val oAllFailed = evaluateSearchOutcome(allFailedState)
        assertTrue(oAllFailed is SearchOutcomeState.AllFailed)
        assertTrue(shouldShowSearchBrokenWave(oAllFailed))

        val partialEmptyState = SearchUiState(
            query = "q",
            submittedQuery = "q",
            searched = true,
            attemptedSongSources = listOf(Source.Local, Source.Netease, Source.QQ),
            succeededSongSources = setOf(Source.Local),
            songFailures = mapOf(
                Source.Netease to DiagnosticDetail(Source.Netease, FailureKind.Network),
                Source.QQ to DiagnosticDetail(Source.QQ, FailureKind.Network),
            ),
        )
        val oPartialEmpty = evaluateSearchOutcome(partialEmptyState)
        assertTrue(oPartialEmpty is SearchOutcomeState.PartialEmptyWithFailures)
        assertFalse(shouldShowSearchBrokenWave(oPartialEmpty))

        val trueEmptyState = SearchUiState(
            query = "q",
            submittedQuery = "q",
            searched = true,
            attemptedSongSources = listOf(Source.Local, Source.Netease),
            succeededSongSources = setOf(Source.Local, Source.Netease),
        )
        val oTrueEmpty = evaluateSearchOutcome(trueEmptyState)
        assertTrue(oTrueEmpty is SearchOutcomeState.TrueEmpty)
        assertFalse(shouldShowSearchBrokenWave(oTrueEmpty))

        val hit = mergeUnifiedTracks("q", mapOf(Source.Local to listOf(track(Source.Local, "l1", "Quiet"))), defaultPriority, defaultPriority)
        val partialSuccessState = SearchUiState(
            query = "q",
            submittedQuery = "q",
            searched = true,
            hits = hit,
            attemptedSongSources = listOf(Source.Local, Source.Netease),
            succeededSongSources = setOf(Source.Local),
            songFailures = mapOf(Source.Netease to DiagnosticDetail(Source.Netease, FailureKind.Network)),
        )
        val oPartialSuccess = evaluateSearchOutcome(partialSuccessState)
        assertTrue(oPartialSuccess is SearchOutcomeState.PartialSuccess)
        assertFalse(shouldShowSearchBrokenWave(oPartialSuccess))
    }

    @Test fun filteredStatusAndRowsAgreeAcrossSourcesAndEmptyCategories() {
        val seed = SearchUiState(
            searched = true,
            hits = listOf(app.qsmusic.core.model.SearchHit(track(Source.Local, "1", "Gamma"))),
            attemptedSongSources = listOf(Source.Local),
            succeededSongSources = setOf(Source.Local),
        )
        for (kind in ResultKind.entries) for (filter in listOf(SearchFilter.All, SearchFilter.Local, SearchFilter.Spotify)) {
            val state = seed.copy(kind = kind, filter = filter)
            val count = state.visibleHits.size + state.visibleAlbums.size + state.visibleArtists.size
            val expected = if (filter != SearchFilter.Spotify && (kind == ResultKind.All || kind == ResultKind.Songs)) 1 else 0
            assertEquals(expected, count)
            assertEquals(evaluateSearchOutcome(state), evaluateSearchOutcome(state, count))
        }
    }

    @Test fun stoppingAPreviewKeepsSongsAndRetriesSubmittedTextNotTheDraft() = runBlocking {
        val catalog = CompletableDeferred<Unit>()
        val queries = mutableListOf<String>()
        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.QQ), defaultPriority, defaultPriority, false)
            },
            querySongSources = { q, sources, _, _ ->
                queries += q
                SourceSearchOutcome(sources, mapOf(Source.QQ to listOf(track(Source.QQ, "1", q))), emptyMap())
            },
            queryCatalogSources = { _, sources -> catalog.await(); emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
        )
        ctrl.searchQuery("Quiet")
        awaitUntil("without progress callback, show songs before catalog completes") { ctrl.state.value.previewSize == 1 }
        ctrl.onQueryChange("draft")
        ctrl.cancelSearch()
        assertEquals("1", ctrl.state.value.hits.single().primary.id)
        assertEquals(SearchOutcomeState.StoppedWithResults, evaluateSearchOutcome(ctrl.state.value))
        ctrl.onKind(ResultKind.Albums)
        assertEquals(SearchOutcomeState.StoppedWithResults, evaluateSearchOutcome(ctrl.state.value))
        ctrl.onKind(ResultKind.All)
        catalog.complete(Unit)
        ctrl.retryAll()
        awaitUntil("retry finished") { !ctrl.state.value.loading }
        assertEquals(listOf("Quiet", "Quiet"), queries)
        assertEquals(listOf("Quiet"), ctrl.state.value.history)
        assertEquals("draft", ctrl.state.value.query)
        assertEquals(SearchOutcomeState.Complete, evaluateSearchOutcome(ctrl.state.value))
    }

    @Test fun clearingAStoppedPartialSearchDropsItsNoticeAndItsRows() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val ctrl = SearchSessionController(
            scope = this,
            resolveSources = { _, _ ->
                SearchSessionController.SearchSourceConfig(listOf(Source.QQ), defaultPriority, defaultPriority, false)
            },
            querySongSources = { _, sources, _, publish ->
                publish(Source.QQ, listOf(track(Source.QQ, "1", "Fast")))
                gate.await()
                SourceSearchOutcome(sources, emptyMap(), emptyMap())
            },
            queryCatalogSources = { _, sources -> emptyCatalog(sources) },
            relatedFromTracks = { emptyList<ArtistProfile>() to emptyList() },
            mergeTracks = { q, m, sp, pp -> mergeUnifiedTracks(q, m, sp, pp) },
        )
        ctrl.searchQuery("Fast")
        awaitUntil("preview") { ctrl.state.value.hits.isNotEmpty() }
        ctrl.cancelSearch()
        assertEquals(SearchOutcomeState.StoppedWithResults, evaluateSearchOutcome(ctrl.state.value))
        ctrl.onQueryChange("")
        gate.complete(Unit)
        yield()
        assertFalse(ctrl.state.value.previewStopped)
        assertTrue(ctrl.state.value.hits.isEmpty())
        assertEquals(SearchOutcomeState.Idle, evaluateSearchOutcome(ctrl.state.value))
    }
}
