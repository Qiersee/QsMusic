package app.qsmusic.core.data.player

import app.qsmusic.core.data.vocal.VocalAudioEngine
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
 * PCM processing shared by Media3 and Soloist:
 * 1) 10-band Peaking Biquad Equalizer (zero-cost passthrough when disabled);
 * 2) Per-track Loudness Normalization with memory & soft limiter (zero-cost passthrough when disabled).
 */
@UnstableApi
object AudioEffectsEngine {
    @Volatile private var prefs: SharedPreferences? = null
    private class Config(val eq: Boolean, val bands: FloatArray, val norm: Boolean)
    private class TrackGain(val key: String?, val gain: Float, val remembered: Boolean = false)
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
        SceneControls.trackKey = trackKey
        val savedDb = trackKey?.let { prefs?.getFloat(it, Float.NaN) }?.takeIf { !it.isNaN() }
        val initDb = savedDb ?: when (source) {
            Source.Bilibili -> -1.5f
            Source.YouTube -> -1.0f
            else -> 0f
        }
        activeTrack = TrackGain(trackKey, dbToLinear(initDb.coerceIn(-9f, 4f)), savedDb != null)
    }

    internal fun saveMeasuredGain(trackKey: String, linearGain: Float) {
        val db = (20.0 * log10(linearGain.toDouble().coerceIn(0.35, 2.0))).toFloat().coerceIn(-9f, 6f)
        prefs?.edit()?.putFloat(trackKey, db)?.apply()
    }

    fun createProcessor(): AudioProcessor = EffectsAudioProcessor()

    private fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()

    private class EffectsAudioProcessor : BaseAudioProcessor() {
        private val processor = PcmProcessor()
        // Media3 receives pre-mixed AI audio from VocalAudioSink. Use the same stereo
        // fallback as Soloist only if the manager has no usable separator.
        private val fallback = VocalAudioEngine.PcmProcessor()
        private var floating = false
        private var stereo = false
        private var usedFallback = false

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) return inputAudioFormat
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
            stereo = inputAudioFormat.channelCount == 2
            fallback.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
            processor.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
            return inputAudioFormat
        }

        override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
            floating = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            AudioLevelMeter.flushOutput()
            processor.flush()
            fallback.flush()
            usedFallback = false
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            if (!inputBuffer.hasRemaining()) return
            val out = replaceOutputBuffer(inputBuffer.remaining())
            if (floating) {
                // Preserve float passthrough. Only the 16-bit route has the effects chain.
                out.put(inputBuffer)
                out.flip()
            } else if (stereo && VocalAudioEngine.enabled) {
                fallback.process(inputBuffer, out, false)
                out.flip()
                processor.inPlace(out, false)
                usedFallback = true
            } else {
                if (usedFallback) fallback.flush()
                usedFallback = false
                processor.process(inputBuffer, out, false)
                out.flip()
            }
            AudioLevelMeter.observeOutput(out, floating)
        }
    }

    class PcmProcessor {
        private var alias: ByteBuffer? = null
        private var original: ByteBuffer? = null
        fun inPlace(buffer: ByteBuffer, floating: Boolean) {
            if (original !== buffer) {
                original = buffer
                alias = buffer.duplicate().order(buffer.order())
            }
            val source = checkNotNull(alias)
            source.clear()
            source.limit(buffer.limit())
            source.position(buffer.position())
            val start = buffer.position()
            process(source, buffer, floating)
            buffer.position(start)
        }

        private var sampleRate = 44100
        private var channelCount = 2
        private var scene = SceneProcessor(sampleRate, channelCount)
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

        // Max-loudness normalization state (unifies peak/max loudness across tracks without pumping quiet parts)
        private var smoothedGain = 1f
        private var winRmsAccum = 0.0
        private var winSamples = 0L
        private var winPeak = 0f
        private var trackMaxRms = 0f
        private var trackMaxPeak = 0f
        private var measuredBlocks = 0
        private var lastMeasuredKey: String? = null
        private var lastSavedBlock = 0
        private var lastSavedGain = 1f
        private var rise = 0f
        private var fall = 0f

        fun configure(rate: Int, channels: Int) {
            sampleRate = rate.coerceAtLeast(8000)
            // Frame-linked slew in log amplitude, independent of buffer size.
            rise = (1.15 * kotlin.math.ln(10.0) / (20.0 * sampleRate)).toFloat()
            fall = (5.0 * kotlin.math.ln(10.0) / (20.0 * sampleRate)).toFloat()
            channelCount = channels.coerceIn(1, 8)
            scene = SceneProcessor(sampleRate, channelCount)
            z1 = Array(channelCount) { FloatArray(10) }
            z2 = Array(channelCount) { FloatArray(10) }
            recomputeBiquads()
        }

        fun flush() {
            scene.reset()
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

        internal fun process(inputBuffer: ByteBuffer, out: ByteBuffer, floating: Boolean) {
            val fadeStep = 50f / sampleRate
            val cfg = config
            val track = activeTrack
            val scenes = SceneControls.scenes
            val useScene = scene.prepare(scenes.mix, track.key, if (scenes.combined) scenes.recipe else null)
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
            if (!cfg.eq && !cfg.norm && !useScene && wet == 0f) {
                if (moving) {
                    effective.fill(0f)
                    recomputeBiquads()
                    currentHeadroom = 1f
                    headroom = 1f
                    sweep = 0
                    moving = false
                }
                if (inputBuffer === alias) inputBuffer.position(inputBuffer.limit()) else out.put(inputBuffer)
                return
            }
            val period = sampleRate / 4
            val targetPeak = 0.85f
            val targetMaxRms = 0.22f
            val frameBytes = channelCount * (if (floating) 4 else 2)
            while (inputBuffer.remaining() >= frameBytes) {
                if (moving && --sweep <= 0) {
                    updateFilters(cfg)
                    sweep = sampleRate / 1000
                }
                smoothedGain = when {
                    !cfg.norm -> approach(smoothedGain, 1f, gainStep * 10f)
                    goal < smoothedGain -> maxOf(goal, smoothedGain - smoothedGain * fall)
                    goal > smoothedGain -> minOf(goal, smoothedGain + smoothedGain * rise)
                    else -> smoothedGain
                }
                currentHeadroom = approach(currentHeadroom, headroom, gainStep * 20f)
                wet = if (cfg.eq || cfg.norm) minOf(1f, wet + fadeStep) else maxOf(0f, wet - fadeStep)
                for (ch in 0 until channelCount) {
                    val raw = if (floating) {
                        val x = inputBuffer.float
                        if (x.isFinite()) x.coerceIn(-4f, 4f) else 0f
                    } else inputBuffer.short / 32768f
                    if (cfg.norm) {
                        val mag = abs(raw)
                        if (mag > winPeak) winPeak = mag
                        if (mag > 0.005f) {
                            winRmsAccum += (raw * raw).toDouble()
                            winSamples++
                        }
                    }
                    val gain = currentHeadroom * smoothedGain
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
                    // Limit only the transient. Never rewrite the frame gain inside a channel.
                    val amplified = (if (useScene) scene.sample(ch, v) else v) * gain
                    val processed = if (cfg.norm && abs(amplified) > targetPeak) {
                        val excess = abs(amplified) - targetPeak
                        val peak = targetPeak + 0.07f * excess / (0.07f + excess)
                        if (amplified < 0f) -peak else peak
                    } else limit(amplified)
                    val blend = if (useScene) maxOf(wet, scene.blend) else wet
                    val sample = raw + blend * (processed - raw)
                    if (floating) out.putFloat(sample.coerceIn(-1f, 1f))
                    else out.putShort((sample * 32768f).toInt().coerceIn(-32768, 32767).toShort())
                }
                if (cfg.norm && ++block >= period) {
                    block = 0
                    if (winSamples >= sampleRate * channelCount / 16L) {
                        val winRms = sqrt(winRmsAccum / winSamples).toFloat()
                        if (winRms > trackMaxRms) trackMaxRms = winRms
                        if (winPeak > trackMaxPeak) trackMaxPeak = winPeak
                        if (trackMaxRms > 0.02f && trackMaxPeak > 0.02f) {
                            val rmsGoal = targetMaxRms / trackMaxRms
                            val peakGoal = targetPeak / trackMaxPeak
                            measuredBlocks++
                            val measured = minOf(rmsGoal, peakGoal).coerceIn(0.355f, 1.58f)
                            // Never boost on the first quiet windows or undo a known loud section.
                            goal = when {
                                measuredBlocks < 4 -> minOf(goal, measured)
                                track.gain < 1f && track.remembered -> minOf(track.gain, measured)
                                else -> measured
                            }
                            val key = track.key
                            if (key != null && measuredBlocks - lastSavedBlock >= 16 &&
                                (lastSavedBlock == 0 || goal < lastSavedGain * .90f)) {
                                lastSavedBlock = measuredBlocks
                                lastSavedGain = goal
                                saveMeasuredGain(key, goal)
                            }
                        }
                    }
                    winRmsAccum = 0.0
                    winSamples = 0L
                    winPeak = 0f
                }
            }
            while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        }

        private fun resetMeter() {
            winRmsAccum = 0.0
            winSamples = 0L
            winPeak = 0f
            trackMaxRms = 0f
            trackMaxPeak = 0f
            measuredBlocks = 0
            lastSavedBlock = 0
            block = 0
            goal = activeTrack.gain
        }

        private fun approach(value: Float, target: Float, rate: Float): Float {
            val delta = target - value
            return if (abs(delta) < 0.001f) target else value + delta * rate
        }
    }
}
