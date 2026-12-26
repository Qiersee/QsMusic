package app.qsmusic.core.data.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import org.junit.*
import org.junit.Assert.*

class SoloistEffectsTest {
    @After fun reset() { AudioEffectsEngine.updateSettings(false, emptyList(), false) }
    private fun processor() = AudioEffectsEngine.PcmProcessor().apply { configure(48000, 2); flush() }
    private fun tone(level: Float, hz: Int, frames: Int, floating: Boolean = true): ByteBuffer {
        val b = ByteBuffer.allocate(frames * if (floating) 8 else 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) { i ->
            val x = level * sin(2.0 * PI * hz * i / 48000).toFloat()
            if (floating) b.putFloat(x).putFloat(-x)
            else b.putShort((x * 32000).toInt().toShort()).putShort(0)
        }
        b.flip()
        return b
    }
    private fun rms(b: ByteBuffer): Double {
        var energy = 0.0
        val n = b.limit() / 8
        for (i in n / 2 until n) {
            val x = b.getFloat(i * 8)
            assertTrue(x.isFinite() && abs(x) <= 1f)
            assertEquals(-x, b.getFloat(i * 8 + 4), 0.0001f)
            energy += x * x
        }
        return sqrt(energy * 2 / n)
    }

    @Test fun disabledPreservesBothPcmFormats() {
        reset()
        for (floating in listOf(false, true)) {
            val p = processor()
            val data = tone(0.9f, 440, 4096, floating)
            val copy = data.array().clone()
            repeat(3) { p.inPlace(data, floating) }
            assertArrayEquals(copy, data.array())
            assertEquals(0, data.position())
        }
    }

    @Test fun eqCutsTargetBandWithoutLeakingIntoOtherChannel() {
        AudioEffectsEngine.updateSettings(true, List(10) { if (it == 5) -12f else 0f }, false)
        val data = tone(.55f, 1000, 12000, false)
        processor().inPlace(data, false)
        var peak = 0
        for (i in 6000 until 12000) {
            peak = max(peak, abs(data.getShort(i * 4).toInt()))
            assertEquals(0, data.getShort(i * 4 + 2).toInt())
        }
        assertTrue(peak in 3000..6000)
    }

    @Test fun normalizationConvergesForQuietAndLoudFloatAudio() {
        AudioEffectsEngine.updateSettings(false, emptyList(), true)
        for (level in listOf(.22f, .85f)) {
            val data = tone(level, 440, 48000 * 5)
            processor().inPlace(data, true)
            assertTrue(rms(data) in .18.. .26)
        }
    }

    @Test fun quietIntroFollowedByLoudBurstDoesNotClip() {
        AudioEffectsEngine.updateSettings(false, emptyList(), true)
        val p = processor()
        // Quiet intro (2 seconds at 0.08 amplitude)
        val intro = tone(0.08f, 440, 48000 * 2)
        p.inPlace(intro, true)
        // Sudden loud chorus hit (1 second at 0.98 amplitude)
        val burst = tone(0.98f, 440, 48000)
        p.inPlace(burst, true)
        var maxSample = 0f
        for (i in 0 until burst.limit() / 4) {
            val s = abs(burst.getFloat(i * 4))
            if (s > maxSample) maxSample = s
        }
        assertTrue("Sudden loud burst clipped: maxSample=$maxSample", maxSample <= 0.92f)
    }

    @Test fun transientInLeftChannelCannotDuckRightOrChangeNextFrame() {
        AudioEffectsEngine.setTrack(null, null)
        AudioEffectsEngine.updateSettings(false, emptyList(), true)
        val p = processor()
        p.inPlace(tone(.08f, 440, 48000 * 4), true)
        val data = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        repeat(3) { data.putFloat(if (it == 1) 1f else .1f).putFloat(.1f) }
        data.flip()
        p.inPlace(data, true)
        assertTrue(data.getFloat(4) > .12f)
        assertEquals(data.getFloat(4), data.getFloat(12), .00001f)
        assertEquals(data.getFloat(4), data.getFloat(16), .00001f)
        assertTrue(data.getFloat(8) <= .92f)
    }

    @Test fun maximumBoostDoesNotClipOrProduceNonFiniteValues() {
        AudioEffectsEngine.updateSettings(true, List(10) { 12f }, true)
        val data = tone(1f, 125, 24000)
        processor().inPlace(data, true)
        assertTrue(rms(data) > .01)
    }
}
