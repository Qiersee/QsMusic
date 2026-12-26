package app.qsmusic.core.designsystem.component.liquid

import androidx.compose.ui.graphics.Color
import app.qsmusic.core.designsystem.theme.QsColorContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuInkTest {
    @Test fun keepReadableThemeAndSelectedHue() {
        val brand = Color(0xFFFCD4DB)
        assertEquals(brand, menuInk(brand, Color.Black))
        val ink = menuInk(brand, Color.White)
        assertTrue(ink.red > ink.green && ink.red > ink.blue)
    }

    @Test fun chooseReadableInkAcrossGrayRampAndSaturatedArtwork() {
        val tones = (0..255).map { Color(it, it, it) } + listOf(Color.Red, Color.Blue, Color.Green, Color.Yellow)
        for (background in tones) for (seed in listOf(Color.White, Color.Black, Color(0xFFC11E43), Color.Cyan)) {
            assertTrue(QsColorContrast.contrastRatio(menuInk(seed, background), background) >= 4.5)
        }
    }

    @Test fun bottomUpIndexingSeparatesIconAndLabelAndIgnoresSmallGlyphs() {
        val colors = readMenuInks(2, 0, Color.White, Color.Cyan) { x, y ->
            if (y >= 16 || x in 10..13) Color.Black else Color.White
        }
        assertEquals(MenuInk(Color.Cyan, Color.Cyan), colors[0])
        assertEquals(MenuInk(Color.Black, Color.White), colors[1])
    }

    @Test fun labelIgnoresItsOwnGlyphsAndFlagsSplitArtwork() {
        val row = readMenuInks(1, -1, Color.White, Color.Red) { x, y ->
            if (y in 22..26 || x < 8) Color.Black else Color.White
        }.single()
        assertEquals(Color.Black, row.label)
        assertTrue(row.mixedLabel)
    }

    @Test fun preservesClearTextWithoutExtraShadow() {
        val row = readMenuInks(1, -1, Color.White, Color.Red) { _, _ -> Color.Black }.single()
        assertEquals(MenuInk(Color.White, Color.White), row)
    }

    @Test fun oneNarrowStripeUnderTheLabelGetsDiffusionButOneBadPixelDoesNot() {
        for (light in listOf(true, false)) {
            val base = if (light) Color.White else Color.Black
            val stripe = if (light) Color.Black else Color.White
            fun mixed(both: Boolean) = readMenuInks(1, -1, stripe, Color.Red) { x, y ->
                if (x == 10 && (y == 20 || (both && y == 28))) stripe else base
            }.single()
            assertEquals(MenuInk(stripe, stripe), mixed(false))
            assertEquals(MenuInk(stripe, stripe, mixedLabel = true), mixed(true))
        }
    }
}
