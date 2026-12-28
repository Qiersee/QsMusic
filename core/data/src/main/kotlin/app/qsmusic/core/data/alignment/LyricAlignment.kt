package app.qsmusic.core.data.alignment

import android.content.Context
import android.net.Uri
import app.qsmusic.core.data.lyrics.withHarmonyTags
import app.qsmusic.core.data.offline.OfflineCache
import app.qsmusic.core.data.replaceTextAtomically
import app.qsmusic.core.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable internal data class TimedPart(val at: Long, val length: Long, val text: String)
@Serializable internal data class TimedRow(
    val at: Long, val length: Long, val text: String, val parts: List<TimedPart>,
    val translation: String?, val speaker: String?,
) {
    fun render() = LyricLine(at, length, text, parts.map { LyricWord(it.at, it.length, it.text) }, translation, speaker)
}
@Serializable internal data class Timings(val generated: Boolean = false, val signature: String, val rows: List<TimedRow>)

data class AlignmentStatus(val key: String? = null, val progress: Int = 0)

@Singleton
class LyricAlignment @Inject constructor(
    @ApplicationContext private val context: Context,
    val models: AlignmentModels,
    private val cache: OfflineCache,
    private val local: app.qsmusic.core.data.local.LocalMusicRepository,
) {
    private val root = File(context.noBackupFilesDir, "word-times")
    private val revision = MutableStateFlow(0)
    val version = revision.asStateFlow()
    private val state = MutableStateFlow(AlignmentStatus())
    val status = state.asStateFlow()
    private val active = MutableStateFlow<String?>(null)
    val displayed = active.asStateFlow()
    private val prefs = context.getSharedPreferences("word-timing", Context.MODE_PRIVATE)
    val showKana = MutableStateFlow(prefs.getBoolean("kana", true))
    fun setKana(enabled: Boolean) {
        prefs.edit().putBoolean("kana", enabled).apply()
        showKana.value = enabled
    }

    val automatic = MutableStateFlow(prefs.getBoolean("auto", false))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private fun dest(track: Track) = File(root, hash(track.key) + ".json")
    private fun signature(track: Track, lyrics: Lyrics) = hash("${track.durationMs}|${track.title}|${lyrics.source}|${lyrics.lines}")

    suspend fun readings(lyrics: Lyrics): Map<String, String> = withContext(Dispatchers.Default) {
        val japanese = AlignmentModel.Japanese
        val lines = lyrics.lines.map { it.text }.distinct()
        if (lines.size !in 1..800 || lines.none { Timing.hasKana(it) }) return@withContext emptyMap()
        models.lock.withLock {
            if (japanese !in models.status.value.installed) return@withLock emptyMap()
            try {
                val reader = KanaReader.load(models.folder(japanese))
                buildMap {
                    for (line in lines) {
                        ensureActive()
                        if (line.length in 1..256 && Timing.hasHan(line)) {
                            val reading = reader.reading(line)
                            if (reading != line) put(line, reading)
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyMap() }
        }
    }

    fun setAutomatic(enabled: Boolean) {
        prefs.edit().putBoolean("auto", enabled).apply()
        automatic.value = enabled
    }

    suspend fun show(track: Track, customEditedAt: Long = 0L, fetch: suspend () -> Lyrics): Lyrics = withContext(Dispatchers.IO) {
        val file = dest(track)
        val saved = synchronized(app.qsmusic.core.data.offline.CacheFiles) {
            if (file.isFile) runCatching {
                Json.decodeFromString<Timings>(file.readText()).also {
                    if (it.generated && System.currentTimeMillis() - file.lastModified() > 3_600_000L) {
                        file.setLastModified(System.currentTimeMillis())
                    }
                }
            }.getOrNull() else null
        }
        currentCoroutineContext().ensureActive()
        val imported = saved != null && file.lastModified() >= customEditedAt &&
            saved.signature == signature(track, Lyrics.Empty)
        val original = if (imported) Lyrics.Empty else fetch()
        currentCoroutineContext().ensureActive()
        val result = saved?.takeIf { imported || it.signature == signature(track, original) }
        active.value = if (result != null) track.key else null
        if (result != null) return@withContext original.copy(
            lines = result.rows.map { it.render() }, isWordSynced = true,
        ).withHarmonyTags()
        if (automatic.value && !original.isWordSynced && original.lines.isNotEmpty() &&
            !prefs.getBoolean(file.name, false)) {
            val installed = models.status.first { it.ready }.installed
            val neriReady = AlignmentModel.ExecuTorch in installed && AlignmentModel.NeriLyricAlign in installed
            val legacyReady = AlignmentModel.Runtime in installed &&
                Timing.model(original.lines.joinToString { it.text }) in installed
            if ((neriReady || legacyReady) && state.value.key == null) {
                if (track.source == Source.Local || cache.isCached(track)) {
                    start(track, original, null, silent = true)
                } else if (track.durationMs > 0 && local.hasPermission()) {
                    val recording = local.tracks.value.singleOrNull { other ->
                        Timing.sameRecording(track, other)
                    }
                    recording?.let { app.qsmusic.core.data.local.LocalMusicRepository.contentUri(it.id) }?.let {
                        start(track, original, null, silent = true, reference = it)
                    }
                }
            }
        }
        original
    }

    fun restore(track: Track) {
        scope.launch(Dispatchers.IO) {
            val file = dest(track)
            if (synchronized(app.qsmusic.core.data.offline.CacheFiles) { !file.exists() || file.delete() }) {
                prefs.edit().putBoolean(file.name, true).apply()
                active.value = null
                revision.update { it + 1 }
            }
        }
    }

    @Synchronized fun cancel() { job?.cancel() }

    @Synchronized fun start(track: Track, original: Lyrics, input: Uri?, silent: Boolean = false, reference: Uri? = null) {
        if (job?.isCompleted == false) return
        job = scope.launch {
            state.value = AlignmentStatus(track.key)
            var message = 13
            try {
                val raw = if (input == null) null else withContext(Dispatchers.IO) {
                    require(input.scheme == "content")
                    requireNotNull(context.contentResolver.openInputStream(input)).bufferedReader().use { reader ->
                        val result = StringBuilder()
                        val block = CharArray(4096)
                        while (true) {
                            val count = reader.read(block)
                            if (count < 0) break
                            require(result.length + count <= 65536)
                            result.append(block, 0, count)
                        }
                        result.toString().removePrefix("\uFEFF")
                    }
                }
                val parsed = raw?.let { LyricsParser.fromNetease(it, null, null).lines } ?: original.lines
                val timed = parsed.isNotEmpty() && (parsed.size == 1 || parsed.any { it.startMs > 0 })
                val lines = if (parsed.isNotEmpty()) parsed else raw.orEmpty().lineSequence().map { it.trim() }
                    .filter { it.isNotEmpty() }.map { LyricLine(0, 0, it) }.toList()
                require(lines.size in 1..800)
                val installed = models.status.first { it.ready }.installed
                val useNeri = AlignmentModel.ExecuTorch in installed && AlignmentModel.NeriLyricAlign in installed
                val legacyModel = if (!useNeri) Timing.model(lines.joinToString { it.text }) else null
                val useLegacy = !useNeri && AlignmentModel.Runtime in installed && legacyModel != null && legacyModel in installed
                if (!useNeri && !useLegacy) {
                    message = if (AlignmentModel.ExecuTorch !in installed) 29 else 30
                    return@launch
                }
                val audio = withContext(Dispatchers.IO) { decodeAudio(context, cache, track, reference) }
                if (reference != null && track.durationMs > 0 && kotlin.math.abs(track.durationMs - audio.size / 16L) > 3000L) {
                    message = 26
                    return@launch
                }
                val aligned = models.lock.withLock {
                    if (useNeri) {
                        check(AlignmentModel.ExecuTorch in models.status.value.installed && AlignmentModel.NeriLyricAlign in models.status.value.installed)
                        try {
                            models.loadExecuTorch()
                        } catch (_: Exception) {
                            message = 28
                            return@launch
                        }
                        app.qsmusic.core.data.alignment.neri.NeriWordAligner(models.folder(AlignmentModel.NeriLyricAlign))
                            .align(audio, lines, timed) { state.value = AlignmentStatus(track.key, it) }
                    } else {
                        val model = requireNotNull(legacyModel)
                        check(model in models.status.value.installed)
                        try {
                            models.loadRuntime()
                        } catch (_: Exception) {
                            message = 28
                            return@launch
                        }
                        WordAligner(models.folder(model)).use { aligner ->
                            aligner.align(audio, model, lines, timed) { state.value = AlignmentStatus(track.key, it) }
                        }
                    }
                }
                ensureActive()
                check(aligned.any { it.words.isNotEmpty() })
                val result = Timings(input == null, signature(track, if (input == null) original else Lyrics.Empty), aligned.map { line ->
                    TimedRow(line.startMs, line.durationMs, line.text, line.words.map {
                        TimedPart(it.startMs, it.durationMs, it.text)
                    }, line.translation, line.speaker)
                })
                withContext(Dispatchers.IO) {
                    root.mkdirs()
                    val file = dest(track)
                    synchronized(app.qsmusic.core.data.offline.CacheFiles) {
                        file.replaceTextAtomically(Json.encodeToString(result))
                    }
                    prefs.edit().remove(file.name).apply()
                }
                message = 16
                revision.update { it + 1 }
            } catch (_: MissingAudio) {
                message = 17
            } catch (e: CancellationException) {
                message = -1
                throw e
            } catch (_: Exception) {
                message = 13
            } catch (_: LinkageError) {
                message = 13
            } finally {
                state.value = AlignmentStatus()
                if (!silent && message >= 0) withContext(NonCancellable + Dispatchers.Main) {
                    val zh = context.resources.configuration.locales[0].language == "zh"
                    val toastText = when (message) {
                        29 -> if (zh) "请先在「设置 → 端侧模型」安装 ExecuTorch 运行时与逐字歌词对齐模型" else "Install ExecuTorch runtime and Word-Sync Lyrics model in Settings → On-Device Models"
                        30 -> if (zh) "请先在「设置 → 端侧模型」下载逐字歌词对齐模型" else "Download the Word-Sync Lyrics model in Settings → On-Device Models"
                        else -> context.resources.getStringArray(
                            when (message) {
                                26 -> app.qsmusic.core.data.R.array.lyric_extras
                                27, 28 -> app.qsmusic.core.data.R.array.engine_labels
                                else -> app.qsmusic.core.data.R.array.alignment_labels
                            }
                        )[when (message) { 26 -> 4; 27 -> 1; 28 -> 2; else -> message }]
                    }
                    app.qsmusic.core.model.PhoneNotices.show(toastText, app.qsmusic.core.model.PhoneNotices.Kind.Lyrics)
                }
            }
        }
    }
}
