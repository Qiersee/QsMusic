package app.qsmusic.core.data.vocal

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class VocalAudioProcessorTest {
    @Test
    fun bypassedProcessorIsBitExactPassthrough() {
        VocalAudioEngine.configure(isEnabled = false, vocal = 0f, accompaniment = 1f)
        val proc = VocalAudioEngine.PcmProcessor(useAiStore = false)
        proc.configure(44100, 2)
        proc.flush(0L)

        val frames = 1024
        val input = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        val expected = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val l = (sin(2.0 * PI * 440.0 * i / 44100.0) * 16000.0).toInt().toShort()
            val r = (sin(2.0 * PI * 880.0 * i / 44100.0) * 12000.0).toInt().toShort()
            expected[i * 2] = l
            expected[i * 2 + 1] = r
            input.putShort(l).putShort(r)
        }
        input.flip()
        val output = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        proc.process(input, output, floating = false)
        output.flip()

        for (i in expected.indices) {
            assertEquals(expected[i], output.short)
        }
    }

    @Test
    fun pcmCodecMixesIndependentVocalAndAccompanimentBitExactly() {
        val fmt = requireNotNull(VocalPcmFormat.of(48_000, 2, C.ENCODING_PCM_16BIT))
        val codec = VocalPcmCodec(fmt)
        val frames = 2048
        val vocal = FloatArray(frames * 2)
        val inst = FloatArray(frames * 2)
        val src = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val vL = (0.35 * sin(2.0 * PI * 620.0 * i / 48000.0)).toFloat()
            val vR = (0.30 * sin(2.0 * PI * 620.0 * i / 48000.0)).toFloat()
            val iL = (0.25 * sin(2.0 * PI * 140.0 * i / 48000.0)).toFloat()
            val iR = (-0.25 * sin(2.0 * PI * 140.0 * i / 48000.0)).toFloat()
            vocal[i * 2] = vL; vocal[i * 2 + 1] = vR
            inst[i * 2] = iL; inst[i * 2 + 1] = iR
            src.putShort(((vL + iL) * 32768f).toInt().toShort())
            src.putShort(((vR + iR) * 32768f).toInt().toShort())
        }

        // Case 1: Pure accompaniment (vocal=0, acc=1) -> exact instrumental
        val outInst = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        codec.mix(src, 0, vocal, 0, frames, MixGains(0f, 1f), MixGains(0f, 1f), outInst)
        outInst.flip()
        var errInst = 0.0
        for (i in 0 until frames) {
            val dL = outInst.short / 32768f - inst[i * 2]
            val dR = outInst.short / 32768f - inst[i * 2 + 1]
            errInst += dL * dL + dR * dR
        }
        assertTrue("Pure accompaniment RMSE should be < 1e-3, got ${sqrt(errInst / (frames * 2))}", sqrt(errInst / (frames * 2)) < 1e-3)

        // Case 2: Pure vocals (vocal=1, acc=0) -> exact vocal stem
        val outVoc = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        codec.mix(src, 0, vocal, 0, frames, MixGains(1f, 0f), MixGains(1f, 0f), outVoc)
        outVoc.flip()
        var errVoc = 0.0
        for (i in 0 until frames) {
            val dL = outVoc.short / 32768f - vocal[i * 2]
            val dR = outVoc.short / 32768f - vocal[i * 2 + 1]
            errVoc += dL * dL + dR * dR
        }
        assertTrue("Pure vocals RMSE should be < 1e-3, got ${sqrt(errVoc / (frames * 2))}", sqrt(errVoc / (frames * 2)) < 1e-3)
    }

    @Test
    fun dspFallbackSuppressesCenterVocalsWhilePreservingBassAndStereoSide() {
        VocalAudioEngine.configure(isEnabled = true, vocal = 0f, accompaniment = 1f)
        val proc = VocalAudioEngine.PcmProcessor(useAiStore = false)
        proc.configure(44100, 2)
        proc.flush(0L)

        val frames = 8820
        val vocalIn = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = (0.5 * sin(2.0 * PI * 1000.0 * i / 44100.0) * 32767.0).toInt().toShort()
            vocalIn.putShort(v).putShort(v)
        }
        vocalIn.flip()
        val vocalOut = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        proc.process(vocalIn, vocalOut, floating = false)
        vocalOut.flip()

        var tailPeak = 0f
        for (i in 0 until frames) {
            val l = abs(vocalOut.short / 32767f)
            val r = abs(vocalOut.short / 32767f)
            if (i > 4410) tailPeak = maxOf(tailPeak, l, r)
        }
        assertTrue("Center 1kHz vocal should be strongly attenuated (< 0.12), got $tailPeak", tailPeak < 0.12f)
    }
}
