package app.qsmusic.core.data.offline

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.data.youtube.YouTubeStreams
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.DownloadFormat
import app.qsmusic.core.model.DownloadItem
import app.qsmusic.core.model.DownloadStatus
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import app.qsmusic.core.model.supportsOffline
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflineDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val kugou: KugouApi,
    private val qq: QqMusicApi,
    private val youtube: YouTubeStreams,
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
    @AppScope private val scope: CoroutineScope,
) {
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.OfflineDownloads) }.readTimeout(30, TimeUnit.SECONDS).build()
    private val store = File(context.filesDir, "downloads.json")
    private val gate = Semaphore(2)
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val pending = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val changes = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val loaded = load().map {
                if (it.status == DownloadStatus.Done || it.status == DownloadStatus.Failed) it
                else it.copy(status = DownloadStatus.Failed, error = UiText.DownloadInterrupted())
            }
            _items.update { current ->
                val ids = current.mapTo(hashSetOf()) { it.id }
                current + loaded.filter { ids.add(it.id) }
            }
            for (signal in changes) runCatching { writeSnapshot() }
        }
    }

    fun canDownload(track: Track) = track.source.supportsOffline

    fun isDownloaded(track: Track) = _items.value.any { it.track.key == track.key && it.status == DownloadStatus.Done }

    fun isActive(track: Track) = _items.value.any {
        it.track.key == track.key && (it.status == DownloadStatus.Queued || it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Converting)
    }

    fun enqueue(tracks: List<Track>, format: DownloadFormat? = null): Int {
        val added = tracks.distinctBy { it.key }.filter { canDownload(it) && !isActive(it) && pending.add(it.key) }
        if (added.isEmpty()) return 0
        scope.launch {
            val fmt = try { format ?: settings.currentSettings().downloadFormat } catch (e: Exception) {
                added.forEach { pending.remove(it.key) }
                throw e
            }
            val now = System.currentTimeMillis()
            val created = added.mapIndexed { i, t -> DownloadItem(UUID.randomUUID().toString(), t, fmt, DownloadStatus.Queued, createdAt = now + i) }
            _items.update { created.reversed() + it }
            added.forEach { pending.remove(it.key) }
            persist()
            DownloadService.start(context)
            created.forEach(::launchJob)
        }
        return added.size
    }

    private val cancelCoordinator = DownloadCancelCoordinator()

    fun retry(id: String) {
        val item = _items.value.firstOrNull { it.id == id && it.status == DownloadStatus.Failed } ?: return
        cancelCoordinator.reset(id)
        change(id) { it.copy(status = DownloadStatus.Queued, progress = 0f, error = null) }
        DownloadService.start(context)
        persist()
        launchJob(item)
    }

    fun cancel(id: String): CancelDownloadResult {
        val current = _items.value.firstOrNull { it.id == id }
        val result = cancelCoordinator.requestCancel(id, current?.status) {
            jobs.remove(id)?.cancel()
            _items.update { list -> list.filterNot { it.id == id && it.status != DownloadStatus.Done } }
            persist()
        }
        return result
    }

    fun remove(id: String, deleteFile: Boolean) {
        jobs.remove(id)?.cancel()
        val item = _items.value.firstOrNull { it.id == id } ?: return
        _items.update { list -> list.filterNot { it.id == id } }
        persist()
        if (deleteFile) item.fileUri?.let { uri ->
            scope.launch(Dispatchers.IO) { runCatching { context.contentResolver.delete(Uri.parse(uri), null, null) } }
        }
    }

    fun clearFinished() {
        _items.update { list -> list.filterNot { it.status == DownloadStatus.Done || it.status == DownloadStatus.Failed } }
        persist()
    }

    val running: Boolean get() = _items.value.any { it.status == DownloadStatus.Queued || it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Converting }

    private fun launchJob(item: DownloadItem) {
        val task = scope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            gate.withPermit {
                runCatching { download(item) }
                    .onSuccess { (uri, name, size) ->
                        change(item.id) { it.copy(status = DownloadStatus.Done, progress = 1f, fileUri = uri, fileName = name, sizeBytes = size, error = null) }
                    }
                    .onFailure { e ->
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        change(item.id) { it.copy(status = DownloadStatus.Failed, error = e.message ?: UiText.DownloadFailed()) }
                    }
            }
        }
        jobs[item.id] = task
        task.invokeOnCompletion {
            jobs.remove(item.id, task)
            persist()
        }
        task.start()
    }

    private fun change(id: String, block: (DownloadItem) -> DownloadItem) =
        _items.update { list -> list.map { if (it.id == id) block(it) else it } }

    private suspend fun download(item: DownloadItem): Triple<String, String, Long> {
        val track = item.track
        val s = settings.settings.first()
        val quality = when (item.format) {
            DownloadFormat.Flac -> maxOf(s.downloadQuality, AudioQuality.Lossless)
            DownloadFormat.Mp3, DownloadFormat.M4a -> minOf(s.downloadQuality, AudioQuality.Exhigh)
            DownloadFormat.Original -> s.downloadQuality
        }
        change(item.id) { it.copy(status = DownloadStatus.Downloading, progress = 0f) }
        val (url, headers) = streamUrl(track, quality) ?: error(UiText.NoStreamAvailableCheckYourSignIn())
        val work = File(context.cacheDir, "downloads").apply { mkdirs() }
        val raw = File(work, "${item.id}.part")
        val converted = File(work, "${item.id}.out")
        try {
            fetch(url, headers, raw) { p -> change(item.id) { it.copy(progress = p * if (item.format != DownloadFormat.Original) 0.7f else 1f) } }
            val container = Container.sniff(raw)
            if (container == Container.Unknown) error(UiText.UnsupportedAudioFormat())
            val tags = Tags(track.title, track.artistText, track.album, cover(track))
            val outFormat: Container = when (item.format) {
                DownloadFormat.Original -> container
                DownloadFormat.Mp3 -> Container.Mp3
                DownloadFormat.Flac -> Container.Flac
                DownloadFormat.M4a -> Container.M4a
            }
            val audio: File = if (outFormat == container) raw else {
                change(item.id) { it.copy(status = DownloadStatus.Converting, progress = 0.7f) }
                val progress: (Float) -> Unit = { p -> change(item.id) { it.copy(progress = 0.7f + p * 0.28f) } }
                when (outFormat) {
                    Container.Mp3 -> BufferedOutputStream(FileOutputStream(converted)).use { decodeToPcm(raw, Mp3Sink(it), progress) }
                    Container.Flac -> decodeToPcm(raw, CodecSink(converted, flac = true), progress)
                    Container.M4a -> decodeToPcm(raw, CodecSink(converted, flac = false), progress)
                    else -> error(UiText.UnsupportedAudioFormat())
                }
                converted
            }
            currentCoroutineContext().ensureActive()
            val name = fileName(track, outFormat.extension)
            val (uri, stream) = createOutput(s.downloadDir, name, outFormat.mime)
            try {
                stream.use { out ->
                    when (outFormat) {
                        Container.Mp3 -> writeMp3WithTags(audio, tags, out)
                        Container.Flac -> writeFlacWithTags(audio, tags, out)
                        Container.M4a -> {
                            val plan = runCatching { planM4aTags(audio, tags) }.getOrNull()
                            if (plan != null) writeM4aWithTags(audio, plan, out) else audio.inputStream().use { it.copyTo(out) }
                        }
                        else -> audio.inputStream().use { it.copyTo(out) }
                    }
                }
                currentCoroutineContext().ensureActive()
                if (!cancelCoordinator.tryMarkFinalizing(item.id)) {
                    throw kotlinx.coroutines.CancellationException("Download canceled before finalize")
                }
                finishOutput(uri)
            } catch (e: Throwable) {
                if (!cancelCoordinator.isFinalized(item.id)) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                }
                throw e
            }
            val size = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: audio.length()
            return Triple(uri.toString(), name, size)
        } finally {
            raw.delete(); converted.delete()
        }
    }

    private suspend fun streamUrl(track: Track, quality: AudioQuality): Pair<String, Map<String, String>>? = when (track.source) {
        Source.Kugou -> kugou.songUrl(track.id, quality)?.let { it to emptyMap() }
        Source.QQ -> qq.songUrl(track.id, quality)?.let { it to emptyMap() }
        Source.YouTube -> youtube.audioUrl(track.id)?.let { it to mapOf("User-Agent" to YouTubeStreams.UA) }
        Source.Bilibili -> bilibili.songUrl(track.id, quality)?.let {
            it to mapOf("Referer" to app.qsmusic.core.data.bilibili.BilibiliApi.REFERER, "User-Agent" to app.qsmusic.core.data.bilibili.BilibiliApi.UA)
        }
        Source.Qishui -> qishui.songUrl(track.id, quality)?.let { it to emptyMap() }
        else -> null
    }

    private suspend fun fetch(url: String, headers: Map<String, String>, target: File, onProgress: (Float) -> Unit) {
        val chunk = 1L shl 20
        var done = 0L
        var total = -1L
        var failures = 0
        FileOutputStream(target).use { out ->
            val buf = ByteArray(64 * 1024)
            while (total < 0 || done < total) {
                currentCoroutineContext().ensureActive()
                val end = done + chunk - 1
                val req = Request.Builder().url(url)
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .header("Range", "bytes=$done-$end")
                    .build()
                try {
                    http.newCall(req).execute().use { res ->
                        check(res.isSuccessful) { "HTTP ${res.code}" }
                        val ranged = res.code == 206
                        if (!ranged && done > 0) error("HTTP ${res.code}")
                        val start = done
                        val range = if (ranged) checkedRange(res.header("Content-Range"), start, total) else null
                        total = range?.total ?: res.body.contentLength()
                        res.body.byteStream().use { input ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                if (range != null) check(done + n <= range.endExclusive)
                                out.write(buf, 0, n)
                                done += n
                            }
                        }
                        check(done > start)
                        if (range != null) check(done == range.endExclusive)
                        if (!ranged && total >= 0) check(total == done)
                        if (total > 0) onProgress(done.toFloat() / total)
                        if (!ranged || total < 0) total = done
                    }
                    failures = 0
                } catch (e: java.io.IOException) {
                    if (++failures > 4) throw e
                    kotlinx.coroutines.delay(800L * failures)
                }
            }
        }
    }

    private fun cover(track: Track): ByteArray? {
        val url = track.coverUrl ?: return null
        return runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                val max = 8L shl 20
                if (!res.isSuccessful || res.body.contentLength() > max) return@use null
                val source = res.body.source()
                if (source.request(max + 1)) null else source.readByteArray().takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    private fun fileName(track: Track, extension: String): String {
        val base = listOf(track.artistText, track.title).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { track.id }
        return base.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(120).trim() + "." + extension
    }

    private fun createOutput(dir: String?, name: String, mime: String): Pair<Uri, OutputStream> {
        val resolver = context.contentResolver
        if (dir != null) {
            val tree = Uri.parse(dir)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val uri = DocumentsContract.createDocument(resolver, parent, mime, name) ?: error(UiText.CouldnTWriteToDownloadFolder())
            return openCreated(uri)
        }
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, DEFAULT_FOLDER)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: error(UiText.CouldnTWriteToDownloadFolder())
        return openCreated(uri)
    }

    private fun openCreated(uri: Uri): Pair<Uri, OutputStream> {
        val resolver = context.contentResolver
        try {
            return uri to (resolver.openOutputStream(uri) ?: error(UiText.CouldnTWriteToDownloadFolder()))
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun finishOutput(uri: Uri) {
        if (uri.authority != MediaStore.AUTHORITY) return
        check(context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) > 0)
    }

    fun openIntent(item: DownloadItem): Intent? {
        val uri = item.fileUri ?: return null
        return Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), item.format.mime ?: "audio/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }


    private fun persist() {
        changes.trySend(Unit)
    }

    private fun writeSnapshot() {
        val arr = JSONArray()
        _items.value.forEach { arr.put(it.toJson()) }
        val tmp = File(store.path + ".tmp")
        tmp.writeText(arr.toString())
        check(tmp.renameTo(store))
    }

    private fun load(): List<DownloadItem> = runCatching {
        if (!store.exists()) return emptyList()
        val arr = JSONArray(store.readText())
        (0 until arr.length()).mapNotNull { runCatching { arr.getJSONObject(it).toItem() }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun DownloadItem.toJson() = JSONObject().apply {
        put("id", id); put("format", format.name); put("status", status.name)
        put("uri", fileUri); put("name", fileName); put("size", sizeBytes); put("error", error); put("at", createdAt)
        put("source", track.source.name); put("tid", track.id); put("title", track.title); put("album", track.album)
        put("albumId", track.albumId); put("cover", track.coverUrl); put("duration", track.durationMs)
        put("artists", JSONArray().apply { track.artists.forEach { a -> put(JSONObject().put("id", a.id).put("name", a.name)) } })
    }

    private fun JSONObject.toItem(): DownloadItem {
        val artists = optJSONArray("artists")?.let { a -> (0 until a.length()).map { Artist(a.getJSONObject(it).optString("id"), a.getJSONObject(it).optString("name")) } }.orEmpty()
        val track = Track(
            source = Source.valueOf(getString("source")), id = getString("tid"), title = optString("title"),
            artists = artists, album = optString("album"), coverUrl = optStringOrNull("cover"),
            durationMs = optLong("duration"), albumId = optStringOrNull("albumId"),
        )
        return DownloadItem(
            id = getString("id"), track = track, format = DownloadFormat.valueOf(getString("format")),
            status = DownloadStatus.valueOf(getString("status")), progress = 1f,
            fileUri = optStringOrNull("uri"), fileName = optStringOrNull("name"), sizeBytes = optLong("size"),
            error = optStringOrNull("error"), createdAt = optLong("at"),
        )
    }

    private fun JSONObject.optStringOrNull(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    companion object {
        const val DEFAULT_FOLDER = "Music/QsMusic"
    }
}
