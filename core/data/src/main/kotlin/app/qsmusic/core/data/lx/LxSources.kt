package app.qsmusic.core.data.lx

import android.content.Context
import android.net.Uri
import androidx.javascriptengine.JavaScriptSandbox
import app.qsmusic.core.data.MemoryLru
import app.qsmusic.core.data.replaceTextAtomically
import app.qsmusic.core.model.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class LxEntry(
    val id: String, val name: String, val version: String,
    val platforms: Map<String, List<String>>, val enabled: Set<String>,
    val active: Boolean = true,
    val scriptId: String = id,
    val preferredTier: String? = null,
    val note: String = "",
) {
    val source: Source? get() = LxSource.platforms.entries.firstOrNull { it.value in platforms }?.key
    val tiers: List<String> get() = platforms.values.singleOrNull().orEmpty()

    internal fun split(): List<LxEntry> {
        if (platforms.size <= 1) return listOf(this)
        return LxSource.platforms.entries.filter { it.value in platforms }.mapIndexed { index, (catalog, code) ->
            val childId = if (index == 0) id else UUID.nameUUIDFromBytes("$id/$code".toByteArray()).toString()
            copy(id = childId, name = "${name.take(44)} · ${catalog.label}", scriptId = scriptId,
                platforms = mapOf(code to platforms.getValue(code)), enabled = setOf(code),
                active = active && code in enabled)
        }
    }

    internal fun quality(default: AudioQuality) = when (preferredTier) {
        "128k" -> AudioQuality.Standard
        "320k" -> AudioQuality.Exhigh
        "flac" -> AudioQuality.Lossless
        "flac24bit" -> AudioQuality.HiRes
        else -> default
    }

    fun supports(source: Source) = active && LxSource.platforms[source] in enabled
}

fun List<Track>.withLx(id: String?): List<Track> =
    if (id == null) this else map { it.copy(lxId = id) }

enum class ImportStage { Read, Network, Script, Platforms, Save }
class LxImportError(val stage: ImportStage, cause: Exception) : Exception(cause) {
    val diagnostic: String? = when (cause) {
        is LxNetwork.HttpFailure -> "HTTP ${cause.status}"
        is LxNetwork.DestinationDenied -> "DNS / IP"
        is java.net.UnknownHostException -> "DNS"
        is javax.net.ssl.SSLException -> "TLS"
        is java.io.InterruptedIOException -> "Timeout"
        is java.net.ConnectException -> "TCP"
        is LxNetwork.ScriptTooLarge -> "> 512 KiB"
        is LxNetwork.InvalidScript -> "HTML / JS"
        is java.nio.charset.CharacterCodingException -> "UTF-8"
        is IllegalArgumentException, is IllegalStateException -> if (stage == ImportStage.Network) "URL" else null
        else -> null
    }
}

object LxSources {
    val platforms = LxSource.platforms
    private val tracks = MemoryLru<Track>(512)
    private val state = MutableStateFlow<List<LxEntry>>(emptyList())
    val entries = state.asStateFlow()
    private lateinit var directory: File
    private val file get() = File(directory, "index.json")

    @Synchronized fun init(context: Context) {
        if (::directory.isInitialized) return
        directory = File(context.noBackupFilesDir, "lx")
        if (file.isFile) state.value = runCatching {
            Json.decodeFromString<List<LxEntry>>(file.readText())
                .filter { script(it.scriptId).isFile }.flatMap { it.split() }
        }.getOrDefault(emptyList())
    }

    private fun script(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(directory, "$id.js")
    }

    private fun save(next: List<LxEntry>) {
        file.replaceTextAtomically(Json.encodeToString(next))
        state.value = next
    }

    fun isImportLink(input: String) = LxNetwork.normalizeLink(input).startsWith("https://", true)

    fun supported() = runCatching { JavaScriptSandbox.isSupported() }.getOrDefault(false)

    suspend fun install(context: Context, uri: Uri?, url: String, alias: String = "") = withContext(Dispatchers.IO) {
        suspend fun <T> step(stage: ImportStage, block: suspend () -> T): T = try {
            block()
        } catch (e: Exception) {
            ensureActive()
            throw LxImportError(if (stage == ImportStage.Script && e is UnsupportedOperationException)
                ImportStage.Platforms else stage, e)
        }
        init(context)
        val raw = if (uri != null) step(ImportStage.Read) {
            require(uri.scheme == "content")
            LxNetwork.text(requireNotNull(context.contentResolver.openInputStream(uri)))
        } else step(ImportStage.Network) { LxNetwork.download(url.trim()) }
        val info = LxSource.metadata(raw)
        val name = alias.trim().ifBlank { info["name"].orEmpty().trim() }
            .ifBlank { (uri ?: Uri.parse(url)).lastPathSegment?.substringAfterLast('/')?.removeSuffix(".js").orEmpty() }
            .ifBlank { "LX Music" }.take(64)
        val caps = step(ImportStage.Script) { LxRuntime.evaluate(context, raw).capabilities }
        step(ImportStage.Save) { synchronized(this@LxSources) {
            check(state.value.distinctBy { it.scriptId }.size < 24)
            check(directory.isDirectory || directory.mkdirs())
            val entry = LxEntry(UUID.randomUUID().toString(), name, info["version"].orEmpty(), caps, caps.keys)
            val dest = script(entry.id)
            dest.replaceTextAtomically(raw)
            try { save(entry.split() + state.value) } catch (e: Exception) { dest.delete(); throw e }
        } }
    }

    suspend fun reorder(ids: List<String>) = withContext(Dispatchers.IO) {
        synchronized(this@LxSources) {
            val entries = state.value.associateBy { it.id }
            val enabled = entries.values.filter { it.active && it.enabled.isNotEmpty() }.map { it.id }.toSet()
            if (ids.size != enabled.size || ids.toSet() != enabled) return@synchronized
            val order = ids.iterator()
            save(entries.values.map { if (it.id in enabled) entries.getValue(order.next()) else it })
        }
    }

    suspend fun configure(
        id: String, name: String? = null, active: Boolean? = null,
        note: String? = null, tier: String? = null,
    ) = withContext(Dispatchers.IO) {
        synchronized(this@LxSources) {
            val list = state.value.toMutableList()
            val i = list.indexOfFirst { it.id == id }
            val old = list[i]
            list[i] = old.copy(name = name?.trim()?.takeIf { it.isNotEmpty() }?.take(64) ?: old.name,
                note = note?.trim()?.take(100) ?: old.note,
                preferredTier = if (tier == null) old.preferredTier else tier.takeIf { it in old.tiers },
                active = active ?: old.active, enabled = if (active == true && old.enabled.isEmpty()) old.platforms.keys else old.enabled)
            save(list)
        }
    }

    suspend fun edit(id: String, remove: Boolean = false) = withContext(Dispatchers.IO) {
        synchronized(this@LxSources) {
            val list = state.value.toMutableList()
            val entry = list.first { it.id == id }
            if (remove) {
                list.remove(entry)
                save(list)
                if (list.none { it.scriptId == entry.scriptId }) script(entry.scriptId).delete()
            } else {
                list.remove(entry)
                list.add(0, entry)
                save(list)
            }
            Unit
        }
    }

    internal fun remember(track: Track) {
        if (track.source in platforms) tracks[track.key] = track
    }

    internal fun urls(context: Context, source: Source, id: String, quality: AudioQuality, preferred: String? = null, manual: Boolean = false) = sequence {
        val platform = platforms[source] ?: return@sequence
        val track = tracks[source.name.lowercase() + ":" + id] ?: Track(source, id, "", emptyList(), "", null, 0)
        val deadline = android.os.SystemClock.elapsedRealtime() + 10500L
        for (entry in entries.value.sortedByDescending { it.id == preferred }) {
            if (!entry.active) continue
            val effective = if (manual) quality else entry.quality(quality)
            if (platform !in entry.enabled || entry !in entries.value ||
                LxSource.request(track, effective, entry.platforms) == null) continue
            val remaining = deadline - android.os.SystemClock.elapsedRealtime()
            if (remaining <= 0) break
            val url = try {
                val raw = script(entry.scriptId).readText()
                runBlocking { withTimeoutOrNull(remaining) { LxRuntime.evaluate(context, raw, track, effective).url } }
            } catch (_: Exception) { null }
            if (url != null && entry in entries.value) yield(url)
        }
    }
}
