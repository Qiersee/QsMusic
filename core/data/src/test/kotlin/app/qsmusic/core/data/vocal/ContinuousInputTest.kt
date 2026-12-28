package app.qsmusic.core.data.vocal

import androidx.media3.common.C
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class ContinuousInputTest {
    @Test fun hiResBlocksMatchWholeWindowAcrossEdgesAndReuse() {
        for (ratio in listOf(2, 4)) {
            val decimator = IntegerResampler(ratio)
            val half = ratio * 8
            val cutoff = .45 / ratio
            var total = 0.0
            val kernel = FloatArray(half * 2 + 1) { i ->
                val x = i - half
                val pi = kotlin.math.PI
                val sinc = if (x == 0) 2 * cutoff else kotlin.math.sin(2 * pi * cutoff * x) / (pi * x)
                val value = sinc * (.54 - .46 * kotlin.math.cos(2 * pi * i / (2 * half)))
                total += value
                value.toFloat()
            }
            for (i in kernel.indices) kernel[i] = (kernel[i] / total).toFloat()
            for (channels in 1..2) for (frames in listOf(12291, 1, 4096, 4097, 4095)) {
                val codec = VocalPcmCodec(VocalPcmFormat(48000 * ratio, channels, C.ENCODING_PCM_16BIT, channels * 2))
                val input = ByteBuffer.allocate(frames * channels * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                repeat(frames * channels) { input.putShort((it * 1567 - 113).toShort()) }
                input.flip()
                val raw = FloatArray(frames * 2)
                codec.decodeStereo(input, 0, frames, raw, 0)
                val outputs = (frames + ratio - 1) / ratio
                val actual = FloatArray(outputs * 2)
                decimator.decimate(codec, input, frames, actual, outputs)
                assertEquals(0, input.position())
                val expected = FloatArray(actual.size) { i ->
                    var sum = 0f
                    for (k in kernel.indices) {
                        val j = (i / 2 * ratio + k - half).coerceIn(0, frames - 1)
                        sum += raw[j * 2 + i % 2] * kernel[k]
                    }
                    sum
                }
                assertArrayEquals(expected, actual, 0f)
            }
        }
    }

    @Test fun idlePollDoesNotReloadUntilRealPcmArrives() {
        var wakes = 0
        val s = VocalStream(VocalPcmFormat(48000, 2, C.ENCODING_PCM_16BIT, 4), 16, 0) { wakes++ }
        s.setSeparating(true)
        assertTrue(s.consumeWarmup())
        s.requestWarmupOnInput()
        repeat(180) {
            assertFalse(s.consumeWarmup())
            assertFalse(s.prepareWork(12))
        }
        val before = wakes
        assertFalse(s.offerContinuous(ByteBuffer.allocate(0)))
        assertFalse(s.consumeWarmup())
        assertTrue(s.offerContinuous(ByteBuffer.allocate(4)))
        assertEquals(before + 1, wakes)
        assertTrue(s.consumeWarmup())
        assertFalse(s.consumeWarmup())
        assertTrue(s.offerContinuous(ByteBuffer.allocate(15 * 4)))
        assertEquals(before + 2, wakes)
        assertNotNull(s.takeWork(ByteArray(64), 12))
        s.setSeparating(false)
        assertFalse(s.consumeWarmup())
        s.setSeparating(true)
        assertTrue(s.consumeWarmup())
    }

    @Test fun oldWindowCannotPublishAfterSeekDetachOrModelChange() {
        for (action in 0..2) {
            val s = VocalStream(VocalPcmFormat(48000, 2, C.ENCODING_PCM_16BIT, 4), 16, 0)
            s.useModel("first", 16)
            s.setSeparating(true)
            s.offerContinuous(ByteBuffer.allocate(64))
            val work = requireNotNull(s.takeWork(ByteArray(64), 12))
            assertTrue(s.isCurrent(work))
            when (action) {
                0 -> s.flush(false)
                1 -> s.setSeparating(false)
                else -> s.useModel("next", 16)
            }
            assertFalse(s.isCurrent(work))
            assertFalse(s.publish(work, FloatArray(32) { .5f }))
            assertEquals(0L, s.progress().bufferedVocalFrames)
        }
    }

    private fun stream() = VocalStream(VocalPcmFormat(48000, 2, C.ENCODING_PCM_16BIT, 4), 0, 0)
    private val dry = VocalMixTarget(false, MixGains.Unity, 0)
    private val wet = VocalMixTarget(true, MixGains(0f, 1f), 1800)

    @Test fun contiguousExternalPacketsStayOnSampleClockUntilFlush() {
        val s = stream()
        repeat(3) { assertTrue(s.offerContinuous(ByteBuffer.allocate(1024 * 4))) }
        repeat(3) { i ->
            assertNotNull(s.nextOutput(dry, 0))
            assertEquals(i * 1024L * 1000000L / 48000, s.outputTimeUs)
            s.commitOutput()
        }
        assertEquals(0L, s.bufferedInputFrames())
        s.flush(false)
        s.offerContinuous(ByteBuffer.allocate(512 * 4))
        assertNotNull(s.nextOutput(dry, 0))
        assertEquals(0L, s.outputTimeUs)
    }

    @Test fun runningMixDoesNotWaitForModelAndColdStartHasDeadline() {
        val s = stream()
        s.flush(false)
        s.offerContinuous(ByteBuffer.allocate(1024))
        assertNotNull(s.nextOutput(wet, 0))
        s.commitOutput()
        s.flush(true)
        s.offerContinuous(ByteBuffer.allocate(1024))
        assertNull(s.nextOutput(wet, 20))
        assertNull(s.nextOutput(wet, 1819))
        assertNotNull(s.nextOutput(wet, 1820))
    }
}
