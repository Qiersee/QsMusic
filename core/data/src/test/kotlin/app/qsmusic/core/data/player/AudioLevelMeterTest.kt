package app.qsmusic.core.data.player

import androidx.media3.common.C
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AudioLevelMeterTest {
    private var nowMs = 1_000L

    @Test fun mediaOutputPreservesPcmAcrossEncodingChanges() {
        val media = AudioEffectsEngine.createProcessor()
        for (floating in listOf(false, true, false)) {
            val encoding = if (floating) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
            media.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(48000, 2, encoding))
            media.flush()
            val input = sineBuffer(.4f, 2048, floating)
            val expected = input.array().clone()
            AudioLevelMeter.request()
            media.queueInput(input)
            val result = media.output
            val bytes = ByteArray(result.remaining())
            result.get(bytes)
            org.junit.Assert.assertArrayEquals(expected, bytes)
            assertTrue(AudioLevelMeter.level > 0f)
        }
    }

    @Test fun demandExpiresAfterTheLastRenewal() {
        val now = System.nanoTime() / 1_000_000L + 1000
        AudioLevelMeter.requestAt(now)
        assertTrue(AudioLevelMeter.samplingAt(now + 499))
        assertTrue(!AudioLevelMeter.samplingAt(now + 500))
        AudioLevelMeter.requestAt(now + 300)
        assertTrue(AudioLevelMeter.samplingAt(now + 700))
        assertTrue(!AudioLevelMeter.samplingAt(now + 800))
    }

    @Test fun meterReadsExistingOutputWithoutChangingBytesOrCursor() {
        for (floating in listOf(false, true)) {
            val data = sineBuffer(.8f, 1024, floating)
            data.position(if (floating) 8 else 4)
            val start = data.position()
            val copy = data.array().clone()
            AudioLevelMeter.request()
            val input = data.asReadOnlyBuffer()
            AudioLevelMeter.observeOutput(input, floating)
            assertEquals(start, input.position())
            assertTrue(AudioLevelMeter.level > 0f)
            assertEquals(start, data.position())
            org.junit.Assert.assertArrayEquals(copy, data.array())
            AudioLevelMeter.flushOutput()
            assertEquals(0f, AudioLevelMeter.level, 0f)
        }
    }

    @Test fun distantChecksRelaxButMixingKeepsItsCadence() {
        assertEquals(1000L, transitionPollMs(4000, 180000, 40000, false, false))
        assertEquals(250L, transitionPollMs(4000, 180000, 169000, false, false))
        assertEquals(200L, transitionPollMs(4000, 180000, 172000, true, false))
        assertEquals(30L, transitionPollMs(4000, 180000, 175700, true, false))
        assertEquals(30L, transitionPollMs(4000, 180000, 400, false, true))
    }

    @Before
    fun setUp() {
        nowMs = 1_000L
        AudioLevelMeter.clock = { nowMs }
        AudioLevelMeter.resetExternal(release = true)
    }

    @After
    fun tearDown() {
        AudioLevelMeter.clock = { System.nanoTime() / 1_000_000L }
        AudioLevelMeter.resetExternal(release = true)
    }

    private fun sineBuffer(amplitude: Float, frames: Int, floating: Boolean): ByteBuffer {
        val bytesPerSample = if (floating) 4 else 2
        val buffer = ByteBuffer.allocate(frames * 2 * bytesPerSample).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val s = amplitude * sin(2.0 * PI * 440.0 * i / 48_000.0).toFloat()
            if (floating) {
                buffer.putFloat(s).putFloat(s)
            } else {
                val pcm = (s * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                buffer.putShort(pcm).putShort(pcm)
            }
        }
        buffer.flip()
        return buffer
    }

    private fun silentBuffer(frames: Int, floating: Boolean): ByteBuffer {
        val bytesPerSample = if (floating) 4 else 2
        return ByteBuffer.allocate(frames * 2 * bytesPerSample).order(ByteOrder.LITTLE_ENDIAN)
    }

    @Test
    fun externalPcm16AndFloatDriveLevelAndPulseWithoutMutatingBuffer() {
        for (floating in listOf(false, true)) {
            AudioLevelMeter.resetExternal(release = true)
            val pcm = sineBuffer(0.6f, 1024, floating)
            val initialPos = pcm.position()
            val initialLimit = pcm.limit()

            AudioLevelMeter.feedExternalPcm(pcm, floating = floating, delayMs = 0L)

            assertEquals(initialPos, pcm.position())
            assertEquals(initialLimit, pcm.limit())
            assertTrue("Expected positive level for floating=$floating", AudioLevelMeter.level > 0.2f)
            assertTrue("Expected positive pulse for floating=$floating", AudioLevelMeter.pulse > 0.2f)
        }
    }

    @Test
    fun externalOwnershipIgnoresMedia3SilentPlaceholderAndFlush() {
        val loud = sineBuffer(0.7f, 1024, floating = true)
        val silent = silentBuffer(1024, floating = false)

        AudioLevelMeter.feedExternalPcm(loud, floating = true, delayMs = 0L)
        val levelBefore = AudioLevelMeter.level
        val pulseBefore = AudioLevelMeter.pulse
        assertTrue(levelBefore > 0.25f)

        // Simulate Media3 silent placeholder feeding zeros while Soloist is active
        repeat(10) {
            AudioLevelMeter.feedPcm16(silent)
            AudioLevelMeter.feedPcmFloat(silentBuffer(1024, floating = true))
        }
        assertEquals(levelBefore, AudioLevelMeter.level, 0.0001f)
        assertEquals(pulseBefore, AudioLevelMeter.pulse, 0.0001f)

        // Release external ownership -> Media3 resumes metering
        AudioLevelMeter.resetExternal(release = true)
        assertEquals(0f, AudioLevelMeter.level, 0.0001f)
        AudioLevelMeter.feedPcm16(sineBuffer(0.6f, 1024, floating = false))
        assertTrue(AudioLevelMeter.level > 0.2f)
    }

    @Test
    fun delayedExternalSamplesAlignWithAudibleClockAndClearOnPause() {
        val loud = sineBuffer(0.75f, 1024, floating = true)

        AudioLevelMeter.feedExternalPcm(loud, floating = true, delayMs = 120L)
        assertEquals(0f, AudioLevelMeter.level, 0.0001f)

        nowMs += 100L
        assertEquals(0f, AudioLevelMeter.level, 0.0001f)

        nowMs += 20L
        assertTrue("Expected level to rise once delay elapses", AudioLevelMeter.level > 0.25f)
        assertTrue("Expected pulse to rise once delay elapses", AudioLevelMeter.pulse > 0.25f)

        // Queue another delayed sample, then pause (resetExternal without release)
        AudioLevelMeter.feedExternalPcm(loud, floating = true, delayMs = 100L)
        AudioLevelMeter.resetExternal(release = false)
        assertEquals(0f, AudioLevelMeter.level, 0.0001f)

        // Advancing clock after pause must not resurrect cleared samples
        nowMs += 200L
        assertEquals(0f, AudioLevelMeter.level, 0.0001f)

        // External ownership is still held on pause until release
        AudioLevelMeter.feedPcm16(sineBuffer(0.7f, 1024, floating = false))
        assertEquals(0f, AudioLevelMeter.level, 0.0001f)
    }

    @Test
    fun ringBufferHandlesBurstOverflowAndNonFiniteFloatSamples() {
        val burst = sineBuffer(0.5f, 512, floating = true)
        repeat(100) { idx ->
            AudioLevelMeter.feedExternalPcm(burst, floating = true, delayMs = 50L + idx)
        }
        nowMs += 300L
        assertTrue(AudioLevelMeter.level > 0.1f)

        val bad = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
        repeat(4) {
            bad.putFloat(Float.NaN).putFloat(Float.POSITIVE_INFINITY)
        }
        bad.flip()
        AudioLevelMeter.resetExternal(release = true)
        AudioLevelMeter.feedExternalPcm(bad, floating = true, delayMs = 0L)
        assertEquals(0f, AudioLevelMeter.level, 0.0001f)
    }
}
