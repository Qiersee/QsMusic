package app.qsmusic.feature.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPanelTest {
    @Test fun inlineAnimationOnlyRunsInsideItsVisibleRange() {
        assertTrue(showInlineLyric(false, 1f, .499f))
        assertTrue(!showInlineLyric(false, 1f, .5f))
        assertTrue(!showInlineLyric(false, 1f, 1f))
        assertTrue(!showInlineLyric(false, .01f, 0f))
        assertTrue(!showInlineLyric(true, 1f, 0f))
    }


    @Test fun blurredFlowCoversOddPixelBoundsAndLeavesOtherModesAlone() {
        assertEquals(4, backdropDivisor(599, 900, true))
        assertEquals(4, backdropDivisor(1080, 2400, false))
        assertEquals(6, backdropDivisor(720, 1440, true))
        for (px in 600..2401) {
            val canvas = kotlin.math.floor(px / 6f + .5f)
            assertEquals(px.toFloat(), canvas * backdropScale(px, 6), .001f)
        }
    }

    @Test fun onlyOpaqueFullscreenVideoCanSleepTheBackdrop() {
        fun hides(expanded: Boolean = true, small: Boolean = false, ready: Boolean = true,
                  faded: Boolean = true, offset: Float = 0f, alpha: Float = 1f) =
            videoCoversBackdrop(expanded, small, ready, faded, offset, alpha)
        assertTrue(hides())
        assertTrue(!hides(expanded = false))
        assertTrue(!hides(small = true))
        assertTrue(!hides(ready = false))
        assertTrue(!hides(faded = false))
        assertTrue(!hides(offset = .001f))
        assertTrue(!hides(alpha = .999f))
    }

    @Test fun paleCoversStayBehindWhiteText() {
        listOf(Color.White, Color.Yellow, Color.Cyan, Color.Green, Color.Magenta, Color.Red).forEach {
            assertTrue(playerPanelTint(it).luminance() < .079f)
        }
    }

    @Test fun alreadyDarkCoversKeepTheirHue() {
        val base = Color(0xFF53283C)
        assertEquals(lerp(base, Color(0xFF121216), .36f), playerPanelTint(base))
    }
}
