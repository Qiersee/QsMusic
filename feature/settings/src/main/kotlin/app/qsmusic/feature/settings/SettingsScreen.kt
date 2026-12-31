package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.component.SoundSceneSheet
import app.qsmusic.core.designsystem.component.SceneMasterSwitch
import app.qsmusic.core.model.SoundScenes
import app.qsmusic.core.model.PhoneNotices
import app.qsmusic.core.designsystem.component.overlayEnabled
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.PillButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.data.kugou.RewardStatus
import app.qsmusic.core.data.kugou.KugouPass
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.GlassPillButton
import app.qsmusic.core.designsystem.component.LargeTitle
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.SettingsCard
import app.qsmusic.core.designsystem.component.SettingsChoiceRow
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsMenuRow
import app.qsmusic.core.designsystem.component.SettingsReorderList
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsGroupGap
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.data.spotify.SoloistSettings
import app.qsmusic.core.designsystem.component.SettingsSwitchRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.LibraryLayout
import app.qsmusic.core.model.NeteaseProfile
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.supportedFeatures
import coil3.compose.AsyncImage
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.launch


private val NeteaseRed = Color(0xFFE60026)
private val KugouBlue = Color(0xFF0091FF)
private val QqGreen = Color(0xFF31C27C)
private val SystemGray = Color(0xFF8E8E93)
private val SystemBlue = Color(0xFF0A84FF)
private val SystemOrange = Color(0xFFFF9500)
private val SystemPurple = Color(0xFFAF52DE)
private val SystemPink = Color(0xFFFF2D55)
private val SystemGreen = Color(0xFF34C759)

private enum class PlatformCheckState { Checked, Partial, Unchecked }

private fun AppSettings.checkStateFor(source: Source): PlatformCheckState = when {
    isPlatformAllEnabled(source) -> PlatformCheckState.Checked
    isPlatformEnabled(source) -> PlatformCheckState.Partial
    else -> PlatformCheckState.Unchecked
}

@Composable
private fun PlatformCheckBox(
    state: PlatformCheckState,
    accentColor: Color,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val filled = state != PlatformCheckState.Unchecked
    val checkInk = app.qsmusic.core.designsystem.theme.QsColorContrast.pickReadableOnColor(accentColor)
    val bgColor by animateColorAsState(
        targetValue = if (filled) accentColor else Color.Transparent,
        animationSpec = tween(220),
        label = "checkBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (filled) accentColor else Qs.colors.tertiaryLabel.copy(alpha = 0.55f),
        animationSpec = tween(220),
        label = "checkBorder",
    )
    val checkProgress by animateFloatAsState(
        targetValue = if (state == PlatformCheckState.Checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "checkStroke",
    )
    val dashProgress by animateFloatAsState(
        targetValue = if (state == PlatformCheckState.Partial) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "dashStroke",
    )
    val bounce = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (!initialized) {
            initialized = true
        } else {
            bounce.animateTo(0.86f, tween(90, easing = FastOutSlowInEasing))
            bounce.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 520f))
        }
    }

    Box(
        modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = bounce.value
                    scaleY = bounce.value
                },
        ) {
            val radius = 6.5.dp.toPx()
            val strokePx = 1.8.dp.toPx()
            if (bgColor.alpha > 0.01f) {
                drawRoundRect(color = bgColor, cornerRadius = CornerRadius(radius, radius))
            }
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(size.width - strokePx, size.height - strokePx),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(width = strokePx),
            )
            val markStroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            if (checkProgress > 0.01f) {
                val fullPath = Path().apply {
                    moveTo(size.width * 0.24f, size.height * 0.52f)
                    lineTo(size.width * 0.43f, size.height * 0.70f)
                    lineTo(size.width * 0.76f, size.height * 0.32f)
                }
                val partial = Path()
                val pm = PathMeasure()
                pm.setPath(fullPath, false)
                pm.getSegment(0f, pm.length * checkProgress.coerceIn(0f, 1f), partial, true)
                drawPath(partial, color = checkInk, style = markStroke)
            }
            if (dashProgress > 0.01f) {
                val half = size.width * 0.22f * dashProgress.coerceIn(0f, 1f)
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                drawLine(
                    color = checkInk,
                    start = Offset(cx - half, cy),
                    end = Offset(cx + half, cy),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun PlatformAccountRow(
    title: String,
    value: String,
    checkState: PlatformCheckState,
    accentColor: Color,
    onToggleCheck: () -> Unit,
    onClick: () -> Unit,
) {
    val enabled = checkState != PlatformCheckState.Unchecked
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlatformCheckBox(checkState, accentColor, onToggleCheck)
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) Qs.colors.label else Qs.colors.tertiaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (enabled) value else UiText.Disabled(),
            style = MaterialTheme.typography.bodyMedium,
            color = Qs.colors.secondaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 4.dp),
        )
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = Qs.colors.tertiaryLabel,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun MeScreen(
    contentPadding: PaddingValues,
    onLogin: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenLiked: (Playlist) -> Unit,
    onOpenDaily: () -> Unit,
    onOpenRecent: () -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val totalListenMs by viewModel.totalListenMs.collectAsStateWithLifecycle()
    val weeklyStats by viewModel.weeklyStats.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    OnScrollToTop { scrollState.animateScrollTo(0) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Qs.colors.groupedBackground)
            .verticalScroll(scrollState)
            .padding(contentPadding),
    ) {
        LargeTitle(UiText.Me(), thin = true)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(SettingsGroupGap)) {
            WeeklyListenCard(
                summary = weeklyStats,
                totalListenMs = totalListenMs,
                onOpenStats = onOpenStats,
            )
            SettingsGroup {
                SettingsRow(UiText.Downloads(), icon = R.drawable.ic_download, onClick = onOpenDownloads)
            }
            SettingsGroup {
                SettingsRow(UiText.Settings(), icon = R.drawable.ic_settings, onClick = onOpenSettings)
                SettingsDivider()
                SettingsRow(UiText.AboutArtist("QsMusic"), icon = R.drawable.ic_info, onClick = onOpenAbout)
            }
        }
    }
}

@Composable
private fun ProfileCard(profile: NeteaseProfile?, onClick: () -> Unit) {
    SettingsCard(onClick) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_person), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(34.dp))
            profile?.avatarUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                profile?.nickname ?: UiText.SignInTo(UiText.NetEaseMusic()),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = Qs.colors.label,
            )
            Text(
                when {
                    profile == null -> UiText.SignedOut()
                    profile.isVip -> UiText.NeteaseVip()
                    else -> UiText.NetEaseMusic()
                },
                style = MaterialTheme.typography.bodySmall,
                color = Qs.colors.secondaryLabel,
            )
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun SettingsPage(
    title: String,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    actions: @Composable RowScope.(Backdrop) -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollState = rememberScrollState()
    OnScrollToTop { scrollState.animateScrollTo(0) }
    GlassPage(onBack, contentPadding, title = title, background = Qs.colors.groupedBackground, actions = actions) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .searchViewport(scrollState, padding.calculateTopPadding(), padding.calculateBottomPadding())
                .verticalScroll(scrollState)
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsGroupGap),
        ) {
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    openAccounts: Boolean = false,
    onLocate: (SearchPage, String, Int) -> Unit,
    onBack: () -> Unit,
    onPersonalize: () -> Unit,
    onFonts: () -> Unit,
    onPlayerStyle: () -> Unit,
    onMotion: () -> Unit,
    onModels: () -> Unit,
    onLx: () -> Unit,
    onLyrics: () -> Unit,
    onEq: () -> Unit,
    onOpenPlayback: () -> Unit,
    onOpenFloatingLyrics: () -> Unit = {},
    onOpenOffline: () -> Unit = {},
    onOpenPriority: () -> Unit = {},
    onOpenHidden: () -> Unit = {},
    onOpenLogs: () -> Unit = {},
    onOpenAccount: () -> Unit,
    onLogin: () -> Unit,
    onSpotifyLogin: () -> Unit = {},
    onOpenSpotify: () -> Unit = {},
    onKugouLogin: () -> Unit = {},
    onOpenKugou: () -> Unit = {},
    onQqLogin: () -> Unit = {},
    onOpenQq: () -> Unit = {},
    onAppleLogin: () -> Unit = {},
    onOpenApple: () -> Unit = {},
    onOpenYouTube: () -> Unit = {},
    onYouTubeLogin: () -> Unit = {},
    onOpenBilibili: () -> Unit = {},
    onQishuiLogin: () -> Unit = {},
    onOpenQishui: () -> Unit = {},
    onOpenAbout: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val appleLoggedIn by viewModel.appleLoggedIn.collectAsStateWithLifecycle()
    val youtubeLoggedIn by viewModel.youtubeLoggedIn.collectAsStateWithLifecycle()
    val bilibiliProfile by viewModel.bilibiliProfile.collectAsStateWithLifecycle()
    val qishuiProfile by viewModel.qishuiProfile.collectAsStateWithLifecycle()
    val qishuiLoggedIn by viewModel.qishuiLoggedIn.collectAsStateWithLifecycle()
    val spotifyProfile by viewModel.spotifyProfile.collectAsStateWithLifecycle()
    val spotifyLoggedIn by viewModel.spotifyLoggedIn.collectAsStateWithLifecycle()
    val kugouProfile by viewModel.kugouProfile.collectAsStateWithLifecycle()
    val qqProfile by viewModel.qqProfile.collectAsStateWithLifecycle()
    LaunchedEffect(qqProfile?.uin) { if (qqProfile != null) viewModel.refreshQq() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val spotifyId by viewModel.spotifyClient.collectAsStateWithLifecycle()
    var configuring by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    if (configuring) SpotifySetupDialog(spotifyId, onDismiss = { configuring = false }) { id, accepted ->
        configuring = false
        viewModel.enableSpotify(id, accepted) {
            if (spotifyLoggedIn && spotifyId == id) onOpenSpotify() else onSpotifyLogin()
        }
    }
    if (removing) {
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = UiText.SpotifyDisable(),
            message = UiText.SpotifyRemove(),
            confirmLabel = UiText.SpotifyDisable(),
            destructive = true,
            onConfirm = { removing = false; viewModel.disconnectSpotify() },
            onDismissRequest = { removing = false },
        )
    }
    val settingsCtx = LocalContext.current
    val words = androidx.compose.ui.res.stringArrayResource(app.qsmusic.feature.settings.R.array.display_options)
    val style = androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.personalize_title)
    val full = androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.player_style_title)
    val tabs = androidx.compose.ui.res.stringArrayResource(app.qsmusic.feature.settings.R.array.editor_sections)
    fun link(title: String, icon: Int, open: () -> Unit, value: String? = null, terms: String = "") =
        DirectoryRow(title + " " + terms, title, icon, open) { SettingsRow(title, icon = icon, value = value, onClick = open) }
    val groups = listOf(
        DirectorySection(UiText.General(), listOf(
            DirectoryRow(style + " " + UiText.Appearance() + " " + UiText.DarkMode() + " " + UiText.NavigationBar() + " " + UiText.TapActiveTabAgain() + " " + tabs.take(4).joinToString(" ") + " " +
                androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.personalize_accent),
                style, R.drawable.ic_palette, onPersonalize) {
                SettingsRow(style, icon = R.drawable.ic_palette, value = settings.themeMode.label, onClick = onPersonalize) {
                    Box(Modifier.size(18.dp).background(Qs.colors.accent, androidx.compose.foundation.shape.CircleShape))
                }
            },
            link(words[0], app.qsmusic.feature.settings.R.drawable.pref_font, onFonts, settings.personalization.display.size.toString() + "%",
                words.slice(1..8).joinToString(" ")),
            DirectoryRow(UiText.AppLanguage()) { AppLanguageRow() },
        )),
        DirectorySection(UiText.Play(), listOf(
            link(androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.audio_settings),
                R.drawable.ic_music_note, onOpenPlayback, terms = UiText.DefaultQuality() + " " +
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.simultaneous_playback) + " " +
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.app_volume) + " " +
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.auto_switch_source) + " " +
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.skip_unavailable) + " " +
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.crossfade)),
            link(words[35], app.qsmusic.feature.settings.R.drawable.pref_eq, onEq, if (settings.eqEnabled) UiText.On() else UiText.Off(), "EQ"),
            link(androidx.compose.ui.res.stringArrayResource(app.qsmusic.core.data.R.array.alignment_labels)[0],
                R.drawable.ic_download, onModels, terms = "ExecuTorch NeriPlayer 逐字歌词 人声分离 AI " +
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.lyric_remember) + " " +
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.lyric_memories)),
        )),
        DirectorySection(androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.search_player), listOf(
            link(UiText.Lyrics(), R.drawable.ic_lyrics, onLyrics,
                terms = (words.slice(24..26) + listOf(UiText.LyricsAlignment(), UiText.ShowTranslation(),
                    UiText.OpenPlayerWithLyrics(), UiText.ShowLyricsUnderSongTitle(),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.lyrics_scroll_hide_controls),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.player_style_gap),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.player_style_size),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.lyric_adaptive_gap),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.lyric_hide_paused),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.player_letters))).joinToString(" ")),
            link(full, R.drawable.ic_play, onPlayerStyle, terms = tabs[4] + " " + tabs[6] + " " + UiText.AnimatedArtwork()),
            link(words[11], app.qsmusic.feature.settings.R.drawable.pref_motion, onMotion, terms = words.slice(16..23).joinToString(" ") + " Audio Reactive Background " + tabs[10]),
            link(words[31], R.drawable.ic_lyrics, onOpenFloatingLyrics, if (overlayEnabled(settings.desktopLyrics)) UiText.On() else UiText.Off()),
        )),
        DirectorySection(UiText.Library(), listOf(
            DirectoryRow(UiText.LibraryLayout()) {
                SettingsMenuRow(UiText.LibraryLayout(), settings.libraryLayout, LibraryLayout.entries, { it.label }, viewModel::setLibraryLayout, icon = R.drawable.ic_library)
            },
            link(UiText.CacheAndDownloads(), R.drawable.ic_download, onOpenOffline, if (settings.cacheEnabled) UiText.On() else null,
                (listOf(UiText.CacheLimit(), UiText.CacheQuality(), UiText.DownloadQuality(), UiText.ClearCache(),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.cache_auto),
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.cache_manage)) +
                    androidx.compose.ui.res.stringArrayResource(app.qsmusic.feature.settings.R.array.cache_groups)).joinToString(" ")),
            link(UiText.ServicePriority(), R.drawable.ic_reorder, onOpenPriority, settings.playbackPriority.firstOrNull { settings.isPlatformEnabled(it) }?.label),
            link(UiText.PlaylistOrderAndVisibility(), R.drawable.ic_eye_off, onOpenHidden,
                (settings.hiddenPlaylists.size + settings.hiddenRecommendations.size).takeIf { it > 0 }?.toString()),
        )),
        DirectorySection(UiText.Accounts(), listOf(
            DirectoryRow(UiText.NetEaseMusic()) {
                PlatformAccountRow(
                    title = UiText.NetEaseMusic(),
                    value = profile?.nickname ?: UiText.SignedOut(),
                    checkState = settings.checkStateFor(Source.Netease),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { viewModel.togglePlatformEnabled(Source.Netease) },
                    onClick = if (profile == null) onLogin else onOpenAccount,
                )
            },
            DirectoryRow("Spotify") {
                PlatformAccountRow(
                    title = "Spotify",
                    value = if (spotifyLoggedIn) spotifyProfile?.name ?: UiText.SignedIn() else UiText.SignedOut(),
                    checkState = if (spotifyId.isEmpty()) PlatformCheckState.Unchecked else settings.checkStateFor(Source.Spotify),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { if (spotifyId.isNotEmpty()) removing = true else configuring = true },
                    onClick = {
                        when {
                            spotifyId.isEmpty() || !settings.isPlatformEnabled(Source.Spotify) -> configuring = true
                            spotifyLoggedIn -> onOpenSpotify()
                            else -> onSpotifyLogin()
                        }
                    },
                )
            },
            DirectoryRow(UiText.KugouEdition()) {
                PlatformAccountRow(
                    title = UiText.KugouEdition(),
                    value = kugouProfile?.nickname ?: UiText.SignedOut(),
                    checkState = settings.checkStateFor(Source.Kugou),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { viewModel.togglePlatformEnabled(Source.Kugou) },
                    onClick = if (kugouProfile == null) onKugouLogin else onOpenKugou,
                )
            },
            DirectoryRow(UiText.QqMusic()) {
                PlatformAccountRow(
                    title = UiText.QqMusic(),
                    value = if (qqProfile?.expired == true) UiText.SessionExpiredSignInAgain() else qqProfile?.nickname ?: UiText.SignedOut(),
                    checkState = settings.checkStateFor(Source.QQ),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { viewModel.togglePlatformEnabled(Source.QQ) },
                    onClick = if (qqProfile == null || qqProfile?.expired == true) onQqLogin else onOpenQq,
                )
            },
            DirectoryRow("Apple Music") {
                PlatformAccountRow(
                    title = "Apple Music",
                    value = if (appleLoggedIn) UiText.SignedIn() else UiText.SignedOut(),
                    checkState = settings.checkStateFor(Source.AppleMusic),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { viewModel.togglePlatformEnabled(Source.AppleMusic) },
                    onClick = if (appleLoggedIn) onOpenApple else onAppleLogin,
                )
            },
            DirectoryRow("YouTube Music") {
                PlatformAccountRow(
                    title = "YouTube Music",
                    value = if (youtubeLoggedIn) UiText.SignedIn() else UiText.SignedOut(),
                    checkState = settings.checkStateFor(Source.YouTube),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { viewModel.togglePlatformEnabled(Source.YouTube) },
                    onClick = if (youtubeLoggedIn) onOpenYouTube else onYouTubeLogin,
                )
            },
            DirectoryRow(UiText.Bilibili()) {
                PlatformAccountRow(
                    title = UiText.Bilibili(),
                    value = bilibiliProfile?.nickname ?: UiText.SignedOut(),
                    checkState = settings.checkStateFor(Source.Bilibili),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { viewModel.togglePlatformEnabled(Source.Bilibili) },
                    onClick = onOpenBilibili,
                )
            },
            DirectoryRow(UiText.Qishui()) {
                PlatformAccountRow(
                    title = UiText.Qishui(),
                    value = qishuiProfile?.nickname ?: if (qishuiLoggedIn) UiText.SignedIn() else UiText.SignedOut(),
                    checkState = settings.checkStateFor(Source.Qishui),
                    accentColor = Qs.colors.accent,
                    onToggleCheck = { viewModel.togglePlatformEnabled(Source.Qishui) },
                    onClick = if (qishuiLoggedIn) onOpenQishui else onQishuiLogin,
                )
            },
            link(androidx.compose.ui.res.stringArrayResource(app.qsmusic.feature.settings.R.array.lx_labels)[0],
                R.drawable.ic_music_note, onLx, terms = "LX Music"),
        )),
        DirectorySection("QsMusic", buildList {
            add(link(UiText.Logs(), R.drawable.ic_list, onOpenLogs))
            add(link(UiText.About(), R.drawable.ic_info, onOpenAbout, terms = words[32] + " GitHub " +
                androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.about_changelog)))
        }),
    )
    SettingsDirectory(contentPadding, onBack, groups, onLocate, openAccounts = openAccounts,
        extra = { BackupControls() },
        extraTerms = listOf(UiText.BackupTitle(), UiText.BackupExport(), UiText.BackupImport()).joinToString(" "),
    )
}

@Composable
fun PlaybackSettingsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenEq: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showScenes by rememberSaveable { mutableStateOf(false) }
    if (showScenes) SoundSceneSheet(settings.soundScenes, { showScenes = false },
        viewModel::saveScenes, viewModel::previewScenes)
    val eqValue = if (!settings.eqEnabled) UiText.Off() else {
        app.qsmusic.core.data.player.EqPresets.ALL.firstOrNull { it.id.equals(settings.eqPreset, ignoreCase = true) }?.localizedName() ?: UiText.CustomTimer()
    }
    val fadeOptions = listOf(0, 1, 2, 3, 4, 6)
    val formatSeconds: (Int) -> String = { if (it == 0) UiText.Off() else UiText.SecondsShort(it) }
    SettingsPage(androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.audio_settings), contentPadding, onBack) {
        SettingsGroup {
            SettingAnchor("eq") {
                SettingsRow(
                    title = UiText.EqTitle(),
                    value = eqValue,
                    onClick = onOpenEq,
                )
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("scenes") {
                SettingsRow(title = androidx.compose.ui.res.stringResource(R.string.scene_title),
                    onClick = { showScenes = true }) { SceneMasterSwitch(settings.soundScenes, viewModel::saveScenes) }
            }
        }
        SettingsGroup(title = UiText.Play()) {
            SettingAnchor("mix") {
                SettingsSwitchRow(
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.simultaneous_playback),
                    settings.simultaneousPlayback, viewModel::setSimultaneousPlayback,
                )
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("source") {
                SettingsSwitchRow(
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.auto_switch_source),
                    settings.autoSwitchSource, viewModel::setAutoSwitchSource,
                )
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("skip") {
                SettingsSwitchRow(
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.skip_unavailable),
                    settings.autoSkipUnavailable, viewModel::setAutoSkipUnavailable,
                )
            }
            SettingsDivider(withIcon = false)
            val options = androidx.compose.ui.res.stringArrayResource(app.qsmusic.feature.settings.R.array.listening_options)
            SettingAnchor("saving") {
                SettingsSwitchRow(options[1], settings.powerSaving, viewModel::setPowerSaving)
            }
        }
        SettingsGroup(title = androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.volume_transitions)) {
            SettingAnchor("volume") {
                AppVolumeControl(settings.appVolume, viewModel::previewAppVolume, viewModel::setAppVolume)
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("normalize") {
                SettingsSwitchRow(UiText.NormalizeVolume(), settings.loudnessNormalization, viewModel::setLoudnessNormalization)
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("fade") {
                SettingsMenuRow(
                    UiText.PlaybackFade(),
                    settings.fadeDurationSec.let { cur -> fadeOptions.minByOrNull { kotlin.math.abs(it - cur) } ?: 0 },
                    fadeOptions,
                    formatSeconds,
                    viewModel::setFadeDurationSec,
                )
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("cross") {
                SettingsMenuRow(
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.crossfade),
                    settings.crossfadeSec, (0..8).toList(),
                    formatSeconds,
                    viewModel::setCrossfade,
                )
            }
        }
        SettingsGroup(title = androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.queue_group)) {
            SettingAnchor("dim") {
                SettingsSwitchRow(androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.dim_single_track),
                    settings.dimSingleTrack, viewModel::setDimSingleTrack)
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("shuffle") {
                SettingsSwitchRow(androidx.compose.ui.res.stringResource(app.qsmusic.core.designsystem.R.string.shuffle_queue_once),
                    settings.shuffleQueueOnce, viewModel::setShuffleQueueOnce)
            }
        }
        SettingsGroup(title = UiText.DefaultQuality()) {
            val choices = listOf<AudioQuality?>(null) + AudioQuality.entries
            val name: (AudioQuality?) -> String = { it?.label ?: UiText.Automatic() }
            SettingAnchor("wifi") {
                SettingsMenuRow("Wi-Fi", settings.wifiQuality.takeUnless { settings.autoWifiQuality }, choices, name, viewModel::setWifiQuality)
            }
            SettingsDivider(withIcon = false)
            SettingAnchor("cell") {
                SettingsMenuRow(UiText.MobileData(), settings.cellularQuality.takeUnless { settings.autoCellularQuality }, choices, name, viewModel::setCellularQuality)
            }
        }
    }
}

@Composable
fun PrioritySettingsScreen(contentPadding: PaddingValues, onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    SettingsPage(UiText.ServicePriority(), contentPadding, onBack) {
        SettingsGroup(title = UiText.SearchResults()) {
            SettingsReorderList(
                settings.searchPriority, { it.label }, viewModel::setSearchPriority,
                leading = { PlatformLogo(it, size = 20.dp, color = Qs.colors.label) },
            )
        }
        LxPriority()
        SettingsGroup(title = UiText.DefaultPlayback()) {
            SettingsReorderList(
                settings.playbackPriority, { it.label }, viewModel::setPlaybackPriority,
                leading = { PlatformLogo(it, size = 20.dp, color = Qs.colors.label) },
            )
        }
    }
}

@Composable
fun PlatformFeaturesScreen(
    source: Source,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val features = source.supportedFeatures()
    SettingsPage(UiText.EnabledFeatures(), contentPadding, onBack) {
        SettingsGroup(title = source.label) {
            features.forEachIndexed { i, feature ->
                if (i > 0) SettingsDivider(withIcon = false)
                SettingsSwitchRow(
                    title = feature.label,
                    checked = settings.isFeatureEnabled(source, feature),
                    onCheckedChange = { viewModel.setPlatformFeature(source, feature, it) },
                )
            }
        }
    }
}

@Composable
fun NeteaseAccountScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    SettingsPage(
        title = UiText.NetEaseMusic(),
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        ProfileCard(profile, onClick = {})
        if (profile != null) {
            SettingsGroup {
                SettingsRow(UiText.SignOut(), icon = R.drawable.ic_logout, destructive = true, onClick = { confirm = true })
            }
        }
    }
    if (confirm) {
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = UiText.SignOutConfirm(UiText.NetEaseMusic()),
            confirmLabel = UiText.SignOut(),
            destructive = true,
            onConfirm = { viewModel.logoutNetease(); confirm = false; onBack() },
            onDismissRequest = { confirm = false },
        )
    }
}

private data class OpenSourceCredit(val name: String, val license: String, val url: String)

private val OpenSourceCredits = listOf(
    OpenSourceCredit("AndroidLiquidGlass (Backdrop)", "Apache-2.0", "https://github.com/Kyant0/AndroidLiquidGlass"),
    OpenSourceCredit("Glasmio", "Apache-2.0", "https://github.com/NEORUAA/Glasmio"),
    OpenSourceCredit("Lelonio / Square (Soloist Runtime)", "GPL-3.0", "https://github.com/Lelonio/Square"),
    OpenSourceCredit("Mochi Compose", "Reference", "https://github.com/feice11/mochi-compose"),
    OpenSourceCredit("NeriPlayer · NVS-M / NVS-P", "Models", "https://github.com/cwuom/NeriPlayer/releases/tag/vocal-separation-v4"),
    OpenSourceCredit("fbjni", "Apache-2.0", "https://github.com/facebookincubator/fbjni"),
    OpenSourceCredit("SoLoader · NativeLoader", "Apache-2.0", "https://github.com/facebook/SoLoader"),
    OpenSourceCredit("PyTorch ExecuTorch", "BSD-3", "https://github.com/pytorch/executorch"),
    OpenSourceCredit("cwuom / neri-lyric-alignment", "GPL-3.0 / CC BY-NC-SA 4.0", "https://github.com/cwuom/neri-lyric-alignment"),
    OpenSourceCredit("ONNX Runtime", "MIT", "https://github.com/microsoft/onnxruntime"),
    OpenSourceCredit("UVR MDX-Net Models", "MIT", "https://github.com/Anjok07/ultimatevocalremovergui"),
    OpenSourceCredit("sherpa-onnx", "Apache-2.0", "https://github.com/k2-fsa/sherpa-onnx"),
    OpenSourceCredit("jump3r", "LGPL-2.1-or-later", "https://git.iem.at/sciss/jump3r"),
    OpenSourceCredit("Jetpack Compose & AndroidX", "Apache-2.0", "https://developer.android.com/jetpack/compose"),
    OpenSourceCredit("AndroidX Media3 (ExoPlayer)", "Apache-2.0", "https://github.com/androidx/media"),
    OpenSourceCredit("Coil 3", "Apache-2.0", "https://github.com/coil-kt/coil"),
    OpenSourceCredit("OkHttp", "Apache-2.0", "https://github.com/square/okhttp"),
    OpenSourceCredit("Kotlin Coroutines & Serialization", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    OpenSourceCredit("Dagger Hilt", "Apache-2.0", "https://dagger.dev/hilt/"),
    OpenSourceCredit("ZXing", "Apache-2.0", "https://github.com/zxing/zxing"),
    OpenSourceCredit("LRCLIB", "MIT", "https://lrclib.net"),
    OpenSourceCredit("L-1124 / QQMusicApi", "GPL-3.0", "https://github.com/L-1124/QQMusicApi"),
    OpenSourceCredit("margbug01 / MySpotify", "AGPL-3.0", "https://github.com/margbug01/MySpotify"),
    OpenSourceCredit("mytv-android / myMusic", "AGPL-3.0", "https://github.com/mytv-android/myMusic"),
    OpenSourceCredit("KuGouMusicApi", "MIT", "https://github.com/MakcRe/KuGouMusicApi"),
    OpenSourceCredit("MoeKoeMusic", "GPL-2.0", "https://github.com/MoeKoeMusic/MoeKoeMusic"),
    OpenSourceCredit("NeteaseCloudMusicApiEnhanced", "MIT", "https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced"),
    OpenSourceCredit("Metrolist", "GPL-3.0", "https://github.com/MetrolistGroup/Metrolist"),
    OpenSourceCredit("BBPlayer", "GPL-3.0", "https://github.com/bbplayer-app/BBPlayer"),
    OpenSourceCredit("NeriPlayer", "GPL-3.0", "https://github.com/cwuom/NeriPlayer"),
    OpenSourceCredit("shiaho777 / qsyy", "Reference", "https://github.com/shiaho777/qsyy"),
)

private const val GITHUB_REPO_URL = "https://github.com/Qiersee/QsMusic"
private const val GITHUB_RELEASES_API = "https://api.github.com/repos/Qiersee/QsMusic/releases?per_page=10"

private data class ReleaseInfo(val tag: String, val title: String, val notes: String, val url: String, val prerelease: Boolean = false)

private suspend fun fetchLatestRelease(): ReleaseInfo? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val conn = (java.net.URL(GITHUB_RELEASES_API).openConnection() as java.net.HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "QsMusic-Android")
    }
    try {
        if (conn.responseCode !in 200..299) return@withContext null
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = org.json.JSONArray(text)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val tag = obj.optString("tag_name").trim()
            if (tag.isEmpty()) continue
            val title = obj.optString("name").trim().ifEmpty { tag }
            val body = obj.optString("body").trim()
            val url = obj.optString("html_url").trim().ifEmpty { "$GITHUB_REPO_URL/releases" }
            val pre = obj.optBoolean("prerelease", false)
            return@withContext ReleaseInfo(tag = tag, title = title, notes = body, url = url, prerelease = pre)
        }
        null
    } finally {
        conn.disconnect()
    }
}

private fun isNewerRelease(remoteTag: String, currentVersion: String): Boolean {
    val r = remoteTag.removePrefix("v").removePrefix("V").trim()
    val c = currentVersion.removePrefix("v").removePrefix("V").trim()
    if (r.isEmpty() || r.equals(c, ignoreCase = true)) return false
    fun parseParts(v: String): Pair<List<Int>, Int> {
        val main = v.substringBefore('-').substringBefore(".b").substringBefore("b")
        val nums = Regex("\\d+").findAll(main).map { it.value.toIntOrNull() ?: 0 }.toList()
        val betaNum = Regex("(?:\\.b|beta|b)(\\d+)", RegexOption.IGNORE_CASE).find(v)?.groupValues?.get(1)?.toIntOrNull()
        val devNum = Regex("dev(\\d+)", RegexOption.IGNORE_CASE).find(v)?.groupValues?.get(1)?.toIntOrNull()
        val rank = when {
            betaNum != null -> betaNum
            devNum != null -> -10000 + devNum
            else -> Int.MAX_VALUE
        }
        return nums to rank
    }
    val (rNums, rRank) = parseParts(r)
    val (cNums, cRank) = parseParts(c)
    val len = maxOf(rNums.size, cNums.size)
    for (i in 0 until len) {
        val rv = rNums.getOrElse(i) { 0 }
        val cv = cNums.getOrElse(i) { 0 }
        if (rv != cv) return rv > cv
    }
    return rRank > cRank
}

@Composable
fun AboutScreen(
    contentPadding: PaddingValues,
    onUpdateAvailable: (app.qsmusic.core.data.update.ReleaseInfo) -> Unit,
    onOpenChangelog: () -> Unit,
    onBack: () -> Unit,
    onOpenDisclaimer: () -> Unit = {},
    onOpenFeedback: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val version = versionName()
    var checkingUpdate by remember { mutableStateOf(false) }
    val appIcon = remember {
        runCatching { context.packageManager.getApplicationIcon(context.packageName).toBitmap(256, 256).asImageBitmap() }.getOrNull()
    }
    SettingsPage(UiText.About(), contentPadding, onBack) {
        Column(
            Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(92.dp).clip(RoundedCornerShape(22.dp)).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
                appIcon?.let { Image(it, UiText.QsmusicIcon(), Modifier.fillMaxSize()) }
            }
            Text("QsMusic", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Qs.colors.label)
            if (version.isNotBlank()) {
                Text(if (version.startsWith("dev ")) version else "v$version", style = MaterialTheme.typography.bodyMedium, color = Qs.colors.secondaryLabel)
            }
        }
        SettingsGroup {
            SettingAnchor("feedback") {
                FeedbackRow(onOpenFeedback)
            }
            SettingsDivider()
            SettingsRow(
                title = "GitHub",
                value = "Qiersee/QsMusic",
                icon = R.drawable.ic_share,
                onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(GITHUB_REPO_URL))
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
            )
            SettingsDivider()
            SettingAnchor("update") {
                SettingsRow(
                    title = UiText.UpdateCheck(),
                    icon = R.drawable.ic_download,
                    onClick = {
                        if (checkingUpdate) return@SettingsRow
                        checkingUpdate = true
                        scope.launch {
                            val release = runCatching { app.qsmusic.core.data.update.UpdateChecker.fetchLatestRelease() }.getOrNull()
                            checkingUpdate = false
                            when {
                                release == null -> app.qsmusic.core.model.PhoneNotices.show(UiText.UpdateCheckFailed(), app.qsmusic.core.model.PhoneNotices.Kind.Error)
                                app.qsmusic.core.data.update.UpdateChecker.isNewerRelease(release.tag, version) -> onUpdateAvailable(release)
                                else -> app.qsmusic.core.model.PhoneNotices.show(UiText.UpToDate(), app.qsmusic.core.model.PhoneNotices.Kind.Done)
                            }
                        }
                    },
                    trailing = {
                        if (checkingUpdate) {
                            CircularProgressIndicator(
                                color = Qs.colors.secondaryLabel,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                )
            }
            SettingsDivider()
            SettingAnchor("changes") {
                SettingsRow(
                    title = androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.about_changelog),
                    icon = R.drawable.ic_list,
                    onClick = onOpenChangelog,
                )
            }
            SettingsDivider()
            SettingAnchor("autoUpdate") {
                SettingsSwitchRow(UiText.AutoUpdates(), settings.autoCheckUpdates, viewModel::setAutoCheckUpdates, reserveIcon = true)
            }
            SettingsDivider()
            SettingAnchor("skipReleaseNotes") {
                SettingsSwitchRow(
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.skip_release_notes),
                    settings.skipReleaseNotes, viewModel::setSkipReleaseNotes, reserveIcon = true,
                )
            }
            SettingsDivider()
            SettingAnchor("skipWelcome") {
                SettingsSwitchRow(
                    androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.skip_special_welcome),
                    settings.skipWelcome, viewModel::setSkipWelcome, reserveIcon = true,
                )
            }
            SettingsDivider()
            SettingAnchor("disclaimer") {
                SettingsRow(
                    title = UiText.Disclaimer(),
                    icon = R.drawable.ic_info,
                    onClick = onOpenDisclaimer,
                )
            }
        }
        SettingsGroup(title = UiText.OpenSourceProjects()) {
            OpenSourceCredits.forEachIndexed { idx, item ->
                if (idx > 0) SettingsDivider(withIcon = false)
                SettingsRow(
                    title = item.name,
                    value = item.license,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(item.url))
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(width = 86.dp, height = 28.dp)) {
                Image(
                    painter = painterResource(R.drawable.sig_qiersee_text),
                    contentDescription = "qiersee.",
                    contentScale = ContentScale.Fit,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Qs.colors.label),
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painter = painterResource(R.drawable.sig_qiersee_dot),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
fun DisclaimerScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    val clauses = remember {
        listOf(
            "软件性质" to "QsMusic 是一款免费、开源的第三方音乐聚合播放客户端，仅供个人学习、研究与技术交流使用，不用于任何商业用途。",
            "内容与版权" to "本软件不存储、不缓存分发、不提供任何受版权保护的音频、视频、封面或歌词文件。所有媒体内容与账号数据均直接来源于用户自行登录或公开访问的第三方音乐平台，相关版权归原权利人及对应平台所有。",
            "离线缓存与下载" to "边听边存与离线下载功能仅供个人在已合法获得访问授权的前提下进行本地离线播放，严禁将下载或缓存的音频文件用于二次传播、共享、售卖或任何商业用途。请遵守当地版权法律法规及平台服务条款，并在不再具备授权时及时删除本地文件。",
            "合规使用" to "请尊重音乐创作者与版权方权益，支持正版音乐服务。使用本软件时，请遵守所在地法律法规以及各第三方音乐平台的服务条款，严禁将本软件用于任何商业盈利、盗版传播或侵权用途。",
            "责任边界" to "第三方平台的接口可用性、账号安全及服务变更均不受本软件控制。因使用本软件或接入第三方服务所产生的任何直接或间接风险与责任，均由使用者自行承担。",
        )
    }
    SettingsPage(UiText.Disclaimer(), contentPadding, onBack) {
        SettingsGroup {
            clauses.forEachIndexed { idx, (heading, body) ->
                if (idx > 0) SettingsDivider(withIcon = false)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        heading,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.label,
                    )
                    Text(
                        body,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 21.sp,
                        color = Qs.colors.secondaryLabel,
                    )
                }
            }
        }
        Spacer(Modifier.height(36.dp))
    }
}

@Composable
private fun versionName(): String {
    val context = LocalContext.current
    return remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
}

@Composable
fun SpotifyAccountScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val profile by viewModel.spotifyProfile.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    SettingsPage(
        title = "Spotify",
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        SettingsCard({}) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_person), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(34.dp))
                profile?.avatarUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(profile?.name ?: "Spotify", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = Qs.colors.label)
                Text(when (profile?.premium) {
                    true -> "Spotify Premium"
                    false -> "Spotify Free"
                    null -> "Spotify"
                }, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            }
        }
        SoloistRow(profile?.id)
        SettingsGroup {
            SettingsRow(UiText.SignOut(), icon = R.drawable.ic_logout, destructive = true, onClick = { confirm = true })
        }
    }
    if (confirm) {
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = UiText.SignOutConfirm("Spotify"),
            confirmLabel = UiText.SignOut(),
            destructive = true,
            onConfirm = { viewModel.logoutSpotify(); confirm = false; onBack() },
            onDismissRequest = { confirm = false },
        )
    }
}

@Composable
fun KugouAccountScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val profile by viewModel.kugouProfile.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    SettingsPage(
        title = UiText.KugouMusic(),
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        SettingsCard({}) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_person), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(34.dp))
                profile?.avatarUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(profile?.nickname ?: UiText.KugouMusic(), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = Qs.colors.label)
                Text(UiText.KugouConcept(), style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            }
        }
        profile?.userId?.let { uid ->
            val rewards by viewModel.kugouRewards.collectAsStateWithLifecycle()
            val labels = androidx.compose.ui.res.stringArrayResource(app.qsmusic.feature.settings.R.array.kugou_rewards)
            LaunchedEffect(uid) {
                while (true) {
                    viewModel.refreshKugouRewards(uid).join()
                    val now = java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))
                    val boundary = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                    kotlinx.coroutines.delay(java.time.Duration.between(now, boundary).toMillis() + 500)
                }
            }
            fun status(pass: KugouPass?): String = when {
                pass == null -> "—"
                !pass.active -> labels[2]
                pass.expiresAt == null -> labels[3]
                else -> java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                    .format(java.util.Date(requireNotNull(pass.expiresAt)))
            }
            SettingsGroup {
                SettingsRow(labels[0], value = status(rewards.concept))
                SettingsDivider(withIcon = false)
                SettingsRow(labels[1], value = status(rewards.listening))
            }
            SettingsGroup {
                val ready = rewards.status == RewardStatus.Ready || rewards.status == RewardStatus.Failed
                val title = when (rewards.status) {
                    RewardStatus.Ready -> labels[4]
                    RewardStatus.Pending -> labels[5]
                    RewardStatus.Received -> labels[6]
                    RewardStatus.OfficialApp -> labels[7]
                    RewardStatus.Login -> labels[8]
                    RewardStatus.Failed -> labels[9]
                }
                SettingsRow(title, showChevron = false,
                    onClick = if (ready) ({ viewModel.claimKugou(uid) }) else null) {
                    if (rewards.status == RewardStatus.Pending)
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = KugouBlue, strokeWidth = 2.dp)
                }
                SettingsDivider(withIcon = false)
                SettingsSwitchRow(labels[10], rewards.automatic, { viewModel.setKugouAuto(uid, it) })
            }
        }
        SettingsGroup {
            SettingsRow(UiText.SignOut(), icon = R.drawable.ic_logout, destructive = true, onClick = { confirm = true })
        }
    }
    if (confirm) {
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = UiText.SignOutConfirm(UiText.KugouMusic()),
            confirmLabel = UiText.SignOut(),
            destructive = true,
            onConfirm = { viewModel.logoutKugou(); confirm = false; onBack() },
            onDismissRequest = { confirm = false },
        )
    }
}

@Composable
fun QqAccountScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val profile by viewModel.qqProfile.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    SettingsPage(
        title = UiText.QqMusic(),
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        SettingsCard({}) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_person), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(profile?.nickname ?: UiText.QqMusic(), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = Qs.colors.label)
                Text(profile?.uin?.let { "QQ $it" + if (profile?.vip == true) "  ·  VIP" else "" } ?: UiText.QqMusic(), style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            }
        }
        SettingsGroup {
            SettingsRow(UiText.SignOut(), icon = R.drawable.ic_logout, destructive = true, onClick = { confirm = true })
        }
    }
    if (confirm) {
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = UiText.SignOutConfirm(UiText.QqMusic()),
            confirmLabel = UiText.SignOut(),
            destructive = true,
            onConfirm = { viewModel.logoutQq(); confirm = false; onBack() },
            onDismissRequest = { confirm = false },
        )
    }
}

@Composable
fun AppleMusicLoginScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    var launched by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val url = "https://music.apple.com/${viewModel.appleStorefront}/browse"
    val launcher = rememberLauncherForActivityResult(AppleMusicLoginActivity.Contract()) { ok ->
        when (ok) {
            true -> { viewModel.onAppleLoggedIn(); onLoggedIn() }
            false -> onBack()
            null -> failed = true
        }
    }
    LaunchedEffect(Unit) {
        if (!launched) { launched = true; launcher.launch(url) }
    }
    SettingsPage(
        title = "Apple Music",
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (failed) {
                Text("Apple Music: " + UiText.SignInPageClosedUnexpectedlyTryAgain(), style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                PillButton(UiText.Retry(), onClick = { failed = false; launcher.launch(url) })
            } else {
                CircularProgressIndicator(color = Qs.colors.action)
            }
        }
    }
}

@Composable
fun AppleMusicAccountScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    var confirm by remember { mutableStateOf(false) }
    SettingsPage(
        title = "Apple Music",
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        SettingsCard({}) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
                PlatformLogo(Source.AppleMusic, size = 34.dp, color = Qs.colors.label)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Apple Music", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = Qs.colors.label)
                Text(viewModel.appleStorefront.uppercase(), style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            }
        }
        SettingsGroup {
            SettingsRow(UiText.SignOut(), icon = R.drawable.ic_logout, destructive = true, onClick = { confirm = true })
        }
    }
    if (confirm) {
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = UiText.SignOutConfirm("Apple Music"),
            confirmLabel = UiText.SignOut(),
            destructive = true,
            onConfirm = { viewModel.logoutApple(); confirm = false; onBack() },
            onDismissRequest = { confirm = false },
        )
    }
}

@Composable
fun YouTubeLoginScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    var launched by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(AppleMusicLoginActivity.YouTubeContract()) { ok ->
        when (ok) {
            true -> { viewModel.onYouTubeLoggedIn(); onLoggedIn() }
            false -> onBack()
            null -> failed = true
        }
    }
    LaunchedEffect(Unit) {
        if (!launched) { launched = true; launcher.launch(Unit) }
    }
    SettingsPage(
        title = "YouTube Music",
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (failed) {
                Text(UiText.SignInPageClosedUnexpectedlyTryAgain(), style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                PillButton(UiText.Retry(), onClick = { failed = false; launcher.launch(Unit) })
            } else {
                CircularProgressIndicator(color = Qs.colors.action)
            }
        }
    }
}

@Composable
fun YouTubeAccountScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    var confirm by remember { mutableStateOf(false) }
    SettingsPage(
        title = "YouTube Music",
        contentPadding = contentPadding,
        onBack = onBack,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) {
        SettingsCard({}) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(Qs.colors.fill), contentAlignment = Alignment.Center) {
                PlatformLogo(Source.YouTube, size = 34.dp, color = Qs.colors.label)
            }
            Spacer(Modifier.width(14.dp))
            Text("YouTube Music", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = Qs.colors.label, modifier = Modifier.weight(1f))
        }
        SettingsGroup {
            SettingsRow(UiText.SignOut(), icon = R.drawable.ic_logout, destructive = true, onClick = { confirm = true })
        }
    }
    if (confirm) {
        app.qsmusic.core.designsystem.component.QsConfirmSheet(
            title = UiText.SignOutConfirm("YouTube Music"),
            confirmLabel = UiText.SignOut(),
            destructive = true,
            onConfirm = { viewModel.logoutYouTube(); confirm = false; onBack() },
            onDismissRequest = { confirm = false },
        )
    }
}

@Composable
fun HiddenPlaylistsScreen(contentPadding: PaddingValues, onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val lists by viewModel.displayLists.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    LaunchedEffect(profile?.userId) { viewModel.loadDisplayLists() }
    val hidden = settings.hiddenPlaylists.map { it.id }.toSet()
    val missing = settings.hiddenPlaylists.filterNot { p -> lists.any { it.id == p.id } }
    var leaving by remember { mutableStateOf(emptySet<String>()) }
    SettingsPage(UiText.PlaylistOrderAndVisibility(), contentPadding, onBack) {
        SettingsGroup(title = UiText.ForYou()) {
            SettingsReorderList(settings.recommendationOrder, { it.label }, viewModel::setRecommendationOrder,
                leading = { PlatformLogo(it, size = 20.dp, color = Qs.colors.label) },
                trailing = { src ->
                    val visible = src !in settings.hiddenRecommendations
                    Text(if (visible) UiText.Show() else UiText.Hide(), color = if (visible) Qs.colors.action else Qs.colors.secondaryLabel,
                        modifier = Modifier.clickable { viewModel.toggleRecommendation(src) }.padding(8.dp))
                })
        }
        SettingsGroup(title = UiText.TrendingNow()) {
            SettingsReorderList(settings.chartOrder, { it.label }, viewModel::setChartOrder,
                leading = { PlatformLogo(it, size = 20.dp, color = Qs.colors.label) },
                trailing = { src ->
                    val visible = src !in settings.hiddenCharts
                    Text(if (visible) UiText.Show() else UiText.Hide(), color = if (visible) Qs.colors.action else Qs.colors.secondaryLabel,
                        modifier = Modifier.clickable { viewModel.toggleChart(src) }.padding(8.dp))
                })
        }
        listOf(true, false).forEach { liked ->
            val rows = lists.filter { it.isLiked == liked }
            if (rows.isNotEmpty()) SettingsGroup(title = if (liked) UiText.HomeAndLibraryLikedSongs() else UiText.LibraryServicePlaylists()) {
                SettingsReorderList(rows, { it.name }, { viewModel.saveOrder(it, liked) },
                    leading = { PlatformLogo(it.source, size = 20.dp, color = Qs.colors.label) },
                    trailing = { p ->
                        val visible = p.id !in hidden
                        Text(if (visible) UiText.Show() else UiText.Hide(), color = if (visible) Qs.colors.action else Qs.colors.secondaryLabel,
                            modifier = Modifier.clickable { viewModel.hideList(p, visible) }.padding(8.dp))
                    })
            }
        }
        if (lists.isEmpty() && missing.isEmpty()) SettingsGroup { Text(UiText.NoPlaylistsToSort(), Modifier.padding(16.dp), color = Qs.colors.secondaryLabel) }
        if (missing.isNotEmpty()) {
            SettingsGroup(title = UiText.OtherHiddenPlaylists()) {
                missing.forEachIndexed { i, p ->
                    androidx.compose.runtime.key(p.id) {
                        val shown = p.id !in leaving
                        androidx.compose.animation.AnimatedVisibility(
                            visible = shown,
                            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                            exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.spring(stiffness = 500f)) + androidx.compose.animation.fadeOut(),
                        ) {
                            Column {
                                if (i > 0) SettingsDivider(withIcon = false)
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    app.qsmusic.core.designsystem.component.Artwork(p.coverUrl, 40.dp, corner = 6.dp)
                                    Text(p.name, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(
                                        UiText.Restore(),
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                        color = Qs.colors.action,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable { leaving = leaving + p.id }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                        LaunchedEffect(shown) {
                            if (!shown) {
                                kotlinx.coroutines.delay(320)
                                viewModel.unhidePlaylist(p)
                                leaving = leaving - p.id
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppLanguageRow() {
    val context = LocalContext.current
    val activity = androidx.activity.compose.LocalActivity.current
    val current = app.qsmusic.core.data.AppLanguage.tag(context)
    val choices = linkedMapOf(
        "" to UiText.SystemDefault(),
        "zh-Hans" to "简体中文",
        "zh-Hant" to "繁體中文",
        "en" to "English",
        "ja" to "日本語",
        "ko" to "한국어",
        "fr" to "Français",
        "de" to "Deutsch",
        "es" to "Español",
        "ru" to "Русский",
        "pt" to "Português",
    )
    SettingsMenuRow(
        title = UiText.AppLanguage(),
        value = current,
        options = choices.keys.toList(),
        label = { choices[it] ?: it },
        onSelect = { tag ->
            if (tag != current) app.qsmusic.core.data.AppLanguage.select(context, tag) { activity?.recreate() }
        },
        icon = app.qsmusic.feature.settings.R.drawable.pref_language,
    )
}

@Composable
private fun AppVolumeControl(percent: Int, preview: (Int?) -> Unit, save: (Int) -> Unit) {
    val title = androidx.compose.ui.res.stringResource(app.qsmusic.feature.settings.R.string.app_volume)
    var drag by remember { mutableStateOf<Int?>(null) }
    var released by remember { mutableStateOf<Int?>(null) }
    androidx.compose.runtime.LaunchedEffect(percent, released) {
        if (released == percent) released = null
    }
    val value = drag ?: released ?: percent
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { preview(null) } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label)
            Text("$value%", style = MaterialTheme.typography.bodyMedium, color = Qs.colors.secondaryLabel)
        }
        app.qsmusic.core.designsystem.component.QsLevelBar(
            value = value.toFloat(),
            valueRange = 0f..100f,
            onValueChange = { raw ->
                val next = (raw + .5f).toInt().coerceIn(0, 100)
                if (next != drag) {
                    drag = next
                    preview(next)
                }
            },
            onValueChangeFinished = { drag?.let { released = it; save(it) }; drag = null },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
        )
    }
}
