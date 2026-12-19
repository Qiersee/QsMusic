package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.lastfm.LastFmClient
import app.qsmusic.core.data.lastfm.LastFmSession
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.EmptyState
import app.qsmusic.core.designsystem.component.GlassMenuButton
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.Source
import app.qsmusic.core.recommend.AlbumStat
import app.qsmusic.core.recommend.ArtistStat
import app.qsmusic.core.recommend.ListeningStats
import app.qsmusic.core.recommend.ListeningStatsRepository
import app.qsmusic.core.recommend.PlatformStat
import app.qsmusic.core.recommend.StatsRange
import app.qsmusic.core.recommend.TrackStat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class ListeningStatsViewModel @Inject constructor(
    private val repo: ListeningStatsRepository,
    private val lastFm: LastFmClient,
) : ViewModel() {
    private val _range = MutableStateFlow(StatsRange.All)
    val range: StateFlow<StatsRange> = _range.asStateFlow()

    private val _stats = MutableStateFlow<ListeningStats?>(null)
    val stats: StateFlow<ListeningStats?> = _stats.asStateFlow()

    val lastFmSession: StateFlow<LastFmSession> = lastFm.session

    private val _lastFmPending = MutableStateFlow(0)
    val lastFmPending: StateFlow<Int> = _lastFmPending.asStateFlow()

    private val _lastFmBusy = MutableStateFlow(false)
    val lastFmBusy: StateFlow<Boolean> = _lastFmBusy.asStateFlow()

    private val _lastFmStatus = MutableStateFlow<Pair<String, Boolean>?>(null)
    val lastFmStatus: StateFlow<Pair<String, Boolean>?> = _lastFmStatus.asStateFlow()

    init {
        viewModelScope.launch {
            combine(_range, repo.version) { r, _ -> r }.collectLatest { r ->
                _stats.value = runCatching { repo.query(r) }.getOrDefault(ListeningStats())
            }
        }
    }

    fun setRange(r: StatsRange) { _range.value = r }

    fun refreshLastFmPending() {
        viewModelScope.launch {
            _lastFmPending.value = runCatching { lastFm.pendingCount() }.getOrDefault(0)
        }
    }

    fun clearLastFmStatus() { _lastFmStatus.value = null }

    fun loginAndUploadLastFm(apiKey: String, apiSecret: String, username: String, password: String) {
        if (_lastFmBusy.value) return
        viewModelScope.launch {
            _lastFmBusy.value = true
            _lastFmStatus.value = null
            val auth = lastFm.authenticate(apiKey, apiSecret, username, password)
            if (auth.isFailure) {
                _lastFmStatus.value = (auth.exceptionOrNull()?.message ?: "登录失败") to true
                _lastFmBusy.value = false
                return@launch
            }
            val upload = lastFm.uploadPendingScrobbles(reuploadAllRecent = false)
            _lastFmStatus.value = upload.fold(
                onSuccess = { res ->
                    when {
                        res.total == 0 -> "已登录 ${auth.getOrNull()}，近 14 天暂无待上传记录" to false
                        res.ignored > 0 -> "已上传 ${res.uploaded} 条记录（忽略 ${res.ignored} 条）" to false
                        else -> "已成功上传 ${res.uploaded} 条记录到 Last.fm" to false
                    }
                },
                onFailure = { e -> (e.message ?: "上传失败") to true },
            )
            _lastFmPending.value = runCatching { lastFm.pendingCount() }.getOrDefault(0)
            _lastFmBusy.value = false
        }
    }

    fun uploadToLastFm(reuploadAllRecent: Boolean) {
        if (_lastFmBusy.value) return
        viewModelScope.launch {
            _lastFmBusy.value = true
            _lastFmStatus.value = null
            val upload = lastFm.uploadPendingScrobbles(reuploadAllRecent = reuploadAllRecent)
            _lastFmStatus.value = upload.fold(
                onSuccess = { res ->
                    when {
                        res.total == 0 -> "近 14 天没有待上传的新记录" to false
                        res.ignored > 0 -> "已上传 ${res.uploaded} 条记录（忽略 ${res.ignored} 条）" to false
                        else -> "已成功上传 ${res.uploaded} 条记录到 Last.fm" to false
                    }
                },
                onFailure = { e -> (e.message ?: "上传失败") to true },
            )
            _lastFmPending.value = runCatching { lastFm.pendingCount() }.getOrDefault(0)
            _lastFmBusy.value = false
        }
    }

    fun disconnectLastFm() {
        lastFm.disconnect()
        _lastFmStatus.value = null
        refreshLastFmPending()
    }
}

@Composable
fun ListeningStatsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: ListeningStatsViewModel = hiltViewModel(),
) {
    val range by viewModel.range.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val lastFmSession by viewModel.lastFmSession.collectAsStateWithLifecycle()
    val lastFmPending by viewModel.lastFmPending.collectAsStateWithLifecycle()
    val lastFmBusy by viewModel.lastFmBusy.collectAsStateWithLifecycle()
    val lastFmStatus by viewModel.lastFmStatus.collectAsStateWithLifecycle()
    var showLastFmSheet by remember { mutableStateOf(false) }

    LaunchedEffect(showLastFmSheet) {
        if (showLastFmSheet) {
            viewModel.clearLastFmStatus()
            viewModel.refreshLastFmPending()
        }
    }

    val scrollState = rememberScrollState()
    OnScrollToTop { scrollState.animateScrollTo(0) }

    GlassPage(
        onBack,
        contentPadding,
        title = UiText.ListeningStats(),
        background = Qs.colors.groupedBackground,
        actions = { backdrop ->
            GlassMenuButton(
                backdrop,
                R.drawable.ic_more,
                UiText.More(),
                items = {
                    listOf(
                        MorphMenuItem("上传到 Last.fm", R.drawable.ic_arrow_up) {
                            showLastFmSheet = true
                        },
                    )
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(2.dp))
            RangeSegmentedBar(range, viewModel::setRange)

            val data = stats
            if (data == null) {
                Box(Modifier.fillMaxWidth().height(200.dp))
            } else if (data.totalListenMs == 0L && data.totalPlays == 0) {
                EmptyState(UiText.NoListeningHistory(), "")
            } else {
                AnimatedContent(
                    targetState = data,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                    label = "statsRangeSwap",
                ) { s ->
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        HeroSummaryCard(s)
                        if (s.platforms.isNotEmpty()) PlatformBreakdownCard(s.platforms)
                        if (s.timeBuckets.any { it > 0L }) TimeOfDayCard(s.timeBuckets)
                        if (s.topArtists.isNotEmpty()) ArtistRankingCard(s.topArtists)
                        if (s.topAlbums.isNotEmpty()) AlbumRankingCard(s.topAlbums)
                        if (s.topTracks.isNotEmpty()) TrackRankingCard(s.topTracks)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showLastFmSheet) {
        LastFmUploadSheet(
            session = lastFmSession,
            pendingCount = lastFmPending,
            busy = lastFmBusy,
            statusText = lastFmStatus?.first,
            isError = lastFmStatus?.second == true,
            onDismiss = { showLastFmSheet = false },
            onLoginAndUpload = viewModel::loginAndUploadLastFm,
            onUpload = viewModel::uploadToLastFm,
            onDisconnect = viewModel::disconnectLastFm,
        )
    }
}

@Composable
private fun RangeSegmentedBar(selected: StatsRange, onSelect: (StatsRange) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Qs.colors.fill)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        StatsRange.entries.forEach { r ->
            val active = r == selected
            val cardBg = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Qs.colors.background
            val bg by animateColorAsState(
                if (active) cardBg else Color.Transparent,
                tween(200),
                label = "rangeBg",
            )
            val textColor by animateColorAsState(
                if (active) Qs.colors.label else Qs.colors.secondaryLabel,
                tween(200),
                label = "rangeTxt",
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable { onSelect(r) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    r.label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = if (r.label.length > 9) 11.sp else 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HeroSummaryCard(s: ListeningStats) {
    val totalMins = (s.totalListenMs / 60_000L).coerceAtLeast(0L)
    val hours = totalMins / 60L
    val mins = totalMins % 60L
    val completionPct = if (s.totalPlays > 0) ((s.completedPlays * 100f) / s.totalPlays).roundToInt().coerceIn(0, 100) else 0

    StatsSectionCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(UiText.TotalListeningTime(), style = MaterialTheme.typography.labelLarge, color = Qs.colors.secondaryLabel)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hours > 0L) {
                        Text(
                            hours.toString(),
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Bold,
                            color = Qs.colors.label,
                            lineHeight = 44.sp,
                        )
                        Text(
                            UiText.H(),
                            style = MaterialTheme.typography.titleMedium,
                            color = Qs.colors.secondaryLabel,
                            modifier = Modifier.padding(bottom = 5.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        if (hours == 0L && mins == 0L) "< 1" else mins.toString(),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = Qs.colors.label,
                        lineHeight = 44.sp,
                    )
                    Text(
                        UiText.Min(),
                        style = MaterialTheme.typography.titleMedium,
                        color = Qs.colors.secondaryLabel,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = Qs.colors.separator)
            Row(Modifier.fillMaxWidth()) {
                KpiCell(UiText.Plays(), "${s.totalPlays}", Modifier.weight(1f))
                KpiCell(UiText.CompletionRate(), "$completionPct%", Modifier.weight(1f))
                KpiCell(UiText.DaysListened(), UiText.DayCount(s.activeDays), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun KpiCell(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Qs.colors.label)
        Text(label, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
    }
}

@Composable
private fun PlatformBreakdownCard(platforms: List<PlatformStat>) {
    StatsSectionCard(title = UiText.TimeByService()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Qs.colors.fill),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                platforms.forEach { p ->
                    val w by animateFloatAsState(
                        p.fraction.coerceAtLeast(0.03f),
                        spring(dampingRatio = 0.82f, stiffness = 260f),
                        label = "platBar",
                    )
                    Box(
                        Modifier
                            .weight(w)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(platformAccent(p.source)),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                platforms.forEach { p ->
                    val pct = (p.fraction * 100f).roundToInt()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(platformAccent(p.source)),
                            contentAlignment = Alignment.Center,
                        ) {
                            PlatformLogo(p.source, size = 16.dp, color = Color.White)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.source.label, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = Qs.colors.label)
                            Text(UiText.PlayCount(p.playCount), style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatListenDuration(p.listenMs), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = Qs.colors.label)
                            Text("$pct%", style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeOfDayCard(buckets: List<Long>) {
    val labels = listOf(UiText.EarlyMorning(), UiText.Afternoon(), UiText.Evening(), UiText.LateNight())
    val maxVal = buckets.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val peakIdx = buckets.indices.maxByOrNull { buckets[it] } ?: 0
    StatsSectionCard(title = UiText.TimeOfDay()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            buckets.forEachIndexed { idx, ms ->
                val targetFrac = (ms.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f)
                val animatedFrac by animateFloatAsState(
                    targetFrac,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 240f),
                    label = "timeBar",
                )
                val isPeak = idx == peakIdx && ms > 0L
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        if (ms > 0L) formatShortListenTime(ms) else "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPeak) Qs.colors.accent else Qs.colors.secondaryLabel,
                        maxLines = 1,
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(74.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.55f)
                                .fillMaxHeight(animatedFrac)
                                .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                .background(
                                    if (isPeak) {
                                        Brush.verticalGradient(listOf(Qs.colors.accent, Qs.colors.accent.copy(alpha = 0.65f)))
                                    } else {
                                        Brush.verticalGradient(listOf(Qs.colors.secondaryLabel.copy(alpha = 0.35f), Qs.colors.secondaryLabel.copy(alpha = 0.16f)))
                                    },
                                ),
                        )
                    }
                    Text(
                        labels[idx],
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (isPeak) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (isPeak) Qs.colors.label else Qs.colors.secondaryLabel,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistRankingCard(artists: List<ArtistStat>) {
    val maxMs = artists.firstOrNull()?.listenMs?.coerceAtLeast(1L) ?: 1L
    StatsSectionCard(title = UiText.TopArtistsByTime()) {
        Column(Modifier.padding(vertical = 6.dp)) {
            artists.forEachIndexed { idx, artist ->
                if (idx > 0) HorizontalDivider(Modifier.padding(start = 74.dp, end = 16.dp), thickness = 0.5.dp, color = Qs.colors.separator)
                val ratio by animateFloatAsState(
                    (artist.listenMs.toFloat() / maxMs.toFloat()).coerceIn(0.05f, 1f),
                    spring(dampingRatio = 0.85f, stiffness = 260f),
                    label = "artistBar",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RankNumber(idx + 1)
                    Spacer(Modifier.width(8.dp))
                    Artwork(artist.coverUrl, 44.dp, corner = 22.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                artist.name,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = Qs.colors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                formatListenDuration(artist.listenMs),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Qs.colors.secondaryLabel,
                            )
                        }
                        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Qs.colors.fill)) {
                            Box(
                                Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(if (idx == 0) Qs.colors.accent else Qs.colors.accent.copy(alpha = 0.58f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumRankingCard(albums: List<AlbumStat>) {
    val maxMs = albums.firstOrNull()?.listenMs?.coerceAtLeast(1L) ?: 1L
    StatsSectionCard(title = UiText.TopAlbumsByTime()) {
        Column(Modifier.padding(vertical = 6.dp)) {
            albums.forEachIndexed { idx, album ->
                if (idx > 0) HorizontalDivider(Modifier.padding(start = 74.dp, end = 16.dp), thickness = 0.5.dp, color = Qs.colors.separator)
                val ratio by animateFloatAsState(
                    (album.listenMs.toFloat() / maxMs.toFloat()).coerceIn(0.05f, 1f),
                    spring(dampingRatio = 0.85f, stiffness = 260f),
                    label = "albumBar",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RankNumber(idx + 1)
                    Spacer(Modifier.width(8.dp))
                    Artwork(album.coverUrl, 46.dp, corner = 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                album.name,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = Qs.colors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                formatListenDuration(album.listenMs),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Qs.colors.secondaryLabel,
                            )
                        }
                        Text(
                            album.artistName,
                            style = MaterialTheme.typography.bodySmall,
                            color = Qs.colors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Qs.colors.fill)) {
                            Box(
                                Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(if (idx == 0) Color(0xFFFF9500) else Color(0xFFFF9500).copy(alpha = 0.55f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRankingCard(tracks: List<TrackStat>) {
    StatsSectionCard(title = UiText.MostPlayedSongs()) {
        Column(Modifier.padding(vertical = 6.dp)) {
            tracks.forEachIndexed { idx, track ->
                if (idx > 0) HorizontalDivider(Modifier.padding(start = 74.dp, end = 16.dp), thickness = 0.5.dp, color = Qs.colors.separator)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RankNumber(idx + 1)
                    Spacer(Modifier.width(8.dp))
                    Artwork(track.coverUrl, 42.dp, corner = 7.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            track.title,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = Qs.colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            PlatformLogo(track.source, size = 12.dp, color = Qs.colors.secondaryLabel)
                            Text(
                                track.artistName + " · " + UiText.PlayCount(track.playCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = Qs.colors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatListenDuration(track.listenMs),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.secondaryLabel,
                    )
                }
            }
        }
    }
}

@Composable
private fun RankNumber(rank: Int) {
    val color = when (rank) {
        1 -> Color(0xFFFF9F0A)
        2 -> Color(0xFF98989D)
        3 -> Color(0xFFBF7A3E)
        else -> Qs.colors.tertiaryLabel
    }
    Text(
        rank.toString(),
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = color,
        textAlign = TextAlign.Center,
        modifier = Modifier.width(22.dp),
    )
}

@Composable
private fun StatsSectionCard(
    title: String? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Qs.colors.label,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        val cardBg = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Qs.colors.background
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardBg),
        ) {
            content()
        }
    }
}

private fun platformAccent(source: Source): Color = when (source) {
    Source.Netease -> Color(0xFFE60026)
    Source.Spotify -> Color(0xFF1DB954)
    Source.QQ -> Color(0xFF31C27C)
    Source.Kugou -> Color(0xFF0091FF)
    Source.AppleMusic -> Color(0xFFFA243C)
    Source.YouTube -> Color(0xFFFF0000)
    Source.Bilibili -> Color(0xFFFB7299)
    Source.Qishui -> Color(0xFF00E5A0)
    Source.Local -> Color(0xFF607D8B)
}

internal fun formatListenDuration(ms: Long): String {
    val mins = (ms / 60_000L).coerceAtLeast(0L)
    if (mins == 0L) return UiText.Seconds((ms / 1000L).coerceAtLeast(1L))
    val h = mins / 60L
    val m = mins % 60L
    return when {
        h > 0L && m > 0L -> UiText.Hours(h) + " " + UiText.Minutes(m)
        h > 0L -> UiText.Hours(h)
        else -> UiText.Minutes(m)
    }
}

internal fun formatShortListenTime(ms: Long): String {
    val mins = ms / 60_000L
    return when {
        mins >= 60L -> UiText.Hours(String.format("%.1f", mins / 60f))
        mins >= 1L -> UiText.Minutes(mins)
        else -> UiText.Seconds((ms / 1000L).coerceAtLeast(1L))
    }
}
