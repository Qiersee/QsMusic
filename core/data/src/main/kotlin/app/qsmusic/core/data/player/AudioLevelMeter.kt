package app.qsmusic.core.data.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.sqrt

object AudioLevelMeter {
    @Volatile var level: Float = 0f
        private set
    @Volatile var pulse: Float = 0f
        private set

    private var avgEnergy = 0f

    internal fun feedPcm16(buffer: ByteBuffer) {
        val pos = buffer.position()
        val limit = buffer.limit()
        val bytes = limit - pos
        if (bytes < 4) return
        val step = (bytes / 256).coerceAtLeast(2) and 0x7FFFFFFE
        if (step <= 0) return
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
        if (count == 0) return
        val rms = sqrt(sumSq / count).toFloat()
        updateEnvelope(rms)
    }

    internal fun feedPcmFloat(buffer: ByteBuffer) {
        val pos = buffer.position()
        val limit = buffer.limit()
        val bytes = limit - pos
        if (bytes < 8) return
        val step = (bytes / 256).coerceAtLeast(4) and 0x7FFFFFFC
        if (step <= 0) return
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
        if (count == 0) return
        val rms = sqrt(sumSq / count).toFloat()
        updateEnvelope(rms)
    }

    private fun updateEnvelope(rms: Float) {
        val instant = ((rms - 0.02f) * 3.2f).coerceIn(0f, 1f)
        val prevLevel = level
        level = if (instant > prevLevel) prevLevel * 0.55f + instant * 0.45f else prevLevel * 0.88f + instant * 0.12f
        val delta = (instant - avgEnergy).coerceAtLeast(0f)
        avgEnergy = avgEnergy * 0.94f + instant * 0.06f
        val instantPulse = (delta * 2.6f).coerceIn(0f, 1f)
        pulse = if (instantPulse > pulse) pulse * 0.4f + instantPulse * 0.6f else pulse * 0.85f
    }

    fun decay() {
        level *= 0.90f
        pulse *= 0.86f
        if (level < 0.002f) level = 0f
        if (pulse < 0.002f) pulse = 0f
    }

    fun reset() {
        level = 0f
        pulse = 0f
        avgEnergy = 0f
    }

    @UnstableApi
    fun createProcessor(): TeeAudioProcessor = TeeAudioProcessor(
        object : TeeAudioProcessor.AudioBufferSink {
            @Volatile private var encoding: Int = C.ENCODING_INVALID

            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
                this.encoding = encoding
                reset()
            }

            override fun handleBuffer(buffer: ByteBuffer) {
                runCatching {
                    when (encoding) {
                        C.ENCODING_PCM_16BIT -> feedPcm16(buffer)
                        C.ENCODING_PCM_FLOAT -> feedPcmFloat(buffer)
                    }
                }
            }
        },
    )
}
