package app.qsmusic.feature.artist

import app.qsmusic.core.designsystem.component.currentTrack
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.artwork.MotionArtworkRepository
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.LocalSheet
import app.qsmusic.core.designsystem.component.LocalTrackActions
import app.qsmusic.core.designsystem.component.PlainMenuButton
import app.qsmusic.core.designsystem.component.batchMenuItems
import app.qsmusic.core.designsystem.component.downloadMenuItem
import app.qsmusic.core.designsystem.component.pickToDownload
import app.qsmusic.core.designsystem.component.rememberMorphAnchor
import app.qsmusic.core.designsystem.component.toMorphItems
import app.qsmusic.core.designsystem.component.sharedCover
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.EmptyState
import app.qsmusic.core.designsystem.component.ExpandableText
import app.qsmusic.core.designsystem.component.FadeInCover
import app.qsmusic.core.designsystem.component.GlassAction
import app.qsmusic.core.designsystem.component.GlassActionCapsule
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.LargeTitle
import app.qsmusic.core.designsystem.component.Loading
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.MenuAction
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.component.PlayShuffleButtons
import app.qsmusic.core.designsystem.component.TintPalette
import app.qsmusic.core.designsystem.component.TintedAlbumCard
import app.qsmusic.core.designsystem.component.TintedCircleButton
import app.qsmusic.core.designsystem.component.TintedCollectionHeader
import app.qsmusic.core.designsystem.component.TintedFooter
import app.qsmusic.core.designsystem.component.TintedSectionTitle
import app.qsmusic.core.designsystem.component.TintedTrackRow
import app.qsmusic.core.designsystem.component.TintedTrackSkeleton
import app.qsmusic.core.designsystem.component.TrackRow
import app.qsmusic.core.designsystem.component.rememberTintPalette
import app.qsmusic.core.designsystem.component.sizedCover
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.ArtistSongOrder
import app.qsmusic.core.model.Track
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

internal fun shareLink(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, UiText.Share()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

internal fun trackMenu(
    track: Track,
    onPlayNext: (Track) -> Unit,
    onEnqueue: (Track) -> Unit,
    onOpenAlbum: ((String) -> Unit)? = null,
    onOpenArtist: ((Artist) -> Unit)? = null,
): List<MenuAction> = buildList {
    add(MenuAction(UiText.PlayNext(), R.drawable.ic_play_next) { onPlayNext(track) })
    add(MenuAction(UiText.AddToQueue(), R.drawable.ic_queue) { onEnqueue(track) })
    val albumId = track.albumId
    if (onOpenAlbum != null && albumId != null) add(MenuAction(UiText.GoToAlbum(), R.drawable.ic_album) { onOpenAlbum(albumId) })
    val artist = track.artists.firstOrNull { it.id.isNotBlank() }
    if (onOpenArtist != null && artist != null) add(MenuAction(UiText.GoToArtist(), R.drawable.ic_mic) { onOpenArtist(artist) })
}

@Composable
private fun ShowMessage(message: String?, onShown: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let { app.qsmusic.core.model.PhoneNotices.show(it, app.qsmusic.core.model.PhoneNotices.Kind.Music); onShown() }
    }
}

@Composable
fun ArtistScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenSongs: () -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenAlbumId: (String) -> Unit,
    onSwitchSource: (String) -> Unit = {},
    viewModel: ArtistOverviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val profile = state.profile
    // Only the tapped occurrence can match the detail hero. A release may be
    // present both in Latest and in the album/single section.
    var sharedRelease by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val palette = rememberTintPalette(profile?.coverUrl ?: profile?.avatarUrl)
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    val pastHero by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var moreBounds by remember { mutableStateOf(Rect.Zero) }
    ShowMessage(state.message, viewModel::messageShown)
    val trackActions = LocalTrackActions.current
    val sheet = LocalSheet.current

    val share = { profile?.let { shareLink(context, it.name + " - " + UiText.NetEaseMusic() + " https://music.163.com/artist?id=${it.id}") }; Unit }
    val aboutIndex = 3 + listOf(state.latest != null, state.fullAlbums.isNotEmpty(), state.singles.isNotEmpty()).count { it }

    GlassPage(
        onBack, contentPadding,
        title = profile?.name, titleVisible = pastHero, fullBleed = true,
        background = palette.background, backTint = Color.White, titleColor = Color.White,
        actions = { backdrop ->
            GlassActionCapsule(
                backdrop,
                listOf(
                    GlassAction(R.drawable.ic_share, UiText.Share(), share),
                    GlassAction(R.drawable.ic_more, UiText.More(), menu = {
                        listOf(
                            MorphMenuItem(UiText.AllSongs(), R.drawable.ic_list, onClick = onOpenSongs),
                            MorphMenuItem(UiText.Shuffle(), R.drawable.ic_shuffle) { viewModel.shuffleTop() },
                            MorphMenuItem(UiText.ShareArtist(), R.drawable.ic_share) { share() },
                        ) + switchSourceItem(viewModel.switchTargets()) { viewModel.switchSource(it, onSwitchSource) }
                    }),
                ),
                tint = Color.White,
                modifier = Modifier.onGloballyPositioned { moreBounds = it.boundsInRoot() },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            item(key = "hero") {
                Hero(
                    profile, palette,
                    followed = state.followed,
                    artistArt = state.artistArt,
                    animatedArtwork = state.animatedArtwork,
                    videoActive = !pastHero,
                    onInfo = { scope.launch { listState.animateScrollToItem(aboutIndex) } },
                    onPlay = { viewModel.playTop(0) },
                    onFollow = viewModel::toggleFollow,
                )
            }
            item(key = "topTitle") {
                TintedSectionTitle(palette, UiText.TopSongs(), onClick = onOpenSongs, trailing = state.topSongs?.takeIf { it.isNotEmpty() && trackActions != null }?.let { top ->
                    {
                        PlainMenuButton(palette.label, items = {
                            batchMenuItems(trackActions!!, sheet, listOfNotNull(profile?.name, UiText.TopSongs()).joinToString(" · "), top)
                        })
                    }
                })
            }
            val top = state.topSongs
            when {
                top == null -> item(key = "topLoading") { TintedTrackSkeleton(palette, 4) }
                top.isEmpty() && (state.errorDetail != null || state.error != null) -> item(key = "topError") {
                    val detail = state.errorDetail
                    app.qsmusic.core.designsystem.component.RecoveryInlineBanner(
                        title = detail?.let { app.qsmusic.core.designsystem.component.localizedFailureTitle(it.kind) } ?: UiText.CouldnTLoad(),
                        action = app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                            label = androidx.compose.ui.res.stringResource(R.string.recovery_retry),
                            onClick = viewModel::retry,
                        ),
                        diagnostics = listOfNotNull(detail),
                        onDark = true,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
                top.isEmpty() -> item(key = "topEmpty") { Text(UiText.NoSongs(), color = palette.secondary, modifier = Modifier.padding(20.dp)) }
                else -> item(key = "top") {
                    TopSongs(top, palette, state.currentKey, state::caption, viewModel::playTop) { track ->
                        trackMenu(track, viewModel::playNext, viewModel::enqueue, onOpenAlbum = onOpenAlbumId).toMorphItems() + listOfNotNull(trackActions?.downloadMenuItem(track))
                    }
                }
            }
            state.latest?.let { latest ->
                item(key = "latest") {
                    Column {
                        TintedSectionTitle(palette, UiText.LatestReleases())
                        LatestRelease(latest, palette, sharedRelease == "latest") { sharedRelease = "latest"; onOpenAlbum(latest) }
                    }
                }
            }
            if (state.fullAlbums.isNotEmpty()) {
                item(key = "albums") {
                    Column {
                        TintedSectionTitle(palette, UiText.Albums())
                        AlbumRow(state.fullAlbums, palette, sharedRelease) { sharedRelease = "row:" + it.id; onOpenAlbum(it) }
                    }
                }
            }
            if (state.singles.isNotEmpty()) {
                item(key = "singles") {
                    Column {
                        TintedSectionTitle(palette, UiText.SinglesAndEps())
                        AlbumRow(state.singles, palette, sharedRelease) { sharedRelease = "row:" + it.id; onOpenAlbum(it) }
                    }
                }
            }
            profile?.let { p ->
                item(key = "about") {
                    Column {
                        TintedSectionTitle(palette, UiText.AboutArtist(p.name))
                        About(p, palette)
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(
    profile: ArtistProfile?,
    palette: TintPalette,
    followed: Boolean?,
    artistArt: MotionArtworkRepository.ArtistArt?,
    animatedArtwork: Boolean,
    videoActive: Boolean,
    onInfo: () -> Unit,
    onPlay: () -> Unit,
    onFollow: () -> Unit,
) {
    val widthPx = with(LocalDensity.current) { app.qsmusic.core.designsystem.theme.LocalUiWindow.current.widthDp.dp.roundToPx() }
    val context = LocalContext.current
    val videoUrl = artistArt?.videoUrl?.takeIf { animatedArtwork }
    var videoReady by remember(videoUrl) { mutableStateOf(false) }
    val videoAlpha by animateFloatAsState(
        targetValue = if (videoReady) 1f else 0f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "artistMotionAlpha",
    )
    val logoUrl = artistArt?.logoUrl
    var logoReady by remember(logoUrl) { mutableStateOf(false) }
    val logoAlpha by animateFloatAsState(
        targetValue = if (logoReady && logoUrl != null) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "artistLogoAlpha",
    )

    Box(Modifier.fillMaxWidth().aspectRatio(0.86f).background(palette.background)) {
        profile?.coverUrl?.let { url ->
            val bleedHeight = 180.dp
            AsyncImage(
                model = remember(url, widthPx) { ImageRequest.Builder(context).data(sizedCover(url, widthPx)).size(widthPx).crossfade(400).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxWidth()
                    .requiredHeight(bleedHeight)
                    .align(Alignment.TopCenter)
                    .offset(y = -bleedHeight)
                    .graphicsLayer {
                        scaleY = -1.12f
                        scaleX = 1.08f
                    }
                    .blur(20.dp),
            )
            AsyncImage(
                model = remember(url, widthPx) { ImageRequest.Builder(context).data(sizedCover(url, widthPx)).size(widthPx).crossfade(400).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(0.92f),
            )
        }
        if (videoUrl != null) {
            key(videoUrl) {
                ArtistMotionVideo(
                    url = videoUrl,
                    active = videoActive,
                    onFirstFrame = { videoReady = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.92f)
                        .graphicsLayer { alpha = videoAlpha },
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.18f),
                    0.16f to Color.Transparent,
                    0.48f to Color.Transparent,
                    0.8f to palette.background.copy(alpha = 0.92f),
                    1f to palette.background,
                ),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    profile?.name.orEmpty(),
                    color = Color.White,
                    pageTitle = true,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = 1f - logoAlpha },
                )
                if (logoUrl != null) {
                    AsyncImage(
                        model = remember(logoUrl) { ImageRequest.Builder(context).data(logoUrl).build() },
                        contentDescription = profile?.name,
                        contentScale = ContentScale.Fit,
                        onSuccess = { logoReady = true },
                        onError = { logoReady = false },
                        modifier = Modifier
                            .widthIn(max = 260.dp)
                            .heightIn(min = 38.dp, max = 72.dp)
                            .graphicsLayer { alpha = logoAlpha },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                TintedCircleButton(palette, R.drawable.ic_info, UiText.About(), onInfo, size = 46.dp)
                TintedCircleButton(palette, R.drawable.ic_play, UiText.Play(), onPlay, size = 64.dp, filled = true)
                if (followed != null) TintedCircleButton(
                    palette,
                    if (followed) R.drawable.ic_star else R.drawable.ic_star_outline,
                    if (followed) UiText.RemoveFromFavorites() else UiText.Favorite(),
                    onFollow,
                    size = 46.dp,
                )
            }
        }
    }
}

@Composable
private fun LatestRelease(album: Album, palette: TintPalette, shared: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FadeInCover(album.coverUrl, 110.dp, palette, Modifier.sharedCover(album.coverUrl.takeIf { shared }), corner = 8.dp)
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(releaseDate(album.publishTime), fontSize = 12.sp, color = palette.secondary)
            Text(album.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(album.type, album.trackCount.takeIf { it > 0 }?.let { UiText.SongCount(it) }).joinToString(" · "),
                fontSize = 13.sp,
                color = palette.secondary,
            )
        }
    }
}

@Composable
private fun TopSongs(
    tracks: List<Track>,
    palette: TintPalette,
    currentKey: String?,
    caption: (Track) -> String,
    onPlay: (Int) -> Unit,
    menu: (Track) -> List<MorphMenuItem>,
) {
    val window = app.qsmusic.core.designsystem.theme.LocalUiWindow.current
    val pageWidth = (window.widthDp - 40).coerceIn(200, 420).dp
    val rows = app.qsmusic.core.designsystem.component.PhoneContentLayout.shelfRows(window.heightDp)
    LazyHorizontalGrid(
        rows = GridCells.Fixed(rows),
        modifier = Modifier.fillMaxWidth().height(64.dp * rows),
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) {
        gridItemsIndexed(tracks, key = { _, t -> t.key }) { index, track ->
            val moreAnchor = rememberMorphAnchor()
            Row(
                Modifier
                    .width(pageWidth)
                    .fillMaxHeight()
                    .currentTrack(track.key == currentKey, palette.rowHighlight)
                    .clickable { onPlay(index) }
                    .padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FadeInCover(track.coverUrl, 48.dp, palette, corner = 5.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                    Text(
                        track.title,
                        fontSize = 16.sp,
                        color = if (track.key == currentKey) palette.accent else palette.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(caption(track), fontSize = 13.sp, color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(0.dp))
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .then(moreAnchor.modifier)
                        .clickable(interactionSource = null, indication = null) {
                            moreAnchor.open(menu(track), bare = true) {
                                Icon(painterResource(R.drawable.ic_more), null, tint = palette.label, modifier = Modifier.size(20.dp))
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_more), UiText.More(), tint = palette.label, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun AlbumRow(albums: List<Album>, palette: TintPalette, selected: String?, onOpen: (Album) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.id }) { album ->
            TintedAlbumCard(palette, album.coverUrl, album.name, releaseYearOf(album.publishTime).let { if (it.isBlank()) "" else UiText.Year(it) }, { onOpen(album) }, shareArtwork = selected == "row:" + album.id)
        }
    }
}

@Composable
private fun About(profile: ArtistProfile, palette: TintPalette) {
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .background(palette.buttonFill, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        profile.description?.let { ExpandableText(it, collapsedLines = 4, color = palette.secondary, moreColor = palette.label) }
        if (profile.songCount > 0) {
            Text(UiText.SongCount(profile.songCount) + " · " + UiText.AlbumCount(profile.albumCount), fontSize = 13.sp, color = palette.secondary)
        }
    }
}

private fun localDate(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate()

internal fun releaseYearOf(millis: Long): String = if (millis > 0) localDate(millis).year.toString() else ""

internal fun releaseDate(millis: Long): String =
    if (millis > 0) localDate(millis).let { it.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)) } else ""

@Composable
fun ArtistSongsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: ArtistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 } }
    val title = if (state.order == ArtistSongOrder.Hot) UiText.PopularSongs() else UiText.LatestSongs()

    GlassPage(onBack, contentPadding, title = title, titleVisible = scrolled) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            item {
                Column {
                    LargeTitle(title)
                    state.profile?.let {
                        Text(it.name, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Segmented(state.order, viewModel::setOrder)
                    Spacer(Modifier.weight(1f))
                    if (state.total > 0) Text(UiText.SongCount(state.total), style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
                }
            }
            item {
                PlayShuffleButtons(
                    onPlay = { viewModel.play(0) },
                    onShuffle = { viewModel.shuffle() },
                    enabled = state.tracks?.isNotEmpty() == true,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            val tracks = state.tracks
            when {
                tracks == null && (state.errorDetail != null || state.error != null) -> item {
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
                tracks == null -> item { Loading() }
                tracks.isEmpty() -> item { EmptyState(UiText.NoSongs(), "") }
                else -> {
                    itemsIndexed(tracks, key = { _, t -> t.key }) { index, track ->
                        TrackRow(track, onClick = { viewModel.play(index) }, isCurrent = track.key == state.currentKey)
                    }
                    if (state.hasMore) {
                        item(key = "more-${tracks.size}") {
                            if (state.errorDetail != null || state.error != null) {
                                app.qsmusic.core.designsystem.component.RecoveryFooter(
                                    message = androidx.compose.ui.res.stringResource(R.string.recovery_load_more_failed),
                                    retryLabel = androidx.compose.ui.res.stringResource(R.string.recovery_retry),
                                    onRetry = viewModel::retry,
                                    busy = state.loadingMore,
                                    diagnostics = listOfNotNull(state.errorDetail),
                                )
                            } else {
                                // Reaching the end of the list asks for the next page.
                                LaunchedEffect(tracks.size) { viewModel.loadMore() }
                                Loading()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Segmented(selected: ArtistSongOrder, onSelect: (ArtistSongOrder) -> Unit) {
    Row(
        Modifier.height(34.dp).clip(RoundedCornerShape(9.dp)).background(Qs.colors.fill).padding(2.dp),
    ) {
        ArtistSongOrder.entries.forEach { order ->
            val active = order == selected
            Box(
                Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (active) Qs.colors.background else Color.Transparent)
                    .clickable { onSelect(order) }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    order.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = Qs.colors.label,
                )
            }
        }
    }
}

@Composable
fun AlbumScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onSwitchSource: (String) -> Unit = {},
    viewModel: AlbumViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val album = state.album
    val palette = rememberTintPalette(album?.coverUrl)
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 700 } }
    val context = LocalContext.current
    var moreBounds by remember { mutableStateOf(Rect.Zero) }
    ShowMessage(state.message, viewModel::messageShown)
    val trackActions = LocalTrackActions.current
    val sheet = LocalSheet.current

    val mainArtist = album?.artists?.firstOrNull { it.id.isNotBlank() }
    val share = { album?.let { shareLink(context, it.name + " - " + it.artistText + " - " + UiText.NetEaseMusic() + " https://music.163.com/album?id=${it.id}") }; Unit }

    GlassPage(
        onBack, contentPadding,
        title = album?.name, titleVisible = scrolled,
        edgeFade = { if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / 120f).coerceIn(0f, 1f) },
        background = palette.background, backTint = Color.White, titleColor = Color.White,
        actions = { backdrop ->
            GlassActionCapsule(
                backdrop,
                listOf(
                    GlassAction(R.drawable.ic_share, UiText.Share(), share),
                    GlassAction(R.drawable.ic_more, UiText.More(), menu = {
                        buildList {
                            add(MorphMenuItem(UiText.Shuffle(), R.drawable.ic_shuffle) { viewModel.shuffle() })
                            state.tracks?.takeIf { it.isNotEmpty() }?.let { t -> add(MorphMenuItem(UiText.AddToQueue(), R.drawable.ic_queue) { t.forEach(viewModel::enqueue) }) }
                            val validArtists = album?.artists?.filter { it.id.isNotBlank() }.orEmpty()
                            when {
                                validArtists.size == 1 -> add(MorphMenuItem(UiText.GoToArtist(), R.drawable.ic_mic) { onOpenArtist(validArtists[0]) })
                                validArtists.size > 1 -> add(
                                    MorphMenuItem(
                                        UiText.GoToArtist(),
                                        R.drawable.ic_mic,
                                        children = validArtists.map { a -> MorphMenuItem(a.name) { onOpenArtist(a) } },
                                    ),
                                )
                            }
                            val albumTracks = state.tracks.orEmpty()
                            if (trackActions != null && albumTracks.any(trackActions::canDownload)) {
                                add(MorphMenuItem(UiText.Download(), R.drawable.ic_download) { sheet.pickToDownload(trackActions, album?.name.orEmpty(), albumTracks) })
                            }
                            if (album?.coverUrl != null) add(MorphMenuItem(UiText.DownloadAlbumCover(), R.drawable.ic_download_cover) { viewModel.saveCover() })
                            add(MorphMenuItem(UiText.ShareAlbum(), R.drawable.ic_share) { share() })
                            addAll(switchSourceItem(viewModel.switchTargets()) { viewModel.switchSource(it, onSwitchSource) })
                        }
                    }),
                ),
                tint = Color.White,
                modifier = Modifier.onGloballyPositioned { moreBounds = it.boundsInRoot() },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = padding.calculateTopPadding())) {
            item(key = "header") {
                Column {
                    val download = album?.coverUrl != null && album.source !in listOf(
                        app.qsmusic.core.model.Source.Netease, app.qsmusic.core.model.Source.Spotify)
                    TintedCollectionHeader(
                        palette = palette,
                        coverUrl = album?.coverUrl,
                        title = album?.name,
                        subtitle = album?.artistText?.takeIf { it.isNotBlank() },
                        onSubtitle = mainArtist?.let { a -> { onOpenArtist(a) } },
                        meta = album?.let { a ->
                            listOf(a.type.orEmpty(), releaseYearOf(a.publishTime).let { if (it.isBlank()) "" else UiText.Year(it) })
                                .filter { it.isNotBlank() }.joinToString(" · ")
                        },
                        playEnabled = state.tracks?.isNotEmpty() == true,
                        onPlay = { viewModel.play(0) },
                        onShuffle = { viewModel.shuffle() },
                        plusIcon = if (download) R.drawable.ic_download_cover else if (state.subscribed == true) R.drawable.ic_check else R.drawable.ic_plus,
                        plusDescription = if (download) UiText.DownloadAlbumCover() else if (state.subscribed == true) UiText.InLibrary() else UiText.AddToLibrary(),
                        onPlus = if (download) viewModel::saveCover else if (state.subscribed == null) null else viewModel::toggleSubscribe,
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), thickness = 0.5.dp, color = palette.divider)
                }
            }
            val tracks = state.tracks
            when {
                (state.errorDetail != null || state.error != null) && tracks == null -> item(key = "error") {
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
                        onDark = true,
                    )
                }
                tracks == null -> item(key = "skeleton") { TintedTrackSkeleton(palette) }
                else -> {
                    itemsIndexed(tracks, key = { index, t -> "$index:${t.key}" }) { index, track ->
                        TintedTrackRow(
                            palette = palette,
                            number = index + 1,
                            track = track,
                            onClick = { viewModel.play(index) },
                            menu = { trackMenu(track, viewModel::playNext, viewModel::enqueue, onOpenArtist = onOpenArtist).toMorphItems() + listOfNotNull(trackActions?.downloadMenuItem(track)) },
                            isCurrent = track.key == state.currentKey,
                            showArtist = album != null && track.artistText != album.artistText,
                        )
                    }
                    item(key = "footer") {
                        TintedFooter(
                            palette,
                            listOfNotNull(
                                album?.publishTime?.let { releaseDate(it) },
                                tracksSummary(tracks),
                                album?.company?.let { "℗ $it" },
                            ),
                        )
                    }
                }
            }
            if (state.more.isNotEmpty() && mainArtist != null) {
                item(key = "more") {
                    Column(Modifier.fillMaxWidth().background(palette.band).padding(bottom = padding.calculateBottomPadding() + 12.dp)) {
                        Spacer(Modifier.height(8.dp))
                        TintedSectionTitle(palette, UiText.MoreBy(mainArtist.name), onClick = { onOpenArtist(mainArtist) })
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(state.more, key = { it.id }) { a ->
                                TintedAlbumCard(palette, a.coverUrl, a.name, releaseYearOf(a.publishTime).let { if (it.isBlank()) "" else UiText.Year(it) }, { onOpenAlbum(a) }, width = 170.dp, shareArtwork = false)
                            }
                        }
                    }
                }
            } else {
                item(key = "bottom") { Spacer(Modifier.height(padding.calculateBottomPadding())) }
            }
        }
    }
}

private fun tracksSummary(tracks: List<Track>): String {
    val minutes = (tracks.sumOf { it.durationMs } / 60_000).toInt()
    return if (minutes >= 60) UiText.SongCount(tracks.size) + " · " + UiText.Hours(minutes / 60) + " " + UiText.Minutes(minutes % 60) else UiText.SongCount(tracks.size) + " · " + UiText.Minutes(minutes)
}

private fun switchSourceItem(targets: List<app.qsmusic.core.model.Source>, onPick: (app.qsmusic.core.model.Source) -> Unit): List<MorphMenuItem> =
    if (targets.isEmpty()) emptyList()
    else listOf(MorphMenuItem(UiText.SwitchSource(), R.drawable.ic_history, children = targets.map { s -> MorphMenuItem(s.label) { onPick(s) } }))
