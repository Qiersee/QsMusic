package app.qsmusic.core.model

import org.junit.Assert.*
import org.junit.Test

class SoundScenesTest {
    @Test fun migrateOnceAndPreserveMaster() {
        val old = SoundScenes.decode("Hall:100:1|Echo:0:1|Warm:51:0|off")
        assertFalse(old.enabled)
        assertEquals(listOf(50, 0, 26), SoundTarget.entries.map { old[it].amount })
        assertEquals(old, SoundScenes.decode(old.encode()))
        for (preset in SoundPreset.entries) {
            val updated = SoundScenes(SoundScene(preset, 100, true))
            assertEquals(updated, SoundScenes.decode(updated.encode()))
        }
    }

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

    @Test fun speedRespectsTrackPowerAndOriginalComparison() {
        val scenes = SoundScenes(trackKey = "local:5", bypass = false, speedPercent = 125, pitchFollowsSpeed = false)
        assertEquals(1.25f, scenes.forPlayback().rateFor("local:5", false))
        assertEquals(1f, scenes.pitchFor(1.25f))
        assertEquals(1.25f, scenes.copy(pitchFollowsSpeed = true).pitchFor(1.25f))
        assertEquals(1f, scenes.rateFor("local:6", false))
        assertEquals(1f, scenes.rateFor("local:5", true))
        assertEquals(1f, scenes.master(false).forPlayback().rateFor("local:5", false))
        assertEquals(1f, scenes.copy(trackKey = "spotify:5").rateFor("spotify:5", false))
        assertEquals(1.25f, scenes.copy(combined = true, strength = 0).forPlayback().rateFor("local:5", false))
        assertEquals(scenes.copy(trackKey = null), SoundScenes.decode(scenes.encode()))
    }

    @Test fun legacyRecipeSpeedDoesNotMultiplyAnOverride() {
        val old = SoundScenes.decode("Room:35:0|Room:35:0|Room:35:0|on|v2|SpedUp|65|1").copy(trackKey = "qq:x")
        assertEquals(1.12f, old.rateFor("qq:x", false))
        assertEquals(1.12f, old.pitchFor(old.speed))
        assertEquals(.75f, old.copy(speedPercent = 75).rateFor("qq:x", false))
        assertEquals(1.12f, SoundScenes.decode(old.encode() + "|unused").speed)
    }
}
