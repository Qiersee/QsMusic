package app.qsmusic.core.data.vocal

import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Concrete STFT geometry for a given playback sample rate (44.1 kHz or 48 kHz native).
 */
internal data class StftGeometry(
    val sampleRate: Int,
    val fftSize: Int,
    val hopSize: Int,
    val bins: Int,
    val frames: Int,
    val amplitudeScale: Float = 1f,
) {
    val windowSamples: Int get() = (frames - 1) * hopSize
    val planeSize: Int get() = bins * frames
}

/**
 * Model geometry for NeriPlayer NVS v4 ExecuTorch vocal separation models.
 * Supports BOTH native 44.1 kHz (power-of-2 FFT) and native 48 kHz (`35 * 2^k` mixed-radix FFT)
 * with ZERO resampling phase distortion!
 */
internal enum class NvsLayout(
    val fftSize: Int,
    val hopSize: Int,
    val bins: Int,
    val frames: Int,
    val defaultOverlapPercent: Int,
    val estimatedMemoryMb: Int,
    val labelZh: String,
    val labelEn: String,
) {
    /** `nvs-m-v1.pte` (25.4 MB): fast real-time standard model */
    Standard(
        fftSize = 4096,
        hopSize = 1024,
        bins = 2048,
        frames = 256,
        defaultOverlapPercent = 12,
        estimatedMemoryMb = 120,
        labelZh = "标准版",
        labelEn = "Standard",
    ),

    /** `nvs-p-v5.pte` (104.2 MB): Mel-Band RoFormer Duality Student (10.90 dB Vocal SDR) */
    Ultra(
        fftSize = 2048,
        hopSize = 441,
        bins = 1024,
        frames = 768,
        defaultOverlapPercent = 10,
        estimatedMemoryMb = 290,
        labelZh = "极致版",
        labelEn = "Ultra",
    );

    val windowSamples: Int get() = (frames - 1) * hopSize
    val planeSize: Int get() = bins * frames

    fun at(sampleRate: Int): StftGeometry = when {
        sampleRate == 48_000 && this == Standard -> StftGeometry(
            sampleRate = 48_000,
            fftSize = 4480, // 128 * 35 -> bin spacing within 0.48% of 4096 @ 44.1 kHz
            hopSize = 1115, // (1024 * 48000 / 44100) ≈ 1114.56
            bins = bins,
            frames = frames,
            amplitudeScale = 4096f / 4480f,
        )
        sampleRate == 48_000 && this == Ultra -> StftGeometry(
            sampleRate = 48_000,
            fftSize = 2240, // 64 * 35 -> bin spacing within 0.48% of 2048 @ 44.1 kHz
            hopSize = 480,  // EXACT 10.000 ms frame hop matching 441 @ 44.1 kHz!
            bins = bins,
            frames = frames,
            amplitudeScale = 2048f / 2240f,
        )
        else -> StftGeometry(
            sampleRate = 44_100,
            fftSize = fftSize,
            hopSize = hopSize,
            bins = bins,
            frames = frames,
            amplitudeScale = 1f,
        )
    }
}

/**
 * Pure-Kotlin port of `cwuom/NeriPlayer`'s `RealFft` (`neri_vocalsep_fft.cpp`):
 * - Uses half-size complex FFT for real inputs (2x faster than complex N-point FFT).
 * - Supports both power-of-2 sizes (`2048`, `4096`) and `35 * 2^k` mixed-radix sizes (`2240`, `4480`)
 *   so 48 kHz audio runs natively with zero resampling!
 */
internal class RealMixedRadixFft(val size: Int) {
    private val half = size / 2
    private val mixed = size % 35 == 0
    private val binaryLen: Int
    private val oddCos: FloatArray
    private val oddSin: FloatArray
    private val stageCos: FloatArray
    private val stageSin: FloatArray
    private val postCos = FloatArray(half)
    private val postSin = FloatArray(half)
    private val reversed = IntArray(half)
    private val workRe = FloatArray(half)
    private val workIm = FloatArray(half)

    private val cos5 = Array(2) { q -> FloatArray(2) { p -> cos(2.0 * PI * ((q + 1) * (p + 1) % 5) / 5.0).toFloat() } }
    private val sin5 = Array(2) { q -> FloatArray(2) { p -> sin(2.0 * PI * ((q + 1) * (p + 1) % 5) / 5.0).toFloat() } }
    private val cos7 = Array(3) { q -> FloatArray(3) { p -> cos(2.0 * PI * ((q + 1) * (p + 1) % 7) / 7.0).toFloat() } }
    private val sin7 = Array(3) { q -> FloatArray(3) { p -> sin(2.0 * PI * ((q + 1) * (p + 1) % 7) / 7.0).toFloat() } }

    private val sumReTmp = FloatArray(3)
    private val sumImTmp = FloatArray(3)
    private val diffReTmp = FloatArray(3)
    private val diffImTmp = FloatArray(3)

    init {
        val base = if (mixed) size / 35 else size
        require(size >= 16 && base > 0 && (base and (base - 1)) == 0 && (!mixed || size >= 280)) {
            "Unsupported FFT size $size"
        }

        val oddRadices = if (mixed) intArrayOf(5, 7) else IntArray(0)
        val oCos = ArrayList<Float>()
        val oSin = ArrayList<Float>()
        var bLen = half
        for (radix in oddRadices) {
            val step = bLen / radix
            for (q in 1 until radix) {
                for (n in 0 until step) {
                    val angle = 2.0 * PI * q * n / bLen
                    oCos.add(cos(angle).toFloat())
                    oSin.add((-sin(angle)).toFloat())
                }
            }
            bLen = step
        }
        binaryLen = bLen
        oddCos = FloatArray(oCos.size) { oCos[it] }
        oddSin = FloatArray(oSin.size) { oSin[it] }

        val sCos = ArrayList<Float>()
        val sSin = ArrayList<Float>()
        var len = binaryLen
        while (len >= 8) {
            val pairs = len / 2
            for (j in 0 until pairs) {
                val angle = 2.0 * PI * j / len
                sCos.add(cos(angle).toFloat())
                sSin.add((-sin(angle)).toFloat())
            }
            len = len ushr 1
        }
        stageCos = FloatArray(sCos.size) { sCos[it] }
        stageSin = FloatArray(sSin.size) { sSin[it] }

        for (k in 0 until half) {
            val angle = 2.0 * PI * k / size
            postCos[k] = cos(angle).toFloat()
            postSin[k] = sin(angle).toFloat()
        }

        val bits = Integer.numberOfTrailingZeros(binaryLen)
        for (k in 0 until half) {
            var value = 0
            var rest = k
            var block = half
            for (radix in oddRadices) {
                block /= radix
                value += (rest % radix) * block
                rest /= radix
            }
            for (bit in 0 until bits) {
                if (((rest ushr bit) and 1) != 0) {
                    value += 1 shl (bits - 1 - bit)
                }
            }
            reversed[k] = value
        }
    }

    private fun oddStage(radix: Int, len: Int, tableOff: Int, cMat: Array<FloatArray>, sMat: Array<FloatArray>) {
        val pairs = radix / 2
        val step = len / radix
        val re = workRe
        val im = workIm
        val sumRe = sumReTmp; val sumIm = sumImTmp
        val diffRe = diffReTmp; val diffIm = diffImTmp
        var base = 0
        while (base < half) {
            for (n in 0 until step) {
                val b0 = base + n
                val firstRe = re[b0]
                val firstIm = im[b0]
                var totalRe = firstRe
                var totalIm = firstIm
                for (p in 0 until pairs) {
                    val near = base + n + (p + 1) * step
                    val far = base + n + (radix - 1 - p) * step
                    val sr = re[near] + re[far]
                    val si = im[near] + im[far]
                    sumRe[p] = sr; sumIm[p] = si
                    diffRe[p] = re[near] - re[far]
                    diffIm[p] = im[near] - im[far]
                    totalRe += sr; totalIm += si
                }
                re[b0] = totalRe
                im[b0] = totalIm
                for (q in 0 until pairs) {
                    var evenRe = firstRe
                    var evenIm = firstIm
                    var oddRe = 0f
                    var oddIm = 0f
                    val cq = cMat[q]
                    val sq = sMat[q]
                    for (p in 0 until pairs) {
                        evenRe += cq[p] * sumRe[p]
                        evenIm += cq[p] * sumIm[p]
                        oddRe += sq[p] * diffIm[p]
                        oddIm += sq[p] * diffRe[p]
                    }
                    val low = q * step + n
                    val high = (radix - 2 - q) * step + n
                    val lowRe = evenRe + oddRe
                    val lowIm = evenIm - oddIm
                    val highRe = evenRe - oddRe
                    val highIm = evenIm + oddIm
                    val lc = oddCos[tableOff + low]; val ls = oddSin[tableOff + low]
                    val hc = oddCos[tableOff + high]; val hs = oddSin[tableOff + high]
                    re[base + low + step] = lowRe * lc - lowIm * ls
                    im[base + low + step] = lowRe * ls + lowIm * lc
                    re[base + high + step] = highRe * hc - highIm * hs
                    im[base + high + step] = highRe * hs + highIm * hc
                }
            }
            base += len
        }
    }

    private fun transform() {
        if (binaryLen != half) {
            val second = half / 5
            val secondTable = half - second
            oddStage(5, half, 0, cos5, sin5)
            oddStage(7, second, secondTable, cos7, sin7)
        }
        val re = workRe
        val im = workIm
        var tableOff = 0
        var len = binaryLen
        while (len >= 8) {
            val pairs = len ushr 1
            var base = 0
            while (base < half) {
                val lower = base + pairs
                for (j in 0 until pairs) {
                    val u = base + j
                    val l = lower + j
                    val diffRe = re[u] - re[l]
                    val diffIm = im[u] - im[l]
                    re[u] += re[l]
                    im[u] += im[l]
                    val c = stageCos[tableOff + j]
                    val s = stageSin[tableOff + j]
                    re[l] = diffRe * c - diffIm * s
                    im[l] = diffRe * s + diffIm * c
                }
                base += len
            }
            tableOff += pairs
            len = len ushr 1
        }
        var base = 0
        while (base < half) {
            val evenRe = re[base] + re[base + 2]
            val evenIm = im[base] + im[base + 2]
            val oddRe = re[base + 1] + re[base + 3]
            val oddIm = im[base + 1] + im[base + 3]
            val diffRe = re[base] - re[base + 2]
            val diffIm = im[base] - im[base + 2]
            val turnRe = im[base + 1] - im[base + 3]
            val turnIm = re[base + 3] - re[base + 1]
            re[base] = evenRe + oddRe
            im[base] = evenIm + oddIm
            re[base + 1] = evenRe - oddRe
            im[base + 1] = evenIm - oddIm
            re[base + 2] = diffRe + turnRe
            im[base + 2] = diffIm + turnIm
            re[base + 3] = diffRe - turnRe
            im[base + 3] = diffIm - turnIm
            base += 4
        }
    }

    fun forward(input: FloatArray, outRe: FloatArray, outIm: FloatArray) {
        for (j in 0 until half) {
            workRe[j] = input[2 * j]
            workIm[j] = input[2 * j + 1]
        }
        transform()
        val zeroRe = workRe[0]
        val zeroIm = workIm[0]
        outRe[0] = zeroRe + zeroIm
        outIm[0] = 0f
        outRe[half] = zeroRe - zeroIm
        outIm[half] = 0f
        for (k in 1 until half) {
            val a = reversed[k]
            val b = reversed[half - k]
            val evenRe = 0.5f * (workRe[a] + workRe[b])
            val evenIm = 0.5f * (workIm[a] - workIm[b])
            val diffRe = 0.5f * (workRe[a] - workRe[b])
            val diffIm = 0.5f * (workIm[a] + workIm[b])
            val c = postCos[k]
            val s = postSin[k]
            outRe[k] = evenRe + c * diffIm - s * diffRe
            outIm[k] = evenIm - c * diffRe - s * diffIm
        }
    }

    fun inverse(inRe: FloatArray, inIm: FloatArray, out: FloatArray) {
        workIm[0] = 0.5f * (inRe[0] + inRe[half])
        workRe[0] = 0.5f * (inRe[0] - inRe[half])
        for (k in 1 until half) {
            val mirror = half - k
            val evenRe = 0.5f * (inRe[k] + inRe[mirror])
            val evenIm = 0.5f * (inIm[k] - inIm[mirror])
            val diffRe = 0.5f * (inRe[k] - inRe[mirror])
            val diffIm = 0.5f * (inIm[k] + inIm[mirror])
            val c = postCos[k]
            val s = postSin[k]
            val oddRe = c * diffRe - s * diffIm
            val oddIm = c * diffIm + s * diffRe
            workIm[k] = evenRe - oddIm
            workRe[k] = evenIm + oddRe
        }
        transform()
        val scale = 1f / half.toFloat()
        for (j in 0 until half) {
            val idx = reversed[j]
            out[2 * j] = workIm[idx] * scale
            out[2 * j + 1] = workRe[idx] * scale
        }
    }
}

/**
 * Exact pure-Kotlin port of `cwuom/NeriPlayer`'s `WindowCodec` (`neri_vocalsep_stft.cpp`):
 * - Stereo interleaved `[L0, R0, L1, R1, ...]` input & output
 * - RMS loudness gain computed strictly over `validFrames` (so trailing zero-padded windows don't blow up)
 * - `amplitudeScale = trainedFftSize / activeFftSize` for native 48 kHz compatibility
 * - Reflect padding (`pad = fftSize / 2`) + periodic Hann window + window-squared inverse envelope
 * - Exact NVS v4 tensor plane order `[1, 4, bins, frames]` = `[L_re, R_re, L_im, R_im]`
 */
internal class Power2Stft(val geometry: StftGeometry) {
    constructor(layout: NvsLayout) : this(layout.at(44_100))

    companion object {
        private const val TARGET_RMS = 0.1f
        private const val RMS_FLOOR = 1e-3f
        const val CHANNELS = 2

        fun loudnessGain(stereo: FloatArray, validFrames: Int): Float {
            val count = validFrames * CHANNELS
            if (count <= 0) return TARGET_RMS / RMS_FLOOR
            var sum = 0.0
            for (i in 0 until count) {
                val v = stereo[i].toDouble()
                sum += v * v
            }
            val rms = sqrt(sum / count.toDouble()).toFloat()
            return TARGET_RMS / maxOf(rms, RMS_FLOOR)
        }
    }

    private val n = geometry.fftSize
    private val hop = geometry.hopSize
    private val pad = n / 2
    private val bins = geometry.bins
    private val frames = geometry.frames
    private val winLen = geometry.windowSamples
    private val plane = geometry.planeSize
    private val rowStride = n / 2 + 1

    private val fft = RealMixedRadixFft(n)
    private val hann = FloatArray(n) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / n)).toFloat() }
    private val padded = FloatArray(winLen + n)
    private val frameBuf = FloatArray(n)
    private val specRe = FloatArray(rowStride)
    private val specIm = FloatArray(rowStride)
    private val invEnvelope = FloatArray(winLen)
    // Transpose a stripe at a time. The extra column avoids power-of-two cache strides.
    private val stripe = minOf(frames, 32)
    private val stride = stripe + 1
    private val real = FloatArray(bins * stride)
    private val imaginary = FloatArray(bins * stride)

    init {
        // For each output sample visit the same overlapping Hann windows in time order.
        // The fully covered interior repeats every hop. Retain the exact boundary sums.
        for (i in 0 until winLen) {
            val pos = pad + i
            if (pos >= n - 1 + hop && pos < frames * hop) {
                invEnvelope[i] = invEnvelope[i - hop]
                continue
            }
            val first = ((pos - n + hop) / hop).coerceAtLeast(0)
            val last = minOf(pos / hop, frames - 1)
            var sum = 0.0
            for (t in first..last) {
                val w = hann[pos - t * hop].toDouble()
                sum += w * w
            }
            invEnvelope[i] = (1.0 / sum).toFloat()
        }
    }

    private fun loadPadded(stereo: FloatArray, channel: Int, gain: Float) {
        val p = padded
        for (i in 0 until winLen) {
            p[pad + i] = stereo[i * CHANNELS + channel] * gain
        }
        for (i in 0 until pad) {
            p[i] = p[2 * pad - i]
            p[pad + winLen + i] = p[pad + winLen - 2 - i]
        }
    }

    /**
     * Analyzes stereo interleaved [stereo] (`windowSamples * 2` floats, first [validFrames] real)
     * into direct [dst] (`[1, 4, bins, frames]` = `[L_re, R_re, L_im, R_im]`).
     * Returns the total applied gain (`loudnessGain * amplitudeScale`).
     */
    fun analyzeInterleaved(stereo: FloatArray, validFrames: Int, dst: FloatBuffer): Float {
        val gain = loudnessGain(stereo, validFrames) * geometry.amplitudeScale
        dst.clear()
        for (ch in 0 until CHANNELS) {
            loadPadded(stereo, ch, gain)
            val reOff = ch * plane
            val imOff = (CHANNELS + ch) * plane
            var first = 0
            while (first < frames) {
                val count = minOf(stripe, frames - first)
                for (t in 0 until count) {
                    val srcStart = (first + t) * hop
                    for (i in 0 until n) frameBuf[i] = padded[srcStart + i] * hann[i]
                    fft.forward(frameBuf, specRe, specIm)
                    for (b in 0 until bins) {
                        val idx = b * stride + t
                        real[idx] = specRe[b]
                        imaginary[idx] = specIm[b]
                    }
                }
                for (b in 0 until bins) {
                    val dstIndex = b * frames + first
                    dst.position(reOff + dstIndex)
                    dst.put(real, b * stride, count)
                    dst.position(imOff + dstIndex)
                    dst.put(imaginary, b * stride, count)
                }
                first += count
            }
        }
        dst.rewind()
        return gain
    }

    /**
     * Synthesizes `[1, 4, bins, frames]` (`[L_re, R_re, L_im, R_im]`) back into stereo interleaved
     * [outStereo] (`windowSamples * 2` floats), undoing [gain].
     */
    fun synthesizeInterleaved(src: FloatBuffer, gain: Float, outStereo: FloatArray) {
        src.rewind()
        val scale = 1f / gain
        // The inverse FFT only reads its inputs. Clear unused high bins once after analysis.
        specRe.fill(0f, bins)
        specIm.fill(0f, bins)
        for (ch in 0 until CHANNELS) {
            padded.fill(0f)
            val reOff = ch * plane
            val imOff = (CHANNELS + ch) * plane
            var first = 0
            while (first < frames) {
                val count = minOf(stripe, frames - first)
                for (b in 0 until bins) {
                    val srcIndex = b * frames + first
                    src.position(reOff + srcIndex)
                    src.get(real, b * stride, count)
                    src.position(imOff + srcIndex)
                    src.get(imaginary, b * stride, count)
                }
                for (t in 0 until count) {
                    for (b in 0 until bins) {
                        val idx = b * stride + t
                        specRe[b] = real[idx]
                        specIm[b] = imaginary[idx]
                    }
                    fft.inverse(specRe, specIm, frameBuf)
                    val dstStart = (first + t) * hop
                    for (i in 0 until n) padded[dstStart + i] += frameBuf[i] * hann[i]
                }
                first += count
            }
            for (i in 0 until winLen) {
                outStereo[i * CHANNELS + ch] = padded[pad + i] * invEnvelope[i] * scale
            }
        }
    }

    /** Convenience helper used by unit tests. */
    fun forwardStereo(left: FloatArray, right: FloatArray, dst: FloatBuffer): Float {
        val interleaved = FloatArray(winLen * CHANNELS)
        for (i in 0 until winLen) {
            interleaved[i * 2] = left[i]
            interleaved[i * 2 + 1] = right[i]
        }
        return analyzeInterleaved(interleaved, winLen, dst)
    }

    /** Convenience helper used by unit tests. */
    fun inverseStereo(src: FloatBuffer, gain: Float, outLeft: FloatArray, outRight: FloatArray) {
        val interleaved = FloatArray(winLen * CHANNELS)
        synthesizeInterleaved(src, gain, interleaved)
        for (i in 0 until winLen) {
            outLeft[i] = interleaved[i * 2]
            outRight[i] = interleaved[i * 2 + 1]
        }
    }
}
