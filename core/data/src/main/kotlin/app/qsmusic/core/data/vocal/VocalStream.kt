package app.qsmusic.core.data.vocal

import app.qsmusic.core.data.player.StemScenes
import app.qsmusic.core.model.SoundScenes
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

internal const val VOCAL_CHUNK_FRAMES = 1024

private const val RAMP_SECONDS = 0.12f
private const val RESERVE_SECONDS = 0.25f
private const val RESUME_SECONDS = 0.75f
private const val TAKEOVER_FADE_SECONDS = 0.05f
private const val TIMESTAMP_TOLERANCE_US = 10_000L
private const val MICROS_PER_SECOND = 1_000_000L
private const val HOLD_NOT_STARTED = -1L
private const val MAX_INPUT_BYTES = 24 shl 20

internal data class VocalMixTarget(
    val wet: Boolean,
    val gains: MixGains,
    val holdTimeoutMs: Long,
    val scenes: SoundScenes = SoundScenes(),
)

internal class VocalWork(
    val generation: Int,
    val step: VocalStreamAssembler.Step.Run,
    val sourceFrames: Int,
)

internal data class VocalStreamProgress(
    val bufferedVocalFrames: Long,
    val wet: Boolean,
    val holding: Boolean,
    val starved: Boolean,
)

private class TimeAnchor(val frame: Long, val timeUs: Long)

/**
 * Exact in-line PCM lookahead stream modeled directly after NeriPlayer's `KaraokeStream`:
 * - Buffers ExoPlayer's raw decoded PCM in [SlidingBytes] (zero second decoder, zero phase error).
 * - Feeds windows at `format.modelSampleRate` (44.1 kHz or 48 kHz native!) to the inference thread.
 * - Mixes `accompaniment * original + (vocal - accompaniment) * estimatedVocal` with 120 ms smooth ramps.
 */
@UnstableApi
internal class VocalStream(
    val format: VocalPcmFormat,
    windowFrames: Int,
    private var lookaheadFrames: Int,
    private val onWorkChanged: () -> Unit = {},
) {
    private val lock = Any()
    private val frameBytes = format.frameBytes
    private val ratio = format.modelRatio

    var windowFrames: Int = windowFrames
        private set
    private var windowSourceFrames = windowFrames * ratio
    private var capacityFrames = capacityFor(lookaheadFrames)
    private val input = SlidingBytes((capacityFrames + VOCAL_CHUNK_FRAMES) * frameBytes)
    private val vocals = VocalTrack(ratio, capacityFrames)
    private val codec = VocalPcmCodec(format)
    private val effects = StemScenes(format.sampleRate, format.channelCount)
    private var renderingStems = false
    private val resampler = if (ratio > 1) IntegerResampler(ratio) else null
    private val chunk = ByteBuffer.allocateDirect(VOCAL_CHUNK_FRAMES * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
    private val rampFrames = RAMP_SECONDS * format.sampleRate
    private val reserveFrames = (RESERVE_SECONDS * format.sampleRate).toInt()
    private val resumeFrames = (RESUME_SECONDS * format.sampleRate).toInt()
    private val anchors = ArrayDeque<TimeAnchor>()

    private var outFrame = 0L
    private var inFrame = 0L
    private var ended = false
    private var separating = false
    private var warmupPending = false
    private var wakeOnInput = false
    private var generation = 0
    private var assembler: VocalStreamAssembler? = null
    private var modelTag: Any? = null
    private var takingOver = false
    private var successor: VocalStreamAssembler? = null
    private var partialInput: ByteBuffer? = null
    private var chunkFrames = 0
    private var gains = MixGains.Unity
    private var holding = false
    private var holdStartedMs = HOLD_NOT_STARTED
    private var starved = false
    private var resumingFromAttenuation = false

    val windowBytes: Int get() = windowSourceFrames * frameBytes
    var outputTimeUs: Long = 0L
        private set

    val hasBufferedInput: Boolean get() = synchronized(lock) { inFrame > outFrame }
    fun bufferedInputFrames(): Long = synchronized(lock) { (inFrame - outFrame).coerceAtLeast(0L) }
    val needsUniformFade: Boolean get() = synchronized(lock) { gains.isUniform && !gains.isUnity }
    val isDrained: Boolean get() = synchronized(lock) { ended && inFrame == outFrame }

    fun setLookahead(frames: Int) {
        synchronized(lock) {
            lookaheadFrames = frames
            fitCapacity()
        }
    }

    fun useModel(nextTag: Any, frames: Int) {
        synchronized(lock) {
            val replaced = modelTag != null && modelTag != nextTag
            modelTag = nextTag
            if (!replaced && frames == windowFrames) return
            windowFrames = frames
            windowSourceFrames = frames * ratio
            generation++
            takingOver = replaced
            successor = null
            fitCapacity()
        }
    }

    // External PCM has no source PTS. Count accepted frames, including split writes,
    // and start a fresh time base after flush. Media3 retains its source timestamps.
    fun offerContinuous(buffer: ByteBuffer): Boolean {
        val timeUs = synchronized(lock) { inFrame * MICROS_PER_SECOND / format.sampleRate }
        return offer(buffer, timeUs)
    }

    fun offer(buffer: ByteBuffer, presentationTimeUs: Long): Boolean {
        var workReady = false
        val accepted = synchronized(lock) {
            val frames = minOf(buffer.remaining() / frameBytes, capacityFrames - bufferedFrames())
            if (frames > 0) {
                if (buffer !== partialInput) noteTimestamp(presentationTimeUs)
                input.append(buffer, frames * frameBytes)
                inFrame += frames
            }
            if (buffer.remaining() < frameBytes) buffer.position(buffer.limit())
            partialInput = buffer.takeIf { it.hasRemaining() }
            val available = inFrame - pendingWindowStart() * ratio
            workReady = separating && available >= windowSourceFrames && available - frames < windowSourceFrames
            if (separating && wakeOnInput && frames > 0) {
                wakeOnInput = false
                warmupPending = true
                workReady = true
            }
            frames > 0
        }
        if (accepted && workReady) onWorkChanged()
        return accepted
    }

    fun nextOutput(target: VocalMixTarget, nowMs: Long): ByteBuffer? = synchronized(lock) {
        check(chunkFrames == 0) { "previous output was not committed" }
        val available = bufferedFrames()
        if (available <= 0) return null
        val vocalAhead = vocalFramesAhead().coerceAtMost(available.toLong()).toInt()
        if (holding && !releaseHold(target, vocalAhead, nowMs)) return null
        val goal = goalGains(target, vocalAhead, available)
        if (vocalAhead <= 0 && !gains.isUniform) gains = commonGainAfterUnderrun(target)
        chunk.clear()
        val useStems = target.wet && vocalAhead > 0 && effects.prepare(target.scenes)
        if (renderingStems && !useStems) effects.reset()
        renderingStems = useStems
        val frames = fillChunk(goal, minOf(available, VOCAL_CHUNK_FRAMES, framesUntilNextAnchor()), vocalAhead)
        chunk.flip()
        chunkFrames = frames
        outputTimeUs = timeAt(outFrame)
        chunk
    }

    private fun fillChunk(goal: MixGains, limit: Int, vocalAhead: Int): Int {
        if (!renderingStems && gains.isUnity && goal.isUnity) {
            input.copyTo(0, chunk, limit * frameBytes)
            return limit
        }
        val uniform = !renderingStems && gains.isUniform && goal.isUniform
        val frames = if (uniform) limit else minOf(limit, vocalAhead)
        val next = gains.approach(goal, frames / rampFrames)
        if (uniform) {
            codec.scale(input.view, input.offsetOf(0), frames, gains.vocal, next.vocal, chunk)
        } else {
            val samples = vocals.read(outFrame, frames)
            codec.mix(input.view, input.offsetOf(0), samples, vocals.readOffset, frames, gains, next, chunk,
                if (renderingStems) effects else null)
        }
        gains = next
        return frames
    }

    fun commitOutput() {
        synchronized(lock) {
            input.drop(chunkFrames * frameBytes)
            outFrame += chunkFrames
            chunkFrames = 0
            vocals.trimTo(outFrame)
            while (anchors.size >= 2 && anchors[1].frame <= outFrame) anchors.removeFirst()
        }
    }

    fun markEnded() {
        synchronized(lock) { ended = true }
        onWorkChanged()
    }

    fun flush(holdForVocals: Boolean) {
        synchronized(lock) {
            effects.reset()
            renderingStems = false
            input.clear()
            vocals.reset(0L)
            anchors.clear()
            outFrame = 0L
            inFrame = 0L
            ended = false
            generation++
            assembler = null
            takingOver = false
            successor = null
            partialInput = null
            chunkFrames = 0
            gains = MixGains.Unity
            holding = holdForVocals
            resumingFromAttenuation = false
            holdStartedMs = HOLD_NOT_STARTED
            starved = false
            fitBuffers()
        }
        onWorkChanged()
    }

    fun setSeparating(enabled: Boolean) {
        synchronized(lock) {
            if (separating == enabled) return
            separating = enabled
            warmupPending = enabled
            wakeOnInput = false
            if (!enabled) {
                generation++
                assembler = null
            }
        }
        onWorkChanged()
    }

    // Polls must not reopen an idle model. The next real packet can warm it before a full window.
    fun requestWarmupOnInput() = synchronized(lock) {
        wakeOnInput = separating
    }

    fun consumeWarmup(): Boolean = synchronized(lock) {
        val pending = warmupPending
        warmupPending = false
        pending
    }

    fun progress(): VocalStreamProgress = synchronized(lock) {
        VocalStreamProgress(
            bufferedVocalFrames = vocalFramesAhead(),
            wet = renderingStems || !gains.isUniform,
            holding = holding,
            starved = starved,
        )
    }

    fun prepareWork(hopFrames: Int): Boolean = synchronized(lock) { nextWindow(hopFrames) != null }

    fun takeWork(scratch: ByteArray, hopFrames: Int): VocalWork? = synchronized(lock) {
        val step = nextWindow(hopFrames) ?: return null
        val first = step.start * ratio
        val frames = minOf(step.validFrames.toLong() * ratio, inFrame - first).toInt()
        if (frames <= 0) return null
        input.copyTo(((first - outFrame) * frameBytes).toInt(), scratch, 0, frames * frameBytes)
        VocalWork(generation, step, frames)
    }

    private fun nextWindow(hopFrames: Int): VocalStreamAssembler.Step.Run? {
        if (!separating || windowFrames <= 0) return null
        val current = startTakeover(hopFrames) ?: assembler?.takeIf { it.fits(hopFrames) } ?: restartAssembler(hopFrames)
        val available = if (ended) modelFrameAtOrAfter(inFrame) else inFrame / ratio
        return when (val step = current.next(available, ended)) {
            VocalStreamAssembler.Step.Wait, VocalStreamAssembler.Step.Done -> null
            VocalStreamAssembler.Step.FlushTail -> {
                current.flushTail(::appendVocals)
                null
            }
            is VocalStreamAssembler.Step.Run -> step
        }
    }

    fun isCurrent(work: VocalWork): Boolean = synchronized(lock) { work.generation == generation }

    fun publish(work: VocalWork, output: FloatArray, chosen: Boolean = true): Boolean = synchronized(lock) {
        if (work.generation != generation) return false
        successor?.let { return chosen && finishTakeover(it, work.step, output) }
        val current = assembler ?: return false
        current.stitch(output, work.step, ::appendVocals)
        vocals.trimTo(outFrame)
        true
    }

    fun decodeWindow(scratch: ByteBuffer, work: VocalWork, target: FloatArray) {
        val valid = work.step.validFrames
        if (resampler == null) {
            codec.decodeStereo(scratch, 0, valid, target, 0)
        } else {
            resampler.decimate(codec, scratch, work.sourceFrames, target, valid)
        }
        target.fill(0f, valid * MODEL_CHANNELS, windowFrames * MODEL_CHANNELS)
    }

    private fun capacityFor(lookahead: Int): Int {
        if (windowSourceFrames == 0 && lookahead == 0) return 4 * VOCAL_CHUNK_FRAMES
        return maxOf(minOf(lookahead, MAX_INPUT_BYTES / frameBytes), windowSourceFrames + 2 * format.sampleRate)
    }

    private fun fitCapacity() {
        val wanted = capacityFor(lookaheadFrames)
        if (wanted == capacityFrames) return
        capacityFrames = minOf(capacityFrames, wanted)
        fitBuffers(wanted)
        capacityFrames = wanted
    }

    private fun fitBuffers(capacity: Int = capacityFrames) {
        val frames = maxOf(capacity, bufferedFrames())
        input.resize((frames + VOCAL_CHUNK_FRAMES) * frameBytes)
        vocals.resize(frames)
    }

    private fun bufferedFrames(): Int = (inFrame - outFrame).toInt()
    private fun vocalFramesAhead(): Long = vocals.readableFrom(outFrame, complete = assembler?.finished == true)
    private fun modelFrameAtOrAfter(frame: Long): Long = (frame + ratio - 1) / ratio

    private fun releaseHold(target: VocalMixTarget, vocalAhead: Int, nowMs: Long): Boolean {
        val missing = target.wet && (!target.gains.isUniform || target.scenes.hasStems) && vocalAhead <= 0
        if (missing) {
            if (holdStartedMs == HOLD_NOT_STARTED) holdStartedMs = nowMs
            if (nowMs - holdStartedMs < target.holdTimeoutMs) return false
        }
        if (target.wet) gains = if (missing) target.gains.withoutVocals() else target.gains
        holding = false
        return true
    }

    private fun commonGainAfterUnderrun(target: VocalMixTarget): MixGains {
        if (!target.wet || !target.gains.isUniform) return gains.withoutVocals()
        val common = minOf(gains.vocal, gains.accompaniment, target.gains.vocal)
        return MixGains(common, common)
    }

    private fun goalGains(target: VocalMixTarget, vocalAhead: Int, available: Int): MixGains {
        val wanted = if (target.wet) target.gains else MixGains.Unity
        if (wanted.isUniform) {
            resumingFromAttenuation = wanted.vocal < 1f
            starved = false
            return wanted
        }
        val needed = if (!gains.isUniform) reserveFrames else resumeFrames
        starved = vocalAhead < minOf(needed, available)
        if (!starved) {
            resumingFromAttenuation = false
            return wanted
        }
        if (!resumingFromAttenuation) return wanted.withoutVocals()
        val common = minOf(1f, wanted.vocal, wanted.accompaniment)
        return if (gains.isUniform && abs(common - gains.vocal) < 1e-4f) gains else MixGains(common, common)
    }

    private fun VocalStreamAssembler.fits(hop: Int): Boolean =
        windowFrames == this@VocalStream.windowFrames && hopFrames == hop && frontier * ratio >= outFrame

    private fun nextWindowStart(): Long = maxOf(vocals.end, modelFrameAtOrAfter(outFrame))
    private fun pendingWindowStart(): Long = if (takingOver) nextMixedFrame() else nextWindowStart()

    private fun restartAssembler(hopFrames: Int): VocalStreamAssembler {
        generation++
        val start = nextWindowStart()
        if (start > vocals.end) vocals.reset(start)
        val next = VocalStreamAssembler(windowFrames, hopFrames, origin = start)
        assembler?.takeIf { it.frontier == vocals.end }?.let(next::continueFrom)
        assembler = next
        return next
    }

    private fun startTakeover(hopFrames: Int): VocalStreamAssembler? {
        if (!takingOver) return null
        val origin = nextMixedFrame()
        successor = if (vocals.end > origin) VocalStreamAssembler(windowFrames, hopFrames, origin) else null
        takingOver = successor != null
        return successor
    }

    private fun finishTakeover(next: VocalStreamAssembler, step: VocalStreamAssembler.Step.Run, output: FloatArray): Boolean {
        takingOver = false
        successor = null
        val from = nextMixedFrame()
        val spent = from - step.start
        val fresh = (if (step.last) step.validFrames else next.hopFrames) - spent
        val needed = if (step.last) 1L else spent + reserveFrames / ratio
        if (fresh < needed) return false
        if (vocals.end < from) vocals.reset(from)
        val fade = (TAKEOVER_FADE_SECONDS * format.modelSampleRate).toInt()
        next.stitch(output, step) { data, offset, frames ->
            vocals.replaceFrom(from, data, offset + spent.toInt(), frames - spent.toInt(), fade)
        }
        assembler = next
        return true
    }

    private fun nextMixedFrame(): Long = modelFrameAtOrAfter(outFrame + chunkFrames)

    private fun appendVocals(data: FloatArray, offsetFrames: Int, frames: Int) {
        vocals.trimTo(outFrame)
        vocals.append(data, offsetFrames, frames)
    }

    private fun noteTimestamp(presentationTimeUs: Long) {
        if (anchors.isEmpty() || abs(presentationTimeUs - timeAt(inFrame)) > TIMESTAMP_TOLERANCE_US) {
            anchors.addLast(TimeAnchor(inFrame, presentationTimeUs))
        }
    }

    private fun timeAt(frame: Long): Long {
        val anchor = anchors.lastOrNull { it.frame <= frame } ?: return 0L
        return anchor.timeUs + (frame - anchor.frame) * MICROS_PER_SECOND / format.sampleRate
    }

    private fun framesUntilNextAnchor(): Int {
        if (anchors.size < 2) return Int.MAX_VALUE
        return (anchors[1].frame - outFrame).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }
}
