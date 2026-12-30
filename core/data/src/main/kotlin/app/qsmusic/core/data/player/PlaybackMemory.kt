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
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.Json
import app.qsmusic.core.data.replaceTextAtomically
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackMemory @Inject constructor(
    @ApplicationContext context: Context,
    @AppScope private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val store = SessionStore(context.filesDir)
    private val historyFile = File(context.filesDir, "play_history.json")

    private val _history = MutableStateFlow<List<Track>>(emptyList())
    val history: StateFlow<List<Track>> = _history.asStateFlow()

    // Unlike the progress stream, queue replacements must stay ordered, including a read after a swap.
    private val queueChanges = Channel<QueueHistory.() -> Unit>(Channel.UNLIMITED)
    @Volatile internal var previousQueues = emptyList<PreviousQueue>()
        private set

    internal fun rememberQueue(old: QueueSnapshot, incoming: SavedSession) {
        queueChanges.trySend { previousQueues = change(old, incoming) }
    }

    internal suspend fun previousQueue(id: String): QueueSnapshot? {
        val result = kotlinx.coroutines.CompletableDeferred<QueueSnapshot?>()
        queueChanges.send {
            val snapshot = runCatching { read(id) }.getOrNull()
            if (snapshot == null) previousQueues = previousQueues.filterNot { it.id == id }
            result.complete(snapshot)
        }
        return result.await()
    }

    private val sessions = Channel<SavedSession>(Channel.CONFLATED)
    private val historyChanges = Channel<Unit>(Channel.CONFLATED)
    private val historyCodec = kotlinx.serialization.builtins.ListSerializer(Track.serializer())
    internal val historyLoaded = scope.launch(Dispatchers.IO) {
        val saved = runCatching { json.decodeFromString(historyCodec, historyFile.readText()) }.getOrNull()
        if (saved != null) _history.update { current -> (current + saved).distinctBy { it.key }.take(MAX_HISTORY) }
    }

    init {
        scope.launch(Dispatchers.IO) {
            val history = QueueHistory(File(context.noBackupFilesDir, "queue-history"))
            previousQueues = runCatching { history.open() }.getOrDefault(emptyList())
            for (operation in queueChanges) {
                runCatching { operation(history) }.onFailure {
                    android.util.Log.w("PlaybackMemory", "Queue history update failed")
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            for (session in sessions) {
                runCatching { store.save(session) }.onFailure {
                    android.util.Log.w("PlaybackMemory", "Session write failed")
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            historyLoaded.join()
            for (change in historyChanges) {
                runCatching { persistHistory() }.onFailure { android.util.Log.w("PlaybackMemory", "History write failed") }
            }
        }
    }

    suspend fun loadSession(): SavedSession? = kotlinx.coroutines.withContext(Dispatchers.IO) { store.load() }

    fun saveSession(session: SavedSession) {
        sessions.trySend(session)
    }

    fun record(track: Track) {
        _history.update { (listOf(track) + it.filterNot { t -> t.key == track.key }).take(MAX_HISTORY) }
        historyChanges.trySend(Unit)
    }

    @Synchronized
    private fun persistHistory() {
        write(historyFile, json.encodeToString(historyCodec, _history.value))
    }

    @Synchronized
    internal fun replaceHistory(tracks: List<Track>) {
        require(tracks.size <= MAX_HISTORY)
        write(historyFile, json.encodeToString(historyCodec, tracks))
        _history.value = tracks
    }

    @Synchronized
    private fun write(file: File, text: String) {
        file.replaceTextAtomically(text)
    }

    private companion object {
        const val MAX_HISTORY = 300
    }
}
