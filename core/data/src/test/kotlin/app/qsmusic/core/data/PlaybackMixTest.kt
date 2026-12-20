package app.qsmusic.core.data.player

import org.junit.Assert.*
import org.junit.Test

class PlaybackMixTest {
    @Test fun defaultsAreUnchanged() {
        assertTrue(PlaybackMix().requestFocus)
        assertEquals(1f, PlaybackMix().nativeGain(1f), 0f)
    }

    @Test fun focusFollowsModeAcrossSourceChanges() {
        for (enabled in listOf(false, true)) {
            val native = PlaybackMix(enabled, 42)
            val web = native.copy(external = true)
            assertFalse(web.requestFocus)
            assertEquals(0f, web.nativeGain(1f), 0f)
            assertEquals(.42f, web.gain, .001f)
            assertEquals(!enabled, web.copy(external = false).requestFocus)
        }
    }

    @Test fun overlappingFadesPreserveGain() {
        val mix = PlaybackMix(true, 40)
        for (step in 0..100) {
            val fraction = step / 100f
            val sum = mix.nativeGain(.5f, fraction) + mix.nativeGain(.5f, 1f - fraction)
            assertEquals(.2f, sum, .0001f)
        }
    }

    @Test fun muteAndLimits() {
        assertEquals(0f, PlaybackMix(percent = -5).nativeGain(1f), 0f)
        assertEquals(0f, PlaybackMix(percent = 0).nativeGain(1f), 0f)
        assertEquals(1f, PlaybackMix(percent = 120).nativeGain(2f), 0f)
    }
}
