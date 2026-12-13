package app.qsmusic.feature.home

import app.qsmusic.core.model.UiText

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import java.time.LocalDate
import java.time.LocalTime

private const val RECENT_PREVIEW = 6

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenMe: () -> Unit,
    onLogin: () -> Unit,
    onOpenList: (HomeList) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onOpenTodayPlatformDaily: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.enterHome() }
    val context = LocalContext.current
    val profile = state.profile
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }

    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> UiText.GoodMorning()
            in 12..17 -> UiText.GoodAfternoon()
            else -> UiText.GoodEvening()
        }
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item {
            LargeTitle(greeting) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Qs.colors.fill)
                        .clickable(onClick = onOpenMe),
                    contentAlignment = Alignment.Center,
                ) {
                    val avatar = profile?.avatarUrl
                    if (avatar != null) {
                        Artwork(avatar, 34.dp, corner = 17.dp)
                    } else {
                        Icon(painterResource(R.drawable.ic_person), UiText.Settings(), tint = Qs.colors.secondaryLabel, modifier = Modifier.padding(6.dp))
                    }
                }
            }
        }

        val hasAnyContent = state.anyLoggedIn ||
            state.smartDaily.data?.isNotEmpty() == true ||
            state.platformRecommends.isNotEmpty() ||
            state.recent.data?.isNotEmpty() == true

        if (!hasAnyContent) {
            item {
                EmptyState(UiText.WelcomeToQsmusic(), "") {
                    PillButton(UiText.ScanToSignInToNetease(), onLogin)
                }
            }
            return@LazyColumn
        }

        item(key = "heroRow") {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                val gap = 12.dp
                val tileSize = (maxWidth - gap) / 2
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    DailyTile(
                        tracks = state.smartDaily.data,
                        modifier = Modifier.size(tileSize),
                        onClick = { onOpenList(HomeList.SmartDaily) },
                    )
                    Column(
                        Modifier.width(tileSize).height(tileSize),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SplitActionTile(
                            title = UiText.LibraryMix(),
                            subtitle = if (state.seaSourceCount > 0) UiText.PlaylistCount(state.seaSourceCount) else null,
                            icon = R.drawable.ic_shuffle,
                            gradient = listOf(Color(0xFF0F2942), Color(0xFF1E517B), Color(0xFF1584A1)),
                            loading = state.seaLoading,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            onClick = viewModel::playSeaShuffle,
                        )
                        SplitActionTile(
                            title = UiText.ServicePicks(),
                            subtitle = if (state.platformDailyCount > 0) UiText.SongCount(state.platformDailyCount) else null,
                            icon = R.drawable.ic_calendar,
                            gradient = listOf(Color(0xFF3A1C5C), Color(0xFF7B2E6B), Color(0xFFC85A53)),
                            loading = false,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            onClick = onOpenTodayPlatformDaily,
                        )
                    }
                }
            }
        }

        if (state.likedPlaylists.isNotEmpty()) {
            item(key = "likedSpacer") { Spacer(Modifier.height(6.dp)) }
            items(state.likedPlaylists, key = { "liked:" + it.id }) { p ->
                LikedPlatformBanner(p) { onOpenPlaylist(p) }
            }
        }

        state.platformRecommends.forEach { (source, playlists) ->
            item(key = "header:${source.name}") {
                val refreshing = source in state.refreshingRows
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !refreshing) { viewModel.refreshPlatform(source) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            UiText.From(platformFullName(source)),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Qs.colors.label,
                        )
                        if (refreshing) {
                            CircularProgressIndicator(
                                color = Qs.colors.secondaryLabel,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            item(key = "row:${source.name}") {
                val row = rememberLazyListState()
                val busy = source in state.loadingRows
                val ended = source in state.endedRows
                LazyRow(
                    state = row,
                    modifier = Modifier.pointerInput(source, playlists.size, busy, ended) {
                        if (!busy && !ended) awaitEachGesture {
                            val down = awaitFirstDown(false, PointerEventPass.Initial)
                            val atEnd = !row.canScrollForward
                            while (true) {
                                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val delta = change.position - down.position
                                if (kotlin.math.abs(delta.y) > 24.dp.toPx()) break
                                if (atEnd && delta.x < -36.dp.toPx()) {
                                    viewModel.loadMore(source)
                                    break
                                }
                            }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(playlists, key = { "${source.name}:${it.id}" }) { p ->
                        PlaylistCard(p) { onOpenPlaylist(p) }
                    }

                    item(key = "more:${source.name}") {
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

        item { SectionHeader(UiText.RecentlyPlayed(), action = UiText.All(), onAction = { onOpenList(HomeList.Recent) }) }
        val recent = state.recent
        when {
            recent.error != null -> item { SectionError(recent.error, viewModel::refresh) }
            recent.data == null -> item { Loading() }
            recent.data.isEmpty() -> item { EmptyState(UiText.NoListeningHistoryYet(), "") }
            else -> itemsIndexed(recent.data.take(RECENT_PREVIEW), key = { _, t -> "recent:" + t.key }) { index, track ->
                TrackRow(track, onClick = { viewModel.playRecent(index) }, isCurrent = track.key == state.currentKey)
            }
        }
    }
}

@Composable
private fun SplitActionTile(
    title: String,
    subtitle: String?,
    icon: Int,
    gradient: List<Color>,
    loading: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.65f, stiffness = 500f), label = "splitPress")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(gradient))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.align(Alignment.TopEnd).size(18.dp),
            )
        } else {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.align(Alignment.TopEnd).size(19.dp),
            )
        }
        Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                color = Color.White,
                fontSize = if (title.length > 14) 13.sp else 16.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (subtitle == null) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LikedPlatformBanner(playlist: Playlist, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, spring(dampingRatio = 0.65f, stiffness = 500f), label = "likedPress")
    val gradient = when (playlist.source) {
        Source.Netease -> listOf(Color(0xFF9E0B1D), Color(0xFFE60026))
        Source.Spotify -> listOf(Color(0xFF0E6B38), Color(0xFF1DB954))
        Source.QQ -> listOf(Color(0xFF15824C), Color(0xFF31C27C))
        Source.Kugou -> listOf(Color(0xFF005EB8), Color(0xFF0091FF))
        Source.AppleMusic -> listOf(Color(0xFFB3193E), Color(0xFFFA243C))
        Source.YouTube -> listOf(Color(0xFF8C0000), Color(0xFFE50000))
    }
    Row(
        Modifier
            .padding(horizontal = 20.dp, vertical = 5.dp)
            .fillMaxWidth()
            .height(64.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(gradient))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_heart), null, tint = Color.White, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(
                UiText.LikedSongs(),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            if (playlist.trackCount > 0) {
                Text(
                    UiText.SongCount(playlist.trackCount),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        PlatformLogo(playlist.source, size = 20.dp, color = Color.White.copy(alpha = 0.92f))
    }
}

private fun platformFullName(source: Source): String = when (source) {
    Source.Netease -> UiText.NetEaseMusic()
    Source.Spotify -> "Spotify"
    Source.QQ -> UiText.QqMusic()
    Source.Kugou -> UiText.KugouMusic()
    Source.AppleMusic -> "Apple Music"
    Source.YouTube -> "YouTube Music"
}

@Composable
private fun DailyTile(tracks: List<Track>?, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.65f, stiffness = 500f), label = "dailyPress")
    val today = LocalDate.now()
    val title = UiText.DailyPicks()
    val coverLift = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val week = today.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
    val covers = tracks.orEmpty().mapNotNull { it.coverUrl }.distinct().take(3)
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1C1C1E))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        covers.firstOrNull()?.let { url ->
            Artwork(
                url, 120.dp,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = 1.35f; scaleY = 1.35f
                    renderEffect = BlurEffect(28.dp.toPx(), 28.dp.toPx(), TileMode.Clamp)
                },
                corner = 0.dp,
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.10f), 1f to Color.Black.copy(alpha = 0.55f))))
        Column(Modifier.align(Alignment.TopStart).padding(14.dp)) {
            Text(week, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
            Text(today.dayOfMonth.toString(), color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 42.sp)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(12.dp).size(62.dp)
            .graphicsLayer { translationY = -coverLift.floatValue }) {
            covers.drop(1).take(2).reversed().forEachIndexed { i, url ->
                val depth = 1 - i
                Artwork(
                    url, 46.dp,
                    Modifier
                        .align(Alignment.BottomEnd)
                        .graphicsLayer {
                            translationX = -10.dp.toPx() * (depth + 1)
                            translationY = -8.dp.toPx() * (depth + 1)
                            rotationZ = -6f * (depth + 1)
                            alpha = 0.92f
                        }
                        .shadow(6.dp, RoundedCornerShape(6.dp)),
                    corner = 6.dp,
                )
            }
            covers.firstOrNull()?.let {
                Artwork(it, 46.dp, Modifier.align(Alignment.BottomEnd).shadow(8.dp, RoundedCornerShape(6.dp)), corner = 6.dp)
            }
        }
        Text(
            title,
            color = Color.White,
            fontSize = if (title.length > 13) 15.sp else 18.sp,
            onTextLayout = { layout ->
                val freeWidth = layout.size.width - (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
                coverLift.floatValue = with(layout.layoutInput.density) {
                    if (freeWidth < 68.dp.toPx()) layout.size.height + 6.dp.toPx() else 0f
                }
            },
            lineHeight = 18.sp,
            maxLines = 2,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp),
        )
    }
}

@Composable
private fun PlaylistCard(playlist: Playlist, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Artwork(playlist.coverUrl, 140.dp, Modifier.sharedCover(playlist.coverUrl), corner = 10.dp)
        Spacer(Modifier.height(6.dp))
        Text(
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
    GlassPage(
        onBack, contentPadding, title = state.list.title, titleVisible = scrolled,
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
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            item { LargeTitle(state.list.title) }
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
