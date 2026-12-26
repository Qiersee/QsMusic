package app.qsmusic.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitPlayerLayoutTest {
    @Test fun bottomButtonsMoveTitleBelowCover() {
        for (title in listOf(52f, 78f, 106f)) {
            val result = splitPlayerLayout(320f, 68f, 45f, 218f, title, true, 1f)
            assertTrue(result.titleLeft)
            assertEquals(275f, result.paneBottom, .01f)
            assertTrue(result.artworkBottom > result.contentTop)
            assertEquals(result.artworkBottom + 8f, result.titleTop, .01f)
            assertEquals(267f, result.titleTop + title, .01f)
        }
    }

    @Test fun sideNavigationUsesRemainingSpaceOnRight() {
        val result = splitPlayerLayout(360f, 24f, 0f, 200f, 78f, true, 1f)
        assertFalse(result.titleLeft)
        assertTrue(result.titleTop >= 46f)
        assertTrue(result.titleTop + 78f + 8f <= 160f)
        assertEquals(360f, result.artworkBottom, .01f)
    }

    @Test fun measuredControlsIncludeNavigationExactlyOnce() {
        val exact = splitPlayerLayout(720f, 48f, 96f, 456f, 156f, true, 2f)
        assertFalse(exact.titleLeft)
        assertEquals(92f, exact.titleTop, .01f)
        assertEquals(624f, exact.artworkBottom, .01f)
        assertTrue(splitPlayerLayout(720f, 48f, 96f, 457f, 156f, true, 2f).titleLeft)
    }

    @Test fun tallLayoutKeepsSourceHeaderClear() {
        val result = splitPlayerLayout(600f, 28f, 24f, 330f, 60f, false, 1f)
        assertFalse(result.titleLeft)
        assertEquals(86f, result.contentTop, .01f)
        assertTrue(result.titleTop >= result.contentTop)
    }
}
