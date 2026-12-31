package app.qsmusic.core.designsystem.component.liquid

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class MenuInkTest {
    @Test fun sharedPaletteInBothThemes() {
        for (label in listOf(Color.Black, Color.White)) {
            assertEquals(label, menuInk(label, Color.Red, false, false, 1f, 0f))
            assertEquals(Color.Red, menuInk(label, Color.Red, true, false, 1f, 1f))
            assertEquals(Color.Red, menuInk(label, Color.Red, false, true, 1f, 0f))
            assertEquals(label, menuInk(label, Color.Red, false, true, 0f, 0f))
        }
    }
    @Test fun releaseTracksRowsAndRejectsNeighbor() {
        fun at(y: Float, x: Float = 22f) = menuReleaseIndex(x, y, 52, 332f, 4f, 54f, 6)
        for (i in 0..5) assertEquals(i, at(31f + 54f * i))
        assertEquals(0, at(0f))
        assertEquals(5, at(332f))
        assertNull(at(26f, 62f))
        assertNull(at(335f))
    }
}
