package app.qsmusic.core.data.alignment

import android.content.Context
import android.net.Uri
import app.qsmusic.core.data.AppLanguage
import app.qsmusic.core.data.log.Engine
import app.qsmusic.core.data.log.PlaybackTrace
import app.qsmusic.core.data.log.Step
import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.data.lyrics.withHarmonyTags
import app.qsmusic.core.data.offline.OfflineCache
import app.qsmusic.core.data.offline.CacheFiles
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
@Serializable internal data class Timings(val generated: Boolean = false, val signature: String, val rows: List<TimedRow>, val recording: RecordingInfo? = null)

data class AlignmentStatus(val key: String? = null, val progress: Int = 0, val preparing: Boolean = false)

@Singleton
class LyricAlignment @Inject constructor(
    @ApplicationContext private val context: Context,
    val models: AlignmentModels,
    private val cache: OfflineCache,
    private val local: app.qsmusic.core.data.local.LocalMusicRepository,
) {
    private val root = File(context.noBackupFilesDir, "word-times")
    private val revision = CacheFiles.timingVersion
    val version = revision.asStateFlow()
    private val state = MutableStateFlow(AlignmentStatus())
    val status = state.asStateFlow()
    private val active = MutableStateFlow<String?>(null)
    val displayed = active.asStateFlow()
    private val prefs = context.getSharedPreferences("word-timing", Context.MODE_PRIVATE)
    private val keep = MutableStateFlow(prefs.getBoolean("remember-timings", true))
    val rememberTimings = keep.asStateFlow()
    private val memories = LyricMemories(root)
    @Volatile private var currentKey: String? = null
    private var transient: Pair<String, Timings>? = null

    fun setRememberTimings(enabled: Boolean) {
        prefs.edit().putBoolean("remember-timings", enabled).apply()
        keep.value = enabled
    }

    suspend fun memories(history: List<Track>, queue: List<Track>) = withContext(Dispatchers.IO) {
        memories.list { history.asSequence() + queue.asSequence() + local.tracks.value.asSequence() }
    }

    suspend fun deleteMemories(entries: List<LyricMemory>): Int = withContext(Dispatchers.IO) {
        val deleted = memories.remove(entries)
        active.value?.let { key ->
            if (hash(key) + ".json" in deleted) active.compareAndSet(key, null)
        }
        deleted.size
    }

    private fun selectTrack(key: String?) = synchronized(CacheFiles) {
        currentKey = key
        if (transient?.first != key) transient = null
    }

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
        if (!lyrics.supportsKanaReadings()) return@withContext emptyMap()
        val lines = lyrics.lines.map { it.text }.distinct()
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

    private val network = MutableStateFlow(AlignmentNetwork(
        wifi = prefs.getBoolean("temporary-wifi", true),
        metered = prefs.getBoolean("temporary-metered", false),
    ))
    val temporaryNetwork = network.asStateFlow()

    fun setTemporaryNetwork(next: AlignmentNetwork) {
        prefs.edit().putBoolean("temporary-wifi", next.wifi).putBoolean("temporary-metered", next.metered).apply()
        network.value = next
    }

    /** Only real playback can start background work. Opening the sheet or restoring a paused queue cannot. */
    suspend fun observePlayback(playback: StateFlow<PlaybackState>, repository: LyricsRepository) {
        val playing = playback.onEach { if (currentKey != it.track?.key) selectTrack(it.track?.key) }.map { if (it.isPlaying) it.track else null }.distinctUntilChangedBy { it?.key }
        combine(playing, automatic, network, models.status.map { it.installed }.distinctUntilChanged()) {
                track, enabled, policy, installed ->
            if (enabled && track != null && (AlignmentModel.ExecuTorch in installed &&
                AlignmentModel.NeriLyricAlign in installed || AlignmentModel.Runtime in installed)) track to policy else null
        }.distinctUntilChanged().collectLatest { request ->
            val track = request?.first ?: return@collectLatest
            val playbackJob = currentCoroutineContext().job
            delay(5000)
            try {
                val launched = withContext(Dispatchers.IO) {
                    if (prefs.getBoolean(dest(track).name, false)) return@withContext null
                    val words = show(track, repository.customEditTime(track.key), overlayOnly = true) {
                        repository.lyricsFor(track)
                    }
                    if (words.isWordSynced || words.lines.isEmpty()) return@withContext null
                    val reference = if (track.source != Source.Local && !cache.isCached(track) &&
                        track.durationMs > 0 && local.hasPermission()) {
                        local.tracks.value.singleOrNull { Timing.sameRecording(track, it) }?.let {
                            app.qsmusic.core.data.local.LocalMusicRepository.contentUri(it.id)
                        }
                    } else null
                    if (reference == null && track.source != Source.Local && !track.source.supportsCache) return@withContext null
                    ensureActive()
                    if (playback.value.track?.key != track.key || !playback.value.isPlaying) return@withContext null
                    synchronized(this@LyricAlignment) {
                        if (job?.isCompleted == false) null else {
                            start(track, words, null, silent = true, reference = reference, parent = playbackJob)
                            job
                        }
                    }
                }
                try { launched?.join() } finally { launched?.cancel() }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* A failed automatic lookup must not stop later songs. */ }
        }
    }

    private suspend fun audioFor(
        track: Track, reference: Uri?, silent: Boolean, trace: PlaybackTrace,
    ): FloatArray = withContext(Dispatchers.IO) {
        if (reference != null || track.source == Source.Local) {
            return@withContext decodeAudio(context, cache, track, reference)
        }
        if (!track.source.supportsCache) throw MissingAudio()
        cache.awaitAlignmentCopy(track)
        val copies = cache.alignmentCopies(track)
        for ((index, resource) in copies.withIndex()) {
            ensureActive()
            try {
                val pcm = decodeAudio(context, cache, track, resource = resource)
                if (TemporaryAudio.matchesDuration(track.durationMs, pcm.size / 16L)) {
                    trace.mark(Step.STREAM, ResultCode.OK, index)
                    return@withContext pcm
                }
                trace.mark(Step.STREAM, ResultCode.MISMATCH, index)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { trace.mark(Step.STREAM, ResultCode.DECODER, index) }
        }
        // Manual generation explicitly requests this one song. Background downloads require automatic mode.
        fun allowed() = (!silent || automatic.value) && network.value.allowedNow(context)
        if (!allowed()) {
            if (copies.isNotEmpty()) throw AudioDecodeFailed()
            throw AlignmentNetworkDenied()
        }
        trace.mark(Step.STREAM, ResultCode.BEGIN)
        TemporaryAudio.use(context.cacheDir) { file ->
            try {
                val complete = withTimeoutOrNull(180000L) {
                    cache.temporaryAlignmentCopy(track, file, ::allowed) {
                        state.value = AlignmentStatus(track.key, it, preparing = true)
                    }
                    true
                }
                if (complete != true) throw app.qsmusic.core.data.offline.CacheFillFailed()
            } catch (e: CancellationException) { throw e }
            catch (e: AlignmentNetworkDenied) { throw e }
            catch (_: Exception) { throw app.qsmusic.core.data.offline.CacheFillFailed() }
            ensureActive()
            state.value = AlignmentStatus(track.key)
            val pcm = try { decodeAudio(context, cache, track, temporary = file.fd) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { throw AudioDecodeFailed() }
            if (!TemporaryAudio.matchesDuration(track.durationMs, pcm.size / 16L)) throw AudioDecodeFailed()
            trace.mark(Step.STREAM, ResultCode.OK, -1)
            pcm
        }
    }

    fun setAutomatic(enabled: Boolean) {
        prefs.edit().putBoolean("auto", enabled).apply()
        automatic.value = enabled
    }

    suspend fun show(track: Track, customEditedAt: Long = 0L, overlayOnly: Boolean = false, fetch: suspend () -> Lyrics): Lyrics = withContext(Dispatchers.IO) {
        val file = dest(track)
        val saved = synchronized(app.qsmusic.core.data.offline.CacheFiles) {
            transient?.takeIf { it.first == track.key }?.second ?: if (file.isFile) runCatching {
                Json.decodeFromString<Timings>(file.readText()).also {
                    if (it.generated && System.currentTimeMillis() - file.lastModified() > 3_600_000L) {
                        file.setLastModified(System.currentTimeMillis())
                    }
                }
            }.getOrNull() else null
        }
        currentCoroutineContext().ensureActive()
        val restored = saved?.let { AlignmentTimeline.restore(Lyrics.Empty, it.rows.map { row -> row.render() }) }
        val imported = restored != null && !saved.generated &&
            file.lastModified() >= customEditedAt && saved.signature == signature(track, Lyrics.Empty)
        val original = if (imported) Lyrics.Empty else fetch()
        currentCoroutineContext().ensureActive()
        val result = restored?.takeIf { imported || saved.signature == signature(track, original) }
        if (!overlayOnly) active.value = if (result != null) track.key else null
        if (result != null) return@withContext original.copy(
            lines = result.lines, isWordSynced = true, untimed = false,
        ).withHarmonyTags()
        original
    }

    fun restore(track: Track) {
        scope.launch(Dispatchers.IO) {
            val file = dest(track)
            if (synchronized(CacheFiles) {
                    if (transient?.first == track.key) {
                        transient = null
                        true
                    } else !file.exists() || file.delete()
                }) {
                prefs.edit().putBoolean(file.name, true).apply()
                active.value = null
                revision.update { it + 1 }
            }
        }
    }

    @Synchronized fun cancel() { job?.cancel() }

    @Synchronized fun start(track: Track, original: Lyrics, input: Uri?, silent: Boolean = false, reference: Uri? = null, parent: Job? = null) {
        if (job?.isCompleted == false) return
        job = scope.launch(parent ?: kotlin.coroutines.EmptyCoroutineContext) {
            state.value = AlignmentStatus(track.key)
            val trace = PlaybackTrace(Engine.LyricAlignment)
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
                val timed = (raw != null || !original.untimed) && AlignmentTimeline.hasAnchors(parsed)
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
                trace.mark(Step.START, ResultCode.BEGIN)
                val audio = audioFor(track, reference, silent, trace)
                trace.mark(Step.MATCH, ResultCode.BEGIN)
                if (reference != null && track.durationMs > 0 && kotlin.math.abs(track.durationMs - audio.size / 16L) > 3000L) {
                    message = 26
                    return@launch
                }
                val predicted = models.lock.withLock {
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
                val aligned = checkNotNull(AlignmentTimeline.reconcile(lines, predicted, timed, audio.size / 16L))
                check(AlignmentTimeline.restore(original, aligned) != null)
                ensureActive()
                val result = Timings(input == null, signature(track, if (input == null) original else Lyrics.Empty), aligned.map { line ->
                    TimedRow(line.startMs, line.durationMs, line.text, line.words.map {
                        TimedPart(it.startMs, it.durationMs, it.text)
                    }, line.translation, line.speaker)
                }, if (input == null) track.recordingInfo(System.currentTimeMillis()) else null)
                withContext(Dispatchers.IO) {
                    ensureActive()
                    root.mkdirs()
                    val file = dest(track)
                    synchronized(CacheFiles) {
                        ensureActive()
                        if (result.generated && !keep.value) {
                            if (currentKey != track.key) throw CancellationException()
                            transient = track.key to result
                        } else {
                            file.replaceTextAtomically(Json.encodeToString(result))
                            if (transient?.first == track.key) transient = null
                        }
                    }
                    prefs.edit().remove(file.name).apply()
                }
                message = 16
                revision.update { it + 1 }
            } catch (_: AlignmentNetworkDenied) {
                message = 32
            } catch (_: AudioDecodeFailed) {
                message = 33
            } catch (_: app.qsmusic.core.data.offline.CacheFillFailed) {
                message = 31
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
                trace.mark(Step.STOP, when (message) {
                    16 -> ResultCode.OK
                    -1 -> ResultCode.CANCELLED
                    32 -> ResultCode.DENIED
                    33 -> ResultCode.DECODER
                    else -> ResultCode.ERROR
                }, message)
                state.value = AlignmentStatus()
                if (!silent && message >= 0) withContext(NonCancellable + Dispatchers.Main) {
                    val resources = AppLanguage.localized(context).resources
                    val zh = resources.configuration.locales[0].language == "zh"
                    val toastText = when (message) {
                        31 -> resources.getString(app.qsmusic.core.data.R.string.align_incomplete)
                        32 -> resources.getString(app.qsmusic.core.data.R.string.align_network)
                        33 -> resources.getString(app.qsmusic.core.data.R.string.align_decode)
                        29 -> if (zh) "请先在「设置 → 端侧模型」安装 ExecuTorch 运行时与逐字歌词对齐模型" else "Install ExecuTorch runtime and Word-Sync Lyrics model in Settings → On-Device Models"
                        30 -> if (zh) "请先在「设置 → 端侧模型」下载逐字歌词对齐模型" else "Download the Word-Sync Lyrics model in Settings → On-Device Models"
                        else -> resources.getStringArray(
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
