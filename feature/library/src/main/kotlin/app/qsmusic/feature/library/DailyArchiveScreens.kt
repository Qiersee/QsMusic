package app.qsmusic.feature.library

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.CollectionFooter
import app.qsmusic.core.designsystem.component.EmptyState
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.LargeTitle
import app.qsmusic.core.designsystem.component.Loading
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PlayShuffleButtons
import app.qsmusic.core.designsystem.component.TrackRow
import app.qsmusic.core.designsystem.component.songsSummary
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.Track
import app.qsmusic.core.recommend.DailyArchiveSummary
import app.qsmusic.core.recommend.RecommendationEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class DailyArchiveListViewModel @Inject constructor(
    private val recommend: RecommendationEngine,
    private val library: LibraryRepository,
) : ViewModel() {
    private val _archives = MutableStateFlow<List<DailyArchiveSummary>?>(null)
    val archives: StateFlow<List<DailyArchiveSummary>?> = _archives.asStateFlow()

    init {
        viewModelScope.launch {
            val today = LocalDate.now().toString()
            if (recommend.getDailyPlatformArchive(today).isNullOrEmpty()) {
                runCatching { library.todayPlatformRecommendations(refresh = false) }.getOrNull()
            }
            recommend.archivesVersion.collectLatest {
                _archives.value = runCatching { recommend.listDailyPlatformArchives() }.getOrDefault(emptyList())
            }
        }
    }
}

@Composable
fun DailyArchiveListScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenDate: (String) -> Unit,
    viewModel: DailyArchiveListViewModel = hiltViewModel(),
) {
    val archives by viewModel.archives.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 } }
    val today = remember { LocalDate.now().toString() }

    GlassPage(onBack, contentPadding, title = UiText.DailyPlatformPicks(), titleVisible = scrolled) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            item { LargeTitle(UiText.DailyPlatformPicks()) }
            when {
                archives == null -> item { Loading() }
                archives.orEmpty().isEmpty() -> item { EmptyState(UiText.NoDailyPicksSavedYet(), "") }
                else -> items(archives.orEmpty(), key = { it.date }) { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDate(item.date) }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF3B1D5E), Color(0xFF9E3B6E)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (item.coverUrl != null) {
                                Artwork(item.coverUrl, 58.dp, corner = 10.dp)
                            } else {
                                Icon(painterResource(R.drawable.ic_calendar), null, tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    displayArchiveDate(item.date),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = Qs.colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item.date == today) {
                                    Text(
                                        UiText.Today(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Qs.colors.accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Qs.colors.accent.copy(alpha = 0.14f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                UiText.SongCount(item.trackCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = Qs.colors.secondaryLabel,
                            )
                        }
                        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

data class DailyArchiveDetailState(
    val date: String,
    val tracks: List<Track>? = null,
    val currentKey: String? = null,
)

@HiltViewModel
class DailyArchiveDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val recommend: RecommendationEngine,
    private val library: LibraryRepository,
    private val player: PlayerController,
) : ViewModel() {
    val date: String = checkNotNull(savedStateHandle[DATE_ARG])
    private val autoPlay: Boolean = savedStateHandle[AUTO_PLAY_ARG] ?: false
    private val _tracks = MutableStateFlow<List<Track>?>(recommend.getDailyPlatformArchive(date))
    private var autoPlayed = false

    val state: StateFlow<DailyArchiveDetailState> = combine(_tracks, player.state.map { it.track?.key }.distinctUntilChanged()) { list, key ->
        DailyArchiveDetailState(date, list, key)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DailyArchiveDetailState(date, _tracks.value))

    init {
        viewModelScope.launch {
            val today = LocalDate.now().toString()
            val list = if (date == today) {
                runCatching { library.todayPlatformRecommendations(refresh = false) }.getOrNull()
                    ?: recommend.getDailyPlatformArchive(date).orEmpty()
            } else {
                recommend.getDailyPlatformArchive(date).orEmpty()
            }
            _tracks.value = list
            if (autoPlay && !autoPlayed && list.isNotEmpty()) {
                autoPlayed = true
                val curCtx = player.state.value.context
                if (curCtx?.kind != PlayContextKind.PlatformDaily || curCtx.sourceId != date) {
                    play(0)
                }
            }
        }
    }

    fun play(index: Int) {
        val list = _tracks.value.orEmpty()
        if (list.isEmpty()) return
        player.playTracks(list, index, PlayContext(UiText.ServicePicks() + " · " + displayArchiveDate(date), PlayContextKind.PlatformDaily, sourceId = date))
    }

    fun shuffle() {
        val list = _tracks.value.orEmpty()
        if (list.isEmpty()) return
        player.playTracks(list.shuffled(), 0, PlayContext(UiText.ServicePicks() + " · " + displayArchiveDate(date), PlayContextKind.PlatformDaily, sourceId = date))
    }

    companion object {
        const val DATE_ARG = "date"
        const val AUTO_PLAY_ARG = "autoPlay"
    }
}

@Composable
fun DailyArchiveDetailScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: DailyArchiveDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 } }

    GlassPage(onBack, contentPadding, title = displayArchiveDate(state.date), titleVisible = scrolled) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            item { LargeTitle(displayArchiveDate(state.date)) }
            item {
                PlayShuffleButtons(
                    onPlay = { viewModel.play(0) },
                    onShuffle = { viewModel.shuffle() },
                    enabled = state.tracks?.isNotEmpty() == true,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            when {
                state.tracks == null -> item { Loading() }
                state.tracks.orEmpty().isEmpty() -> item { EmptyState(UiText.NoPicksForThisDay(), "") }
                else -> itemsIndexed(state.tracks.orEmpty(), key = { i, t -> "$i-${t.key}" }) { index, track ->
                    TrackRow(track, onClick = { viewModel.play(index) }, isCurrent = track.key == state.currentKey)
                }
            }
            state.tracks?.takeIf { it.isNotEmpty() }?.let { tracks ->
                item { CollectionFooter(listOf(songsSummary(tracks))) }
            }
        }
    }
}

private fun displayArchiveDate(value: String): String = runCatching {
    LocalDate.parse(value).format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
}.getOrDefault(value)
