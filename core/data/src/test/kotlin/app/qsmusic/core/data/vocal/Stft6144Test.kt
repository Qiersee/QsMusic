package app.qsmusic.core.data.vocal

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class Stft6144Test {
    @Test fun reusedInverseScratchCannotLeakAudioIntoNextChannel() {
        val stft = Stft6144()
        val plane = Stft6144.DIM_T * Stft6144.DIM_F
        val data = FloatArray(2 * plane)
        val out = FloatArray(Stft6144.CHUNK_SAMPLES)
        data[42] = 1f
        stft.inverseFromTensor(data, 0, plane, out)
        assertTrue(out.any { it != 0f })
        data.fill(0f)
        stft.inverseFromTensor(data, 0, plane, out)
        assertTrue(out.all { it == 0f })
    }

    @Test
    fun mixedRadixFftInverseRoundTrip() {
        val stft = Stft6144()
        val re = FloatArray(Stft6144.N_FFT) { i ->
            (0.6 * sin(2.0 * PI * 440.0 * i / 44100.0) + 0.3 * sin(2.0 * PI * 1760.0 * i / 44100.0)).toFloat()
        }
        val orig = re.copyOf()
        val im = FloatArray(Stft6144.N_FFT)
        stft.fft6144(re, im)
        stft.ifft6144(re, im)

        var maxErr = 0f
        for (i in orig.indices) {
            maxErr = maxOf(maxErr, abs(re[i] - orig[i]), abs(im[i]))
        }
        assertTrue("Expected max FFT roundtrip error < 1e-4, got $maxErr", maxErr < 1e-4f)
    }

    @Test
    fun stftIstftPreservesBandLimitedAudioInTrimmedInterior() {
        val stft = Stft6144()
        val input = FloatArray(Stft6144.CHUNK_SAMPLES) { i ->
            // Band-limited mix well within DIM_F (0..14.7 kHz): 220 Hz + 880 Hz + 3520 Hz
            (0.45 * sin(2.0 * PI * 220.0 * i / 44100.0) +
                0.35 * sin(2.0 * PI * 880.0 * i / 44100.0) +
                0.20 * sin(2.0 * PI * 3520.0 * i / 44100.0)).toFloat()
        }
        val plane = Stft6144.DIM_F * Stft6144.DIM_T
        val tensor = FloatArray(2 * plane)
        stft.forwardToTensor(input, tensor, reOffset = 0, imOffset = plane)
        val reconstructed = FloatArray(Stft6144.CHUNK_SAMPLES)
        stft.inverseFromTensor(tensor, reOffset = 0, imOffset = plane, out = reconstructed)

        var sqErr = 0.0
        val start = Stft6144.TRIM
        val end = Stft6144.CHUNK_SAMPLES - Stft6144.TRIM
        for (i in start until end) {
            val d = (reconstructed[i] - input[i]).toDouble()
            sqErr += d * d
        }
        val rmsErr = sqrt(sqErr / (end - start))
        assertTrue("Expected STFT/iSTFT RMS error < 1e-3, got $rmsErr", rmsErr < 1e-3)
    }
}
