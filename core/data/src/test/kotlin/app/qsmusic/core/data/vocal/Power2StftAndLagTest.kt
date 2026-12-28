package app.qsmusic.core.data.vocal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class Power2StftAndLagTest {
    @Test fun partialStripeAndRepeatedCallsRespectChannelAndBufferBoundaries() {
        val g = StftGeometry(44100, 256, 64, 128, 39)
        val stft = Power2Stft(g)
        val n = g.windowSamples
        val pcm = FloatArray(n * 2) { i -> if (i % 2 == 0) .25f else 0f }
        val buf = java.nio.FloatBuffer.allocate(4 * g.planeSize + 1)
        buf.put(buf.capacity() - 1, -77f)
        repeat(2) {
            val gain = stft.analyzeInterleaved(pcm, n, buf)
            assertEquals(0, buf.position())
            val out = FloatArray(n * 2)
            stft.synthesizeInterleaved(buf, gain, out)
            assertEquals(4 * g.planeSize, buf.position())
            assertEquals(-77f, buf.get(4 * g.planeSize), 0f)
            for (i in out.indices) assertEquals(pcm[i], out[i], 1e-5f)
            pcm.fill(0f)
        }
    }

    @Test fun inPlacePcmAndReusedTensorPreserveBothChannels() {
        for (model in NvsLayout.entries) for (rate in listOf(44100, 48000)) {
            val g = model.at(rate)
            val fft = Power2Stft(g)
            val valid = g.windowSamples - 17
            val pcm = FloatArray(g.windowSamples * 2) { i ->
                if (i < valid * 2) ((i * 733L % 65537) - 32768) / 65536f else 0f
            }
            val tensor = ByteBuffer.allocateDirect(4 * g.planeSize * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val gain = fft.analyzeInterleaved(pcm, valid, tensor)
            val expected = FloatArray(pcm.size)
            fft.synthesizeInterleaved(tensor, gain, expected)
            val nextGain = fft.analyzeInterleaved(pcm, valid, tensor)
            fft.synthesizeInterleaved(tensor, nextGain, pcm)
            assertTrue(expected.contentEquals(pcm))
        }
    }

    private fun verifyStftRoundtrip(geometry: StftGeometry) {
        val stft = Power2Stft(geometry)
        val n = geometry.windowSamples
        val fs = geometry.sampleRate.toDouble()
        val left = FloatArray(n) { i ->
            (0.45 * sin(2.0 * PI * 440.0 * i / fs) + 0.25 * sin(2.0 * PI * 2700.0 * i / fs)).toFloat()
        }
        val right = FloatArray(n) { i ->
            (0.35 * sin(2.0 * PI * 880.0 * i / fs) + 0.20 * sin(2.0 * PI * 5100.0 * i / fs)).toFloat()
        }

        val buf = ByteBuffer.allocateDirect(4 * geometry.planeSize * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val gain = stft.forwardStereo(left, right, buf)

        val recL = FloatArray(n)
        val recR = FloatArray(n)
        stft.inverseStereo(buf, gain, recL, recR)

        var errSq = 0.0
        var count = 0
        val margin = geometry.fftSize
        for (i in margin until (n - margin)) {
            val dL = (recL[i] - left[i]).toDouble()
            val dR = (recR[i] - right[i]).toDouble()
            errSq += dL * dL + dR * dR
            count += 2
        }
        val rmse = sqrt(errSq / count)
        assertTrue("STFT roundtrip RMSE too high for ${geometry.fftSize}@${geometry.sampleRate}: $rmse", rmse < 1e-4)
    }

    @Test
    fun standard44kAnd48kNativeRoundtripsAreExact() {
        verifyStftRoundtrip(NvsLayout.Standard.at(44_100))
        verifyStftRoundtrip(NvsLayout.Standard.at(48_000))
    }

    @Test
    fun ultra44kAnd48kNativeRoundtripsAreExact() {
        verifyStftRoundtrip(NvsLayout.Ultra.at(44_100))
        verifyStftRoundtrip(NvsLayout.Ultra.at(48_000))
    }

    @Test
    fun streamAssemblerCrossfadesAdjacentWindowsSeamlessly() {
        val win = 1000
        val hop = 880
        val asm = VocalStreamAssembler(win, hop, origin = 0L)
        val emitted = ArrayList<Float>()

        val step1 = asm.next(2000L, ended = false) as VocalStreamAssembler.Step.Run
        assertEquals(0L, step1.start)
        val w1 = FloatArray(win * 2) { 0.5f }
        asm.stitch(w1, step1) { data, off, count ->
            for (i in off * 2 until (off + count) * 2) emitted.add(data[i])
        }
        assertEquals(hop * 2, emitted.size)

        val step2 = asm.next(2000L, ended = true) as VocalStreamAssembler.Step.Run
        assertEquals(hop.toLong(), step2.start)
        val w2 = FloatArray(win * 2) { 0.5f }
        asm.stitch(w2, step2) { data, off, count ->
            for (i in off * 2 until (off + count) * 2) emitted.add(data[i])
        }
        // Constant 0.5f across seam must remain strictly 0.5f with zero dip or jump
        assertTrue(emitted.all { kotlin.math.abs(it - 0.5f) < 1e-5f })
    }
}
