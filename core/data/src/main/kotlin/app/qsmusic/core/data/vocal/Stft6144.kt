package app.qsmusic.core.data.vocal

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-performance pure-Kotlin Mixed-Radix STFT / iSTFT for UVR MDX-Net (`N_FFT = 6144 = 3 * 2048`,
 * `HOP = 1024`, periodic Hann window, `center = true`, `DIM_F = 2048`, `DIM_T = 256`).
 *
 * Precomputes all twiddle factors and window weights once; reusable per-thread scratch buffers keep
 * per-chunk allocations near zero.
 */
internal class Stft6144 {
    companion object {
        const val N_FFT = 6144
        const val M = 2048 // N_FFT / 3
        const val HALF = N_FFT / 2 // 3072
        const val HOP = 1024
        const val DIM_F = 2048
        const val DIM_T = 256
        const val CHUNK_SAMPLES = HOP * (DIM_T - 1) // 261,120 (~5.92s at 44.1 kHz)
        const val TRIM = HALF // 3072 samples trimmed from each side of a chunk
        const val USABLE_SAMPLES = CHUNK_SAMPLES - 2 * TRIM // 254,976 (~5.78s at 44.1 kHz)

        private val SQRT3_HALF = (sqrt(3.0) / 2.0).toFloat()

        // Bit-reversal table for M = 2048 (11 bits)
        private val bitRev = IntArray(M).also { table ->
            for (i in 0 until M) {
                var x = i
                var r = 0
                for (b in 0 until 11) {
                    r = (r shl 1) or (x and 1)
                    x = x ushr 1
                }
                table[i] = r
            }
        }

        // Radix-2 twiddle tables for M = 2048
        private val r2Cos = FloatArray(M / 2) { k -> cos(-2.0 * PI * k / M).toFloat() }
        private val r2Sin = FloatArray(M / 2) { k -> sin(-2.0 * PI * k / M).toFloat() }

        // Radix-3 outer twiddle factors W_N^k and W_N^(2k) for k = 0..2047
        private val w1Cos = FloatArray(M) { k -> cos(-2.0 * PI * k / N_FFT).toFloat() }
        private val w1Sin = FloatArray(M) { k -> sin(-2.0 * PI * k / N_FFT).toFloat() }
        private val w2Cos = FloatArray(M) { k -> cos(-4.0 * PI * k / N_FFT).toFloat() }
        private val w2Sin = FloatArray(M) { k -> sin(-4.0 * PI * k / N_FFT).toFloat() }

        // Periodic Hann window (matches PyTorch torch.hann_window(6144, periodic=True))
        private val hann = FloatArray(N_FFT) { n ->
            (0.5 * (1.0 - cos(2.0 * PI * n / N_FFT))).toFloat()
        }
        private val hannSq = FloatArray(N_FFT) { n -> hann[n] * hann[n] }
    }

    // Scratch arrays for 3 sub-FFTs of size M = 2048
    private val r0 = FloatArray(M)
    private val i0 = FloatArray(M)
    private val r1 = FloatArray(M)
    private val i1 = FloatArray(M)
    private val r2 = FloatArray(M)
    private val i2 = FloatArray(M)

    // Scratch arrays for full 6144-point complex spectrum / frame
    private val fullRe = FloatArray(N_FFT)
    private val fullIm = FloatArray(N_FFT)
    private val accum = FloatArray(CHUNK_SAMPLES + N_FFT)
    private val norm = FloatArray(CHUNK_SAMPLES + N_FFT).also { weights ->
        for (t in 0 until DIM_T) {
            val start = t * HOP
            for (n in 0 until N_FFT) weights[start + n] += hannSq[n]
        }
    }

    private fun fft2048(re: FloatArray, im: FloatArray) {
        for (i in 0 until M) {
            val j = bitRev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= M) {
            val halfLen = len ushr 1
            val step = M / len
            var start = 0
            while (start < M) {
                var tw = 0
                for (k in 0 until halfLen) {
                    val c = r2Cos[tw]
                    val s = r2Sin[tw]
                    tw += step
                    val uIdx = start + k
                    val vIdx = uIdx + halfLen
                    val vr = re[vIdx] * c - im[vIdx] * s
                    val vi = re[vIdx] * s + im[vIdx] * c
                    re[vIdx] = re[uIdx] - vr
                    im[vIdx] = im[uIdx] - vi
                    re[uIdx] = re[uIdx] + vr
                    im[uIdx] = im[uIdx] + vi
                }
                start += len
            }
            len = len shl 1
        }
    }

    /** Forward 6144-point complex FFT on [fullRe], [fullIm] in-place. */
    internal fun fft6144(re: FloatArray, im: FloatArray) {
        var m = 0
        var idx = 0
        while (m < M) {
            r0[m] = re[idx]; i0[m] = im[idx]
            r1[m] = re[idx + 1]; i1[m] = im[idx + 1]
            r2[m] = re[idx + 2]; i2[m] = im[idx + 2]
            m++
            idx += 3
        }
        fft2048(r0, i0)
        fft2048(r1, i1)
        fft2048(r2, i2)

        for (k in 0 until M) {
            val ar = r0[k]
            val ai = i0[k]

            val c1 = w1Cos[k]; val s1 = w1Sin[k]
            val br = r1[k] * c1 - i1[k] * s1
            val bi = r1[k] * s1 + i1[k] * c1

            val c2 = w2Cos[k]; val s2 = w2Sin[k]
            val cr = r2[k] * c2 - i2[k] * s2
            val ci = r2[k] * s2 + i2[k] * c2

            val sumR = br + cr
            val sumI = bi + ci
            val diffR = br - cr
            val diffI = bi - ci

            re[k] = ar + sumR
            im[k] = ai + sumI

            val midR = ar - 0.5f * sumR
            val midI = ai - 0.5f * sumI
            // w = -0.5 - j*sqrt(3)/2, w^2 = -0.5 + j*sqrt(3)/2
            val rotR = SQRT3_HALF * diffI
            val rotI = -SQRT3_HALF * diffR

            re[k + M] = midR + rotR
            im[k + M] = midI + rotI
            re[k + 2 * M] = midR - rotR
            im[k + 2 * M] = midI - rotI
        }
    }

    /** Inverse 6144-point complex FFT on [re], [im] in-place. */
    internal fun ifft6144(re: FloatArray, im: FloatArray) {
        for (i in 0 until N_FFT) im[i] = -im[i]
        fft6144(re, im)
        val inv = 1f / N_FFT
        for (i in 0 until N_FFT) {
            re[i] *= inv
            im[i] = -im[i] * inv
        }
    }

    private fun reflectIndex(idx: Int, len: Int): Int {
        if (idx in 0 until len) return idx
        if (len <= 1) return 0
        var i = idx
        while (i < 0 || i >= len) {
            if (i < 0) i = -i
            if (i >= len) i = 2 * len - 2 - i
        }
        return i
    }

    /**
     * Computes center-padded STFT of one channel [signal] (length [CHUNK_SAMPLES]) and writes
     * bins `0 until DIM_F` across `DIM_T` frames into [dest] at channel offsets [reOffset], [imOffset]
     * in layout `[f * DIM_T + t]`.
     */
    fun forwardToTensor(signal: FloatArray, dest: FloatArray, reOffset: Int, imOffset: Int) {
        val len = signal.size
        for (t in 0 until DIM_T) {
            val base = t * HOP - HALF
            for (n in 0 until N_FFT) {
                val sIdx = base + n
                val sample = if (sIdx in 0 until len) signal[sIdx] else signal[reflectIndex(sIdx, len)]
                fullRe[n] = sample * hann[n]
                fullIm[n] = 0f
            }
            fft6144(fullRe, fullIm)
            var f = 0
            while (f < DIM_F) {
                val pos = f * DIM_T + t
                dest[reOffset + pos] = fullRe[f]
                dest[imOffset + pos] = fullIm[f]
                f++
            }
        }
    }

    /**
     * Reconstructs one channel of length [CHUNK_SAMPLES] via center-trimmed iSTFT from tensor
     * [src] at channel offsets [reOffset], [imOffset] (`[f * DIM_T + t]`, `0 until DIM_F`).
     */
    fun inverseFromTensor(src: FloatArray, reOffset: Int, imOffset: Int, out: FloatArray) {
        accum.fill(0f)
        for (t in 0 until DIM_T) {
            fullRe[0] = src[reOffset + t]
            fullIm[0] = 0f
            for (f in 1 until DIM_F) {
                val pos = f * DIM_T + t
                val r = src[reOffset + pos]
                val im = src[imOffset + pos]
                fullRe[f] = r
                fullIm[f] = im
                fullRe[N_FFT - f] = r
                fullIm[N_FFT - f] = -im
            }
            for (f in DIM_F..HALF) {
                fullRe[f] = 0f
                fullIm[f] = 0f
                if (f < HALF) {
                    fullRe[N_FFT - f] = 0f
                    fullIm[N_FFT - f] = 0f
                }
            }
            ifft6144(fullRe, fullIm)
            val start = t * HOP
            for (n in 0 until N_FFT) {
                accum[start + n] += fullRe[n] * hann[n]
            }
        }
        val limit = minOf(out.size, CHUNK_SAMPLES)
        for (i in 0 until limit) {
            val d = norm[i + HALF]
            out[i] = if (d > 1e-8f) accum[i + HALF] / d else 0f
        }
    }
}
