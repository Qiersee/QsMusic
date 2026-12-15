package app.qsmusic.feature.library

import app.qsmusic.core.model.UiText

import kotlinx.coroutines.launch
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.downloadMenuItem
import app.qsmusic.core.designsystem.component.CollectionFooter
import app.qsmusic.core.designsystem.component.CollectionHeader
import app.qsmusic.core.designsystem.component.EmptyState
import app.qsmusic.core.designsystem.component.ExpandableGlassSearch
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.LargeTitle
import app.qsmusic.core.designsystem.component.LocalContextMenu
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.Loading
import app.qsmusic.core.designsystem.component.MenuAction
import app.qsmusic.core.designsystem.component.MotionIconButton
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.TrackRow
import app.qsmusic.core.designsystem.component.rememberTintPalette
import app.qsmusic.core.designsystem.component.sharedCover
import app.qsmusic.core.designsystem.component.sizedCover
import app.qsmusic.core.designsystem.component.songsSummary
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.LibraryLayout
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    contentPadding: PaddingValues,
    onOpenPlaylist: (Playlist) -> Unit,
    onLogin: () -> Unit,
    onOpenRecent: () -> Unit = {},
    onOpenDailyArchives: () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    var creating by remember { mutableStateOf(false) }
    var coverTarget by remember { mutableStateOf<Playlist?>(null) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = coverTarget
        coverTarget = null
        if (uri != null && target != null) viewModel.setCover(target, uri)
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.messageShown()
        }
    }

    LibraryContent(
        state = state,
        contentPadding = contentPadding,
        onOpenPlaylist = onOpenPlaylist,
        onLogin = onLogin,
        onFilter = viewModel::setFilter,
        onLayout = viewModel::setLayout,
        onRetry = viewModel::retry,
        onRename = { renaming = it },
        onChangeCover = { p -> coverTarget = p; pickImage.launch("image/*") },
        onDelete = { deleting = it },
        onReorder = viewModel::startReorder,
        onMoveDraft = viewModel::moveDraft,
        onCancelReorder = viewModel::cancelReorder,
        onSaveReorder = viewModel::saveReorder,
        onCreate = { creating = true },
        onOpenRecent = onOpenRecent,
        onOpenDailyArchives = onOpenDailyArchives,
        onToggleSeaLibrary = viewModel::toggleSeaLibrary,
        onHide = viewModel::hide,
        onPlayPlaylist = { p, shuffle, queue -> viewModel.playPlaylist(p, shuffle, queue) },
    )

    if (creating) {
        CreatePlaylistDialog(
            neteaseAvailable = state.profile != null,
            spotifyAvailable = state.spotifyLoggedIn,
            onDismiss = { creating = false },
        ) { source, name ->
            viewModel.createPlaylist(source, name)
            creating = false
        }
    }
    renaming?.let { p ->
        RenameDialog(p, onDismiss = { renaming = null }) { name ->
            viewModel.rename(p, name)
            renaming = null
        }
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(if (p.subscribed) UiText.RemoveLibraryConfirm() else UiText.DeletePlaylistConfirm()) },
            text = { Text("「${p.name}」") },
            confirmButton = {
                TextButton({ viewModel.remove(p); deleting = null }) {
                    Text(if (p.subscribed) UiText.Remove() else UiText.Delete(), color = Color(0xFFFF3B30))
                }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(UiText.Cancel(), color = Qs.colors.accent) } },
            containerColor = if (Qs.colors.isDark) Color(0xFF2C2C2E) else Color.White,
        )
    }
}

@Composable
private fun LibraryContent(
    state: LibraryUiState,
    contentPadding: PaddingValues,
    onOpenPlaylist: (Playlist) -> Unit,
    onLogin: () -> Unit,
    onFilter: (LibraryFilter) -> Unit,
    onLayout: (LibraryLayout) -> Unit,
    onRetry: () -> Unit,
    onRename: (Playlist) -> Unit,
    onChangeCover: (Playlist) -> Unit,
    onDelete: (Playlist) -> Unit,
    onReorder: () -> Unit,
    onMoveDraft: (Int, Int) -> Unit,
    onCancelReorder: () -> Unit,
    onSaveReorder: () -> Unit,
    onCreate: () -> Unit,
    onOpenRecent: () -> Unit = {},
    onOpenDailyArchives: () -> Unit = {},
    onToggleSeaLibrary: (Playlist) -> Unit = {},
    onHide: (Playlist) -> Unit = {},
    onPlayPlaylist: (Playlist, Boolean, Boolean) -> Unit = { _, _, _ -> },
) {
    val menu = LocalContextMenu.current
    val haptic = LocalHapticFeedback.current

    val wantGrid = state.layout == LibraryLayout.Grid
    var grid by remember { mutableStateOf(wantGrid) }
    val swap = remember { Animatable(1f) }
    LaunchedEffect(wantGrid) {
        if (grid == wantGrid) return@LaunchedEffect
        swap.animateTo(0f, tween(110, easing = FastOutSlowInEasing))
        grid = wantGrid
        swap.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 380f))
    }
    val visible = state.visible
    val reordering = state.reorderDraft != null
    val gridState = rememberLazyGridState()
    OnScrollToTop { gridState.animateScrollToItem(0) }

    fun openMenu(p: Playlist, bounds: Rect) {
        if (reordering) return
        val editableSource = p.source == Source.Netease || p.source == Source.Spotify
        val inSea = p.id in state.seaLibraryIds
        val actions = buildList {

            add(MenuAction(UiText.Play(), R.drawable.ic_play) { onPlayPlaylist(p, false, false) })
            add(MenuAction(UiText.Shuffle(), R.drawable.ic_shuffle) { onPlayPlaylist(p, true, false) })
            add(MenuAction(UiText.AddToQueue(), R.drawable.ic_queue) { onPlayPlaylist(p, false, true) })

            if (!p.isLiked) {
                add(
                    MenuAction(
                        if (inSea) UiText.RemoveFromLibraryMix() else UiText.IncludeInLibraryMix(),
                        R.drawable.ic_shuffle,
                    ) { onToggleSeaLibrary(p) },
                )
            }
            if (editableSource) {
                if (!p.subscribed && !p.isLiked) add(MenuAction(UiText.Rename(), R.drawable.ic_edit) { onRename(p) })
                if (!p.isLiked) add(MenuAction(UiText.ChangeCover(), R.drawable.ic_palette) { onChangeCover(p) })
                if (!p.isLiked) {
                    add(
                        if (p.subscribed) MenuAction(UiText.RemoveFromLibrary(), R.drawable.ic_trash, destructive = true) { onDelete(p) }
                        else MenuAction(UiText.DeletePlaylist(), R.drawable.ic_trash, destructive = true) { onDelete(p) },
                    )
                }
            }
            if (!p.isLiked) add(MenuAction(UiText.Reorder(), R.drawable.ic_reorder, onClick = onReorder))
            add(MenuAction(UiText.Hide(), R.drawable.ic_eye_off) { onHide(p) })
        }
        if (actions.isNotEmpty()) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            menu.show(bounds, actions, title = p.name)
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = if (grid) GridCells.Fixed(3) else GridCells.Fixed(1),
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = swap.value; val s = 0.97f + 0.03f * swap.value; scaleX = s; scaleY = s },
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
            start = if (grid) 14.dp else 0.dp,
            end = if (grid) 14.dp else 0.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(if (grid) 12.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(if (grid) 18.dp else 0.dp),
    ) {
        val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }
        item(key = "title", span = full) {
            if (reordering) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (grid) 2.dp else 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onCancelReorder) { Text(UiText.Cancel(), color = Qs.colors.accent, style = MaterialTheme.typography.bodyLarge) }
                    Text(UiText.Reorder(), style = MaterialTheme.typography.titleMedium, color = Qs.colors.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    TextButton(onSaveReorder) { Text(UiText.Done(), color = Qs.colors.accent, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)) }
                }
            } else {
                LargeTitle(UiText.Library(), Modifier.offset(x = if (grid) (-14).dp else 0.dp), thin = true)
            }
        }
        if (!state.anyLoggedIn) {
            if (state.dailyArchives.isNotEmpty()) {
                val archiveEntry = Playlist(Source.Netease, LOCAL_DAILY_ARCHIVE_ID, UiText.DailyPlatformPicks(), state.dailyArchives.first().coverUrl, state.dailyArchives.size, null)
                val sub = UiText.Archive() + " · " + UiText.DayCount(state.dailyArchives.size)
                item(key = LOCAL_DAILY_ARCHIVE_ID) {
                    if (grid) PlaylistTile(archiveEntry, onClick = onOpenDailyArchives, onLongPress = {}, local = true, customSubtitle = sub, archiveIcon = true)
                    else PlaylistListRow(archiveEntry, onClick = onOpenDailyArchives, onLongPress = {}, local = true, customSubtitle = sub, archiveIcon = true)
                }
            }
            if (state.recent.isNotEmpty()) {
                val local = Playlist(Source.Netease, LOCAL_RECENT_ID, UiText.RecentlyPlayed(), state.recent.first().coverUrl, state.recent.size, null)
                item(key = LOCAL_RECENT_ID) {
                    if (grid) PlaylistTile(local, onClick = onOpenRecent, onLongPress = {}, local = true)
                    else PlaylistListRow(local, onClick = onOpenRecent, onLongPress = {}, local = true)
                }
            }
            item(key = "login", span = full) {
                EmptyState(UiText.SignedOut(), "") { PillButton(UiText.ScanToSignInToNetease(), onLogin) }
            }
            return@LazyVerticalGrid
        }
        if (!reordering) {
            item(key = "filters", span = full) {
                FilterRow(state.availableFilters, state.filter, onFilter, Modifier.padding(start = if (grid) 6.dp else 20.dp, bottom = 10.dp))
            }
            item(key = "sortRow", span = full) {
                Row(
                    Modifier.fillMaxWidth().padding(start = if (grid) 6.dp else 20.dp, end = if (grid) 0.dp else 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        visible?.let { UiText.PlaylistCount(it.size) } ?: "",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.label,
                        modifier = Modifier.weight(1f),
                    )
                    MotionIconButton(R.drawable.ic_plus, UiText.NewPlaylist(), Qs.colors.secondaryLabel, onCreate, Modifier.size(40.dp), iconSize = 20.dp)
                    MotionIconButton(
                        if (grid) R.drawable.ic_list else R.drawable.ic_grid,
                        if (grid) UiText.SwitchToList() else UiText.SwitchToGrid(),
                        Qs.colors.secondaryLabel,
                        { onLayout(if (grid) LibraryLayout.List else LibraryLayout.Grid) },
                        Modifier.size(40.dp),
                        iconSize = 20.dp,
                    )
                }
            }
        }
        when {
            state.error != null && state.playlists == null -> item(key = "error", span = full) {
                EmptyState(UiText.CouldnTLoad(), state.error) { PillButton(UiText.Retry(), onRetry) }
            }
            visible == null -> item(key = "loading", span = full) { Loading() }
            else -> Unit
        }

        val recent = state.recent
        val likedItems = if (reordering) emptyList() else visible.orEmpty().filter { it.isLiked }
        val nonLikedItems = if (reordering) visible.orEmpty() else visible.orEmpty().filterNot { it.isLiked }

        if (likedItems.isNotEmpty()) {
            if (grid) {
                itemsIndexed(likedItems, key = { _, p -> p.id }) { _, p ->
                    Box(Modifier.animateItem()) {
                        PlaylistTile(p, onClick = { onOpenPlaylist(p) }, onLongPress = { openMenu(p, it) })
                    }
                }
            } else {
                itemsIndexed(likedItems, key = { _, p -> p.id }) { _, p ->
                    Box(Modifier.animateItem()) {
                        PlaylistListRow(p, onClick = { onOpenPlaylist(p) }, onLongPress = { openMenu(p, it) })
                    }
                }
            }
        }

        if (!reordering && state.filter == LibraryFilter.All && visible != null) {
            val archiveCount = state.dailyArchives.size
            val archiveCover = state.dailyArchives.firstOrNull()?.coverUrl
            val archiveEntry = Playlist(Source.Netease, LOCAL_DAILY_ARCHIVE_ID, UiText.DailyPlatformPicks(), archiveCover, archiveCount, null)
            item(key = LOCAL_DAILY_ARCHIVE_ID) {
                Box(Modifier.animateItem()) {
                    val sub = if (archiveCount > 0) UiText.Archive() + " · " + UiText.DayCount(archiveCount) else UiText.DailyPlatformPicks()
                    if (grid) PlaylistTile(archiveEntry, onClick = onOpenDailyArchives, onLongPress = {}, local = true, customSubtitle = sub, archiveIcon = true)
                    else PlaylistListRow(archiveEntry, onClick = onOpenDailyArchives, onLongPress = {}, local = true, customSubtitle = sub, archiveIcon = true)
                }
            }
            if (recent.isNotEmpty()) {
                val local = Playlist(Source.Netease, LOCAL_RECENT_ID, UiText.RecentlyPlayed(), recent.first().coverUrl, recent.size, null)
                item(key = LOCAL_RECENT_ID) {
                    Box(Modifier.animateItem()) {
                        if (grid) PlaylistTile(local, onClick = onOpenRecent, onLongPress = {}, local = true)
                        else PlaylistListRow(local, onClick = onOpenRecent, onLongPress = {}, local = true)
                    }
                }
            }
        }
        when {
            state.error != null && state.playlists == null -> Unit
            visible == null -> Unit
            visible.isEmpty() && !(state.filter == LibraryFilter.All && (recent.isNotEmpty() || state.dailyArchives.isNotEmpty())) -> item(key = "empty", span = full) {
                EmptyState(UiText.NoPlaylistsYet(), "")
            }
            grid -> itemsIndexed(nonLikedItems, key = { _, p -> p.id }) { index, p ->
                DraggableWrapper(
                    enabled = reordering,
                    index = index,
                    count = nonLikedItems.size,
                    columns = 3,
                    onMove = onMoveDraft,
                    modifier = Modifier.animateItem(),
                ) {
                    PlaylistTile(
                        p,
                        onClick = { if (!reordering) onOpenPlaylist(p) },
                        onLongPress = { openMenu(p, it) },
                        inSeaShuffle = p.id in state.seaLibraryIds,
                    )
                }
            }
            else -> itemsIndexed(nonLikedItems, key = { _, p -> p.id }) { index, p ->
                DraggableWrapper(
                    enabled = reordering,
                    index = index,
                    count = nonLikedItems.size,
                    columns = 1,
                    onMove = onMoveDraft,
                    modifier = Modifier.animateItem(),
                ) {
                    PlaylistListRow(
                        p,
                        showDragHandle = reordering,
                        onClick = { if (!reordering) onOpenPlaylist(p) },
                        onLongPress = { openMenu(p, it) },
                        inSeaShuffle = p.id in state.seaLibraryIds,
                    )
                }
            }
        }
    }
}

@Composable
private fun DraggableWrapper(
    enabled: Boolean,
    index: Int,
    count: Int,
    columns: Int,
    onMove: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    val latestIndex by rememberUpdatedState(index)
    val latestCount by rememberUpdatedState(count)
    val latestMove by rememberUpdatedState(onMove)
    val stepX = with(density) { 116.dp.toPx() }
    val stepY = with(density) { (if (columns == 1) 78.dp else 156.dp).toPx() }
    val lift by animateFloatAsState(if (dragging) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "reorderLift")
    val settle = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val wobble by animateFloatAsState(if (enabled) 1f else 0f, tween(220), label = "reorderMode")

    Box(
        modifier
            .zIndex(if (dragging) 2f else if (lift > 0.01f) 1f else 0f)
            .graphicsLayer {
                translationX = if (dragging) dx else settle.value.x
                translationY = if (dragging) dy else settle.value.y
                val s = 1f - 0.02f * wobble + 0.06f * lift
                scaleX = s; scaleY = s
                shadowElevation = 12.dp.toPx() * lift
                shape = RoundedCornerShape(10.dp)
                clip = false
            }
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        scope.launch { settle.snapTo(Offset.Zero) }
                        dragging = true; dx = 0f; dy = 0f
                        var cur = latestIndex
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val d = c.position - c.previousPosition
                            dx += d.x; dy += d.y
                            c.consume()
                            val colShift = if (columns > 1) (dx / stepX).roundToInt() else 0
                            val rowShift = (dy / stepY).roundToInt()
                            val target = (cur + rowShift * columns + colShift).coerceIn(0, latestCount - 1)
                            if (target != cur) {
                                latestMove(cur, target)
                                val deltaIdx = target - cur
                                if (columns > 1) {
                                    val fromCol = cur % columns; val toCol = target % columns
                                    dx -= (toCol - fromCol) * stepX
                                    dy -= (target / columns - cur / columns) * stepY
                                } else {
                                    dy -= deltaIdx * stepY
                                }
                                cur = target
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }

                        val from = Offset(dx, dy)
                        dragging = false
                        scope.launch {
                            settle.snapTo(from)
                            settle.animateTo(Offset.Zero, spring(dampingRatio = 0.78f, stiffness = 420f))
                        }
                    }
                },
            ),
    ) { content() }
}

@Composable
private fun FilterRow(filters: List<LibraryFilter>, selected: LibraryFilter, onSelect: (LibraryFilter) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(filters) { f ->
            val on = f == selected
            Text(
                f.label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (on) Color.White else Qs.colors.label,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) Qs.colors.accent else Qs.colors.fill)
                    .clickable { onSelect(f) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private fun Playlist.subtitle(): String = when {
    isLiked -> UiText.Playlist() + " · " + UiText.SongCount(trackCount)
    subscribed -> UiText.Playlist() + " · " + creator.orEmpty()
    else -> UiText.Playlist() + " · " + UiText.SongCount(trackCount)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.pressAndHold(onClick: () -> Unit, onLongPress: (Rect) -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "tilePress")
    var bounds by remember { mutableStateOf(Rect.Zero) }
    return this
        .onGloballyPositioned { bounds = it.boundsInRoot() }
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = { onLongPress(bounds) })
}

@Composable
fun PlaylistCover(p: Playlist, modifier: Modifier, corner: Dp) {
    if (p.isLiked) {
        val gradient = when (p.source) {
            Source.Netease -> listOf(Color(0xFFC8142E), Color(0xFFFF3B5C), Color(0xFFFF8899))
            Source.Spotify -> listOf(Color(0xFF0B5D32), Color(0xFF1DB954), Color(0xFF6FE493))
            Source.Kugou -> listOf(Color(0xFF0D47A1), Color(0xFF1E88E5), Color(0xFF64B5F6))
            Source.QQ -> listOf(Color(0xFF147A4B), Color(0xFF31C27C), Color(0xFF81E6B1))
            Source.AppleMusic -> listOf(Color(0xFFB0102C), Color(0xFFFA2D48), Color(0xFFFF8A9A))
            Source.YouTube -> listOf(Color(0xFF8C0000), Color(0xFFFF0033), Color(0xFFFF7A8A))
        }
        Box(
            modifier
                .clip(RoundedCornerShape(corner))
                .background(Brush.linearGradient(gradient)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_heart), null, tint = Color.White, modifier = Modifier.fillMaxSize(0.38f))
        }
    } else {
        Box(modifier.clip(RoundedCornerShape(corner)).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_music_note), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.fillMaxSize(0.35f))
            p.coverUrl?.let {
                AsyncImage(
                    model = sizedCover(it, 400),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun PlaylistTile(
    p: Playlist,
    onClick: () -> Unit,
    onLongPress: (Rect) -> Unit,
    local: Boolean = false,
    inSeaShuffle: Boolean = false,
    customSubtitle: String? = null,
    archiveIcon: Boolean = false,
) {
    Column(Modifier.pressAndHold(onClick, onLongPress)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (archiveIcon && p.coverUrl == null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF3B1D5E), Color(0xFF7A2E6C), Color(0xFFC85A53)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_calendar), null, tint = Color.White, modifier = Modifier.fillMaxSize(0.36f))
                }
            } else {
                PlaylistCover(p, Modifier.sharedCover(if (p.isLiked) null else p.coverUrl).fillMaxSize(), corner = 8.dp)
            }
            if (inSeaShuffle) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_shuffle), null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            p.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp),
            color = Qs.colors.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!local) PlatformLogo(p.source, size = 12.dp, color = Qs.colors.secondaryLabel)
            Text(
                customSubtitle ?: if (local) UiText.Local() + " · " + UiText.SongCount(p.trackCount) else p.subtitle(),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = Qs.colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlaylistListRow(
    p: Playlist,
    showDragHandle: Boolean = false,
    onClick: () -> Unit,
    onLongPress: (Rect) -> Unit,
    local: Boolean = false,
    inSeaShuffle: Boolean = false,
    customSubtitle: String? = null,
    archiveIcon: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressAndHold(onClick, onLongPress)
            .padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (archiveIcon && p.coverUrl == null) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF3B1D5E), Color(0xFF7A2E6C), Color(0xFFC85A53)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_calendar), null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
        } else {
            PlaylistCover(p, Modifier.sharedCover(if (p.isLiked) null else p.coverUrl).size(64.dp), corner = 8.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(p.name, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (!local) PlatformLogo(p.source, size = 13.dp, color = Qs.colors.secondaryLabel)
                Text(
                    customSubtitle ?: if (local) UiText.Local() + " · " + UiText.SongCount(p.trackCount) else if (inSeaShuffle) UiText.LibraryMix() + " · " + p.subtitle() else p.subtitle(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Qs.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showDragHandle) {
            Icon(painterResource(R.drawable.ic_drag), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(20.dp))
        } else if (inSeaShuffle) {
            Icon(painterResource(R.drawable.ic_shuffle), null, tint = Qs.colors.accent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun CreatePlaylistDialog(
    neteaseAvailable: Boolean,
    spotifyAvailable: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Source, String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(if (spotifyAvailable && !neteaseAvailable) Source.Spotify else Source.Netease) }
    val dark = Qs.colors.isDark
    val cardShape = RoundedCornerShape(26.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .shadow(28.dp, cardShape, clip = false)
                .clip(cardShape)
                .background(if (dark) Color(0xFF1F1F22) else Color.White)
                .border(0.6.dp, if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f), cardShape)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                UiText.NewPlaylist(),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
                color = Qs.colors.label,
            )
            if (neteaseAvailable && spotifyAvailable) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Qs.colors.fill)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(Source.Netease, Source.Spotify).forEach { s ->
                        val on = s == source
                        Row(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (on) (if (dark) Color(0xFF343438) else Color.White) else Color.Transparent)
                                .clickable { source = s }
                                .padding(vertical = 9.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlatformLogo(s, size = 15.dp, color = if (on) Qs.colors.label else Qs.colors.secondaryLabel)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                s.label,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                                color = if (on) Qs.colors.label else Qs.colors.secondaryLabel,
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Qs.colors.fill)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                if (text.isEmpty()) {
                    Text(UiText.PlaylistName(), color = Qs.colors.secondaryLabel, style = MaterialTheme.typography.bodyLarge)
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(40) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
                    cursorBrush = SolidColor(Qs.colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(Qs.colors.fill)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(UiText.Cancel(), color = Qs.colors.label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                }
                val canSave = text.isNotBlank()
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (canSave) Qs.colors.accent else Qs.colors.accent.copy(alpha = 0.35f))
                        .clickable(enabled = canSave) { onConfirm(source, text) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(UiText.Create(), color = Color.White, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(p: Playlist, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(p.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(UiText.RenamePlaylist()) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(40) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Qs.colors.accent, cursorColor = Qs.colors.accent),
            )
        },
        confirmButton = { TextButton({ onConfirm(text) }, enabled = text.isNotBlank()) { Text(UiText.Save(), color = Qs.colors.accent) } },
        dismissButton = { TextButton(onDismiss) { Text(UiText.Cancel(), color = Qs.colors.accent) } },
        containerColor = if (Qs.colors.isDark) Color(0xFF2C2C2E) else Color.White,
    )
}

@Composable
fun PlaylistScreen(
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playlist = state.playlist
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 700 } }
    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    OnScrollToTop { listState.animateScrollToItem(0) }

    val trackActions = app.qsmusic.core.designsystem.component.LocalTrackActions.current
    val sheet = app.qsmusic.core.designsystem.component.LocalSheet.current
    val toastContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(state.message) {
        state.message?.let { android.widget.Toast.makeText(toastContext, it, android.widget.Toast.LENGTH_SHORT).show(); viewModel.messageShown() }
    }
    val palette = rememberTintPalette(if (playlist?.isLiked == true) null else playlist?.coverUrl)
    val baseTint = when {
        playlist?.isLiked == true && playlist.source == Source.Netease -> Color(0xFF5A1120)
        playlist?.isLiked == true && playlist.source == Source.Spotify -> Color(0xFF0E4424)
        playlist?.isLiked == true && playlist.source == Source.QQ -> Color(0xFF0E4A2D)
        playlist?.isLiked == true && playlist.source == Source.AppleMusic -> Color(0xFF5A0F24)
        playlist?.isLiked == true && playlist.source == Source.YouTube -> Color(0xFF520810)
        playlist?.isLiked == true && playlist.source == Source.Kugou -> Color(0xFF0A2E5C)
        else -> lerp(palette.background, Color.Black, 0.35f)
    }
    val bottomDark = lerp(baseTint, Color.Black, 0.72f)

    val allTracks = state.tracks
    val filteredTracks = remember(allTracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allTracks else allTracks?.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artistText.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {

        val searchMaxWidth = (maxWidth - 86.dp).coerceAtLeast(160.dp)
        GlassPage(
            onBack = onBack,
            contentPadding = contentPadding,
            title = if (searchExpanded) null else playlist?.name,
            titleVisible = scrolled && !searchExpanded,
            background = baseTint,
            backTint = Color.White,
            titleColor = Color.White,
            actions = { backdrop ->
                ExpandableGlassSearch(
                    backdrop = backdrop,
                    expanded = searchExpanded,
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onExpandedChange = {
                        searchExpanded = it
                        if (!it) searchQuery = ""
                    },
                    maxWidth = searchMaxWidth,
                    placeholder = UiText.SearchInPlaylist(),
                    tint = Color.White,
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = !searchExpanded,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.expandHorizontally(androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 500f), expandFrom = Alignment.Start),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)) + androidx.compose.animation.shrinkHorizontally(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 600f), shrinkTowards = Alignment.Start),
                ) {
                    Row {
                        Spacer(Modifier.width(6.dp))
                        app.qsmusic.core.designsystem.component.GlassMenuButton(
                            backdrop, R.drawable.ic_select, UiText.SelectSongs(), tint = Color.White,
                            items = {
                                buildList {
                                    if (viewModel.canAddToLibrary()) add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.AddToLibrary(), R.drawable.ic_plus) { viewModel.addToLibrary() })
                                    if (trackActions != null) addAll(app.qsmusic.core.designsystem.component.batchMenuItems(trackActions, sheet, playlist?.name.orEmpty(), allTracks.orEmpty()))
                                    if (viewModel.canRemovePlaylist()) add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.Remove(), R.drawable.ic_trash, destructive = true) { viewModel.removePlaylist(onBack) })
                                }
            },
                        )
                    }
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(baseTint, lerp(baseTint, bottomDark, 0.55f), bottomDark))),
            ) {
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
                    if (!searchExpanded || searchQuery.isBlank()) {
                        item(key = "header") {
                            CollectionHeader(
                                coverUrl = if (playlist?.isLiked == true) null else playlist?.coverUrl,
                                title = playlist?.name.orEmpty(),
                                subtitle = playlist?.creator,
                                meta = UiText.Playlist(),
                                description = playlist?.description,
                                playEnabled = allTracks?.isNotEmpty() == true,
                                onDark = true,
                                coverContent = if (playlist?.isLiked == true) {
                                    { PlaylistCover(playlist, Modifier.size(250.dp), corner = 10.dp) }
                                } else null,
                                onPlay = { viewModel.play(0) },
                                onShuffle = viewModel::shuffle,
                            )
                        }
                    }
                    when {
                        state.error != null && allTracks == null -> item { EmptyState(UiText.CouldnTLoad(), state.error.orEmpty()) { PillButton(UiText.Retry(), viewModel::retry) } }
                        filteredTracks == null -> item { Loading() }
                        else -> {
                            itemsIndexed(filteredTracks, key = { index, t -> "${t.key}:$index" }) { index, track ->
                                LaunchedEffect(track) { viewModel.resolve(track) }
                                    TrackRow(
                                        track = track,
                                        isCurrent = track.key == state.currentKey,
                                        onDark = true,
                                    modifier = Modifier.animateItem(),
                                        onClick = { viewModel.play(filteredTracks, index) },
                                    menu = {
                                        buildList {
                                            add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.PlayNext(), R.drawable.ic_play_next) { viewModel.playNext(track) })
                                            add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.AddToQueue(), R.drawable.ic_queue) { viewModel.enqueue(track) })
                                                    track.albumId?.let { id ->
                                                        add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.GoToAlbum(), R.drawable.ic_album) { onOpenAlbum(id) })
                                                    }
                                            val artists = track.artists.filter { it.id.isNotBlank() }
                                            when {
                                                artists.size == 1 -> add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.GoToArtist(), R.drawable.ic_mic) { onOpenArtist(artists[0].id) })
                                                artists.size > 1 -> add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.GoToArtist(), R.drawable.ic_mic, children = artists.map { a -> app.qsmusic.core.designsystem.component.MorphMenuItem(a.name) { onOpenArtist(a.id) } }))
                                                    }
                                            trackActions?.downloadMenuItem(track)?.let(::add)
                                            if (viewModel.canRemoveTrack()) {
                                                add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.Remove(), R.drawable.ic_trash, destructive = true) { viewModel.removeTrack(track) })
                                    }
                                }
                                    },
                                )
                            }
                            item(key = "footer") { CollectionFooter(listOf(songsSummary(filteredTracks)), onDark = true) }
                        }
                    }
                }
            }
        }
    }
}
internal const val LOCAL_RECENT_ID = "local:recent"
internal const val LOCAL_DAILY_ARCHIVE_ID = "local:daily_archive"
