package app.qsmusic.feature.player

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class LyricWaveTest {
    @Test fun glyphsNeverReverseOvertakeOrPassTheTarget() {
        for (ms in listOf(350L, 700L, 1500L, 3200L)) {
            for (distance in listOf(8f, 60f, 175f)) {
                val wave = LyricWave.fromScroll(ms, ms, distance)
                for (j in 0..32) {
                    val x = j / 32f
                    var previous = 0f
                    for (k in 0..500) {
                        val t = k / 500f
                        val lift = wave.lift(t, x)
                        assertTrue(lift <= wave.lift(t, x - .03f) + .00001f)
                        val moved = (distance * wave.scroll(t)).roundToInt() - wave.offset(t, lift, .86f, 29f)
                        assertTrue(moved >= previous - .0001f && moved <= distance + .0001f)
                        previous = moved
                    }
                    assertEquals(distance, previous, .0001f)
                }
            }
        }
    }

    @Test fun onlyShapeChangesDuringTheFinish() {
        val wave = LyricWave.fromScroll(700, 700, 65f)
        for (j in 0..10) {
            val x = j / 10f
            val heights = (0..100).map { k ->
                val t = k / 100f
                1f + wave.strain(t, x)
            }
            assertEquals(1f, heights.first(), .0001f)
            assertEquals(1f, heights.last(), .0001f)
            assertTrue(heights.max() > 1.11f && heights.min() in .983f.. .988f)
            assertTrue(heights.indexOf(heights.max()) < heights.indexOf(heights.min()))
            assertEquals(1f, wave.lift(.8f, x), .0001f)
        }
        assertTrue(wave.strain(.85f, 1f) < 0f)
    }

    @Test fun recoveryIsContinuousAndSettlesWithoutAnotherBounce() {
        for (ms in listOf(700L, 3200L)) {
            val wave = LyricWave.fromScroll(ms, ms, 60f)
            for (j in 0..12) {
                val values = (0..500).map { wave.strain(it / 500f, j / 12f) }
                val recovery = values.drop(values.indexOf(values.min()))
                assertTrue(recovery.size > 165)
                assertTrue(recovery.zipWithNext().all { (a, b) -> b >= a - .000001f && b <= 0f })
                assertTrue(kotlin.math.abs(recovery[recovery.lastIndex - 5]) < .00001f)
            }
        }
    }

    @Test fun longerReleaseFlattensBeforeTheNextCue() {
        val slow = LyricWave.fromScroll(3500, 3500, 56f)
        assertTrue(slow.durationMs >= 1200)
        for (gap in listOf(185L, 350L, 700L, 850L, 1400L, 3500L)) {
            val wave = LyricWave.fromScroll(gap, gap, 60f)
            assertTrue(wave.durationMs < gap)
            if (gap <= 850) assertTrue(wave.durationMs >= gap * .95f)
            for (j in 0..12) {
                val x = j / 12f
                val tail = (90..100).map { wave.strain(it / 100f, x) }
                assertTrue(tail.first() > -.00020f)
                assertTrue(tail.zipWithNext { a, b -> b - a }.zipWithNext().all { (a, b) -> b <= a + .000001f })
                assertEquals(0f, tail.last(), .000001f)
            }
        }
    }

    @Test fun approachSlowsBeforeSettling() {
        for (ms in listOf(650L, 1500L, 3500L)) {
            val wave = LyricWave.fromScroll(ms, ms, 65f)
            for (j in 0..12) {
                val x = j / 12f
                val finalSteps = (50..80).map { wave.lift(it / 100f, x) }
                    .zipWithNext { a, b -> b - a }
                assertTrue(finalSteps.zipWithNext().all { (a, b) -> b <= a + .00001f })
                assertTrue(wave.lift(.65f, x) >= .98f)
                assertTrue(kotlin.math.abs(wave.strain(.8f, x)) < .003f)
            }
        }
    }

    @Test fun neighbouringGlyphsStayCloseEvenOnShortLines() {
        val wave = LyricWave.fromScroll(650, 800, 65f)
        val em = 29f
        for (count in listOf(2, 3, 6, 12)) {
            val points = List(count) { wave.coordinate((it + .5f) * em, count * em, em) }
            var spread = 0f
            for (step in 0..120) {
                val t = step / 120f
                val offsets = points.map { wave.offset(t, wave.lift(t, it), .86f, em) }
                assertTrue(offsets.zipWithNext().all { (a, b) -> b - a in -.0001f..(.18f * em) })
                spread = maxOf(spread, offsets.last() - offsets.first())
            }
            if (count >= 6) assertTrue(spread > .45f * em)
        }
    }

    @Test fun fastLinesPullHarder() {
        val slow = LyricWave.fromScroll(3600, 3600, 56f)
        val fast = LyricWave.fromScroll(650, 650, 56f)
        assertTrue(fast.durationMs < slow.durationMs)
        assertTrue(fast.lift(.4f, 1f) < slow.lift(.4f, 1f))
        assertTrue(fast.strain(.22f, 0f) > slow.strain(.22f, 0f))
        assertTrue(LyricWave.fromScroll(4000, 300, 75f).durationMs < 300)
    }
}
