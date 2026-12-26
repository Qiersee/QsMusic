package app.qsmusic.core.data.vocal

import androidx.media3.common.C
import app.qsmusic.core.model.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class StemSceneTest {
    private val air = SoundScene(SoundPreset.Air, 100, true)
    private fun stream() = VocalStream(VocalPcmFormat(48000, 2, C.ENCODING_PCM_FLOAT, 8), 4096, 4096)
    private fun target(scenes: SoundScenes) = VocalMixTarget(true, MixGains.Unity, 500, scenes)

    @Test fun unityLevelsUseIsolatedStemsWithoutCrossTalk() {
        // Left = estimated voice only. Right = residual only. No equal-volume shortcut.
        fun render(scenes: SoundScenes): Pair<Float, Float> {
            val s = stream()
            s.setSeparating(true)
            val data = ByteBuffer.allocate(4096 * 8).order(ByteOrder.LITTLE_ENDIAN)
            repeat(4096) { data.putFloat(.25f).putFloat(.25f) }
            data.flip()
            assertTrue(s.offerContinuous(data))
            s.markEnded()
            val work = requireNotNull(s.takeWork(ByteArray(4096 * 8), 4096))
            assertTrue(s.publish(work, FloatArray(8192) { if (it % 2 == 0) .25f else 0f }))
            repeat(2) {
                assertNotNull(s.nextOutput(target(scenes), 0))
                s.commitOutput()
            }
            val out = requireNotNull(s.nextOutput(target(scenes), 0))
            return out.float to out.float
        }
        val vocal = render(SoundScenes(vocal = air))
        val music = render(SoundScenes(backing = air))
        assertEquals(.25f, vocal.second, .00001f)
        assertEquals(.25f, music.first, .00001f)
        assertTrue(vocal.first < .22f)
        assertEquals(vocal.first, music.second, .02f)
        val both = render(SoundScenes(vocal = air, backing = air))
        assertEquals(vocal.first, both.first, .00001f)
        assertEquals(music.second, both.second, .00001f)
    }

    @Test fun missingVocalsAtEqualLevelsRespectExistingDeadlineAndNeverWetTheMix() {
        val s = stream()
        s.flush(true)
        val data = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
        repeat(2048) { data.putFloat(.25f) }
        data.flip()
        val original = data.duplicate()
        s.offerContinuous(data)
        val fx = target(SoundScenes(vocal = air))
        assertNull(s.nextOutput(fx, 20))
        assertNull(s.nextOutput(fx, 519))
        assertEquals(original, s.nextOutput(fx, 520))
    }
}
