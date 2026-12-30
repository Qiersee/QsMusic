package app.qsmusic.core.data.player

import app.qsmusic.core.data.replaceTextAtomically
import app.qsmusic.core.model.SavedSession
import app.qsmusic.core.model.Source
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PreviousQueue internal constructor(
    val id: String,
    val name: String,
    val song: String,
    val count: Int,
    internal val fingerprint: String,
)

@Serializable
internal data class QueueSnapshot(
    val session: SavedSession,
    val sourceOverride: Source? = null,
    val matchAll: Boolean = false,
)

/** Accessed serially on IO. Only the menu index stays resident between operations. */
internal class QueueHistory(private val directory: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val index = File(directory, "index.json")
    private fun file(id: String) = File(directory, "$id.json")
    private var entries = emptyList<PreviousQueue>()

    fun open(): List<PreviousQueue> {
        if (!index.exists()) {
            cleanup()
            return emptyList()
        }
        val saved = json.decodeFromString<List<PreviousQueue>>(index.readText())
        entries = saved.filter { entry ->
            validId(entry.id) && entry.count > 0 && file(entry.id).isFile
        }.distinctBy { it.fingerprint }.take(LIMIT)
        cleanup()
        return entries
    }

    fun change(old: QueueSnapshot, incoming: SavedSession): List<PreviousQueue> {
        val previous = old.session
        val track = previous.tracks.getOrNull(previous.index) ?: return entries
        if (previous.positionMs < 0 || incoming.index !in incoming.tracks.indices) return entries
        val before = fingerprint(previous)
        val after = fingerprint(incoming)
        val rest = entries.filterNot { it.fingerprint == before || it.fingerprint == after }
        if (before == after) return commit(rest)
        val entry = PreviousQueue(
            UUID.randomUUID().toString(), previous.context?.label.orEmpty(),
            track.title, previous.tracks.size, before,
        )
        directory.mkdirs()
        file(entry.id).replaceTextAtomically(json.encodeToString(QueueSnapshot.serializer(), old))
        return commit((listOf(entry) + rest).take(LIMIT))
    }

    fun read(id: String): QueueSnapshot? {
        val entry = entries.firstOrNull { it.id == id } ?: return null
        val saved = runCatching {
            json.decodeFromString<QueueSnapshot>(file(id).readText())
        }.getOrNull()
        val session = saved?.session
        if (session != null && session.index in session.tracks.indices && session.positionMs >= 0 &&
            session.tracks.size == entry.count && fingerprint(session) == entry.fingerprint
        ) return saved
        commit(entries - entry)
        return null
    }

    // Publish the new index before pruning. Never delete a snapshot referenced by the last valid index.
    private fun commit(next: List<PreviousQueue>): List<PreviousQueue> {
        if (entries != next) {
            index.replaceTextAtomically(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(PreviousQueue.serializer()), next))
            entries = next
            cleanup()
        }
        return entries
    }

    private fun cleanup() {
        directory.listFiles()?.forEach { f ->
            if (f.extension == "json" && validId(f.nameWithoutExtension) && entries.none { it.id == f.nameWithoutExtension }) f.delete()
        }
    }

    // Metadata refreshes and progress changes are not new queues. Preserve order and duplicate songs.
    private fun fingerprint(session: SavedSession): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(key: String) {
            val bytes = key.toByteArray()
            digest.update(bytes.size.toString().toByteArray())
            digest.update(58.toByte())
            digest.update(bytes)
        }
        add(session.context?.kind?.name.orEmpty())
        add(session.context?.let { it.sourceId ?: it.label }.orEmpty())
        session.tracks.forEach { add(it.key) }
        return java.math.BigInteger(1, digest.digest()).toString(16)
    }

    private fun validId(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

    private companion object { const val LIMIT = 8 }
}
