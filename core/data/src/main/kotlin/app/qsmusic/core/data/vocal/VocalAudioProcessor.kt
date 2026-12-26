package app.qsmusic.core.data.vocal

import app.qsmusic.core.data.player.StemScenes
import app.qsmusic.core.data.player.SceneControls
import androidx.media3.common.util.UnstableApi
import app.qsmusic.core.data.player.AudioEffectsEngine
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Mid/side fallback shared by Media3 and Soloist when the separator is unavailable.
 * PCM with an active AI model is already mixed by VocalStream.
 */
@UnstableApi
object VocalAudioEngine {
    @Volatile internal var externalHost: VocalSinkHost? = null
    @Volatile var enabled: Boolean = false
        private set
    @Volatile var vocalLevel: Float = 0f
        private set
    @Volatile var accompanimentLevel: Float = 1f
        private set

    fun createExternalSession(): VocalExternalSession = VocalExternalSession()

    fun configure(isEnabled: Boolean, vocal: Float, accompaniment: Float = 1f) {
        enabled = isEnabled
        vocalLevel = vocal.coerceIn(VOCAL_LEVEL_MIN, VOCAL_LEVEL_MAX)
        accompanimentLevel = accompaniment.coerceIn(VOCAL_LEVEL_MIN, VOCAL_LEVEL_MAX)
    }

    class PcmProcessor(@Suppress("UNUSED_PARAMETER") useAiStore: Boolean = false) {
        private var sampleRate = 44100
        private var channelCount = 2

        private var effects = StemScenes(44100, 2)
        private var lastTrack: String? = null
        private var smoothedVocal = 1f
        private var smoothedAcc = 1f
        private var rampStep = 1f / (44100f * 0.08f)

        // 2nd-order Butterworth Low-pass (180 Hz) & High-pass (5200 Hz) on Mid channel
        private var lpB0 = 0f; private var lpB1 = 0f; private var lpB2 = 0f; private var lpA1 = 0f; private var lpA2 = 0f
        private var hpB0 = 0f; private var hpB1 = 0f; private var hpB2 = 0f; private var hpA1 = 0f; private var hpA2 = 0f
        private var lpZ1 = 0f; private var lpZ2 = 0f
        private var hpZ1 = 0f; private var hpZ2 = 0f

        private var alias: ByteBuffer? = null
        private var original: ByteBuffer? = null

        fun configure(rate: Int, channels: Int) {
            sampleRate = rate.coerceAtLeast(8000)
            channelCount = channels.coerceIn(1, 8)
            effects = StemScenes(sampleRate, channelCount)
            rampStep = 1f / (sampleRate * 0.08f)
            computeCrossover(sampleRate.toDouble())
            resetFilters()
        }

        fun flush(@Suppress("UNUSED_PARAMETER") positionOffsetUs: Long = 0L) {
            resetFilters()
            smoothedVocal = if (enabled) vocalLevel else 1f
            smoothedAcc = if (enabled) accompanimentLevel else 1f
        }

        private fun resetFilters() {
            effects.reset()
            lpZ1 = 0f; lpZ2 = 0f; hpZ1 = 0f; hpZ2 = 0f
        }

        private fun computeCrossover(fs: Double) {
            val q = 0.70710678
            val wLp = 2.0 * PI * 180.0.coerceAtMost(fs * 0.4) / fs
            val cLp = cos(wLp); val sLp = sin(wLp); val aLp = sLp / (2.0 * q)
            val nLp = 1.0 + aLp
            lpB0 = ((1.0 - cLp) / 2.0 / nLp).toFloat()
            lpB1 = ((1.0 - cLp) / nLp).toFloat()
            lpB2 = lpB0
            lpA1 = (-2.0 * cLp / nLp).toFloat()
            lpA2 = ((1.0 - aLp) / nLp).toFloat()

            val wHp = 2.0 * PI * 5200.0.coerceAtMost(fs * 0.42) / fs
            val cHp = cos(wHp); val sHp = sin(wHp); val aHp = sHp / (2.0 * q)
            val nHp = 1.0 + aHp
            hpB0 = ((1.0 + cHp) / 2.0 / nHp).toFloat()
            hpB1 = (-(1.0 + cHp) / nHp).toFloat()
            hpB2 = hpB0
            hpA1 = (-2.0 * cHp / nHp).toFloat()
            hpA2 = ((1.0 - aHp) / nHp).toFloat()
        }

        fun inPlace(buffer: ByteBuffer, floating: Boolean) {
            if (original !== buffer) {
                original = buffer
                alias = buffer.duplicate().order(buffer.order())
            }
            val src = checkNotNull(alias)
            src.clear()
            src.limit(buffer.limit())
            src.position(buffer.position())
            val start = buffer.position()
            process(src, buffer, floating)
            buffer.position(start)
        }

        fun process(input: ByteBuffer, output: ByteBuffer, floating: Boolean) {
            val bytesPerSample = if (floating) 4 else 2
            val frameBytes = channelCount * bytesPerSample
            val frames = input.remaining() / frameBytes
            val targetVoc = if (enabled) vocalLevel else 1f
            val targetAcc = if (enabled) accompanimentLevel else 1f

            val track = SceneControls.trackKey
            if (lastTrack != track) {
                resetFilters()
                lastTrack = track
            }
            val useStems = enabled && channelCount == 2 && effects.prepare(SceneControls.scenes)
            if (!enabled) effects.reset()
            if (!useStems && abs(targetVoc - 1f) < 1e-4f && abs(targetAcc - 1f) < 1e-4f &&
                abs(smoothedVocal - 1f) < 1e-4f && abs(smoothedAcc - 1f) < 1e-4f
            ) {
                output.put(input)
                return
            }

            for (f in 0 until frames) {
                val dv = targetVoc - smoothedVocal
                smoothedVocal = if (abs(dv) <= rampStep) targetVoc else smoothedVocal + if (dv > 0f) rampStep else -rampStep
                val da = targetAcc - smoothedAcc
                smoothedAcc = if (abs(da) <= rampStep) targetAcc else smoothedAcc + if (da > 0f) rampStep else -rampStep

                if (channelCount == 2) {
                    val l = if (floating) input.float else input.short * (1f / 32768f)
                    val r = if (floating) input.float else input.short * (1f / 32768f)

                    val mid = 0.5f * (l + r)
                    val bass = lpB0 * mid + lpZ1
                    lpZ1 = lpB1 * mid - lpA1 * bass + lpZ2
                    lpZ2 = lpB2 * mid - lpA2 * bass
                    val air = hpB0 * mid + hpZ1
                    hpZ1 = hpB1 * mid - hpA1 * air + hpZ2
                    hpZ2 = hpB2 * mid - hpA2 * air
                    val dspVocal = (mid - bass - air * 0.85f) * 0.92f

                    val diff = smoothedVocal - smoothedAcc
                    val outL = AudioEffectsEngine.limit(if (useStems) effects.mix(0, l, dspVocal, smoothedVocal, smoothedAcc) else smoothedAcc * l + diff * dspVocal)
                    val outR = AudioEffectsEngine.limit(if (useStems) effects.mix(1, r, dspVocal, smoothedVocal, smoothedAcc) else smoothedAcc * r + diff * dspVocal)

                    if (floating) {
                        output.putFloat(outL); output.putFloat(outR)
                    } else {
                        output.putShort((outL * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                        output.putShort((outR * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                    }
                } else {
                    for (ch in 0 until channelCount) {
                        val s = if (floating) input.float else input.short * (1f / 32768f)
                        val out = AudioEffectsEngine.limit(s * smoothedAcc)
                        if (floating) output.putFloat(out)
                        else output.putShort((out * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                    }
                }
            }
        }
    }
}
