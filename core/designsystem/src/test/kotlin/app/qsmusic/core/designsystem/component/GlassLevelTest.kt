package app.qsmusic.core.designsystem.component

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class GlassLevelTest {
    @Test fun bothGlassPathsRespectTheThreeLevels() {
        assertEquals(.5f, glassDiffusion(1), 0f)
        assertEquals(1.25f, glassContainerMultiplier(1), 0f)
        assertEquals(1f, glassPaintAlpha(1), 0f)
        assertTrue(glassPaintAlpha(0) < glassPaintAlpha(1))
        assertTrue(glassContainerMultiplier(0) < glassContainerMultiplier(1))
        assertTrue(glassContainerMultiplier(1) < glassContainerMultiplier(2))
        assertTrue(glassDiffusion(0) < glassDiffusion(1) && glassDiffusion(1) < glassDiffusion(2))
        for (base in listOf(Color(0x14FFFFFF), Color(0x1A1C1C1E), Color.White.copy(alpha = .73f))) {
            assertEquals(base, base.glassTone(1))
            assertTrue(base.glassTone(0).alpha < base.alpha)
            assertTrue(base.glassTone(2).alpha > base.alpha)
        }
        assertEquals(Color.Transparent, Color.Transparent.glassTone(2))
    }
}
