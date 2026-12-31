package app.qsmusic

import app.qsmusic.core.model.PhoneNotices
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.applemusic.AppleMusicApi
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.likes.LikeRepository
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.offline.OfflineDownloads
import app.qsmusic.core.data.search.TrackMatcher
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.data.youtube.YouTubeMusicApi
import app.qsmusic.core.designsystem.component.TrackActions
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.DownloadFormat
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import app.qsmusic.core.model.supportsOffline
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val settingsRepo: SettingsRepository,
    private val downloads: OfflineDownloads,
    private val likes: LikeRepository,
    private val library: LibraryRepository,
    private val matcher: TrackMatcher,
    private val account: NeteaseAccount,
    private val spotifyAuth: SpotifyAuth,
    private val appleMusic: AppleMusicApi,
    private val youtubeMusic: YouTubeMusicApi,
) : ViewModel(), TrackActions {
    private val launch = MutableStateFlow<app.qsmusic.navigation.LaunchEdition?>(null)
    internal val startup = launch.asStateFlow()
    val settings: StateFlow<AppSettings> = settingsRepo.settings
        .onEach { config ->
            if (launch.value == null) {
                launch.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    app.qsmusic.navigation.launchEdition(appContext, config)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    data class AppMessage(val text: String, val kind: PhoneNotices.Kind)
    private fun status(kind: PhoneNotices.Kind, text: String) { _message.value = AppMessage(text, kind) }
    private val _message = MutableStateFlow<AppMessage?>(null)
    val message: StateFlow<AppMessage?> = _message.asStateFlow()
    fun consumeMessage() { _message.value = null }

    private val _updateBanner = MutableStateFlow<app.qsmusic.core.data.update.ReleaseInfo?>(null)
    val updateBanner: StateFlow<app.qsmusic.core.data.update.ReleaseInfo?> = _updateBanner.asStateFlow()
    private val _releaseSheet = MutableStateFlow<app.qsmusic.core.data.update.ReleaseInfo?>(null)
    val releaseSheet = _releaseSheet.asStateFlow()
    private var presentedTag: String? = null

    fun presentRelease(release: app.qsmusic.core.data.update.ReleaseInfo) {
        presentedTag = release.tag
        if (_updateBanner.value?.tag == release.tag) _updateBanner.value = null
        _releaseSheet.value = release
    }

    fun closeRelease() { _releaseSheet.value = null }
    fun dismissUpdateBanner() { _updateBanner.value = null }

    private val _feedbackBanner = MutableStateFlow(false)
    val feedbackBanner = _feedbackBanner.asStateFlow()
    private val feedbackCheck = viewModelScope.launch {
        try {
            val client = app.qsmusic.core.data.feedback.FeedbackClient(appContext)
            _feedbackBanner.value = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                client.hasUnreadReply()
            } == true
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // A failed background check must not interrupt startup.
        }
    }

    fun dismissFeedbackBanner() {
        feedbackCheck.cancel()
        _feedbackBanner.value = false
    }

    init {
        viewModelScope.launch {
            val cfg = runCatching { settingsRepo.currentSettings() }.getOrDefault(AppSettings())
            if (!cfg.autoCheckUpdates) return@launch
            val currentVer = runCatching {
                appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()
            }.getOrDefault("")
            val found = runCatching { app.qsmusic.core.data.update.UpdateChecker.checkForUpdate(currentVer) }.getOrNull()
            if (found != null && found.tag != presentedTag) _updateBanner.value = found
        }
    }

    override fun canDownload(track: Track) = downloads.canDownload(track)

    override fun downloadSources(track: Track?): List<Source> {
        val cfg = settings.value
        val enabled = cfg.playbackPriority.filter { it.supportsOffline && cfg.isFeatureEnabled(it, PlatformFeature.Playback) }
        val cur = track?.source
        return if (cur != null && cur.supportsOffline && cur in enabled) {
            listOf(cur) + enabled.filter { it != cur }
        } else {
            enabled
        }
    }

    override fun download(tracks: List<Track>, format: DownloadFormat?) {
        val ok = tracks.filter(downloads::canDownload)
        if (ok.isEmpty()) { status(PhoneNotices.Kind.Error, UiText.CanTDownloadFromThisPlatform()); return }
        val added = downloads.enqueue(ok, format)
        status(PhoneNotices.Kind.Download, if (added > 0) UiText.AddedToDownloads(added) else UiText.AlreadyDownloading())
    }

    override fun downloadFrom(tracks: List<Track>, target: Source?) {
        if (tracks.isEmpty()) return
        val fallbackTargets = downloadSources(null)
        if (target == null && fallbackTargets.isEmpty()) {
            status(PhoneNotices.Kind.Error, UiText.CanTDownloadFromThisPlatform())
            return
        }
        val direct = tracks.all { t -> if (target != null) t.source == target && downloads.canDownload(t) else downloads.canDownload(t) }
        if (direct) {
            download(tracks, format = null)
            return
        }
        viewModelScope.launch {
            val resolved = mutableListOf<Track>()
            var missing = 0
            for (t in tracks) {
                val pick = when {
                    target != null && t.source == target && downloads.canDownload(t) -> t
                    target != null -> runCatching { matcher.find(t, listOf(target)) }.getOrNull()?.takeIf(downloads::canDownload)
                    downloads.canDownload(t) -> t
                    else -> runCatching { matcher.find(t, fallbackTargets) }.getOrNull()?.takeIf(downloads::canDownload)
                }
                if (pick != null) resolved += pick else missing++
            }
            if (resolved.isEmpty()) {
                status(PhoneNotices.Kind.Error, if (target != null) "${target.label} 上未找到可下载的对应歌曲" else UiText.CanTDownloadFromThisPlatform())
            } else {
                val added = downloads.enqueue(resolved, format = null)
                status(PhoneNotices.Kind.Download, when {
                    added > 0 && missing > 0 -> "${UiText.AddedToDownloads(added)}（$missing 首未匹配）"
                    added > 0 -> UiText.AddedToDownloads(added)
                    else -> UiText.AlreadyDownloading()
                })
            }
        }
    }

    private fun loggedIn(source: Source) = when (source) {
        Source.Netease -> account.profile.value != null
        Source.Spotify -> spotifyAuth.loggedIn.value
        Source.AppleMusic -> appleMusic.loggedIn.value
        Source.YouTube -> youtubeMusic.loggedIn.value
        Source.Kugou, Source.QQ, Source.Bilibili, Source.Qishui, Source.Local -> false
    }

    override fun likeTargets(): List<Source> {
        val s = settings.value
        return likes.likeSources.filter { loggedIn(it) && s.isPlatformEnabled(it) }
    }

    override fun ownPlaylists(source: Source): List<Playlist> =
        library.cachedPlaylists().orEmpty().filter {
            !it.subscribed && !it.isLiked &&
                ((source != Source.Local && it.source == source) ||
                    app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(it.id))
        }.sortedBy { it.source != Source.Local }

    override fun likeAll(tracks: List<Track>, target: Source) {
        if (tracks.isEmpty()) return
        status(PhoneNotices.Kind.Favorite, UiText.AddingToFavorites(target.label))
        viewModelScope.launch {
            var done = 0
            var missing = 0
            for (track in tracks) {
                val found = if (track.source == target) track else runCatching { matcher.find(track, listOf(target)) }.getOrNull()
                if (found == null) { missing++; continue }
                if (!likes.isLiked(found)) likes.toggle(found)
                done++
            }
            status(PhoneNotices.Kind.Favorite, if (missing == 0) UiText.FavoritedCount(done, target.label)
            else UiText.FavoritedCountMissing(done, target.label, missing))
        }
    }

    override fun addAllToPlaylist(tracks: List<Track>, playlist: Playlist) {
        if (tracks.isEmpty()) return
        val isLocal = app.qsmusic.core.data.local.LocalPlaylistStore.isUserLocalPlaylist(playlist.id)
        viewModelScope.launch {
            var done = 0
            var missing = 0
            for (track in tracks) {
                val found = if (isLocal || track.source == playlist.source) track
                else runCatching { matcher.find(track, listOf(playlist.source)) }.getOrNull()
                if (found == null) { missing++; continue }
                if (runCatching { library.addToPlaylist(playlist.id, found) }.isSuccess) done++ else missing++
            }
            status(PhoneNotices.Kind.Playlist, if (missing == 0) "已添加 $done 首到「${playlist.name}」"
            else "已添加 $done 首到「${playlist.name}」（$missing 首未匹配）")
        }
    }
}
