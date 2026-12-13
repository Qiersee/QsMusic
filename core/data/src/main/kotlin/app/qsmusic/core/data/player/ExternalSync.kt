package app.qsmusic.core.data.player

import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.qsmusic.core.data.spotify.SpotifyPlayback
import app.qsmusic.core.model.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class ExternalEngine(
    val source: Source,
    val playback: StateFlow<SpotifyPlayback>,
    val wantedTrackId: () -> String?,
    val play: (trackId: String, positionMs: Long) -> Unit,
    val resume: (trackId: String, positionMs: Long) -> Unit,
    val pause: () -> Unit,
    val seek: (positionMs: Long) -> Unit,
    val stop: () -> Unit,

    val native: (trackId: String) -> Boolean = { false },

    val recover: ((String, Long) -> Unit)? = null,
    val fail: (() -> Unit)? = null,
    val modeChanges: kotlinx.coroutines.flow.Flow<*>? = null,
) {
    internal val prefix = source.name.lowercase() + ":"

    internal val progress = PlaybackProgress()
    internal var loadedId: String? = null

    internal var enginePlaying = false
}

class ExternalSync(
    private val player: ExoPlayer,
    private val engines: List<ExternalEngine>,
    private val audioAttributes: AudioAttributes,
) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var exoHandlesAudioFocus: Boolean? = null

    private var selfSeek = false

    private var lastUserSeekAt = 0L

    fun start() {
        player.addListener(this)
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(1000)
                checkProgress()
            }
        }
        engines.forEach { e -> scope.launch { e.playback.collect { onEngineState(e, it) } } }
        engines.forEach { e -> e.modeChanges?.let { f -> scope.launch { f.collect { sync() } } } }
        sync()
    }

    fun stop() {
        player.removeListener(this)
        scope.cancel()
        engines.forEach { it.enginePlaying = false; it.loadedId = null; it.stop() }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            engines.forEach {
                if (it.enginePlaying || it.loadedId != null) it.stop()
                it.loadedId = null
                it.enginePlaying = false
            }
        }
        sync()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = sync()

    override fun onPlaybackStateChanged(playbackState: Int) = sync()

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK) return
        if (selfSeek) { selfSeek = false; return }
        val (engine, id) = current() ?: return
        if (id == engine.loadedId) {
            lastUserSeekAt = SystemClock.elapsedRealtime()
            engine.progress.start(lastUserSeekAt, player.currentPosition)
            engine.seek(player.currentPosition)
        }
    }

    private fun current(): Pair<ExternalEngine, String>? {
        val mediaId = player.currentMediaItem?.mediaId ?: return null
        val e = engines.firstOrNull { mediaId.startsWith(it.prefix) } ?: return null
        val id = mediaId.removePrefix(e.prefix)
        if (e.native(id)) return null
        return e to id
    }

    private fun updateAudioFocus(external: Boolean) {
        val wantExoFocus = !external
        if (exoHandlesAudioFocus == wantExoFocus) return
        exoHandlesAudioFocus = wantExoFocus
        player.setAudioAttributes(audioAttributes, wantExoFocus)
        player.volume = if (external) 0f else 1f
    }

    private fun sync() {
        val cur = current()
        updateAudioFocus(external = cur != null)

        engines.filter { it !== cur?.first }.forEach { e ->
            if (e.loadedId != null || e.enginePlaying) {
                e.loadedId = null
                e.enginePlaying = false
                e.stop()
            }
        }
        val (engine, id) = cur ?: return
        val wantsSound = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
        when {
            id != engine.loadedId && wantsSound -> {
                engine.loadedId = id
                engine.enginePlaying = true
                lastUserSeekAt = 0L
                engine.progress.start(SystemClock.elapsedRealtime(), player.currentPosition)
                engine.play(id, player.currentPosition)
            }
            id != engine.loadedId -> {

                if (engine.enginePlaying) { engine.enginePlaying = false; engine.pause() }
            }
            wantsSound && !engine.enginePlaying -> {
                engine.enginePlaying = true
                engine.progress.start(SystemClock.elapsedRealtime(), player.currentPosition)
                engine.resume(id, player.currentPosition)
            }
            !wantsSound && engine.enginePlaying -> {
                engine.enginePlaying = false
                engine.pause()
            }
        }
    }

    private fun checkProgress() {
        val (engine, id) = current() ?: return
        val recover = engine.recover ?: return
        if (!engine.enginePlaying || engine.loadedId != id || !player.playWhenReady) return
        val timeout = if (engine.source == Source.AppleMusic) 45000L else 30000L
        when (engine.progress.check(SystemClock.elapsedRealtime(), timeout)) {
            PlaybackProgress.Action.WAIT -> return
            PlaybackProgress.Action.RELOAD -> recover(id, engine.progress.position)
            PlaybackProgress.Action.PAUSE -> {
                player.pause()
                engine.fail?.invoke()
            }
        }
        selfSeek = true
        player.seekTo(engine.progress.position)
    }

    private fun onEngineState(engine: ExternalEngine, s: SpotifyPlayback) {
        val id = engine.loadedId ?: return
        if (s.failed && engine.enginePlaying && current() == (engine to id)) {
            player.pause()
            return
        }
        if (!engine.enginePlaying || s.paused || s.trackId == null || s.at == 0L) return
        if (s.at < lastUserSeekAt) return
        if (engine.recover != null && (s.trackId != id || !engine.progress.sample(s.at, s.positionMs))) return

        if (s.trackId != id && engine.wantedTrackId() != id) return
        val now = s.positionMs + (SystemClock.elapsedRealtime() - s.at)
        if (current() == (engine to id) && abs(player.currentPosition - now) > 1_500) {
            selfSeek = true
            player.seekTo(now)
        }
    }
}
