package app.qsmusic.core.data.settings

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.NavBarMaterial
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialMaterialTest {
    private val mini = stringPreferencesKey("mini_material")
    private val bar = stringPreferencesKey("nav_bar_material")

    @Test fun newInstallSeedsBothMaterialsOnce() = runBlocking {
        val initial = InitialMaterials { true }
        assertTrue(initial.shouldMigrate(emptyPreferences()))
        val seeded = initial.migrate(emptyPreferences())
        assertEquals(NavBarMaterial.Liquid, AppSettings().miniMaterial)
        assertEquals(NavBarMaterial.Liquid, AppSettings().navBarMaterial)
        val json = requireNotNull(seeded[stringPreferencesKey("display_options")])
        val display = kotlinx.serialization.json.Json.decodeFromString(app.qsmusic.core.model.DisplayOptions.serializer(), json)
        assertEquals(app.qsmusic.core.model.UiDensityMode.Standard, display.uiDensity)
        assertEquals("Liquid", seeded[mini])
        assertEquals("Liquid", seeded[bar])
        assertFalse(initial.shouldMigrate(seeded))
    }

    @Test fun onlyFreshInstallsOptIntoQuietLyricScrolling() = runBlocking {
        val fresh = InitialMaterials { true }
        assertTrue(AppSettings().hideControlsOnLyricScroll)
        assertEquals(true, fresh.migrate(emptyPreferences())[hideControlsOnLyricScrollKey])
        assertFalse(fresh.shouldMigrate(preferencesOf(hideControlsOnLyricScrollKey to false)))
        assertFalse(fresh.shouldMigrate(preferencesOf(mini to "Liquid")))
        assertFalse(InitialMaterials { false }.shouldMigrate(emptyPreferences()))
    }

    @Test fun upgradesAndRestoredSettingsKeepTheirMaterials() = runBlocking {
        assertFalse(InitialMaterials { false }.shouldMigrate(emptyPreferences()))
        val initial = InitialMaterials { true }
        assertFalse(initial.shouldMigrate(preferencesOf(mini to "Frosted")))
        assertFalse(initial.shouldMigrate(preferencesOf(bar to "Frosted", mini to "Liquid")))
        assertFalse(initial.shouldMigrate(preferencesOf(stringPreferencesKey("theme_mode") to "Dark")))
    }
}
