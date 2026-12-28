package app.qsmusic.core.data.spotify.nativeplayback

import android.content.Context
import android.media.MediaDrm
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.analytics.AnalyticsListener
import kotlinx.coroutines.*
import java.net.URI

/** Only an authorized SDK or provider can supply a full-track grant. Never pass Web API tokens here. */
fun interface NativeGrantProvider {
    suspend fun resolve(trackId: String, accountId: String): NativeGrant?
}

/** Ephemeral HTTPS URLs. Do not persist, log or attach to the system media session. */
class NativeGrant(
    val trackId: String,
    val accountId: String,
    val manifest: String,
    val license: String,
    val expiresAtMs: Long,
    val hls: Boolean = false,
    val transport: HttpDataSource.Factory? = null
) {
    fun validFor(track: String, account: String, now: Long): Boolean =
        track.isNotBlank() && account.isNotBlank() && trackId == track && accountId == account &&
            expiresAtMs > now && https(manifest) && https(license)

    private fun https(value: String) = runCatching {
        val uri = URI(value)
        uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
            uri.rawFragment == null && uri.port in -1..65535 && uri.port != 0
    }.getOrDefault(false)
}

/** A single play attempt. All control and player calls run on the main thread. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class NativePlayback(
    context: Context,
    private val provider: NativeGrantProvider,
    private val track: String,
    private val account: String,
    startMs: Long,
    initialGain: Float,
    private val report: (positionMs: Long, durationMs: Long) -> Unit,
    private val fallback: (positionMs: Long, reason: Failure, code: Int) -> Unit
) {
    enum class Failure { UNAVAILABLE, UNSUPPORTED, TIMEOUT, DRM, STREAM, ACCOUNT, MEDIA, MANIFEST, SCOPE, SUBSCRIPTION, MARKET, INVALID_TOKEN }
    class Rejected(val stage: Failure, val status: Int = 0) : java.io.IOException()
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var position = startMs.coerceAtLeast(0)
    private var volume = initialGain.coerceIn(0f, 1f)
    private var paused = false
    private var closed = false
    private var started = false
    private var licensed = false
    private var output = false
    private var pendingFailure: Pair<Failure, Int>? = null
    private var lastProgress = 0L
    private var advancing = false
    val ready get() = licensed && output && advancing
    val renderedBuffers: Int
        get() = player?.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
    val currentPosition get() = player?.currentPosition ?: position
    val isPlaying get() = player?.isPlaying == true

    fun start() {
        check(!started && !closed)
        started = true
        lastProgress = SystemClock.elapsedRealtime()
        scope.launch {
            try {
                val pending = scope.async(Dispatchers.IO) { provider.resolve(track, account) }
                val grant = withTimeout(4000) { pending.await() }
                ensureActive()
                if (grant == null || !grant.validFor(track, account, System.currentTimeMillis())) {
                    fail(Failure.UNAVAILABLE)
                    return@launch
                }
                if (!MediaDrm.isCryptoSchemeSupported(C.WIDEVINE_UUID)) {
                    fail(Failure.UNSUPPORTED)
                    return@launch
                }
                prepare(grant)
                while (isActive) {
                    delay(400)
                    val p = player ?: break
                    if (paused) continue
                    if (p.playbackState == Player.STATE_ENDED) {
                        if (!advancing) fail(Failure.STREAM)
                        else report(p.currentPosition, p.duration.coerceAtLeast(0))
                        break
                    }
                    val now = SystemClock.elapsedRealtime()
                    val at = p.currentPosition
                    if (licensed && output && p.isPlaying && renderedBuffers > 0 && at > position) {
                        advancing = true
                        position = at
                        lastProgress = now
                        report(at, p.duration.coerceAtLeast(0))
                    } else if (now - lastProgress >= if (advancing) 6000L else 12000L) {
                        fail(Failure.TIMEOUT)
                    }
                }
            } catch (rejected: Rejected) {
                fail(rejected.stage, rejected.status)
            } catch (_: TimeoutCancellationException) {
                fail(Failure.TIMEOUT)
            } catch (cancel: CancellationException) {
                if (isActive) fail(Failure.UNAVAILABLE) else throw cancel
            } catch (_: Exception) {
                fail(Failure.STREAM)
            }
        }
    }

    private fun prepare(grant: NativeGrant) {
        val item = MediaItem.Builder().setUri(grant.manifest).setMimeType(if (grant.hls) MimeTypes.APPLICATION_M3U8 else MimeTypes.APPLICATION_MPD)
            .setDrmConfiguration(MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                .setMultiSession(grant.hls).setLicenseUri(grant.license).setForceDefaultLicenseUri(true).build())
            .build()
        val builder = ExoPlayer.Builder(app)
        grant.transport?.let { http ->
            val drm = DefaultDrmSessionManagerProvider().apply { setDrmHttpDataSourceFactory(http) }
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(http).setDrmSessionManagerProvider(drm))
        }
        val p = builder.build()
        player = p
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
                if (!closed) output = true
            }
            override fun onDrmKeysLoaded(eventTime: AnalyticsListener.EventTime) {
                if (!closed) licensed = true
            }
        })
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val reason = if (error.errorCode in 6000..6999) Failure.DRM else Failure.STREAM
                val httpCode = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                val stage = if (reason == Failure.STREAM && !licensed && grant.hls) Failure.MANIFEST else reason
                scope.launch { yield(); fail(stage, httpCode ?: error.errorCode) }
            }
        })
        p.volume = volume
        p.setMediaItem(item, position)
        p.prepare()
        p.playWhenReady = !paused
    }

    fun gain(value: Float) {
        volume = value.coerceIn(0f, 1f)
        player?.volume = volume
    }
    fun pause() {
        paused = true
        player?.pause()
    }
    fun resume() {
        if (closed || !paused) return
        paused = false
        lastProgress = SystemClock.elapsedRealtime()
        pendingFailure?.let { fail(it.first, it.second); return }
        player?.play()
    }
    fun seek(ms: Long) {
        position = ms.coerceAtLeast(0)
        lastProgress = SystemClock.elapsedRealtime()
        player?.seekTo(position)
    }
    private fun fail(reason: Failure, code: Int = 0) {
        if (closed) return
        if (paused) {
            player?.release()
            player = null
            pendingFailure = reason to code
            return
        }
        close()
        fallback(position, reason, code)
    }
    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        player?.release()
        player = null
    }
}
