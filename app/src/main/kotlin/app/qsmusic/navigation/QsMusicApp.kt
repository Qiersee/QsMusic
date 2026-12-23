package app.qsmusic.navigation

import app.qsmusic.core.model.UiText

import android.net.Uri
import androidx.core.net.toUri
import androidx.navigation.compose.currentBackStackEntryAsState
import android.widget.Toast
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
private enum class TopLevel(val route: String, private val titleKey: UiText, private val icon: Int) {
    Home(Routes.HOME, UiText.Home, R.drawable.ic_home),
    Platforms(Routes.PLATFORMS, UiText.Platforms, R.drawable.ic_grid),
    Library(Routes.LIBRARY, UiText.Library, R.drawable.ic_library),
    Search(Routes.SEARCH, UiText.Search, R.drawable.ic_search),
    // 账号门户做成底栏入口，设置收在里面。
    Me(Routes.ME, UiText.Me, R.drawable.ic_person);

    val tab: GlassTab get() = GlassTab(titleKey(), icon)
}

private val topLevelRoutes = TopLevel.entries.map { it.route }.toSet()

// 直接迁移 MelaChat（McMotion）的页面切换曲线：320ms Standard (0.2, 0, 0, 1) 全宽横移，
// 预测性返回与普通返回共用同一套横移曲线，底栏入口切换用 260ms 1/6 位移 + 淡入淡出。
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
fun QsMusicApp() {
    val context = LocalContext.current
    val appVm = hiltViewModel<AppViewModel>()
    val appSettings by appVm.settings.collectAsState()
    val initial by appVm.startupTab.collectAsState()
    val initialName = initial ?: return
    val graphRoot = androidx.compose.runtime.saveable.rememberSaveable { TopLevel.valueOf(initialName) }
    var root by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(graphRoot) }
    val prefs = appSettings.personalization
    val tabs = remember(prefs.tabs, prefs.hiddenTabs) {
        prefs.visibleTabs.map { TopLevel.valueOf(it.name) }
    }
    val nav = rememberNavController()
    val nowPlaying = rememberNowPlayingController()
    val ambientPaused = remember(nowPlaying) { androidx.compose.runtime.derivedStateOf { nowPlaying.coversApp } }
    // Activity-scoped: the same instance the now-playing card uses.
    val player: PlayerViewModel = hiltViewModel()
    // 播放进度每 0.5 秒刷新一次；根界面只读需要的字段，进度变化不再让整个 App 重组。
    val playbackState = player.state.collectAsStateWithLifecycle()
    val openHighlight: (app.qsmusic.feature.settings.HighlightTarget) -> Unit = { target ->
        when (target) {
            app.qsmusic.feature.settings.HighlightTarget.Preference -> nav.navigate(Routes.ABOUT + "?highlights=true")
            app.qsmusic.feature.settings.HighlightTarget.Spotify -> nav.navigate(Routes.SPOTIFY_ACCOUNT)
            app.qsmusic.feature.settings.HighlightTarget.HomeSettings -> nav.navigate(Routes.PERSONALIZE + "?tab=3")
            app.qsmusic.feature.settings.HighlightTarget.Playback -> nav.navigate(Routes.SETTINGS_PLAYBACK)
        }
    }
    val playbackError by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.error } }

    LaunchedEffect(playbackError) {
        playbackError?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            player.clearError()
        }
    }

    // The highlighted tab is the one the current page was opened from.
    val activeEntry by nav.currentBackStackEntryAsState()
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

    // 已经在某个入口里再点它的图标：回到这个入口的第一页 / 退一页 / 不动（设置里可改）。
    val appMessage by appVm.message.collectAsState()
    val updateBanner by appVm.updateBanner.collectAsState()
    val feedbackBanner by appVm.feedbackBanner.collectAsState()
    val inFeedback = activeEntry?.destination?.route == Routes.FEEDBACK
    LaunchedEffect(inFeedback) {
        if (inFeedback) appVm.dismissFeedbackBanner()
    }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(appMessage) {
        appMessage?.let { android.widget.Toast.makeText(appContext, it, android.widget.Toast.LENGTH_SHORT).show(); appVm.consumeMessage() }
    }
    val tabSwitch = remember { TabSwitchTracker() }
    LaunchedEffect(activeEntry?.id) {
        if (activeEntry != null) {
            kotlinx.coroutines.delay(TAB_MS.toLong() + 80L)
            tabSwitch.clear()
        }
    }
    val scrollToTopEvents = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val selectTab: (TopLevel) -> Unit = { tab ->
        val onRoot = activeEntry?.destination?.route == tab.route
        when {
            tab !in tabs -> Unit
            tab != ownerTab -> {
                tabSwitch.record(ownerTab, tab, activeEntry?.id)
                nav.openTab(tab, root)
            }
            onRoot -> Unit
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

    val backdrop = rememberLayerBackdrop()
    val hasMiniPlayer by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track != null } }
    val designB = appSettings.navStyle == NavStyle.B
    // 设计 B 的竖向菜单是否展开。
    var navMenuOpen by remember { mutableStateOf(false) }
    if (!designB) navMenuOpen = false
    BackHandler(navMenuOpen) { navMenuOpen = false }
    val bottomChrome = (if (designB) TabMenuButtonSize else chromeHeight(hasMiniPlayer)) + 24.dp

    // 往下滚收起底栏，往上滚展开；右侧「回到顶部」通过事件流广播给所有页面。
    var minimized by remember { mutableStateOf(false) }
    val minimizeState = animateFloatAsState(if (minimized && hasMiniPlayer) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 360f), label = "tabBarMinimize")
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
    val contentPadding = PaddingValues(top = top, bottom = bottomChrome + 32.dp)
    val back: () -> Unit = { nav.popBackStack() }

    val openArtist: (app.qsmusic.core.model.Artist) -> Unit = { a ->
        if (a.id.startsWith(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX)) {
            nav.navigate(Routes.biliUp(a.id.removePrefix(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX), a.name))
        } else {
            nav.navigate(Routes.artist(a.id))
        }
    }
    val openArtistId: (String) -> Unit = { id ->
        if (id.startsWith(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX)) {
            nav.navigate(Routes.biliUp(id.removePrefix(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX)))
        } else {
            nav.navigate(Routes.artist(id))
        }
    }

    // 长按菜单宿主。
    run {
    CompositionLocalProvider(
        app.qsmusic.core.designsystem.component.LocalGlassLevel provides appSettings.glassLevel,
        app.qsmusic.core.designsystem.component.LocalTrackActions provides appVm,
    ) {
    MorphMenuHost { SheetHost { ContextMenuHost {
        NowPlayingHost(
            nowPlaying,
            onOpenArtist = openArtist,
            onOpenAlbum = { nav.navigate(Routes.album(it)) },
        ) {
            Box(Modifier.fillMaxSize().background(Qs.colors.background)) {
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
                        // 与 MelaChat 一致，预测性返回与普通返回共用同一套 Standard 全宽横移。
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
                                onLogin = { nav.navigate(Routes.SETTINGS) },
                                onOpenList = { nav.navigate(Routes.tracks(it)) },
                                onOpenPlaylist = { nav.navigate(Routes.playlist(it.id)) },
                            )
                        }
                        composable(Routes.PLATFORMS) {
                            app.qsmusic.feature.platforms.PlatformsScreen(
                                contentPadding = contentPadding,
                                onOpenPlatformSearch = { src -> nav.navigate(Routes.platformSearch(src)) },
                                lxTitle = app.qsmusic.feature.settings.lxPlatformTitle(),
                                onLxManage = { nav.navigate("lxSources") },
                                onLxSearch = { nav.navigate("lxSearch/$it") },
                                onOpenPlaylist = { id, lx -> nav.navigate(Routes.playlist(id).withLxRoute(lx)) },
                                onOpenAlbum = { id, lx -> nav.navigate(Routes.album(id).withLxRoute(lx)) },
                                onOpenArtist = { id, lx -> if (lx == null) openArtistId(id) else nav.navigate(Routes.artist(id).withLxRoute(lx)) },
                                onOpenBiliUp = { uid, name -> nav.navigate(Routes.biliUp(uid.toString(), name)) },
                                onOpenSignIn = { src ->
                                    when (src) {
                                        Source.Netease -> nav.navigate(Routes.NETEASE_LOGIN)
                                        Source.Spotify -> nav.navigate(Routes.SPOTIFY_LOGIN)
                                        Source.Kugou -> nav.navigate(Routes.KUGOU_LOGIN)
                                        Source.QQ -> nav.navigate(Routes.QQ_LOGIN)
                                        Source.AppleMusic -> nav.navigate(Routes.APPLE_LOGIN)
                                        Source.YouTube -> nav.navigate(Routes.YOUTUBE_LOGIN)
                                        Source.Bilibili -> nav.navigate(Routes.BILIBILI_LOGIN)
                                        Source.Qishui -> nav.navigate(Routes.QISHUI_LOGIN)
                                        Source.Local -> nav.navigate(Routes.SETTINGS)
                                    }
                                },
                                onOpenManagePlatforms = { nav.navigate(Routes.SETTINGS) },
                            )
                        }
                        composable(Routes.LIBRARY) {
                            LibraryScreen(
                                contentPadding,
                                onOpenPlaylist = { nav.navigate(Routes.playlist(it.id)) },
                                onLogin = { nav.navigate(Routes.SETTINGS) },
                                onOpenAlbum = { nav.navigate(Routes.album(it)) },
                                onOpenRecent = { nav.navigate(Routes.tracks(app.qsmusic.feature.home.HomeList.LocalRecent)) },
                                onOpenDailyArchives = { nav.navigate(Routes.DAILY_ARCHIVES) },
                            )
                        }
                        composable(Routes.SEARCH) { SearchScreen(contentPadding,
                                onLxAlbum = { id, lx -> nav.navigate(Routes.album(id).withLxRoute(lx)) },
                                onLxArtist = { id, lx -> nav.navigate(Routes.artist(id).withLxRoute(lx)) },
                                onOpenAlbum = { nav.navigate(Routes.album(it)) }, onOpenArtist = { openArtistId(it.id) }, onOpenRecognize = { nav.navigate(Routes.RECOGNIZE) }) }
                        composable(
                            Routes.PLATFORM_SEARCH,
                            arguments = listOf(navArgument(Routes.PLATFORM_SEARCH_ARG) { type = NavType.StringType }),
                        ) { entry ->
                            val raw = entry.arguments?.getString(Routes.PLATFORM_SEARCH_ARG)
                            val src = raw?.let { runCatching { Source.valueOf(it) }.getOrNull() }
                            SearchScreen(
                                contentPadding = contentPadding,
                                onOpenAlbum = { nav.navigate(Routes.album(it)) },
                                onOpenArtist = { openArtistId(it.id) },
                                onOpenRecognize = { nav.navigate(Routes.RECOGNIZE) },
                                lockedSource = src,
                                onBack = back,
                            )
                        }
                        composable(Routes.RECOGNIZE) { app.qsmusic.feature.search.RecognizeScreen(contentPadding, onBack = back) }
                        composable(Routes.ME) {
                            MeScreen(
                                contentPadding,
                                onLogin = { nav.navigate(Routes.NETEASE_LOGIN) },
                                onOpenAccount = { nav.navigate(Routes.SETTINGS_ACCOUNT) },
                                onOpenLiked = { nav.navigate(Routes.playlist(it.id)) },
                                onOpenDaily = { nav.navigate(Routes.tracks(HomeList.SmartDaily)) },
                                onOpenRecent = { nav.navigate(Routes.tracks(HomeList.Recent)) },
                                onOpenStats = { nav.navigate(Routes.STATS) },
                                onOpenDownloads = { nav.navigate(Routes.DOWNLOADS) },
                                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                                onOpenAbout = { nav.navigate(Routes.ABOUT) },
                            )
                        }
                        composable(Routes.STATS) { ListeningStatsScreen(contentPadding, onBack = back) }
                        composable(Routes.DAILY_ARCHIVES) {
                            DailyArchiveListScreen(
                                contentPadding,
                                onBack = back,
                                onOpenDate = { date -> nav.navigate(Routes.dailyArchiveDetail(date, autoPlay = false)) },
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
                                onOpenSongs = { nav.navigate(Routes.artistSongs(id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onOpenAlbum = { nav.navigate(Routes.album(it.id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onOpenAlbumId = { nav.navigate(Routes.album(it).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onSwitchSource = { newId -> nav.navigate(Routes.artist(newId)) { popUpTo(Routes.ARTIST) { inclusive = true } } },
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
                                onOpenArtist = { nav.navigate(Routes.artist(it.id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onOpenAlbum = { nav.navigate(Routes.album(it.id).withLxRoute(entry.arguments?.getString("lxId"))) },
                                onSwitchSource = { newId -> nav.navigate(Routes.album(newId)) { popUpTo(Routes.ALBUM) { inclusive = true } } },
                            )
                        }
                        composable(
                            Routes.TRACKS,
                            arguments = listOf(navArgument(TrackListViewModel.LIST_ARG) { type = NavType.StringType }),
                        ) {
                            TrackListScreen(contentPadding, onBack = back)
                        }
                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                contentPadding,
                                onBack = back,
                                onPersonalize = { nav.navigate(Routes.PERSONALIZE) },
                                onFonts = { nav.navigate(Routes.DISPLAY) },
                                onPlayerStyle = { nav.navigate(Routes.PLAYER_STYLE) },
                                onMotion = { nav.navigate(Routes.EFFECTS) },
                                onModels = { nav.navigate("settings/models") },
                                onLx = { nav.navigate("lxSources") },
                                onLyrics = { nav.navigate(Routes.LYRIC_EFFECTS) },
                                onEq = { nav.navigate(Routes.SETTINGS_EQ) },
                                onOpenPlayback = { nav.navigate(Routes.SETTINGS_PLAYBACK) },
                                onOpenFloatingLyrics = { nav.navigate(Routes.SETTINGS_FLOATING_LYRICS) },
                                onOpenOffline = { nav.navigate(Routes.SETTINGS_OFFLINE) },
                                onOpenPriority = { nav.navigate(Routes.SETTINGS_PRIORITY) },
                                onOpenHidden = { nav.navigate(Routes.SETTINGS_HIDDEN) },
                                onOpenLogs = { nav.navigate(Routes.SETTINGS_LOGS) },
                                onOpenAccount = { nav.navigate(Routes.SETTINGS_ACCOUNT) },
                                onLogin = { nav.navigate(Routes.NETEASE_LOGIN) },
                                onSpotifyLogin = { nav.navigate(Routes.SPOTIFY_LOGIN) },
                                onOpenSpotify = { nav.navigate(Routes.SPOTIFY_ACCOUNT) },
                                onKugouLogin = { nav.navigate(Routes.KUGOU_LOGIN) },
                                onOpenKugou = { nav.navigate(Routes.KUGOU_ACCOUNT) },
                                onQqLogin = { nav.navigate(Routes.QQ_LOGIN) },
                                onOpenQq = { nav.navigate(Routes.QQ_ACCOUNT) },
                                onAppleLogin = { nav.navigate(Routes.APPLE_LOGIN) },
                                onOpenApple = { nav.navigate(Routes.APPLE_ACCOUNT) },
                                onOpenYouTube = { nav.navigate(Routes.YOUTUBE_ACCOUNT) },
                                onYouTubeLogin = { nav.navigate(Routes.YOUTUBE_LOGIN) },
                                onOpenBilibili = { nav.navigate(Routes.BILIBILI_SETTINGS) },
                                onQishuiLogin = { nav.navigate(Routes.QISHUI_LOGIN) },
                                onOpenQishui = { nav.navigate(Routes.QISHUI_ACCOUNT) },
                                onOpenAbout = { nav.navigate(Routes.ABOUT) },
                            )
                        }
                        composable(Routes.DISPLAY) {
                            app.qsmusic.feature.settings.FontSettings(contentPadding, back)
                        }
                        composable(
                            Routes.LYRIC_EFFECTS + "?tab={tab}",
                            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 }),
                        ) { entry ->
                            val tab = entry.arguments?.getInt("tab") ?: 0
                            app.qsmusic.feature.settings.LyricsSettings(contentPadding, back, initialTab = tab) { settings ->
                                app.qsmusic.feature.player.LyricEffectsSample(settings)
                            }
                        }
                        composable(Routes.EFFECTS) {
                            app.qsmusic.feature.settings.MotionSettings(contentPadding, back, preview = { options, animated ->
                                val cover by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track?.coverUrl } }
                                val playing by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.isPlaying } }
                                app.qsmusic.feature.player.AlbumMotionPreview(cover, playing, options, animated)
                            })
                        }
                        composable(Routes.PLAYER_STYLE) {
                            val cover by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track?.coverUrl } }
                            app.qsmusic.feature.settings.PlayerStyleScreen(contentPadding, back, cover, onEffects = { lyrics ->
                                nav.navigate(if (lyrics) Routes.LYRIC_EFFECTS else Routes.EFFECTS)
                            })
                        }
                        composable(
                            Routes.PERSONALIZE + "?tab={tab}",
                            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 }),
                        ) { entry ->
                            val track by remember { androidx.compose.runtime.derivedStateOf { playbackState.value.track } }
                            app.qsmusic.feature.settings.PersonalizationScreen(
                                contentPadding, back, track, initialTab = entry.arguments?.getInt("tab") ?: 0,
                            )
                        }
                        composable(Routes.SETTINGS_PLAYBACK) {
                            PlaybackSettingsScreen(contentPadding, onBack = back, onOpenEq = { nav.navigate(Routes.SETTINGS_EQ) })
                        }
                        composable(Routes.SETTINGS_FLOATING_LYRICS) {
                            app.qsmusic.feature.settings.FloatingLyricsScreen(contentPadding, onBack = back)
                        }
                        composable(Routes.SETTINGS_EQ) { app.qsmusic.feature.settings.EqualizerScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_OFFLINE) { app.qsmusic.feature.settings.OfflineSettingsScreen(contentPadding, onBack = back, onOpenDownloads = { nav.navigate(Routes.DOWNLOADS) }) }
                        composable(Routes.DOWNLOADS) { app.qsmusic.feature.settings.DownloadsScreen(contentPadding, onBack = back) }
                        composable("settings/models") {
                            app.qsmusic.feature.settings.ModelSettings(contentPadding, back)
                        }
                        composable("lxSources") {
                            app.qsmusic.feature.settings.LxSettings(contentPadding, back)
                        }
                        composable("lxSearch/{lxId}") { entry ->
                            SearchScreen(contentPadding,
                                onLxAlbum = { id, lx -> nav.navigate(Routes.album(id).withLxRoute(lx)) },
                                onLxArtist = { id, lx -> nav.navigate(Routes.artist(id).withLxRoute(lx)) },
                                onOpenAlbum = { nav.navigate(Routes.album(it)) },
                                onOpenArtist = { openArtistId(it.id) }, lockedLxId = entry.arguments?.getString("lxId"), onBack = back)
                        }
                        composable(Routes.SETTINGS_PRIORITY) { app.qsmusic.feature.settings.PrioritySettingsScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_HIDDEN) { app.qsmusic.feature.settings.HiddenPlaylistsScreen(contentPadding, onBack = back) }
                        composable(Routes.FEEDBACK) { app.qsmusic.feature.settings.FeedbackScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_LOGS) { app.qsmusic.feature.settings.LogSettingsScreen(contentPadding, onBack = back) }
                        composable(Routes.SETTINGS_ACCOUNT) {
                            NeteaseAccountScreen(contentPadding, onBack = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Netease)) })
                        }
                        composable(
                            Routes.ABOUT + "?highlights={highlights}",
                            arguments = listOf(navArgument("highlights") { type = NavType.BoolType; defaultValue = false }),
                        ) { entry ->
                            AboutScreen(
                                contentPadding,
                                focusHighlights = entry.arguments?.getBoolean("highlights") == true,
                                onBack = back,
                                onOpenDisclaimer = { nav.navigate(Routes.DISCLAIMER) },
                                onOpenFeedback = { nav.navigate(Routes.FEEDBACK) },
                                onOpenCore = { nav.navigate("settings/qsmcore") },
                            )
                        }
                        composable("settings/qsmcore") { app.qsmusic.feature.settings.CorePage(contentPadding, back) }
                        composable(Routes.DISCLAIMER) { DisclaimerScreen(contentPadding, onBack = back) }
                        composable(Routes.NETEASE_LOGIN) {
                            NeteaseLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Netease)) })
                        }
                        composable(Routes.SPOTIFY_LOGIN) {
                            SpotifyLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Spotify)) })
                        }
                        composable(Routes.SPOTIFY_ACCOUNT) {
                            SpotifyAccountScreen(contentPadding, onBack = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Spotify)) })
                        }
                        composable(Routes.KUGOU_LOGIN) {
                            KugouLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Kugou)) })
                        }
                        composable(Routes.KUGOU_ACCOUNT) {
                            KugouAccountScreen(contentPadding, onBack = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Kugou)) })
                        }
                        composable(Routes.APPLE_LOGIN) {
                            AppleMusicLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.AppleMusic)) })
                        }
                        composable(Routes.APPLE_ACCOUNT) {
                            AppleMusicAccountScreen(contentPadding, onBack = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.AppleMusic)) })
                        }
                        composable(Routes.YOUTUBE_LOGIN) {
                            app.qsmusic.feature.settings.YouTubeLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.YouTube)) })
                        }
                        composable(Routes.YOUTUBE_ACCOUNT) {
                            app.qsmusic.feature.settings.YouTubeAccountScreen(contentPadding, onBack = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.YouTube)) })
                        }
                        composable(Routes.BILIBILI_SETTINGS) {
                            app.qsmusic.feature.settings.BilibiliSettingsScreen(
                                contentPadding,
                                onBack = back,
                                onOpenLogin = { nav.navigate(Routes.BILIBILI_LOGIN) },
                                onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Bilibili)) },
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
                                onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Qishui)) },
                            )
                        }
                        composable(Routes.QISHUI_ACCOUNT) {
                            app.qsmusic.feature.settings.QishuiAccountScreen(
                                contentPadding,
                                onBack = back,
                                onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.Qishui)) },
                            )
                        }
                        composable(Routes.QQ_LOGIN) {
                            QqLoginScreen(contentPadding, onBack = back, onLoggedIn = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.QQ)) })
                        }
                        composable(Routes.QQ_ACCOUNT) {
                            QqAccountScreen(contentPadding, onBack = back, onOpenFeatures = { nav.navigate(Routes.platformFeatures(Source.QQ)) })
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
                            PlaylistScreen(onOpenArtist = { nav.navigate(Routes.artist(it).withLxRoute(lx)) }, onOpenAlbum = { nav.navigate(Routes.album(it).withLxRoute(lx)) }, contentPadding = contentPadding, onBack = back)
                        }
                    }
                    } }
                }

                // 底栏一带的配色跟随当前页面深浅（首页、今日精选页深色）；玻璃只剩极淡着色，
                // 图标与文字按页面深浅取白或黑，切页时平滑过渡。迷你条材质不变。
                // 着色页（按封面取色）登记的底色，底栏与迷你条的玻璃自动带上这层颜色。
                val pageTint = app.qsmusic.core.designsystem.component.PageTint.current
                val tintAmount by androidx.compose.animation.core.animateFloatAsState(
                    if (pageTint != null) 1f else 0f,
                    androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 157.91367f),
                    label = "chromeTintAmount",
                )
                var lastTint by remember { mutableStateOf(androidx.compose.ui.graphics.Color.Black) }
                androidx.compose.runtime.SideEffect { if (pageTint != null) lastTint = pageTint }
                val tintColor by androidx.compose.animation.animateColorAsState(pageTint ?: lastTint, androidx.compose.animation.core.tween(360), label = "chromeTint")
                val topEntry = activeEntry
                val homeIsDark = when (appSettings.personalization.homeTheme) {
                    app.qsmusic.core.model.HomeTheme.Dark -> true
                    app.qsmusic.core.model.HomeTheme.Light -> false
                    app.qsmusic.core.model.HomeTheme.System -> Qs.colors.isDark
                }
                val chromeOnDark = (topEntry?.destination?.route == Routes.HOME && homeIsDark) ||
                    (topEntry?.destination?.route == Routes.TRACKS &&
                        topEntry.arguments?.getString(TrackListViewModel.LIST_ARG) == app.qsmusic.feature.home.HomeList.SmartDaily.name) ||
                    pageTint != null
                val chromeDark by androidx.compose.animation.core.animateFloatAsState(
                    if (chromeOnDark) 1f else 0f,
                    androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 157.91367f),
                    label = "chromeDark",
                )
                val chromeColors = app.qsmusic.core.designsystem.theme.lerpQsColors(
                    Qs.colors, app.qsmusic.core.designsystem.theme.DarkQsColors, chromeDark,
                ).let { c ->
                    c.copy(glassTint = androidx.compose.ui.graphics.lerp(c.glassTint, tintColor.copy(alpha = 0.22f), tintAmount))
                }
                CompositionLocalProvider(app.qsmusic.core.designsystem.component.LocalChromeOnDark provides (if (Qs.colors.isDark) 1f else chromeDark)) {
                if (designB) {
                    // 点菜单外任意处收起（不选择）。
                    if (navMenuOpen) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { navMenuOpen = false } })
                    }
                    CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides chromeColors) {
                    DesignBChrome(
                        hasMiniPlayer = hasMiniPlayer,
                        menu = { mod ->
                            ProvideGlasmio(backdrop) {
                                CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides chromeColors) {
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
                                        state = playbackState.value,
                                        onOpen = { navMenuOpen = false; nowPlaying.open() },
                                        onPlayPause = player::togglePlayPause,
                                        onNext = player::next,
                                        onPrevious = player::previous,
                                        onCapsuleBounds = { nowPlaying.miniCapsule = it },
                                        onArtBounds = { nowPlaying.miniArt = it },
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
                // （照用户录的 iOS 26 Apple Music 视频）：往下滚时底栏收起，往回滚（或点左边那颗）再展开。
                // 底栏外观换成 Glasmio 的 GlasmioNavigationBar，逻辑与原来一致——主页 / 资料库 / 搜索 / 我的
                // 一条栏；收起时栏变形成左边一颗当前入口圆钮，右边出现「回到顶部」圆钮，迷你播放条（材质不变）落到两颗圆钮中间。
                CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalQsColors provides chromeColors) {
                GlasmioChrome(
                    tabs = tabs,
                    backdrop = backdrop,
                    minimize = minimizeState,
                    hasMiniPlayer = hasMiniPlayer,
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
                                    state = playbackState.value,
                                    onOpen = { nowPlaying.open() },
                                    onPlayPause = player::togglePlayPause,
                                    onNext = player::next,
                                    onPrevious = player::previous,
                                    onCapsuleBounds = { nowPlaying.miniCapsule = it },
                                    onArtBounds = { nowPlaying.miniArt = it },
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
                // 右上角新版本浮动提示条（最左侧关闭键，点击其余区域跳转下载/发布页）。
                app.qsmusic.feature.settings.WhatsNewHost(
                    ready = activeEntry != null && !nowPlaying.coversApp,
                    onOpenHighlight = openHighlight,
                )
                val showReply = feedbackBanner && !inFeedback
                StartupBannerOverlay(
                    label = when {
                        showReply -> androidx.compose.ui.res.stringResource(app.qsmusic.R.string.feedback_reply_banner)
                        updateBanner != null -> "检测到新版本 →"
                        else -> null
                    },
                    backdrop = backdrop,
                    onDismiss = { if (showReply) appVm.dismissFeedbackBanner() else appVm.dismissUpdateBanner() },
                    onOpen = {
                        if (showReply) {
                            appVm.dismissFeedbackBanner()
                            nav.navigate(Routes.FEEDBACK) { launchSingleTop = true }
                        } else updateBanner?.let { rel ->
                            appVm.dismissUpdateBanner()
                            runCatching {
                                appContext.startActivity(
                                    android.content.Intent(android.content.Intent.ACTION_VIEW, rel.url.toUri())
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 12.dp, end = 16.dp),
                )
                }
            }
        }
    } } }
    }
    }
}

@Composable
private fun StartupBannerOverlay(
    label: String?,
    backdrop: com.kyant.backdrop.Backdrop,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var latest by remember { mutableStateOf(label) }
    if (label != null) latest = label
    LaunchedEffect(label) {
        if (label != null) {
            kotlinx.coroutines.delay(5_000L)
            onDismiss()
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = label != null,
        enter = androidx.compose.animation.slideInHorizontally(
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
            initialOffsetX = { it + 80 },
        ) + androidx.compose.animation.fadeIn(tween(220)) + androidx.compose.animation.scaleIn(
            initialScale = 0.90f,
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 400f),
        ),
        exit = androidx.compose.animation.slideOutHorizontally(
            animationSpec = spring(dampingRatio = 0.94f, stiffness = 480f),
            targetOffsetX = { it + 80 },
        ) + androidx.compose.animation.fadeOut(tween(150)),
        modifier = modifier,
    ) {
        val title = latest ?: return@AnimatedVisibility
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .liquidGlass(backdrop)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_close),
                    contentDescription = "关闭",
                    tint = Qs.colors.secondaryLabel,
                    modifier = Modifier.size(14.dp),
                )
            }
            androidx.compose.foundation.layout.Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .clickable(enabled = label != null, onClick = onOpen)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                app.qsmusic.core.designsystem.theme.QsText(
                    text = title,
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    ),
                    color = Qs.colors.label,
                    maxLines = 1,
                )
            }
        }
    }
}

private val CompactButton = 52.dp
private val TabsHeight = NavigationBarSurfaceHeight
private val ChromeGap = 8.dp

/** 底部玻璃区的总高度（展开时：迷你播放条 + 间距 + 底栏）。 */
private fun chromeHeight(hasMiniPlayer: Boolean) = if (hasMiniPlayer) MiniPlayerHeight + ChromeGap + TabsHeight else TabsHeight

/**
 * Glasmio 底栏与迷你播放条的摆放。[minimize] 0 = 展开（迷你条在上、底栏在下），
 * 1 = 收起（一行：当前入口圆钮 · 迷你条 · 回到顶部圆钮，恢复原来的逻辑）。底栏本身的胶囊 → 圆钮形变由 Glasmio 按同一个进度完成，
 * 迷你条按同一个进度插值落到两颗圆钮中间，收起 / 展开是一段连续的形变。
 */
@Composable
private fun GlasmioChrome(
    tabs: List<TopLevel>,
    backdrop: com.kyant.backdrop.Backdrop,
    minimize: State<Float>,
    hasMiniPlayer: Boolean,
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
    // 不打包 Apple 的 SF Symbols：底栏图标解析成我们自己的矢量图。
    val resolver = remember(home, platforms, library, search, me) {
        GlasmioIconResolver { name ->
            when (name) {
                SfSymbol.HouseFilled.systemName -> home
                SfSymbol.Layers.systemName -> platforms
                SfSymbol.SquareStackFilled.systemName -> library
                SfSymbol.Search.systemName -> search
                SfSymbol.PersonFilled.systemName -> me
                else -> null
            }
        }
    }
    val items = listOf(
        GlasmioTabItem(TopLevel.Home, TopLevel.Home.tab.label, SfSymbol.HouseFilled),
        GlasmioTabItem(TopLevel.Platforms, TopLevel.Platforms.tab.label, SfSymbol.Layers),
        GlasmioTabItem(TopLevel.Library, TopLevel.Library.tab.label, SfSymbol.SquareStackFilled),
        GlasmioTabItem(TopLevel.Search, TopLevel.Search.tab.label, SfSymbol.Search),
        GlasmioTabItem(TopLevel.Me, TopLevel.Me.tab.label, SfSymbol.PersonFilled),
    ).filter { it.key in tabs }.sortedBy { tabs.indexOf(it.key) }
    BoxWithConstraints(modifier.height(chromeHeight(hasMiniPlayer))) {
        val density = LocalDensity.current
        val h = maxHeight
        val w = maxWidth
        val rowCenter = h - TabsHeight / 2
        fun px(d: androidx.compose.ui.unit.Dp) = with(density) { d.roundToPx() }
        val t = minimize.value.coerceIn(0f, 1f)
        // 导航栏折叠收尾阶段（t ∈ [0.55, 1]）平滑交叉淡化为左右圆钮；
        // 严格跟随 navBarMaterial（磨砂玻璃用 liquidGlass，液态玻璃用 Glasmio GlassIconButton），不再在磨砂模式下退回液态材质。
        val isFrostedNav = navBarMaterial == app.qsmusic.core.model.NavBarMaterial.Frosted
        @Composable
        fun NavCircleButton(icon: Int, label: String, onClick: () -> Unit, btnModifier: Modifier) {
            if (!isFrostedNav) {
                GlassIconButton(backdrop, icon, label, onClick, btnModifier, size = CompactButton)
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
                        .clickable(interactionSource = interaction, indication = null, onClick = onClick),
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
        val glassLeftAlpha = ((t - 0.55f) / 0.45f).coerceIn(0f, 1f)
        val navBarAlpha = (1f - glassLeftAlpha).coerceIn(0f, 1f)
        if (tabs.size == 1 && navBarAlpha > .01f) {
            NavCircleButton(
                selected.tab.icon, selected.tab.label,
                { if (t > .5f) onExpand() else onSelect(selected) },
                Modifier.align(Alignment.BottomCenter)
                    .offset { IntOffset(0, -px((TabsHeight - CompactButton) / 2)) }
                    .graphicsLayer { alpha = navBarAlpha },
            )
        } else if (android.os.Build.VERSION.SDK_INT < 31 && navBarAlpha > 0.01f) {
            app.qsmusic.core.designsystem.component.liquid.LiquidBottomTabs(
                tabs = tabs.map { it.tab },
                selectedIndex = tabs.indexOf(selected),
                onSelect = { if (t > 0.5f) onExpand() else tabs.getOrNull(it)?.let(onSelect) },
                backdrop = backdrop,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().graphicsLayer {
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                    scaleX = 1f - 0.68f * t
                    alpha = navBarAlpha
                },
            )
        } else if (navBarAlpha > 0.01f) {
            // 支持在外观设置中切换「磨砂玻璃」（liquidGlass）与「液态玻璃」（Glasmio 原生材质）。
            val platter: Modifier? = if (isFrostedNav) {
                Modifier.liquidGlass(backdrop)
            } else {
                null
            }
            ProvideGlasmio(backdrop) {
                GlasmioIconProvider(resolver = resolver) {
                    val renderNavBar: @Composable () -> Unit = {
                        GlasmioNavigationBar(
                            items = items,
                            selectedKey = selected,
                            onSelected = onSelect,
                            onReselect = onSelect,
                            onExpand = onExpand,
                            compactProgress = minimize,
                            compactSize = CompactButton,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .graphicsLayer { alpha = navBarAlpha },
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
                selected.tab.icon, selected.tab.label, onExpand,
                Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(0, -px((TabsHeight - CompactButton) / 2)) }
                    .graphicsLayer { alpha = glassLeftAlpha },
            )
        }
        // 收起时右侧的「回到顶部」圆钮，和左侧圆钮同尺寸、同材质、同一行，随收起进度淡入放大。
        if (t > 0.02f) {
            val s = 0.6f + 0.4f * t
            NavCircleButton(
                R.drawable.ic_arrow_up, UiText.BackToTop(), onBackToTop,
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset { IntOffset(0, -px((TabsHeight - CompactButton) / 2)) }
                    .graphicsLayer { alpha = t; scaleX = s; scaleY = s },
            )
        }
        if (hasMiniPlayer) {
            miniPlayer(
                Modifier
                    .offset {
                        val t = minimize.value.coerceIn(0f, 1f)
                        IntOffset(px((CompactButton + ChromeGap) * t), px((rowCenter - MiniPlayerHeight / 2) * t))
                    }
                    .layout { measurable, constraints ->
                        val t = minimize.value.coerceIn(0f, 1f)
                        val width = (w - (CompactButton + ChromeGap) * 2 * t).roundToPx().coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
            )
        }
    }
}

/** 每个页面都把自己的动画作用域交给 [sharedCover]，封面才能在页面之间飞。 */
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

/**
 * 设计 B 的底部摆放。左边是 [LiquidTabMenu] 圆键（展开时向上长成竖向胶囊，可超出这一行），
 * 右边是迷你播放条，占满剩余宽度（原来的「回到顶部」键并入竖向菜单）。
 */
@Composable
private fun DesignBChrome(
    hasMiniPlayer: Boolean,
    menu: @Composable (Modifier) -> Unit,
    miniPlayer: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val barW = maxWidth * LiquidTabScale
        val barLeft = (maxWidth - barW) / 2
        val inset = TabMenuButtonSize + ChromeGap
        if (hasMiniPlayer) {
            miniPlayer(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = barLeft + inset, y = -(TabMenuButtonSize - MiniPlayerHeight) / 2)
                    .width(barW - inset),
            )
        }
        menu(Modifier.align(Alignment.BottomStart).offset(x = barLeft))
    }
}
