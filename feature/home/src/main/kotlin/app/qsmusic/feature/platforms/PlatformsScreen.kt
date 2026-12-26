package app.qsmusic.feature.platforms

import app.qsmusic.core.designsystem.component.currentTrack
import app.qsmusic.core.designsystem.component.LocalHighlightTrackRow
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.platform.HeroActionCard
import app.qsmusic.core.data.platform.PlatformSection
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.GlassIconButton
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.SectionHeader
import app.qsmusic.core.designsystem.component.TrackRow
import app.qsmusic.core.designsystem.component.qsBackdropSource
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformsScreen(
    contentPadding: PaddingValues,
    onOpenPlatformSearch: (Source) -> Unit,
    lxTitle: String,
    onLxManage: () -> Unit,
    onLxSearch: (String) -> Unit,
    onOpenPlaylist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenBiliUp: (Long, String) -> Unit,
    onOpenSignIn: (Source) -> Unit,
    onOpenManagePlatforms: () -> Unit,
    vm: PlatformsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val currentKey by vm.currentTrackKey.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val pageBackdrop = rememberLayerBackdrop()
    var menuOpen by remember { mutableStateOf(false) }
    val active = state.activeSource
    val entries by app.qsmusic.core.data.lx.LxSources.entries.collectAsStateWithLifecycle()
    val selected = entries.firstOrNull { it.id == state.lxId && it.supports(active) }
    val pageKey = state.lxId ?: active.name
    val title = selected?.name ?: active.label

    // Restore independent scroll position for each platform
    val savedScroll = remember(pageKey) { vm.restoreScrollPosition(pageKey) }
    val listState = androidx.compose.runtime.key(pageKey) { rememberLazyListState(
        initialFirstVisibleItemIndex = savedScroll.first,
        initialFirstVisibleItemScrollOffset = savedScroll.second,
    ) }
    DisposableEffect(pageKey, listState) {
        onDispose {
            vm.saveScrollPosition(pageKey, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    OnScrollToTop { listState.animateScrollToItem(0) }

    val density = LocalDensity.current
    val collapseThresholdPx = with(density) { 46.dp.toPx() }
    val collapsedProgress by remember(listState, collapseThresholdPx) {
        derivedStateOf {
            when {
                listState.firstVisibleItemIndex > 0 -> 1f
                else -> (listState.firstVisibleItemScrollOffset / collapseThresholdPx).coerceIn(0f, 1f)
            }
        }
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (menuOpen) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "platformChevron",
    )

    val topInset = contentPadding.calculateTopPadding()
    val bottomInset = contentPadding.calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(Qs.colors.background)) {
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = vm::refreshActive,
            modifier = Modifier
                .fillMaxSize()
                .qsBackdropSource(pageBackdrop)
                .background(Qs.colors.background),
        ) {
            AnimatedContent(
                targetState = active,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                label = "platformPage",
            ) { source ->
                val snap = state.snapshots[source]
                val isLoading = source in state.loadingSources && snap == null
                val isLoadingMore = source in state.loadingMoreSources
                val hasMore = source !in state.endedMoreSources

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = topInset, bottom = bottomInset + 16.dp),
                ) {
                    item(key = "large_header_${source.name}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 68.dp, top = 14.dp, bottom = 10.dp)
                                .graphicsLayer { alpha = (1f - collapsedProgress * 1.4f).coerceIn(0f, 1f) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        menuOpen = !menuOpen
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (source == active) title else source.label,
                                    pageTitle = true,
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontSize = 35.sp,
                                        lineHeight = 42.sp,
                                        fontWeight = FontWeight.Light,
                                        letterSpacing = (-0.4).sp,
                                    ),
                                    color = Qs.colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    painter = painterResource(R.drawable.ic_chevron_down),
                                    contentDescription = UiText.Platforms(),
                                    tint = Qs.colors.secondaryLabel,
                                    modifier = Modifier
                                        .size(19.dp)
                                        .graphicsLayer { rotationZ = chevronRotation },
                                )
                            }
                        }
                    }

                    if (isLoading) {
                        item(key = "loading_${source.name}") {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 96.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 2.5.dp,
                                    color = Qs.colors.action,
                                )
                            }
                        }
                    } else if (snap != null) {
                        val detail = snap.errorDetail ?: snap.error?.let {
                            app.qsmusic.core.model.DiagnosticDetail(source, app.qsmusic.core.model.FailureKind.Unknown)
                        }
                        val isAuthFail = detail?.kind == app.qsmusic.core.model.FailureKind.AuthRequired ||
                            detail?.kind == app.qsmusic.core.model.FailureKind.AuthExpired
                        val canSignIn = isAuthFail && source != Source.Local
                        if (detail != null && snap.sections.isEmpty()) {
                            item(key = "err_${source.name}") {
                                app.qsmusic.core.designsystem.component.RecoveryFullState(
                                    title = app.qsmusic.core.designsystem.component.localizedFailureTitle(detail.kind),
                                    showBrokenWave = !isAuthFail,
                                    primaryAction = app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                                        label = androidx.compose.ui.res.stringResource(
                                            if (canSignIn) R.string.recovery_sign_in else R.string.recovery_retry,
                                        ),
                                        onClick = if (canSignIn) ({ onOpenSignIn(source) }) else vm::refreshActive,
                                        primary = true,
                                    ),
                                    secondaryAction = if (canSignIn) app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                                        label = androidx.compose.ui.res.stringResource(R.string.recovery_retry),
                                        onClick = vm::refreshActive,
                                    ) else null,
                                    busy = state.isRefreshing,
                                    diagnostics = listOf(detail),
                                )
                            }
                        } else if (detail != null && snap.sections.isNotEmpty()) {
                            item(key = "refresh_err_${source.name}") {
                                app.qsmusic.core.designsystem.component.RecoveryInlineBanner(
                                    title = app.qsmusic.core.designsystem.component.localizedFailureTitle(detail.kind),
                                    subtitle = androidx.compose.ui.res.stringResource(R.string.recovery_showing_saved),
                                    action = app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                                        label = androidx.compose.ui.res.stringResource(
                                            if (canSignIn) R.string.recovery_sign_in else R.string.recovery_retry,
                                        ),
                                        onClick = if (canSignIn) ({ onOpenSignIn(source) }) else vm::refreshActive,
                                    ),
                                    busy = state.isRefreshing,
                                    diagnostics = listOf(detail),
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                )
                            }
                        }
                        snap.sections.forEach { section ->
                            when (section) {
                                is PlatformSection.HeroActions -> {
                                    item(key = section.id) {
                                        HeroActionsRow(
                                            cards = section.cards,
                                            onPlay = { card -> vm.playTracks(card.tracks, 0, card.context) },
                                        )
                                    }
                                }

                                is PlatformSection.CompactTrackGrid -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(
                                            text = section.title,
                                            action = UiText.Play(),
                                            onAction = { vm.playTracks(section.tracks, 0, section.context) },
                                        )
                                    }
                                    item(key = "${section.id}_grid") {
                                        CompactTrackGridRow(
                                            tracks = section.tracks,
                                            currentKey = currentKey,
                                            onPlay = { idx -> vm.playTracks(section.tracks, idx, section.context) },
                                        )
                                    }
                                }

                                is PlatformSection.QuickTracks -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(
                                            text = section.title,
                                            action = UiText.Play(),
                                            onAction = { vm.playTracks(section.tracks, 0, section.context) },
                                        )
                                    }
                                    itemsIndexed(
                                        items = section.tracks,
                                        key = { idx, t -> "${section.id}_${idx}_${t.key}" },
                                    ) { idx, track ->
                                        TrackRow(
                                            track = track,
                                            isCurrent = track.key == currentKey,
                                            onClick = { vm.playTracks(section.tracks, idx, section.context) },
                                        )
                                    }
                                }

                                is PlatformSection.PlaylistShelf -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(text = section.title)
                                    }
                                    item(key = "${section.id}_row") {
                                        PlaylistShelfRow(
                                            playlists = section.playlists,
                                            canLoadMore = section.canLoadMore && hasMore,
                                            loadingMore = isLoadingMore,
                                            onOpenPlaylist = { onOpenPlaylist(it, selected?.id) },
                                            onLoadMore = { vm.loadMoreRecommendations(source) },
                                        )
                                    }
                                }

                                is PlatformSection.AlbumShelf -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(text = section.title)
                                    }
                                    item(key = "${section.id}_row") {
                                        AlbumShelfRow(
                                            albums = section.albums,
                                            onOpenAlbum = { onOpenAlbum(it, selected?.id) },
                                        )
                                    }
                                }

                                is PlatformSection.ArtistShelf -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(text = section.title)
                                    }
                                    item(key = "${section.id}_row") {
                                        ArtistShelfRow(
                                            artists = section.artists,
                                            onOpenArtist = { onOpenArtist(it, selected?.id) },
                                        )
                                    }
                                }

                                is PlatformSection.ChartShelf -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(text = section.title)
                                    }
                                    item(key = "${section.id}_row") {
                                        ChartShelfRow(
                                            charts = section.charts,
                                            onOpenPlaylist = { onOpenPlaylist(it, selected?.id) },
                                            onPlayChartTrack = { pl, tracks, idx ->
                                                vm.playTracks(tracks, idx, PlayContext(pl.name, PlayContextKind.Playlist, pl.id))
                                            },
                                        )
                                    }
                                }

                                is PlatformSection.UserLibraryShelf -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(text = section.title)
                                    }
                                    item(key = "${section.id}_row") {
                                        PlaylistShelfRow(
                                            playlists = section.playlists,
                                            canLoadMore = false,
                                            loadingMore = false,
                                            onOpenPlaylist = { onOpenPlaylist(it, selected?.id) },
                                            onLoadMore = {},
                                        )
                                    }
                                }

                                is PlatformSection.BilibiliUps -> {
                                    item(key = "${section.id}_hdr") {
                                        SectionHeader(text = section.title)
                                    }
                                    item(key = "${section.id}_row") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 20.dp),
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        ) {
                                            items(section.ups, key = { it.uid }) { up ->
                                                Column(
                                                    modifier = Modifier
                                                        .width(88.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .clickable { onOpenBiliUp(up.uid, up.name) }
                                                        .padding(vertical = 2.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                ) {
                                                    Artwork(up.avatarUrl, size = 84.dp, corner = 42.dp)
                                                    Spacer(Modifier.height(6.dp))
                                                    Text(
                                                        text = up.name.ifBlank { "UID ${up.uid}" },
                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                        color = Qs.colors.label,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                is PlatformSection.SignInPrompt -> {
                                    item(key = section.id) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 18.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(Qs.colors.fill)
                                                .clickable { onOpenSignIn(section.source) }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            PlatformLogo(section.source, size = 20.dp, color = Qs.colors.label)
                                            Text(
                                                text = section.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = Qs.colors.label,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Icon(
                                                painterResource(R.drawable.ic_chevron_right),
                                                contentDescription = null,
                                                tint = Qs.colors.tertiaryLabel,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Progressive frosted blur header (feathered gradient bottom edge, zero hard divider line)
        if (collapsedProgress > 0.02f) {
            val bg = Qs.colors.background
            val headerH = topInset + 56.dp
            val featherH = 26.dp
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(headerH + featherH)
                    .graphicsLayer { alpha = collapsedProgress },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Black,
                                    0.68f to Color.Black,
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        .drawBackdrop(
                            backdrop = app.qsmusic.core.designsystem.component.rememberFrostedBackdrop(pageBackdrop),
                            shape = { RectangleShape },
                            effects = {
                                vibrancy()
                                blur(24.dp.toPx())
                            },
                            highlight = { Highlight.Default.copy(alpha = 0f) },
                            onDrawSurface = {
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to bg.copy(alpha = 0.88f),
                                        0.68f to bg.copy(alpha = 0.68f),
                                        1f to Color.Transparent,
                                    ),
                                )
                            },
                        ),
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = topInset, start = 20.dp, end = 68.dp)
                        .fillMaxWidth()
                        .height(56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                menuOpen = !menuOpen
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Qs.colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_down),
                            contentDescription = UiText.Platforms(),
                            tint = Qs.colors.secondaryLabel,
                            modifier = Modifier
                                .size(14.dp)
                                .graphicsLayer { rotationZ = chevronRotation },
                        )
                    }
                }
            }
        }

        // Top-right search action (scoped to current platform)
        GlassIconButton(
            backdrop = pageBackdrop,
            icon = R.drawable.ic_search,
            contentDescription = UiText.SearchInPlatform(title),
            onClick = { if (selected != null) onLxSearch(selected.id) else onOpenPlatformSearch(active) },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topInset + 10.dp, end = 16.dp),
        )

        // Floating Liquid Glass Platform Switcher Menu
        PlatformSwitcherMenu(
            visible = menuOpen,
            backdrop = pageBackdrop,
            topAnchorOffset = topInset + if (collapsedProgress > 0.5f) 54.dp else 62.dp,
            sources = state.availableSources,
            lxTitle = lxTitle,
            onLxManage = { menuOpen = false; onLxManage() },
            onLxSelect = { entry -> menuOpen = false; entry.source?.let { vm.selectPlatform(it, entry.id) } },
            selectedId = selected?.id,
            activeSource = active,
            authMap = state.authMap,
            onDismiss = { menuOpen = false },
            onSelect = { src ->
                menuOpen = false
                if (src != active || state.lxId != null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.selectPlatform(src)
                }
            },
            onManagePlatforms = {
                menuOpen = false
                onOpenManagePlatforms()
            },
        )

    }
}

@Composable
fun PlatformsWipNoticeSheet(onDismiss: () -> Unit) {
    app.qsmusic.core.designsystem.component.QsGlasmioSheet(
        title = UiText.PlatformsWipTitle(),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(top = 4.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                text = UiText.PlatformsWipBody(),
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                color = Qs.colors.secondaryLabel,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Qs.colors.action)
                    .clickable(onClick = app.qsmusic.core.designsystem.component.LocalSheetClose.current),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = UiText.Done(),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Qs.colors.onAction,
                )
            }
        }
    }
}

@Composable
private fun HeroActionsRow(
    cards: List<HeroActionCard>,
    onPlay: (HeroActionCard) -> Unit,
) {
    val isDark = Qs.colors.isDark
    val cardBg = if (isDark) Color(0xFF1C1C20) else Color(0xFFF5F5F7)
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f)
    val cardShape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        cards.take(2).forEach { card ->
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(64.dp)
                    .clip(cardShape)
                    .background(cardBg)
                    .border(0.5.dp, cardBorder, cardShape)
                    .clickable { onPlay(card) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Artwork(card.coverUrl, size = 48.dp, corner = 9.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (card.subtitle.isNotBlank()) {
                        Text(
                            text = card.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Qs.colors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = UiText.Play(),
                    tint = Qs.colors.secondaryLabel,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun CompactTrackGridRow(
    tracks: List<Track>,
    currentKey: String?,
    onPlay: (Int) -> Unit,
) {
    val window = androidx.compose.ui.platform.LocalConfiguration.current
    val rows = app.qsmusic.core.designsystem.component.PhoneContentLayout.shelfRows(window.screenHeightDp)
    val pageWidth = (window.screenWidthDp - 64).coerceIn(200, 380).dp
    val pages = remember(tracks, rows) { tracks.chunked(rows) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(pages, key = { pIdx, _ -> "page_$pIdx" }) { pageIdx, group ->
            Column(
                modifier = Modifier.width(pageWidth),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                group.forEachIndexed { rowIdx, track ->
                    val globalIdx = pageIdx * rows + rowIdx
                    val isCurrent = track.key == currentKey
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .currentTrack(isCurrent)
                            .clickable { onPlay(globalIdx) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Artwork(track.coverUrl, size = 48.dp, corner = 7.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                color = if (!isCurrent) Qs.colors.label else if (LocalHighlightTrackRow.current) Qs.colors.onSelected else Qs.colors.action,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artistText,
                                style = MaterialTheme.typography.bodySmall,
                                color = Qs.colors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (rowIdx < group.lastIndex) {
                        HorizontalDivider(
                            color = Qs.colors.separator.copy(alpha = 0.45f),
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(start = 64.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumShelfRow(
    albums: List<Album>,
    onOpenAlbum: (String) -> Unit,
) {
    val side = app.qsmusic.core.designsystem.component.PhoneContentLayout.shelfCover(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    ).dp
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(albums, key = { it.id }) { album ->
            Column(
                modifier = Modifier
                    .width(side)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onOpenAlbum(album.id) },
            ) {
                Artwork(album.coverUrl, size = side, corner = 10.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = album.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = Qs.colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val artistLine = album.artists.joinToString(" / ") { it.name }.trim()
                if (artistLine.isNotBlank()) {
                    Text(
                        text = artistLine,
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
private fun ArtistShelfRow(
    artists: List<ArtistProfile>,
    onOpenArtist: (String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(artists, key = { it.id }) { artist ->
            Column(
                modifier = Modifier
                    .width(88.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenArtist(artist.id) }
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Artwork(artist.avatarUrl ?: artist.coverUrl, size = 84.dp, corner = 42.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = Qs.colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PlaylistShelfRow(
    playlists: List<Playlist>,
    canLoadMore: Boolean,
    loadingMore: Boolean,
    onOpenPlaylist: (String) -> Unit,
    onLoadMore: () -> Unit,
) {
    val side = app.qsmusic.core.designsystem.component.PhoneContentLayout.shelfCover(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    ).dp
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(playlists, key = { it.id }) { pl ->
            Column(
                modifier = Modifier
                    .width(side)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onOpenPlaylist(pl.id) },
            ) {
                Artwork(pl.coverUrl, size = side, corner = 10.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = pl.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = Qs.colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (pl.trackCount > 0) {
                    Text(
                        text = UiText.SongCount(pl.trackCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = Qs.colors.secondaryLabel,
                        maxLines = 1,
                    )
                }
            }
        }
        if (canLoadMore) {
            item(key = "load_more") {
                Box(
                    modifier = Modifier
                        .size(width = 96.dp, height = 152.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Qs.colors.fill)
                        .clickable(enabled = !loadingMore, onClick = onLoadMore),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loadingMore) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Qs.colors.action)
                    } else {
                        Text(UiText.LoadMore(), style = MaterialTheme.typography.labelMedium, color = Qs.colors.secondaryLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartShelfRow(
    charts: List<Pair<Playlist, List<Track>>>,
    onOpenPlaylist: (String) -> Unit,
    onPlayChartTrack: (Playlist, List<Track>, Int) -> Unit,
) {
    val isDark = Qs.colors.isDark
    val cardBg = if (isDark) Color(0xFF1C1C20) else Color(0xFFF5F5F7)
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f)
    val cardShape = RoundedCornerShape(16.dp)
    val chartWidth = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 72).coerceIn(200, 320).dp
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(charts, key = { it.first.id }) { (playlist, tracks) ->
            Column(
                modifier = Modifier
                    .width(chartWidth)
                    .clip(cardShape)
                    .background(cardBg)
                    .border(0.5.dp, cardBorder, cardShape)
                    .clickable { onOpenPlaylist(playlist.id) }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Artwork(playlist.coverUrl, size = 48.dp, corner = 8.dp)
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = Qs.colors.tertiaryLabel,
                        modifier = Modifier.size(16.dp),
                    )
                }
                tracks.take(3).forEachIndexed { idx, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPlayChartTrack(playlist, tracks, idx) }
                            .padding(vertical = 3.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${idx + 1}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Qs.colors.secondaryLabel,
                            modifier = Modifier.width(16.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Qs.colors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artistText,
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
    }
}

@Composable
private fun LxPlatformRow(name: String, source: Source? = null, selected: Boolean = false, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = click)
        .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (source == null) Icon(painterResource(R.drawable.ic_music_note), null, Modifier.size(22.dp), tint = Qs.colors.label)
        else PlatformLogo(source, size = 22.dp, color = Qs.colors.label)
        Column(Modifier.weight(1f)) {
            Text(name, color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (source != null) Text("LX · ${source.label}", color = Qs.colors.secondaryLabel, fontSize = 12.sp)
        }
        if (selected) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp), tint = Qs.colors.action)
    }
}

@Composable
private fun PlatformSwitcherMenu(
    visible: Boolean,
    backdrop: Backdrop,
    topAnchorOffset: Dp,
    sources: List<Source>,
    lxTitle: String,
    onLxManage: () -> Unit,
    onLxSelect: (app.qsmusic.core.data.lx.LxEntry) -> Unit,
    selectedId: String?,
    activeSource: Source,
    authMap: Map<Source, Boolean>,
    onDismiss: () -> Unit,
    onSelect: (Source) -> Unit,
    onManagePlatforms: () -> Unit,
) {
    val anim = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            shown = true
            anim.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 460f))
        } else if (shown) {
            anim.animateTo(0f, spring(dampingRatio = 0.96f, stiffness = 680f))
            shown = false
        }
    }
    if (!shown) return
    BackHandler(enabled = visible) { onDismiss() }

    val density = LocalDensity.current
    val isDark = Qs.colors.isDark
    val surfaceColor = if (isDark) Color(0xFF242428).copy(alpha = 0.80f) else Color.White.copy(alpha = 0.84f)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
    val shape = RoundedCornerShape(22.dp)

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            modifier = Modifier
                .offset { IntOffset(with(density) { 16.dp.roundToPx() }, with(density) { topAnchorOffset.roundToPx() }) }
                .width(244.dp)
                .heightIn(max = 420.dp)
                .graphicsLayer {
                    val v = anim.value.coerceIn(0f, 1f)
                    alpha = v
                    val s = 0.86f + 0.14f * v
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.12f, 0f)
                }
                .shadow(
                    elevation = 20.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.22f),
                    spotColor = Color.Black.copy(alpha = 0.22f),
                )
                .drawBackdrop(
                    backdrop = app.qsmusic.core.designsystem.component.rememberFrostedBackdrop(backdrop),
                    shape = { shape },
                    effects = {
                        vibrancy()
                        blur(28.dp.toPx())
                    },
                    highlight = { Highlight.Default.copy(alpha = 0.16f) },
                    onDrawSurface = { drawRect(surfaceColor) },
                )
                .clip(shape)
                .border(0.5.dp, borderColor, shape)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
        ) {
            val lx = app.qsmusic.core.data.lx.LxSources
            val context = androidx.compose.ui.platform.LocalContext.current
            val entries by lx.entries.collectAsStateWithLifecycle()
            LaunchedEffect(context) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { lx.init(context) } }
            sources.forEach { src ->
                val selected = selectedId == null && src == activeSource
                val loggedIn = authMap[src] == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clickable { onSelect(src) }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        PlatformLogo(src, size = 20.dp, color = Qs.colors.label)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = src.label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = Qs.colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!loggedIn) {
                            Text(
                                text = UiText.NotSignedIn(),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = Qs.colors.tertiaryLabel,
                                maxLines = 1,
                            )
                        }
                    }
                    if (selected) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = Qs.colors.label,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            entries.filter { it.active && it.enabled.isNotEmpty() }.forEach { entry ->
                LxPlatformRow(entry.name, entry.source, entry.id == selectedId) { onLxSelect(entry) }
            }
            LxPlatformRow(lxTitle, click = onLxManage)
            HorizontalDivider(
                color = Qs.colors.separator.copy(alpha = 0.65f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .clickable(onClick = onManagePlatforms)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_settings),
                        contentDescription = null,
                        tint = Qs.colors.secondaryLabel,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = UiText.ManagePlatforms(),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    color = Qs.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
