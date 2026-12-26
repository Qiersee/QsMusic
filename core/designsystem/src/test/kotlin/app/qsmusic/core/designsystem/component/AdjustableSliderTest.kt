package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Test

class AdjustableSliderTest {

    @Test
    fun clampAndRangeConversionsGuardBoundariesAndNaN() {
        assertEquals(0f, clampSliderValue(Float.NaN, 0f..100f), 1e-4f)
        assertEquals(100f, clampSliderValue(Float.POSITIVE_INFINITY, 0f..100f), 1e-4f)
        assertEquals(0f, clampSliderValue(Float.NEGATIVE_INFINITY, 0f..100f), 1e-4f)
        assertEquals(0f, clampSliderValue(-5f, 0f..100f), 1e-4f)
        assertEquals(100f, clampSliderValue(150f, 0f..100f), 1e-4f)

        assertEquals(0.5f, sliderValueToFraction(0f, -12f..12f), 1e-4f)
        assertEquals(-12f, sliderFractionToValue(-0.5f, -12f..12f), 1e-4f)
        assertEquals(12f, sliderFractionToValue(1.5f, -12f..12f), 1e-4f)
    }

    @Test
    fun playbackProgressStepsFiveSecondsAndClampsWithoutDuration() {
        assertEquals(0L, stepPlaybackPositionMs(30_000L, 0L, 5_000L))
        assertEquals(77_000L, stepPlaybackPositionMs(72_000L, 220_000L, +5_000L))
        assertEquals(67_000L, stepPlaybackPositionMs(72_000L, 220_000L, -5_000L))
        assertEquals(220_000L, stepPlaybackPositionMs(218_000L, 220_000L, +5_000L))
        assertEquals(0L, stepPlaybackPositionMs(2_000L, 220_000L, -5_000L))
    }

    @Test
    fun mediaVolumeStepsRealDeviceIndicesWithoutOvershoot() {
        assertEquals(7, stepMediaVolumeIndex(6, 0, 15, +1))
        assertEquals(5, stepMediaVolumeIndex(6, 0, 15, -1))
        assertEquals(15, stepMediaVolumeIndex(15, 0, 15, +1))
        assertEquals(1, stepMediaVolumeIndex(1, 1, 25, -1))
    }

    @Test
    fun mixLevelAndEqStepsRespectUnitBoundariesAndSnaps() {
        // Vocal / Accompaniment: 0..1.5 in 0.05 (5%) steps, hitting 1.0 unity cleanly
        assertEquals(1.0f, stepSliderValue(0.95f, 0.05f, +1, 0f..1.5f, snapTarget = 1.0f, snapEpsilon = 0.02f), 1e-4f)
        assertEquals(1.5f, stepSliderValue(1.48f, 0.05f, +1, 0f..1.5f), 1e-4f)
        assertEquals(0f, stepSliderValue(0.02f, 0.05f, -1, 0f..1.5f), 1e-4f)

        // EQ: -12..+12 dB in 0.5 dB steps
        assertEquals(0.5f, stepSliderValue(0f, 0.5f, +1, -12f..12f), 1e-4f)
        assertEquals(-0.5f, stepSliderValue(0f, 0.5f, -1, -12f..12f), 1e-4f)
        assertEquals(12f, stepSliderValue(12f, 0.5f, +1, -12f..12f), 1e-4f)
        assertEquals(-12f, stepSliderValue(-12f, 0.5f, -1, -12f..12f), 1e-4f)
        assertEquals(0f, quantizeEqBandDb(0.15f), 1e-4f)
        assertEquals(1.5f, quantizeEqBandDb(1.42f), 1e-4f)
    }
}
