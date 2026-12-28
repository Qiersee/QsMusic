package app.qsmusic.core.data.player

import java.nio.ByteBuffer
import kotlin.math.sqrt

/** Read-only metering of the final PCM. Only visible, reactive artwork requests samples. */
object AudioLevelMeter {
    private const val WINDOW_MS = 500L
    @Volatile private var untilMs = Long.MIN_VALUE
    val sampling: Boolean get() = samplingAt(System.nanoTime() / 1_000_000L)
    internal fun samplingAt(now: Long) = now < untilMs

    // A short lease survives missed frames and needs no Activity references or delayed callbacks.
    fun request() = requestAt(System.nanoTime() / 1_000_000L)
    internal fun requestAt(now: Long) {
        if (untilMs != Long.MIN_VALUE && now < untilMs - 250L) return
        synchronized(lock) {
            if (untilMs != Long.MIN_VALUE && now >= untilMs) reset()
            untilMs = now + WINDOW_MS
        }
    }

    internal fun observeOutput(buffer: ByteBuffer, floating: Boolean) {
        if (externalActive || !sampling) return
        runCatching {
            if (floating) feedPcmFloat(buffer) else feedPcm16(buffer)
        }
    }

    internal fun flushOutput() {
        if (!externalActive) reset()
    }

    private const val QUEUE_CAPACITY = 64

    private val lock = Any()
    @Volatile private var externalActive = false
    private var rawLevel = 0f
    private var rawPulse = 0f
    private var avgEnergy = 0f

    private val dueAt = LongArray(QUEUE_CAPACITY)
    private val queuedRms = FloatArray(QUEUE_CAPACITY)
    private var queueHead = 0
    private var queueSize = 0

    internal var clock: () -> Long = { System.nanoTime() / 1_000_000L }

    val level: Float
        get() = synchronized(lock) {
            drainLocked(clock())
            rawLevel
        }

    val pulse: Float
        get() = synchronized(lock) {
            drainLocked(clock())
            rawPulse
        }

    internal fun computeRmsPcm16(buffer: ByteBuffer): Float? {
        val pos = buffer.position()
        val limit = buffer.limit()
        val bytes = limit - pos
        if (bytes < 4) return null
        val step = (bytes / 256).coerceAtLeast(2) and 0x7FFFFFFE
        if (step <= 0) return null
        var sumSq = 0.0
        var count = 0
        var i = pos
        while (i + 1 < limit) {
            val lo = buffer.get(i).toInt() and 0xFF
            val hi = buffer.get(i + 1).toInt()
            val sample = ((hi shl 8) or lo) / 32768.0
            sumSq += sample * sample
            count++
            i += step
        }
        if (count == 0) return null
        return sqrt(sumSq / count).toFloat()
    }

    internal fun computeRmsPcmFloat(buffer: ByteBuffer): Float? {
        val pos = buffer.position()
        val limit = buffer.limit()
        val bytes = limit - pos
        if (bytes < 8) return null
        val step = (bytes / 256).coerceAtLeast(4) and 0x7FFFFFFC
        if (step <= 0) return null
        var sumSq = 0.0
        var count = 0
        var i = pos
        while (i + 3 < limit) {
            val bits = (buffer.get(i).toInt() and 0xFF) or
                ((buffer.get(i + 1).toInt() and 0xFF) shl 8) or
                ((buffer.get(i + 2).toInt() and 0xFF) shl 16) or
                ((buffer.get(i + 3).toInt() and 0xFF) shl 24)
            val sample = java.lang.Float.intBitsToFloat(bits).toDouble()
            if (sample.isFinite()) {
                sumSq += sample * sample
                count++
            }
            i += step
        }
        if (count == 0) return null
        return sqrt(sumSq / count).toFloat()
    }

    internal fun feedPcm16(buffer: ByteBuffer) {
        if (externalActive) return
        val rms = computeRmsPcm16(buffer) ?: return
        synchronized(lock) {
            if (!externalActive) updateEnvelopeLocked(rms)
        }
    }

    internal fun feedPcmFloat(buffer: ByteBuffer) {
        if (externalActive) return
        val rms = computeRmsPcmFloat(buffer) ?: return
        synchronized(lock) {
            if (!externalActive) updateEnvelopeLocked(rms)
        }
    }

    fun feedExternalPcm(buffer: ByteBuffer, floating: Boolean, delayMs: Long = 0L) {
        runCatching {
            val rms = if (floating) computeRmsPcmFloat(buffer) else computeRmsPcm16(buffer)
            if (rms == null) return
            val clampedDelay = delayMs.coerceIn(0L, 500L)
            synchronized(lock) {
                externalActive = true
                val now = clock()
                if (clampedDelay <= 0L) {
                    drainLocked(now)
                    updateEnvelopeLocked(rms)
                } else {
                    if (queueSize == QUEUE_CAPACITY) {
                        queueHead = (queueHead + 1) % QUEUE_CAPACITY
                        queueSize--
                    }
                    val tail = (queueHead + queueSize) % QUEUE_CAPACITY
                    dueAt[tail] = now + clampedDelay
                    queuedRms[tail] = rms
                    queueSize++
                    drainLocked(now)
                }
            }
        }
    }

    fun resetExternal(release: Boolean = false) {
        synchronized(lock) {
            clearQueueLocked()
            rawLevel = 0f
            rawPulse = 0f
            avgEnergy = 0f
            if (release) externalActive = false
        }
    }

    private fun drainLocked(now: Long) {
        while (queueSize > 0 && dueAt[queueHead] <= now) {
            val rms = queuedRms[queueHead]
            queueHead = (queueHead + 1) % QUEUE_CAPACITY
            queueSize--
            updateEnvelopeLocked(rms)
        }
    }

    private fun clearQueueLocked() {
        queueHead = 0
        queueSize = 0
    }

    private fun updateEnvelopeLocked(rms: Float) {
        val instant = ((rms - 0.02f) * 3.2f).coerceIn(0f, 1f)
        val prevLevel = rawLevel
        rawLevel = if (instant > prevLevel) prevLevel * 0.55f + instant * 0.45f else prevLevel * 0.88f + instant * 0.12f
        val delta = (instant - avgEnergy).coerceAtLeast(0f)
        avgEnergy = avgEnergy * 0.94f + instant * 0.06f
        val instantPulse = (delta * 2.6f).coerceIn(0f, 1f)
        rawPulse = if (instantPulse > rawPulse) rawPulse * 0.4f + instantPulse * 0.6f else rawPulse * 0.85f
    }

    fun decay() {
        synchronized(lock) {
            drainLocked(clock())
            rawLevel *= 0.90f
            rawPulse *= 0.86f
            if (rawLevel < 0.002f) rawLevel = 0f
            if (rawPulse < 0.002f) rawPulse = 0f
        }
    }

    fun reset() {
        synchronized(lock) {
            clearQueueLocked()
            rawLevel = 0f
            rawPulse = 0f
            avgEnergy = 0f
        }
    }

}
