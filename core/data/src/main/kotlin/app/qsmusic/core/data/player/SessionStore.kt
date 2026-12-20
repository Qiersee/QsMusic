package app.qsmusic.core.data.player

import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.SavedSession
import app.qsmusic.core.model.Track
import app.qsmusic.core.data.replaceTextAtomically
import java.io.File
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One writer. A progress file is valid only for the exact queue revision it was saved with. */
internal class SessionStore(directory: File) {
    private val queue = File(directory, "last_session.json")
    private val progress = File(directory, "last_progress.json")
    private val json = Json { ignoreUnknownKeys = true }
    private var last: SavedSession? = null
    private var revision: String? = null

    @Serializable
    private data class Snapshot(
        val tracks: List<Track>, val index: Int, val positionMs: Long,
        val context: PlayContext? = null, val revision: String? = null,
    )

    @Serializable
    private data class Progress(val revision: String, val index: Int, val positionMs: Long)

    fun load(): SavedSession? {
        val saved = runCatching { json.decodeFromString<Snapshot>(queue.readText()) }.getOrNull()
            ?.takeIf { it.tracks.isNotEmpty() } ?: return null
        val point = if (saved.revision == null) null else runCatching {
            json.decodeFromString<Progress>(progress.readText())
        }.getOrNull()?.takeIf {
            it.revision == saved.revision && it.index in saved.tracks.indices && it.positionMs >= 0
        }
        return SavedSession(saved.tracks, point?.index ?: saved.index, point?.positionMs ?: saved.positionMs, saved.context)
    }

    fun save(session: SavedSession) {
        val previous = last
        if (session == previous) return
        val current = revision
        if (current != null && previous != null && previous.context == session.context && previous.tracks == session.tracks) {
            progress.replaceTextAtomically(json.encodeToString(Progress.serializer(), Progress(current, session.index, session.positionMs)))
        } else {
            val id = UUID.randomUUID().toString()
            val snapshot = Snapshot(session.tracks, session.index, session.positionMs, session.context, id)
            queue.replaceTextAtomically(json.encodeToString(Snapshot.serializer(), snapshot))
            revision = id
        }
        last = session
    }
}
