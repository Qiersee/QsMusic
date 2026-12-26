package app.qsmusic.core.data.alignment.neri

import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin 80-band log-mel spectrogram extractor matching `cwuom/neri-lyric-alignment` v3:
 * - 16 kHz mono input
 * - 512-point FFT, 400-sample periodic Hann window centered inside 512, hop 160 (100 fps)
 * - Leading silence of 280 samples (first stored frame corresponds to index -1)
 * - 80 triangular mel bands spanning 30 Hz..7800 Hz
 * - Global RMS normalization (`target = 0.1`) and log compression `(max(logP, log(1e-6)) + 4) / 4`
 * - 20 s windows (`2000` mel frames = `200` left context + `1600` core + `200` right context)
 */
internal class NeriMelRecorder(audio16k: FloatArray) {
    companion object {
        const val SAMPLE_RATE = 16_000
        const val FFT_SIZE = 512
        const val WINDOW_SIZE = 400
        const val HOP_SIZE = 160
        const val MEL_BANDS = 80
        const val WINDOW_MEL_FRAMES = 2_000
        const val CORE_MEL_FRAMES = 1_600
        const val CONTEXT_MEL_FRAMES = 200
        const val SCORE_FRAMES_PER_WINDOW = 1_000
        const val CORE_SCORE_FRAMES = 800
        const val CONTEXT_SCORE_FRAMES = 100
        const val SCORE_FPS = 50

        private const val LOWEST_HZ = 30.0
        private const val HIGHEST_HZ = 7800.0
        private const val TARGET_RMS = 0.1
        private const val RMS_FLOOR = 1e-6
        private const val POWER_FLOOR = 1e-6f
        private const val LOWEST_LOG_POWER = -40.0f
        private const val LOG_POWER_STEP = 1.0f / 1024f
        private const val FIRST_FRAME = -1
        private const val LEADING_SILENCE = 280
        private const val PAD_LEFT = (FFT_SIZE - WINDOW_SIZE) / 2 // 56

        private fun melOf(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)

        private val hann = FloatArray(WINDOW_SIZE) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / WINDOW_SIZE)).toFloat()
        }

        private class MelBand(val firstBin: Int, val firstWeight: Int, val count: Int)

        private val bands: Array<MelBand>
        private val weights: FloatArray

        // Precomputed 512-pt Radix-2 FFT tables
        private val bitRev = IntArray(FFT_SIZE)
        private val twCos = FloatArray(FFT_SIZE / 2)
        private val twSin = FloatArray(FFT_SIZE / 2)

        init {
            val low = melOf(LOWEST_HZ)
            val step = (melOf(HIGHEST_HZ) - low) / (MEL_BANDS + 1)
            val wList = ArrayList<Float>(512)
            bands = Array(MEL_BANDS) { band ->
                val left = low + step * band
                val firstW = wList.size
                var firstBin = 0
                var count = 0
                for (bin in 0..(FFT_SIZE / 2)) {
                    val pos = (melOf(bin.toDouble() * SAMPLE_RATE / FFT_SIZE) - left) / step
                    val w = min(pos, 2.0 - pos)
                    if (w <= 0.0) continue
                    if (count == 0) firstBin = bin
                    wList.add(w.toFloat())
                    count++
                }
                MelBand(firstBin, firstW, count)
            }
            weights = FloatArray(wList.size) { wList[it] }

            val bits = 9 // 2^9 = 512
            for (i in 0 until FFT_SIZE) {
                var rev = 0
                var v = i
                for (b in 0 until bits) {
                    rev = (rev shl 1) or (v and 1)
                    v = v ushr 1
                }
                bitRev[i] = rev
            }
            for (k in 0 until FFT_SIZE / 2) {
                val angle = -2.0 * PI * k / FFT_SIZE
                twCos[k] = cos(angle).toFloat()
                twSin[k] = sin(angle).toFloat()
            }
        }

        private fun packPower(power: Float): Short {
            val logP = if (power > 0f) ln(power) else LOWEST_LOG_POWER
            val steps = ((logP - LOWEST_LOG_POWER) / LOG_POWER_STEP + 0.5f).toInt().coerceIn(0, 65535)
            return steps.toShort()
        }
    }

    val sampleCount: Int = audio16k.size
    val windowCount: Int = if (sampleCount == 0) 0 else ((sampleCount.toLong() + CORE_MEL_FRAMES * HOP_SIZE - 1L) / (CORE_MEL_FRAMES * HOP_SIZE)).toInt()
    val totalScoreFrames: Int = if (sampleCount == 0) 0 else ((sampleCount.toLong() * SCORE_FPS + SAMPLE_RATE - 1L) / SAMPLE_RATE).toInt().coerceAtLeast(1)

    private val frameCount: Int
    private val packedMel: ShortArray
    private val lowestShifted: Float
    private val logFloor: Float = ln(POWER_FLOOR)

    init {
        var energy = 0.0
        for (i in audio16k.indices) {
            val s = audio16k[i]
            if (s.isFinite()) energy += s.toDouble() * s.toDouble()
        }
        val rms = sqrt(energy / sampleCount.coerceAtLeast(1).toDouble())
        val gain = TARGET_RMS / (rms + RMS_FLOOR)
        lowestShifted = (LOWEST_LOG_POWER + 2.0 * ln(gain)).toFloat()

        // Total padded samples: LEADING_SILENCE + audio16k + trailing silence (WINDOW_SIZE + HOP_SIZE)
        val totalLen = LEADING_SILENCE + sampleCount + WINDOW_SIZE + HOP_SIZE
        frameCount = if (totalLen >= WINDOW_SIZE) (totalLen - WINDOW_SIZE) / HOP_SIZE + 1 else 0
        packedMel = ShortArray(frameCount * MEL_BANDS)

        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)
        val power = FloatArray(FFT_SIZE / 2 + 1)

        for (f in 0 until frameCount) {
            val start = f * HOP_SIZE - LEADING_SILENCE
            re.fill(0f)
            im.fill(0f)
            for (i in 0 until WINDOW_SIZE) {
                val idx = start + i
                val s = if (idx in 0 until sampleCount) {
                    val v = audio16k[idx]
                    if (v.isFinite()) v else 0f
                } else 0f
                re[PAD_LEFT + i] = s * hann[i]
            }
            fft512(re, im)
            for (bin in 0..(FFT_SIZE / 2)) {
                power[bin] = re[bin] * re[bin] + im[bin] * im[bin]
            }
            val base = f * MEL_BANDS
            for (band in 0 until MEL_BANDS) {
                val shape = bands[band]
                var sum = 0f
                var bi = shape.firstBin
                var wi = shape.firstWeight
                for (k in 0 until shape.count) {
                    sum += power[bi++] * weights[wi++]
                }
                packedMel[base + band] = packPower(sum)
            }
        }
    }

    /** Writes `[MEL_BANDS, WINDOW_MEL_FRAMES]` floats for [windowIndex] into [out]. */
    fun writeWindow(windowIndex: Int, out: FloatBuffer) {
        out.clear()
        val floorVal = (logFloor + 4.0f) * 0.25f
        val first = windowIndex * CORE_MEL_FRAMES - CONTEXT_MEL_FRAMES
        val tmp = FloatArray(MEL_BANDS * WINDOW_MEL_FRAMES)
        for (t in 0 until WINDOW_MEL_FRAMES) {
            val stored = first + t - FIRST_FRAME
            if (stored < 0 || stored >= frameCount) {
                for (band in 0 until MEL_BANDS) {
                    tmp[band * WINDOW_MEL_FRAMES + t] = floorVal
                }
            } else {
                val base = stored * MEL_BANDS
                for (band in 0 until MEL_BANDS) {
                    val u = packedMel[base + band].toInt() and 0xFFFF
                    val logP = lowestShifted + LOG_POWER_STEP * u
                    tmp[band * WINDOW_MEL_FRAMES + t] = (maxOf(logP, logFloor) + 4.0f) * 0.25f
                }
            }
        }
        out.put(tmp)
        out.rewind()
    }

    private fun fft512(re: FloatArray, im: FloatArray) {
        for (i in 0 until FFT_SIZE) {
            val j = bitRev[i]
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= FFT_SIZE) {
            val half = len ushr 1
            val step = FFT_SIZE / len
            var i = 0
            while (i < FFT_SIZE) {
                var tw = 0
                for (j in 0 until half) {
                    val uR = re[i + j]; val uI = im[i + j]
                    val wr = twCos[tw]; val wi = twSin[tw]
                    val vR = re[i + j + half] * wr - im[i + j + half] * wi
                    val vI = re[i + j + half] * wi + im[i + j + half] * wr
                    re[i + j] = uR + vR; im[i + j] = uI + vI
                    re[i + j + half] = uR - vR; im[i + j + half] = uI - vI
                    tw += step
                }
                i += len
            }
            len = len shl 1
        }
    }
}
