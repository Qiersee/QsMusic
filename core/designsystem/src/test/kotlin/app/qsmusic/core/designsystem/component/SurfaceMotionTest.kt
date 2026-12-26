package app.qsmusic.core.designsystem.component

import org.junit.Assert.*
import org.junit.Test

class SurfaceMotionTest {
    @Test fun capGrowthAtMenuAndWindowEdges() {
        assertEquals(1.32f, previewScale(104f, 145f, 320f, 300f), .001f)
        assertEquals(1.1f, previewScale(100f, 150f, 320f, 165f), .001f)
        assertEquals(1f, previewScale(300f, 70f, 320f, 300f), 0f)
        assertEquals(1f, previewScale(0f, 0f, 0f, 0f), 0f)
    }
    @Test fun shiftOnlyByRequiredAmount() {
        assertEquals(0f, previewShift(80f, 100f, 1.2f, 16f, 280f), .001f)
        assertEquals(24f, previewShift(2f, 100f, 1.2f, 16f, 280f), .001f)
        assertEquals(-30f, previewShift(200f, 100f, 1.2f, 16f, 280f), .001f)
        assertEquals(16f, previewShift(0f, 170f, 1f, 16f, 100f), .001f)
    }
    @Test fun colorRoundTrip() {
        assertEquals("0013AB", swatchHex(parseSwatch(" #0013ab ")!!))
        assertEquals(-1, parseSwatch("ffffff"))
        assertEquals(0xff000000.toInt(), parseSwatch("000000"))
    }
    @Test fun incompleteHexNeverCommits() {
        listOf("", "#123", "#1234567", " #ABCDEF00", "-12345", "ffOO11", "#12 456").forEach { assertNull(parseSwatch(it)) }
    }
}

