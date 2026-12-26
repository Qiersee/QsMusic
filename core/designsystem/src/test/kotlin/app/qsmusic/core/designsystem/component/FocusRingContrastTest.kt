package app.qsmusic.core.designsystem.component

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

class FocusRingContrastTest {

    @Test
    fun focusRingMaintainsAtLeastThreeToOneContrastAcrossSurfaces() {
        val sampleBackgrounds = listOf(
            Color.White,
            Color(0xFFF5F5F7),
            Color(0xFF808080),
            Color(0xFF1C1C1E),
            Color.Black,
            Color(0xFFFA2D48), // Apple Music accent red
            Color(0xFFFFE047), // Bright yellow cover
            Color(0xFF1D4ED8), // Deep blue cover
        )
        for (onDark in listOf(true, false)) {
            val palette = qsFocusRingColors(onDark)
            // Inner ring vs its own halo must always be crisp high contrast
            assertTrue(
                "ring vs halo contrast too low for onDark=$onDark",
                contrastRatio(palette.ring, palette.halo) >= 10.0,
            )
            // Against any background, at least one layer of the dual-stroke ring exceeds 3:1
            for (bg in sampleBackgrounds) {
                val bestContrast = max(
                    contrastRatio(palette.ring, bg),
                    contrastRatio(palette.halo, bg),
                )
                assertTrue(
                    "Dual focus ring contrast $bestContrast < 3.0 on bg=$bg (onDark=$onDark)",
                    bestContrast >= 3.0,
                )
            }
        }
    }
}
