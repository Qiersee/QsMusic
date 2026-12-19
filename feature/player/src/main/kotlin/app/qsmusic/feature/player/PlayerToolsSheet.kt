package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.LocalSheet
import app.qsmusic.core.designsystem.component.LocalTrackActions
import app.qsmusic.core.designsystem.component.MorphAnchor
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.pickDuration
import app.qsmusic.core.designsystem.component.rememberMorphAnchor
import app.qsmusic.core.designsystem.component.rememberTintPalette
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun PlayerToolsSheet(
    visible: Boolean,
    backdrop: Backdrop,
    track: Track?,
    lyrics: Lyrics?,
    settings: AppSettings,
    sleepTimer: Int?,
    currentLyricProvider: LyricsRepository.LyricProvider,
    player: PlayerViewModel,
    onDismiss: () -> Unit,
    onOpenManualLyrics: () -> Unit,
) {
    val anim = remember { Animatable(0f) }
    val dragOffset = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(visible) {
        if (visible) {
            dragOffset.snapTo(0f)
            shown = true
            anim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 380f))
        } else if (shown) {
            anim.animateTo(0f, spring(dampingRatio = 0.96f, stiffness = 540f))
            dragOffset.snapTo(0f)
            shown = false
        }
    }
    if (!shown) return
    BackHandler(enabled = visible) { onDismiss() }

    val context = LocalContext.current
    val sheetHost = LocalSheet.current
    val trackActions = LocalTrackActions.current
    val density = LocalDensity.current
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val dismissThresholdPx = with(density) { 100.dp.toPx() }

    val palette = rememberTintPalette(track?.coverUrl)
    val baseTint = lerp(palette.background, Color(0xFF121216), 0.36f)
    val isLightSurface = baseTint.luminance() > 0.56f
    val onSurface = if (isLightSurface) Color(0xFF141418) else Color.White
    val onSurfaceMuted = onSurface.copy(alpha = 0.62f)
    val groupBg = onSurface.copy(alpha = if (isLightSurface) 0.065f else 0.085f)
    val hairline = onSurface.copy(alpha = if (isLightSurface) 0.09f else 0.10f)
    val borderTint = onSurface.copy(alpha = 0.05f)

    val cacheProgress by player.cacheProgress.collectAsStateWithLifecycle()
    val cacheVersion by player.cacheVersion.collectAsStateWithLifecycle()
    val offsets by player.lyricOffsets.collectAsStateWithLifecycle()
    val lyricOffsetMs = track?.let { offsets[it.key] } ?: 0L

    val sourceAnchor = rememberMorphAnchor()
    val pinAnchor = rememberMorphAnchor()
    val timerAnchor = rememberMorphAnchor()
    val lyricSourceAnchor = rememberMorphAnchor()
    val lyricOffsetAnchor = rememberMorphAnchor()
    val downloadAnchor = rememberMorphAnchor()

    val scrollState = rememberScrollState()
    val nestedDismiss = remember(scrollState, dismissThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (dragOffset.value > 0f && available.y < 0f) {
                    val consumed = available.y.coerceAtLeast(-dragOffset.value)
                    scope.launch { dragOffset.snapTo((dragOffset.value + consumed).coerceAtLeast(0f)) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && scrollState.value == 0) {
                    scope.launch { dragOffset.snapTo((dragOffset.value + available.y).coerceAtLeast(0f)) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffset.value > 0f) {
                    if (dragOffset.value > dismissThresholdPx || available.y > 900f) {
                        onDismiss()
                    } else {
                        dragOffset.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f))
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.38f * anim.value))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dragOffset.value > dismissThresholdPx) onDismiss()
                            else scope.launch { dragOffset.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f)) }
                        },
                        onDragCancel = {
                            scope.launch { dragOffset.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f)) }
                        },
                    ) { _, dy ->
                        scope.launch { dragOffset.snapTo((dragOffset.value + dy).coerceAtLeast(0f)) }
                    }
                },
        )

        val slidePx = with(density) { 460.dp.toPx() }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = screenH * 0.80f)
                .offset { IntOffset(0, (((1f - anim.value) * slidePx) + dragOffset.value).roundToInt().coerceAtLeast(0)) }
                .graphicsLayer { alpha = anim.value.coerceIn(0f, 1f) }
                .drawBackdrop(
                    backdrop = app.qsmusic.core.designsystem.component.rememberFrostedBackdrop(backdrop),
                    shape = { shape },
                    effects = {
                        vibrancy()
                        blur(36.dp.toPx())
                    },
                    highlight = { Highlight.Default.copy(alpha = 0.14f) },
                    onDrawSurface = {
                        drawRect(baseTint.copy(alpha = 0.86f))
                    },
                )
                .clip(shape)
                .border(0.5.dp, borderTint, shape)
                .nestedScroll(nestedDismiss)
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffset.value > dismissThresholdPx) onDismiss()
                                else scope.launch { dragOffset.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f)) }
                            },
                            onDragCancel = {
                                scope.launch { dragOffset.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f)) }
                            },
                        ) { _, dy ->
                            scope.launch { dragOffset.snapTo((dragOffset.value + dy).coerceAtLeast(0f)) }
                        }
                    },
            ) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(onSurface.copy(alpha = 0.26f)),
                )

                if (track != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(track.coverUrl, size = 40.dp, corner = 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                track.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                PlatformLogo(track.source, size = 12.dp, color = onSurfaceMuted)
                                Text(
                                    track.artistText,
                                    fontSize = 12.sp,
                                    color = onSurfaceMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = hairline)
                } else {
                    Spacer(Modifier.height(12.dp))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetGroup(groupBg) {
                    var needsDivider = false

                    if (player.hasMoreBiliParts()) {
                        ToolsRow(
                            icon = R.drawable.ic_next,
                            title = "跳过本视频剩余分 P",
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                            showChevron = false,
                        ) {
                            player.skipRemainingBiliParts()
                            onDismiss()
                        }
                        needsDivider = true
                    }

                    val otherSources = remember(track?.source, settings) {
                        track?.let { t ->
                            player.otherSourcesOf(t.source)
                                .filter { settings.isFeatureEnabled(it, PlatformFeature.Playback) }
                        }.orEmpty()
                    }
                    if (track != null && otherSources.isNotEmpty()) {
                        if (needsDivider) SheetInsetDivider(hairline)
                        ToolsRow(
                            icon = R.drawable.ic_music_note,
                            title = UiText.SwitchSource(),
                            value = track.source.label,
                            anchor = sourceAnchor,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            sourceAnchor.open(
                                otherSources.map { target ->
                                    MorphMenuItem(target.label) {
                                        player.switchSource(track, target)
                                        onDismiss()
                                    }
                                },
                                width = 200.dp,
                                bare = true,
                            ) { AnchorValueGhost(track.source.label, onSurfaceMuted) }
                        }
                        needsDivider = true
                    }

                    val pinnable = player.pinnableSources()
                    if (pinnable.size > 1) {
                        if (needsDivider) SheetInsetDivider(hairline)
                        val pinVal = if (settings.pinnedSources.isEmpty()) "未固定" else "${settings.pinnedSources.size} 个平台"
                        ToolsRow(
                            icon = R.drawable.ic_reorder,
                            title = UiText.PinSources(),
                            value = pinVal,
                            anchor = pinAnchor,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            pinAnchor.open(
                                listOf(
                                    MorphMenuItem(UiText.UnpinAll(), keepOpen = true, trailing = { ToolsPinCheck(player, null) }) {
                                        player.clearPinnedSources()
                                    },
                                ) + pinnable.map { src ->
                                    MorphMenuItem(src.label, keepOpen = true, trailing = { ToolsPinCheck(player, src) }) {
                                        player.togglePinnedSource(src)
                                    }
                                },
                                width = 210.dp,
                                bare = true,
                            ) { AnchorValueGhost(pinVal, onSurfaceMuted) }
                        }
                        needsDivider = true
                    }

                    if (needsDivider) SheetInsetDivider(hairline)
                    val timerVal = when (sleepTimer) {
                        null -> UiText.Off()
                        0 -> UiText.EndOfSong()
                        else -> formatTimerMinutes(sleepTimer)
                    }
                    ToolsRow(
                        icon = R.drawable.ic_history,
                        title = UiText.SleepTimer(),
                        value = timerVal,
                        anchor = timerAnchor,
                        onSurface = onSurface,
                        onSurfaceMuted = onSurfaceMuted,
                    ) {
                        val custom = sleepTimer?.takeIf { it !in listOf(0, 15, 30, 45, 60) }
                        timerAnchor.open(
                            listOf(
                                null to UiText.Off(),
                                15 to UiText.Minutes(15),
                                30 to UiText.Minutes(30),
                                45 to UiText.Minutes(45),
                                60 to UiText.Minutes(60),
                                0 to UiText.EndOfSong(),
                            ).map { (mins, lbl) ->
                                MorphMenuItem(lbl, checked = sleepTimer == mins) { player.setSleepTimer(mins) }
                            } + MorphMenuItem(
                                if (custom != null) UiText.CustomTimer() + " · " + formatTimerMinutes(custom) else UiText.CustomTimer() + "…",
                                checked = custom != null,
                            ) {
                                onDismiss()
                                sheetHost.pickDuration(UiText.SleepTimer(), custom ?: 90) { player.setSleepTimer(it) }
                            },
                            width = 210.dp,
                            bare = true,
                        ) { AnchorValueGhost(timerVal, onSurfaceMuted) }
                    }
                }

                if (track != null) {
                    SheetGroup(groupBg) {
                        ToolsRow(
                            icon = R.drawable.ic_lyrics,
                            title = "切换歌词源",
                            value = currentLyricProvider.label,
                            anchor = lyricSourceAnchor,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            lyricSourceAnchor.open(
                                player.availableLyricProviders().map { prov ->
                                    MorphMenuItem(prov.label, checked = prov == currentLyricProvider) {
                                        player.setLyricProvider(track.key, prov)
                                    }
                                },
                                width = 200.dp,
                                bare = true,
                            ) { AnchorValueGhost(currentLyricProvider.label, onSurfaceMuted) }
                        }

                        SheetInsetDivider(hairline)
                        val offsetVal = formatLyricOffset(lyricOffsetMs)
                        ToolsRow(
                            icon = R.drawable.ic_lyrics_timing,
                            title = UiText.LyricsTiming(),
                            value = offsetVal,
                            anchor = lyricOffsetAnchor,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            lyricOffsetAnchor.open(
                                listOf(
                                    MorphMenuItem(UiText.CurrentOffset(), keepOpen = true, trailing = { ToolsOffsetBadge(player, track.key) }) {},
                                    MorphMenuItem(UiText.EarlierS(String.format("%.1f", 0.1)), keepOpen = true) { player.adjustLyricOffset(track.key, 100L) },
                                    MorphMenuItem(UiText.LaterS(String.format("%.1f", 0.1)), keepOpen = true) { player.adjustLyricOffset(track.key, -100L) },
                                    MorphMenuItem(UiText.EarlierS(String.format("%.1f", 0.5)), keepOpen = true) { player.adjustLyricOffset(track.key, 500L) },
                                    MorphMenuItem(UiText.LaterS(String.format("%.1f", 0.5)), keepOpen = true) { player.adjustLyricOffset(track.key, -500L) },
                                    MorphMenuItem(UiText.ResetTiming(), keepOpen = true) { player.resetLyricOffset(track.key) },
                                ),
                                width = 220.dp,
                                bare = true,
                            ) { AnchorValueGhost(offsetVal, onSurfaceMuted) }
                        }

                        SheetInsetDivider(hairline)
                        ToolsRow(
                            icon = R.drawable.ic_search,
                            title = "手动匹配歌词",
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            onDismiss()
                            onOpenManualLyrics()
                        }

                        SheetInsetDivider(hairline)
                        ToolsRow(
                            icon = R.drawable.ic_lyrics,
                            title = "悬浮歌词",
                            value = if (settings.desktopLyrics) UiText.On() else UiText.Off(),
                            showChevron = false,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            val want = !settings.desktopLyrics
                            if (want && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                                Toast.makeText(context, "请先授予「悬浮窗」权限", Toast.LENGTH_SHORT).show()
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}"),
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            } else {
                                player.setDesktopLyrics(want)
                            }
                        }
                    }

                    SheetGroup(groupBg) {
                        var hasPrev = false
                        if (player.canCache(track)) {
                            val prog = cacheProgress[track.key]
                            val cached = cacheVersion.let { player.cachedQuality(track) }
                            ToolsRow(
                                icon = R.drawable.ic_cache,
                                title = when {
                                    prog != null -> UiText.CachingProgress((prog * 100).toInt())
                                    cached != null -> UiText.RemoveFromCache()
                                    else -> UiText.CacheThisSong()
                                },
                                value = cached?.label,
                                showChevron = false,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                when {
                                    prog != null -> Unit
                                    cached != null -> player.removeFromCache(track)
                                    else -> player.cacheNow(track)
                                }
                            }
                            hasPrev = true
                        }

                        val dlSources = trackActions?.downloadSources(track).orEmpty()
                        if (dlSources.isNotEmpty()) {
                            if (hasPrev) SheetInsetDivider(hairline)
                            ToolsRow(
                                icon = R.drawable.ic_download,
                                title = UiText.Download(),
                                value = dlSources.first().label,
                                anchor = downloadAnchor,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                downloadAnchor.open(
                                    dlSources.map { src ->
                                        MorphMenuItem(src.label) {
                                            trackActions?.downloadFrom(listOf(track), src)
                                            onDismiss()
                                        }
                                    },
                                    width = 200.dp,
                                    bare = true,
                                ) { AnchorValueGhost(dlSources.first().label, onSurfaceMuted) }
                            }
                            hasPrev = true
                        }

                        if (hasPrev) SheetInsetDivider(hairline)
                        ToolsRow(
                            icon = R.drawable.ic_share,
                            title = UiText.ShareSong(),
                            showChevron = false,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, player.shareText(track))
                            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            onDismiss()
                        }

                        SheetInsetDivider(hairline)
                        ToolsRow(
                            icon = R.drawable.ic_lyrics,
                            title = UiText.ShareLyrics(),
                            showChevron = false,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, player.shareLyricsText(track, lyrics))
                            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            onDismiss()
                        }

                        if (track.coverUrl != null) {
                            SheetInsetDivider(hairline)
                            ToolsRow(
                                icon = R.drawable.ic_download_cover,
                                title = UiText.DownloadAlbumCover(),
                                showChevron = false,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                player.saveCover(track)
                                onDismiss()
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun AnchorValueGhost(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 13.sp, color = color, maxLines = 1)
    }
}

@Composable
private fun ToolsPinCheck(player: PlayerViewModel, source: Source?) {
    val s by player.settings.collectAsStateWithLifecycle()
    val checked = if (source == null) s.pinnedSources.isEmpty() else source in s.pinnedSources
    if (checked) {
        Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp), tint = Qs.colors.label)
    }
}

@Composable
private fun ToolsOffsetBadge(player: PlayerViewModel, trackKey: String) {
    val offsets by player.lyricOffsets.collectAsStateWithLifecycle()
    val ms = offsets[trackKey] ?: 0L
    Text(formatLyricOffset(ms), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Qs.colors.secondaryLabel)
}

@Composable
private fun SheetGroup(
    background: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(background),
        content = content,
    )
}

@Composable
private fun SheetInsetDivider(color: Color) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = color,
        modifier = Modifier.padding(start = 50.dp),
    )
}

@Composable
private fun ToolsRow(
    icon: Int,
    title: String,
    value: String? = null,
    anchor: MorphAnchor? = null,
    showChevron: Boolean = true,
    onSurface: Color,
    onSurfaceMuted: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = onSurface.copy(alpha = 0.88f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            color = onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            modifier = anchor?.modifier ?: Modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = value,
                    fontSize = 13.sp,
                    color = onSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showChevron) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = onSurfaceMuted.copy(alpha = 0.72f),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
