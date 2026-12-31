package app.qsmusic.navigation

import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.withFrameNanos
import app.qsmusic.core.designsystem.component.rememberReducedMotion
import app.qsmusic.core.model.UiText

import android.net.Uri
import androidx.core.net.toUri
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import app.qsmusic.core.designsystem.component.liquidGlass
import app.qsmusic.core.designsystem.component.liquid.LiquidTabMenu
import app.qsmusic.core.designsystem.component.liquid.TabMenuButtonSize
import app.qsmusic.core.model.NavStyle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.component.qsFocusRing
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable as navComposable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.ContextMenuHost
import app.qsmusic.core.designsystem.component.MorphMenuHost
import app.qsmusic.core.designsystem.component.SheetHost
import app.qsmusic.core.designsystem.component.qsBackdropSource
import app.qsmusic.core.designsystem.component.LocalSharedTransition
import app.qsmusic.core.designsystem.component.LocalNavAnimatedScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.ExperimentalSharedTransitionApi
import app.qsmusic.core.designsystem.component.GlassIconButton
import app.qsmusic.core.designsystem.component.GlassMiniPlayer
import app.qsmusic.core.designsystem.component.GlassTab
import app.qsmusic.core.designsystem.component.LocalScrollToTopEvents
import app.qsmusic.core.designsystem.component.MiniPlayerHeight
import kotlinx.coroutines.flow.MutableSharedFlow
import app.qsmusic.core.designsystem.component.liquid.LiquidTabScale
import app.qsmusic.core.designsystem.component.ProvideGlasmio
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import io.github.neoruaa.glasmio.icons.GlasmioIconResolver
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.ui.NavigationBarSurfaceHeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import app.qsmusic.core.designsystem.component.planDesignBRow
import app.qsmusic.core.designsystem.theme.GlassContrastPolicy
import androidx.compose.runtime.State
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.feature.artist.AlbumScreen
import app.qsmusic.feature.artist.AlbumViewModel
import app.qsmusic.feature.artist.ArtistScreen
import app.qsmusic.feature.artist.ArtistSongsScreen
import app.qsmusic.feature.artist.ArtistViewModel
import app.qsmusic.feature.home.HomeList
import app.qsmusic.feature.home.HomeScreen
import app.qsmusic.feature.home.TrackListScreen
import app.qsmusic.feature.home.TrackListViewModel
import app.qsmusic.feature.library.DailyArchiveDetailScreen
import app.qsmusic.feature.library.DailyArchiveDetailViewModel
import app.qsmusic.feature.library.DailyArchiveListScreen
import app.qsmusic.feature.library.LibraryScreen
import app.qsmusic.feature.library.PlaylistScreen
import app.qsmusic.feature.library.PlaylistViewModel
import app.qsmusic.feature.player.NowPlayingHost
import app.qsmusic.feature.player.PlayerViewModel
import app.qsmusic.feature.player.rememberNowPlayingController
import app.qsmusic.feature.search.SearchScreen
import app.qsmusic.AppViewModel
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.TabReselect
import app.qsmusic.feature.settings.AboutScreen
import app.qsmusic.feature.settings.DisclaimerScreen
import app.qsmusic.feature.settings.KugouAccountScreen
import app.qsmusic.feature.settings.KugouLoginScreen
import app.qsmusic.feature.settings.ListeningStatsScreen
import app.qsmusic.feature.settings.MeScreen
import app.qsmusic.feature.settings.NeteaseAccountScreen
import app.qsmusic.feature.settings.NeteaseLoginScreen
import app.qsmusic.feature.settings.PlatformFeaturesScreen
import app.qsmusic.feature.settings.QqAccountScreen
import app.qsmusic.feature.settings.AppleMusicLoginScreen
import app.qsmusic.feature.settings.AppleMusicAccountScreen
import app.qsmusic.feature.settings.QqLoginScreen
import app.qsmusic.feature.settings.SpotifyAccountScreen
import app.qsmusic.feature.settings.SpotifyLoginScreen
import app.qsmusic.feature.settings.PlaybackSettingsScreen
import app.qsmusic.feature.settings.SettingsScreen
import app.qsmusic.feature.settings.SearchPage
import app.qsmusic.feature.settings.SearchDestination
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

private fun String.withLxRoute(id: String?) = if (id == null) this else "$this?lxId=${Uri.encode(id)}"

private object Routes {
    const val HOME = "home"
    const val PLATFORMS = "platforms"
    const val LIBRARY = "library"
    const val SEARCH = "search"
    const val PLATFORM_SEARCH_ARG = "source"
    const val PLATFORM_SEARCH = "search/platform/{$PLATFORM_SEARCH_ARG}"
    fun platformSearch(source: Source) = "search/platform/${source.name}"
    const val RECOGNIZE = "search/recognize"
    const val ME = "me"
    const val SETTINGS = "settings"
    const val DISPLAY = "settings/display"
    const val LYRIC_EFFECTS = "settings/effects/lyrics"
    const val EFFECTS = "settings/effects"
    const val PLAYER_STYLE = "settings/player-style"
    const val PERSONALIZE = "settings/personalize"
    const val SETTINGS_PLAYBACK = "settings/playback"
    const val SETTINGS_FLOATING_LYRICS = "settings/floating_lyrics"
    const val SETTINGS_EQ = "settings/eq"
    const val LYRIC_MEMORIES = "settings/lyric_memories"
    const val SETTINGS_OFFLINE = "settings/offline"
    const val DOWNLOADS = "downloads"
    const val SETTINGS_PRIORITY = "settings/priority"
    const val SETTINGS_HIDDEN = "settings/hidden"
    const val FEEDBACK = "settings/feedback"
    const val SETTINGS_LOGS = "settings/logs"
    const val SETTINGS_ACCOUNT = "settings/netease"
    const val STATS = "stats"
    const val DAILY_ARCHIVES = "daily/archives"
    const val DAILY_ARCHIVE_DETAIL = "daily/archive/{${DailyArchiveDetailViewModel.DATE_ARG}}?autoPlay={${DailyArchiveDetailViewModel.AUTO_PLAY_ARG}}"
    fun dailyArchiveDetail(date: String, autoPlay: Boolean = false) = "daily/archive/${Uri.encode(date)}?autoPlay=$autoPlay"
    const val ABOUT = "settings/about"
    const val DISCLAIMER = "settings/about/disclaimer"
    const val NETEASE_LOGIN = "netease/login"
    const val SPOTIFY_LOGIN = "spotify/login"
    const val SPOTIFY_ACCOUNT = "spotify/account"
    const val KUGOU_LOGIN = "kugou/login"
    const val KUGOU_ACCOUNT = "kugou/account"
    const val QQ_LOGIN = "qq/login"
    const val QQ_ACCOUNT = "qq/account"
    const val APPLE_LOGIN = "apple/login"
    const val APPLE_ACCOUNT = "apple/account"
    const val YOUTUBE_LOGIN = "youtube/login"
    const val YOUTUBE_ACCOUNT = "youtube/account"
    const val BILIBILI_SETTINGS = "bilibili/settings"
    const val BILIBILI_LOGIN = "bilibili/login"
    const val QISHUI_LOGIN = "qishui/login"
    const val QISHUI_ACCOUNT = "qishui/account"
    const val PLATFORM_FEATURES_ARG = "source"
    const val PLATFORM_FEATURES = "settings/platform/{$PLATFORM_FEATURES_ARG}"
    fun platformFeatures(source: Source) = "settings/platform/${source.name}"
    const val PLAYLIST = "playlist/{${PlaylistViewModel.PLAYLIST_ID_ARG}}?lxId={lxId}"
    fun playlist(id: String) = "playlist/${Uri.encode(id)}"
    const val ARTIST = "artist/{${ArtistViewModel.ARTIST_ID_ARG}}?lxId={lxId}"
    fun artist(id: String) = "artist/${Uri.encode(id)}"
    const val ARTIST_SONGS = "artist/{${ArtistViewModel.ARTIST_ID_ARG}}/songs?lxId={lxId}"
    fun artistSongs(id: String) = "artist/${Uri.encode(id)}/songs"
    const val BILI_UP = "bili/up/{${app.qsmusic.feature.artist.BiliUpViewModel.UID_ARG}}?name={${app.qsmusic.feature.artist.BiliUpViewModel.NAME_ARG}}"
    fun biliUp(uid: String, name: String = "") = "bili/up/${Uri.encode(uid)}?name=${Uri.encode(name)}"
    const val ALBUM = "album/{${AlbumViewModel.ALBUM_ID_ARG}}?lxId={lxId}"
    fun album(id: String) = "album/${Uri.encode(id)}"
    const val TRACKS = "tracks/{${TrackListViewModel.LIST_ARG}}"
    fun tracks(list: HomeList) = "tracks/${list.name}"
}

/** Bottom tabs, in order. Each is a top-level destination with its own saved back stack. */
private enum class TopLevel(
    val route: String,
    private val titleKey: UiText,
    private val icon: Int,
    val shortLabelRes: Int,
    val sfSymbol: SfSymbol,
) {
    Home(Routes.HOME, UiText.Home, R.drawable.ic_home, R.string.nav_short_home, SfSymbol.HouseFilled),
    Platforms(Routes.PLATFORMS, UiText.Platforms, R.drawable.ic_grid, R.string.nav_short_platforms, SfSymbol.Layers),
    Library(Routes.LIBRARY, UiText.Library, R.drawable.ic_library, R.string.nav_short_library, SfSymbol.SquareStackFilled),
    Search(Routes.SEARCH, UiText.Search, R.drawable.ic_search, R.string.nav_short_search, SfSymbol.Search),
    Me(Routes.ME, UiText.Me, R.drawable.ic_person, R.string.nav_short_me, SfSymbol.PersonFilled);

    val tab: GlassTab get() = GlassTab(titleKey(), icon)
}

private sealed interface GlasmioNavKey {
    data class Tab(val tab: TopLevel) : GlasmioNavKey
    data object OverflowMore : GlasmioNavKey
}

private val topLevelRoutes = TopLevel.entries.map { it.route }.toSet()

private val PushEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val PUSH_MS = 320
private const val TAB_MS = 260
private const val TAB_OUT_MS = 150

private class TabSwitchTracker {
    private var fromTab: TopLevel? = null
    private var toTab: TopLevel? = null
    private var fromEntryId: String? = null

    fun record(from: TopLevel, to: TopLevel, entryId: String?) {
        fromTab = from
        toTab = to
        fromEntryId = entryId
    }

    fun clear() {
        fromTab = null
        toTab = null
        fromEntryId = null
    }

    fun directionFor(
        initial: NavBackStackEntry,
        target: NavBackStackEntry,
        tabs: List<TopLevel>,
    ): AnimatedContentTransitionScope.SlideDirection? {
        if (initial.destination.route in topLevelRoutes && target.destination.route in topLevelRoutes) {
            val fromIdx = tabs.indexOfFirst { it.route == initial.destination.route }
            val toIdx = tabs.indexOfFirst { it.route == target.destination.route }
            return if (toIdx >= fromIdx) AnimatedContentTransitionScope.SlideDirection.Start else AnimatedContentTransitionScope.SlideDirection.End
        }
        val from = fromTab ?: return null
        val to = toTab ?: return null
        if (fromEntryId != null && initial.id != fromEntryId) return null
        val fromIdx = tabs.indexOf(from)
        val toIdx = tabs.indexOf(to)
        if (fromIdx < 0 || toIdx < 0) return null
        return if (toIdx >= fromIdx) AnimatedContentTransitionScope.SlideDirection.Start else AnimatedContentTransitionScope.SlideDirection.End
    }
}

private fun NavHostController.openTab(tab: TopLevel, root: TopLevel) = navigate(tab.route) {
    popUpTo(root.route) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun QsMusicApp(onSystemBarSurface: (Boolean) -> Unit) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val appVm = hiltViewModel<AppViewModel>()
    val appSettings by appVm.settings.collectAsStateWithLifecycle()
    val initial by appVm.startup.collectAsStateWithLifecycle()
    val edition = initial ?: return
    if (StartupWelcome(edition, appSettings.powerSaving)) return
    val initialName = edition.tab
    val graphRoot = androidx.compose.runtime.saveable.rememberSaveable { TopLevel.valueOf(initialName) }
    var root by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(graphRoot) }
    val prefs = appSettings.personalization
    val tabs = remember(prefs.tabs, prefs.hiddenTabs) {
        prefs.visibleTabs.map { TopLevel.valueOf(it.name) }
    }
    val nav = rememberNavController()
    val pagePush = remember(nav) { PagePushGate() }
    fun openPage(
        path: String,
        replace: String? = null,
        initialize: (androidx.navigation.NavBackStackEntry) -> Unit = {},
    ) {
        val current = nav.currentBackStackEntry?.id
        if (pagePush.duplicate(current, path)) return
        nav.navigate(path) {
            if (replace != null) popUpTo(replace) { inclusive = true }
        }
        val opened = nav.currentBackStackEntry ?: return
        if (opened.id == current) return
        pagePush.committed(opened.id, path)
        initialize(opened)
    }

    val nowPlaying = rememberNowPlayingController()
    val ambientPaused = remember(nowPlaying) { androidx.compose.runtime.derivedStateOf { nowPlaying.coversApp } }
    // Activity-scoped: the same instance the now-playing card uses.
    val player: PlayerViewModel = hiltViewModel()
    val playbackState = player.state.collectAsStateWithLifecycle()
    // Neither mini layout displays elapsed time. Preserve queue indices, metadata, and failures.
    val miniState = remember(playbackState) {
        androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            playbackState.value.copy(positionMs = 0L, sampledAt = 0L)
        }
    }
    val playbackError by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.error } }
    val playbackNotice by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.notice } }
    val playbackFailure by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.failure } }
    val selectionFailure by remember {
        androidx.compose.runtime.derivedStateOf {
            playbackState.value.failure?.takeIf { it.scope == app.qsmusic.core.model.PlaybackFailureScope.AttemptedSelection }
        }
    }
    val openSourceSignIn: (Source) -> Unit = { src ->
        when (src) {
            Source.Netease -> openPage(Routes.NETEASE_LOGIN)
            Source.Spotify -> openPage(Routes.SPOTIFY_LOGIN)
            Source.Kugou -> openPage(Routes.KUGOU_LOGIN)
            Source.QQ -> openPage(Routes.QQ_LOGIN)
            Source.AppleMusic -> openPage(Routes.APPLE_LOGIN)
            Source.YouTube -> openPage(Routes.YOUTUBE_LOGIN)
            Source.Bilibili -> openPage(Routes.BILIBILI_LOGIN)
            Source.Qishui -> openPage(Routes.QISHUI_LOGIN)
            Source.Local -> openPage(Routes.SETTINGS)
        }
    }

    LaunchedEffect(playbackError) {
        playbackError?.let {
            app.qsmusic.core.model.PhoneNotices.show(it, app.qsmusic.core.model.PhoneNotices.Kind.PlaybackError)
            player.clearError()
        }
    }
    LaunchedEffect(playbackNotice?.id) {
        playbackNotice?.let { notice ->
            val text = when (notice.kind) {
                app.qsmusic.core.model.PlaybackNoticeKind.SkippedNonMusicSegment ->
                    resources.getString(app.qsmusic.feature.player.R.string.playback_notice_skipped_segment)
            }
            app.qsmusic.core.model.PhoneNotices.show(text, app.qsmusic.core.model.PhoneNotices.Kind.Skip)
            player.consumeNotice(notice.id)
        }
    }

    // The highlighted tab is the one the current page was opened from.
    val activeEntry by nav.currentBackStackEntryAsState()
    val route = activeEntry?.destination?.route
    // The player can cover this route without changing the navigation back stack.
    if (route == Routes.SETTINGS_FLOATING_LYRICS && !nowPlaying.shown) {
        val activity = androidx.activity.compose.LocalActivity.current
        if (activity != null) DisposableEffect(activity) {
            val visibility = app.qsmusic.core.data.player.PhoneVisibility
            visibility.setFloatingLyricsEditor(activity, true)
            onDispose { visibility.setFloatingLyricsEditor(activity, false) }
        }
    }
    val effectiveRoute = route ?: root.route
    val homeDark = when (prefs.homeTheme) {
        app.qsmusic.core.model.HomeTheme.Dark -> true
        app.qsmusic.core.model.HomeTheme.Light -> false
        app.qsmusic.core.model.HomeTheme.System -> Qs.colors.isDark
    }
    val playlistDark = when (prefs.playlistTheme) {
        app.qsmusic.core.model.HomeTheme.Dark -> true
        app.qsmusic.core.model.HomeTheme.Light -> false
        app.qsmusic.core.model.HomeTheme.System -> Qs.colors.isDark
    }
    val homeOnDark = effectiveRoute == Routes.HOME && homeDark
    val dailyOnDark = effectiveRoute == Routes.TRACKS &&
        activeEntry?.arguments?.getString(TrackListViewModel.LIST_ARG) == app.qsmusic.feature.home.HomeList.SmartDaily.name
    val pageDark = when (effectiveRoute) {
        Routes.HOME -> homeDark
        Routes.PLAYLIST -> playlistDark
        Routes.ARTIST, Routes.ALBUM -> true
        else -> dailyOnDark || Qs.colors.isDark
    }
    var localNotes by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(!edition.special && edition.notes)
    }
    if (localNotes && !edition.special && edition.notes) {
        MarkEditionShown(edition.version)
    }
    var noticeExpanded by remember { mutableStateOf(false) }
    val darkSurface = if (noticeExpanded) Qs.colors.isDark else pageDark || ambientPaused.value
    LaunchedEffect(darkSurface) { onSystemBarSurface(darkSurface) }
    val ownerTab = remember(activeEntry, root) {
        // openTab keeps the start destination and at most one other tab on the active stack.
        TopLevel.entries.firstOrNull { it.route == activeEntry?.destination?.route }
            ?: TopLevel.entries.firstOrNull { tab ->
                tab != root && activeEntry != null && try {
                    nav.getBackStackEntry(tab.route)
                    true
                } catch (_: IllegalArgumentException) {
                    false
                }
            } ?: root
    }
    val currentTab = ownerTab.takeIf { it in tabs } ?: TopLevel.Me
    // Keep the settings screen open while editing. Replace a hidden destination
    // only if Back or a restored stack actually exposes it.
    LaunchedEffect(activeEntry, tabs) {
        if (ownerTab in tabs || activeEntry?.destination?.route != ownerTab.route) return@LaunchedEffect
        if (ownerTab != root && root in tabs) {
            nav.popBackStack(root.route, inclusive = false)
        } else {
            val fallback = TopLevel.valueOf(prefs.startup.name)
            nav.navigate(fallback.route) { popUpTo(root.route) { inclusive = true } }
            root = fallback
        }
    }

    val appMessage by appVm.message.collectAsStateWithLifecycle()
    val updateBanner by appVm.updateBanner.collectAsStateWithLifecycle()
    val releaseSheet by appVm.releaseSheet.collectAsStateWithLifecycle()
    val feedbackBanner by appVm.feedbackBanner.collectAsStateWithLifecycle()
    val inFeedback = activeEntry?.destination?.route == Routes.FEEDBACK
    LaunchedEffect(inFeedback) {
        if (inFeedback) appVm.dismissFeedbackBanner()
    }
    LaunchedEffect(appMessage) {
        appMessage?.let { app.qsmusic.core.model.PhoneNotices.show(it.text, it.kind); appVm.consumeMessage() }
    }
    val tabSwitch = remember { TabSwitchTracker() }
    LaunchedEffect(activeEntry?.id) {
        if (activeEntry != null) {
            kotlinx.coroutines.delay(TAB_MS.toLong() + 80L)
            tabSwitch.clear()
        }
    }
    val scrollToTopEvents = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    // Navigation Compose enables its Back handler on recomposition. The system can
    // deliver Back between navigate() and that commit, especially with animations off.
    // Bridge only a newly pushed top-level entry, never a root or a restored child.
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val pendingTab = remember(nav, dispatcher) {
        object : OnBackPressedCallback(false) {
            var target: String? = null
            fun clear() {
                target = null
                isEnabled = false
            }
            override fun handleOnBackPressed() {
                val expected = target
                clear()
                if (nav.currentBackStackEntry?.id == expected && nav.previousBackStackEntry != null) {
                    nav.popBackStack()
                } else {
                    dispatcher?.onBackPressed()
                }
            }
        }
    }
    DisposableEffect(pendingTab) {
        dispatcher?.addCallback(pendingTab)
        onDispose { pendingTab.remove() }
    }
    SideEffect {
        if (activeEntry?.id == pendingTab.target || nav.currentBackStackEntry?.id != pendingTab.target) {
            pendingTab.clear()
        }
    }
    val selectTab: (TopLevel) -> Unit = { tab ->
        val onRoot = activeEntry?.destination?.route == tab.route
        when {
            tab !in tabs -> Unit
            tab != ownerTab -> {
                tabSwitch.record(ownerTab, tab, activeEntry?.id)
                pendingTab.clear()
                nav.openTab(tab, root)
                val pushed = nav.currentBackStackEntry
                if (pushed != null && pushed.destination.route == tab.route &&
                    tab != root && nav.previousBackStackEntry != null) {
                    pendingTab.target = pushed.id
                    pendingTab.isEnabled = true
                }
            }
            onRoot -> {
                if (appSettings.tabReselect != TabReselect.None) scrollToTopEvents.tryEmit(Unit)
            }
            appSettings.tabReselect == TabReselect.Root -> {
                tabSwitch.clear()
                nav.popBackStack(tab.route, inclusive = false)
            }
            appSettings.tabReselect == TabReselect.Back -> {
                tabSwitch.clear()
                nav.popBackStack()
            }
            else -> Unit
        }
    }

    // A zero-duration tab switch can leave the blur cache one page behind. Style B
    // stationary trigger can do the same even when the destination animates. Replace
    // only the recording layers once the new entry has drawn, never the NavHost.
    val refreshGlass = android.os.Build.VERSION.SDK_INT >= 31 &&
        (rememberReducedMotion() || appSettings.navStyle == NavStyle.B)
    var recording by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(activeEntry, refreshGlass) {
        val entry = activeEntry ?: return@LaunchedEffect
        if (!refreshGlass) return@LaunchedEffect
        entry.lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
        withFrameNanos { }
        recording++
    }
    val backdrop = androidx.compose.runtime.key(recording) { rememberLayerBackdrop() }
    val hasMiniPlayer by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track != null } }
    val hasCurrentFailure by remember {
        androidx.compose.runtime.derivedStateOf {
            val s = playbackState.value
            val t = s.track
            t != null && s.failure?.let {
                it.scope == app.qsmusic.core.model.PlaybackFailureScope.CurrentTrack && it.trackKey == t.key
            } == true
        }
    }
    val designB = appSettings.navStyle == NavStyle.B
    var navMenuOpen by remember { mutableStateOf(false) }
    if (!designB) navMenuOpen = false
    BackHandler(navMenuOpen) { navMenuOpen = false }

    val screenWidthDp = app.qsmusic.core.designsystem.theme.LocalUiWindow.current.widthDp.toFloat()
    val availableMiniWidthDp = if (designB) {
        ((screenWidthDp - 32f) * app.qsmusic.core.designsystem.component.liquid.LiquidTabScale - TabMenuButtonSize.value - ChromeGap.value)
            .coerceAtLeast(100f)
    } else {
        (screenWidthDp - 32f).coerceAtLeast(120f)
    }
    val miniMetrics = app.qsmusic.core.designsystem.component.rememberMiniPlayerMetrics(
        availableWidthDp = availableMiniWidthDp,
        isSideBySide = designB,
        hasFailure = hasCurrentFailure,
    )
    val navLabelSamples = tabs.map { it.tab.label } + UiText.BackToTop()
    val navMetrics = app.qsmusic.core.designsystem.component.rememberNavBarMetrics(navLabelSamples)
    val miniHeight = miniMetrics.heightDp.dp
    val navBarHeight = navMetrics.barHeightDp.dp
    val legacyNavBarHeight = navMetrics.legacyBarHeightDp.dp
    val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val chromeInsets = app.qsmusic.core.designsystem.component.computeBottomChromeInsets(
        designB = designB,
        hasMiniPlayer = hasMiniPlayer,
        miniPlayerHeightDp = miniMetrics.heightDp,
        navBarHeightDp = navMetrics.barHeightDp,
        tabMenuButtonSizeDp = TabMenuButtonSize.value,
        chromeGapDp = ChromeGap.value,
        navigationBarInsetDp = navBottomInset.value,
    )
    val bottomChrome = chromeInsets.bottomChromeClearanceDp.dp

    var minimized by remember { mutableStateOf(false) }
    val minimizeState = animateFloatAsState(if (minimized && hasMiniPlayer) 1f else 0f, if (rememberReducedMotion() || appSettings.powerSaving) androidx.compose.animation.core.snap()
        else spring(dampingRatio = .89f, stiffness = 255f), label = "tabBarMinimize")
    val minimize by minimizeState
    val density = LocalDensity.current
    val scrollWatcher = remember(density) {
        val threshold = with(density) { 36.dp.toPx() }
        object : NestedScrollConnection {
            var travelled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = consumed.y
                if (dy == 0f) return Offset.Zero
                if (dy * travelled < 0f) travelled = 0f
                travelled += dy
                if (travelled < -threshold) minimized = true else if (travelled > threshold) minimized = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(currentTab) { minimized = false }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val contentPadding = PaddingValues(top = top, bottom = chromeInsets.contentBottomPaddingDp.dp)
    val back: () -> Unit = { nav.popBackStack() }

    val openArtist: (app.qsmusic.core.model.Artist) -> Unit = artist@{ a ->
        if (a.id.removePrefix(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX).isBlank()) return@artist
        if (a.id.startsWith(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX)) {
            openPage(Routes.biliUp(a.id.removePrefix(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX), a.name))
        } else {
            openPage(Routes.artist(a.id))
        }
    }
    val openArtistId: (String) -> Unit = artistById@{ id ->
        if (id.removePrefix(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX).isBlank()) return@artistById
        if (id.startsWith(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX)) {
            openPage(Routes.biliUp(id.removePrefix(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX)))
        } else {
            openPage(Routes.artist(id))
        }
    }

    val miniPlayerFocus = remember { FocusRequester() }
    var playerWasCovering by remember { mutableStateOf(false) }
    LaunchedEffect(nowPlaying.coversApp) {
        if (nowPlaying.coversApp) {
            playerWasCovering = true
        } else if (playerWasCovering) {
            playerWasCovering = false
            if (hasMiniPlayer) runCatching { miniPlayerFocus.requestFocus() }
        }
    }

    run {
    CompositionLocalProvider(
        app.qsmusic.core.designsystem.component.LocalGlassLevel provides appSettings.glassLevel,
        io.github.neoruaa.glasmio.core.LocalGlassAppearance provides
            io.github.neoruaa.glasmio.core.LocalGlassAppearance.current.copy(
                glassDiffusion = app.qsmusic.core.designsystem.component.glassDiffusion(appSettings.glassLevel),
            ),
        app.qsmusic.core.designsystem.component.LocalTrackActions provides appVm,
        app.qsmusic.core.designsystem.component.LocalHighlightTrackRow provides prefs.highlightTrackRow,
    ) {
    // Include the visible player, menus and page in one recording only for actionable notices.
    var recordNotice by remember { mutableStateOf(false) }
    val noticeBackdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().then(if (recordNotice) Modifier.layerBackdrop(noticeBackdrop) else Modifier)) {
    MorphMenuHost { SheetHost { ContextMenuHost {
        NowPlayingHost(
            nowPlaying,
            onOpenArtist = openArtist,
            onOpenAlbum = { openPage(Routes.album(it)) },
            onOpenModels = { openPage("settings/models") },
            onSignInSource = { src ->
                nowPlaying.close()
                openSourceSignIn(src)
            },
        ) {
            val behindPlayer = nowPlaying.coversApp || noticeExpanded
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Qs.colors.background)
                    .then(
                        if (behindPlayer) {
                            Modifier
                                .focusProperties {
                                    canFocus = false
                                    onEnter = { cancelFocusChange() }
                                }
                                .semantics { hideFromAccessibility() }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                // Everything drawn here is what the glass chrome refracts.
                Box(
                    Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollWatcher)
                        .qsBackdropSource(backdrop)
                        .background(Qs.colors.background),
                ) {
                    SharedTransitionLayout { CompositionLocalProvider(LocalSharedTransition provides this, LocalScrollToTopEvents provides scrollToTopEvents, app.qsmusic.core.designsystem.component.LocalAmbientMotionPaused provides ambientPaused) {
                    NavHost(
                        navController = nav,
                        startDestination = graphRoot.route,
                        enterTransition = {
                            val dir = tabSwitch.directionFor(initialState, targetState, tabs)
                            if (dir != null) slideIntoContainer(dir, tween(TAB_MS, easing = PushEasing)) { it / 6 } + fadeIn(tween(TAB_MS))
                            else slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(PUSH_MS, easing = PushEasing))
                        },
                        exitTransition = {
                            val dir = tabSwitch.directionFor(initialState, targetState, tabs)
                            if (dir != null) slideOutOfContainer(dir, tween(TAB_MS, easing = PushEasing)) { it / 6 } + fadeOut(tween(TAB_OUT_MS))
                            else slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(PUSH_MS, easing = PushEasing))
                        },
                        popEnterTransition = {
                            val dir = tabSwitch.directionFor(initialState, targetState, tabs)
                            if (dir != null) slideIntoContainer(dir, tween(TAB_MS, easing = PushEasing)) { it / 6 } + fadeIn(tween(TAB_MS))
                            else slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(PUSH_MS, easing = PushEasing))
                        },
                        popExitTransition = {
                            val dir = tabSwitch.directionFor(initialState, targetState, tabs)
                            if (dir != null) slideOutOfContainer(dir, tween(TAB_MS, easing = PushEasing)) { it / 6 } + fadeOut(tween(TAB_OUT_MS))
                            else slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(PUSH_MS, easing = PushEasing))
                        },
                        predictivePopEnterTransition = {
                            val dir = tabSwitch.directionFor(initialState, targetState, tabs)
                            if (dir != null) slideIntoContainer(dir, tween(TAB_MS, easing = PushEasing)) { it / 6 } + fadeIn(tween(TAB_MS))
                            else slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(PUSH_MS, easing = PushEasing))
                        },
                        predictivePopExitTransition = {
                            val dir = tabSwitch.directionFor(initialState, targetState, tabs)
                            if (dir != null) slideOutOfContainer(dir, tween(TAB_MS, easing = PushEasing)) { it / 6 } + fadeOut(tween(TAB_OUT_MS))
                            else slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(PUSH_MS, easing = PushEasing))
                        },
                    ) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                contentPadding,
                                personalization = appSettings.personalization,
                                onOpenMe = {
                                    tabSwitch.record(ownerTab, TopLevel.Me, activeEntry?.id)
                                    nav.openTab(TopLevel.Me, root)
                                },
                                onLogin = {
                                    openPage(Routes.SETTINGS) { it.savedStateHandle["openAccounts"] = true }
                                },
                                onOpenList = { openPage(Routes.tracks(it)) },
                                onOpenPlaylist = { openPage(Routes.playlist(it.id)) },
                            )
                        }
                        composable(Routes.PLATFORMS) {
                            app.qsmusic.feature.platforms.PlatformsScreen(
                                contentPadding = contentPadding,
                                onOpenPlatformSearch = { src -> openPage(Routes.platformSearch(src)) },
                                lxTitle = app.qsmusic.feature.settings.lxPlatformTitle(),
                                onLxManage = { openPage("lxSources") },
                                onLxSearch = { openPage("lxSearch/$it") },
                                onOpenPlaylist = { id, lx -> openPage(Routes.playlist(id).withLxRoute(lx)) },
                                onOpenAlbum = { id, lx -> openPage(Routes.album(id).withLxRoute(lx)) },
                                onOpenArtist = { id, lx -> if (lx == null) openArtistId(id) else openPage(Routes.artist(id).withLxRoute(lx)) },
                                onOpenBiliUp = { uid, name -> openPage(Routes.biliUp(uid.toString(), name)) },
                                onOpenSignIn = { src ->
                                    when (src) {
                                        Source.Netease -> openPage(Routes.NETEASE_LOGIN)
                                        Source.Spotify -> openPage(Routes.SPOTIFY_LOGIN)
                                        Source.Kugou -> openPage(Routes.KUGOU_LOGIN)
                                        Source.QQ -> openPage(Routes.QQ_LOGIN)
                                        Source.AppleMusic -> openPage(Routes.APPLE_LOGIN)
                                        Source.YouTube -> openPage(Routes.YOUTUBE_LOGIN)
                                        Source.Bilibili -> openPage(Routes.BILIBILI_LOGIN)
                                        Source.Qishui -> openPage(Routes.QISHUI_LOGIN)
                                        Source.Local -> openPage(Routes.SETTINGS)
                                    }
                                },
                                onOpenManagePlatforms = { openPage(Routes.SETTINGS) },
                            )
                        }
                        composable(Routes.LIBRARY) {
                            LibraryScreen(
                                contentPadding,
                                onOpenPlaylist = { openPage(Routes.playlist(it.id)) },
                                onLogin = {
                                    openPage(Routes.SETTINGS) { it.savedStateHandle["openAccounts"] = true }
                                },
                                onOpenAlbum = { openPage(Routes.album(it)) },
                                onOpenRecent = { openPage(Routes.tracks(app.qsmusic.feature.home.HomeList.LocalRecent)) },
                                onOpenDailyArchives = { openPage(Routes.DAILY_ARCHIVES) },
                            )
                        }
                        composable(Routes.SEARCH) { SearchScreen(contentPadding,
                                onLxAlbum = { id, lx -> openPage(Routes.album(id).withLxRoute(lx)) },
                                onLxArtist = { id, lx -> openPage(Routes.artist(id).withLxRoute(lx)) },
                                onOpenAlbum = { openPage(Routes.album(it)) }, onOpenArtist = { openArtistId(it.id) }, onOpenRecognize = { openPage(Routes.RECOGNIZE) },
                                onOpenPlatformsSettings = { openPage(Routes.SETTINGS_PRIORITY) }) }
                        composable(
                            Routes.PLATFORM_SEARCH,
                            arguments = listOf(navArgument(Routes.PLATFORM_SEARCH_ARG) { type = NavType.StringType }),
                        ) { entry ->
                            val raw = entry.arguments?.getString(Routes.PLATFORM_SEARCH_ARG)
                            val src = raw?.let { runCatching { Source.valueOf(it) }.getOrNull() }
                            SearchScreen(
                                contentPadding = contentPadding,
                                onOpenAlbum = { openPage(Routes.album(it)) },
                                onOpenArtist = { openArtistId(it.id) },
                                onOpenRecognize = { openPage(Routes.RECOGNIZE) },
                                lockedSource = src,
                                onBack = back,
                            )
                        }
                        composable(Routes.RECOGNIZE) { app.qsmusic.feature.search.RecognizeScreen(contentPadding, onBack = back) }
                        composable(Routes.ME) {
                            MeScreen(
                                contentPadding,
                                onLogin = { openPage(Routes.NETEASE_LOGIN) },
                                onOpenAccount = { openPage(Routes.SETTINGS_ACCOUNT) },
                                onOpenLiked = { openPage(Routes.playlist(it.id)) },
                                onOpenDaily = { openPage(Routes.tracks(HomeList.SmartDaily)) },
                                onOpenRecent = { openPage(Routes.tracks(HomeList.Recent)) },
                                onOpenStats = { openPage(Routes.STATS) },
                                onOpenDownloads = { openPage(Routes.DOWNLOADS) },
                                onOpenSettings = { openPage(Routes.SETTINGS) },
                                onOpenAbout = { openPage(Routes.ABOUT) },
                            )
                        }
                        composable(Routes.STATS) {
                            ListeningStatsScreen(contentPadding, onBack = back, onContentReplaced = {
                                if (android.os.Build.VERSION.SDK_INT >= 31) recording++
                            })
                        }
                        composable(Routes.DAILY_ARCHIVES) {
                            DailyArchiveListScreen(
                                contentPadding,
                                onBack = back,
                                onOpenDate = { date -> openPage(Routes.dailyArchiveDetail(date, autoPlay = false)) },
                            )
                        }
                        composable(
                            Routes.DAILY_ARCHIVE_DETAIL,
                            arguments = listOf(
                                navArgument(DailyArchiveDetailViewModel.DATE_ARG) { type = NavType.StringType },
                                navArgument(DailyArchiveDetailViewModel.AUTO_PLAY_ARG) {
                                    type = NavType.BoolType
                                    defaultValue = false
                                },
                            ),
                        ) {
                            DailyArchiveDetailScreen(contentPadding, onBack = back)
                        }
                        composable(
                            Routes.ARTIST,
                            arguments = listOf(navArgument(ArtistViewModel.ARTIST_ID_ARG) { type = NavType.StringType },
                                navArgument("lxId") { type = NavType.StringType; nullable = true; defaultValue = null }),
                        ) { entry ->
                            val id = entry.arguments?.getString(ArtistViewModel.ARTIST_ID_ARG).orEmpty()
                            ArtistScreen(
                                contentPadding,
                                onBack = back,
                                onOpenSongs = { openPage(Routes.artistSongs(id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onOpenAlbum = { openPage(Routes.album(it.id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onOpenAlbumId = { openPage(Routes.album(it).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onSwitchSource = { newId -> openPage(Routes.artist(newId), replace = Routes.ARTIST) },
                            )
                        }
                        composable(
                            Routes.ARTIST_SONGS,
                            arguments = listOf(navArgument(ArtistViewModel.ARTIST_ID_ARG) { type = NavType.StringType },
                                navArgument("lxId") { type = NavType.StringType; nullable = true; defaultValue = null }),
                        ) {
                            ArtistSongsScreen(contentPadding, onBack = back)
                        }
                        composable(
                            Routes.BILI_UP,
                            arguments = listOf(
                                navArgument(app.qsmusic.feature.artist.BiliUpViewModel.UID_ARG) { type = NavType.StringType },
                                navArgument(app.qsmusic.feature.artist.BiliUpViewModel.NAME_ARG) { type = NavType.StringType; defaultValue = "" },
                            ),
                        ) {
                            app.qsmusic.feature.artist.BiliUpScreen(contentPadding, onBack = back)
                        }
                        composable(
                            Routes.ALBUM,
                            arguments = listOf(navArgument(AlbumViewModel.ALBUM_ID_ARG) { type = NavType.StringType },
                                navArgument("lxId") { type = NavType.StringType; nullable = true; defaultValue = null }),
                        ) { entry ->
                            AlbumScreen(
                                contentPadding,
                                onBack = back,
                                onOpenArtist = { openPage(Routes.artist(it.id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onOpenAlbum = { openPage(Routes.album(it.id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onSwitchSource = { newId -> openPage(Routes.album(newId), replace = Routes.ALBUM) },
                            )
                        }
                        composable(
                            Routes.TRACKS,
                            arguments = listOf(navArgument(TrackListViewModel.LIST_ARG) { type = NavType.StringType }),
                        ) {
                            TrackListScreen(contentPadding, onBack = back)
                        }
                        composable(Routes.SETTINGS) { entry ->
                            SettingsScreen(
                                contentPadding,
                                openAccounts = entry.savedStateHandle.get<Boolean>("openAccounts") == true,
                                onBack = back,
                                onLocate = { page, key, tab ->
                                    val route = when (page) {
                                        SearchPage.Lyrics -> Routes.LYRIC_EFFECTS
                                        SearchPage.Font -> Routes.DISPLAY
                                        SearchPage.Audio -> Routes.SETTINGS_PLAYBACK
                                        SearchPage.Model -> "settings/models"
                                        SearchPage.Style -> Routes.PERSONALIZE
                                        SearchPage.Player -> Routes.PLAYER_STYLE
                                        SearchPage.Motion -> Routes.EFFECTS
                                        SearchPage.Overlay -> Routes.SETTINGS_FLOATING_LYRICS
                                        SearchPage.Offline -> Routes.SETTINGS_OFFLINE
                                        SearchPage.About -> Routes.ABOUT
                                    }
                                    openPage(route) { it.savedStateHandle["settingTarget"] = "$tab:$key" }
                                },
                                onPersonalize = { openPage(Routes.PERSONALIZE) },
                                onFonts = { openPage(Routes.DISPLAY) },
                                onPlayerStyle = { openPage(Routes.PLAYER_STYLE) },
                                onMotion = { openPage(Routes.EFFECTS) },
                                onModels = { openPage("settings/models") },
                                onLx = { openPage("lxSources") },
                                onLyrics = { openPage(Routes.LYRIC_EFFECTS) },
                                onEq = { openPage(Routes.SETTINGS_EQ) },
                                onOpenPlayback = { openPage(Routes.SETTINGS_PLAYBACK) },
                                onOpenFloatingLyrics = { openPage(Routes.SETTINGS_FLOATING_LYRICS) },
                                onOpenOffline = { openPage(Routes.SETTINGS_OFFLINE) },
                                onOpenPriority = { openPage(Routes.SETTINGS_PRIORITY) },
                                onOpenHidden = { openPage(Routes.SETTINGS_HIDDEN) },
                                onOpenLogs = { openPage(Routes.SETTINGS_LOGS) },
                                onOpenAccount = { openPage(Routes.SETTINGS_ACCOUNT) },
                                onLogin = { openPage(Routes.NETEASE_LOGIN) },
                                onSpotifyLogin = { openPage(Routes.SPOTIFY_LOGIN) },
                                onOpenSpotify = { openPage(Routes.SPOTIFY_ACCOUNT) },
                                onKugouLogin = { openPage(Routes.KUGOU_LOGIN) },
                                onOpenKugou = { openPage(Routes.KUGOU_ACCOUNT) },
                                onQqLogin = { openPage(Routes.QQ_LOGIN) },
                                onOpenQq = { openPage(Routes.QQ_ACCOUNT) },
                                onAppleLogin = { openPage(Routes.APPLE_LOGIN) },
                                onOpenApple = { openPage(Routes.APPLE_ACCOUNT) },
                                onOpenYouTube = { openPage(Routes.YOUTUBE_ACCOUNT) },
                                onYouTubeLogin = { openPage(Routes.YOUTUBE_LOGIN) },
                                onOpenBilibili = { openPage(Routes.BILIBILI_SETTINGS) },
                                onQishuiLogin = { openPage(Routes.QISHUI_LOGIN) },
                                onOpenQishui = { openPage(Routes.QISHUI_ACCOUNT) },
                                onOpenAbout = { openPage(Routes.ABOUT) },
                            )
                        }
                        composable(Routes.DISPLAY) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                app.qsmusic.feature.settings.FontSettings(contentPadding, back)
                            }
                        }
                        composable(
                            Routes.LYRIC_EFFECTS + "?tab={tab}",
                            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 }),
                        ) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                val tab = entry.arguments?.getInt("tab") ?: 0
                                app.qsmusic.feature.settings.LyricsSettings(contentPadding, back, initialTab = tab) { settings ->
                                    app.qsmusic.feature.player.LyricEffectsSample(settings)
                                }
                            }
                        }
                        composable(Routes.EFFECTS) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                app.qsmusic.feature.settings.MotionSettings(contentPadding, back, preview = { options, animated ->
                                    val cover by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track?.coverUrl } }
                                    val playing by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.isPlaying } }
                                    app.qsmusic.feature.player.AlbumMotionPreview(cover, playing, options, animated)
                                })
                            }
                        }
                        composable(Routes.PLAYER_STYLE) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                val cover by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track?.coverUrl } }
                                app.qsmusic.feature.settings.PlayerStyleScreen(contentPadding, back, cover, onEffects = { lyrics ->
                                    openPage(if (lyrics) Routes.LYRIC_EFFECTS else Routes.EFFECTS)
                                })
                            }
                        }
                        composable(
                            Routes.PERSONALIZE + "?tab={tab}",
                            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 }),
                        ) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                val track by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track } }
                                app.qsmusic.feature.settings.PersonalizationScreen(
                                    contentPadding, back, track, initialTab = entry.arguments?.getInt("tab") ?: 0,
                                )
                            }
                        }
                        composable(Routes.SETTINGS_PLAYBACK) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                PlaybackSettingsScreen(contentPadding, onBack = back, onOpenEq = { openPage(Routes.SETTINGS_EQ) })
                            }
                        }
                        composable(Routes.SETTINGS_FLOATING_LYRICS) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                app.qsmusic.feature.settings.FloatingLyricsScreen(contentPadding, onBack = back)
                            }
                        }
                        composable(Routes.SETTINGS_EQ) { app.qsmusic.feature.settings.EqualizerScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_OFFLINE) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                app.qsmusic.feature.settings.OfflineSettingsScreen(contentPadding, onBack = back, onOpenDownloads = { openPage(Routes.DOWNLOADS) }, onOpenMemories = { openPage(Routes.LYRIC_MEMORIES) })
                            }
                        }
                        composable(Routes.DOWNLOADS) { app.qsmusic.feature.settings.DownloadsScreen(contentPadding, onBack = back) }
                        composable("settings/models") { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                app.qsmusic.feature.settings.ModelSettings(contentPadding, back) { openPage(Routes.LYRIC_MEMORIES) }
                            }
                        }
                        composable(Routes.LYRIC_MEMORIES) {
                            app.qsmusic.feature.settings.LyricMemoryScreen(contentPadding, back)
                        }
                        composable("lxSources") {
                            app.qsmusic.feature.settings.LxSettings(contentPadding, back)
                        }
                        composable("lxSearch/{lxId}") { entry ->
                            SearchScreen(contentPadding,
                                onLxAlbum = { id, lx -> openPage(Routes.album(id).withLxRoute(lx)) },
                                onLxArtist = { id, lx -> openPage(Routes.artist(id).withLxRoute(lx)) },
                                onOpenAlbum = { openPage(Routes.album(it)) },
                                onOpenArtist = { openArtistId(it.id) }, lockedLxId = entry.arguments?.getString("lxId"), onBack = back)
                        }
                        composable(Routes.SETTINGS_PRIORITY) { app.qsmusic.feature.settings.PrioritySettingsScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_HIDDEN) { app.qsmusic.feature.settings.HiddenPlaylistsScreen(contentPadding, onBack = back) }
                        composable(Routes.FEEDBACK) { app.qsmusic.feature.settings.FeedbackScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_LOGS) { app.qsmusic.feature.settings.LogSettingsScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_ACCOUNT) {
                            NeteaseAccountScreen(contentPadding, onBack = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.Netease)) })
                        }
                        composable(Routes.ABOUT) { entry ->
                            SearchDestination(entry.savedStateHandle.get<String>("settingTarget")) {
                                AboutScreen(
                                    contentPadding,
                                    onUpdateAvailable = appVm::presentRelease,
                                    onOpenChangelog = { localNotes = true },
                                    onBack = back,
                                    onOpenDisclaimer = { openPage(Routes.DISCLAIMER) },
                                    onOpenFeedback = { openPage(Routes.FEEDBACK) },
                                )
                            }
                        }
                        composable(Routes.DISCLAIMER) { DisclaimerScreen(contentPadding, onBack = back) }
                        composable(Routes.NETEASE_LOGIN) {
                            NeteaseLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.Netease)) })
                        }
                        composable(Routes.SPOTIFY_LOGIN) {
                            SpotifyLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.Spotify)) })
                        }
                        composable(Routes.SPOTIFY_ACCOUNT) {
                            SpotifyAccountScreen(contentPadding, onBack = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.Spotify)) })
                        }
                        composable(Routes.KUGOU_LOGIN) {
                            KugouLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.Kugou)) })
                        }
                        composable(Routes.KUGOU_ACCOUNT) {
                            KugouAccountScreen(contentPadding, onBack = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.Kugou)) })
                        }
                        composable(Routes.APPLE_LOGIN) {
                            AppleMusicLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.AppleMusic)) })
                        }
                        composable(Routes.APPLE_ACCOUNT) {
                            AppleMusicAccountScreen(contentPadding, onBack = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.AppleMusic)) })
                        }
                        composable(Routes.YOUTUBE_LOGIN) {
                            app.qsmusic.feature.settings.YouTubeLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.YouTube)) })
                        }
                        composable(Routes.YOUTUBE_ACCOUNT) {
                            app.qsmusic.feature.settings.YouTubeAccountScreen(contentPadding, onBack = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.YouTube)) })
                        }
                        composable(Routes.BILIBILI_SETTINGS) {
                            app.qsmusic.feature.settings.BilibiliSettingsScreen(
                                contentPadding,
                                onBack = back,
                                onOpenLogin = { openPage(Routes.BILIBILI_LOGIN) },
                                onOpenFeatures = { openPage(Routes.platformFeatures(Source.Bilibili)) },
                            )
                        }
                        composable(Routes.BILIBILI_LOGIN) {
                            app.qsmusic.feature.settings.BilibiliLoginScreen(
                                contentPadding,
                                onBack = back,
                                onLoggedIn = back,
                            )
                        }
                        composable(Routes.QISHUI_LOGIN) {
                            app.qsmusic.feature.settings.QishuiLoginScreen(
                                contentPadding,
                                onBack = back,
                                onLoggedIn = back,
                                onOpenFeatures = { openPage(Routes.platformFeatures(Source.Qishui)) },
                            )
                        }
                        composable(Routes.QISHUI_ACCOUNT) {
                            app.qsmusic.feature.settings.QishuiAccountScreen(
                                contentPadding,
                                onBack = back,
                                onOpenFeatures = { openPage(Routes.platformFeatures(Source.Qishui)) },
                            )
                        }
                        composable(Routes.QQ_LOGIN) {
                            QqLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.QQ)) })
                        }
                        composable(Routes.QQ_ACCOUNT) {
                            QqAccountScreen(contentPadding, onBack = back, onOpenFeatures = { openPage(Routes.platformFeatures(Source.QQ)) })
                        }
                        composable(
                            Routes.PLATFORM_FEATURES,
                            arguments = listOf(navArgument(Routes.PLATFORM_FEATURES_ARG) { type = NavType.StringType }),
                        ) { entry ->
                            val raw = entry.arguments?.getString(Routes.PLATFORM_FEATURES_ARG)
                            val source = raw?.let { runCatching { Source.valueOf(it) }.getOrNull() } ?: Source.Netease
                            PlatformFeaturesScreen(source, contentPadding, onBack = back)
                        }
                        composable(
                            Routes.PLAYLIST,
                            arguments = listOf(navArgument(PlaylistViewModel.PLAYLIST_ID_ARG) { type = NavType.StringType },
                                navArgument("lxId") { type = NavType.StringType; nullable = true; defaultValue = null }),
                        ) { entry ->
                            val lx = entry.arguments?.getString("lxId")
                            CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides app.qsmusic.core.designsystem.theme.qsColorsForSurface(isDark = playlistDark)) {
                                PlaylistScreen(dark = playlistDark, onOpenArtist = { openPage(Routes.artist(it).withLxRoute(lx)) }, onOpenAlbum = { openPage(Routes.album(it).withLxRoute(lx)) }, contentPadding = contentPadding, onBack = back)
                            }
                        }
                    }
                    } }
                }

                val pageTint = app.qsmusic.core.designsystem.component.PageTint.current
                val tintAmount by androidx.compose.animation.core.animateFloatAsState(
                    if (pageTint != null) 1f else 0f,
                    androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 157.91367f),
                    label = "chromeTintAmount",
                )
                var lastTint by remember { mutableStateOf(androidx.compose.ui.graphics.Color.Black) }
                androidx.compose.runtime.SideEffect { if (pageTint != null) lastTint = pageTint }
                val tintColor by androidx.compose.animation.animateColorAsState(pageTint ?: lastTint, androidx.compose.animation.core.tween(360), label = "chromeTint")
                val chromeOnDark = if (effectiveRoute == Routes.PLAYLIST) playlistDark else app.qsmusic.core.designsystem.theme.resolveChromeSurfaceDark(
                    route = route,
                    rootRoute = root.route,
                    homeRoute = Routes.HOME,
                    alwaysDarkRoutes = setOf(Routes.ARTIST, Routes.ALBUM),
                    homeDark = homeDark,
                    globalDark = Qs.colors.isDark,
                    dailyOnDark = dailyOnDark,
                    hasPageTint = pageTint != null,
                )
                val chromeDark by androidx.compose.animation.core.animateFloatAsState(
                    if (chromeOnDark) 1f else 0f,
                    androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 157.91367f),
                    label = "chromeDark",
                )
                val lightChromePalette = app.qsmusic.core.designsystem.theme.qsColorsForSurface(isDark = false)
                val darkChromePalette = app.qsmusic.core.designsystem.theme.qsColorsForSurface(isDark = true)
                val chromeColors = app.qsmusic.core.designsystem.theme.lerpQsColors(
                    lightChromePalette, darkChromePalette, chromeDark,
                ).let { c ->
                    c.copy(glassTint = androidx.compose.ui.graphics.lerp(c.glassTint, tintColor.copy(alpha = 0.22f), tintAmount))
                }
                // Resolve the foreground at the provider. Keep the player palette and glass tints intact.
                val darkNav = chromeColors.isDark
                val seed = if (darkNav) darkChromePalette.action else lightChromePalette.action
                val navInk = if (darkNav && !prefs.softenDarkAccent) darkChromePalette.action
                    else remember(seed, darkNav) { GlassContrastPolicy.navigationInk(seed, darkNav) }
                val navColors = chromeColors.copy(action = navInk, accent = navInk)
                CompositionLocalProvider(app.qsmusic.core.designsystem.component.LocalChromeOnDark provides chromeDark) {
                if (designB) {
                    if (navMenuOpen) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { navMenuOpen = false } })
                    }
                    CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides navColors) {
                    DesignBChrome(
                        hasMiniPlayer = hasMiniPlayer,
                        menu = { mod ->
                            ProvideGlasmio(backdrop) {
                                CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides navColors) {
                                    LiquidTabMenu(
                                        items = tabs.map { it.tab } + GlassTab(UiText.BackToTop(), R.drawable.ic_arrow_up),
                                        selectedIndex = tabs.indexOf(currentTab).coerceAtLeast(0),
                                        expanded = navMenuOpen,
                                        onExpandedChange = { navMenuOpen = it },
                                        onSelect = { i ->
                                            tabs.getOrNull(i)?.let(selectTab) ?: scrollToTopEvents.tryEmit(Unit)
                                        },
                                        backdrop = backdrop,
                                        modifier = mod,
                                        liquid = appSettings.navBarMaterial == app.qsmusic.core.model.NavBarMaterial.Liquid,
                                        itemHeight = navMetrics.designBItemHeightDp.dp,
                                        expandedWidth = navMetrics.designBExpandedWidthDp.dp,
                                    )
                                }
                            }
                        },
                        miniPlayer = { mod ->
                            ProvideGlasmio(backdrop) {
                                CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides chromeColors) {
                                    GlassMiniPlayer(
                                        controls = appSettings.personalization.mini,
                                        liquid = appSettings.miniMaterial == app.qsmusic.core.model.NavBarMaterial.Liquid,
                                        backdrop = backdrop,
                                        powerSaving = appSettings.powerSaving,
                                    state = miniState.value.miniControls(appSettings),
                                        onOpen = { navMenuOpen = false; nowPlaying.open() },
                                        onPlayPause = player::togglePlayPause,
                                        onNext = player::next,
                                        onPrevious = player::previous,
                                        onCapsuleBounds = { nowPlaying.miniCapsule = it },
                                        onArtBounds = { nowPlaying.miniArt = it },
                                        bodyFocusRequester = miniPlayerFocus,
                                        onRetryFailure = { f -> player.retryFailedCurrentTrack(f.operationId, f.trackKey) },
                                        height = miniHeight,
                                        showSubtitle = miniMetrics.showSubtitle,
                                        modifier = mod,
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 8.dp),
                    )
                    }
                } else {
                CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides navColors) {
                GlasmioChrome(
                    tabs = tabs,
                    backdrop = backdrop,
                    minimize = minimizeState,
                    hasMiniPlayer = hasMiniPlayer,
                    miniHeight = miniHeight,
                    navBarHeight = navBarHeight,
                    legacyNavBarHeight = legacyNavBarHeight,
                    navBarMaterial = appSettings.navBarMaterial,
                    selected = currentTab,
                    onSelect = selectTab,
                    onExpand = { minimized = false },
                    onBackToTop = { scrollToTopEvents.tryEmit(Unit); minimized = false },
                    miniPlayer = { mod ->
                        ProvideGlasmio(backdrop) {
                            CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides chromeColors) {
                                GlassMiniPlayer(
                                    controls = appSettings.personalization.mini,
                                    liquid = appSettings.miniMaterial == app.qsmusic.core.model.NavBarMaterial.Liquid,
                                    backdrop = backdrop,
                                    powerSaving = appSettings.powerSaving,
                                    state = miniState.value.miniControls(appSettings),
                                    onOpen = { nowPlaying.open() },
                                    onPlayPause = player::togglePlayPause,
                                    onNext = player::next,
                                    onPrevious = player::previous,
                                    onCapsuleBounds = { nowPlaying.miniCapsule = it },
                                    onArtBounds = { nowPlaying.miniArt = it },
                                    bodyFocusRequester = miniPlayerFocus,
                                    onRetryFailure = { f -> player.retryFailedCurrentTrack(f.operationId, f.trackKey) },
                                    height = miniHeight,
                                    showSubtitle = miniMetrics.showSubtitle,
                                    modifier = mod,
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                )
                }
                }
                selectionFailure?.let { failed ->
                    if (!nowPlaying.coversApp) {
                        val title = when (failed.action) {
                            app.qsmusic.core.model.PlaybackRecoveryAction.SignInSource -> androidx.compose.ui.res.stringResource(
                                app.qsmusic.feature.player.R.string.playback_selection_sign_in,
                                failed.source.label,
                                failed.trackTitle.ifBlank { failed.source.label },
                            )
                            else -> androidx.compose.ui.res.stringResource(
                                app.qsmusic.feature.player.R.string.playback_selection_failed,
                                failed.trackTitle.ifBlank { failed.source.label },
                            )
                        }
                        val signInAction = if (failed.action == app.qsmusic.core.model.PlaybackRecoveryAction.SignInSource) {
                            app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                                label = androidx.compose.ui.res.stringResource(R.string.recovery_sign_in),
                                onClick = {
                                    player.dismissFailure(failed.operationId)
                                    openSourceSignIn(failed.source)
                                },
                                primary = true,
                            )
                        } else null
                        app.qsmusic.core.designsystem.component.RecoveryInlineBanner(
                            title = title,
                            action = signInAction,
                            diagnostics = listOf(failed.detail),
                            onDismiss = { player.dismissFailure(failed.operationId) },
                            onDark = chromeDark >= 0.5f,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = bottomChrome + 8.dp),
                        )
                    }
                }
                }
            }
        }
    } } }
    }
    PhoneNoticeHost(
        isYearEdition = edition.special,
        source = noticeBackdrop,
        powerSaving = appSettings.powerSaving,
        localNotes = localNotes, onLocalNotes = { localNotes = it },
        onRecord = { recordNotice = it },
        failure = playbackFailure,
        onExpanded = { noticeExpanded = it },
        onDark = darkSurface,
        ready = activeEntry != null && !nowPlaying.coversApp,
        feedback = feedbackBanner && !inFeedback,
        update = updateBanner,
        releaseSheet = releaseSheet,
        presentRelease = appVm::presentRelease,
        closeRelease = appVm::closeRelease,
        dismissFeedback = appVm::dismissFeedbackBanner,
        dismissUpdate = appVm::dismissUpdateBanner,
    )
    }
    }
}

private val CompactButton = 52.dp
private val ChromeGap = 8.dp

private fun chromeHeight(
    hasMiniPlayer: Boolean,
    miniHeight: androidx.compose.ui.unit.Dp,
    navBarHeight: androidx.compose.ui.unit.Dp,
) = if (hasMiniPlayer) miniHeight + ChromeGap + navBarHeight else navBarHeight

@Composable
private fun GlasmioChrome(
    tabs: List<TopLevel>,
    backdrop: com.kyant.backdrop.Backdrop,
    minimize: State<Float>,
    hasMiniPlayer: Boolean,
    miniHeight: androidx.compose.ui.unit.Dp,
    navBarHeight: androidx.compose.ui.unit.Dp,
    legacyNavBarHeight: androidx.compose.ui.unit.Dp,
    navBarMaterial: app.qsmusic.core.model.NavBarMaterial,
    selected: TopLevel,
    onSelect: (TopLevel) -> Unit,
    onExpand: () -> Unit,
    onBackToTop: () -> Unit,
    miniPlayer: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val home = ImageVector.vectorResource(R.drawable.ic_home)
    val platforms = ImageVector.vectorResource(R.drawable.ic_grid)
    val library = ImageVector.vectorResource(R.drawable.ic_library)
    val search = ImageVector.vectorResource(R.drawable.ic_search)
    val me = ImageVector.vectorResource(R.drawable.ic_person)
    val moreIcon = ImageVector.vectorResource(R.drawable.ic_more)
    val resolver = remember(home, platforms, library, search, me, moreIcon) {
        GlasmioIconResolver { name ->
            when (name) {
                SfSymbol.HouseFilled.systemName -> home
                SfSymbol.Layers.systemName -> platforms
                SfSymbol.SquareStackFilled.systemName -> library
                SfSymbol.Search.systemName -> search
                SfSymbol.PersonFilled.systemName -> me
                SfSymbol.Ellipsis.systemName -> moreIcon
                else -> null
            }
        }
    }
    val moreLabel = androidx.compose.ui.res.stringResource(R.string.nav_overflow_more)
    val moreSelectedDesc = androidx.compose.ui.res.stringResource(R.string.nav_overflow_selected_desc, selected.tab.label)
    val shortLabels = tabs.associateWith { androidx.compose.ui.res.stringResource(it.shortLabelRes) }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val morphMenu = app.qsmusic.core.designsystem.component.LocalMorphMenu.current
    val navLabelStyle = remember {
        androidx.compose.ui.text.TextStyle(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
        )
    }
    var moreAnchorBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var barBoundsInRoot by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    BoxWithConstraints(modifier.height(chromeHeight(hasMiniPlayer, miniHeight, navBarHeight))) {
        val density = LocalDensity.current
        val h = maxHeight
        val w = maxWidth
        val rowCenter = h - navBarHeight / 2
        fun px(d: androidx.compose.ui.unit.Dp) = with(density) { d.roundToPx() }
        val t = minimize.value.coerceIn(0f, 1f)
        val availableInnerPx = with(density) { (w - 8.dp).toPx().coerceAtLeast(1f) }
        val slotReservePx = with(density) { 8.dp.toPx() }
        val plan = remember(tabs, selected, shortLabels, moreLabel, availableInnerPx, density.density, density.fontScale) {
            val candidates = tabs.map { tab ->
                val full = tab.tab.label
                val short = shortLabels[tab] ?: full
                app.qsmusic.core.designsystem.component.NavTabCandidate(
                    key = tab,
                    fullLabel = full,
                    shortLabel = short,
                    fullWidthPx = measurer.measure(full, style = navLabelStyle, maxLines = 1, softWrap = false).size.width.toFloat(),
                    shortWidthPx = measurer.measure(short, style = navLabelStyle, maxLines = 1, softWrap = false).size.width.toFloat(),
                )
            }
            val moreWidthPx = measurer.measure(moreLabel, style = navLabelStyle, maxLines = 1, softWrap = false).size.width.toFloat()
            app.qsmusic.core.designsystem.component.planBottomNavTabs(
                entries = candidates,
                selectedKey = selected,
                availableInnerWidthPx = availableInnerPx,
                slotHorizontalReservePx = slotReservePx,
                moreLabelWidthPx = moreWidthPx,
            )
        }
        val openOverflowMenu: () -> Unit = {
            val fallbackAnchor = barBoundsInRoot?.let { b ->
                val slotW = b.width / (plan.visible.size + 1).coerceAtLeast(1)
                androidx.compose.ui.geometry.Rect(b.right - slotW, b.top, b.right, b.bottom)
            } ?: androidx.compose.ui.geometry.Rect(0f, 0f, 120f, 120f)
            val anchor = moreAnchorBounds ?: fallbackAnchor
            val overflowItems = plan.overflow.map { candidate ->
                app.qsmusic.core.designsystem.component.MorphMenuItem(
                    label = candidate.fullLabel,
                    icon = candidate.key.tab.icon,
                    checked = candidate.key == selected,
                    role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
                    onClick = { onSelect(candidate.key) },
                )
            }
            if (overflowItems.isNotEmpty()) {
                morphMenu.open(
                    key = "nav_overflow_more",
                    anchor = anchor,
                    items = overflowItems,
                    width = 216.dp,
                    bare = true,
                ) {}
            }
        }
        val glasmioItems: List<GlasmioTabItem<GlasmioNavKey>> = buildList {
            plan.visible.forEach { slot ->
                add(
                    GlasmioTabItem(
                        key = GlasmioNavKey.Tab(slot.key),
                        label = slot.displayLabel,
                        symbol = slot.key.sfSymbol,
                        contentDescription = slot.fullLabel,
                    ),
                )
            }
            if (plan.overflow.isNotEmpty()) {
                add(
                    GlasmioTabItem(
                        key = GlasmioNavKey.OverflowMore,
                        label = moreLabel,
                        symbol = SfSymbol.Ellipsis,
                        contentDescription = if (plan.selectedInOverflow) moreSelectedDesc else moreLabel,
                    ),
                )
            }
        }
        val selectedNavKey: GlasmioNavKey = if (plan.selectedInOverflow) GlasmioNavKey.OverflowMore else GlasmioNavKey.Tab(selected)
        val handleNavKey: (GlasmioNavKey) -> Unit = { key ->
            when (key) {
                is GlasmioNavKey.Tab -> onSelect(key.tab)
                GlasmioNavKey.OverflowMore -> openOverflowMenu()
            }
        }

        // 严格跟随 navBarMaterial（磨砂玻璃用 liquidGlass，液态玻璃用 Glasmio GlassIconButton），不再在磨砂模式下退回液态材质。
        val isFrostedNav = navBarMaterial == app.qsmusic.core.model.NavBarMaterial.Frosted
        @Composable
        fun NavCircleButton(icon: Int, label: String, onClick: () -> Unit, btnModifier: Modifier) {
            if (!isFrostedNav) {
                GlassIconButton(backdrop, icon, label, onClick, btnModifier.qsFocusRing(androidx.compose.foundation.shape.CircleShape), size = CompactButton)
            } else {
                val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressScale by androidx.compose.animation.core.animateFloatAsState(
                    if (pressed) 1.07f else 1f,
                    androidx.compose.animation.core.spring(dampingRatio = 0.68f, stiffness = 460f),
                    label = "frostedNavCircle",
                )
                Box(
                    btnModifier
                        .size(CompactButton)
                        .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                        .liquidGlass(backdrop)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .qsFocusRing(androidx.compose.foundation.shape.CircleShape)
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        painter = androidx.compose.ui.res.painterResource(icon),
                        contentDescription = label,
                        tint = Qs.colors.label,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        fun phase(value: Float, start: Float, end: Float): Float {
            val u = ((value - start) / (end - start)).coerceIn(0f, 1f)
            return u * u * (3f - 2f * u)
        }
        val glassLeftAlpha = phase(t, .32f, .87f)
        val navBarAlpha = (1f - glassLeftAlpha).coerceIn(0f, 1f)
        val navBarActive = navBarAlpha >= 0.5f
        val leftCircleActive = glassLeftAlpha >= 0.5f
        val backToTopActive = t >= 0.5f
        if (hasMiniPlayer) {
            miniPlayer(
                Modifier
                    .offset {
                        val t = minimize.value.coerceIn(0f, 1f)
                        IntOffset(px((CompactButton + ChromeGap) * phase(t, 0f, .85f)),
                            px((rowCenter - miniHeight / 2) * phase(t, .17f, 1f)))
                    }
                    .layout { measurable, constraints ->
                        val t = minimize.value.coerceIn(0f, 1f)
                        val width = (w - (CompactButton + ChromeGap) * 2 * phase(t, 0f, .85f)).roundToPx().coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
            )
        }
        val inactiveMod = Modifier
            .clearAndSetSemantics {}
            .focusProperties {
                canFocus = false
                onEnter = { cancelFocusChange() }
            }
        if (tabs.size == 1 && navBarAlpha > .01f) {
            NavCircleButton(
                selected.tab.icon, selected.tab.label,
                { if (t > .5f) onExpand() else onSelect(selected) },
                Modifier.align(Alignment.BottomCenter)
                    .offset { IntOffset(0, -px((navBarHeight - CompactButton) / 2)) }
                    .graphicsLayer { alpha = navBarAlpha }
                    .then(if (navBarActive) Modifier else inactiveMod),
            )
        } else if (android.os.Build.VERSION.SDK_INT < 31 && navBarAlpha > 0.01f) {
            val legacyTabs = buildList {
                plan.visible.forEach { slot -> add(GlassTab(slot.displayLabel, slot.key.tab.icon, slot.fullLabel)) }
                if (plan.overflow.isNotEmpty()) {
                    add(GlassTab(moreLabel, R.drawable.ic_more, if (plan.selectedInOverflow) moreSelectedDesc else moreLabel))
                }
            }
            val legacySelected = if (plan.selectedInOverflow) legacyTabs.lastIndex else plan.visible.indexOfFirst { it.key == selected }.coerceAtLeast(0)
            app.qsmusic.core.designsystem.component.liquid.LiquidBottomTabs(
                tabs = legacyTabs,
                selectedIndex = legacySelected,
                onSelect = { idx ->
                    if (t > 0.5f) {
                        onExpand()
                    } else if (plan.overflow.isNotEmpty() && idx == legacyTabs.lastIndex) {
                        openOverflowMenu()
                    } else {
                        plan.visible.getOrNull(idx)?.key?.let(onSelect)
                    }
                },
                backdrop = backdrop,
                barHeight = legacyNavBarHeight,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .onGloballyPositioned { barBoundsInRoot = it.boundsInRoot() }
                    .graphicsLayer {
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        scaleX = 1f - 0.68f * t
                        alpha = navBarAlpha
                    }
                    .then(if (navBarActive) Modifier else inactiveMod),
            )
        } else if (navBarAlpha > 0.01f) {

            ProvideGlasmio(backdrop) {
                val platter: Modifier? = when {
                    isFrostedNav -> Modifier.liquidGlass(backdrop)
                    app.qsmusic.core.designsystem.component.LocalGlassLevel.current != 1 ->
                        app.qsmusic.core.designsystem.component.capsuleChromeSurface(backdrop, liquid = true)
                    else -> null
                }
                GlasmioIconProvider(resolver = resolver) {
                    val renderNavBar: @Composable () -> Unit = {
                        GlasmioNavigationBar(
                            items = glasmioItems,
                            selectedKey = selectedNavKey,
                            onSelected = handleNavKey,
                            onReselect = handleNavKey,
                            onExpand = onExpand,
                            compactProgress = minimize,
                            compactSize = CompactButton,
                            barHeight = navBarHeight,
                            onItemBoundsChanged = { key, rect ->
                                if (key == GlasmioNavKey.OverflowMore) moreAnchorBounds = rect
                            },
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .onGloballyPositioned { barBoundsInRoot = it.boundsInRoot() }
                                .graphicsLayer { alpha = navBarAlpha }
                                .then(if (navBarActive) Modifier else inactiveMod),
                        )
                    }
                    if (platter != null) {
                        CompositionLocalProvider(io.github.neoruaa.glasmio.ui.LocalNavigationSurfaceOverride provides platter) {
                            renderNavBar()
                        }
                    } else {
                        renderNavBar()
                    }
                }
            }
        }
        if (glassLeftAlpha > 0.01f) {
            NavCircleButton(
                selected.tab.icon, UiText.ExpandNavigation(), onExpand,
                Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(0, -px((navBarHeight - CompactButton) / 2)) }
                    .graphicsLayer { alpha = glassLeftAlpha }
                    .then(if (leftCircleActive) Modifier else inactiveMod),
            )
        }
        if (t > 0.02f) {
            val s = 0.6f + 0.4f * t
            NavCircleButton(
                R.drawable.ic_arrow_up, UiText.BackToTop(), onBackToTop,
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset { IntOffset(0, -px((navBarHeight - CompactButton) / 2)) }
                    .graphicsLayer { alpha = t; scaleX = s; scaleY = s }
                    .then(if (backToTopActive) Modifier else inactiveMod),
            )
        }
    }
}

private fun androidx.navigation.NavGraphBuilder.composable(
    route: String,
    arguments: List<androidx.navigation.NamedNavArgument> = emptyList(),
    content: @Composable androidx.compose.animation.AnimatedContentScope.(NavBackStackEntry) -> Unit,
) = navComposable(route, arguments) { entry ->
    CompositionLocalProvider(
        LocalNavAnimatedScope provides this,
        app.qsmusic.core.designsystem.theme.LocalPage provides when {
            route.endsWith("/songs") -> "artistSongs"
            else -> route.substringBefore("/{")
        },
    ) { content(entry) }
}

/** Measure the animated menu first. The player receives the remaining width in the same pass. */
@Composable
private fun DesignBChrome(
    hasMiniPlayer: Boolean,
    menu: @Composable (Modifier) -> Unit,
    miniPlayer: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            if (hasMiniPlayer) Box { miniPlayer(Modifier) }
            Box { menu(Modifier) }
        },
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val trigger = TabMenuButtonSize.roundToPx()
        val nav = children.last().measure(loose)
        val row = planDesignBRow(
            constraints.maxWidth, nav.width, trigger, ChromeGap.roundToPx(), LiquidTabScale, hasMiniPlayer,
        )
        val player = if (hasMiniPlayer) children.first().measure(
            loose.copy(minWidth = row.playerWidth, maxWidth = row.playerWidth),
        ) else null
        val rowHeight = maxOf(trigger, player?.height ?: 0)
        val lift = (rowHeight - trigger) / 2
        val height = maxOf(rowHeight, nav.height + lift).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            player?.placeRelative(row.playerStart, height - (rowHeight + player.height) / 2)
            nav.placeRelative(row.menuStart, height - nav.height - lift)
        }
    }
}
