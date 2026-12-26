package app.qsmusic.core.data.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.qsmusic.core.model.SceneScope
import app.qsmusic.core.model.SoundScenes

/** Scope controls the next track. A saved song overrides that default only for its own visit. */
internal data class SceneVisit(val key: String? = null, val current: SoundScenes? = null) {
    fun enter(next: String?) = if (next == key) this else SceneVisit(next)

    fun resolve(prefs: Preferences): SoundScenes {
        current?.let { return it }
        val saved = key?.let { prefs[song(it)] }
        val scope = if (key != null && prefs[trackOnly] == true) SceneScope.Track else SceneScope.Global
        return SoundScenes.decode(saved ?: prefs[global]).copy(
            trackKey = key, scope = scope, rememberTrack = saved != null,
        )
    }

    fun save(prefs: MutablePreferences, next: SoundScenes): SceneVisit {
        if (next.trackKey != key || (key == null && next.rememberTrack)) return this
        val previous = resolve(prefs)
        val single = next.scope == SceneScope.Track
        if (key == null && single) return this
        prefs[trackOnly] = single
        val defaults = SoundScenes.decode(prefs[global])
        when {
            single -> prefs[global] = defaults.master(false).encode()
            !next.rememberTrack || !previous.rememberTrack || previous.scope != next.scope -> prefs[global] = next.encode()
            previous.enabled != next.enabled -> prefs[global] = defaults.master(next.enabled).encode()
        }
        if (key != null) {
            if (next.rememberTrack) {
                // A muted draft cannot arm a track. Once armed, a temporary bypass lasts this visit.
                val armed = next.enabled || SoundScenes.decode(prefs[song(key)]).enabled
                prefs[song(key)] = next.master(armed).encode()
            } else {
                prefs.remove(song(key))
            }
        }
        return copy(current = next.takeIf { single || it.rememberTrack })
    }

    private companion object {
        val global = stringPreferencesKey("sound_scenes_v1")
        val trackOnly = booleanPreferencesKey("sound_scope_track")
        fun song(key: String) = stringPreferencesKey("sound_song_v1_" + key)
    }
}
