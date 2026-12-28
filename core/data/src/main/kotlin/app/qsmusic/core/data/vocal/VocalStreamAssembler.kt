package app.qsmusic.core.data.vocal

import kotlin.math.roundToInt

internal fun hopFramesFor(windowFrames: Int, overlapPercent: Int): Int {
    val hop = (windowFrames * (100 - overlapPercent) / 100.0).roundToInt()
    return hop.coerceIn((windowFrames + 1) / 2, windowFrames)
}

/**
 * Exact port of NeriPlayer's `VocalStreamAssembler`:
 * Advances windows by `hopFrames` and linearly crossfades the overlapping `fadeFrames` seam
 * between adjacent windows so separated vocals have zero boundary clicks or pumping.
 */
internal class VocalStreamAssembler(
    val windowFrames: Int,
    val hopFrames: Int,
    origin: Long,
) {
    val fadeFrames: Int = windowFrames - hopFrames
    var frontier: Long = origin
        private set
    var finished: Boolean = false
        private set

    private var tail = FloatArray(0) // A polling worker may never receive a full window.
    private var tailFrames = 0

    init {
        require(hopFrames in (windowFrames + 1) / 2..windowFrames)
    }

    sealed interface Step {
        data object Wait : Step
        data object Done : Step
        data object FlushTail : Step
        data class Run(val start: Long, val validFrames: Int, val last: Boolean) : Step
    }

    fun next(availableEnd: Long, ended: Boolean): Step {
        if (finished) return Step.Done
        val remaining = availableEnd - frontier
        if (remaining >= windowFrames) return Step.Run(frontier, windowFrames, last = false)
        if (!ended) return Step.Wait
        if (remaining <= 0L) {
            finished = true
            return Step.Done
        }
        if (tailFrames > 0 && remaining == tailFrames.toLong()) return Step.FlushTail
        return Step.Run(frontier, remaining.toInt(), last = true)
    }

    fun stitch(output: FloatArray, step: Step.Run, emit: (FloatArray, Int, Int) -> Unit) {
        check(!finished && step.start == frontier)
        crossfadeHead(output, minOf(tailFrames, hopFrames, step.validFrames))
        if (step.last) {
            emit(output, 0, step.validFrames)
            frontier += step.validFrames
            tailFrames = 0
            finished = true
            return
        }
        emit(output, 0, hopFrames)
        val tailSamples = fadeFrames * MODEL_CHANNELS
        if (tail.size != tailSamples) tail = FloatArray(tailSamples)
        System.arraycopy(output, hopFrames * MODEL_CHANNELS, tail, 0, tailSamples)
        tailFrames = fadeFrames
        frontier += hopFrames
    }

    fun flushTail(emit: (FloatArray, Int, Int) -> Unit) {
        check(!finished && tailFrames > 0)
        emit(tail, 0, tailFrames)
        frontier += tailFrames
        tailFrames = 0
        finished = true
    }

    fun continueFrom(previous: VocalStreamAssembler) {
        check(tailFrames == 0 && previous.frontier == frontier)
        tail = previous.tail
        tailFrames = previous.tailFrames
    }

    private fun crossfadeHead(output: FloatArray, frames: Int) {
        val divisor = (frames + 1).toFloat()
        for (frame in 0 until frames) {
            val rising = (frame + 1) / divisor
            val falling = 1f - rising
            val idx = frame * MODEL_CHANNELS
            output[idx] = output[idx] * rising + tail[idx] * falling
            output[idx + 1] = output[idx + 1] * rising + tail[idx + 1] * falling
        }
    }
}
