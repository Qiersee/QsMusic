package app.qsmusic.core.data.vocal

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Public bridge allowing external PCM players (such as Spotify Soloist's `Audio.kt`) to feed
 * raw decoded PCM directly into QsMusic's shared ExecuTorch NVS v4 [VocalStream] & `QsVocalEngine`,
 * achieving the exact same bit-exact 0-sample phase-error AI vocal separation as Media3 tracks.
 */
@UnstableApi
class VocalExternalSession internal constructor() {
    companion object {
        private const val SOLOIST_LOOKAHEAD_SECONDS = 9
    }

    private var format: VocalPcmFormat? = null
    private var stream: VocalStream? = null
    private var workerAttached = false
    private var forwardedInFormat = false

    private fun host(): VocalSinkHost? = VocalAudioEngine.externalHost

    @Synchronized
    fun configure(sampleRate: Int, channels: Int, floating: Boolean) {
        release()
        val encoding = if (floating) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
        val parsed = VocalPcmFormat.of(sampleRate, channels, encoding)
        format = parsed
        forwardedInFormat = false
        host()?.onFormatChanged(parsed)
    }

    /** Called only after the output accepted unseparated PCM in this generation. */
    @Synchronized
    fun noteDirectOutput() { forwardedInFormat = true }

    /** True when AI vocal separation is active for this external stream or draining remaining buffer. */
    @Synchronized
    fun isAiEngaged(): Boolean {
        val h = host() ?: return false
        val snap = h.snapshot()
        if (snap.mixEnabled && format != null) return true
        val cur = stream ?: return false
        return cur.hasBufferedInput || cur.needsUniformFade
    }

    @Synchronized
    fun hasBufferedInput(): Boolean = stream?.hasBufferedInput == true

    /** Total PCM latency currently queued inside [VocalStream] (ms), for exact lyric/progress sync. */
    @Synchronized
    fun bufferedDelayMs(): Long {
        val cur = stream ?: return 0L
        val fmt = format ?: return 0L
        return cur.bufferedInputFrames() * 1000L / fmt.sampleRate.coerceAtLeast(1)
    }

    /**
     * Offers raw PCM frames into the shared AI [VocalStream].
     * Returns `true` if all bytes were consumed (or session is inactive); `false` if the ring buffer
     * is currently full and caller should wait briefly while the writer thread drains to AudioTrack.
     */
    @Synchronized
    fun offer(buffer: ByteBuffer): Boolean {
        val h = host() ?: return true
        val snap = h.snapshot()
        val cur = stream ?: engage(h, snap) ?: return true
        keepUsing(cur, h, snap)
        if (!snap.mixEnabled && !cur.needsUniformFade) {
            if (!cur.hasBufferedInput) {
                releaseStream(h)
                return true
            }
            return false
        }
        cur.offerContinuous(buffer)
        return !buffer.hasRemaining()
    }

    /** Polls the next mixed PCM chunk ready for `AudioTrack.write`, or `null` if holding/empty. */
    @Synchronized
    fun pollOutput(): ByteBuffer? {
        val h = host() ?: return null
        val cur = stream ?: return null
        val snap = h.snapshot()
        keepUsing(cur, h, snap)
        if (!cur.hasBufferedInput) {
            if (!snap.mixEnabled && !cur.needsUniformFade) releaseStream(h)
            return null
        }
        val gains = snap.gains
        val target = VocalMixTarget(snap.mixEnabled, gains, h.holdTimeoutMs(), snap.scenes)
        return cur.nextOutput(target, SystemClock.elapsedRealtime())
    }

    @Synchronized
    fun commitOutput() {
        val cur = stream ?: return
        cur.commitOutput()
        forwardedInFormat = true
        val h = host() ?: return
        val snap = h.snapshot()
        if (!snap.mixEnabled && !cur.needsUniformFade && !cur.hasBufferedInput) {
            releaseStream(h)
        }
    }

    @Synchronized
    fun flush(holdForVocals: Boolean = true) {
        val h = host()
        val cur = stream ?: return
        forwardedInFormat = false
        if (h != null && h.snapshot().mixEnabled) {
            cur.flush(holdForVocals = holdForVocals)
        } else {
            releaseStream(h)
        }
    }

    @Synchronized
    fun release() {
        releaseStream(host())
        format = null
        forwardedInFormat = false
    }

    private fun engage(h: VocalSinkHost, snap: VocalSinkSnapshot): VocalStream? {
        val pcm = format ?: return null
        if (!snap.mixEnabled) return null
        val created = try {
            VocalStream(
                format = pcm,
                windowFrames = if (snap.separates) snap.windowFramesForRate(pcm.modelSampleRate) else 0,
                lookaheadFrames = if (snap.separates) SOLOIST_LOOKAHEAD_SECONDS * pcm.sampleRate else 0,
                onWorkChanged = h::wake,
            )
        } catch (_: OutOfMemoryError) {
            return null
        }
        // On a running output, continue the original mix until wet PCM is ready.
        created.flush(holdForVocals = !forwardedInFormat)
        stream = created
        keepUsing(created, h, snap)
        return created
    }

    private fun keepUsing(cur: VocalStream, h: VocalSinkHost, snap: VocalSinkSnapshot) {
        if (snap.separates) {
            if (!workerAttached) {
                cur.setSeparating(true)
                h.attach(cur)
                workerAttached = true
            }
        } else if (workerAttached) {
            h.detach(cur)
            cur.setSeparating(false)
            workerAttached = false
        }
    }

    private fun releaseStream(h: VocalSinkHost?) {
        val cur = stream ?: return
        if (workerAttached) {
            h?.detach(cur)
            cur.setSeparating(false)
            workerAttached = false
        }
        stream = null
    }
}
