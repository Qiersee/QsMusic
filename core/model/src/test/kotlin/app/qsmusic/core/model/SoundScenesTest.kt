package app.qsmusic.core.model

import org.junit.Assert.*
import org.junit.Test

class SoundScenesTest {
    @Test fun missingOrCorruptSettingsDoNotEnableAnEffect() {
        assertEquals(SoundScenes(), SoundScenes.decode(null))
        assertEquals(SoundScenes(), SoundScenes.decode("Retired:50:1|Air:110:1|Echo:NaN:1"))
        assertFalse(SoundScenes.decode("Room:50:0|Room:0:1|Clear:46:unknown").hasStems)
    }

    @Test fun threeIndependentMemoriesSurviveBypassAndRestart() {
        val state = SoundScenes(SoundScene(SoundPreset.Hall, 0, true),
            SoundScene(SoundPreset.Air, 68, false), SoundScene(SoundPreset.Clear, 11, true))
        val read = SoundScenes.decode(state.encode())
        assertEquals(state, read)
        assertTrue(read.hasStems)
        val changed = read.with(SoundTarget.Backing, read.backing.copy(enabled = false))
        assertFalse(changed.hasStems)
        assertEquals(state.vocal, changed[SoundTarget.Vocal])
        assertEquals(11, changed.backing.amount)
        assertFalse(changed.mix.active)
    }
}
