package app.qsmusic.feature.library

import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import app.qsmusic.core.designsystem.component.openPermissionSettings
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.compositeOver
import app.qsmusic.core.designsystem.component.SurfaceMotion
import app.qsmusic.core.designsystem.component.rememberReducedMotion
import app.qsmusic.core.designsystem.component.qsCommit
import app.qsmusic.core.designsystem.component.qsTick
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.pluralStringResource
import app.qsmusic.core.data.local.LocalScanStatus
import app.qsmusic.core.designsystem.component.RecoveryActionSpec
import app.qsmusic.core.designsystem.component.RecoveryFullState
import app.qsmusic.core.designsystem.component.RecoveryInlineBanner
import app.qsmusic.core.designsystem.component.localizedFailureTitle
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.designsystem.component.computeMoveTarget
import app.qsmusic.core.designsystem.component.qsFocusRing
import app.qsmusic.core.designsystem.component.reorderCapabilities
import app.qsmusic.feature.library.R as LibR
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
import androidx.compose.ui.unit.IntOffset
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
import app.qsmusic.core.designsystem.component.liquidGlass
import app.qsmusic.core.designsystem.component.qsBackdropSource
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
    onOpenAlbum: (String) -> Unit = {},
    onOpenRecent: () -> Unit = {},
    onOpenDailyArchives: () -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    var editing by remember { mutableStateOf<Pair<Playlist, Rect?>?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    var creating by remember { mutableStateOf(false) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = editing?.first
        if (uri != null && target != null) viewModel.setCover(target, uri)
    }
    val audioPermission = if (android.os.Build.VERSION.SDK_INT >= 33) {
        android.Manifest.permission.READ_MEDIA_AUDIO
    } else {
        android.Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var pendingSettingsReturn by rememberSaveable { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val awaiting = pendingSettingsReturn
                pendingSettingsReturn = false
                viewModel.onResumeCheckAudioPermission(awaiting)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val openAppSettings: () -> Unit = {
        pendingSettingsReturn = context.openPermissionSettings()
    }
    val launchScanWithFeedback: () -> Unit = {
        viewModel.scanLocalMusic(
            emptyMessage = resources.getString(LibR.string.library_local_empty),
            foundMessage = { n -> resources.getQuantityString(LibR.plurals.library_local_found, n, n) },
        )
    }
    val requestAudioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            launchScanWithFeedback()
        } else {
            val activity = context.findActivity()
            val showRationale = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(it, audioPermission)
            } ?: true
            viewModel.onAudioPermissionDenied(permanentlyDenied = !showRationale)
        }
    }
    val triggerScanLocal: () -> Unit = {
        val ok = androidx.core.content.ContextCompat.checkSelfPermission(context, audioPermission) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val denial = state.localScanStatus as? LocalScanStatus.PermissionRequired
        when {
            ok -> launchScanWithFeedback()
            denial?.permanentlyDenied == true -> openAppSettings()
            else -> requestAudioPerm.launch(audioPermission)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            app.qsmusic.core.model.PhoneNotices.show(it, app.qsmusic.core.model.PhoneNotices.Kind.Playlist)
            viewModel.messageShown()
        }
    }

    LibraryContent(
        state = state,
        contentPadding = contentPadding,
        onOpenPlaylist = onOpenPlaylist,
        onOpenAlbum = onOpenAlbum,
        onLogin = onLogin,
        onFilter = viewModel::setFilter,
        onLayout = viewModel::setLayout,
        onRetry = viewModel::retry,
        onRefreshAll = viewModel::refreshAll,
        onEdit = { p, bounds -> editing = p to bounds },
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
        onScanLocal = triggerScanLocal,
        onRetryLocalScan = viewModel::retryLocalScanOnly,
        onOpenAppSettings = openAppSettings,
    )

    if (creating) {
        CreatePlaylistSheet(
            availableSources = buildList {
                add(Source.Local)
                if (state.profile != null) add(Source.Netease)
                if (state.spotifyLoggedIn) add(Source.Spotify)
                if (viewModel.qqAvailable) add(Source.QQ)
                if (state.bilibiliLoggedIn) add(Source.Bilibili)
            },
            onDismiss = { creating = false },
        ) { source, name ->
            viewModel.createPlaylist(source, name)
            creating = false
        }
    }
    editing?.let { (initial, sourceBounds) ->
        val livePlaylist = state.playlists?.firstOrNull { it.id == initial.id } ?: initial
        PlaylistEditSheet(
            playlist = livePlaylist,
            sourceBounds = sourceBounds,
            onDismiss = { editing = null },
            onPickCover = { pickImage.launch("image/*") },
            onRestoreStyle = if (livePlaylist.source != Source.Local) ({
                viewModel.restoreStyle(livePlaylist)
            }) else null,
            onSaveName = { newName ->
                viewModel.rename(livePlaylist, newName)
                editing = null
            },
        )
    }
    deleting?.let { p ->
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = if (p.subscribed) UiText.RemoveLibraryConfirm() else UiText.DeletePlaylistConfirm(),
            message = "「${p.name}」",
            confirmLabel = if (p.subscribed) UiText.Remove() else UiText.Delete(),
            destructive = true,
            onConfirm = { viewModel.remove(p); deleting = null },
            onDismissRequest = { deleting = null },
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun LibraryContent(
    state: LibraryUiState,
    contentPadding: PaddingValues,
    onOpenPlaylist: (Playlist) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onLogin: () -> Unit,
    onFilter: (LibraryFilter) -> Unit,
    onLayout: (LibraryLayout) -> Unit,
    onRetry: () -> Unit,
    onRefreshAll: () -> Unit,
    onEdit: (Playlist, Rect) -> Unit,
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
    onScanLocal: () -> Unit = {},
    onRetryLocalScan: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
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
    val gridColumns = app.qsmusic.core.designsystem.component.PhoneContentLayout.libraryColumns(
        app.qsmusic.core.designsystem.theme.LocalUiWindow.current.widthDp
    )
    val view = androidx.compose.ui.platform.LocalView.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val previewDensity = LocalDensity.current
    val editLabel = stringResource(LibR.string.library_edit)
    val moreActionsLabel = stringResource(LibR.string.library_more_actions)
    val moveEarlierLabel = stringResource(LibR.string.library_move_earlier)
    val moveLaterLabel = stringResource(LibR.string.library_move_later)
    val moveUpLabel = stringResource(LibR.string.library_move_up)
    val moveDownLabel = stringResource(LibR.string.library_move_down)
    var focusPlaylistIdAfterMove by remember { mutableStateOf<String?>(null) }
    val reorderScope = rememberCoroutineScope()
    BackHandler(enabled = reordering) { onCancelReorder() }
    OnScrollToTop { gridState.animateScrollToItem(0) }

    fun previewFor(p: Playlist): @Composable () -> Unit = {
        val inSea = p.id in state.seaLibraryIds
        val shape = RoundedCornerShape(14.dp)
        if (grid) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(Qs.colors.secondaryBackground)
                    .padding(4.dp),
            ) {
                PlaylistTile(p, onClick = {}, onLongPress = null, inSeaShuffle = inSea, interactive = false)
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp)
                    .clip(shape)
                    .background(Qs.colors.secondaryBackground),
                contentAlignment = Alignment.CenterStart,
            ) {
                PlaylistListRow(p, onClick = {}, onLongPress = null, inSeaShuffle = inSea, interactive = false)
            }
        }
    }

    fun startPeek(p: Playlist, bounds: Rect) {
        if (reordering) return
        menu.beginPeek(bounds, previewFor(p))
    }

    fun openMenu(p: Playlist, bounds: Rect, onClosed: (() -> Unit)? = null) {
        if (reordering) return
        var editOrigin = bounds
        val editableSource = p.source == Source.Netease || p.source == Source.Spotify ||
            app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(p.id)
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
                add(MenuAction(editLabel, R.drawable.ic_edit) { onEdit(p, editOrigin) })
            }
            if (editableSource && !p.isLiked) {
                add(
                    if (p.subscribed) MenuAction(UiText.RemoveFromLibrary(), R.drawable.ic_trash, destructive = true) { onDelete(p) }
                    else MenuAction(UiText.DeletePlaylist(), R.drawable.ic_trash, destructive = true) { onDelete(p) },
                )
            }
            if (!p.isLiked) add(MenuAction(UiText.Reorder(), R.drawable.ic_reorder, onClick = onReorder))
            add(MenuAction(UiText.Hide(), R.drawable.ic_eye_off) { onHide(p) })
        }
        if (actions.isNotEmpty()) {
            menu.commitMenu(bounds, actions, title = p.name, preview = previewFor(p), onDismissComplete = onClosed,
                onPreviewPlaced = { card ->
                    val scale = card.width / bounds.width.coerceAtLeast(1f)
                    with(previewDensity) {
                        val x = card.left + (if (grid) 4.dp else 20.dp).toPx() * scale
                        val side = if (grid) card.width - 8.dp.toPx() * scale else 64.dp.toPx() * scale
                        val y = if (grid) card.top + 4.dp.toPx() * scale else card.center.y - side / 2f
                        if (side > 1f) editOrigin = Rect(x, y, x + side, y + side)
                    }
                })
        }
    }

    val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefreshAll,
        state = pullState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = state.refreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = contentPadding.calculateTopPadding() + 6.dp),
                containerColor = Qs.colors.secondaryBackground,
                color = Qs.colors.action,
            )
        },
    ) {
    LazyVerticalGrid(
        state = gridState,
        columns = if (grid) GridCells.Fixed(gridColumns) else GridCells.Fixed(1),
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
                    TextButton(onCancelReorder, modifier = Modifier.heightIn(min = 48.dp).qsFocusRing(CircleShape)) {
                        Text(UiText.Cancel(), color = Qs.colors.action, style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(UiText.Reorder(), style = MaterialTheme.typography.titleMedium, color = Qs.colors.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    TextButton(onSaveReorder, modifier = Modifier.heightIn(min = 48.dp).qsFocusRing(CircleShape)) {
                        Text(UiText.Done(), color = Qs.colors.action, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            } else {
                LargeTitle(UiText.Library(), Modifier.offset(x = if (grid) (-14).dp else 0.dp), thin = true)
            }
        }
        if (!state.anyLoggedIn) {
            item(key = "localActions", span = full) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = if (grid) 6.dp else 20.dp)
                        .padding(top = 6.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LibraryEntry(R.drawable.ic_folder, stringResource(LibR.string.library_scan_local), onScanLocal)
                    LibraryEntry(R.drawable.ic_plus, UiText.NewPlaylist(), onCreate)
                    LibraryEntry(R.drawable.ic_person, UiText.ScanToSignInToNetease(), onLogin)
                }
            }
            when (val scanStatus = state.localScanStatus) {
                is LocalScanStatus.PermissionRequired -> item(key = "localPermSignedOut", span = full) {
                    RecoveryInlineBanner(
                        title = stringResource(LibR.string.library_local_perm_title),
                        subtitle = stringResource(
                            if (scanStatus.permanentlyDenied) LibR.string.library_local_perm_settings_subtitle
                            else LibR.string.library_local_perm_subtitle,
                        ),
                        action = RecoveryActionSpec(
                            label = stringResource(
                                if (scanStatus.permanentlyDenied) R.string.recovery_open_settings
                                else LibR.string.library_local_grant_access,
                            ),
                            onClick = if (scanStatus.permanentlyDenied) onOpenAppSettings else onScanLocal,
                        ),
                        modifier = Modifier.padding(horizontal = if (grid) 6.dp else 20.dp),
                    )
                }
                is LocalScanStatus.Failed -> item(key = "localFailSignedOut", span = full) {
                    RecoveryInlineBanner(
                        title = stringResource(LibR.string.library_local_scan_failed),
                        subtitle = if (scanStatus.hasCachedTracks) stringResource(LibR.string.library_local_scan_failed_cached) else null,
                        action = RecoveryActionSpec(
                            label = stringResource(LibR.string.library_local_retry_scan),
                            onClick = onRetryLocalScan,
                        ),
                        diagnostics = listOf(scanStatus.detail),
                        modifier = Modifier.padding(horizontal = if (grid) 6.dp else 20.dp),
                    )
                }
                else -> Unit
            }
            if (state.dailyArchives.isNotEmpty()) {
                val archiveEntry = Playlist(Source.Netease, LOCAL_DAILY_ARCHIVE_ID, UiText.DailyPlatformPicks(), state.dailyArchives.first().coverUrl, state.dailyArchives.size, null)
                val sub = UiText.Archive() + " · " + UiText.DayCount(state.dailyArchives.size)
                item(key = LOCAL_DAILY_ARCHIVE_ID) {
                    if (grid) PlaylistTile(archiveEntry, onClick = onOpenDailyArchives, onLongPress = null, local = true, customSubtitle = sub, archiveIcon = true)
                    else PlaylistListRow(archiveEntry, onClick = onOpenDailyArchives, onLongPress = null, local = true, customSubtitle = sub, archiveIcon = true)
                }
            }
            if (state.recent.isNotEmpty()) {
                val local = Playlist(Source.Netease, LOCAL_RECENT_ID, UiText.RecentlyPlayed(), state.recent.first().coverUrl, state.recent.size, null)
                item(key = LOCAL_RECENT_ID) {
                    if (grid) PlaylistTile(local, onClick = onOpenRecent, onLongPress = null, local = true)
                    else PlaylistListRow(local, onClick = onOpenRecent, onLongPress = null, local = true)
                }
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
                    MotionIconButton(R.drawable.ic_folder, stringResource(LibR.string.library_scan_local), Qs.colors.secondaryLabel, onScanLocal, Modifier.size(48.dp), iconSize = 19.dp)
                    MotionIconButton(R.drawable.ic_plus, UiText.NewPlaylist(), Qs.colors.secondaryLabel, onCreate, Modifier.size(48.dp), iconSize = 20.dp)
                    MotionIconButton(
                        if (grid) R.drawable.ic_list else R.drawable.ic_grid,
                        if (grid) UiText.SwitchToList() else UiText.SwitchToGrid(),
                        Qs.colors.secondaryLabel,
                        { onLayout(if (grid) LibraryLayout.List else LibraryLayout.Grid) },
                        Modifier.size(48.dp),
                        iconSize = 20.dp,
                    )
                }
            }
            when (val scanStatus = state.localScanStatus) {
                is LocalScanStatus.PermissionRequired -> item(key = "localPerm", span = full) {
                    RecoveryInlineBanner(
                        title = stringResource(LibR.string.library_local_perm_title),
                        subtitle = stringResource(
                            if (scanStatus.permanentlyDenied) LibR.string.library_local_perm_settings_subtitle
                            else LibR.string.library_local_perm_subtitle,
                        ),
                        action = RecoveryActionSpec(
                            label = stringResource(
                                if (scanStatus.permanentlyDenied) R.string.recovery_open_settings
                                else LibR.string.library_local_grant_access,
                            ),
                            onClick = if (scanStatus.permanentlyDenied) onOpenAppSettings else onScanLocal,
                        ),
                        modifier = Modifier.padding(horizontal = if (grid) 6.dp else 20.dp, vertical = 4.dp),
                    )
                }
                is LocalScanStatus.Failed -> item(key = "localFail", span = full) {
                    RecoveryInlineBanner(
                        title = stringResource(LibR.string.library_local_scan_failed),
                        subtitle = if (scanStatus.hasCachedTracks) stringResource(LibR.string.library_local_scan_failed_cached) else null,
                        action = RecoveryActionSpec(
                            label = stringResource(LibR.string.library_local_retry_scan),
                            onClick = onRetryLocalScan,
                        ),
                        diagnostics = listOf(scanStatus.detail),
                        modifier = Modifier.padding(horizontal = if (grid) 6.dp else 20.dp, vertical = 4.dp),
                    )
                }
                else -> Unit
            }
            state.refreshErrorDetail?.let { refreshDetail ->
                if (state.playlists != null) {
                    item(key = "refreshError", span = full) {
                        RecoveryInlineBanner(
                            title = localizedFailureTitle(refreshDetail.kind),
                            subtitle = stringResource(LibR.string.library_refresh_failed_cached),
                            action = RecoveryActionSpec(
                                label = stringResource(R.string.recovery_retry),
                                onClick = onRetry,
                            ),
                            busy = state.refreshing,
                            diagnostics = listOf(refreshDetail),
                            modifier = Modifier.padding(horizontal = if (grid) 6.dp else 20.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        when {
            (state.errorDetail != null || state.error != null) && state.playlists == null -> item(key = "error", span = full) {
                val detail = state.errorDetail
                RecoveryFullState(
                    title = if (detail != null) localizedFailureTitle(detail.kind) else UiText.CouldnTLoad(),
                    showBrokenWave = true,
                    primaryAction = RecoveryActionSpec(
                        label = stringResource(R.string.recovery_retry),
                        onClick = onRetry,
                        primary = true,
                    ),
                    diagnostics = listOfNotNull(detail),
                )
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
                        PlaylistTile(
                            p,
                            onClick = { onOpenPlaylist(p) },
                            onLongPress = { b, onClosed -> openMenu(p, b, onClosed) },
                            onPeek = { startPeek(p, it) },
                            onCancelPeek = menu::cancelPeek,
                            moreActionsLabel = moreActionsLabel,
                        )
                    }
                }
            } else {
                itemsIndexed(likedItems, key = { _, p -> p.id }) { _, p ->
                    Box(Modifier.animateItem()) {
                        PlaylistListRow(
                            p,
                            onClick = { onOpenPlaylist(p) },
                            onLongPress = { b, onClosed -> openMenu(p, b, onClosed) },
                            onPeek = { startPeek(p, it) },
                            onCancelPeek = menu::cancelPeek,
                            moreActionsLabel = moreActionsLabel,
                        )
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
                    if (grid) PlaylistTile(archiveEntry, onClick = onOpenDailyArchives, onLongPress = null, local = true, customSubtitle = sub, archiveIcon = true)
                    else PlaylistListRow(archiveEntry, onClick = onOpenDailyArchives, onLongPress = null, local = true, customSubtitle = sub, archiveIcon = true)
                }
            }
            if (recent.isNotEmpty()) {
                val local = Playlist(Source.Netease, LOCAL_RECENT_ID, UiText.RecentlyPlayed(), recent.first().coverUrl, recent.size, null)
                item(key = LOCAL_RECENT_ID) {
                    Box(Modifier.animateItem()) {
                        if (grid) PlaylistTile(local, onClick = onOpenRecent, onLongPress = null, local = true)
                        else PlaylistListRow(local, onClick = onOpenRecent, onLongPress = null, local = true)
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
                val cardFocus = remember(p.id) { FocusRequester() }
                val caps = reorderCapabilities(index, nonLikedItems.size)
                val positionState = if (reordering) stringResource(LibR.string.library_position_of, index + 1, nonLikedItems.size) else null
                LaunchedEffect(focusPlaylistIdAfterMove, index) {
                    if (reordering && focusPlaylistIdAfterMove == p.id) {
                        focusPlaylistIdAfterMove = null
                        runCatching { cardFocus.requestFocus() }
                    }
                }
                fun moveDraftBy(delta: Int): Boolean {
                    val target = computeMoveTarget(index, nonLikedItems.size, delta) ?: return false
                    onMoveDraft(index, target)
                    focusPlaylistIdAfterMove = p.id
                    view.announceForAccessibility(resources.getString(LibR.string.library_moved_to, target + 1, nonLikedItems.size))
                    reorderScope.launch { gridState.animateScrollToItem((target + 1).coerceAtLeast(0)) }
                    return true
                }
                DraggableWrapper(
                    enabled = reordering && nonLikedItems.size > 1,
                    index = index,
                    count = nonLikedItems.size,
                    columns = gridColumns,
                    onMove = onMoveDraft,
                    modifier = Modifier.animateItem(),
                ) {
                    PlaylistTile(
                        p,
                        onClick = { if (!reordering) onOpenPlaylist(p) },
                        onLongPress = if (!reordering) ({ b, onClosed -> openMenu(p, b, onClosed) }) else null,
                        onPeek = if (!reordering) ({ startPeek(p, it) }) else null,
                        onCancelPeek = menu::cancelPeek,
                        inSeaShuffle = p.id in state.seaLibraryIds,
                        reordering = reordering,
                        cardFocusRequester = cardFocus,
                        moreActionsLabel = moreActionsLabel,
                        reorderStateLabel = positionState,
                        reorderEarlierLabel = if (reordering && caps.canMoveEarlier) moveEarlierLabel else null,
                        reorderLaterLabel = if (reordering && caps.canMoveLater) moveLaterLabel else null,
                        onReorderMove = if (reordering && caps.hasAnyMove) ::moveDraftBy else null,
                    )
                }
            }
            else -> itemsIndexed(nonLikedItems, key = { _, p -> p.id }) { index, p ->
                val cardFocus = remember(p.id) { FocusRequester() }
                val caps = reorderCapabilities(index, nonLikedItems.size)
                val positionState = if (reordering) stringResource(LibR.string.library_position_of, index + 1, nonLikedItems.size) else null
                LaunchedEffect(focusPlaylistIdAfterMove, index) {
                    if (reordering && focusPlaylistIdAfterMove == p.id) {
                        focusPlaylistIdAfterMove = null
                        runCatching { cardFocus.requestFocus() }
                    }
                }
                fun moveDraftBy(delta: Int): Boolean {
                    val target = computeMoveTarget(index, nonLikedItems.size, delta) ?: return false
                    onMoveDraft(index, target)
                    focusPlaylistIdAfterMove = p.id
                    view.announceForAccessibility(resources.getString(LibR.string.library_moved_to, target + 1, nonLikedItems.size))
                    reorderScope.launch { gridState.animateScrollToItem((target + 1).coerceAtLeast(0)) }
                    return true
                }
                DraggableWrapper(
                    enabled = reordering && nonLikedItems.size > 1,
                    index = index,
                    count = nonLikedItems.size,
                    columns = 1,
                    onMove = onMoveDraft,
                    modifier = Modifier.animateItem(),
                ) {
                    PlaylistListRow(
                        p,
                        showDragHandle = reordering && nonLikedItems.size > 1,
                        onClick = { if (!reordering) onOpenPlaylist(p) },
                        onLongPress = if (!reordering) ({ b, onClosed -> openMenu(p, b, onClosed) }) else null,
                        onPeek = if (!reordering) ({ startPeek(p, it) }) else null,
                        onCancelPeek = menu::cancelPeek,
                        inSeaShuffle = p.id in state.seaLibraryIds,
                        reordering = reordering,
                        cardFocusRequester = cardFocus,
                        moreActionsLabel = moreActionsLabel,
                        reorderStateLabel = positionState,
                        reorderEarlierLabel = if (reordering && caps.canMoveEarlier) moveUpLabel else null,
                        reorderLaterLabel = if (reordering && caps.canMoveLater) moveDownLabel else null,
                        onReorderMove = if (reordering && caps.hasAnyMove) ::moveDraftBy else null,
                    )
                }
            }
        }
        val albums = state.visibleAlbums
        if (albums.isNotEmpty() && !reordering) {
            if (state.filter != LibraryFilter.Albums) {
                item(key = "albumsHeader", span = full) {
                    Text(
                        UiText.Albums(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.label,
                        modifier = Modifier.padding(
                            start = if (grid) 6.dp else 20.dp,
                            top = 8.dp,
                            bottom = if (grid) 0.dp else 4.dp,
                        ),
                    )
                }
            }
            if (grid) {
                itemsIndexed(albums, key = { _, a -> "album:${a.source.name}:${a.id}" }) { _, a ->
                    val asPlaylist = Playlist(a.source, a.id, a.name, a.coverUrl, a.trackCount, a.artistText)
                    Box(Modifier.animateItem()) {
                        PlaylistTile(
                            asPlaylist,
                            onClick = { onOpenAlbum(a.id) },
                            onLongPress = null,
                            customSubtitle = a.artistText.ifBlank { UiText.Album() },
                        )
                    }
                }
            } else {
                itemsIndexed(albums, key = { _, a -> "album:${a.source.name}:${a.id}" }) { _, a ->
                    val asPlaylist = Playlist(a.source, a.id, a.name, a.coverUrl, a.trackCount, a.artistText)
                    Box(Modifier.animateItem()) {
                        PlaylistListRow(
                            asPlaylist,
                            onClick = { onOpenAlbum(a.id) },
                            onLongPress = null,
                            customSubtitle = a.artistText.ifBlank { UiText.Album() },
                        )
                    }
                }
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
    val haptic = LocalHapticFeedback.current
    var dragging by remember { mutableStateOf(false) }
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    val latestIndex by rememberUpdatedState(index)
    val latestCount by rememberUpdatedState(count)
    val latestMove by rememberUpdatedState(onMove)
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
                if (!enabled) Modifier else Modifier.pointerInput(columns) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val stepX = size.width + 12.dp.toPx()
                        val stepY = size.height.coerceAtLeast(1) + if (columns == 1) 0f else 18.dp.toPx()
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
                                haptic.qsTick()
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
    val state = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(selected, filters) {
        val index = filters.indexOf(selected)
        if (index < 0) return@LaunchedEffect
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < info.viewportStartOffset || item.offset + item.size > info.viewportEndOffset) {
            state.animateScrollToItem(index)
        }
    }
    val reduced = rememberReducedMotion()
    val limit = with(LocalDensity.current) { 44.dp.toPx() }
    val scope = rememberCoroutineScope()
    var pull by remember(limit, reduced, filters) { mutableFloatStateOf(0f) }
    val edge = remember(limit, reduced, filters, scope) {
        object : NestedScrollConnection {
            private var rebound: kotlinx.coroutines.Job? = null
            private fun release() {
                if (pull == 0f || rebound?.isActive == true) return
                rebound = scope.launch {
                    androidx.compose.animation.core.animate(pull, 0f, animationSpec = spring(.82f, 480f)) { value, _ ->
                        pull = value
                    }
                }
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
                rebound?.cancel()
                if (pull * available.x >= 0f) return Offset.Zero
                val consumed = available.x.coerceIn(-kotlin.math.abs(pull), kotlin.math.abs(pull))
                pull += consumed
                return Offset(consumed, 0f)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (reduced || source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
                pull = (pull + available.x).coerceIn(-limit * 6, limit * 6)
                return Offset(available.x, 0f)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull == 0f) return Velocity.Zero
                release()
                return Velocity(available.x, 0f)
            }
        }
    }
    LaunchedEffect(state.isScrollInProgress, edge) {
        if (!state.isScrollInProgress) edge.onPreFling(Velocity.Zero)
    }
    LazyRow(modifier.selectableGroup().nestedScroll(edge).graphicsLayer {
        translationX = pull * limit / (2f * limit + kotlin.math.abs(pull))
    }, state = state, overscrollEffect = null, horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(end = 14.dp)) {
        items(filters, key = { it.name }) { f ->
            val on = f == selected
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) .96f else 1f, SurfaceMotion.release, label = "filterPress")
            val fill by animateColorAsState(if (on) Qs.colors.action else Qs.colors.fill, tween(170), label = "filterFill")
            val ink = app.qsmusic.core.designsystem.theme.QsColorContrast.pickReadableOnColor(
                fill.compositeOver(Qs.colors.background))
            Box(Modifier.heightIn(min = 48.dp).qsFocusRing(CircleShape)
                .selectable(on, interactionSource = interaction, indication = null, role = Role.RadioButton) {
                    if (!on) { haptic.qsTick(); onSelect(f) }
                }, contentAlignment = Alignment.Center) {
                Row(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
                    .background(fill, CircleShape).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(f.label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = ink, maxLines = 1)
                }
            }
        }
    }
}

private fun Playlist.subtitle(): String = when {
    isLiked -> UiText.Playlist() + " · " + UiText.SongCount(trackCount)
    subscribed -> UiText.Playlist() + " · " + creator.orEmpty()
    else -> UiText.Playlist() + " · " + UiText.SongCount(trackCount)
}

@Composable
private fun Modifier.pressAndHold(
    onClick: () -> Unit,
    onLongPress: ((Rect, () -> Unit) -> Unit)?,
    onPeek: ((Rect) -> Unit)? = null,
    onCancelPeek: (() -> Unit)? = null,
    interactive: Boolean = true,
    reordering: Boolean = false,
    focusRequester: FocusRequester? = null,
    moreActionsLabel: String? = null,
    reorderStateLabel: String? = null,
    reorderEarlierLabel: String? = null,
    reorderLaterLabel: String? = null,
    onReorderMove: ((Int) -> Boolean)? = null,
    onBoundsChanged: ((Rect) -> Unit)? = null,
): Modifier {
    if (!interactive) return this
    val latestClick by rememberUpdatedState(onClick)
    val latestLong by rememberUpdatedState(onLongPress)
    val haptic = LocalHapticFeedback.current
    val reduceMotion = rememberReducedMotion()
    val latestPeek by rememberUpdatedState(onPeek)
    val latestCancel by rememberUpdatedState(onCancelPeek)
    val latestMove by rememberUpdatedState(onReorderMove)
    val scope = rememberCoroutineScope()
    val ownFocus = focusRequester ?: remember { FocusRequester() }
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, SurfaceMotion.release, label = "tilePress")
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val restoreFocus: () -> Unit = { runCatching { ownFocus.requestFocus() } }
    return this
        .onGloballyPositioned {
            bounds = it.boundsInRoot()
            onBoundsChanged?.invoke(bounds)
        }
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .qsFocusRing(RoundedCornerShape(10.dp))
        .focusRequester(ownFocus)
        .onKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyUp) return@onKeyEvent false
            if (reordering) {
                when (ev.key) {
                    Key.DirectionLeft, Key.DirectionUp -> latestMove?.invoke(-1) == true
                    Key.DirectionRight, Key.DirectionDown -> latestMove?.invoke(+1) == true
                    else -> false
                }
            } else {
                when {
                    ev.key == Key.Enter || ev.key == Key.NumPadEnter || ev.key == Key.Spacebar || ev.key == Key.DirectionCenter -> {
                        latestClick()
                        true
                    }
                    (ev.key == Key.Menu || (ev.key == Key.F10 && ev.isShiftPressed)) && latestLong != null -> {
                        latestLong?.invoke(bounds, restoreFocus)
                        true
                    }
                    else -> false
                }
            }
        }
        .focusable()
        .semantics(mergeDescendants = true) {
            if (reordering) {
                reorderStateLabel?.let { stateDescription = it }
                val actions = buildList {
                    if (reorderEarlierLabel != null && latestMove != null) {
                        add(CustomAccessibilityAction(reorderEarlierLabel) { latestMove?.invoke(-1) == true })
                    }
                    if (reorderLaterLabel != null && latestMove != null) {
                        add(CustomAccessibilityAction(reorderLaterLabel) { latestMove?.invoke(+1) == true })
                    }
                }
                if (actions.isNotEmpty()) customActions = actions
            } else {
                role = Role.Button
                onClick {
                    latestClick()
                    true
                }
                if (latestLong != null && moreActionsLabel != null) {
                    customActions = listOf(
                        CustomAccessibilityAction(moreActionsLabel) {
                            latestLong?.invoke(bounds, restoreFocus)
                            true
                        },
                    )
                }
            }
        }
        .then(
            if (reordering) Modifier else Modifier.pointerInput(onPeek != null, onLongPress != null, reduceMotion) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var committed = false
                    var moved = false
                    var peeking = false
                    val startPos = down.position
                    val slop = viewConfiguration.touchSlop
                    val holdMillis = viewConfiguration.longPressTimeoutMillis
                    val holdJob = if (latestPeek != null && latestLong != null) scope.launch {
                        kotlinx.coroutines.delay(minOf(75L, holdMillis))
                        if (!moved && !committed && !reduceMotion) {
                            peeking = true
                            pressed = false
                            latestPeek?.invoke(bounds)
                        }
                        kotlinx.coroutines.delay((holdMillis - 75L).coerceAtLeast(0L))
                        if (!moved && !committed) {
                            committed = true
                            haptic.qsCommit()
                            latestLong?.invoke(bounds, restoreFocus)
                        }
                    } else null
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed && !committed) break
                            // Hand multi-touch and scrolling back to the parent before confirming.
                            if (!committed && event.changes.any { it.id != down.id && it.pressed }) break
                            if (!change.pressed) {
                                if (!moved && !committed) {
                                    holdJob?.cancel()
                                    if (peeking) {
                                        peeking = false
                                        latestCancel?.invoke()
                                    }
                                    latestClick()
                                }
                                break
                            }
                            if ((change.position - startPos).getDistance() > slop) {
                                moved = true
                                holdJob?.cancel()
                                break
                            }
                            if (committed) change.consume()
                        }
                    } finally {
                        pressed = false
                        if (!committed) {
                            holdJob?.cancel()
                            if (peeking) latestCancel?.invoke()
                        }
                    }
                }
            },
        )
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
            Source.Bilibili -> listOf(Color(0xFFC2185B), Color(0xFFFB7299), Color(0xFFFFB2C8))
    Source.Qishui -> listOf(Color(0xFF009E73), Color(0xFF00E5A0), Color(0xFF7FFFD4))
            Source.Local -> listOf(Color(0xFF455A64), Color(0xFF607D8B), Color(0xFF90A4AE))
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
private fun LibraryEntry(icon: Int, title: String, action: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Qs.colors.surfaceAlt)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = action)
            .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = Qs.colors.action, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label)
    }
}

@Composable
private fun PlaylistTile(
    p: Playlist,
    onClick: () -> Unit,
    onLongPress: ((Rect, () -> Unit) -> Unit)?,
    onPeek: ((Rect) -> Unit)? = null,
    onCancelPeek: (() -> Unit)? = null,
    local: Boolean = false,
    inSeaShuffle: Boolean = false,
    customSubtitle: String? = null,
    archiveIcon: Boolean = false,
    interactive: Boolean = true,
    reordering: Boolean = false,
    cardFocusRequester: FocusRequester? = null,
    moreActionsLabel: String? = null,
    reorderStateLabel: String? = null,
    reorderEarlierLabel: String? = null,
    reorderLaterLabel: String? = null,
    onReorderMove: ((Int) -> Boolean)? = null,
) {
    Column(
        Modifier.pressAndHold(
            onClick = onClick,
            onLongPress = onLongPress,
            onPeek = onPeek,
            onCancelPeek = onCancelPeek,
            interactive = interactive,
            reordering = reordering,
            focusRequester = cardFocusRequester,
            moreActionsLabel = moreActionsLabel,
            reorderStateLabel = reorderStateLabel,
            reorderEarlierLabel = reorderEarlierLabel,
            reorderLaterLabel = reorderLaterLabel,
            onReorderMove = onReorderMove,
        ),
    ) {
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
    onLongPress: ((Rect, () -> Unit) -> Unit)?,
    onPeek: ((Rect) -> Unit)? = null,
    onCancelPeek: (() -> Unit)? = null,
    local: Boolean = false,
    inSeaShuffle: Boolean = false,
    customSubtitle: String? = null,
    archiveIcon: Boolean = false,
    interactive: Boolean = true,
    reordering: Boolean = false,
    cardFocusRequester: FocusRequester? = null,
    moreActionsLabel: String? = null,
    reorderStateLabel: String? = null,
    reorderEarlierLabel: String? = null,
    reorderLaterLabel: String? = null,
    onReorderMove: ((Int) -> Boolean)? = null,
) {
    var rowBounds by remember { mutableStateOf(Rect.Zero) }
    val moreFocus = remember { FocusRequester() }
    val moreForLabel = if (interactive && onLongPress != null) stringResource(LibR.string.library_more_actions_for, p.name) else null
    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { rowBounds = it.boundsInRoot() }
            .padding(start = if (interactive) 20.dp else 8.dp, end = if (!interactive || onLongPress != null || showDragHandle) 8.dp else 20.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .pressAndHold(
                    onClick = onClick,
                    onLongPress = onLongPress?.let { open -> { _, restore -> open(rowBounds, restore) } },
                    onPeek = onPeek?.let { peek -> { _ -> peek(rowBounds) } },
                    onCancelPeek = onCancelPeek,
                    interactive = interactive,
                    reordering = reordering,
                    focusRequester = cardFocusRequester,
                    moreActionsLabel = moreActionsLabel,
                    reorderStateLabel = reorderStateLabel,
                    reorderEarlierLabel = reorderEarlierLabel,
                    reorderLaterLabel = reorderLaterLabel,
                    onReorderMove = onReorderMove,
                ),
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
        }
        if (showDragHandle) {
            if (reorderEarlierLabel != null && onReorderMove != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .qsFocusRing(CircleShape)
                        .clickable(role = Role.Button) { onReorderMove(-1) }
                        .semantics { contentDescription = reorderEarlierLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_arrow_up), null, tint = Qs.colors.secondaryLabel, modifier = Modifier.size(18.dp))
                }
            }
            if (reorderLaterLabel != null && onReorderMove != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .qsFocusRing(CircleShape)
                        .clickable(role = Role.Button) { onReorderMove(+1) }
                        .semantics { contentDescription = reorderLaterLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_chevron_down), null, tint = Qs.colors.secondaryLabel, modifier = Modifier.size(18.dp))
                }
            }
            Icon(painterResource(R.drawable.ic_drag), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.padding(horizontal = 8.dp).size(20.dp))
        } else {
            if (inSeaShuffle) {
                Icon(painterResource(R.drawable.ic_shuffle), null, tint = Qs.colors.action, modifier = Modifier.padding(end = 4.dp).size(16.dp))
            }
            if (interactive && onLongPress != null && moreForLabel != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .qsFocusRing(CircleShape)
                        .focusRequester(moreFocus)
                        .clickable(role = Role.Button) {
                            onLongPress(rowBounds) { runCatching { moreFocus.requestFocus() } }
                        }
                        .semantics { contentDescription = moreForLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_more), null, tint = Qs.colors.secondaryLabel, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun CreatePlaylistSheet(
    availableSources: List<Source>,
    onDismiss: () -> Unit,
    onConfirm: (Source, String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var source by remember(availableSources) { mutableStateOf(availableSources.firstOrNull() ?: Source.Local) }
    var menuOpen by remember { mutableStateOf(false) }
    val chevronRot by animateFloatAsState(
        targetValue = if (menuOpen) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f),
        label = "createPlaylistChevron",
    )
    fun sourceDisplayName(s: Source): String = if (s == Source.Local) UiText.LocalPlaylists() else s.label
    app.qsmusic.core.designsystem.component.QsGlasmioSheet(
        title = UiText.NewPlaylist(),
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(Qs.colors.fill)
                    .clickable { menuOpen = !menuOpen }
                    .padding(horizontal = 18.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlatformLogo(source, size = 16.dp, color = Qs.colors.label)
                Spacer(Modifier.width(10.dp))
                Text(
                    sourceDisplayName(source),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = Qs.colors.label,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    tint = Qs.colors.secondaryLabel,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronRot },
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = menuOpen,
                enter = androidx.compose.animation.fadeIn(tween(180)) + androidx.compose.animation.expandVertically(spring(dampingRatio = 0.84f, stiffness = 440f)),
                exit = androidx.compose.animation.fadeOut(tween(130)) + androidx.compose.animation.shrinkVertically(spring(dampingRatio = 0.96f, stiffness = 520f)),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Qs.colors.fill.copy(alpha = 0.72f))
                        .border(0.5.dp, Qs.colors.separator.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
                ) {
                    availableSources.forEachIndexed { idx, s ->
                        if (idx > 0) {
                            androidx.compose.material3.HorizontalDivider(
                                thickness = 0.5.dp,
                                color = Qs.colors.separator.copy(alpha = 0.45f),
                                modifier = Modifier.padding(start = 42.dp),
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    source = s
                                    menuOpen = false
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlatformLogo(s, size = 16.dp, color = Qs.colors.label)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                sourceDisplayName(s),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (s == source) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = Qs.colors.label,
                                modifier = Modifier.weight(1f),
                            )
                            if (s == source) {
                                Icon(painterResource(R.drawable.ic_check), null, tint = Qs.colors.action, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(Qs.colors.fill)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                if (text.isEmpty()) {
                    Text(UiText.PlaylistName(), color = Qs.colors.secondaryLabel, style = MaterialTheme.typography.bodyLarge)
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(40) },
                    singleLine = true,
                    visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
                    cursorBrush = SolidColor(Qs.colors.action),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Qs.colors.fill)
                        .clickable(onClick = app.qsmusic.core.designsystem.component.LocalSheetClose.current),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(UiText.Cancel(), color = Qs.colors.label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                }
                val canSave = text.isNotBlank()
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canSave) Qs.colors.action else Qs.colors.action.copy(alpha = 0.35f))
                        .clickable(enabled = canSave) { onConfirm(source, text) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(UiText.Create(), color = Qs.colors.onAction, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

@Composable
private fun PlaylistEditSheet(
    playlist: Playlist,
    sourceBounds: Rect?,
    onDismiss: () -> Unit,
    onPickCover: () -> Unit,
    onRestoreStyle: (() -> Unit)?,
    onSaveName: (String) -> Unit,
) {
    var name by rememberSaveable(playlist.id, playlist.name) { mutableStateOf(playlist.name) }
    val reduce = rememberReducedMotion()
    val validSource = sourceBounds?.takeIf { !reduce && it.width > 1f && it.height > 1f }
    val hostView = androidx.compose.ui.platform.LocalView.current
    val sourceOnScreen = remember(validSource, hostView) {
        if (validSource == null) null else {
            val loc = IntArray(2)
            hostView.getLocationOnScreen(loc)
            val s = minOf(validSource.width, validSource.height)
            Rect(
                validSource.left + loc[0],
                validSource.top + loc[1],
                validSource.left + loc[0] + s,
                validSource.top + loc[1] + s,
            )
        }
    }
    var targetOnScreen by remember(playlist.id) { mutableStateOf<Rect?>(null) }
    val latestTarget by rememberUpdatedState(targetOnScreen)
    val hasTarget = targetOnScreen != null
    val fly = remember(playlist.id) { Animatable(if (sourceOnScreen != null) 0f else 1f) }
    var flyDone by remember(playlist.id) { mutableStateOf(sourceOnScreen == null) }

    LaunchedEffect(playlist.id, hasTarget) {
        if (!flyDone && hasTarget && sourceOnScreen != null) {
            try {
                fly.animateTo(1f, SurfaceMotion.present)
            } finally {
                fly.snapTo(1f)
                flyDone = true
            }
        }
    }
    val flying = !flyDone && sourceOnScreen != null && latestTarget != null && fly.value < 0.995f
    val density = LocalDensity.current

    app.qsmusic.core.designsystem.component.QsGlasmioSheet(
        title = UiText.EditPlaylist(),
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier
                    .size(136.dp)
                    .onGloballyPositioned { coords ->
                        val sz = coords.size
                        if (sz.width > 1 && sz.height > 1) {
                            val topLeft = coords.localToScreen(Offset.Zero)
                            targetOnScreen = Rect(topLeft.x, topLeft.y, topLeft.x + sz.width, topLeft.y + sz.height)
                        }
                    }
                    .graphicsLayer { alpha = if (flying) 0f else 1f }
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onPickCover),
                contentAlignment = Alignment.Center,
            ) {
                PlaylistCover(playlist, Modifier.fillMaxSize(), corner = 18.dp)
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_palette), null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Text(UiText.ChangeCover(), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(Qs.colors.fill)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                if (name.isEmpty()) {
                    Text(UiText.PlaylistName(), color = Qs.colors.secondaryLabel, style = MaterialTheme.typography.bodyLarge)
                }
                BasicTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
                    cursorBrush = SolidColor(Qs.colors.action),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (onRestoreStyle != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Qs.colors.fill.copy(alpha = 0.72f))
                        .clickable(onClick = onRestoreStyle)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_repeat), null, tint = Qs.colors.secondaryLabel, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(UiText.RestorePlaylist(), color = Qs.colors.label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Qs.colors.fill)
                        .clickable(onClick = app.qsmusic.core.designsystem.component.LocalSheetClose.current),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(UiText.Cancel(), color = Qs.colors.label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                }
                val canSave = name.isNotBlank()
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canSave) Qs.colors.action else Qs.colors.action.copy(alpha = 0.35f))
                        .clickable(enabled = canSave) {
                            if (name.trim() != playlist.name) onSaveName(name) else onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(UiText.Save(), color = Qs.colors.onAction, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }

        if (flying) {
            val from = sourceOnScreen
            val to = latestTarget
            if (from != null && to != null) {
                val p = fly.value.coerceIn(0f, 1f)
                val curL = from.left + (to.left - from.left) * p
                val curT = from.top + (to.top - from.top) * p
                val curW = from.width + (to.width - from.width) * p
                val curH = from.height + (to.height - from.height) * p
                val curCorner = (8f + 10f * p).dp
                var popupOrigin by remember { mutableStateOf(Offset.Zero) }
                androidx.compose.ui.window.Popup(
                    properties = androidx.compose.ui.window.PopupProperties(focusable = false, clippingEnabled = false),
                ) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides density) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { popupOrigin = it.localToScreen(Offset.Zero) },
                        ) {
                            Box(
                                Modifier
                                    .offset {
                                        IntOffset(
                                            (curL - popupOrigin.x).roundToInt(),
                                            (curT - popupOrigin.y).roundToInt(),
                                        )
                                    }
                                    .size(with(density) { curW.toDp() }, with(density) { curH.toDp() })
                                    .shadow((12f * (1f - p) + 4f).dp, RoundedCornerShape(curCorner), clip = false),
                            ) {
                                PlaylistCover(playlist, Modifier.fillMaxSize(), corner = curCorner)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistScreen(
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    dark: Boolean = true,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playlist = state.playlist
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 700 } }
    val searchExpanded = state.filterDraft.expanded
    val searchQuery = state.filterDraft.query
    var editing by rememberSaveable(state.filterDraft.playlistId) { mutableStateOf(false) }
    var headerCoverBounds by remember { mutableStateOf<Rect?>(null) }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.setPlaylistCover(uri)
    }

    OnScrollToTop { listState.animateScrollToItem(0) }
    val trackActions = app.qsmusic.core.designsystem.component.LocalTrackActions.current
    val sheet = app.qsmusic.core.designsystem.component.LocalSheet.current
    val toastContext = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current
    val editLabel = stringResource(LibR.string.library_action_edit)
    val removeLabel = stringResource(LibR.string.library_action_remove)
    val openPlaylistSettings: () -> Unit = {
        toastContext.openPermissionSettings()
    }
    LaunchedEffect(state.message) {
        state.message?.let { app.qsmusic.core.model.PhoneNotices.show(it, app.qsmusic.core.model.PhoneNotices.Kind.Playlist); viewModel.messageShown() }
    }

    val palette = rememberTintPalette(if (playlist?.isLiked == true) null else playlist?.coverUrl)
    val seed = when {
        playlist?.isLiked == true && playlist.source == Source.Netease -> Color(0xFF5A1120)
        playlist?.isLiked == true && playlist.source == Source.Spotify -> Color(0xFF0E4424)
        playlist?.isLiked == true && playlist.source == Source.QQ -> Color(0xFF0E4A2D)
        playlist?.isLiked == true && playlist.source == Source.AppleMusic -> Color(0xFF5A0F24)
        playlist?.isLiked == true && playlist.source == Source.YouTube -> Color(0xFF520810)
        playlist?.isLiked == true && playlist.source == Source.Kugou -> Color(0xFF0A2E5C)
        else -> lerp(palette.background, Color.Black, 0.35f)
    }
    val baseTint = if (dark) seed else lerp(Color.White, palette.background, .14f)
    val bottomDark = if (dark) lerp(baseTint, Color.Black, .72f) else lerp(Color.White, seed, .035f)
    val ink = if (dark) Color.White else Color(0xFF17171A)

    val allTracks = state.tracks
    val filteredTracks = remember(allTracks, searchQuery) {
        filterPlaylistTracks(allTracks, searchQuery)
    }
    val contentState = remember(allTracks, filteredTracks, searchQuery, state.errorDetail, state.refreshErrorDetail) {
        evaluatePlaylistContentState(allTracks, filteredTracks, searchQuery, state.errorDetail, state.refreshErrorDetail)
    }
    fun captureVisibleTrackAnchor(): Pair<String?, Int> {
        val visibleTrack = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            val k = info.key as? String ?: return@firstOrNull false
            k != "header" && k != "footer" && !k.startsWith("playlist")
        }
        val trackKey = (visibleTrack?.key as? String)?.substringBeforeLast(':')
        val trackOffset = if (visibleTrack != null) (-visibleTrack.offset).coerceAtLeast(0) else 0
        return trackKey to trackOffset
    }
    fun clearPlaylistFilter(keepExpanded: Boolean) {
        viewModel.clearFilter(keepExpanded = keepExpanded)
    }
    val pendingRestore = state.filterDraft.pendingRestore
    LaunchedEffect(
        state.filterDraft.playlistId,
        pendingRestore?.token,
        searchQuery.isBlank(),
        contentState is PlaylistContentState.Ready,
        allTracks?.size,
    ) {
        val req = pendingRestore ?: return@LaunchedEffect
        if (searchQuery.isNotBlank() || contentState !is PlaylistContentState.Ready) return@LaunchedEffect
        val tracks = allTracks.orEmpty()
        val hasBanner = contentState.refreshError != null
        val expectedItems = 1 + (if (hasBanner) 1 else 0) + tracks.size
        androidx.compose.runtime.snapshotFlow { listState.layoutInfo.totalItemsCount }
            .first { it >= expectedItems }
        val (targetIndex, targetOffset) = resolvePlaylistScrollAnchor(
            anchor = req.anchor,
            tracks = tracks,
            hasHeader = true,
            hasRefreshBanner = hasBanner,
        )
        androidx.compose.runtime.withFrameNanos { }
        listState.scrollToItem(targetIndex, targetOffset)
        androidx.compose.runtime.withFrameNanos { }
        if (listState.firstVisibleItemIndex != targetIndex || listState.firstVisibleItemScrollOffset != targetOffset) {
            listState.scrollToItem(targetIndex, targetOffset)
        }
        viewModel.consumePendingRestore(req.token)
    }
    androidx.activity.compose.BackHandler(enabled = searchExpanded) {
        clearPlaylistFilter(keepExpanded = false)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val searchMaxWidth = (maxWidth - 86.dp).coerceAtLeast(160.dp)
        GlassPage(
            onBack = onBack,
            contentPadding = contentPadding,
            title = if (searchExpanded) null else playlist?.name,
            titleVisible = scrolled && !searchExpanded,
            background = baseTint,
            backTint = ink,
            titleColor = ink,
            actions = { backdrop ->
                androidx.compose.animation.AnimatedContent(
                    targetState = searchExpanded,
                    transitionSpec = {
                        (androidx.compose.animation.fadeIn(tween(220)) + androidx.compose.animation.scaleIn(
                            initialScale = 0.90f,
                            animationSpec = spring(dampingRatio = 0.80f, stiffness = 440f),
                        )) togetherWith (androidx.compose.animation.fadeOut(tween(140)) + androidx.compose.animation.scaleOut(
                            targetScale = 0.92f,
                            animationSpec = tween(140),
                        ))
                    },
                    contentAlignment = Alignment.CenterEnd,
                    label = "playlistTopActions",
                ) { expanded ->
                    if (expanded) {
                        ExpandableGlassSearch(
                            backdrop = backdrop,
                            expanded = true,
                            query = searchQuery,
                            onQueryChange = { q ->
                                if (q.isEmpty() && searchQuery.isNotEmpty()) {
                                    clearPlaylistFilter(keepExpanded = true)
                                } else {
                                    val (trackKey, trackOffset) = captureVisibleTrackAnchor()
                                    viewModel.updateFilterQuery(
                                        q,
                                        listState.firstVisibleItemIndex,
                                        listState.firstVisibleItemScrollOffset,
                                        trackKey,
                                        trackOffset,
                                    )
                                }
                            },
                            onExpandedChange = { open ->
                                if (open) {
                                    val (trackKey, trackOffset) = captureVisibleTrackAnchor()
                                    viewModel.beginFilterSearch(
                                        listState.firstVisibleItemIndex,
                                        listState.firstVisibleItemScrollOffset,
                                        trackKey,
                                        trackOffset,
                                    )
                                } else {
                                    clearPlaylistFilter(keepExpanded = false)
                                }
                            },
                            maxWidth = searchMaxWidth,
                            placeholder = UiText.SearchInPlaylist(),
                            tint = ink,
                        )
                    } else {
                        app.qsmusic.core.designsystem.component.GlassActionCapsule(
                            backdrop = backdrop,
                            actions = listOf(
                                app.qsmusic.core.designsystem.component.GlassAction(R.drawable.ic_search, UiText.SearchInPlaylist(), onClick = {
                                    val (trackKey, trackOffset) = captureVisibleTrackAnchor()
                                    viewModel.beginFilterSearch(
                                        listState.firstVisibleItemIndex,
                                        listState.firstVisibleItemScrollOffset,
                                        trackKey,
                                        trackOffset,
                                    )
                                }),
                                app.qsmusic.core.designsystem.component.GlassAction(
                                    R.drawable.ic_select,
                                    UiText.SelectSongs(),
                                    menu = {
                                        buildList {
                                            if (viewModel.canAddToLibrary()) add(app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.AddToLibrary(), R.drawable.ic_plus) { viewModel.addToLibrary() })
                                            if (viewModel.canEditStyle()) {
                                                add(app.qsmusic.core.designsystem.component.MorphMenuItem(editLabel, R.drawable.ic_edit) { editing = true })
                                            }
                                            if (trackActions != null) addAll(app.qsmusic.core.designsystem.component.batchMenuItems(trackActions, sheet, playlist?.name.orEmpty(), allTracks.orEmpty()))
                                            if (viewModel.canRemovePlaylist()) add(app.qsmusic.core.designsystem.component.MorphMenuItem(removeLabel, R.drawable.ic_trash, destructive = true) { viewModel.removePlaylist(onBack) })
                                        }
                                    },
                                ),
                            ),
                            tint = ink,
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
                            Box(
                                Modifier
                                    .animateItem()
                                    .onGloballyPositioned { coords ->
                                        val b = coords.boundsInRoot()
                                        if (b.width > 1f) {
                                            val coverSide = with(density) { 250.dp.toPx() }.coerceAtMost(b.width)
                                            val left = b.center.x - coverSide / 2f
                                            val top = b.top + with(density) { 12.dp.toPx() }
                                            headerCoverBounds = Rect(left, top, left + coverSide, top + coverSide)
                                        }
                                    },
                            ) {
                                CollectionHeader(
                                    coverUrl = if (playlist?.isLiked == true) null else playlist?.coverUrl,
                                    title = playlist?.name.orEmpty(),
                                    subtitle = playlist?.creator,
                                    meta = UiText.Playlist(),
                                    description = playlist?.description,
                                    playEnabled = allTracks?.isNotEmpty() == true,
                                    onDark = dark,
                                    coverContent = if (playlist?.isLiked == true) {
                                        { PlaylistCover(playlist, Modifier.size(250.dp), corner = 10.dp) }
                                    } else if (!dark) {
                                        // An opaque paper layer keeps the cover shadow out of translucent placeholders.
                                        { app.qsmusic.core.designsystem.component.Artwork(playlist?.coverUrl, 250.dp,
                                            Modifier.sharedCover(playlist?.coverUrl).background(baseTint, RoundedCornerShape(10.dp)), corner = 10.dp) }
                                    } else null,
                                    onPlay = { viewModel.play(0) },
                                    onShuffle = viewModel::shuffle,
                                )
                            }
                        }
                    }
                    when (contentState) {
                        is PlaylistContentState.InitialFailed -> item(key = "playlistError") {
                            val isPerm = contentState.detail.kind == FailureKind.PermissionRequired
                            RecoveryFullState(
                                title = localizedFailureTitle(contentState.detail.kind),
                                message = if (isPerm) stringResource(LibR.string.library_local_perm_settings_subtitle) else null,
                                showBrokenWave = !isPerm,
                                primaryAction = RecoveryActionSpec(
                                    label = stringResource(if (isPerm) R.string.recovery_open_settings else R.string.recovery_retry),
                                    onClick = if (isPerm) openPlaylistSettings else viewModel::retry,
                                    primary = true,
                                ),
                                diagnostics = listOf(contentState.detail),
                                onDark = dark,
                            )
                        }
                        PlaylistContentState.Loading -> item(key = "playlistLoading") { Loading() }
                        PlaylistContentState.TrueEmpty -> item(key = "playlistTrueEmpty") {
                            RecoveryFullState(
                                title = stringResource(LibR.string.library_playlist_empty_title),
                                showBrokenWave = false,
                                onDark = dark,
                                announceLive = false,
                            )
                        }
                        is PlaylistContentState.FilterEmpty -> item(key = "playlistFilterEmpty") {
                            RecoveryFullState(
                                title = stringResource(LibR.string.library_playlist_filter_empty_title),
                                message = pluralStringResource(
                                    LibR.plurals.library_playlist_filter_empty_count,
                                    contentState.totalCount,
                                    contentState.totalCount,
                                ),
                                showBrokenWave = false,
                                primaryAction = RecoveryActionSpec(
                                    label = stringResource(R.string.recovery_clear_filter),
                                    onClick = { clearPlaylistFilter(keepExpanded = true) },
                                    primary = true,
                                ),
                                onDark = dark,
                            )
                        }
                        is PlaylistContentState.Ready -> {
                            contentState.refreshError?.let { refreshErr ->
                                item(key = "playlistRefreshError") {
                                    RecoveryInlineBanner(
                                        title = localizedFailureTitle(refreshErr.kind),
                                        subtitle = stringResource(LibR.string.library_playlist_refresh_failed),
                                        action = RecoveryActionSpec(
                                            label = stringResource(R.string.recovery_retry),
                                            onClick = viewModel::retry,
                                        ),
                                        diagnostics = listOf(refreshErr),
                                        onDark = dark,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                    )
                                }
                            }
                            val tracksToShow = filteredTracks.orEmpty()
                            itemsIndexed(tracksToShow, key = { index, t -> "${t.key}:$index" }) { index, track ->
                                LaunchedEffect(track) { viewModel.resolve(track) }
                                TrackRow(
                                    track = track,
                                    isCurrent = track.key == state.currentKey,
                                    onDark = dark,
                                    modifier = Modifier.animateItem(),
                                    onClick = { viewModel.play(tracksToShow, index) },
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
                                                add(app.qsmusic.core.designsystem.component.MorphMenuItem(removeLabel, R.drawable.ic_trash, destructive = true) { viewModel.removeTrack(track) })
                                            }
                                        }
                                    },
                                )
                            }
                            item(key = "footer") { CollectionFooter(listOf(songsSummary(tracksToShow)), onDark = dark) }
                        }
                    }
                }
            }
        }
    }
    if (editing && playlist != null) {
        PlaylistEditSheet(
            playlist = playlist,
            sourceBounds = headerCoverBounds,
            onDismiss = { editing = false },
            onPickCover = { pickCover.launch("image/*") },
            onRestoreStyle = if (viewModel.canRestorePlatformStyle()) ({ viewModel.restorePlatformStyle() }) else null,
            onSaveName = { name ->
                viewModel.renamePlaylist(name)
                editing = false
            },
        )
    }
}
internal const val LOCAL_RECENT_ID = "local:recent"
internal const val LOCAL_DAILY_ARCHIVE_ID = "local:daily_archive"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
