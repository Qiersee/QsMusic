package app.qsmusic.core.data.player

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.qsmusic.core.model.Source
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class EqPresetDef(
    val id: String,
    val label: String,
    val bands: List<Float>,
)

object EqPresets {
    val FREQUENCIES = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    val LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    val ALL = listOf(
        EqPresetDef("Flat", "平直", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
        EqPresetDef("Pop", "流行", listOf(-1f, 1.5f, 3f, 3.5f, 1.5f, -0.5f, -1f, 1f, 2.5f, 3f)),
        EqPresetDef("Rock", "摇滚", listOf(4f, 3f, 1.5f, -1f, -1.5f, 0.5f, 2.5f, 3.5f, 4f, 3.5f)),
        EqPresetDef("Vocal", "人声", listOf(-2f, -1.5f, -0.5f, 1.5f, 3.5f, 4f, 3f, 1.5f, 0f, -1f)),
        EqPresetDef("Bass", "重低音", listOf(6f, 5.5f, 4f, 2f, 0.5f, 0f, 0f, 0.5f, 1f, 1f)),
        EqPresetDef("Classical", "古典", listOf(3f, 2f, 1f, 0f, -1f, -1f, 0f, 1.5f, 3f, 3.5f)),
        EqPresetDef("Electronic", "电子", listOf(4.5f, 3.5f, 1f, -1f, -2f, 1f, 2.5f, 3.5f, 4.5f, 5f)),
    )
}

/**
 * Pure-Kotlin ExoPlayer AudioProcessor providing:
 * 1) 10-band Peaking Biquad Equalizer (zero-cost passthrough when disabled);
 * 2) Per-track Loudness Normalization with memory & soft limiter (zero-cost passthrough when disabled).
 */
@UnstableApi
object AudioEffectsEngine {
    @Volatile private var prefs: SharedPreferences? = null
    private class Config(val eq: Boolean, val bands: FloatArray, val norm: Boolean)
    private class TrackGain(val key: String?, val gain: Float)
    @Volatile private var config = Config(false, FloatArray(10), false)
    @Volatile private var activeTrack = TrackGain(null, 1f)

    internal fun limit(sample: Float): Float {
        val magnitude = abs(sample)
        if (magnitude <= 0.90f) return sample
        val excess = magnitude - 0.90f
        val compressed = 0.90f + 0.099f * excess / (0.099f + excess)
        return if (sample < 0f) -compressed else compressed
    }

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences("loudness_gains", Context.MODE_PRIVATE)
        }
    }

    fun updateSettings(eqOn: Boolean, bands: List<Float>, loudnessOn: Boolean) {
        val arr = FloatArray(10) { i -> bands.getOrNull(i)?.takeIf { it.isFinite() }?.coerceIn(-12f, 12f) ?: 0f }
        val old = config
        if (old.eq != eqOn || old.norm != loudnessOn || !arr.contentEquals(old.bands)) config = Config(eqOn, arr, loudnessOn)
    }

    fun setTrack(trackKey: String?, source: Source?) {
        val savedDb = trackKey?.let { prefs?.getFloat(it, Float.NaN) }?.takeIf { !it.isNaN() }
        val initDb = savedDb ?: when (source) {
            Source.Bilibili -> -1.5f
            Source.YouTube -> -1.0f
            else -> 0f
        }
        activeTrack = TrackGain(trackKey, dbToLinear(initDb.coerceIn(-9f, 6f)))
    }

    internal fun saveMeasuredGain(trackKey: String, linearGain: Float) {
        val db = (20.0 * log10(linearGain.toDouble().coerceIn(0.35, 2.0))).toFloat().coerceIn(-9f, 6f)
        prefs?.edit()?.putFloat(trackKey, db)?.apply()
    }

    fun createProcessor(): AudioProcessor = EffectsAudioProcessor()

    private fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()

    private class EffectsAudioProcessor : BaseAudioProcessor() {
        private var sampleRate = 44100
        private var channelCount = 2
        private var applied: Config? = null

        // Biquad coefficients [band]
        private val b0 = FloatArray(10) { 1f }
        private val b1 = FloatArray(10)
        private val b2 = FloatArray(10)
        private val a1 = FloatArray(10)
        private val a2 = FloatArray(10)
        private val bandActive = BooleanArray(10)

        // Filter state [channel][band]
        private var z1 = Array(2) { FloatArray(10) }
        private var z2 = Array(2) { FloatArray(10) }

        // Loudness normalization state
        private var smoothedGain = 1f
        private var rmsAccum = 0.0
        private var rmsSamples = 0L
        private var lastMeasuredKey: String? = null
        private var savedForKey: String? = null

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
                return AudioProcessor.AudioFormat.NOT_SET
            }
            sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
            channelCount = inputAudioFormat.channelCount.coerceIn(1, 8)
            z1 = Array(channelCount) { FloatArray(10) }
            z2 = Array(channelCount) { FloatArray(10) }
            recomputeBiquads()
            return inputAudioFormat
        }

        override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
            for (ch in z1.indices) {
                z1[ch].fill(0f)
                z2[ch].fill(0f)
            }
            resetMeter()
            wet = if (config.eq || config.norm) 1f else 0f
            smoothedGain = if (config.norm) goal else 1f
            gainStep = 1f / (sampleRate * 0.18f)
            sweep = 0
            moving = true
        }

        private fun recomputeBiquads() {
            val bands = effective
            val fs = sampleRate.toDouble()
            val q = 1.41421356 // ~1 octave Q
            for (i in 0 until 10) {
                val gainDb = bands.getOrElse(i) { 0f }
                val f0 = EqPresets.FREQUENCIES[i].toDouble()
                if (abs(gainDb) < 0.05f || f0 >= fs * 0.45) {
                    if (bandActive[i]) for (ch in z1.indices) { z1[ch][i] = 0f; z2[ch][i] = 0f }
                    bandActive[i] = false
                    b0[i] = 1f; b1[i] = 0f; b2[i] = 0f; a1[i] = 0f; a2[i] = 0f
                    continue
                }
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * f0 / fs
                val cosW0 = cos(w0)
                val alpha = sin(w0) / (2.0 * q)

                val nb0 = 1.0 + alpha * a
                val nb1 = -2.0 * cosW0
                val nb2 = 1.0 - alpha * a
                val na0 = 1.0 + alpha / a
                val na1 = -2.0 * cosW0
                val na2 = 1.0 - alpha / a

                b0[i] = (nb0 / na0).toFloat()
                b1[i] = (nb1 / na0).toFloat()
                b2[i] = (nb2 / na0).toFloat()
                a1[i] = (na1 / na0).toFloat()
                a2[i] = (na2 / na0).toFloat()
                bandActive[i] = true
            }

        }

        private var wet = 0f
        private var goal = 1f
        private var headroom = 1f
        private var currentHeadroom = 1f
        private var block = 0
        private var sweep = 0
        private var gainStep = 0f
        private val effective = FloatArray(10)
        private var moving = true

        private fun updateFilters(config: Config) {
            moving = false
            var boost = 0f
            for (i in effective.indices) {
                val target = if (config.eq) config.bands[i] else 0f
                val delta = target - effective[i]
                effective[i] += delta.coerceIn(-0.25f, 0.25f)
                if (abs(delta) > 0.25f) moving = true
                boost = maxOf(boost, effective[i])
            }
            headroom = dbToLinear(-1.25f * boost)
            recomputeBiquads()
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val remaining = inputBuffer.remaining()
            if (remaining == 0) return
            val fadeStep = 50f / sampleRate
            val out = replaceOutputBuffer(remaining)
            val cfg = config
            val track = activeTrack
            if (track.key != lastMeasuredKey) {
                lastMeasuredKey = track.key
                resetMeter()
            }
            if (cfg !== applied) {
                if (cfg.norm != applied?.norm) resetMeter()
                applied = cfg
                moving = true
            }
            if (wet == 0f) smoothedGain = 1f
            if (!cfg.norm) goal = 1f
            if (!cfg.eq && !cfg.norm && !moving && wet == 0f) {
                out.put(inputBuffer)
                out.flip()
                return
            }
            val period = sampleRate / 4
            while (inputBuffer.remaining() >= channelCount * 2) {
                if (moving && --sweep <= 0) {
                    updateFilters(cfg)
                    sweep = sampleRate / 1000
                }
                val speed = if (!cfg.norm) gainStep * 10f else if (goal < smoothedGain) gainStep else gainStep * 0.25f
                smoothedGain = approach(smoothedGain, goal, speed)
                currentHeadroom = approach(currentHeadroom, headroom, gainStep * 20f)
                wet = if (cfg.eq || cfg.norm) minOf(1f, wet + fadeStep) else maxOf(0f, wet - fadeStep)
                val gain = currentHeadroom * smoothedGain
                for (ch in 0 until channelCount) {
                    val raw = inputBuffer.short / 32768f
                    if (cfg.norm && abs(raw) > 0.01f) {
                        rmsAccum += (raw * raw).toDouble()
                        rmsSamples++
                    }
                    var v = raw
                    if (cfg.eq || moving) {
                        val cz1 = z1[ch]
                        val cz2 = z2[ch]
                        for (b in 0 until 10) {
                            if (!bandActive[b]) continue
                            val y = b0[b] * v + cz1[b]
                            cz1[b] = b1[b] * v - a1[b] * y + cz2[b]
                            cz2[b] = b2[b] * v - a2[b] * y
                            v = y
                        }
                    }
                    val sample = raw + wet * (limit(v * gain) - raw)
                    out.putShort((sample * 32768f).toInt().coerceIn(-32768, 32767).toShort())
                }
                if (cfg.norm && ++block >= period) {
                    block = 0
                    if (rmsSamples >= sampleRate * channelCount / 2L) {
                        val rms = sqrt(rmsAccum / rmsSamples)
                        goal = (0.18 / rms).toFloat().coerceIn(0.355f, 1.995f)
                        val key = track.key
                        if (key != null && savedForKey != key && rmsSamples >= sampleRate * channelCount * 4L) {
                            savedForKey = key
                            saveMeasuredGain(key, goal)
                        }
                        if (rmsSamples >= sampleRate * channelCount * 8L) {
                            rmsAccum *= 0.5
                            rmsSamples /= 2
                        }
                    }
                }
            }
            while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
            out.flip()
        }

        private fun resetMeter() {
            rmsAccum = 0.0
            rmsSamples = 0L
            block = 0
            goal = activeTrack.gain
        }

        private fun approach(value: Float, target: Float, rate: Float): Float {
            val delta = target - value
            return if (abs(delta) < 0.001f) target else value + delta * rate
        }
    }
}
