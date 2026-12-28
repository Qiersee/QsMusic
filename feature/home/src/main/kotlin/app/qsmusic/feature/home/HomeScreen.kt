package app.qsmusic.feature.home

import app.qsmusic.core.designsystem.component.currentTrack
import app.qsmusic.core.designsystem.component.LocalHighlightTrackRow
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.HomeSection
import app.qsmusic.core.model.Personalization
import androidx.compose.ui.draw.clipToBounds
import app.qsmusic.core.model.UiText

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import app.qsmusic.core.designsystem.component.RecoveryActionSpec
import app.qsmusic.core.designsystem.component.RecoveryInlineBanner
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.CollectionFooter
import app.qsmusic.core.designsystem.component.EmptyState
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.LargeTitle
import app.qsmusic.core.designsystem.component.Loading
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.PlayShuffleButtons
import app.qsmusic.core.designsystem.component.SectionHeader
import app.qsmusic.core.designsystem.component.TrackRow
import app.qsmusic.core.designsystem.component.sharedCover
import app.qsmusic.core.designsystem.component.songsSummary
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.LocalQsColors
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track

private const val RECENT_PREVIEW = 6

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenMe: () -> Unit,
    onLogin: () -> Unit,
    onOpenList: (HomeList) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    personalization: Personalization = Personalization(),
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.enterHome() }
    val context = LocalContext.current
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }

    LaunchedEffect(state.message) {
        state.message?.let {
            app.qsmusic.core.model.PhoneNotices.show(it, app.qsmusic.core.model.PhoneNotices.Kind.Music)
            viewModel.consumeMessage()
        }
    }

    val date = rememberHomeDate()
    LaunchedEffect(viewModel, date) { viewModel.checkDate(date) }

    val heroCovers = remember(state.smartDaily.data, state.platformRecommends) {
        val daily = state.smartDaily.data.orEmpty().mapNotNull { it.coverUrl }
        val lists = state.platformRecommends.flatMap { (_, p) -> p.mapNotNull { it.coverUrl } }
        (daily + lists).filter { it.isNotBlank() }.distinct().take(40)
    }
    val heroHeight = heroHeight()

    val homeIsDark = when (personalization.homeTheme) {
        app.qsmusic.core.model.HomeTheme.Dark -> true
        app.qsmusic.core.model.HomeTheme.Light -> false
        app.qsmusic.core.model.HomeTheme.System -> Qs.colors.isDark
    }
    val homeColors = app.qsmusic.core.designsystem.theme.qsColorsForPalette(if (homeIsDark) NightColors else DayHomeColors)
    val homeBase = if (homeIsDark) NightBase else DayBase

    val ambient = rememberAmbientTime()
    CompositionLocalProvider(LocalQsColors provides homeColors, LocalAmbientTime provides ambient) {
    NightTypography(enabled = homeIsDark) {
    Box(Modifier.fillMaxSize().background(homeBase)) {
    HomeSky(listState, heroHeight, dark = homeIsDark)
    val sections = personalization.visible.filter { section ->
        when (section) {
            HomeSection.ForYou -> state.forYou.isNotEmpty()
            HomeSection.Charts -> state.charts.isNotEmpty()
            else -> true
        }
    }
    val heroFirst = sections.firstOrNull() == HomeSection.Today
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = if (heroFirst) PaddingValues(bottom = contentPadding.calculateBottomPadding()) else contentPadding,
    ) {
        if (HomeSection.Today !in sections && !state.anyLoggedIn && state.recent.data.isNullOrEmpty()) {
            item(key = "account") {
                RecoveryInlineBanner(
                    title = UiText.WelcomeToQsmusic(),
                    action = RecoveryActionSpec(UiText.ScanToSignInToNetease(), onLogin),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        } else if (sections.isEmpty()) item {
            EmptyState(UiText.NoPicksForThisDay(), "") { PillButton(UiText.Me(), onOpenMe) }
        }
        sections.forEach { section ->
            when (section) {
                HomeSection.Today -> {
                    item(key = "todayHero") {
                        Box(if (heroFirst) Modifier else Modifier.clipToBounds()) {
                            TodayHero(
                                date = date,
                                covers = heroCovers,
                                height = heroHeight,
                                canPlay = state.smartDaily.data?.isNotEmpty() == true,
                                onPlay = viewModel::playSmartDaily,
                                onOpen = { onOpenList(HomeList.SmartDaily) },
                                dark = homeIsDark,
                            )
                        }
                    }
                    if (state.smartDaily.data.isNullOrEmpty()) item(key = "dailyStatus") {
                        DailyStatus(state, onLogin, viewModel::refresh)
                    }
                }
                HomeSection.Roam -> {
                    item(key = "roamRow") {
                        RoamRow(
                            songCount = state.seaTrackCount,
                            loading = state.seaLoading,
                            onClick = viewModel::playSeaShuffle,
                            lightMotion = personalization.lightRoamMotion,
                            dark = homeIsDark,
                        )
                    }
                }
                HomeSection.ForYou -> {
                    item(key = "header:forYou") {
                        val refreshing = state.refreshingRows.isNotEmpty()
                        HomeSectionTitle(UiText.ForYou(), refreshing, onClick = viewModel::refreshForYou)
                    }
                    item(key = "row:forYou") {
                        val row = rememberLazyListState()
                        val busy = state.forYouLoading
                        val ended = state.forYouEnded
                        LazyRow(
                            state = row,
                            modifier = Modifier.pointerInput(state.forYou.size, busy, ended) {
                                if (!busy && !ended) awaitEachGesture {
                                    val down = awaitFirstDown(false, PointerEventPass.Initial)
                                    val atEnd = !row.canScrollForward
                                    while (true) {
                                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val delta = change.position - down.position
                                        if (kotlin.math.abs(delta.y) > 24.dp.toPx()) break
                                        if (atEnd && delta.x < -36.dp.toPx()) {
                                            viewModel.loadMoreForYou()
                                            break
                                        }
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.forYou, key = { "fy:${it.source.name}:${it.id}" }) { p ->
                                PlaylistCard(p, showSource = true) { onOpenPlaylist(p) }
                            }
                            item(key = "more:forYou") {
                                val slot by androidx.compose.animation.core.animateDpAsState(
                                    if (busy) 56.dp else 0.dp, androidx.compose.animation.core.tween(240), label = "rowMore",
                                )
                                Box(Modifier.width(slot).height(140.dp), contentAlignment = Alignment.Center) {
                                    if (slot > 8.dp) CircularProgressIndicator(
                                        color = Qs.colors.secondaryLabel, strokeWidth = 2.dp,
                                        modifier = Modifier.size(22.dp).graphicsLayer { alpha = (slot / 56.dp).coerceIn(0f, 1f) },
                                    )
                                }
                            }
                        }
                    }
                }
                HomeSection.Charts -> {
                    item(key = "header:charts") { HomeSectionTitle(UiText.TrendingNow(), false, onClick = null) }
                    item(key = "row:charts") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.charts, key = { (chart, _) -> "chart:" + chart.id }) { (chart, tracks) ->
                                ChartCard(
                                    chart = chart,
                                    tracks = tracks,
                                    currentKey = state.currentKey,
                                    onOpen = { onOpenPlaylist(chart) },
                                    onPlay = { index -> viewModel.playChart(chart, tracks, index) },
                                )
                            }
                        }
                    }
                }
                HomeSection.Recent -> {
                    item(key = "header:recent") { SectionHeader(UiText.RecentlyPlayed(), action = UiText.All(), onAction = { onOpenList(HomeList.Recent) }) }
                    val recent = state.recent
                    when {
                        recent.error != null -> item { SectionError(UiText.CouldnTLoad(), viewModel::refresh) }
                        recent.data == null -> item { Loading() }
                        recent.data.isEmpty() -> item { EmptyState(UiText.NoListeningHistoryYet(), "") }
                        else -> itemsIndexed(recent.data.take(RECENT_PREVIEW), key = { _, t -> "recent:" + t.key }) { index, track ->
                            TrackRow(track, onClick = { viewModel.playRecent(index) }, isCurrent = track.key == state.currentKey)
                        }
                    }
                }
            }
        }
    }
    Box(
        Modifier.graphicsLayer {
            alpha = if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / 72.dp.toPx()).coerceIn(0f, 1f)
        },
    ) { StatusBarScrim(contentPadding.calculateTopPadding() + 28.dp, dark = homeIsDark) }
    }
    }
    }
}

@Composable
private fun DailyStatus(state: HomeUiState, onLogin: () -> Unit, retry: () -> Unit) {
    val loading = state.dailyLoading
    val wait by produceState(0, loading, state.dailyAttempt) {
        value = 0
        if (loading) {
            delay(300)
            value = 1
            delay(7700)
            value = 2
        }
    }
    if (loading && wait == 0) return
    val failed = state.smartDaily.error != null
    val action = when {
        loading && wait < 2 -> null
        loading || failed -> RecoveryActionSpec(UiText.Retry(), retry)
        !state.anyLoggedIn -> RecoveryActionSpec(UiText.ScanToSignInToNetease(), onLogin)
        else -> RecoveryActionSpec(UiText.Retry(), retry)
    }
    RecoveryInlineBanner(
        title = when {
            loading -> UiText.LoadingPicks()
            failed -> UiText.CouldnTLoad()
            else -> UiText.NoPicksForThisDay()
        },
        action = action,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun HomeSky(listState: androidx.compose.foundation.lazy.LazyListState, heroHeight: androidx.compose.ui.unit.Dp, dark: Boolean = true) {
    if (!dark) return
    Box(
        Modifier.fillMaxSize().drawBehind {
            val w = size.width
            val h = size.height
            drawCircle(
                Brush.radialGradient(listOf(Color(0x1A2A3D80), Color.Transparent), Offset(w * 0.12f, h * 0.86f), w * 0.9f),
                w * 0.9f, Offset(w * 0.12f, h * 0.86f),
            )
            drawCircle(
                Brush.radialGradient(listOf(Color(0x14184A5A), Color.Transparent), Offset(w * 0.95f, h * 0.62f), w * 0.7f),
                w * 0.7f, Offset(w * 0.95f, h * 0.62f),
            )
        },
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(heroHeight * 1.75f)
            .graphicsLayer {
                val heroPx = heroHeight.toPx()
                val scroll = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else heroPx
                translationY = -scroll * 0.4f
                alpha = (1f - scroll / (heroPx * 1.3f)).coerceAtLeast(0.28f)
            },
    ) {
        FlowingNight(
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0f to Color.White, 0.42f to Color.White, 0.72f to Color.White.copy(alpha = 0.45f), 1f to Color.Transparent),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                },
            base = false,
        )
    }
}

@Composable
private fun StatusBarScrim(height: androidx.compose.ui.unit.Dp, dark: Boolean = true) {
    val base = if (dark) NightBase else DayBase
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(Brush.verticalGradient(0f to base.copy(alpha = 0.94f), 0.6f to base.copy(alpha = 0.6f), 1f to Color.Transparent)),
    )
}

private fun platformFullName(source: Source): String = when (source) {
    Source.Netease -> UiText.NetEaseMusic()
    Source.Spotify -> "Spotify"
    Source.QQ -> UiText.QqMusic()
    Source.Kugou -> UiText.KugouMusic()
    Source.AppleMusic -> "Apple Music"
    Source.YouTube -> "YouTube Music"
    Source.Bilibili -> UiText.Bilibili()
    Source.Qishui -> UiText.Qishui()
    Source.Local -> UiText.LocalMusic()
}

@Composable
private fun PlaylistCard(playlist: Playlist, showSource: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Artwork(playlist.coverUrl, 140.dp, Modifier.sharedCover(playlist.coverUrl), corner = 10.dp)
        Spacer(Modifier.height(6.dp))
        if (showSource) TitleWithSource(playlist.name, playlist.source) else Text(
            playlist.name,
            style = MaterialTheme.typography.bodyMedium,
            color = Qs.colors.label,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeSectionTitle(title: String, refreshing: Boolean, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .then(if (onClick != null) Modifier.clickable(enabled = !refreshing, onClick = onClick) else Modifier)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Qs.colors.label)
            val spin by animateFloatAsState(if (refreshing) 1f else 0f, tween(220), label = "titleSpin")
            if (spin > 0.01f) CircularProgressIndicator(
                color = Qs.colors.secondaryLabel,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp).graphicsLayer { alpha = spin },
            )
        }
    }
}

@Composable
private fun ChartCard(
    chart: Playlist,
    tracks: List<Track>,
    currentKey: String?,
    onOpen: () -> Unit,
    onPlay: (Int) -> Unit,
) {
    Column(
        Modifier
            .width(296.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (Qs.colors.isDark) Qs.colors.label.copy(alpha = 0.06f) else Color(0xFFF5F5F7))
            .padding(bottom = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlatformLogo(chart.source, size = 14.dp, color = Qs.colors.label)
            Spacer(Modifier.width(8.dp))
            Text(
                chart.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = Qs.colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Qs.colors.secondaryLabel,
                modifier = Modifier.size(16.dp),
            )
        }
        tracks.take(3).forEachIndexed { index, track ->
            Row(
                Modifier.fillMaxWidth().currentTrack(track.key == currentKey).clickable { onPlay(index) }.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(track.coverUrl, 46.dp, corner = 6.dp)
                Text(
                    "${index + 1}",
                    modifier = Modifier.width(30.dp),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Light),
                    color = Qs.colors.label,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (track.key != currentKey) Qs.colors.label else if (LocalHighlightTrackRow.current) Qs.colors.onSelected else Qs.colors.action,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        track.artists.joinToString(" / ") { it.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = Qs.colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionError(message: String, onRetry: () -> Unit) {
    EmptyState(UiText.CouldnTLoad(), message) { PillButton(UiText.Retry(), onRetry) }
}

@Composable
fun TrackListScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: TrackListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.enterList() }
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 } }
    val night = state.list == HomeList.SmartDaily
    val density = androidx.compose.ui.platform.LocalDensity.current
    val listColors = if (night) app.qsmusic.core.designsystem.theme.qsColorsForPalette(NightColors) else LocalQsColors.current
    CompositionLocalProvider(LocalQsColors provides listColors) {
    NightTypography(enabled = night) {
    GlassPage(
        onBack, contentPadding, title = if (night) UiText.PicksForYouToday() else state.list.title, titleVisible = scrolled,
        edgeFade = if (night) {
            {
                if (listState.firstVisibleItemIndex > 0) 1f
                else (listState.firstVisibleItemScrollOffset / with(density) { 96.dp.toPx() }).coerceIn(0f, 1f)
            }
        } else null,
        actions = { backdrop ->
            if (state.sources.size > 1) {
                app.qsmusic.core.designsystem.component.GlassMenuButton(
                    backdrop, R.drawable.ic_more, UiText.More(),
                    items = {
                        listOf(
                            app.qsmusic.core.designsystem.component.MorphMenuItem(
                                if (state.sourceOverride == null) UiText.SwitchSource() else UiText.SwitchSource() + " · " + state.sourceOverride!!.label,
                                R.drawable.ic_music_note,
                                children = listOf(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.Automatic(), checked = state.sourceOverride == null) { viewModel.setSource(null) }) +
                                    state.sources.map { src -> app.qsmusic.core.designsystem.component.MorphMenuItem(src.label, checked = state.sourceOverride == src) { viewModel.setSource(src) } },
                            ),
                        )
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        if (night) NightHeaderBackground(listState)
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            item { if (night) NightTitle() else LargeTitle(state.list.title) }
            item {
                PlayShuffleButtons(
                    onPlay = { viewModel.play(0) },
                    onShuffle = { viewModel.shuffle() },
                    enabled = state.tracks?.isNotEmpty() == true,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            when {
                state.error != null -> item { EmptyState(UiText.CouldnTLoad(), state.error.orEmpty()) }
                state.tracks == null -> item { Loading() }
                state.tracks.orEmpty().isEmpty() -> item { EmptyState(UiText.NoRecommendationsYet(), "") }
                else -> itemsIndexed(state.tracks.orEmpty(), key = { _, t -> t.key }) { index, track ->
                    TrackRow(track, onClick = { viewModel.play(index) }, isCurrent = track.key == state.currentKey)
                }
            }
            state.tracks?.takeIf { it.isNotEmpty() }?.let { tracks -> item { CollectionFooter(listOf(songsSummary(tracks))) } }
        }
        }
    }
    }
    }
}

@Composable
private fun NightHeaderBackground(listState: androidx.compose.foundation.lazy.LazyListState) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(heroHeight() + 80.dp)
            .graphicsLayer {
                translationY = if (listState.firstVisibleItemIndex == 0) -listState.firstVisibleItemScrollOffset.toFloat() else -size.height
            },
    ) {
        FlowingNight(Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to NightBase.copy(alpha = 0.35f), 0.45f to Color.Transparent, 1f to NightBase),
            ),
        )
    }
}

@Composable
private fun NightTitle() {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 28.dp, bottom = 8.dp)) {
        Text(todayLabel(), color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.1.sp, maxLines = 1)
        Text(UiText.PicksForYouToday(), pageTitle = true, style = MaterialTheme.typography.displaySmall, color = Color.White)
    }
}

@Composable
private fun TitleWithSource(name: String, source: Source) {
    val style = MaterialTheme.typography.bodyMedium
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val widthPx = with(androidx.compose.ui.platform.LocalDensity.current) { 140.dp.roundToPx() }
    val logo = androidx.compose.ui.text.Placeholder(13.sp, 13.sp, androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter)
    val text = remember(name, style, widthPx) {
        fun build(s: String) = androidx.compose.ui.text.buildAnnotatedString {
            append(s); append(" "); appendInlineContent("src", "·")
        }
        fun fits(t: androidx.compose.ui.text.AnnotatedString) = !measurer.measure(
            t, style,
            maxLines = 2,
            constraints = androidx.compose.ui.unit.Constraints(maxWidth = widthPx),
            placeholders = listOf(androidx.compose.ui.text.AnnotatedString.Range(logo, t.length - 1, t.length)),
        ).hasVisualOverflow
        val full = build(name)
        if (fits(full)) full else {
            var lo = 0
            var hi = name.length
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (fits(build(name.take(mid).trimEnd() + "…"))) lo = mid else hi = mid - 1
            }
            build(name.take(lo).trimEnd() + "…")
        }
    }
    Text(
        text,
        inlineContent = mapOf(
            "src" to androidx.compose.foundation.text.InlineTextContent(logo) {
                PlatformLogo(source, size = 13.dp, color = Qs.colors.secondaryLabel)
            },
        ),
        style = style,
        color = Qs.colors.label,
        minLines = 2,
        maxLines = 2,
    )
}
