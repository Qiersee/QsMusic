package app.qsmusic.core.data.settings

import androidx.datastore.preferences.core.mutablePreferencesOf
import app.qsmusic.core.model.*
import org.junit.Assert.*
import org.junit.Test

class SceneMemoryTest {
    private val prefs = mutablePreferencesOf()
    private val a = SceneVisit("local:A")
    private val mix = SoundScenes(SoundScene(SoundPreset.Air, 33, true),
        SoundScene(SoundPreset.Room, 45, true), SoundScene(SoundPreset.Clear, 25, true), trackKey = a.key)

    @Test fun masterRetainsEveryBusAndBypassesAudio() {
        val off = mix.master(false)
        assertFalse(off.enabled)
        assertFalse(off.hasStems)
        assertEquals(SoundScenes(trackKey = a.key), off.forPlayback())
        assertEquals(mix, SoundScenes.decode(off.encode()).copy(trackKey = a.key).master(true))
        val empty = SoundScenes().master(true)
        assertTrue(empty.enabled)
        assertFalse(empty.mix.enabled)
        assertEquals(empty, SoundScenes.decode(empty.encode()))
    }

    @Test fun editsWhileOffCannotArmTheMaster() {
        val draft = SoundScenes().with(SoundTarget.Mix, mix.mix).copy(trackKey = a.key)
        val edited = a.save(prefs, draft)
        assertFalse(edited.resolve(prefs).enabled)
        assertFalse(edited.resolve(prefs).forPlayback().mix.active)
        val saved = edited.save(prefs, draft.copy(rememberTrack = true))
        assertFalse(saved.resolve(prefs).enabled)
        assertFalse(saved.enter("B").enter(a.key).resolve(prefs).enabled)
        assertTrue(saved.resolve(prefs).mix.enabled)
    }

    @Test fun scopeAndMasterRemainIndependent() {
        val global = a.save(prefs, mix)
        assertEquals(mix.mix, global.enter("B").resolve(prefs).mix)
        assertTrue(global.enter("B").resolve(prefs).enabled)
        val once = mix.copy(scope = SceneScope.Track)
        val playing = global.save(prefs, once)
        assertEquals(once, playing.enter(a.key).resolve(prefs))
        assertFalse(playing.enter("B").resolve(prefs).enabled)
        assertFalse(playing.enter(null).enter(a.key).resolve(prefs).enabled)
        val muted = playing.save(prefs, once.master(false))
        val switched = muted.save(prefs, mix.master(false))
        assertFalse(switched.enter("B").resolve(prefs).enabled)
        assertEquals(SceneScope.Global, switched.resolve(prefs).scope)
    }

    @Test fun memorySurvivesBothScopesAndKeepsSongsSeparate() {
        for (scope in SceneScope.entries) {
            val store = mutablePreferencesOf()
            val saved = mix.copy(scope = scope, rememberTrack = true)
            val pinned = a.save(store, saved)
            assertEquals(saved, SceneVisit(a.key).resolve(store))
            val other = pinned.enter("remote:A")
            assertFalse(other.resolve(store).rememberTrack)
            assertEquals(scope == SceneScope.Global, other.resolve(store).enabled)
            assertEquals(saved, other.enter(a.key).resolve(store))
            val muted = pinned.save(store, saved.master(false))
            assertFalse(muted.resolve(store).enabled)
            assertTrue(muted.enter("B").enter(a.key).resolve(store).enabled)
            val cleared = muted.save(store, saved.copy(rememberTrack = false))
            assertFalse(cleared.enter("B").enter(a.key).resolve(store).rememberTrack)
        }
    }

    @Test fun staleWritesAndLegacyStorage() {
        val key = androidx.datastore.preferences.core.stringPreferencesKey("sound_song_v1_local:A")
        prefs[key] = "Air:33:1|Room:45:1|Clear:25:1"
        assertEquals(mix.copy(rememberTrack = true), a.resolve(prefs))
        val b = a.enter("B")
        assertEquals(b, b.save(prefs, mix))
        assertTrue(a.resolve(prefs).rememberTrack)
        assertFalse(b.resolve(prefs).enabled)
    }
}
