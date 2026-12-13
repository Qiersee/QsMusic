package app.qsmusic.core.data.player

import android.content.Context
import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.model.SavedSession
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackMemory @Inject constructor(
    @ApplicationContext context: Context,
    @AppScope private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val sessionFile = File(context.filesDir, "last_session.json")
    private val historyFile = File(context.filesDir, "play_history.json")

    private val _history = MutableStateFlow<List<Track>>(emptyList())
    val history: StateFlow<List<Track>> = _history.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Track.serializer()), historyFile.readText()) }.getOrNull()?.let { saved ->
                _history.update { current -> (current + saved).distinctBy { it.key }.take(MAX_HISTORY) }
            }
        }
    }

    fun loadSession(): SavedSession? =
        runCatching { json.decodeFromString(SavedSession.serializer(), sessionFile.readText()) }.getOrNull()?.takeIf { it.tracks.isNotEmpty() }

    fun saveSession(session: SavedSession) {
        scope.launch(Dispatchers.IO) { runCatching { write(sessionFile, json.encodeToString(SavedSession.serializer(), session)) } }
    }

    fun record(track: Track) {
        val list = _history.updateAndGet { (listOf(track) + it.filterNot { t -> t.key == track.key }).take(MAX_HISTORY) }
        scope.launch(Dispatchers.IO) {
            synchronized(this@PlaybackMemory) {
                if (_history.value === list) runCatching { replaceHistory(list) }
            }
        }
    }

    @Synchronized
    internal fun replaceHistory(tracks: List<Track>) {
        require(tracks.size <= MAX_HISTORY)
        write(historyFile, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Track.serializer()), tracks))
        _history.value = tracks
    }

    @Synchronized
    private fun write(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        check(tmp.renameTo(file))
    }

    private inline fun <T> MutableStateFlow<T>.updateAndGet(f: (T) -> T): T {
        while (true) {
            val prev = value
            val next = f(prev)
            if (compareAndSet(prev, next)) return next
        }
    }

    private companion object {
        const val MAX_HISTORY = 300
    }
}
