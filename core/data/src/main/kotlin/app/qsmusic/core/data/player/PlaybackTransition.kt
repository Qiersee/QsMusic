package app.qsmusic.core.data.player

import app.qsmusic.core.data.spotify.SoloistTimeline
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

internal val qualityCommand = androidx.media3.session.SessionCommand(
    "app.qsmusic.SWITCH_QUALITY", android.os.Bundle.EMPTY,
)

object PlaybackDetails {
    internal val current = MutableStateFlow<StreamInfo?>(null)
    val format = current.asStateFlow()
    internal var stopAfterTrack = false
    internal var mixing = false
    internal var retryOutput: ((String, Int, Int) -> Boolean)? = null

}

@UnstableApi
internal class PlaybackTransition(
    initial: ExoPlayer,
    private val attributes: AudioAttributes,
    private val create: () -> ExoPlayer,
) : ForwardingSimpleBasePlayer(initial) {
    private var active = initial
    private var mix = PlaybackMix()
    private var envelope = 1f
    private var share = 1f

    // MediaSession volume represents transport fades. Apply the app gain only at the outputs.
    override fun getState() = super.getState().buildUpon().setVolume(envelope).build()

    override fun handleSetVolume(volume: Float, flags: Int): com.google.common.util.concurrent.ListenableFuture<*> {
        envelope = volume.coerceIn(0f, 1f)
        applyLevels()
        return com.google.common.util.concurrent.Futures.immediateVoidFuture()
    }

    private fun applyLevels() {
        val other = outgoing ?: pending?.takeIf { blendingIn }
        active.volume = mix.nativeGain(envelope, if (other == null) share else TrackFade.gain(share))
        other?.volume = mix.nativeGain(envelope, TrackFade.gain(1f - share))
        alternate?.volume = mix.nativeGain(envelope, 1f - share)
    }

    private fun changeMix(next: PlaybackMix) {
        if (closed || mix == next) return
        val focusChanged = mix.requestFocus != next.requestFocus
        mix = next
        applyLevels()
        if (focusChanged) active.setAudioAttributes(attributes, mix.requestFocus)
    }

    fun configureMix(simultaneous: Boolean, percent: Int) =
        changeMix(mix.copy(simultaneous = simultaneous, percent = percent))

    // ExternalSync mutes the placeholder player and hands focus to the web engine.
    // Keep that route separate from the user's gain and the transport envelope.
    val externalTransport = object : androidx.media3.common.ForwardingPlayer(this) {
        override fun setAudioAttributes(audioAttributes: AudioAttributes, handleAudioFocus: Boolean) {
            changeMix(mix.copy(external = !handleAudioFocus))
        }
        override fun setVolume(volume: Float) = Unit
    }

    private var handoff: Job? = null
    private var alternate: ExoPlayer? = null
    var separating: () -> Boolean = { false }
    private var pending: ExoPlayer? = null
    private var blendingIn = false
    private var outgoing: ExoPlayer? = null
    private var duration = 0L
    private var attempted = false
    private var preloadUs = 0L
    private var transitionLength = 0L
    private var ticker: Job? = null
    private val wake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var closed = false
    var bandwidth: () -> Long = { 0L }
    private var rateOwner = false
    private var currentScenes = app.qsmusic.core.model.SoundScenes()

    fun applySceneRate(scenes: app.qsmusic.core.model.SoundScenes) {
        if (closed) return
        currentScenes = scenes
        val key = active.currentMediaItem?.mediaId
        val rate = scenes.rateFor(key, app.qsmusic.core.model.SceneComparison.active(key))
        if (rate == 1f && !rateOwner) return
        val params = androidx.media3.common.PlaybackParameters(rate, scenes.pitchFor(rate))
        rateOwner = rate != 1f
        if (active.playbackParameters == params) return
        cancelQuality()
        discardPending()
        finishMix()
        attempted = false
        active.playbackParameters = params
    }

    private var offload = false
    private var offloadFailed = false
    private val retryOutput: (String, Int, Int) -> Boolean = { key, index, code ->
        // Both the local controller and the service run on the main looper. Ignore late
        // errors, unrelated tracks and explicit pauses. Never retry a missing stream here.
        if (!closed && offload && !offloadFailed && active.playWhenReady &&
            active.currentMediaItem?.mediaId == key && active.currentMediaItemIndex == index &&
            active.playerError?.errorCode == code && isOutputFailure(code)) {
            offloadFailed = true
            powerSaving(false)
            active.prepare()
            true
        } else false
    }

    fun powerSaving(enabled: Boolean) {
        if (enabled && offloadFailed) return
        if (enabled == offload) return
        cancelQuality()
        offload = enabled
        val prefs = androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(if (enabled)
                androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                else androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
            .setIsGaplessSupportRequired(true)
            .build()
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
            .setAudioOffloadPreferences(prefs).build()
    }

    fun configure(seconds: Int) {
        if (closed || duration == seconds * 1000L) return
        duration = seconds * 1000L
        reset()
        update()
    }

    fun start(scope: CoroutineScope) {
        PlaybackDetails.retryOutput = retryOutput
        val playing = MutableStateFlow(active.isPlaying)
        addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                applySceneRate(currentScenes)
                SoloistTimeline.transitioned(mediaItem?.mediaId, reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            }
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    cancelQuality()
                    discardPending()
                    attempted = false
                    finishMix()
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (closed) return
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
                    cancelQuality()
                    discardPending()
                    attempted = false
                }
                if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED, Player.EVENT_TIMELINE_CHANGED)) wake.trySend(Unit)
                playing.value = active.isPlaying
                if (!active.playWhenReady || active.playerError != null) {
                    cancelQuality()
                    discardPending()
                    attempted = false
                    finishMix()
                }
                update()
            }
        })
        ticker = scope.launch(Dispatchers.Main.immediate) {
            var lastRoute = 0L
            while (isActive && !closed) {
                if (!playing.value && outgoing == null && pending == null) {
                    playing.first { it }
                    lastRoute = 0L
                }
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastRoute >= 750L) {
                    lastRoute = now
                    AudioOutputTiming.updateRoute()
                    if (active.isPlaying) update(refreshFormat = false)
                }
                val interval = transitionPollMs(duration, active.duration, active.currentPosition,
                    pending != null, outgoing != null)
                if (interval > 250L) withTimeoutOrNull(interval) { wake.receive() }
                else delay(interval)
                if (duration > 0 && !closed) tick()
            }
        }
    }

    private fun nextIndex(): Int = active.nextMediaItemIndex.takeIf {
        it in 0 until active.mediaItemCount && it != active.currentMediaItemIndex &&
            active.repeatMode != Player.REPEAT_MODE_ONE
    } ?: C.INDEX_UNSET

    private fun publishFormat(id: String?) {
        val audio = active.currentTracks.groups.firstNotNullOfOrNull { group ->
            if (group.type != C.TRACK_TYPE_AUDIO) null else
                (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it) }
        }
        PlaybackDetails.current.value = if (id != null && audio != null && exposesAudioFormat(id, audio.sampleMimeType)) {
            StreamInfo(id, audio.sampleMimeType, audio.codecs, audio.sampleRate, audio.averageBitrate,
                audio.channelCount, when (audio.pcmEncoding) {
                    C.ENCODING_PCM_8BIT -> 8
                    C.ENCODING_PCM_16BIT -> 16
                    C.ENCODING_PCM_24BIT -> 24
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                    else -> -1
                }, audio.peakBitrate)
        } else null
    }

    private fun update(refreshFormat: Boolean = true) {
        val id = active.currentMediaItem?.mediaId
        if (refreshFormat) publishFormat(id)
        val index = nextIndex()
        val next = if (index == C.INDEX_UNSET) null else active.getMediaItemAt(index).mediaId
        SoloistTimeline.update(id, next, PlaybackDetails.stopAfterTrack || !active.playWhenReady)
        // The second decoder prepares its own stream for overlaps.
        val overlap = canOverlap(index)
        val target = if (canPreload(next) && !overlap)
            preloadSeconds(bandwidth(), active.playbackState == Player.STATE_BUFFERING) * 1_000_000L else 0L
        if (preloadUs != target) {
            preloadUs = target
            active.setPreloadConfiguration(if (target == 0L) ExoPlayer.PreloadConfiguration.DEFAULT
                else ExoPlayer.PreloadConfiguration(target))
        }
    }

    private fun canOverlap(index: Int): Boolean {
        if (duration <= 0 || active.duration <= 12_000L || index == C.INDEX_UNSET ||
            PlaybackDetails.stopAfterTrack || mix.external || offload || separating() ||
            active.playbackParameters.speed != 1f) return false
        val next = active.getMediaItemAt(index)
        if (currentScenes.rateFor(next.mediaId, false) != 1f) return false
        return TrackFade.eligible(active.currentMediaItem?.mediaId, next.mediaId,
            next.mediaMetadata.extras?.getString(TrackFade.ALBUM_PREVIOUS), active.shuffleModeEnabled)
    }

    private fun copyQueue(standby: ExoPlayer, index: Int, positionMs: Long) {
        standby.setMediaItems(List(active.mediaItemCount) { active.getMediaItemAt(it) }, index, positionMs)
        standby.repeatMode = active.repeatMode
        if (active.shuffleModeEnabled) {
            val timeline = active.currentTimeline
            var i = timeline.getFirstWindowIndex(true)
            val order = IntArray(active.mediaItemCount) {
                i.also { i = timeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, true) }
            }
            standby.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, 0L))
            standby.shuffleModeEnabled = true
        }
    }

    // All ownership changes happen on the player looper. The working player remains
    // authoritative for MediaSession, lyrics, focus and transport until the fade finishes.
    fun switchQuality(key: String, index: Int, scope: CoroutineScope) {
        if (closed || !QualityHandoff.supported(key) || index != active.currentMediaItemIndex ||
            index !in 0 until active.mediaItemCount || active.currentMediaItem?.mediaId != key) return
        cancelQuality()
        if (outgoing != null || mix.external) return
        discardPending()
        attempted = false
        val original = active
        if (!original.isPlaying || offload || separating() || original.playbackParameters.speed != 1f) {
            // Paused playback, exclusive hardware output and separation use the single decoder.
            val position = original.currentPosition.coerceAtLeast(0)
            val play = original.playWhenReady
            original.setMediaItems(List(original.mediaItemCount) { original.getMediaItemAt(it) }, index, position)
            original.prepare()
            original.playWhenReady = play
            return
        }
        if (!QualityHandoff.room(original.duration - original.currentPosition, duration)) return
        val next = runCatching { create() }.getOrNull() ?: return
        alternate = next
        handoff = scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            try {
                next.volume = 0f
                next.trackSelectionParameters = original.trackSelectionParameters
                copyQueue(next, index, original.currentPosition + QualityHandoff.leadMs)
                next.prepare()
                val started = android.os.SystemClock.elapsedRealtime()
                var alignedSince = -1L
                var fadeStart = -1L
                while (isActive && !closed && original === active && next === alternate) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - started > QualityHandoff.timeoutMs || !original.isPlaying || mix.external ||
                        original.playbackParameters.speed != 1f || separating() || next.playerError != null ||
                        original.currentMediaItemIndex != index || next.currentMediaItemIndex != index ||
                        original.currentMediaItem?.mediaId != key || next.currentMediaItem?.mediaId != key ||
                        !QualityHandoff.room(original.duration - original.currentPosition, duration)) return@launch
                    val skew = next.currentPosition - original.currentPosition
                    if (!next.playWhenReady) {
                        if (next.playbackState == Player.STATE_READY) {
                            if (!QualityHandoff.compatible(original.duration, next.duration)) return@launch
                            if (skew < -120) next.seekTo(original.currentPosition + QualityHandoff.leadMs)
                            else if (skew <= 65 && next.bufferedPosition - next.currentPosition >= QualityHandoff.bufferMs) next.play()
                        }
                    } else if (!next.isPlaying || next.bufferedPosition - next.currentPosition < 600) {
                        if (fadeStart >= 0) return@launch
                        alignedSince = -1
                    } else if (fadeStart < 0) {
                        val speed = QualityHandoff.mutedSpeed(skew)
                        if (next.playbackParameters.speed != speed) next.setPlaybackSpeed(speed)
                        if (speed != 1f) alignedSince = -1
                        else if (alignedSince < 0) alignedSince = now
                        else if (now - alignedSince >= 100) {
                            fadeStart = now
                            PlaybackDetails.mixing = true
                        }
                    } else {
                        if (kotlin.math.abs(skew) > 35) return@launch
                        share = 1f - QualityHandoff.gain(now - fadeStart)
                        applyLevels()
                        if (share <= 0f) {
                            original.setAudioAttributes(attributes, false)
                            next.setAudioAttributes(attributes, mix.requestFocus)
                            if (!next.isPlaying) {
                                original.setAudioAttributes(attributes, mix.requestFocus)
                                return@launch
                            }
                            alternate = null
                            handoff = null
                            active = next
                            share = 1f
                            PlaybackDetails.mixing = false
                            preloadUs = 0L
                            setPlayer(next)
                            original.release()
                            update()
                            return@launch
                        }
                    }
                    delay(if (next.playWhenReady || skew < 200) 12L else 40L)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed secondary decoder must not enter the primary playback recovery path.
            } finally {
                if (alternate === next) clearQuality()
            }
        }
        handoff?.start()
    }

    private fun cancelQuality() {
        handoff?.cancel()
        clearQuality()
    }

    private fun clearQuality() {
        val next = alternate ?: return
        alternate = null
        handoff = null
        PlaybackDetails.mixing = false
        share = 1f
        applyLevels()
        next.release()
    }

    private fun tick() {
        if (alternate != null) return
        val old = outgoing
        if (old != null) {
            if (!active.isPlaying || !old.isPlaying || active.currentPosition >= transitionLength ||
                separating() || mix.external || PlaybackDetails.stopAfterTrack) {
                finishMix()
                return
            }
            share = fadeFraction(active.currentPosition, transitionLength)
            applyLevels()
            return
        }
        val index = nextIndex()
        val left = active.duration - active.currentPosition
        if (!active.isPlaying || left !in 1L..(duration + 6000L) || !canOverlap(index)) {
            if (pending != null) { discardPending(); attempted = false }
            return
        }
        if (!attempted && left >= 500) {
            attempted = true
            val standby = runCatching { create() }.getOrNull() ?: return
            pending = standby
            standby.volume = 0f
            if (runCatching {
                    copyQueue(standby, index, 0L)
                    standby.prepare()
                }.isFailure) discardPending()
        }
        val standby = pending ?: return
        if (standby.playerError != null || standby.currentMediaItemIndex != index ||
            standby.currentMediaItem?.mediaId != active.getMediaItemAt(index).mediaId) {
            discardPending()
            return
        }
        if (!blendingIn) {
            if (left < maxOf(500L, duration / 2)) { discardPending(); return }
            if (standby.playbackState != Player.STATE_READY ||
                !TrackFade.ready(left, duration, standby.duration, standby.bufferedPosition - standby.currentPosition)) return
            // Leave focus, media buttons and the lyric clock on the louder track.
            standby.play()
            if (!standby.isPlaying) { discardPending(); return }
            transitionLength = left
            blendingIn = true
            PlaybackDetails.mixing = true
        }
        if (!standby.isPlaying) { discardPending(); return }
        val position = standby.currentPosition
        val incoming = fadeFraction(position, transitionLength)
        if (!TrackFade.promote(position, transitionLength)) {
            share = 1f - incoming
            applyLevels()
            return
        }
        val previous = active
        previous.pauseAtEndOfMediaItems = true
        previous.setAudioAttributes(attributes, false)
        standby.setAudioAttributes(attributes, mix.requestFocus)
        if (!standby.isPlaying) {
            discardPending()
            previous.pauseAtEndOfMediaItems = false
            previous.setAudioAttributes(attributes, mix.requestFocus)
            return
        }
        pending = null
        blendingIn = false
        share = incoming
        active = standby
        outgoing = previous
        applyLevels()
        preloadUs = 0L
        setPlayer(standby)
        update()
    }

    private fun finishMix() {
        val tail = outgoing ?: return
        outgoing = null
        PlaybackDetails.mixing = false
        tail.release()
        share = 1f
        applyLevels()
    }

    private fun discardPending() {
        pending?.release()
        pending = null
        if (blendingIn) {
            blendingIn = false
            PlaybackDetails.mixing = false
            share = 1f
            applyLevels()
        }
    }

    private fun reset() {
        cancelQuality()
        discardPending()
        finishMix()
        attempted = false
    }

    fun close() {
        closed = true
        if (PlaybackDetails.retryOutput === retryOutput) PlaybackDetails.retryOutput = null
        ticker?.cancel()
        reset()
        AudioOutputTiming.stop()
        SoloistTimeline.clear()
        PlaybackDetails.current.value = null
    }
}

@UnstableApi
internal class AdaptiveBuffer(
    private val meter: androidx.media3.exoplayer.upstream.BandwidthMeter,
) : androidx.media3.exoplayer.DefaultLoadControl() {
    override fun shouldContinueLoading(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean {
        val target = bufferTargetUs(meter.bitrateEstimate, parameters.playbackSpeed)
        return parameters.bufferedDurationUs < target && super.shouldContinueLoading(parameters)
    }
}
