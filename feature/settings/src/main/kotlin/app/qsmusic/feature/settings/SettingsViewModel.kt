package app.qsmusic.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.kugou.KugouProfile
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.qq.QqProfile
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.data.spotify.SpotifyProfile
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.LibraryLayout
import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.NeteaseProfile
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.ThemeMode
import app.qsmusic.core.model.NavStyle
import app.qsmusic.core.model.TabReselect
import app.qsmusic.core.recommend.ListeningStatsRepository
import app.qsmusic.core.recommend.StatsRange
import app.qsmusic.core.recommend.WeeklyListenSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val account: NeteaseAccount,
    private val library: LibraryRepository,
    private val spotify: SpotifyAuth,
    private val spotifyEngine: app.qsmusic.core.data.spotify.SpotifyEngine,
    private val kugou: KugouApi,
    private val qq: QqMusicApi,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val appleEngine: app.qsmusic.core.data.applemusic.AppleMusicEngine,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val youtubeEngine: app.qsmusic.core.data.youtube.YouTubeEngine,
    private val statsRepo: ListeningStatsRepository,
    private val offlineCache: app.qsmusic.core.data.offline.OfflineCache,
    private val offlineDownloads: app.qsmusic.core.data.offline.OfflineDownloads,
) : ViewModel() {
    val spotifyProfile: StateFlow<SpotifyProfile?> = spotify.profile
    val spotifyLoggedIn: StateFlow<Boolean> = spotify.loggedIn
    val spotifyClient = spotify.client
    fun logoutSpotify() {
        spotifyEngine.release()
        spotify.logout()
    }

    fun disconnectSpotify() {
        spotifyEngine.release()
        spotify.disconnect()
    }

    fun enableSpotify(id: String, accepted: Boolean, onReady: () -> Unit) {
        viewModelScope.launch {
            if (id != spotify.clientId) spotifyEngine.release()
            spotify.configure(id, accepted)
            if (!settingsRepository.currentSettings().isPlatformEnabled(Source.Spotify)) {
                settingsRepository.togglePlatformEnabled(Source.Spotify)
            }
            onReady()
        }
    }

    val kugouProfile: StateFlow<KugouProfile?> = kugou.profile
    fun logoutKugou() = kugou.logout()

    val qqProfile: StateFlow<QqProfile?> = qq.profile
    fun logoutQq() = qq.logout()

    val appleLoggedIn: StateFlow<Boolean> = apple.loggedIn
    val appleStorefront: String get() = apple.storefront
    fun onAppleLoggedIn() { apple.refreshLogin(); appleEngine.release() }
    fun logoutApple() { apple.logout(); appleEngine.release() }

    val youtubeLoggedIn: StateFlow<Boolean> = youtube.loggedIn
    fun onYouTubeLoggedIn() { youtube.confirmLogin(); youtubeEngine.release() }
    fun logoutYouTube() { youtube.logout(); youtubeEngine.release() }

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    val profile: StateFlow<NeteaseProfile?> = account.profile

    private val _liked = MutableStateFlow<Playlist?>(null)
    val liked: StateFlow<Playlist?> = _liked

    private val _totalListenMs = MutableStateFlow(0L)
    val totalListenMs: StateFlow<Long> = _totalListenMs

    private val _weeklyStats = MutableStateFlow(WeeklyListenSummary())
    val weeklyStats: StateFlow<WeeklyListenSummary> = _weeklyStats

    init {
        viewModelScope.launch {
            account.profile.collectLatest { p ->
                _liked.value = null
                if (p != null) _liked.value = runCatching { library.likedPlaylist(p.userId) }.getOrNull()
            }
        }
        viewModelScope.launch {
            statsRepo.version.collectLatest {
                _totalListenMs.value = runCatching { statsRepo.query(StatsRange.All).totalListenMs }.getOrDefault(0L)
                _weeklyStats.value = runCatching { statsRepo.currentWeek() }.getOrDefault(WeeklyListenSummary())
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    fun setShowLyricsByDefault(value: Boolean) = viewModelScope.launch { settingsRepository.setShowLyricsByDefault(value) }
    fun setShowTranslation(value: Boolean) = viewModelScope.launch { settingsRepository.setShowTranslation(value) }
    fun setLibraryLayout(layout: LibraryLayout) = viewModelScope.launch { settingsRepository.setLibraryLayout(layout) }
    fun setTabReselect(value: TabReselect) = viewModelScope.launch { settingsRepository.setTabReselect(value) }
    fun setNavStyle(value: NavStyle) = viewModelScope.launch { settingsRepository.setNavStyle(value) }
    fun setLyricAlignment(value: LyricAlignment) = viewModelScope.launch { settingsRepository.setLyricAlignment(value) }
    fun setInlineLyric(value: Boolean) = viewModelScope.launch { settingsRepository.setInlineLyric(value) }
    fun setAnimatedArtwork(value: Boolean) = viewModelScope.launch { settingsRepository.setAnimatedArtwork(value) }

    val cacheUsage: StateFlow<Long> = offlineCache.usage
    val downloads: StateFlow<List<app.qsmusic.core.model.DownloadItem>> = offlineDownloads.items
    fun refreshCacheUsage() = offlineCache.refresh()
    fun clearCache() = offlineCache.clear()
    fun setCacheEnabled(value: Boolean) = viewModelScope.launch { settingsRepository.setCacheEnabled(value) }
    fun setCacheLimit(value: app.qsmusic.core.model.CacheLimit) = viewModelScope.launch { settingsRepository.setCacheLimit(value) }
    fun setCacheQuality(value: AudioQuality?) = viewModelScope.launch { settingsRepository.setCacheQuality(value) }
    fun setDownloadFormat(value: app.qsmusic.core.model.DownloadFormat) = viewModelScope.launch { settingsRepository.setDownloadFormat(value) }
    fun setDownloadQuality(value: AudioQuality) = viewModelScope.launch { settingsRepository.setDownloadQuality(value) }
    fun setDownloadDir(value: String?) = viewModelScope.launch { settingsRepository.setDownloadDir(value) }
    fun retryDownload(id: String) = offlineDownloads.retry(id)
    fun cancelDownload(id: String) = offlineDownloads.cancel(id)
    fun removeDownload(id: String, deleteFile: Boolean) = offlineDownloads.remove(id, deleteFile)
    fun clearFinishedDownloads() = offlineDownloads.clearFinished()
    fun openDownload(item: app.qsmusic.core.model.DownloadItem) = offlineDownloads.openIntent(item)
    fun setRecommendationOrder(list: List<Source>) = viewModelScope.launch { settingsRepository.setRecommendationOrder(list) }
    fun toggleRecommendation(src: Source) = viewModelScope.launch { settingsRepository.toggleRecommendation(src) }
    fun setChartOrder(list: List<Source>) = viewModelScope.launch { settingsRepository.setChartOrder(list) }
    fun toggleChart(src: Source) = viewModelScope.launch { settingsRepository.toggleChart(src) }
    fun setSearchPriority(list: List<Source>) = viewModelScope.launch { settingsRepository.setSearchPriority(list) }
    fun setPlaybackPriority(list: List<Source>) = viewModelScope.launch { settingsRepository.setPlaybackPriority(list) }
    private val _displayLists = MutableStateFlow<List<Playlist>>(emptyList())
    val displayLists: StateFlow<List<Playlist>> = _displayLists
    suspend fun loadDisplayLists() {
        _displayLists.value = library.cachedPlaylists().orEmpty()
        runCatching { library.allPlaylists(profile.value?.userId) }.onSuccess { _displayLists.value = it }
    }
    fun saveOrder(items: List<Playlist>, liked: Boolean) {
        library.orderLocally(items, liked)
        _displayLists.value = library.cachedPlaylists().orEmpty()
    }
    fun hideList(p: Playlist, hide: Boolean) = viewModelScope.launch {
        settingsRepository.setPlaylistHidden(app.qsmusic.core.model.HiddenPlaylist(p.id, p.name, p.coverUrl), hide)
    }

    fun unhidePlaylist(p: app.qsmusic.core.model.HiddenPlaylist) = viewModelScope.launch { settingsRepository.setPlaylistHidden(p, false) }
    fun setPinnedSources(sources: Set<Source>) = viewModelScope.launch { settingsRepository.setPinnedSources(sources) }
    fun setWifiQuality(value: AudioQuality) = viewModelScope.launch { settingsRepository.setWifiQuality(value) }
    fun setCellularQuality(value: AudioQuality) = viewModelScope.launch { settingsRepository.setCellularQuality(value) }
    fun togglePlatformEnabled(source: Source) = viewModelScope.launch { settingsRepository.togglePlatformEnabled(source) }
    fun setPlatformFeature(source: Source, feature: PlatformFeature, enabled: Boolean) =
        viewModelScope.launch { settingsRepository.setPlatformFeature(source, feature, enabled) }
    fun logoutNetease() = account.logout()
}
