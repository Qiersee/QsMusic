package app.qsmusic.core.model

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

class UiDensityTest {
    private fun display(width: Int = 1080, height: Int = 2340, dpi: Int = 420, stable: Int = 420,
                        font: Float = 1f, fullWidth: Int = width, fullHeight: Int = height) =
        DisplayWindow(width, height, fullWidth, fullHeight, dpi / 160f, dpi, stable, font, fullWidth, fullHeight)

    @Test fun phonesConvergeAcrossDisplayAndFontPreferences() {
        for ((width, stable) in listOf(720 to 320, 1080 to 420, 1260 to 480, 1440 to 560)) {
            for (dpi in listOf(280, 360, 440, 520, 640)) for (font in listOf(.85f, 1f, 1.3f, 2f)) {
                val raw = display(width, width * 2, dpi, stable, font)
                for ((mode, expected) in UiDensityMode.entries.zip(listOf(
                    (width * 160f / dpi).roundToInt(), (width * 160f / dpi).roundToInt(), 448, 424, 388))) {
                    val ui = raw.resolve(mode, 125)
                    assertEquals(expected, ui.widthDp)
                    assertEquals(font * 1.25f, ui.fontScale, .001f)
                    assertEquals(ui.density, raw.resolve(mode, 80).density, 0f)
                    if (mode == UiDensityMode.System) assertEquals(raw.systemDensity, ui.density, 0f)
                }
            }
        }
    }

    @Test fun customScaleOnlyAffectsCustomMode() {
        val raw = display()
        for (percent in listOf(70, 85, 100, 110, 120, 140)) {
            val custom = raw.resolve(UiDensityMode.Custom, 125, percent)
            assertEquals(raw.systemDensity * percent.coerceIn(85, 120) / 100f, custom.density, .001f)
            assertEquals(raw.systemFontScale * 1.25f, custom.fontScale, .001f)
            for (mode in UiDensityMode.entries.filterNot { it == UiDensityMode.Custom }) {
                assertEquals(raw.resolve(mode, 125), raw.resolve(mode, 125, percent))
            }
        }
        val options = DisplayOptions(scale = 115, densityMode = UiDensityMode.Custom)
        assertEquals(options, Json.decodeFromString(DisplayOptions.serializer(),
            Json.encodeToString(DisplayOptions.serializer(), options)).normalized())
    }

    @Test fun rotateSplitFoldAndResize() {
        for (mode in UiDensityMode.entries) {
            val portrait = display().resolve(mode, 100)
            val landscape = display(2340, 1080).resolve(mode, 100)
            assertEquals(portrait.widthDp, landscape.heightDp)
            assertEquals(portrait.density, landscape.density, 0f)
            val split = display(540, fullWidth = 1080).resolve(mode, 100)
            assertTrue(split.widthDp < portrait.widthDp * .6f)
            val tablet = display(2560, 1600, 320, 320).resolve(mode, 100)
            assertTrue(tablet.widthDp > 1000)
            assertTrue(tablet.heightDp > 700)
            assertTrue(display(1760, 2200, 400, 400).resolve(mode, 100).widthDp > 600)
        }
    }

    @Test fun narrowWindowsAreBounded() {
        for (short in 240..900) {
            val raw = display(short * 2, 2200, 320, 320)
            val (compact, standard, relaxed) = UiDensityMode.entries.drop(2).map { raw.resolve(it, 100) }
            assertTrue(compact.widthDp >= standard.widthDp && standard.widthDp >= relaxed.widthDp)
            assertTrue(compact.density >= 1.6f && relaxed.density <= 2.28f)
            assertTrue(relaxed.widthDp >= minOf(short, 320))
        }
    }

    @Test fun oldAndNewChoicesSurviveSerialization() {
        for ((scale, mode) in listOf(85 to UiDensityMode.Compact, 100 to UiDensityMode.Standard, 120 to UiDensityMode.Relaxed)) {
            val prior = Json.decodeFromString(DisplayOptions.serializer(), """{"scale":$scale,"size":115,"weight":50}""").normalized()
            assertEquals(mode, prior.uiDensity)
            assertEquals(115, prior.size)
            assertEquals(50, prior.weight)
            val next = prior.copy(densityMode = UiDensityMode.Standard)
            val json = Json.encodeToString(DisplayOptions.serializer(), next)
            assertEquals(UiDensityMode.Standard, Json.decodeFromString(DisplayOptions.serializer(), json).normalized().uiDensity)
        }
        assertEquals(UiDensityMode.Standard, DisplayOptions().uiDensity)
        assertEquals(UiDensityMode.System, DisplayOptions(densityMode = UiDensityMode.System).uiDensity)
    }

    @Test fun reportDistinguishesSystemAndApp() {
        val snapshot = display(1080, 2160, 480, 420, 1.5f).resolve(UiDensityMode.Standard, 120)
        val report = snapshot.diagnostic()
        assertTrue(report.contains("systemDp=360x720"))
        assertTrue(report.contains("appDp=424x848"))
        assertTrue(report.contains("mode=Standard"))
        assertTrue(report.contains("stableDpi=420"))
    }
}
