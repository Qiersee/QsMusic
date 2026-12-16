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
import kotlin.math.tanh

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
    @Volatile var eqEnabled: Boolean = false
    @Volatile var loudnessEnabled: Boolean = false
    @Volatile private var eqBands: FloatArray = FloatArray(10)
    @Volatile private var configVersion: Int = 0

    @Volatile private var activeTrackKey: String? = null
    @Volatile private var activeTrackGain: Float = 1f

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences("loudness_gains", Context.MODE_PRIVATE)
        }
    }

    fun updateSettings(eqOn: Boolean, bands: List<Float>, loudnessOn: Boolean) {
        eqEnabled = eqOn
        loudnessEnabled = loudnessOn
        val arr = FloatArray(10) { i -> bands.getOrElse(i) { 0f }.coerceIn(-12f, 12f) }
        eqBands = arr
        configVersion++
    }

    fun setTrack(trackKey: String?, source: Source?) {
        activeTrackKey = trackKey
        val savedDb = trackKey?.let { prefs?.getFloat(it, Float.NaN) }?.takeIf { !it.isNaN() }
        val initDb = savedDb ?: when (source) {
            Source.Bilibili -> -1.5f
            Source.YouTube -> -1.0f
            else -> 0f
        }
        activeTrackGain = dbToLinear(initDb.coerceIn(-9f, 6f))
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
        private var appliedVersion = -1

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
            rmsAccum = 0.0
            rmsSamples = 0L
        }

        private fun recomputeBiquads() {
            val bands = eqBands
            val fs = sampleRate.toDouble()
            val q = 1.41421356 // ~1 octave Q
            for (i in 0 until 10) {
                val gainDb = bands.getOrElse(i) { 0f }
                val f0 = EqPresets.FREQUENCIES[i].toDouble()
                if (abs(gainDb) < 0.05f || f0 >= fs * 0.45) {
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
            appliedVersion = configVersion
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val remaining = inputBuffer.remaining()
            if (remaining <= 0) return

            val doEq = eqEnabled
            val doNorm = loudnessEnabled

            // Fast zero-overhead passthrough when both EQ & loudness normalization are off
            if (!doEq && !doNorm) {
                val out = replaceOutputBuffer(remaining)
                out.put(inputBuffer)
                out.flip()
                return
            }

            if (doEq && appliedVersion != configVersion) {
                recomputeBiquads()
            }

            val trackKey = activeTrackKey
            if (doNorm && trackKey != lastMeasuredKey) {
                lastMeasuredKey = trackKey
                savedForKey = null
                rmsAccum = 0.0
                rmsSamples = 0L
                smoothedGain = activeTrackGain
            }

            val out = replaceOutputBuffer(remaining)
            val sampleCount = remaining / 2
            val chCount = channelCount
            var ch = 0

            val targetRms = 0.20 // ~ -14 dBFS RMS target

            for (s in 0 until sampleCount) {
                val raw = inputBuffer.short.toFloat() / 32768f
                var v = raw

                if (doNorm) {
                    val absSq = (raw * raw).toDouble()
                    if (absSq > 0.0001) { // ignore silence gaps when estimating track loudness
                        rmsAccum += absSq
                        rmsSamples++
                    }
                    v *= smoothedGain
                }

                if (doEq) {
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

                // Soft limiter to prevent hard digital clipping
                if (v > 0.95f || v < -0.95f) {
                    v = tanh(v.toDouble()).toFloat()
                }
                val pcm = (v * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                out.putShort(pcm)

                ch++
                if (ch >= chCount) ch = 0
            }

            // Gently converge loudness gain every ~0.5s of active audio
            if (doNorm && rmsSamples >= (sampleRate * chCount / 2L)) {
                val rms = sqrt(rmsAccum / rmsSamples).coerceAtLeast(0.01)
                val desired = (targetRms / rms).toFloat().coerceIn(0.3548f, 2.0f) // [-9 dB, +6 dB]
                smoothedGain += (desired - smoothedGain) * 0.15f
                if (trackKey != null && savedForKey != trackKey && rmsSamples >= sampleRate * chCount * 4L) {
                    savedForKey = trackKey
                    saveMeasuredGain(trackKey, smoothedGain)
                }
                if (rmsSamples >= sampleRate * chCount * 8L) {
                    rmsAccum *= 0.5
                    rmsSamples /= 2L
                }
            }

            out.flip()
        }
    }
}
