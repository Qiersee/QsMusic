package app.qsmusic.feature.artist

import app.qsmusic.core.designsystem.component.currentTrack
import app.qsmusic.core.designsystem.component.LocalHighlightTrackRow
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.bilibili.BiliUpOrder
import app.qsmusic.core.data.bilibili.BilibiliApi
import app.qsmusic.core.data.bilibili.BilibiliMetadataEnricher
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.EmptyState
import app.qsmusic.core.designsystem.component.GlassMenuButton
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.Loading
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Collections
import javax.inject.Inject

data class BiliUpUiState(
    val uid: Long = 0L,
    val upName: String = "",
    val order: BiliUpOrder = BiliUpOrder.PubDate,
    val showRawInfo: Boolean = false,
    val tracks: List<Track>? = null,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val errorDetail: app.qsmusic.core.model.DiagnosticDetail? = null,
    val currentKey: String? = null,
)

@HiltViewModel
class BiliUpViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val bilibili: BilibiliApi,
    private val enricher: BilibiliMetadataEnricher,
    private val player: PlayerController,
) : ViewModel() {
    private val uid: Long = checkNotNull(savedStateHandle.get<String>(UID_ARG)).toLongOrNull() ?: 0L
    private val initialName: String = savedStateHandle.get<String>(NAME_ARG).orEmpty()

    private val content = MutableStateFlow(BiliUpUiState(uid = uid, upName = initialName.ifBlank { "UID $uid" }))
    private var pageJob: Job? = null
    private var currentPage = 0
    private val enrichScheduled = Collections.synchronizedSet(HashSet<String>())

    val state: StateFlow<BiliUpUiState> = combine(
        content,
        player.state.map { it.track?.key }.distinctUntilChanged(),
    ) { c, key -> c.copy(currentKey = key) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), content.value)

    init {
        if (initialName.isBlank() && uid > 0L) {
            viewModelScope.launch {
                val resolved = runCatching { bilibili.upName(uid) }.getOrDefault("")
                if (resolved.isNotBlank()) content.update { it.copy(upName = resolved) }
            }
        }
        loadPage(reset = true)
    }

    fun setOrder(order: BiliUpOrder) {
        if (order == content.value.order) return
        content.update { it.copy(order = order, tracks = null, hasMore = false, error = null, errorDetail = null) }
        loadPage(reset = true)
    }

    fun toggleRawInfo() {
        content.update { it.copy(showRawInfo = !it.showRawInfo) }
    }

    fun retry() = loadPage(reset = content.value.tracks == null)

    fun loadMore() {
        val s = content.value
        if (!s.hasMore || s.loadingMore || s.tracks == null || s.errorDetail != null) return
        loadPage(reset = false)
    }

    /** Enriches all currently loaded tracks that haven't been scheduled yet. */
    fun enrichAllLoaded() {
        val list = content.value.tracks ?: return
        for (t in list) {
            if (t.isEnriched || !enrichScheduled.add(t.id)) continue
            viewModelScope.launch {
                val enriched = runCatching { enricher.enrich(t) }.getOrDefault(t)
                if (enriched != t) {
                    content.update { s ->
                        val cur = s.tracks ?: return@update s
                        s.copy(tracks = cur.map { if (it.id == enriched.id) enriched else it })
                    }
                }
            }
        }
    }

    fun play(index: Int) {
        val s = content.value
        val list = s.tracks ?: return
        val displayList = if (s.showRawInfo) list.map { it.asRawVideo() } else list
        val picked = displayList.getOrNull(index) ?: return
        player.playTracks(
            displayList,
            index,
            PlayContext(s.upName, PlayContextKind.Artist),
            sourceOverride = Source.Bilibili,
        )
        // If not yet enriched and user clicked it, enrich immediately and update NowPlaying + list
        if (!s.showRawInfo && !picked.isEnriched) {
            viewModelScope.launch {
                val enriched = runCatching { enricher.enrich(picked) }.getOrDefault(picked)
                if (enriched != picked) {
                    content.update { cur ->
                        cur.copy(tracks = cur.tracks?.map { if (it.id == enriched.id) enriched else it })
                    }
                    player.updateTrackMetadata(enriched)
                }
            }
        }
    }

    private fun loadPage(reset: Boolean) {
        if (!reset && pageJob?.isActive == true) return
        if (reset) {
            pageJob?.cancel()
            currentPage = 0
            enrichScheduled.clear()
        }
        val order = content.value.order
        val nextPage = currentPage + 1
        content.update { it.copy(loadingMore = true, error = null, errorDetail = null) }
        pageJob = viewModelScope.launch {
            runCatching { bilibili.upVideos(uid, order, page = nextPage, pageSize = 30) }
                .also { coroutineContext.ensureActive() }
                .onSuccess { res ->
                    currentPage = nextPage
                    val withCached = res.tracks.map { enricher.cached(it) }
                    content.update { s ->
                        if (s.order != order) return@update s
                        val merged = ((if (reset) emptyList() else s.tracks.orEmpty()) + withCached).distinctBy { it.id }
                        s.copy(
                            upName = s.upName.ifBlank { res.tracks.firstOrNull()?.uploader?.name ?: "UID $uid" },
                            tracks = merged,
                            hasMore = res.hasMore,
                            loadingMore = false,
                        )
                    }
                    // Enrich all currently loaded items without stopping at a fixed cap
                    enrichAllLoaded()
                }
                .onFailure { e ->
                    val detail = app.qsmusic.core.data.classifyDataError(e, Source.Bilibili)
                    content.update { it.copy(loadingMore = false, error = UiText.CouldnTLoad(), errorDetail = detail) }
                }
        }
    }

    companion object {
        const val UID_ARG = "uid"
        const val NAME_ARG = "name"
    }
}

@Composable
fun BiliUpScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: BiliUpViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }

    LaunchedEffect(listState, state.tracks?.size) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last to info.totalItemsCount
        }.distinctUntilChanged().collect { (last, total) ->
            viewModel.enrichAllLoaded()
            if (total > 0 && last >= total - 8) viewModel.loadMore()
        }
    }

    GlassPage(
        onBack = onBack,
        contentPadding = contentPadding,
        title = state.upName,
        background = Qs.colors.background,
        actions = { backdrop ->
            GlassMenuButton(
                backdrop,
                R.drawable.ic_more,
                UiText.More(),
                items = {
                    listOf(
                        MorphMenuItem(
                            UiText.BiliDate(),
                            checked = state.order == BiliUpOrder.PubDate,
                        ) { viewModel.setOrder(BiliUpOrder.PubDate) },
                        MorphMenuItem(
                            UiText.BiliPopularity(),
                            checked = state.order == BiliUpOrder.Click,
                        ) { viewModel.setOrder(BiliUpOrder.Click) },
                        MorphMenuItem(
                            if (state.showRawInfo) UiText.BiliEdited() else UiText.BiliOriginal(),
                            R.drawable.ic_info,
                        ) { viewModel.toggleRawInfo() },
                    )
                },
            )
        },
    ) { padding ->
        val tracks = state.tracks
        when {
            tracks == null && (state.errorDetail != null || state.error != null) -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    val detail = state.errorDetail
                    app.qsmusic.core.designsystem.component.RecoveryFullState(
                        title = detail?.let { app.qsmusic.core.designsystem.component.localizedFailureTitle(it.kind) } ?: UiText.CouldnTLoad(),
                        showBrokenWave = true,
                        primaryAction = app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                            label = androidx.compose.ui.res.stringResource(R.string.recovery_retry),
                            onClick = viewModel::retry,
                            primary = true,
                        ),
                        diagnostics = listOfNotNull(detail),
                    )
                }
            }
            tracks == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Loading() }
            tracks.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { EmptyState(UiText.NoSongs(), "") }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = padding,
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                        val shown = if (state.showRawInfo) track.asRawVideo() else track
                        BiliTrackRow(
                            track = shown,
                            isCurrent = track.key == state.currentKey,
                            onClick = { viewModel.play(index) },
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = Qs.colors.separator.copy(alpha = 0.35f),
                            modifier = Modifier.padding(start = 82.dp, end = 16.dp),
                        )
                    }
                    if (state.loadingMore) {
                        item(key = "loadingMore") {
                            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Qs.colors.action)
                            }
                        }
                    } else if (state.errorDetail != null && state.hasMore) {
                        item(key = "moreError") {
                            app.qsmusic.core.designsystem.component.RecoveryFooter(
                                message = androidx.compose.ui.res.stringResource(R.string.recovery_load_more_failed),
                                retryLabel = androidx.compose.ui.res.stringResource(R.string.recovery_retry),
                                onRetry = viewModel::retry,
                                busy = state.loadingMore,
                                diagnostics = listOfNotNull(state.errorDetail),
                            )
                        }
                    }
                    item(key = "bottomSpacer") { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun BiliTrackRow(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .currentTrack(isCurrent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Qs.colors.fill),
        ) {
            track.coverUrl?.let { url ->
                AsyncImage(
                    model = remember(url) { ImageRequest.Builder(context).data(url).crossfade(350).build() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        AnimatedContent(
            targetState = track.title to track.artistText,
            transitionSpec = { fadeIn(tween(340)) togetherWith fadeOut(tween(200)) },
            label = "biliMetaFade",
            modifier = Modifier.weight(1f),
        ) { (title, artist) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Normal,
                    ),
                    color = if (!isCurrent) Qs.colors.label else if (LocalHighlightTrackRow.current) Qs.colors.onSelected else Qs.colors.action,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Qs.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
