package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.component.SoundSceneControls
import app.qsmusic.core.designsystem.component.SceneMasterSwitch
import app.qsmusic.core.designsystem.theme.LocalQsColors
import app.qsmusic.core.designsystem.theme.qsColorsForSurface
import app.qsmusic.core.designsystem.component.rememberOverlayControl
import app.qsmusic.core.designsystem.component.panelOffset
import app.qsmusic.core.designsystem.component.SurfaceMotion
import app.qsmusic.core.designsystem.component.qsDepthTransition
import app.qsmusic.core.designsystem.component.rememberPanelMotion
import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import androidx.compose.foundation.layout.imePadding
import app.qsmusic.core.designsystem.component.LocalTrackActions
import app.qsmusic.feature.player.R as PlayerR
import androidx.compose.ui.res.stringResource
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.data.player.selectedTier
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.WheelPicker
import app.qsmusic.core.designsystem.component.qsFocusRing
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.data.player.AudioOutputTiming
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import app.qsmusic.core.model.UiText
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun PlayerToolsSheet(
    visible: Boolean,
    initialPage: ToolPage,
    backdrop: Backdrop,
    track: Track?,
    lyrics: Lyrics?,
    settings: AppSettings,
    sleepTimer: Int?,
    currentLyricProvider: LyricsRepository.LyricProvider,
    player: PlayerViewModel,
    onOpenModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    val anim = remember { Animatable(0f) }
    val motion = rememberPanelMotion(visible, onDismiss)
    var shown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(visible) {
        if (visible) {
            shown = true
            anim.animateTo(1f, SurfaceMotion.present)
        } else if (shown) {
            anim.animateTo(0f, SurfaceMotion.dismiss)
            shown = false
        }
    }
    if (!shown) return
    var page by remember(track?.key) { mutableStateOf(initialPage) }
    var menu by remember(track?.key) { mutableStateOf<ToolMenu?>(null) }
    val nested = menu != null || page != ToolPage.Main
    fun back() {
        if (page == ToolPage.Manual && initialPage == ToolPage.Lyrics) {
            page = ToolPage.Lyrics
        } else if (nested && initialPage == ToolPage.Main) {
            menu = null
            page = ToolPage.Main
        } else onDismiss()
    }
    BackHandler(enabled = visible) { back() }
    val words = androidx.compose.ui.res.stringArrayResource(PlayerR.array.player_lyrics_menu)
    val modelLabels = androidx.compose.ui.res.stringArrayResource(app.qsmusic.core.data.R.array.alignment_labels)
    val analysis by player.alignment.status.collectAsStateWithLifecycle()
    val generated by player.alignment.displayed.collectAsStateWithLifecycle()
    var importingFor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val extra = androidx.compose.ui.res.stringArrayResource(app.qsmusic.core.data.R.array.lyric_extras)
    val webAudio = track?.source in setOf(Source.Spotify, Source.AppleMusic, Source.YouTube)
    val pickerResources = androidx.compose.ui.platform.LocalResources.current
    var pendingLyrics by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val audioFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && track != null && track.key == importingFor) {
            player.alignment.start(track, lyrics ?: Lyrics.Empty, pendingLyrics, reference = uri)
            onDismiss()
        }
        pendingLyrics = null
        importingFor = null
    }
    fun selectRecording(input: android.net.Uri?) {
        importingFor = track?.key
        pendingLyrics = input
        app.qsmusic.core.model.PhoneNotices.show(extra[5], app.qsmusic.core.model.PhoneNotices.Kind.Music)
        audioFile.launch(arrayOf("audio/*"))
    }
    var timedImportError by remember(track?.key) { mutableStateOf<app.qsmusic.core.data.lyrics.LyricImportResult?>(null) }
    var timedImporting by remember(track?.key) { mutableStateOf(false) }
    val timedFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetKey = importingFor
        importingFor = null
        if (uri == null || track == null || track.key != targetKey) return@rememberLauncherForActivityResult
        timedImportError = null
        timedImporting = true
        scope.launch {
            val res = player.importTimedLyricsWithResult(track.key, uri)
            timedImporting = false
            when (res) {
                is app.qsmusic.core.data.lyrics.LyricImportResult.Saved -> {
                    player.showMessage(pickerResources.getString(app.qsmusic.core.data.R.string.timed_lyrics_saved))
                    onDismiss()
                }
                else -> {
                    timedImportError = res
                }
            }
        }
    }
    val lyricFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && track != null && track.key == importingFor) {
            if (webAudio) {
                selectRecording(uri)
                return@rememberLauncherForActivityResult
            }
            player.alignment.start(track, lyrics ?: Lyrics.Empty, uri)
            onDismiss()
        }
        importingFor = null
    }
    val lyricsTitle = stringResource(PlayerR.string.player_lyric_source)
    val songTitle = stringResource(PlayerR.string.song_info)
    val infoTitle = stringResource(PlayerR.string.player_audio_info)
    val title = menu?.title ?: when (page) {
        ToolPage.Vocal -> UiText.VocalSeparation()
        ToolPage.Lyrics -> lyricsTitle
        ToolPage.Scenes -> stringResource(R.string.scene_title)
        ToolPage.Song -> songTitle
        ToolPage.Audio -> infoTitle
        ToolPage.Manual -> stringResource(PlayerR.string.player_match_lyrics)
        ToolPage.Duration -> UiText.CustomTimer()
        ToolPage.Timing -> UiText.LyricsTiming()
        ToolPage.Main -> ""
    }

    val context = LocalContext.current
    val overlay = rememberOverlayControl(settings.desktopLyrics) { player.setDesktopLyrics(it) }
    val trackActions = LocalTrackActions.current
    val density = LocalDensity.current
    val screenH = app.qsmusic.core.designsystem.theme.LocalUiWindow.current.heightDp.dp

    val onSurface = Color.White
    val onSurfaceMuted = PlayerPanel.secondary
    val groupBg = PlayerPanel.group
    val hairline = PlayerPanel.line

    val lxEntries by app.qsmusic.core.data.lx.LxSources.entries.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(context) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            app.qsmusic.core.data.lx.LxSources.init(context)
        }
    }
    val offsets by player.lyricOffsets.collectAsStateWithLifecycle()
    val lyricOffsetMs = track?.let { offsets[it.key] } ?: 0L


    val mainScroll = rememberScrollState()
    val detailScroll = rememberScrollState()
    var disclosureSized by remember(page) { mutableStateOf(false) }
    val scrollState = if (nested) detailScroll else mainScroll
    LaunchedEffect(title) { if (nested) detailScroll.scrollTo(0) }

    BoxWithConstraints(if (page == ToolPage.Manual) Modifier.fillMaxSize().imePadding() else Modifier.fillMaxSize()) {
        val status = WindowInsets.statusBars
        val navigation = WindowInsets.navigationBars
        val topInset = with(density) { status.getTop(this).toDp() }
        val bottomInset = with(density) { navigation.getBottom(this).toDp() }
        val shortWindow = maxHeight - topInset - bottomInset < 360.dp
        val sheetLimit = if (shortWindow) (maxHeight - topInset - 8.dp).coerceAtLeast(0.dp)
            else screenH * (if (nested) .88f else .80f)
        // Keep the sampled surface in sync even when the paused player does not redraw.
        val openness = anim.value.coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 1f - motion.dragFraction }
                .background(Color.Black.copy(alpha = PlayerPanel.scrim * openness))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .then(motion.handle),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = sheetLimit)
                .panelOffset(motion) { 1f - openness }
                .graphicsLayer { alpha = (anim.value * 1.5f).coerceIn(0f, 1f) }
                .playerPanel(backdrop, track?.coverUrl, openness, motion)
                .then(motion.container)
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(motion.handle),
            ) {
                Spacer(Modifier.height(10.dp))
                PlayerPanelHandle(Modifier.align(Alignment.CenterHorizontally))

                if (!shortWindow && track != null && page != ToolPage.Song) {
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
                    Spacer(Modifier.height(if (shortWindow) 2.dp else 12.dp))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        // Runtime details already animate their own measured height.
                        animationSpec = if (disclosureSized) androidx.compose.animation.core.snap() else tween(240),
                        alignment = Alignment.BottomCenter,
                    )
                    .qsDepthTransition(if (nested) 1f else -1f, page to menu)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = if (shortWindow) 8.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (nested && track != null) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (initialPage == ToolPage.Main || page == ToolPage.Manual) {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .qsFocusRing(shape = CircleShape, onDark = true)
                                    .clickable { back() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(painterResource(R.drawable.ic_back), UiText.Back(), Modifier.size(18.dp), tint = onSurface)
                            }
                        } else Spacer(Modifier.width(12.dp))
                        Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = onSurface)
                        if (page == ToolPage.Vocal) {
                            val vocal by player.vocalState.collectAsStateWithLifecycle()
                            VocalPowerSwitch(vocal.enabled, player::setVocalEnabled)
                        } else if (page == ToolPage.Scenes) {
                            androidx.compose.runtime.CompositionLocalProvider(LocalQsColors provides qsColorsForSurface(true)) {
                                SceneMasterSwitch(settings.soundScenes, player::saveScenes)
                            }
                        }
                    }
                    val active = menu
                    if (page == ToolPage.Audio) {
                        SheetGroup(groupBg) { StreamRows(track, player, onSurface, onSurfaceMuted, hairline) }
                    }
                    if (page == ToolPage.Song) {
                        androidx.compose.runtime.key(track) {
                            SongInformation(track, settings, player, groupBg, onSurface, onSurfaceMuted, hairline)
                        }
                    } else if (page == ToolPage.Vocal) {
                        val vocal by player.vocalState.collectAsStateWithLifecycle()
                        VocalSeparationContent(
                            panelScroll = detailScroll,
                            onDisclosure = { disclosureSized = true },
                            onToggle = player::setVocalEnabled,
                            vocalState = vocal,
                            onVocalLevelChange = player::setVocalLevel,
                            onAccompanimentLevelChange = player::setAccompanimentLevel,
                            onSelectPreset = player::applyVocalPreset,
                            onPreferUltraChange = player::setVocalPreferUltra,
                            threadChoices = player.vocalThreadChoices,
                            onSetThreads = player::setVocalThreads,
                            onOpenModels = onOpenModels,
                        )
                    } else if (page == ToolPage.Scenes) {
                        val cover = app.qsmusic.core.designsystem.component.rememberTintPalette(track.coverUrl).background
                        androidx.compose.runtime.CompositionLocalProvider(LocalQsColors provides qsColorsForSurface(true)) {
                            SoundSceneControls(settings.soundScenes, player::saveScenes, player::previewScenes,
                                panelTint = playerPanelTint(cover))
                        }
                    } else if (page == ToolPage.Manual) {
                        val timedImportLabel = stringResource(app.qsmusic.core.data.R.string.timed_lyrics_import)
                        val lyricImportLabel = if (webAudio) extra[3] else modelLabels[11]
                        ManualLyricsContent(
                            foreground = onSurface,
                            track = track,
                            player = player,
                            onDismiss = onDismiss,
                            isDarkSurface = true,
                            importTimedLabel = timedImportLabel,
                            onImportTimed = {
                                timedImportError = null
                                importingFor = track.key
                                timedFile.launch(arrayOf("*/*"))
                            },
                            importLyricsLabel = if (analysis.key == null && generated != track.key) lyricImportLabel else null,
                            onImportLyrics = if (analysis.key == null && generated != track.key) ({
                                importingFor = track.key
                                lyricFile.launch(arrayOf("*/*"))
                            }) else null,
                            timedImportError = timedImportError,
                            timedImporting = timedImporting,
                            onClearTimedImportError = { timedImportError = null },
                        )
                    } else if (page == ToolPage.Timing) {
                        TimingPanel(player, track.key, lyrics, groupBg, onSurface, onSurfaceMuted, hairline)
                    } else if (page != ToolPage.Audio) SheetGroup(groupBg) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalToolTint provides onSurface) {
                            when {
                                active != null -> OptionRows(active.items, onSurface, hairline) { menu = null }
                                page == ToolPage.Duration -> {
                                    val start = sleepTimer?.takeIf { it > 0 } ?: 90
                                    var hours by remember { mutableStateOf(start / 60) }
                                    var minutes by remember { mutableStateOf(start % 60) }
                                    val total = hours * 60 + minutes
                                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center) {
                                        Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(groupBg))
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            WheelPicker(24, hours, { it.toString() }, { hours = it }, Modifier.weight(1f), onSurface)
                                            Text(UiText.HoursUnit(), color = onSurfaceMuted)
                                            WheelPicker(60, minutes, { it.toString() }, { minutes = it }, Modifier.weight(1f), onSurface)
                                            Text(UiText.MinutesUnit(), color = onSurfaceMuted)
                                        }
                                    }
                                    HorizontalDivider(thickness = .5.dp, color = hairline)
                                    Box(Modifier.fillMaxWidth().clickable(enabled = total > 0) {
                                        player.setSleepTimer(total)
                                        onDismiss()
                                    }.height(54.dp), contentAlignment = Alignment.Center) {
                                        Text(UiText.Start(), color = if (total > 0) onSurface else onSurfaceMuted,
                                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                page == ToolPage.Lyrics -> {
                                    val match = stringResource(PlayerR.string.player_match_lyrics)
                                    OptionRows(player.availableLyricProviders().map { provider ->
                                        MorphMenuItem(
                                            label = provider.label,
                                            checked = provider == currentLyricProvider,
                                            role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                                        ) {
                                            player.setLyricProvider(track.key, provider)
                                        }
                                    } + MorphMenuItem(
                                        label = match,
                                        icon = R.drawable.ic_search,
                                        keepOpen = true,
                                        role = app.qsmusic.core.designsystem.component.MenuItemRole.Action,
                                    ) { page = ToolPage.Manual },
                                        onSurface, hairline, onDismiss)
                                }
                            }
                        }
                    }
                } else {
                    SheetGroup(groupBg) {
                        var needsDivider = false

                        if (player.hasMoreBiliParts()) {
                            ToolsRow(
                                icon = R.drawable.ic_next,
                                title = words[9],
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                                showChevron = false,
                            ) {
                                player.skipRemainingBiliParts()
                                onDismiss()
                            }
                            needsDivider = true
                        }

                        run {
                            val vs by player.vocalState.collectAsStateWithLifecycle()
                            val vocalVal = if (!vs.enabled) UiText.Off() else {
                                val vPct = "${(vs.level * 100f).roundToInt()}%"
                                val aPct = "${(vs.accompanimentLevel * 100f).roundToInt()}%"
                                "$vPct / $aPct"
                            }
                            if (needsDivider) SheetInsetDivider(hairline)
                            ToolsRow(
                                icon = R.drawable.ic_vocal_sing,
                                title = UiText.VocalSeparation(),
                                value = vocalVal,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                page = ToolPage.Vocal
                            }
                            SheetInsetDivider(hairline)
                            ToolsRow(R.drawable.ic_volume_up, stringResource(R.string.scene_title),
                                trailing = {
                                    androidx.compose.runtime.CompositionLocalProvider(LocalQsColors provides qsColorsForSurface(true)) {
                                        SceneMasterSwitch(settings.soundScenes, player::saveScenes)
                                    }
                                }, onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted) { page = ToolPage.Scenes }
                            needsDivider = true
                        }

                        val otherSources = remember(track?.source, settings) {
                            track?.let { t ->
                                player.otherSourcesOf(t.source)
                                    .filter { settings.isFeatureEnabled(it, PlatformFeature.Playback) }
                            }.orEmpty()
                        }
                        val lxOptions = lxEntries.filter { it.active && it.enabled.isNotEmpty() }
                        if (track != null && (otherSources.isNotEmpty() || lxOptions.isNotEmpty())) {
                            if (needsDivider) SheetInsetDivider(hairline)
                            ToolsRow(
                                icon = R.drawable.ic_music_note,
                                title = UiText.SwitchSource(),
                                value = lxOptions.find { it.id == track.lxId }?.name ?: track.source.label,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                menu = ToolMenu(UiText.SwitchSource(),
                                    otherSources.map { target ->
                                        MorphMenuItem(
                                            label = target.label,
                                            checked = false,
                                            role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                                        ) {
                                            player.switchSource(track, target)
                                            onDismiss()
                                        }
                                    } + lxOptions.map { entry ->
                                        MorphMenuItem(
                                            label = entry.name,
                                            checked = track.lxId == entry.id,
                                            role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                                        ) {
                                            player.switchLx(track, entry)
                                            onDismiss()
                                        }
                                    },
                                )
                            }
                            needsDivider = true
                        }

                        val pinnable = player.pinnableSources()
                        if (pinnable.size > 1) {
                            if (needsDivider) SheetInsetDivider(hairline)
                            val pinVal = if (settings.pinnedSources.isEmpty()) words[10] else settings.pinnedSources.size.toString()
                            ToolsRow(
                                icon = R.drawable.ic_reorder,
                                title = UiText.PinSources(),
                                value = pinVal,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                menu = ToolMenu(UiText.PinSources(),
                                    listOf(
                                        MorphMenuItem(UiText.UnpinAll(), keepOpen = true, trailing = { ToolsPinCheck(player, null) }) {
                                            player.clearPinnedSources()
                                        },
                                    ) + pinnable.map { src ->
                                        MorphMenuItem(src.label, keepOpen = true, trailing = { ToolsPinCheck(player, src) }) {
                                            player.togglePinnedSource(src)
                                        }
                                    },
                                )
                            }
                            needsDivider = true
                        }

                        if (needsDivider) SheetInsetDivider(hairline)
                        ToolsRow(icon = R.drawable.ic_screen_awake, title = stringResource(PlayerR.string.keep_screen_on),
                            showChevron = false, toggle = settings.keepScreenOn,
                            onSurface = onSurface, onSurfaceMuted = onSurfaceMuted) {
                            player.setKeepScreenOn(!settings.keepScreenOn)
                        }
                        SheetInsetDivider(hairline)
                        val timerVal = when (sleepTimer) {
                            null -> UiText.Off()
                            0 -> UiText.EndOfSong()
                            else -> formatTimerMinutes(sleepTimer)
                        }
                        ToolsRow(
                            icon = R.drawable.ic_history,
                            title = UiText.SleepTimer(),
                            value = timerVal,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                        ) {
                            val custom = sleepTimer?.takeIf { it !in listOf(0, 15, 30, 45, 60) }
                            menu = ToolMenu(UiText.SleepTimer(),
                                listOf(
                                    null to UiText.Off(),
                                    15 to UiText.Minutes(15),
                                    30 to UiText.Minutes(30),
                                    45 to UiText.Minutes(45),
                                    60 to UiText.Minutes(60),
                                    0 to UiText.EndOfSong(),
                                ).map { (mins, lbl) ->
                                    MorphMenuItem(
                                        label = lbl,
                                        checked = sleepTimer == mins,
                                        role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                                    ) { player.setSleepTimer(mins) }
                                } + MorphMenuItem(
                                    label = if (custom != null) UiText.CustomTimer() + " · " + formatTimerMinutes(custom) else UiText.CustomTimer() + "…",
                                    checked = custom != null,
                                    role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                                ) {
                                    page = ToolPage.Duration
                                },
                            )
                        }
                    }

                    if (track != null) {
                        SheetGroup(groupBg) {
                            ToolsRow(
                                icon = R.drawable.ic_lyrics,
                                title = lyricsTitle,
                                value = currentLyricProvider.label,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                menu = ToolMenu(lyricsTitle,
                                    player.availableLyricProviders().map { prov ->
                                        MorphMenuItem(
                                            label = prov.label,
                                            checked = prov == currentLyricProvider,
                                            role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                                        ) {
                                            player.setLyricProvider(track.key, prov)
                                        }
                                    },
                                )
                            }

                            SheetInsetDivider(hairline)
                            if (analysis.key != null) {
                                val filling by player.cacheProgress.collectAsStateWithLifecycle()
                                val preparing = if (analysis.preparing) analysis.progress / 100f else analysis.key?.let(filling::get)
                                val stage = if (preparing != null) UiText.CachingProgress((preparing * 100).toInt()) else modelLabels[10]
                                ToolsRow(PlayerR.drawable.ic_lyric_wave, modelLabels[23] + " · " + stage,
                                    if (preparing == null) "${analysis.progress}%" else "", false, onSurface = onSurface, onSurfaceMuted = onSurfaceMuted) {
                                    player.alignment.cancel()
                                }
                                SheetInsetDivider(hairline)
                            } else if (generated == track.key) {
                                ToolsRow(PlayerR.drawable.ic_lyric_wave, modelLabels[12], showChevron = false,
                                    onSurface = onSurface, onSurfaceMuted = onSurfaceMuted) {
                                    player.alignment.restore(track)
                                    onDismiss()
                                }
                                SheetInsetDivider(hairline)
                            } else {
                                if (lyrics != null && lyrics.lines.isNotEmpty() && !lyrics.isWordSynced) {
                                    ToolsRow(PlayerR.drawable.ic_lyric_wave, if (webAudio) extra[2] else modelLabels[10], modelLabels[18], false,
                                        onSurface = onSurface, onSurfaceMuted = onSurfaceMuted) {
                                        if (webAudio) selectRecording(null) else {
                                            player.alignment.start(track, lyrics, null)
                                            onDismiss()
                                        }
                                    }
                                    SheetInsetDivider(hairline)
                                }
                            }
                            val offsetVal = formatLyricOffset(lyricOffsetMs)
                            ToolsRow(
                                icon = R.drawable.ic_lyrics_timing,
                                title = UiText.LyricsTiming(),
                                value = offsetVal,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                page = ToolPage.Timing
                            }

                            SheetInsetDivider(hairline)
                            ToolsRow(
                                icon = R.drawable.ic_search,
                                title = stringResource(PlayerR.string.player_match_lyrics),
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                page = ToolPage.Manual
                            }

                            SheetInsetDivider(hairline)
                            ToolsRow(
                                icon = PlayerR.drawable.ic_floating_lyrics,
                                title = words[11],
                                toggle = overlay.enabled,
                                showChevron = false,
                                onSurface = onSurface,
                                onSurfaceMuted = onSurfaceMuted,
                            ) {
                                overlay.change(!overlay.enabled)
                            }
                        }

                        SheetGroup(groupBg) {
                            ToolsRow(icon = R.drawable.ic_music_note, title = songTitle,
                                onSurface = onSurface, onSurfaceMuted = onSurfaceMuted) { page = ToolPage.Song }
                            SheetInsetDivider(hairline)
                            ToolsRow(icon = R.drawable.ic_info, title = infoTitle,
                                onSurface = onSurface, onSurfaceMuted = onSurfaceMuted) { page = ToolPage.Audio }
                            if (player.canCache(track)) {
                                SheetInsetDivider(hairline)
                                val cacheFailure = androidx.compose.ui.res.stringResource(app.qsmusic.core.designsystem.R.string.manual_cache_failed)
                                val cacheProgress = player.cacheProgress.collectAsStateWithLifecycle()
                                val prog by remember(track.key, cacheProgress) {
                                    androidx.compose.runtime.derivedStateOf { cacheProgress.value[track.key] }
                                }
                                val version by player.cacheVersion.collectAsStateWithLifecycle()
                                // Never scan cache spans on the UI thread or once per sheet animation frame.
                                val result by androidx.compose.runtime.key(track.key, version, prog != null) {
                                    androidx.compose.runtime.produceState<Result<app.qsmusic.core.data.offline.CachedAudio?>?>(null) {
                                        if (prog == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            runCatching { player.cachedAudio(track) }
                                        }
                                    }
                                }
                                val cached = result?.getOrNull()
                                ToolsRow(
                                    icon = R.drawable.ic_cache,
                                    title = when {
                                        prog != null -> UiText.CachingProgress(((prog ?: 0f) * 100).toInt())
                                        result == null -> "…"
                                        cached != null -> UiText.RemoveFromCache()
                                        else -> UiText.CacheThisSong()
                                    },
                                    value = cached?.quality?.label,
                                    showChevron = false,
                                    onSurface = onSurface,
                                    onSurfaceMuted = onSurfaceMuted,
                                ) {
                                    when {
                                        prog != null || result == null -> Unit
                                        cached != null -> player.removeFromCache(track)
                                        else -> player.cacheNow(track, cacheFailure)
                                    }
                                }
                            }

                            val downloadAnchor = app.qsmusic.core.designsystem.component.rememberMorphAnchor()
                            val dlSources = trackActions?.downloadSources(track).orEmpty()
                            if (dlSources.isNotEmpty()) {
                                SheetInsetDivider(hairline)
                                ToolsRow(
                                    icon = R.drawable.ic_download,
                                    title = UiText.Download(),
                                    value = dlSources.first().label,
                                    valueAnchor = downloadAnchor.modifier,
                                    onSurface = onSurface,
                                    onSurfaceMuted = onSurfaceMuted,
                                ) {
                                    downloadAnchor.open(
                                        dlSources.map { src ->
                                            MorphMenuItem(src.label) {
                                                trackActions?.downloadFrom(listOf(track), src)
                                                onDismiss()
                                            }
                                        }, width = 208.dp, bare = true,
                                    ) {
                                        Text(dlSources.first().label, fontSize = 13.sp, color = onSurfaceMuted)
                                    }
                                }
                            }

                            SheetInsetDivider(hairline)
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
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

private val LocalToolTint = androidx.compose.runtime.staticCompositionLocalOf { Color.White }

internal enum class ToolPage { Main, Lyrics, Song, Audio, Manual, Duration, Timing, Scenes, Vocal }
private data class ToolMenu(val title: String, val items: List<MorphMenuItem>)

@Composable
private fun OptionRows(
    items: List<MorphMenuItem>, foreground: Color, divider: Color, close: () -> Unit,
) {
    items.forEachIndexed { index, item ->
        if (index > 0) SheetInsetDivider(divider)
        Row(
            Modifier.fillMaxWidth().clickable {
                if (!item.keepOpen) close()
                item.onClick()
            }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item.icon?.let {
                Icon(painterResource(it), null, Modifier.size(20.dp), tint = foreground)
                Spacer(Modifier.width(12.dp))
            }
            Text(item.label, Modifier.weight(1f), color = foreground, fontSize = 15.sp)
            item.trailing?.invoke()
            if (item.checked) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = foreground)
        }
    }
}

@Composable
internal fun app.qsmusic.core.data.spotify.SoloistSettings.Output.qualityName(): String? = when (tier) {
    "low" -> stringResource(PlayerR.string.player_low)
    "normal" -> UiText.Standard()
    "high" -> UiText.High()
    "very_high" -> UiText.VeryHigh()
    "lossless" -> UiText.Lossless()
    else -> null
}

@Composable
private fun StreamRows(track: Track, player: PlayerViewModel, foreground: Color, muted: Color, divider: Color) {
    val current by app.qsmusic.core.data.player.PlaybackDetails.format.collectAsStateWithLifecycle()
    val audio = current?.takeIf { it.key == track.key }
    val rows = mutableListOf(stringResource(PlayerR.string.player_source) to track.source.label)
    val spotify = if (track.source == Source.Spotify) {
        app.qsmusic.core.data.spotify.SoloistSettings.route.collectAsStateWithLifecycle().value
    } else null
    val method = when (track.source) {
        Source.Spotify -> spotify?.forTrack(track.id) ?: "—"
        Source.YouTube -> {
            val modes by player.youtubeModes.collectAsStateWithLifecycle()
            when (modes[track.id]) {
                true -> "Media3"
                false -> "WebView"
                null -> "—"
            }
        }
        Source.AppleMusic -> "WebView"
        else -> "Media3"
    }
    rows += stringResource(PlayerR.string.player_playback_method) to method
    val pcm = spotify?.outputFor(track.id)
    if (pcm != null) {
        pcm.qualityName()?.let { name ->
            rows += stringResource(PlayerR.string.player_stream_quality) to
                (name + (pcm.depth?.let { " · $it bit" } ?: ""))
        }
        rows += stringResource(PlayerR.string.player_pcm_output) to
            (if (pcm.bits == 32) "PCM Float 32-bit" else "PCM 16-bit")
        rows += stringResource(PlayerR.string.player_sample_rate) to "${pcm.rate} Hz"
        rows += stringResource(PlayerR.string.player_channels) to pcm.channels.toString()
    } else if (audio != null) {
        if (audio.codec.isNotBlank()) rows += stringResource(PlayerR.string.player_codec) to
            listOfNotNull(audio.codec, audio.codecs?.takeIf { it.isNotBlank() && !it.equals(audio.codec, true) }).joinToString(" · ")
        if (audio.sampleRate > 0) rows += stringResource(PlayerR.string.player_sample_rate) to "${audio.sampleRate} Hz"
        if (audio.bitrate > 0) rows += stringResource(PlayerR.string.player_bitrate) to "${(audio.bitrate + 500L) / 1000} kbps"
        if (audio.peak > 0 && audio.peak != audio.bitrate) rows += stringResource(PlayerR.string.player_peak) to "${(audio.peak + 500L) / 1000} kbps"
        if (audio.channels > 0) rows += stringResource(PlayerR.string.player_channels) to audio.channels.toString()
        if (audio.bits > 0) rows += stringResource(PlayerR.string.player_depth) to "${audio.bits} bit"
    }
    val duration = player.state.value.takeIf { it.track?.key == track.key && it.durationMs > 0 }?.durationMs ?: track.durationMs
    if (duration > 0) rows += stringResource(PlayerR.string.player_duration) to formatTime(duration)
    rows.forEachIndexed { index, (name, value) ->
        if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = .5.dp, color = divider)
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), color = muted, fontSize = 14.sp)
            Text(value, Modifier.weight(1.35f), color = foreground, fontSize = 15.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
internal fun qualityMenu(track: Track?, player: PlayerViewModel, settings: AppSettings, title: String, enabled: Boolean): Modifier {
    val anchor = app.qsmusic.core.designsystem.component.rememberMorphAnchor()
    val info by app.qsmusic.core.data.player.PlaybackDetails.format.collectAsStateWithLifecycle()
    val resources = androidx.compose.ui.platform.LocalResources.current
    val density = LocalDensity.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    var loading by remember(track?.key) { mutableStateOf(false) }
    LaunchedEffect(loading, track?.key, enabled) {
        if (!loading || track == null || !enabled) {
            loading = false
            return@LaunchedEffect
        }
        try {
            val options = kotlinx.coroutines.withTimeoutOrNull(8000L) { player.availableQuality(track) }
            if (options.isNullOrEmpty()) {
                app.qsmusic.core.model.PhoneNotices.show(resources.getString(if (options == null) PlayerR.string.player_failed
                    else PlayerR.string.player_no_choices), app.qsmusic.core.model.PhoneNotices.Kind.Error)
                return@LaunchedEffect
            }
            val preferred = player.effectiveQuality(settings)
            val chosen = options.selectedTier(preferred, info?.takeIf { it.key == track.key })
            val automatic = player.automaticQuality(settings)
            val autoItem = MorphMenuItem(
                label = UiText.Automatic(),
                checked = automatic,
                role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
            ) { if (!automatic) player.switchQuality(track, null) }
            val items = listOf(autoItem) + options.map { option ->
                val label = if (track.source == Source.Qishui) when (option.quality) {
                    AudioQuality.Standard -> resources.getString(PlayerR.string.player_low)
                    AudioQuality.Higher -> resources.getString(PlayerR.string.player_medium)
                    AudioQuality.Exhigh -> resources.getString(PlayerR.string.player_highest)
                    else -> option.quality.label
                } else option.quality.label
                MorphMenuItem(
                    label = listOf(label, option.rate).filter { it.isNotBlank() }.joinToString("  ·  "),
                    checked = !automatic && option == chosen,
                    role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                ) {
                    player.switchQuality(track, option.quality)
                }
            }
            val widest = items.maxOf {
                measure.measure(androidx.compose.ui.text.AnnotatedString(it.label),
                    style = androidx.compose.ui.text.TextStyle(fontSize = 16.sp), softWrap = false).size.width
            }
            val width = with(density) {
                (widest.toDp() + 84.dp).coerceAtLeast(150.dp)
                    .coerceAtMost((window.containerSize.width.toDp() - 24.dp).coerceAtLeast(1.dp))
            }
            anchor.open(items, width = width, bare = true) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(title, fontSize = 11.sp, color = Color.White, maxLines = 1)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            app.qsmusic.core.model.PhoneNotices.show(resources.getString(PlayerR.string.player_failed), app.qsmusic.core.model.PhoneNotices.Kind.Error)
        } finally {
            loading = false
        }
    }
    return anchor.modifier.graphicsLayer { alpha = if (loading) .5f else 1f }
        .clickable(interactionSource = null, indication = null, enabled = enabled && track != null && !loading) { loading = true }
}

@Composable
private fun ToolsPinCheck(player: PlayerViewModel, source: Source?) {
    val s by player.settings.collectAsStateWithLifecycle()
    val checked = if (source == null) s.pinnedSources.isEmpty() else source in s.pinnedSources
    if (checked) {
        Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp), tint = LocalToolTint.current)
    }
}

@Composable
private fun TimingPanel(
    player: PlayerViewModel, trackKey: String, lyrics: Lyrics?, background: Color, tint: Color, muted: Color, line: Color,
) {
    val words = androidx.compose.ui.res.stringArrayResource(PlayerR.array.device_timing)
    val offsets by player.lyricOffsets.collectAsStateWithLifecycle()
    val output by AudioOutputTiming.current.collectAsStateWithLifecycle()
    val playback by player.state.collectAsStateWithLifecycle()
    val songMs = offsets[trackKey] ?: 0L
    val deviceMs = output?.offsetMs ?: 0L
    val totalOffsetMs = songMs + deviceMs

    var livePosMs by remember { androidx.compose.runtime.mutableLongStateOf(playback.positionNow()) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner, playback.isPlaying, playback.positionMs, playback.sampledAt, playback.track?.key, playback.playbackSpeed) {
        livePosMs = playback.positionNow()
        if (!playback.isPlaying) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                livePosMs = playback.positionNow()
                kotlinx.coroutines.delay(33L)
            }
        }
    }
    val effectiveMs = (livePosMs + totalOffsetMs).coerceAtLeast(0L)
    val lines = lyrics?.lines.orEmpty()
    val curIdx = remember(lines, effectiveMs) {
        if (lines.isEmpty()) -1 else lyrics?.leadIndexAt(effectiveMs) ?: -1
    }
    val currentLine = lines.getOrNull(curIdx)
    val nextLine = lines.getOrNull(if (curIdx < 0) 0 else curIdx + 1)
    val currentText = currentLine?.text?.takeIf { it.isNotBlank() }
    val nextText = nextLine?.text?.takeIf { it.isNotBlank() }
    val currentRanges = remember(currentLine) { currentLine?.let(::sungRanges).orEmpty() }

    val lineWindow = remember(currentLine, nextLine, lines, curIdx) {
        if (currentLine == null) null else {
            val start = currentLine.startMs
            var followIdx = curIdx + 1
            while (followIdx < lines.size && lines[followIdx].startMs <= start) followIdx++
            val following = lines.getOrNull(followIdx)?.startMs
            val wordEnd = currentLine.words.maxOfOrNull { w ->
                if (w.startMs in start..start + 86_400_000L && w.durationMs in 0..86_400_000L)
                    w.startMs + w.durationMs else start
            } ?: start
            val declared = start + currentLine.durationMs.coerceIn(0L, 86_400_000L)
            val end = when {
                wordEnd > start -> wordEnd
                declared > start -> declared
                else -> following ?: (start + 5_000L)
            }.coerceAtLeast(start + 1L)
            start to end
        }
    }
    val remainingMs: Long? = when {
        lineWindow != null -> (lineWindow.second - effectiveMs).coerceAtLeast(0L)
        curIdx < 0 && lines.isNotEmpty() -> (lines.first().startMs - effectiveMs).coerceAtLeast(0L)
        else -> null
    }
    val lineProgress: Float = if (lineWindow != null) {
        ((effectiveMs - lineWindow.first).toFloat() / (lineWindow.second - lineWindow.first).coerceAtLeast(1L)).coerceIn(0f, 1f)
    } else 0f

    val previewAnnotated = if (currentText != null && currentRanges.isNotEmpty()) {
        androidx.compose.ui.text.buildAnnotatedString {
            append(currentText)
            val dim = tint.copy(alpha = 0.34f)
            addStyle(androidx.compose.ui.text.SpanStyle(color = dim), 0, currentText.length)
            for (r in currentRanges) {
                val from = r.from.coerceIn(0, currentText.length)
                val until = r.until.coerceIn(from, currentText.length)
                if (until <= from) continue
                val start = r.word.startMs
                val dur = r.word.durationMs.coerceAtLeast(1L)
                val end = start + dur
                when {
                    effectiveMs >= end -> {
                        addStyle(androidx.compose.ui.text.SpanStyle(color = tint), from, until)
                    }
                    effectiveMs > start -> {
                        val spanLen = until - from
                        if (spanLen == 1) {
                            val f = ((effectiveMs - start).toFloat() / dur).coerceIn(0f, 1f)
                            addStyle(androidx.compose.ui.text.SpanStyle(color = lerp(dim, tint, f)), from, until)
                        } else {
                            val pos = ((effectiveMs - start).toFloat() / dur).coerceIn(0f, 1f) * spanLen
                            for (k in 0 until spanLen) {
                                val f = (pos - k).coerceIn(0f, 1f)
                                if (f > 0f) {
                                    addStyle(androidx.compose.ui.text.SpanStyle(color = lerp(dim, tint, f)), from + k, from + k + 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    } else null

    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    fun fmtClock(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        val min = total / 60_000L
        val sec = (total % 60_000L) / 1000L
        val tenth = (total % 1000L) / 100L
        return "%d:%02d%s%d".format(locale, min, sec, java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator, tenth)
    }
    fun fmtCountdown(ms: Long): String {
        val sec = ms.coerceAtLeast(0L) / 1000.0
        return UiText.SecondsShort("%.1f".format(locale, sec))
    }

    SheetGroup(background) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    fmtClock(effectiveMs) + if (playback.durationMs > 0L) " / " + fmtClock(playback.durationMs) else "",
                    color = muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (remainingMs != null) {
                        val countdown = if (lineWindow != null) UiText.LineRemaining else UiText.LineUpcoming
                        Text(
                            countdown(fmtCountdown(remainingMs)),
                            color = tint.copy(alpha = 0.88f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(tint.copy(alpha = 0.09f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        formatLyricOffset(totalOffsetMs),
                        color = tint,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(tint.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            if (previewAnnotated != null) {
                androidx.compose.material3.Text(
                    text = previewAnnotated,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 23.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = currentText ?: if (lines.isEmpty()) UiText.LyricsNotFound() else "···",
                    color = tint,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 23.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (lineWindow != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(tint.copy(alpha = 0.12f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(lineProgress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(tint.copy(alpha = 0.78f)),
                    )
                }
            }
            if (nextText != null) {
                Text(
                    text = nextText,
                    color = muted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = 19.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    SheetGroup(background) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(words[1], Modifier.weight(1f), color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(formatLyricOffset(songMs), color = tint, fontSize = 15.sp)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (delta in listOf(-500L, -100L, 100L, 500L)) {
                Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(50))
                    .clickable { player.adjustLyricOffset(trackKey, delta) }, contentAlignment = Alignment.Center) {
                    Text(formatLyricOffset(delta), color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        HorizontalDivider(color = line, thickness = 0.5.dp)
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = songMs != 0L) {
            player.resetLyricOffset(trackKey)
        }, contentAlignment = Alignment.Center) {
            Text(UiText.ResetTiming(), color = if (songMs == 0L) muted else tint, fontSize = 14.sp)
        }
    }
    SheetGroup(background) {
        val device = output
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(words[0], color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(if (device == null) words[4] else device.label.ifBlank { words[5 + device.kind.ordinal] },
                    color = muted, fontSize = 13.sp, maxLines = 2)
            }
            if (device != null) Text(signedMillis(device.offsetMs), color = tint, fontSize = 15.sp)
        }
        if (device != null) androidx.compose.runtime.key(device.key) {
            var editing by remember { mutableStateOf<Int?>(null) }
            androidx.compose.runtime.DisposableEffect(device.key) {
                onDispose { if (editing != null) AudioOutputTiming.discardPreview(device.key) }
            }
            HorizontalDivider(color = line, thickness = 0.5.dp)
            ToolsRow(icon = R.drawable.ic_lyrics_timing, title = UiText.Automatic(),
                showChevron = false, toggle = device.manualMs == null,
                onSurface = tint, onSurfaceMuted = muted) {
                editing = null
                AudioOutputTiming.setOffset(device.key, if (device.manualMs == null) 0 else null)
            }
            app.qsmusic.core.designsystem.component.QsLevelBar(
                value = device.offsetMs.toFloat(), valueRange = -500f..500f, steps = 99,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).semantics {
                    contentDescription = words[0]
                    stateDescription = signedMillis(device.offsetMs)
                },
                color = tint, rail = tint.copy(alpha = .18f),
                onValueChange = {
                    val next = kotlin.math.round(it / 10f).toInt() * 10
                    editing = next
                    AudioOutputTiming.setOffset(device.key, next, persist = false)
                },
                onValueChangeFinished = {
                    editing?.let { AudioOutputTiming.setOffset(device.key, it) }
                    editing = null
                },
            )
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(words[2], color = muted, fontSize = 13.sp)
                Text(words[3], color = muted, fontSize = 13.sp)
            }
        }
    }
}

private fun signedMillis(ms: Long) = (if (ms > 0) "+" else "") + ms + " ms"

@Composable
internal fun SheetGroup(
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
    showChevron: Boolean = true,
    toggle: Boolean? = null,
    valueAnchor: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    onSurface: Color,
    onSurfaceMuted: Color,
    onClick: () -> Unit,
) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .qsFocusRing(RoundedCornerShape(12.dp), onDark = true)
            .then(if (toggle == null) Modifier.clickable(onClick = onClick)
                else Modifier.toggleable(toggle, interactionSource = interaction, indication = null, role = androidx.compose.ui.semantics.Role.Switch) { onClick() })
            .padding(horizontal = 16.dp, vertical = if (trailing == null) 12.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = onSurface.copy(alpha = 0.88f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(14.dp))
        app.qsmusic.core.designsystem.component.AdaptiveLabelValue(
            modifier = Modifier.weight(1f),
            label = { Text(title, fontSize = 15.sp, fontWeight = FontWeight.Normal, color = onSurface) },
            value = {
                if (!value.isNullOrBlank()) {
                    Text(
                        value,
                        modifier = valueAnchor,
                        fontSize = 13.sp,
                        color = onSurfaceMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        )
        if (toggle != null) {
            Spacer(Modifier.width(8.dp))
            app.qsmusic.core.designsystem.component.QsSwitch(toggle, pressed = interaction, offTrack = PlayerPanel.offTrack)
        }
        trailing?.invoke()
        if (toggle == null && showChevron) {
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
