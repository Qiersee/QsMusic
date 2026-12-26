package app.qsmusic.feature.home

import app.qsmusic.core.model.UiText

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.model.NeteaseProfile
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.recommend.RecommendationEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** One home section: null while loading, or the error text if it failed. */
data class Section<T>(val data: T? = null, val error: String? = null)

internal fun homeDate(clock: Clock = Clock.systemDefaultZone()): LocalDate = LocalDate.now(clock)

internal fun <T> Section<List<T>>.afterRefresh(result: Result<List<T>>, failure: String): Section<List<T>> =
    result.fold(
        onSuccess = { Section(it) },
        onFailure = { if (data.isNullOrEmpty()) Section(error = failure) else this },
    )

data class HomeUiState(
    val profile: NeteaseProfile? = null,
    val anyLoggedIn: Boolean = false,
    val dailyLoading: Boolean = true,
    val dailyAttempt: Long = 0,
    val smartDaily: Section<List<Track>> = Section(),
    val platformDailyCount: Int = 0,
    val seaSourceCount: Int = 0,
    val seaTrackCount: Int = 0,
    val seaLoading: Boolean = false,
    val rowLimits: Map<Source, Int> = emptyMap(),
    val loadingRows: Set<Source> = emptySet(),
    val refreshingRows: Set<Source> = emptySet(),
    val endedRows: Set<Source> = emptySet(),
    val likedPlaylists: List<Playlist> = emptyList(),
    val platformRecommends: List<Pair<Source, List<Playlist>>> = emptyList(),
    val forYou: List<Playlist> = emptyList(),
    val forYouLimit: Int = FOR_YOU_ROUND,
    val forYouLoading: Boolean = false,
    val forYouEnded: Boolean = false,
    val charts: List<Pair<Playlist, List<Track>>> = emptyList(),
    val recent: Section<List<Track>> = Section(),
    val currentKey: String? = null,
    val message: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val account: NeteaseAccount,
    private val spotifyAuth: SpotifyAuth,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val library: LibraryRepository,
    private val player: PlayerController,
    private val settings: SettingsRepository,
    private val recommend: RecommendationEngine,
) : ViewModel() {
    private var loadedDate = homeDate()
    private val todayKey = loadedDate.toString()
    fun checkDate(date: LocalDate) {
        if (date != loadedDate) {
            loadedDate = date
            refresh()
        }
    }
    private val rawRecommends = MutableStateFlow(library.cachedRecommendPlaylistsByPlatform())
    private val content = MutableStateFlow(
        HomeUiState(
            smartDaily = Section(recommend.cachedDailySmartPlaylist(todayKey) ?: library.cachedDailySongs()),
            platformDailyCount = recommend.getDailyPlatformArchive(todayKey)?.size ?: 0,
            likedPlaylists = library.allLikedPlaylists(),
            recent = Section(library.cachedRecentSongs()),
        ),
    )
    private var loadJob: Job? = null
    @Volatile private var remoteRecent: List<Track>? = library.cachedRemoteRecent()

    private val authSnapshot = combine(
        account.profile,
        spotifyAuth.loggedIn,
        qq.profile,
        apple.loggedIn,
        youtube.loggedIn,
    ) { n, s, q, a, y -> AuthSnapshot(n, s, q != null, a, y) }

    private val recentSnapshot = MutableStateFlow<List<Track>?>(null)
    fun enterHome() { recentSnapshot.value = null }

    val state: StateFlow<HomeUiState> = combine(
        combine(content, authSnapshot, settings.settings) { c, auth, cfg -> Triple(c, auth, cfg) },
        combine(player.state.map { it.track?.key }.distinctUntilChanged(), library.localHistory, recommend.seaLibraryIds, rawRecommends, recentSnapshot) { k, _, sea, recs, snapshot ->
            Quad(k, sea, recs, snapshot)
        },
    ) { (c, auth, cfg), (key, seaIds, recs, snapshot) ->
        val neteaseLib = cfg.isFeatureEnabled(Source.Netease, PlatformFeature.Library)
        val any = (auth.netease != null && neteaseLib) ||
            (auth.spotify && cfg.isFeatureEnabled(Source.Spotify, PlatformFeature.Library)) ||
            (auth.qq && cfg.isFeatureEnabled(Source.QQ, PlatformFeature.Library)) ||
            (auth.apple && cfg.isFeatureEnabled(Source.AppleMusic, PlatformFeature.Library)) ||
            (auth.youtube && cfg.isFeatureEnabled(Source.YouTube, PlatformFeature.Library))

        val priorityOrder = cfg.recommendationOrder
        val hidden = cfg.hiddenPlaylists.map { it.id }.toSet()
        val visibleLiked = c.likedPlaylists
            .filter { it.id !in hidden && cfg.isFeatureEnabled(it.source, PlatformFeature.Library) }

        val visibleRecs = recs.entries
            .filter { (src, list) ->
                (src != Source.Spotify || auth.spotify) && src !in cfg.hiddenRecommendations && list.isNotEmpty() && (
                    cfg.isFeatureEnabled(src, PlatformFeature.Library) ||
                        (src == Source.Kugou && cfg.isFeatureEnabled(src, PlatformFeature.Playback))
                    )
            }
            .sortedBy { (src, _) -> priorityOrder.indexOf(src).let { idx -> if (idx < 0) 99 else idx } }
            .map { it.key to it.value.take(c.rowLimits[it.key] ?: 8) }

        val allCached = library.cachedPlaylists().orEmpty()
        val seaCount = allCached.count { p ->
            cfg.isFeatureEnabled(p.source, PlatformFeature.Playback) && (p.isLiked || p.id in seaIds)
        }
        val seaTracks = allCached.filter { p ->
            cfg.isFeatureEnabled(p.source, PlatformFeature.Playback) && (p.isLiked || p.id in seaIds)
        }.sumOf { it.trackCount.coerceAtLeast(0) }

        val mergedRecent = if (!neteaseLib || auth.netease == null || library.localHistory.value.isNotEmpty() || (c.recent.error == null && c.recent.data != null)) {
            c.recent.copy(
                error = null,
                data = (snapshot ?: library.mergeRecent(if (neteaseLib && auth.netease != null) remoteRecent else null))
                    .filter { cfg.isFeatureEnabled(it.source, PlatformFeature.Playback) },
            )
        } else {
            c.recent
        }

        c.copy(
            profile = if (neteaseLib) auth.netease else null,
            anyLoggedIn = any,
            likedPlaylists = visibleLiked,
            platformRecommends = visibleRecs,
            charts = c.charts
                .filter { (chart, _) -> chart.source !in cfg.hiddenCharts }
                .sortedBy { (chart, _) -> cfg.chartOrder.indexOf(chart.source).let { i -> if (i < 0) 99 else i } },
            forYou = mixForYou(
                recs.entries
                    .filter { (src, list) ->
                        (src != Source.Spotify || auth.spotify) && src !in cfg.hiddenRecommendations && list.isNotEmpty() && (
                            cfg.isFeatureEnabled(src, PlatformFeature.Library) ||
                                (src == Source.Kugou && cfg.isFeatureEnabled(src, PlatformFeature.Playback))
                            )
                    }
                    .sortedBy { (src, _) -> priorityOrder.indexOf(src).let { idx -> if (idx < 0) 99 else idx } }
                    .map { (_, list) -> list.filter { it.id !in hidden && !ChartLike.containsMatchIn(it.name) } },
                c.forYouLimit,
            ),
            seaSourceCount = seaCount,
            seaTrackCount = seaTracks,
            recent = mergedRecent,
            currentKey = key,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), content.value)

    private val pages = mutableMapOf<Source, Int>()
    private val pageJobs = mutableMapOf<Source, Job>()
    private var forYouJob: Job? = null

    init {
        viewModelScope.launch {
            authSnapshot.distinctUntilChanged().collect { auth ->
                if (!auth.spotify) rawRecommends.value = rawRecommends.value - Source.Spotify
                load(auth, refresh = false)
            }
        }
        viewModelScope.launch {
            library.libraryVersion.collect {
                content.update { it.copy(likedPlaylists = library.allLikedPlaylists()) }
            }
        }
    }

    fun loadMore(src: Source) {
        val current = content.value
        if (src in current.loadingRows || src in current.endedRows) return
        val list = rawRecommends.value[src] ?: return
        val limit = current.rowLimits[src] ?: 8
        if (list.size > limit) {
            content.update { it.copy(rowLimits = it.rowLimits + (src to (limit + 8))) }
            return
        }
        content.update { it.copy(loadingRows = it.loadingRows + src) }
        pageJobs[src] = viewModelScope.launch {
            try {
                val page = (pages[src] ?: 0) + 1
                val added = library.moreRecommendations(src, page, list)
                if (rawRecommends.value[src] !== list) return@launch
                if (added.isEmpty()) {
                    content.update { it.copy(endedRows = it.endedRows + src) }
                } else {
                    pages[src] = page
                    rawRecommends.update { it + (src to list + added) }
                    content.update { it.copy(rowLimits = it.rowLimits + (src to (limit + 8))) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { content.update { it.copy(message = UiText.CouldnTLoadSwipeLeftToRetry()) } }
            finally { content.update { it.copy(loadingRows = it.loadingRows - src) } }
        }
    }

    fun refreshPlatform(src: Source) {
        if (src in content.value.refreshingRows) return
        pageJobs.remove(src)?.cancel()
        pages.remove(src)
        content.update {
            it.copy(
                refreshingRows = it.refreshingRows + src,
                loadingRows = it.loadingRows - src,
                endedRows = it.endedRows - src,
                rowLimits = it.rowLimits - src,
            )
        }
        pageJobs[src] = viewModelScope.launch {
            try {
                val fresh = library.refreshPlatformRecommendations(src)
                if (fresh.isNotEmpty()) {
                    rawRecommends.update { it + (src to fresh) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                content.update { it.copy(message = UiText.CouldnTLoad()) }
            } finally {
                content.update { it.copy(refreshingRows = it.refreshingRows - src) }
            }
        }
    }

    fun refresh() = load(
        AuthSnapshot(
            account.profile.value,
            spotifyAuth.loggedIn.value,
            qq.profile.value != null,
            apple.loggedIn.value,
            youtube.loggedIn.value,
        ),
        refresh = true,
    )

    private fun load(auth: AuthSnapshot, refresh: Boolean) {
        loadJob?.cancel()
        content.update { it.copy(dailyLoading = true, dailyAttempt = it.dailyAttempt + 1) }
        pageJobs.values.forEach { it.cancel() }
        forYouJob?.cancel()
        pageJobs.clear()
        pages.clear()
        content.update { it.copy(rowLimits = emptyMap(), endedRows = emptySet(), loadingRows = emptySet(), forYouLimit = FOR_YOU_ROUND, forYouEnded = false, forYouLoading = false) }
        loadJob = viewModelScope.launch {
            launch {
                val cached = runCatching { library.charts(network = false) }.getOrDefault(emptyList())
                coroutineContext.ensureActive()
                cached.takeIf { it.isNotEmpty() }?.let { c -> content.update { it.copy(charts = c) } }
                val today = LocalDate.now()
                if (refresh || chartsOnlineDay != today || content.value.charts.isEmpty()) {
                    val fresh = runCatching { library.charts(network = true) }.getOrDefault(emptyList())
                    coroutineContext.ensureActive()
                    if (fresh.isNotEmpty()) { chartsOnlineDay = today; content.update { it.copy(charts = fresh) } }
                }
            }
            if (!refresh) rawRecommends.value = library.savedRecommendations() + library.cachedRecommendPlaylistsByPlatform()
            val allListsJob = async { runCatching { library.allPlaylists(auth.netease?.userId, refresh) }.getOrNull() }
            val recsJob = async { runCatching { library.recommendPlaylistsByPlatform(refresh) }.getOrDefault(emptyMap()) }
            val recentJob = if (auth.netease != null) {
                async { runCatching { library.recentSongs(refresh) } }
            } else null

            allListsJob.await()?.let {
                coroutineContext.ensureActive()
                content.update { it.copy(likedPlaylists = library.allLikedPlaylists()) }
            }
            val recs = recsJob.await()
            coroutineContext.ensureActive()
            if (recs.isNotEmpty()) rawRecommends.value = recs
            recentJob?.await()?.let { r ->
                coroutineContext.ensureActive()
                remoteRecent = library.cachedRemoteRecent()
                content.update { it.copy(recent = r.toSection()) }
            }

            val platformDaily = runCatching { library.todayPlatformRecommendations(refresh) }.getOrDefault(emptyList())
            coroutineContext.ensureActive()
            content.update { it.copy(platformDailyCount = platformDaily.size) }

            val smart = runCatching { library.smartDailyRecommendations(forceRefresh = refresh) }
            coroutineContext.ensureActive()
            content.update { current ->
                current.copy(
                    dailyLoading = false,
                    smartDaily = current.smartDaily.afterRefresh(smart, UiText.CouldnTLoad()),
                )
            }
        }
    }

    fun playSeaShuffle() {
        if (content.value.seaLoading) return
        content.update { it.copy(seaLoading = true) }
        viewModelScope.launch {
            val pool = runCatching { library.buildSeaLibraryPool() }.getOrDefault(emptyList())
            content.update { it.copy(seaLoading = false) }
            if (pool.isEmpty()) {
                content.update { it.copy(message = UiText.LikeSongsOrAddAPlaylistTo()) }
                return@launch
            }
            player.playTracks(pool, 0, PlayContext(UiText.LibraryMix(), PlayContextKind.SeaShuffle))
        }
    }

    fun playSmartDaily() = state.value.smartDaily.data?.takeIf { it.isNotEmpty() }?.let {
        player.playTracks(it, 0, PlayContext(UiText.DailyPicks(), PlayContextKind.SmartDaily))
    }

    fun loadMoreForYou() {
        val c = content.value
        if (c.forYouLoading || c.forYouEnded) return
        val limit = c.forYouLimit
        val next = limit + FOR_YOU_ROUND
        val sources = rawRecommends.value.keys.toList()
        content.update { it.copy(forYouLoading = true) }
        forYouJob = viewModelScope.launch {
            try {
                coroutineScope {
                    sources.filter { src -> src !in content.value.endedRows && (rawRecommends.value[src]?.size ?: 0) < next }
                        .map { src ->
                            async {
                                val list = rawRecommends.value[src] ?: return@async
                                val page = (pages[src] ?: 0) + 1
                                val added = runCatching { library.moreRecommendations(src, page, list) }.getOrDefault(emptyList())
                                if (added.isEmpty()) {
                                    content.update { it.copy(endedRows = it.endedRows + src) }
                                } else {
                                    pages[src] = page
                                    rawRecommends.update { m -> m + (src to (m[src].orEmpty() + added).distinctBy { it.id }) }
                                }
                            }
                        }.awaitAll()
                }
                val grew = sources.any { (rawRecommends.value[it]?.size ?: 0) > limit }
                content.update { if (grew) it.copy(forYouLimit = next) else it.copy(forYouEnded = true) }
            } finally {
                content.update { it.copy(forYouLoading = false) }
            }
        }
    }

    fun refreshForYou() {
        if (content.value.refreshingRows.isNotEmpty()) return
        forYouJob?.cancel()
        content.update { it.copy(forYouLimit = FOR_YOU_ROUND, forYouEnded = false, forYouLoading = false) }
        rawRecommends.value.keys.forEach(::refreshPlatform)
    }

    fun playChart(chart: Playlist, tracks: List<Track>, index: Int) =
        player.playTracks(
            tracks, index, PlayContext(chart.name, PlayContextKind.Playlist, chart.id),
            matchUnplayable = chart.source !in player.allowedPlaybackSources(),
        )

    fun playRecent(index: Int) = state.value.recent.data?.let { recentSnapshot.value = it; player.playTracks(it, index, PlayContext(UiText.RecentlyPlayed(), PlayContextKind.Recent)) }
    fun consumeMessage() = content.update { it.copy(message = null) }
}

private data class AuthSnapshot(
    val netease: NeteaseProfile?,
    val spotify: Boolean,
    val qq: Boolean,
    val apple: Boolean,
    val youtube: Boolean,
)

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

private fun <T> Result<T>.toSection(): Section<T> = fold({ Section(it) }, { Section(error = it.message ?: UiText.CouldnTLoad()) })

enum class HomeList(val title: String) {
    SmartDaily(UiText.DailyPicks()),
    Daily(UiText.DailyPlatformPicks()),
    Recent(UiText.RecentlyPlayed()),
    LocalRecent(UiText.RecentlyPlayed()),
}

data class TrackListUiState(
    val list: HomeList,
    val tracks: List<Track>? = null,
    val error: String? = null,
    val currentKey: String? = null,
    val sourceOverride: Source? = null,
    val sources: List<Source> = emptyList(),
)

@HiltViewModel
class TrackListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val library: LibraryRepository,
    private val recommend: RecommendationEngine,
    private val player: PlayerController,
) : ViewModel() {
    private var playedThisVisit = false
    private val list = HomeList.valueOf(checkNotNull(savedStateHandle[LIST_ARG]))
    private val content = MutableStateFlow(
        TrackListUiState(
            list,
            when (list) {
                HomeList.SmartDaily -> recommend.cachedDailySmartPlaylist()
                HomeList.Daily -> library.cachedDailySongs()
                HomeList.Recent -> library.cachedRecentSongs()
                HomeList.LocalRecent -> library.localHistory.value
            },
        ),
    )

    val state: StateFlow<TrackListUiState> = combine(content, player.state.map { it.track?.key }.distinctUntilChanged()) { c, key -> c.copy(currentKey = key, sources = player.allowedPlaybackSources().let { a -> Source.entries.filter { it in a } }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), content.value)

    init {
        if (list != HomeList.LocalRecent) {
            viewModelScope.launch {
                runCatching {
                    when (list) {
                        HomeList.SmartDaily -> library.smartDailyRecommendations(forceRefresh = false)
                        HomeList.Daily -> library.dailySongs()
                        HomeList.Recent -> library.recentSongs()
                        HomeList.LocalRecent -> library.localHistory.value
                    }
                }.onSuccess { tracks -> if (!playedThisVisit) content.update { it.copy(tracks = tracks, error = null) } }
                    .onFailure { e -> if (content.value.tracks == null) content.update { it.copy(error = e.message ?: UiText.CouldnTLoad()) } }
            }
        }
    }

    fun enterList() {
        playedThisVisit = false
        val tracks = when (list) {
            HomeList.LocalRecent -> library.localHistory.value
            HomeList.Recent -> library.cachedRecentSongs()
            else -> null
        }
        if (tracks != null) content.update { it.copy(tracks = tracks) }
    }

    private fun context() = when (list) {
        HomeList.SmartDaily -> PlayContext(UiText.DailyPicks(), PlayContextKind.SmartDaily)
        HomeList.Daily -> PlayContext(UiText.DailyPicks(), PlayContextKind.Daily)
        HomeList.Recent, HomeList.LocalRecent -> PlayContext(UiText.RecentlyPlayed(), PlayContextKind.Recent)
    }

    fun play(index: Int) = content.value.tracks?.let { playedThisVisit = list == HomeList.Recent || list == HomeList.LocalRecent; player.playTracks(it, index, context(), content.value.sourceOverride) }
    fun shuffle() = content.value.tracks?.takeIf { it.isNotEmpty() }?.let { player.playTracks(it.shuffled(), 0, context(), content.value.sourceOverride) }

    fun setSource(source: Source?) {
        content.update { it.copy(sourceOverride = source) }
        player.setListSourceOverride(context(), source)
    }

    companion object {
        const val LIST_ARG = "list"
    }
}

internal const val FOR_YOU_ROUND = 8

private val ChartLike = Regex("^(top (50|songs|100|albums)\\b|viral 50)|榜", RegexOption.IGNORE_CASE)

private fun mixForYou(lists: List<List<Playlist>>, limit: Int): List<Playlist> {
    val out = ArrayList<Playlist>()
    val seen = HashSet<String>()
    var round = 0
    while (round * FOR_YOU_ROUND < limit) {
        for (i in 0 until FOR_YOU_ROUND) for (list in lists) {
            list.getOrNull(round * FOR_YOU_ROUND + i)?.let { if (seen.add(it.id)) out += it }
        }
        round++
    }
    return out
}

@Volatile private var chartsOnlineDay: LocalDate? = null
