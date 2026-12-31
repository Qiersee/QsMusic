package app.qsmusic.core.data.player

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import android.os.Bundle
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.qsmusic.core.model.Track
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.spotify.SpotifyEngine
import app.qsmusic.core.model.Source
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import okhttp3.OkHttpClient

/** Foreground media service: owns the ExoPlayer and exposes it to the UI and the system. */
@AndroidEntryPoint
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {

    @Inject lateinit var netease: NeteaseApi
    @Inject lateinit var kugou: app.qsmusic.core.data.kugou.KugouApi
    @Inject lateinit var qq: app.qsmusic.core.data.qq.QqMusicApi
    @Inject lateinit var bilibili: app.qsmusic.core.data.bilibili.BilibiliApi
    @Inject lateinit var qishui: app.qsmusic.core.data.qishui.QishuiApi
    @Inject lateinit var spotify: SpotifyEngine
    @Inject lateinit var appleMusic: app.qsmusic.core.data.applemusic.AppleMusicEngine
    @Inject lateinit var youtube: app.qsmusic.core.data.youtube.YouTubeEngine
    @Inject lateinit var youtubeStreams: app.qsmusic.core.data.youtube.YouTubeStreams
    @Inject lateinit var settings: app.qsmusic.core.data.settings.SettingsRepository
    @Inject lateinit var offline: app.qsmusic.core.data.offline.OfflineCache
    @Inject lateinit var desktopLyrics: DesktopLyricsOverlay
    @Inject lateinit var vocalSeparation: app.qsmusic.core.data.vocal.VocalSeparationManager

    private var foregroundJob: kotlinx.coroutines.Job? = null
    private var externalSync: ExternalSync? = null

    private var session: MediaSession? = null
    @Inject lateinit var likes: app.qsmusic.core.data.likes.LikeRepository
    @Inject @app.qsmusic.core.data.di.AppScope lateinit var scope: kotlinx.coroutines.CoroutineScope
    private var likeJob: kotlinx.coroutines.Job? = null
    private var lastButtons: List<CommandButton>? = null

    private var transitions: PlaybackTransition? = null
    private var settingsJob: kotlinx.coroutines.Job? = null
    private var callGuard: CallGuard? = null

    private companion object {
        const val LIKE_ACTION = "app.qsmusic.LIKE"
        val LIKE_COMMAND = SessionCommand(LIKE_ACTION, Bundle.EMPTY)
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        app.qsmusic.core.data.log.AppLogger.i("PlaybackService", "onCreate")
        AudioEffectsEngine.init(this)
        AudioOutputTiming.start(this)
        desktopLyrics.start()
        val httpClient = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.PlaybackService) }
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val http = OkHttpDataSource.Factory(httpClient)
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36")
        val resolver = StreamResolver(netease, kugou, qq, bilibili, qishui, settings)
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http), resolver)
        offline.attach(resolving, resolver)
        val dataSource = offline.Factory(resolving, resolver)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink? = runCatching<AudioSink?> {
                val base = DefaultAudioSink.Builder(context)
                    .setAudioTrackProvider { config, attributes, sessionId, ctx ->
                        DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, sessionId, ctx)
                            .also { AudioOutputTiming.observe(it) }
                    }
                    .setAudioProcessors(arrayOf(AudioEffectsEngine.createProcessor()))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                    .build()
                vocalSeparation.wrapAudioSink(base)
            }.getOrElse {
                super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
            }
        }

        val bandwidth = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(this)
        fun engine(focus: Boolean) = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(SourceSwitchingDataSource.Factory(dataSource, youtubeStreams))
                .setLoadErrorHandlingPolicy(PlaybackLoadPolicy()))
            .setBandwidthMeter(bandwidth)
            .setLoadControl(AdaptiveBuffer(bandwidth))
            .setAudioAttributes(audioAttributes, focus)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val player = PlaybackTransition(engine(true), audioAttributes) { engine(false) }
        player.bandwidth = { bandwidth.bitrateEstimate }
        player.separating = { vocalSeparation.state.value.enabled }
        transitions = player
        player.start(scope)
        val guard = CallGuard(getSystemService(android.media.AudioManager::class.java), player)
        callGuard = guard
        settingsJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            launch {
                kotlinx.coroutines.flow.combine(
                    settings.settings.map { it.soundScenes }.distinctUntilChanged(), settings.scenePreview,
                ) { saved, preview ->
                    (preview?.takeIf { it.trackKey == saved.trackKey } ?: saved).forPlayback()
                }.distinctUntilChanged().combine(app.qsmusic.core.model.SceneComparison.changes) { scenes, _ ->
                    scenes
                }.collect { scenes ->
                    vocalSeparation.updateScenes(scenes)
                    player.applySceneRate(scenes)
                }
            }
            val playbackSettings = settings.settings.onEach { s ->
                AudioEffectsEngine.updateSettings(s.eqEnabled, s.eqBands, s.loudnessNormalization)
                AudioOutputTiming.readLegacy(s.bluetoothDelay)
                player.configure(s.crossfadeSec)
            }
            kotlinx.coroutines.flow.combine(playbackSettings, settings.volumePreview, vocalSeparation.state) { config, preview, vocal ->
                Triple(config, preview ?: config.appVolume, vocal.enabled)
            }.collect { (s, volume, vocalOn) ->
                player.powerSaving(s.canOffload() && !vocalOn)
                player.configureMix(s.simultaneousPlayback, volume)
                guard.enable(s.simultaneousPlayback)
                val gain = volume / 100f
                spotify.setAppGain(gain)
                appleMusic.setAppGain(gain)
                youtube.setAppGain(gain)
            }
        }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            (packageManager.getLaunchIntentForPackage(packageName) ?: Intent()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        likes.observe()
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LIKE_COMMAND).add(qualityCommand).build(),
                        )
                        .build()

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    if (customCommand == qualityCommand) {
                        if (controller.uid == android.os.Process.myUid()) {
                            player.switchQuality(args.getString("key").orEmpty(), args.getInt("index", -1), scope)
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    if (customCommand.customAction != LIKE_ACTION) return super.onCustomCommand(session, controller, customCommand, args)
                    currentTrack()?.let { likes.toggle(it) }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                offline.playingKey = mediaItem?.mediaId
                refreshLikeButton()
            }
        })
        offline.playingKey = player.currentMediaItem?.mediaId
        likeJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) { likes.liked.collect { refreshLikeButton() } }
        val engines = listOf(
            ExternalEngine(
                Source.Spotify, spotify.playback, { spotify.wantedTrackId },
                play = spotify::play, resume = { id, pos -> spotify.resume(id, pos) },
                pause = spotify::pause, seek = spotify::seek, stop = spotify::stop,
                recover = spotify::recover, fail = spotify::stalled,
            ),
            ExternalEngine(
                Source.AppleMusic, appleMusic.playback, { appleMusic.wantedTrackId },
                play = appleMusic::play, resume = appleMusic::resume,
                pause = appleMusic::pause, seek = appleMusic::seek, stop = appleMusic::stop,
                recover = appleMusic::recover, fail = appleMusic::stalled,
            ),
            ExternalEngine(
                Source.YouTube, youtube.playback, { youtube.wantedTrackId },
                play = youtube::play, resume = youtube::resume,
                pause = youtube::pause, seek = youtube::seek, stop = youtube::stop,
                recover = youtube::recover, fail = youtube::stalled,
                native = { id -> youtubeStreams.mode(id) ?: true },
                modeChanges = youtubeStreams.modes,
            ),
        )
        externalSync = ExternalSync(player.externalTransport, engines, audioAttributes).also { it.start() }
        val transport = player.externalTransport
        foregroundJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            WebPlaybackWake.returns.collectLatest {
                val key = transport.currentMediaItem?.mediaId ?: return@collectLatest
                val id = key.substringAfter(':')
                val engine = when (key.substringBefore(':')) {
                    Source.Spotify.name.lowercase() -> engines[0]
                    Source.AppleMusic.name.lowercase() -> engines[1]
                    Source.YouTube.name.lowercase() -> engines[2]
                    else -> return@collectLatest
                }
                fun active() = transport.playWhenReady && transport.currentMediaItem?.mediaId == key &&
                    transport.playbackState == androidx.media3.common.Player.STATE_READY && engine.wantedTrackId() == id && !engine.native(id)
                if (!active()) return@collectLatest
                when (key.substringBefore(':')) {
                    Source.Spotify.name.lowercase() -> spotify.wake()
                    Source.AppleMusic.name.lowercase() -> appleMusic.wake()
                    Source.YouTube.name.lowercase() -> youtube.wake()
                    else -> return@collectLatest
                }
                val before = engine.playback.value
                if (before.trackId != id || before.failed || before.at == 0L) return@collectLatest
                val started = android.os.SystemClock.elapsedRealtime()
                val hostPosition = transport.currentPosition
                kotlinx.coroutines.delay(2500)
                val after = engine.playback.value
                if (!active() || after.trackId != id || after.failed ||
                    kotlin.math.abs(transport.currentPosition - hostPosition) > 4000) return@collectLatest
                if (WebPlaybackWake.stalled(before.positionMs, after.positionMs,
                        android.os.SystemClock.elapsedRealtime() - started, after.durationMs)) {
                    engine.resume(id, after.positionMs)
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    private fun currentTrack(): Track? {
        val item = session?.player?.currentMediaItem ?: return null
        val (sourceName, id) = item.mediaId.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
        val source = Source.entries.firstOrNull { it.name.lowercase() == sourceName } ?: return null
        val meta = item.mediaMetadata
        return Track(
            source = source,
            id = id,
            title = meta.title?.toString().orEmpty(),
            artists = listOf(app.qsmusic.core.model.Artist("", meta.artist?.toString().orEmpty())),
            album = meta.albumTitle?.toString().orEmpty(),
            coverUrl = meta.artworkUri?.toString(),
            durationMs = 0,
        )
    }

    @OptIn(UnstableApi::class)
    private fun refreshLikeButton() {
        val s = session ?: return
        val track = currentTrack()
        val buttons = if (track == null || !likes.canLike(track.source)) emptyList() else {
            val on = likes.isLiked(track)
            listOf(
                CommandButton.Builder(if (on) CommandButton.ICON_STAR_FILLED else CommandButton.ICON_STAR_UNFILLED)
                    .setDisplayName(if (on) UiText.RemoveFromFavorites() else UiText.Favorite())
                    .setSessionCommand(LIKE_COMMAND)
                    .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
                    .build(),
            )
        }
        if (buttons == lastButtons) return
        lastButtons = buttons
        s.setMediaButtonPreferences(buttons)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        settingsJob?.cancel()
        callGuard?.enable(false)
        callGuard = null
        transitions?.close()
        transitions = null
        desktopLyrics.stop()
        likeJob?.cancel(); likeJob = null
        foregroundJob?.cancel(); foregroundJob = null
        externalSync?.stop(); externalSync = null
        session?.run {
            player.release()
            release()
        }
        session = null
        offline.playingKey = null
        app.qsmusic.core.data.log.AppLogger.i("PlaybackService", "onDestroy")
        super.onDestroy()
    }
}
