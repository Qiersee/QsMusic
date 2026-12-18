package app.qsmusic.core.data.player

import app.qsmusic.core.data.log.*

import app.qsmusic.core.model.UiText

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.model.PlaybackState
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.SavedSession
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.data.spotify.SpotifyEngine
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.RepeatMode
import app.qsmusic.core.model.monotonicMs
import app.qsmusic.core.recommend.RecommendationEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** UI-side handle to [PlaybackService]. Keeps a [PlaybackState] flow up to date. */
@Singleton
class PlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
    private val memory: PlaybackMemory,
    private val netease: NeteaseApi,
    private val spotifyAuth: SpotifyAuth,
    private val spotifyEngine: SpotifyEngine,
    private val appleMusic: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val appleEngine: app.qsmusic.core.data.applemusic.AppleMusicEngine,
    private val youtubeEngine: app.qsmusic.core.data.youtube.YouTubeEngine,
    private val settings: SettingsRepository,
    private val recommend: RecommendationEngine,
    private val matcher: app.qsmusic.core.data.search.TrackMatcher,
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val bilibiliEnricher: app.qsmusic.core.data.bilibili.BilibiliMetadataEnricher,
    private val sponsorBlock: app.qsmusic.core.data.bilibili.BilibiliSponsorBlock,
) {
    @Volatile private var currentSettings = AppSettings()

    fun allowedPlaybackSources(): Set<Source> = Source.entries.filter { src ->
        currentSettings.isFeatureEnabled(src, PlatformFeature.Playback) && when (src) {
            Source.Spotify -> spotifyAuth.loggedIn.value
            Source.AppleMusic -> appleMusic.loggedIn.value
            else -> true
        }
    }.toSet()

    private fun playable(t: Track): Boolean {
        if (!currentSettings.isFeatureEnabled(t.source, PlatformFeature.Playback)) return false
        return when (t.source) {
            Source.Spotify -> spotifyAuth.loggedIn.value
            Source.AppleMusic -> appleMusic.loggedIn.value
            else -> true
        }
    }

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _sleepTimer = MutableStateFlow<Int?>(null)
    val sleepTimer: StateFlow<Int?> = _sleepTimer.asStateFlow()
    private var sleepJob: Job? = null
    private var sleepAfterTrack = false

    init {
        scope.launch {
            settings.settings.collect {
                val pinnedChanged = it.pinnedSources != currentSettings.pinnedSources
                currentSettings = it
                if (pinnedChanged && it.pinnedSources.isNotEmpty()) applyPinnedNow()
            }
        }
        scope.launch { spotifyEngine.error.collect { e -> if (e != null) { _state.update { it.copy(error = e) }; spotifyEngine.clearError() } } }
        scope.launch { appleEngine.error.collect { e -> if (e != null) { _state.update { it.copy(error = e) }; appleEngine.clearError() } } }
        scope.launch { youtubeEngine.error.collect { e -> if (e != null) { PlaybackTrace(Engine.YouTube).mark(Step.STREAM, ResultCode.PLAYBACK_FAILED); _state.update { it.copy(error = e) }; youtubeEngine.clearError() } } }
    }

    private var controller: MediaController? = null
    private val tracksByKey = mutableMapOf<String, Track>()
    private var cachedQueue: List<Track> = emptyList()
    private var ticker: Job? = null
    private var playContext: PlayContext? = null
    private var restored = false

    private var lastKey: String? = null
    private var lastPositionMs = 0L
    private var lastTrack: Track? = null
    private var prevCompletedTrack: Track? = null
    private var lastDurationMs = 0L
    private var lastContext: PlayContext? = null
    private var lastSavedAt = 0L
    private var sessionListenMs = 0L
    private var flushedListenMs = 0L
    private var lastTickPlayingAt = 0L
    private var userTriggeredSkip = false
    @Volatile private var activeSkipSegments: List<app.qsmusic.core.data.bilibili.SkipSegment> = emptyList()
    private val skippedSegmentStarts = HashSet<Long>()
    private var biliHistoryReported = false
    private val multiPartChecked = HashSet<String>()
    private var fadeJob: Job? = null

    private var mediaTrace = PlaybackTrace(Engine.Media3)
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                mediaTrace = PlaybackTrace(Engine.Media3)
                mediaTrace.mark(Step.TRACK)
            }
            if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) {
                mediaTrace.mark(when (player.playbackState) {
                    Player.STATE_BUFFERING -> Step.BUFFERING
                    Player.STATE_READY -> Step.READY
                    Player.STATE_ENDED -> Step.ENDED
                    else -> Step.IDLE
                })
            }
            if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                mediaTrace.mark(if (player.playWhenReady) Step.RESUME else Step.PAUSE)
            }
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                mediaTrace.mark(Step.PLAYING, if (player.isPlaying) ResultCode.OK else ResultCode.WAIT)
            }
            val timelineChanged = events.containsAny(
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
            )
            publish(rebuildQueue = timelineChanged)
            if (player.isPlaying) ensureTicker() else stopTicker()
        }

        override fun onPlayerError(error: PlaybackException) {
            val http = generateSequence<Throwable>(error) { it.cause }.take(8)
                .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()
            if (http != null) mediaTrace.mark(Step.HTTP, ResultCode.ERROR, http.responseCode)
            mediaTrace.mark(Step.STREAM, when (error.errorCode) {
                in 4000..4999 -> ResultCode.DECODER
                in 6000..6999 -> ResultCode.DRM
                else -> failureKind(error)
            }, error.errorCode)
            _state.update { it.copy(error = formatPlaybackError(error)) }
        }
    }

    private fun formatPlaybackError(error: PlaybackException): String {
        var cur: Throwable? = error.cause ?: error
        val seen = HashSet<Throwable>()
        while (cur != null && seen.add(cur)) {
            if (cur is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                return "${UiText.PlaybackFailed()} (HTTP ${cur.responseCode})"
            }
            val next = cur.cause
            if (next == null) break
            cur = next
        }
        val root = cur ?: error
        return when (root) {
            is java.net.UnknownHostException,
            is java.net.ConnectException,
            is java.net.SocketTimeoutException,
            is javax.net.ssl.SSLException -> "${UiText.ConnectionFailed()} (${root.javaClass.simpleName})"
            else -> root.message?.takeIf { it.isNotBlank() && !it.startsWith("java.") }
                ?: error.cause?.message?.takeIf { it.isNotBlank() && !it.startsWith("java.") }
                ?: UiText.PlaybackFailed()
        }
    }

    private suspend fun controller(): MediaController {
        controller?.let { return it }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val c = MediaController.Builder(context, token).buildAsync().await()
        c.addListener(listener)
        controller = c
        if (c.isPlaying) ensureTicker()
        return c
    }

    fun connect() {
        scope.launch { runCatching { controller() }.onSuccess { restore(it); publish() } }
    }

    private fun restore(c: MediaController) {
        if (restored) return
        restored = true
        if (c.mediaItemCount > 0) return
        val saved = memory.loadSession() ?: return
        val tracks = saved.tracks.filter { it.source == Source.Netease || it.durationMs > 0 }.ifEmpty { return }
        tracks.forEach { tracksByKey[it.key] = it }
        playContext = saved.context
        c.setMediaItems(tracks.map { it.toMediaItem() }, saved.index.coerceIn(0, tracks.lastIndex), saved.positionMs.coerceAtLeast(0))
    }

    fun updateTrackMetadata(updated: Track) {
        tracksByKey[updated.key] = updated
        if (cachedQueue.any { it.key == updated.key }) {
            cachedQueue = cachedQueue.map { if (it.key == updated.key) updated else it }
        }
        if (_state.value.track?.key == updated.key) {
            _state.update { it.copy(track = updated, queue = cachedQueue) }
        }
    }

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int = 0,
        context: PlayContext? = null,
        sourceOverride: Source? = null,
        matchUnplayable: Boolean = false,
    ) {
        userTriggeredSkip = false
        listOverride = sourceOverride
        matchAll = matchUnplayable
        val playable = if (matchUnplayable) tracks else tracks.filter { playable(it) }
        val start = tracks.getOrNull(startIndex)
        if (!matchUnplayable && start != null && start.source == Source.Spotify && !spotifyAuth.loggedIn.value) {
            _state.update { it.copy(error = UiText.SignInToInSettings("Spotify")) }
            return
        }
        if (!matchUnplayable && start != null && start.source == Source.AppleMusic && !appleMusic.loggedIn.value) {
            _state.update { it.copy(error = UiText.SignInToInSettings("Apple Music")) }
            return
        }
        if (playable.isEmpty()) return
        if (start != null && start.source == Source.Bilibili && !start.isEnriched) {
            scope.launch {
                val enriched = runCatching { bilibiliEnricher.enrich(start) }.getOrDefault(start)
                if (enriched != start) updateTrackMetadata(enriched)
            }
        }
        scope.launch {
            val c = controller()
            playable.forEach { tracksByKey[it.key] = it }
            val index = playable.indexOfFirst { it.key == start?.key }.coerceAtLeast(0)
            playContext = context
            if (context?.kind == PlayContextKind.PlatformQueue || context?.kind == PlayContextKind.HeartMode) {
                c.shuffleModeEnabled = false
                c.repeatMode = Player.REPEAT_MODE_OFF
            }
            val queue = playable.toMutableList()
            val targets = pinnedTargets()
            if (targets.isNotEmpty() && start?.source !in targets) {
                queue.getOrNull(index)?.let { first -> matcher.find(first, targets, 5_000)?.let { m -> tracksByKey[m.key] = m; queue[index] = m } }
                if (matchUnplayable && queue.getOrNull(index)?.let { playable(it) } != true) {
                    _state.update { it.copy(error = UiText.CouldnTLoad()) }
                    return@launch
                }
            }
            c.setMediaItems(queue.map { it.toMediaItem() }, index, 0L)
            c.prepare()
            c.play()
            _state.update { it.copy(error = null, context = context) }
        }
    }

    @Volatile private var listOverride: Source? = null
    @Volatile private var matchAll = false
    private var pinJob: Job? = null

    fun pinnedTargets(): List<Source> {
        val allowed = allowedPlaybackSources()
        listOverride?.let { o -> if (o in allowed) return listOf(o) }
        if (matchAll) return currentSettings.playbackPriority.filter { it in allowed }
        val pinned = currentSettings.pinnedSources
        if (pinned.isEmpty()) return emptyList()
        return currentSettings.playbackPriority.filter { it in pinned && it in allowed }
    }

    fun setListSourceOverride(context: PlayContext, source: Source?) {
        if (playContext != context) return
        listOverride = source
        if (source != null) applyPinnedNow()
    }

    private fun applyPinnedNow() = withController { c ->
        val targets = pinnedTargets()
        if (targets.isEmpty()) return@withController
        val cur = _state.value.track ?: return@withController
        scope.launch {
            if (cur.source !in targets) {
                val m = matcher.find(cur, targets) ?: return@launch
                if (_state.value.track?.key == cur.key) replaceCurrentTrack(m)
            }
            ensurePinnedAhead(c)
        }
    }

    private fun ensurePinnedAhead(c: MediaController) {
        val targets = pinnedTargets()
        if (targets.isEmpty()) return
        pinJob?.cancel()
        pinJob = scope.launch {
            val start = c.currentMediaItemIndex + 1
            for (i in start until minOf(start + 2, c.mediaItemCount)) {
                val item = c.getMediaItemAt(i)
                val t = tracksByKey[item.mediaId] ?: item.toFallbackTrack() ?: continue
                if (t.source in targets) continue
                val m = matcher.find(t, targets) ?: continue
                if (i < c.mediaItemCount && c.getMediaItemAt(i).mediaId == item.mediaId && i != c.currentMediaItemIndex) {
                    tracksByKey[m.key] = m
                    c.replaceMediaItem(i, m.toMediaItem())
                }
            }
        }
    }

    fun playNext(track: Track) = enqueueAt(listOf(track), next = true)

    fun enqueue(tracks: List<Track>) = enqueueAt(tracks, next = false)

    private fun enqueueAt(tracks: List<Track>, next: Boolean) {
        val playable = tracks.filter { playable(it) }
        if (playable.isEmpty()) return
        scope.launch {
            val c = controller()
            playable.forEach { tracksByKey[it.key] = it }
            if (c.mediaItemCount == 0) {
                c.setMediaItems(playable.map { it.toMediaItem() }, 0, 0L); c.prepare(); c.play()
            } else {
                val at = if (next) c.currentMediaItemIndex + 1 else c.mediaItemCount
                c.addMediaItems(at, playable.map { it.toMediaItem() })
            }
        }
    }

    fun togglePlayPause() = withController { c ->
        val fade = currentSettings.fadeDurationSec > 0
        fadeJob?.cancel()
        if (c.isPlaying) {
            if (!fade) {
                c.pause()
            } else {
                fadeJob = scope.launch {
                    for (step in 4 downTo 0) {
                        c.volume = step / 4f
                        delay(45)
                    }
                    c.pause()
                    c.volume = 1f
                }
            }
        } else {
            if (!fade) {
                c.volume = 1f
                c.play()
            } else {
                c.volume = 0.05f
                c.play()
                fadeJob = scope.launch {
                    for (step in 1..5) {
                        c.volume = step / 5f
                        delay(45)
                    }
                }
            }
        }
    }

    /** Whether the current Bilibili video has more parts immediately following in the queue. */
    fun hasMoreBiliParts(): Boolean {
        val s = _state.value
        val cur = s.track ?: return false
        if (cur.source != Source.Bilibili) return false
        val bv = cur.id.substringBefore('#')
        val next = s.queue.getOrNull(s.index + 1) ?: return false
        return next.source == Source.Bilibili && next.id.substringBefore('#') == bv
    }

    /** Skips all remaining parts of the current multi-P Bilibili video in the queue. */
    fun skipRemainingBiliParts() = withController { c ->
        val s = _state.value
        val cur = s.track ?: return@withController
        if (cur.source != Source.Bilibili) return@withController
        val bv = cur.id.substringBefore('#')
        var target = s.index + 1
        while (target < s.queue.size) {
            val t = s.queue[target]
            if (t.source == Source.Bilibili && t.id.substringBefore('#') == bv) target++ else break
        }
        userTriggeredSkip = true
        if (target < c.mediaItemCount) {
            c.seekTo(target, 0L)
            c.play()
        } else {
            c.pause()
        }
    }
    fun next() = withController { userTriggeredSkip = true; it.seekToNextMediaItem() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs) }

    fun toggleHeartMode(onMessage: (String) -> Unit = {}) {
        if (playContext?.kind == PlayContextKind.HeartMode) {
            playContext = PlayContext(UiText.Queue(), PlayContextKind.Other)
            _state.update { it.copy(context = playContext) }
            onMessage(UiText.HeartMixOff())
            return
        }
        scope.launch {
            val allowed = allowedPlaybackSources()
            val seed = _state.value.track
            val localHist = memory.history.value
            if (localHist.isNotEmpty()) recommend.ingestCandidates(localHist, baselineBoost = 0.4)
            val tracks = recommend.heartModePlaylist(
                seedTrack = seed,
                allowedSources = allowed,
                playbackPriority = currentSettings.playbackPriority,
                forceRefresh = true,
            ).ifEmpty { localHist.filter { it.source in allowed }.shuffled() }
            if (tracks.isEmpty()) {
                onMessage(UiText.ListenToSongsOrBrowsePlaylistsTo())
                return@launch
            }
            val queue = if (seed != null && seed.source in allowed && tracks.none { it.key == seed.key }) {
                listOf(seed) + tracks
            } else {
                tracks
            }
            playTracks(queue, startIndex = 0, context = PlayContext(UiText.HeartMix(), PlayContextKind.HeartMode))
            onMessage(UiText.HeartMixOn())
        }
    }

    fun reloadCurrentTrack() = withController { c ->
        val idx = c.currentMediaItemIndex
        if (idx !in 0 until c.mediaItemCount) return@withController
        val pos = c.currentPosition.coerceAtLeast(0L)
        val wasPlaying = c.playWhenReady
        val items = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
        c.setMediaItems(items, idx, pos)
        c.prepare()
        if (wasPlaying) c.play()
    }

    fun replaceCurrentTrack(newTrack: Track) = withController { c ->
        val idx = c.currentMediaItemIndex
        if (idx !in 0 until c.mediaItemCount) return@withController
        val pos = c.currentPosition.coerceAtLeast(0L)
        val wasPlaying = c.playWhenReady
        tracksByKey[newTrack.key] = newTrack
        val items = (0 until c.mediaItemCount).map { i ->
            if (i == idx) newTrack.toMediaItem() else c.getMediaItemAt(i)
        }
        c.setMediaItems(items, idx, pos)
        c.prepare()
        if (wasPlaying) c.play()
    }

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel(); sleepJob = null; sleepAfterTrack = false
        when {
            minutes == null -> _sleepTimer.value = null
            minutes == 0 -> {
                sleepAfterTrack = true
                _sleepTimer.value = 0
            }
            else -> {
                val endAt = monotonicMs() + minutes * 60_000L
                _sleepTimer.value = minutes
                sleepJob = scope.launch {
                    while (isActive) {
                        val left = endAt - monotonicMs()
                        if (left <= 0L) {
                            _sleepTimer.value = null
                            withController { it.pause() }
                            break
                        }
                        val mins = ((left + 59_999L) / 60_000L).toInt()
                        _sleepTimer.value = mins
                        delay(15_000L)
                    }
                }
            }
        }
    }
    fun clearError() = _state.update { it.copy(error = null) }
    fun playAt(index: Int) = withController { userTriggeredSkip = false; it.seekTo(index, 0L); it.play() }
    fun removeAt(index: Int) = withController { it.removeMediaItem(index) }
    fun move(from: Int, to: Int) = withController { it.moveMediaItem(from, to) }
    fun normalMode(shuffle: Boolean, repeat: RepeatMode) = withController { c ->
        if (playContext?.kind in setOf(PlayContextKind.PlatformQueue, PlayContextKind.HeartMode)) {
            playContext = PlayContext(UiText.Queue(), PlayContextKind.Other)
            _state.update { it.copy(context = playContext) }
        }
        c.shuffleModeEnabled = shuffle
        c.repeatMode = when (repeat) {
            RepeatMode.One -> Player.REPEAT_MODE_ONE
            RepeatMode.All -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    /** Off → repeat all → repeat one → off. */
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        scope.launch { block(controller()) }
    }

    private fun ensureTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(500)
                if (controller?.isPlaying == true) {
                    publish(rebuildQueue = false)
                } else {
                    break
                }
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun publish(rebuildQueue: Boolean = true) {
        val c = controller ?: return
        val key = c.currentMediaItem?.mediaId
        val count = c.mediaItemCount
        val queue = if (rebuildQueue || cachedQueue.size != count) {
            (0 until count).mapNotNull { i ->
                val item = c.getMediaItemAt(i)
                tracksByKey[item.mediaId] ?: item.toFallbackTrack()
            }.also { cachedQueue = it }
        } else {
            cachedQueue
        }
        _state.update {
            it.copy(
                track = key?.let(tracksByKey::get) ?: c.currentMediaItem?.toFallbackTrack(),
                isPlaying = c.isPlaying,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = c.currentPosition,
                sampledAt = monotonicMs(),
                durationMs = c.duration.takeIf { d -> d > 0 } ?: (key?.let(tracksByKey::get)?.durationMs ?: 0),
                hasNext = c.hasNextMediaItem(),
                hasPrevious = c.hasPreviousMediaItem(),
                queue = queue,
                index = c.currentMediaItemIndex,
                shuffle = c.shuffleModeEnabled,
                repeatMode = when (c.repeatMode) {
                    Player.REPEAT_MODE_ALL -> RepeatMode.All
                    Player.REPEAT_MODE_ONE -> RepeatMode.One
                    else -> RepeatMode.Off
                },
                context = playContext,
            )
        }
        afterPublish(c)
    }

    private fun afterPublish(c: MediaController) {
        val s = _state.value
        val track = s.track
        val key = track?.key
        val nowWall = monotonicMs()
        if (s.isPlaying) {
            if (lastTickPlayingAt > 0L) {
                sessionListenMs += (nowWall - lastTickPlayingAt).coerceIn(0L, 4_000L)
            }
            lastTickPlayingAt = nowWall
        } else {
            val cur = lastTrack
            val unflushed = sessionListenMs - flushedListenMs
            if (cur != null && unflushed >= 15_000L) {
                val dur = lastDurationMs.coerceAtLeast(cur.durationMs)
                flushedListenMs = sessionListenMs
                scope.launch { recommend.recordListenDurationDelta(cur, unflushed, dur) }
            }
            lastTickPlayingAt = 0L
        }

        if (key != lastKey) {
            val prev = lastTrack
            val heard = lastPositionMs
            val totalListenMs = sessionListenMs
            val unflushedMs = (sessionListenMs - flushedListenMs).coerceAtLeast(0L)
            val prevDur = lastDurationMs.coerceAtLeast(prev?.durationMs ?: 0L)
            val skipped = userTriggeredSkip
            val prevContext = lastContext
            val prevPrev = prevCompletedTrack
            userTriggeredSkip = false
            sessionListenMs = 0L
            flushedListenMs = 0L
            lastTickPlayingAt = if (s.isPlaying) nowWall else 0L

            if (sleepAfterTrack && prev != null && key != null) {
                sleepAfterTrack = false
                _sleepTimer.value = null
                c.pause()
            }
            if (prev != null && prev.source == Source.Netease && heard >= 30_000 && netease.isLoggedIn) {
                scope.launch { runCatching { netease.scrobble(prev.id, prevContext?.sourceId, heard / 1000) } }
            }
            if (prev != null && (totalListenMs >= 3_000L || skipped)) {
                scope.launch {
                    recommend.recordListeningSession(
                        track = prev,
                        listenedMs = totalListenMs,
                        durationMs = prevDur,
                        userSkipped = skipped,
                        prevTrack = prevPrev,
                        unflushedListenMs = unflushedMs,
                    )
                }
                if (totalListenMs >= 15_000L) prevCompletedTrack = prev
            }
            lastKey = key; lastTrack = track; lastDurationMs = s.durationMs; lastContext = playContext; lastPositionMs = 0
            AudioEffectsEngine.setTrack(key, track?.source)
            activeSkipSegments = emptyList()
            skippedSegmentStarts.clear()
            biliHistoryReported = false
            if (fadeJob?.isActive != true) c.volume = 1f

            if (track != null && track.source == Source.Bilibili) {
                if (currentSettings.biliSponsorBlock) {
                    scope.launch {
                        val segs = sponsorBlock.segments(track.id)
                        if (_state.value.track?.key == track.key) activeSkipSegments = segs
                    }
                }
                if ('#' !in track.id && multiPartChecked.add(track.id)) {
                    val idxNow = c.currentMediaItemIndex
                    scope.launch {
                        val parts = runCatching { bilibili.expandParts(track.id) }.getOrDefault(emptyList())
                        if (parts.size > 1 && c.currentMediaItemIndex == idxNow && c.currentMediaItem?.mediaId == track.key) {
                            val rest = parts.drop(1)
                            rest.forEach { tracksByKey[it.key] = it }
                            c.addMediaItems(idxNow + 1, rest.map { it.toMediaItem() })
                        }
                    }
                }
            }
            ensurePinnedAhead(c)
            if (track != null && c.playWhenReady) memory.record(track)
            saveSession(force = true)
        } else if (track != null) {
            if (s.durationMs > 0L) lastDurationMs = s.durationMs
            if (s.positionMs > lastPositionMs) lastPositionMs = s.positionMs
            if (c.playWhenReady && lastPositionMs < 1500 && memory.history.value.firstOrNull()?.key != key) memory.record(track)
            if (s.isPlaying) {
                if (currentSettings.biliSponsorBlock && track.source == Source.Bilibili && activeSkipSegments.isNotEmpty()) {
                    val seg = activeSkipSegments.firstOrNull {
                        s.positionMs in it.startMs until (it.endMs - 600L) && it.startMs !in skippedSegmentStarts
                    }
                    if (seg != null) {
                        skippedSegmentStarts += seg.startMs
                        c.seekTo(seg.endMs)
                        _state.update { it.copy(error = "已跳过非音乐片段") }
                    }
                }
                if (currentSettings.biliReportHistory && track.source == Source.Bilibili && !biliHistoryReported && sessionListenMs >= 15_000L) {
                    biliHistoryReported = true
                    val sec = (s.positionMs / 1000L).toInt().coerceAtLeast(15)
                    scope.launch { bilibili.reportHistory(track.id, sec) }
                }
                val fadeSec = currentSettings.fadeDurationSec
                if (fadeSec > 0 && fadeJob?.isActive != true && s.durationMs > 12_000L) {
                    val fadeMs = fadeSec * 1000L
                    val remaining = (s.durationMs - s.positionMs).coerceAtLeast(0L)
                    val targetVol = when {
                        remaining in 1..fadeMs -> (remaining.toFloat() / fadeMs).coerceIn(0.08f, 1f)
                        s.positionMs in 0 until (fadeMs / 2) -> (s.positionMs.toFloat() / (fadeMs / 2f)).coerceIn(0.25f, 1f)
                        else -> 1f
                    }
                    if (kotlin.math.abs(c.volume - targetVol) > 0.03f) c.volume = targetVol
                }
            }
            saveSession(force = !s.isPlaying)
        }
    }

    private fun saveSession(force: Boolean) {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val now = monotonicMs()
        if (!force && now - lastSavedAt < 5_000) return
        lastSavedAt = now
        memory.saveSession(SavedSession(s.queue, s.index.coerceAtLeast(0), s.positionMs, playContext))
    }

    private fun Track.toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(key)
            .setUri(StreamResolver.uriFor(this))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artistText)
                    .setAlbumTitle(album)
                    .setArtworkUri(coverUrl?.let(Uri::parse))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build(),
            )
            .build()

    /** Rebuilds a track after process death, when only the session's metadata is left. */
    private fun MediaItem.toFallbackTrack(): Track? {
        val (sourceName, id) = mediaId.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
        val source = Source.entries.firstOrNull { it.name.lowercase() == sourceName } ?: return null
        return Track(
            source = source,
            id = id,
            title = mediaMetadata.title?.toString().orEmpty(),
            artists = listOf(app.qsmusic.core.model.Artist("", mediaMetadata.artist?.toString().orEmpty())),
            album = mediaMetadata.albumTitle?.toString().orEmpty(),
            coverUrl = mediaMetadata.artworkUri?.toString(),
            durationMs = 0,
        )
    }
}
