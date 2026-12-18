package app.qsmusic.core.data.backup

import android.app.LocaleManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.LocaleList
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.data.player.PlaybackMemory
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.Track
import app.qsmusic.core.recommend.RecommendDatabase
import app.qsmusic.core.recommend.RecommendationEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

@Singleton
class LocalBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val memory: PlaybackMemory,
    private val lyrics: LyricsRepository,
    private val library: LibraryRepository,
    private val database: RecommendDatabase,
    private val recommendations: RecommendationEngine,
) {
    private val lock = Mutex()
    private val locales = context.getSystemService(LocaleManager::class.java)
    private val covers = File(context.filesDir, "covers")
    private val groups = listOf("search_history", "library_order", "lyric_offsets", "lyric_providers", "playlist_covers")
    private val historyCodec = ListSerializer(Track.serializer())

    private fun prefs(group: String) = context.getSharedPreferences(group, Context.MODE_PRIVATE)

    private fun snapshot() = groups.associateWith { group ->
        prefs(group).all.filterKeys { key ->
            when (group) {
                "search_history" -> key == "items"
                "library_order" -> key == "ids" || key == "likedIds"
                else -> true
            }
        }.mapValues { it.value.toString() }
    }

    private fun writePrefs(data: Map<String, Map<String, String>>) {
        for (group in groups) {
            val edit = prefs(group).edit().clear()
            data.getValue(group).forEach { (key, value) ->
                if (group == "lyric_offsets") edit.putLong(key, value.toLong())
                else edit.putString(key, value)
            }
            check(edit.commit())
        }
    }

    private fun Map<String, String>.json() = JsonObject(mapValues { JsonPrimitive(it.value) })

    private suspend fun transfer(uri: Uri, block: suspend (File) -> Unit) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        lock.withLock {
            val work = File(context.cacheDir, "backup-" + UUID.randomUUID())
            check(work.mkdir())
            try { memory.historyLoaded.join(); block(work) } finally { work.deleteRecursively() }
        }
    }

    suspend fun export(uri: Uri) = transfer(uri) { work ->
        val entries = linkedMapOf<String, File>()
        val data = snapshot().toMutableMap()
        val images = mutableMapOf<String, String>()
        data.getValue("playlist_covers").forEach { (id, path) ->
            val file = File(path).canonicalFile
            if (file.parentFile == covers.canonicalFile && file.isFile) {
                val entry = "cover-" + images.size + ".img"
                entries[entry] = file
                images[id] = entry
            }
        }
        data["playlist_covers"] = images
        val preferences = settings.backupPreferences()
        val info = buildJsonObject {
            put("format", "QsMusic-1")
            put("language", locales?.applicationLocales?.toLanguageTags().orEmpty())
            put("settings", preferences.json())
            put("history", Json.encodeToJsonElement(historyCodec, memory.history.value))
            data.forEach { (key, value) -> put(key, value.json()) }
        }
        entries["qsmusic.json"] = File(work, "data").apply { writeText(info.toString()) }
        entries["listening.bin"] = File(work, "stats").also { ListeningBackup.write(database.readableDatabase, it) }
        val archive = File(work, "backup.zip")
        archive.outputStream().use { BackupArchive.write(entries, it) }
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
            archive.inputStream().use { check(it.copyTo(out) == archive.length()) }
        }
    }

    suspend fun restore(uri: Uri) = transfer(uri) { work ->
        val entries = checkNotNull(context.contentResolver.openInputStream(uri)).use { BackupArchive.unpack(it, work) }
        val info = Json.parseToJsonElement(entries.getValue("qsmusic.json").readText()).jsonObject
        require(info["format"] == JsonPrimitive("QsMusic-1"))
        fun strings(name: String) = info.getValue(name).jsonObject.mapValues { (key, value) ->
            require(key.length <= 4096 && value.jsonPrimitive.isString)
            value.jsonPrimitive.content
        }
        val language = info.getValue("language").jsonPrimitive.content
        require(language in setOf("", "zh-Hans", "zh-Hant", "en", "de", "fr", "es", "pt", "ru", "ko", "ja"))
        val history = Json.decodeFromJsonElement(historyCodec, info.getValue("history"))
        require(history.size <= 300 && history.all { it.id.isNotBlank() })
        require(history.distinctBy { it.key }.size == history.size)
        val preferences = strings("settings")
        val data = groups.associateWith { strings(it) }.toMutableMap()
        require(data.getValue("search_history").keys.all { it == "items" })
        require(data.getValue("library_order").keys.all { it == "ids" || it == "likedIds" })
        require(data.getValue("lyric_offsets").values.all { it.toLong() in -30000L..30000L })
        data.getValue("lyric_providers").values.forEach { LyricsRepository.LyricProvider.valueOf(it) }
        val images = data.getValue("playlist_covers")
        require(images.values.toSet() == entries.keys.filter { it.startsWith("cover-") }.toSet())
        require(images.size == entries.size - 2)
        val previous = snapshot()
        val previousSettings = settings.backupPreferences()
        val previousHistory = memory.history.value
        val created = mutableListOf<File>()
        withContext(NonCancellable) {
            var writing = false
            try {
                data["playlist_covers"] = images.mapValues { (_, entry) ->
                    val source = entries.getValue(entry)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(source.absolutePath, bounds)
                    require(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768)
                    val target = File(covers, UUID.randomUUID().toString() + ".jpg")
                    created.add(target)
                    source.copyTo(target)
                    target.absolutePath
                }
                settings.restorePreferences(preferences)
                ListeningBackup.restore(database.writableDatabase, entries.getValue("listening.bin")) {
                    writing = true
                    writePrefs(data)
                    memory.replaceHistory(history)
                }
            } catch (e: Exception) {
                if (writing) {
                    runCatching { writePrefs(previous) }.exceptionOrNull()?.let(e::addSuppressed)
                    runCatching { memory.replaceHistory(previousHistory) }.exceptionOrNull()?.let(e::addSuppressed)
                }
                created.forEach { it.delete() }
                runCatching { settings.restorePreferences(previousSettings) }.exceptionOrNull()?.let(e::addSuppressed)
                throw e
            }
            previous.getValue("playlist_covers").values.map(::File).filter {
                it.parentFile == covers && it.isFile
            }.forEach { it.delete() }
            lyrics.reloadPreferences()
            recommendations.reloadAfterRestore()
            library.notifyBackupRestored()
            locales?.applicationLocales = LocaleList.forLanguageTags(language)
        }
    }
}
