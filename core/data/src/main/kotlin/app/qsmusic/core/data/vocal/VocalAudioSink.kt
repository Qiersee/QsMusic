package app.qsmusic.core.data.vocal

import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer

internal data class VocalSinkSnapshot(
    val mixEnabled: Boolean,
    val separates: Boolean,
    val gains: MixGains,
    val windowFramesForRate: (Int) -> Int,
    val lookaheadSeconds: Int,
    val scenes: app.qsmusic.core.model.SoundScenes = app.qsmusic.core.model.SoundScenes(),
)

@UnstableApi
internal interface VocalSinkHost {
    fun snapshot(): VocalSinkSnapshot
    fun holdTimeoutMs(): Long
    fun attach(stream: VocalStream)
    fun detach(stream: VocalStream)
    fun wake()
    fun onFormatChanged(format: VocalPcmFormat?)
}

private class PendingConfigure(val format: Format, val bufferSize: Int, val outputChannels: IntArray?)

/**
 * In-line `ForwardingAudioSink` wrapping Media3's `DefaultAudioSink` (exact NeriPlayer architecture):
 * - Zero latency / zero overhead passthrough when disabled.
 * - Bit-exact phase-aligned PCM lookahead buffering & vocal/accompaniment mixing when enabled.
 */
@UnstableApi
internal class VocalAudioSink(
    private val delegate: AudioSink,
    private val host: VocalSinkHost,
) : AudioSink by delegate {
    private var format: VocalPcmFormat? = null
    private var stream: VocalStream? = null
    private var workerAttached = false
    private var passthroughInput: ByteBuffer? = null
    private var pendingOutput: ByteBuffer? = null
    private var pendingTimeUs = 0L
    private var forwardedInFormat = false
    private var endRequested = false
    private var endForwarded = false
    private var pendingConfigure: PendingConfigure? = null
    private var deferredError: Exception? = null

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        val current = stream
        if (current != null && (current.hasBufferedInput || pendingOutput != null)) {
            current.markEnded()
            pendingConfigure = PendingConfigure(inputFormat, specifiedBufferSize, outputChannels)
            return
        }
        pendingConfigure = null
        applyConfigure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        rethrowDeferred()
        if (passthroughInput === buffer) return passThrough(buffer, presentationTimeUs, encodedAccessUnitCount)
        if (endRequested && !finishEndedStream()) return false
        val current = stream ?: engage(host.snapshot())
            ?: return passThrough(buffer, presentationTimeUs, encodedAccessUnitCount)
        pump(current)
        if (pendingConfigure != null) {
            if (!readyToEnd(current)) return false
            finishPendingConfigure()
            return handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        if (!keepUsing(current, host.snapshot())) {
            if (current.hasBufferedInput || pendingOutput != null) return false
            releaseStream()
            return handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        if (current.offer(buffer, presentationTimeUs)) pump(current)
        return !buffer.hasRemaining()
    }

    override fun playToEndOfStream() {
        rethrowDeferred()
        val current = stream
        if (current == null) {
            delegate.playToEndOfStream()
            return
        }
        if (!endRequested) {
            endRequested = true
            current.markEnded()
        }
        pump(current)
        endForwarded = false
        forwardEndIfDrained(current)
    }

    override fun isEnded(): Boolean {
        pumpQuietly()
        return if (endRequested && !endForwarded) false else delegate.isEnded()
    }

    override fun hasPendingData(): Boolean {
        pumpQuietly()
        return stream?.hasBufferedInput == true || pendingOutput != null || delegate.hasPendingData()
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        pumpQuietly()
        return delegate.getCurrentPositionUs(sourceEnded)
    }

    override fun flush() {
        clearTransient()
        val current = stream
        val pending = pendingConfigure
        pendingConfigure = null
        if (pending != null) {
            releaseStream()
            try {
                applyConfigure(pending.format, pending.bufferSize, pending.outputChannels)
            } catch (error: AudioSink.ConfigurationException) {
                deferredError = error
            }
        } else if (current != null) {
            if (keepUsing(current, host.snapshot())) current.flush(holdForVocals = true) else releaseStream()
        }
        delegate.flush()
    }

    override fun reset() {
        clearTransient()
        pendingConfigure = null
        releaseStream()
        delegate.reset()
    }

    override fun release() {
        clearTransient()
        pendingConfigure = null
        releaseStream()
        delegate.release()
    }

    private fun applyConfigure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        releaseStream()
        passthroughInput = null
        forwardedInFormat = false
        val parsed = VocalPcmFormat.from(inputFormat)
        format = parsed
        host.onFormatChanged(parsed)
        delegate.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    private fun engage(state: VocalSinkSnapshot): VocalStream? {
        val pcm = format ?: return null
        if (!state.mixEnabled) return null
        val created = try {
            VocalStream(
                format = pcm,
                windowFrames = if (state.separates) state.windowFramesForRate(pcm.modelSampleRate) else 0,
                lookaheadFrames = if (state.separates) state.lookaheadSeconds * pcm.sampleRate else 0,
                onWorkChanged = host::wake,
            )
        } catch (_: OutOfMemoryError) {
            return null
        }
        if (!forwardedInFormat) created.flush(holdForVocals = true)
        stream = created
        return created
    }

    private fun keepUsing(current: VocalStream, state: VocalSinkSnapshot): Boolean {
        if (state.separates) {
            try {
                current.setLookahead(state.lookaheadSeconds * current.format.sampleRate)
            } catch (_: OutOfMemoryError) {
                // Keep existing buffer size
            }
            if (!workerAttached) {
                current.setSeparating(true)
                host.attach(current)
                workerAttached = true
            }
        } else {
            detachWorker(current)
        }
        return state.mixEnabled || current.needsUniformFade
    }

    private fun passThrough(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val handled = delegate.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        passthroughInput = if (handled) null else buffer
        forwardedInFormat = true
        return handled
    }

    private fun pump(current: VocalStream) {
        while (current.hasBufferedInput) {
            val state = host.snapshot()
            if (workerAttached != state.separates) keepUsing(current, state)
            val output = pendingOutput ?: nextOutput(current, state) ?: return
            if (!delegate.handleBuffer(output, pendingTimeUs, 1)) return
            pendingOutput = null
            current.commitOutput()
            forwardedInFormat = true
        }
    }

    private fun nextOutput(current: VocalStream, state: VocalSinkSnapshot): ByteBuffer? {
        val gains = state.gains
        val target = VocalMixTarget(state.mixEnabled, gains, host.holdTimeoutMs(), state.scenes)
        val output = current.nextOutput(target, SystemClock.elapsedRealtime()) ?: return null
        pendingOutput = output
        pendingTimeUs = current.outputTimeUs
        return output
    }

    private fun pumpQuietly() {
        val current = stream ?: return
        if (deferredError != null) return
        try {
            pump(current)
            forwardEndIfDrained(current)
        } catch (error: AudioSink.InitializationException) {
            deferredError = error
        } catch (error: AudioSink.WriteException) {
            deferredError = error
        }
    }

    private fun finishEndedStream(): Boolean {
        stream?.let { ending ->
            pump(ending)
            forwardEndIfDrained(ending)
            if (!endForwarded) return false
            if (pendingConfigure == null) releaseStream() else finishPendingConfigure()
        }
        endRequested = false
        endForwarded = false
        forwardedInFormat = false
        return true
    }

    private fun forwardEndIfDrained(current: VocalStream) {
        if (endForwarded || !endRequested || !readyToEnd(current)) return
        endForwarded = true
        delegate.playToEndOfStream()
    }

    private fun readyToEnd(current: VocalStream): Boolean =
        pendingOutput == null && current.isDrained

    private fun finishPendingConfigure() {
        val pending = pendingConfigure ?: return
        pendingConfigure = null
        try {
            applyConfigure(pending.format, pending.bufferSize, pending.outputChannels)
        } catch (error: AudioSink.ConfigurationException) {
            throw IllegalStateException("audio output rejected the new format", error)
        }
    }

    private fun rethrowDeferred() {
        val error = deferredError ?: return
        deferredError = null
        when (error) {
            is AudioSink.InitializationException -> throw error
            is AudioSink.WriteException -> throw error
            else -> throw IllegalStateException("audio output rejected the new format", error)
        }
    }

    private fun clearTransient() {
        passthroughInput = null
        pendingOutput = null
        forwardedInFormat = false
        endRequested = false
        endForwarded = false
        deferredError = null
    }

    private fun detachWorker(current: VocalStream) {
        if (!workerAttached) return
        host.detach(current)
        current.setSeparating(false)
        workerAttached = false
    }

    private fun releaseStream() {
        stream?.let(::detachWorker)
        stream = null
        pendingOutput = null
    }
}
