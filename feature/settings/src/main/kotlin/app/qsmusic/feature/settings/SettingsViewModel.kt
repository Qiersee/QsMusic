package app.qsmusic.feature.settings

import app.qsmusic.core.model.SoundScenes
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
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
    private val statsRepo: ListeningStatsRepository,
    private val cacheCare: app.qsmusic.core.data.offline.CacheCare,
    private val offlineDownloads: app.qsmusic.core.data.offline.OfflineDownloads,
    private val desktopLyricsOverlay: app.qsmusic.core.data.player.DesktopLyricsOverlay,
) : ViewModel() {
    val spotifyProfile: StateFlow<SpotifyProfile?> = spotify.profile
    val spotifyLoggedIn: StateFlow<Boolean> = spotify.loggedIn
    val qishuiProfile: StateFlow<app.qsmusic.core.data.qishui.QishuiProfile?> = qishui.profile
    val qishuiLoggedIn: StateFlow<Boolean> = qishui.loggedIn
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
    val kugouRewards = kugou.rewards
    fun refreshKugouRewards(uid: String) = viewModelScope.launch { kugou.refreshRewards(uid) }
    fun claimKugou(uid: String) = viewModelScope.launch { kugou.claimReward(uid, automatic = false) }
    fun setKugouAuto(uid: String, enabled: Boolean) {
        kugou.setAutomatic(uid, enabled)
        if (enabled) viewModelScope.launch { kugou.claimReward(uid, automatic = true) }
    }
    fun logoutKugou() = kugou.logout()

    val qqProfile: StateFlow<QqProfile?> = qq.profile
    fun refreshQq() = viewModelScope.launch { qq.refreshProfile() }
    fun logoutQq() = qq.logout()

    val appleLoggedIn: StateFlow<Boolean> = apple.loggedIn
    val appleStorefront: String get() = apple.storefront
    fun onAppleLoggedIn() { apple.refreshLogin(); appleEngine.release() }
    fun logoutApple() { apple.logout(); appleEngine.release() }

    val youtubeLoggedIn: StateFlow<Boolean> = youtube.loggedIn
    fun onYouTubeLoggedIn() { youtube.confirmLogin(); youtubeEngine.release() }
    fun logoutYouTube() { youtube.logout(); youtubeEngine.release() }

    val bilibiliProfile: StateFlow<app.qsmusic.core.data.bilibili.BilibiliProfile?> = bilibili.profile

    fun previewScenes(value: SoundScenes?) = settingsRepository.previewScenes(value)
    fun saveScenes(value: SoundScenes) {
        viewModelScope.launch { settingsRepository.setScenes(value) }
    }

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

    fun customize(change: (app.qsmusic.core.model.Personalization) -> app.qsmusic.core.model.Personalization) {
        viewModelScope.launch { settingsRepository.customize(change) }
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    fun setHideControlsOnLyricScroll(value: Boolean) = viewModelScope.launch {
        settingsRepository.setHideControlsOnLyricScroll(value)
    }
    fun setShowLyricsByDefault(value: Boolean) = viewModelScope.launch { settingsRepository.setShowLyricsByDefault(value) }
    fun setShowTranslation(value: Boolean) = viewModelScope.launch { settingsRepository.setShowTranslation(value) }
    fun setLibraryLayout(layout: LibraryLayout) = viewModelScope.launch { settingsRepository.setLibraryLayout(layout) }
    fun setTabReselect(value: TabReselect) = viewModelScope.launch { settingsRepository.setTabReselect(value) }
    fun setNavStyle(value: NavStyle) = viewModelScope.launch { settingsRepository.setNavStyle(value) }
    fun setGlassLevel(level: Int) = viewModelScope.launch { settingsRepository.setGlassLevel(level) }
    fun setMiniMaterial(value: app.qsmusic.core.model.NavBarMaterial) = viewModelScope.launch { settingsRepository.setMiniMaterial(value) }
    fun setLyricEffects(value: Boolean) = viewModelScope.launch { settingsRepository.setLyricEffects(value) }
    fun setShowLyricOptions(value: Boolean) =
        viewModelScope.launch { settingsRepository.setShowLyricOptions(value) }
    fun setLyricScriptTarget(value: app.qsmusic.core.model.LyricScriptTarget) =
        viewModelScope.launch { settingsRepository.setLyricScriptTarget(value) }
    fun setLyricSweep(value: Boolean) = viewModelScope.launch { settingsRepository.setLyricSweep(value) }
    fun setLyricRebound(value: Boolean) = viewModelScope.launch { settingsRepository.setLyricRebound(value) }
    fun setLetterLyrics(value: Boolean) = viewModelScope.launch { settingsRepository.setLetterLyrics(value) }
    fun setNavBarMaterial(value: app.qsmusic.core.model.NavBarMaterial) = viewModelScope.launch { settingsRepository.setNavBarMaterial(value) }
    fun setLyricAlignment(value: LyricAlignment) = viewModelScope.launch { settingsRepository.setLyricAlignment(value) }
    fun setInlineLyricDust(value: Boolean) = viewModelScope.launch { settingsRepository.setInlineLyricDust(value) }
    fun setInlineLyric(value: Boolean) = viewModelScope.launch { settingsRepository.setInlineLyric(value) }
    fun setAnimatedArtwork(value: Boolean) = viewModelScope.launch { settingsRepository.setAnimatedArtwork(value) }

    val cacheUsage = cacheCare.summary
    val audioCacheVersion get() = cacheCare.audioVersion
    fun refreshAudioUsage() = cacheCare.refreshAudio()
    val downloads: StateFlow<List<app.qsmusic.core.model.DownloadItem>> = offlineDownloads.items
    fun refreshCacheUsage() = cacheCare.refresh()
    fun setCacheAge(age: app.qsmusic.core.data.offline.CacheAge) = viewModelScope.launch {
        settingsRepository.setCacheRetention(age.days)
        if (age.days > 0) cacheCare.automatic(force = true)
    }
    fun clearCache(group: app.qsmusic.core.data.offline.CacheGroup?,
                   done: (app.qsmusic.core.data.offline.CacheResult) -> Unit) = cacheCare.clear(group, done)
    fun setCacheEnabled(value: Boolean) = viewModelScope.launch { settingsRepository.setCacheEnabled(value) }
    fun setCacheLimit(value: app.qsmusic.core.model.CacheLimit) = viewModelScope.launch { settingsRepository.setCacheLimit(value) }
    fun setCacheQuality(value: AudioQuality?) = viewModelScope.launch { settingsRepository.setCacheQuality(value) }
    fun setDownloadFormat(value: app.qsmusic.core.model.DownloadFormat) = viewModelScope.launch { settingsRepository.setDownloadFormat(value) }
    fun setDownloadQuality(value: AudioQuality) = viewModelScope.launch { settingsRepository.setDownloadQuality(value) }
    fun setDownloadDir(value: String?) = viewModelScope.launch { settingsRepository.setDownloadDir(value) }
    fun retryDownload(id: String) = offlineDownloads.retry(id)
    fun cancelDownload(id: String): app.qsmusic.core.data.offline.CancelDownloadResult = offlineDownloads.cancel(id)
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
    fun setShuffleQueueOnce(value: Boolean) = viewModelScope.launch { settingsRepository.setShuffleQueueOnce(value) }
    fun setDimSingleTrack(value: Boolean) = viewModelScope.launch { settingsRepository.setDimSingleTrack(value) }
    fun setWifiQuality(value: AudioQuality?) = viewModelScope.launch { settingsRepository.setWifiQuality(value) }
    fun setCellularQuality(value: AudioQuality?) = viewModelScope.launch { settingsRepository.setCellularQuality(value) }
    fun setBiliSponsorBlock(value: Boolean) = viewModelScope.launch { settingsRepository.setBiliSponsorBlock(value) }
    fun setBiliReportHistory(value: Boolean) = viewModelScope.launch { settingsRepository.setBiliReportHistory(value) }
    fun setAutoSkipUnavailable(value: Boolean) = viewModelScope.launch { settingsRepository.setAutoSkipUnavailable(value) }
    fun setAutoSwitchSource(value: Boolean) = viewModelScope.launch { settingsRepository.setAutoSwitchSource(value) }
    fun setLoudnessNormalization(value: Boolean) = viewModelScope.launch { settingsRepository.setLoudnessNormalization(value) }
    fun setSimultaneousPlayback(enabled: Boolean) = viewModelScope.launch { settingsRepository.setSimultaneousPlayback(enabled) }
    fun previewAppVolume(percent: Int?) = settingsRepository.previewAppVolume(percent)
    fun setAppVolume(percent: Int) = viewModelScope.launch { settingsRepository.setAppVolume(percent) }
    fun setPowerSaving(value: Boolean) = viewModelScope.launch { settingsRepository.setPowerSaving(value) }
    fun setSplitPlayer(value: Boolean) = viewModelScope.launch { settingsRepository.setSplitPlayer(value) }
    fun setCrossfade(value: Int) = viewModelScope.launch { settingsRepository.setCrossfade(value) }
    fun setFadeDurationSec(value: Int) = viewModelScope.launch { settingsRepository.setFadeDurationSec(value) }
    fun setEqEnabled(value: Boolean) = viewModelScope.launch { settingsRepository.setEqEnabled(value) }
    fun setEqPreset(preset: String, bands: List<Float>) = viewModelScope.launch { settingsRepository.setEqPresetAndBands(preset, bands) }
    fun setEqBands(bands: List<Float>) = viewModelScope.launch { settingsRepository.setEqPresetAndBands("Custom", bands) }
    fun setDesktopLyrics(value: Boolean) = viewModelScope.launch { settingsRepository.setDesktopLyrics(value) }
    fun setDesktopLyricsLocked(value: Boolean) = viewModelScope.launch { settingsRepository.setDesktopLyricsLocked(value) }
    fun setHideLyricsInApp(value: Boolean) = viewModelScope.launch { settingsRepository.setHideLyricsInApp(value) }
    fun setFloatingLyricColor(argb: Int) = viewModelScope.launch { settingsRepository.setFloatingLyricColor(argb) }
    fun setFloatingLyricBgAlpha(alpha: Float) = viewModelScope.launch { settingsRepository.setFloatingLyricBgAlpha(alpha) }
    fun setFloatingLyricWidthFrac(frac: Float) = viewModelScope.launch { settingsRepository.setFloatingLyricWidthFrac(frac) }
    fun setFloatingLyricFontSp(sp: Float) = viewModelScope.launch { settingsRepository.setFloatingLyricFontSp(sp) }
    fun setFloatingLyricPaddingV(dp: Int) = viewModelScope.launch { settingsRepository.setFloatingLyricPaddingV(dp) }
    fun setFloatingWordSync(enabled: Boolean) = viewModelScope.launch { settingsRepository.setFloatingWordSync(enabled) }
    fun setFloatingWordGlow(enabled: Boolean) = viewModelScope.launch { settingsRepository.setFloatingWordGlow(enabled) }
    fun setFloatingInvertShadow(enabled: Boolean) = viewModelScope.launch { settingsRepository.setFloatingInvertShadow(enabled) }
    fun setFloatingInvertText(enabled: Boolean) = viewModelScope.launch { settingsRepository.setFloatingInvertText(enabled) }
    fun setFloatingLyricAlign(align: LyricAlignment) = viewModelScope.launch { settingsRepository.setFloatingLyricAlign(align) }
    fun setFloatingLyricShadow(enabled: Boolean) = viewModelScope.launch { settingsRepository.setFloatingLyricShadow(enabled) }
    fun setFloatingLyricShadowColor(argb: Int) = viewModelScope.launch { settingsRepository.setFloatingLyricShadowColor(argb) }
    fun setFloatingLyricStroke(enabled: Boolean) = viewModelScope.launch { settingsRepository.setFloatingLyricStroke(enabled) }
    fun setFloatingLyricStrokeColor(argb: Int) = viewModelScope.launch { settingsRepository.setFloatingLyricStrokeColor(argb) }
    fun setSkipReleaseNotes(value: Boolean) = viewModelScope.launch { settingsRepository.setSkipReleaseNotes(value) }
    fun setSkipWelcome(value: Boolean) = viewModelScope.launch { settingsRepository.setSkipWelcome(value) }
    fun setAutoCheckUpdates(value: Boolean) = viewModelScope.launch { settingsRepository.setAutoCheckUpdates(value) }
    val floatingLyricsRows = desktopLyricsOverlay.occupiedRows
    fun resetLyricsPosition() = desktopLyricsOverlay.resetPosition()
    fun moveLyricsPosition(dx: Int, dy: Int) =
        desktopLyricsOverlay.movePosition(dx, dy, settings.value.floatingLyricWidthFrac)

    fun resetFloatingLyrics() = viewModelScope.launch {
        settingsRepository.resetFloatingLyrics()
        desktopLyricsOverlay.resetPosition()
    }
    fun togglePlatformEnabled(source: Source) = viewModelScope.launch { settingsRepository.togglePlatformEnabled(source) }
    fun setPlatformFeature(source: Source, feature: PlatformFeature, enabled: Boolean) =
        viewModelScope.launch { settingsRepository.setPlatformFeature(source, feature, enabled) }
    fun logoutNetease() = account.logout()
}
