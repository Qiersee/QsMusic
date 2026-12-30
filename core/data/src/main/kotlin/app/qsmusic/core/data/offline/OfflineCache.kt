package app.qsmusic.core.data.offline

import androidx.media3.common.C
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import java.util.TreeSet
import android.content.Context
import app.qsmusic.core.data.alignment.TemporaryAudio
import app.qsmusic.core.data.alignment.AlignmentNetworkDenied
import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.log.Step
import app.qsmusic.core.data.log.failureKind
import kotlinx.coroutines.ensureActive
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.data.player.StreamResolver
import app.qsmusic.core.data.player.EmptyStream
import app.qsmusic.core.data.player.playbackOptions
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.supportsCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class OfflineCache @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    @AppScope private val scope: CoroutineScope,
) {
    @Volatile private var current = AppSettings(
        // Do not shrink an existing large cache before DataStore returns the user's actual limit.
        cacheLimit = app.qsmusic.core.model.CacheLimit.Gb16,
    )
    private val evictor = AdjustableLruEvictor(current.cacheLimit.bytes)

    val cache: SimpleCache by lazy {
        SimpleCache(File(context.cacheDir, "media"), evictor, StandaloneDatabaseProvider(context))
    }

    private val _caching = MutableStateFlow<Map<String, Float>>(emptyMap())
    val caching: StateFlow<Map<String, Float>> = _caching.asStateFlow()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val jobs = mutableMapOf<String, Job>()
    @Volatile internal var playingKey: String? = null
    private val readers = mutableMapOf<String, Int>()
    private val manualFlag = "custom_qs_manual"

    internal fun retain(track: String) = synchronized(readers) {
        readers[track] = readers.getOrDefault(track, 0) + 1
    }

    internal fun release(track: String) = synchronized(readers) {
        val count = readers.getOrDefault(track, 0)
        if (count > 1) readers[track] = count - 1 else readers.remove(track)
        Unit
    }

    init {
        scope.launch {
            settings.settings.collect { s ->
                val limitChanged = s.cacheLimit != current.cacheLimit
                current = s
                if (limitChanged) withContext(Dispatchers.IO) { trim() }
            }
        }
    }

    private fun trim() {
        evictor.resize(cache, current.cacheLimit.bytes)
        refresh()
    }

    fun refresh() {
        _version.update { it + 1 }
    }

    private fun key(source: Source, id: String, q: AudioQuality) = "${source.name.lowercase()}/$id@${q.name}"

    // CacheWriter blocks on a hole owned by the player, including while paused. Give the
    // explicit fill its own slot. Only complete slots may be selected by a player/decoder.
    private fun completeResource(source: Source, id: String, quality: AudioQuality): String? {
        val base = key(source, id, quality)
        val fill = fillResource(base)
        return when {
            cache.containsCompleteAudio(fill) -> fill
            cache.containsCompleteAudio(base) -> base
            else -> null
        }
    }

    fun cachedQuality(source: Source, id: String): AudioQuality? {
        if (!source.supportsCache) return null
        for (q in AudioQuality.entries.reversed()) {
            if (completeResource(source, id, q) != null) return q
        }
        return null
    }

    internal fun alignmentCopies(track: Track): List<String> {
        if (!track.source.supportsCache) return emptyList()
        return AudioQuality.entries.reversed().flatMap { quality ->
            val base = key(track.source, track.id, quality)
            listOf(fillResource(base), base).filter { cache.containsCompleteAudio(it) }
        }
    }

    internal fun alignmentInput(resource: String): android.media.MediaDataSource? {
        if (!cache.containsCompleteAudio(resource)) return null
        val spans = cache.getCachedSpans(resource).toList()
        val length = androidx.media3.datasource.cache.ContentMetadata.getContentLength(cache.getContentMetadata(resource))
        if (length <= 0 || spans.isEmpty()) return null
        return object : android.media.MediaDataSource() {
            override fun getSize(): Long = length
            override fun close() = Unit
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (size == 0) return 0
                if (position !in 0 until length) return -1
                val wanted = minOf(size.toLong(), length - position).toInt()
                var copied = 0
                while (copied < wanted) {
                    val at = position + copied
                    val span = spans.lastOrNull { it.position <= at } ?: throw java.io.EOFException()
                    val start = at - span.position
                    if (start >= span.length) throw java.io.EOFException()
                    val take = minOf((wanted - copied).toLong(), span.length - start).toInt()
                    java.io.RandomAccessFile(requireNotNull(span.file), "r").use { file ->
                        file.seek(start)
                        file.readFully(buffer, offset + copied, take)
                    }
                    copied += take
                }
                return copied
            }
        }
    }

    fun isCached(track: Track): Boolean = cachedQuality(track.source, track.id) != null

    private fun wanted(s: AppSettings, source: Source): AudioQuality {
        val decision = settings.playbackQuality(s, source)
        return cacheTier(decision.tier, decision.automatic || decision.manual, s.cacheEnabled, s.cacheQuality)
    }

    private fun sourceOf(uri: Uri): Source? =
        if (uri.scheme != StreamResolver.SCHEME) null else Source.entries.firstOrNull { it.name.lowercase() == uri.host }

    inner class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = TaggingDataSource(upstream)
    }

    // Exclude local/cache reads and first-byte latency. Measure in bounded windows
    // so a long track can inform preloading before the entire file has arrived.
    private inner class PlaybackSpeed : TransferListener {
        private var since = 0L
        private var bytes = 0L
        private var network = -1L
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            network = if (isNetwork) settings.networkId() else -1L
            since = android.os.SystemClock.elapsedRealtime()
            bytes = 0
        }
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (!isNetwork || network == -1L) return
            bytes += bytesTransferred
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - since >= 800 && bytes >= 32_768) flush(now)
        }
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            if (isNetwork && bytes >= 32_768) flush(android.os.SystemClock.elapsedRealtime())
        }
        private fun flush(now: Long) {
            settings.sampleSpeed(network, bytes, now - since)
            bytes = 0
            since = now
        }
    }

    private inner class TaggingDataSource(private val upstream: DataSource.Factory) : DataSource {
        private val listeners = mutableListOf<TransferListener>(PlaybackSpeed())
        private var active: DataSource? = null
        private var lease: String? = null
        private var selected: Pair<Uri, AudioQuality>? = null
        private var external: Pair<Uri, String>? = null

        override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            val source = sourceOf(uri)
            val id = uri.lastPathSegment
            val s = current
            val plain = upstream.createDataSource().also { d -> listeners.forEach(d::addTransferListener) }
            if (source == null || id == null || !source.supportsCache) {
                active = plain
                return plain.open(dataSpec)
            }
            val decision = settings.playbackQuality(s, source)
            val manual = decision.tier.takeIf { decision.manual }
            val want = cacheTier(decision.tier, decision.automatic || decision.manual, s.cacheEnabled, s.cacheQuality)
            val lx = app.qsmusic.core.data.lx.LxSources
            lx.init(context)
            val continuing = dataSpec.position > 0 && external?.first == uri
            val urls = when {
                continuing -> sequenceOf(requireNotNull(external).second)
                dataSpec.position > 0 && selected?.first == uri -> emptySequence()
                lx.entries.value.isEmpty() -> emptySequence()
                else -> lx.urls(context, source, id, want, uri.getQueryParameter("lx"), manual != null)
            }
            for (url in urls) {
                val candidate = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
                    app.qsmusic.core.data.lx.LxNetwork.client
                ).setContentTypePredicate { type ->
                    !type.startsWith("text/", true) && !type.contains("json", true) &&
                        !type.contains("mpegurl", true) && !type.contains("xml", true)
                }.createDataSource()
                listeners.forEach(candidate::addTransferListener)
                try {
                    val length = candidate.open(DataSpec.Builder().setUri(url)
                        .setPosition(dataSpec.position).setLength(dataSpec.length).build())
                    active = candidate
                    external = uri to url
                    selected = null
                    return length
                } catch (failure: Exception) {
                    runCatching { candidate.close() }
                    if (continuing) throw java.io.IOException("External audio interrupted", failure)
                }
            }
            external = null
            val leased = "${source.name.lowercase()}:$id"
            lease = leased
            retain(leased)
            val have = cachedQuality(source, id)
            val initial = if (manual == null && have != null && (have.ordinal >= want.ordinal || !s.cacheEnabled)) have else want
            val previous = selected?.takeIf { it.first == uri }?.second
            val first = if (dataSpec.position > 0L && previous != null) previous else initial
            val ladder = playbackOptions(source, first, dataSpec.position)
            val fallback = have?.takeIf { dataSpec.position == 0L && it != first }
            val options = if (fallback != null) listOf(first, fallback) else ladder
            for ((index, q) in options.withIndex()) {
                val tagged = dataSpec.buildUpon()
                    .setUri(uri.buildUpon().clearQuery().appendQueryParameter("q", q.name).appendQueryParameter("playback", "1").build())
                    .setKey(completeResource(source, id, q) ?: key(source, id, q))
                    .build()
                val candidate = if (!s.cacheEnabled && q != have) {
                    plain
                } else {
                    val cached = cache.audioSource(upstream.createDataSource(), allowWrites = s.cacheEnabled)
                    listeners.forEach(cached::addTransferListener)
                    cached
                }
                active = candidate
                try {
                    val length = candidate.open(tagged)
                    selected = uri to q
                    return length
                } catch (error: java.io.IOException) {
                    val unavailable = generateSequence<Throwable>(error) { it.cause }.take(8).any { it is EmptyStream }
                    if (index == options.lastIndex || (!unavailable && fallback == null) ||
                        Thread.currentThread().isInterrupted) throw error
                    candidate.close()
                    active = null
                }
            }
            error("Missing playback quality")
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active!!.read(buffer, offset, length)
        override fun getUri(): Uri? = active?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()
        override fun close() {
            try { active?.close() } finally {
                active = null
                lease?.let(::release)
                lease = null
                if (current.cacheEnabled) refresh()
            }
        }
    }

    @Volatile private var resolverFactory: DataSource.Factory? = null

    fun attach(upstream: DataSource.Factory) { resolverFactory = upstream }

    private val removing = mutableSetOf<String>()

    fun cacheNow(track: Track, onFailure: () -> Unit = {}): Boolean =
        beginFill(track, manual = true, onFailure = onFailure) != null

    internal suspend fun awaitAlignmentCopy(track: Track) {
        if (!isCached(track)) synchronized(this) { jobs[track.key] }?.join()
    }

    /** Use the normal resolver without writing to SimpleCache or changing the manual flag. */
    internal suspend fun temporaryAlignmentCopy(
        track: Track, file: java.io.RandomAccessFile, allowed: () -> Boolean, progress: (Int) -> Unit,
    ) {
        require(track.source.supportsCache)
        val upstream = resolverFactory ?: throw CacheFillFailed()
        val uri = StreamResolver.uriFor(track).buildUpon()
            .appendQueryParameter("q", AudioQuality.Standard.name).appendQueryParameter("playback", "1")
            .appendQueryParameter("alignment", "1").build()
        val spec = DataSpec.Builder().setUri(uri).build()
        val job = kotlinx.coroutines.currentCoroutineContext()
        kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
            val source = upstream.createDataSource()
            try {
                if (!allowed()) throw AlignmentNetworkDenied()
                val length = source.open(spec)
                TemporaryAudio.copy(file, length, {
                    job.ensureActive()
                    allowed()
                }, progress) { source.read(it, 0, it.size) }
            } finally {
                source.close()
            }
        }
    }

    @Synchronized
    private fun beginFill(track: Track, manual: Boolean, onFailure: () -> Unit): Job? {
        if (track.key in removing || !track.source.supportsCache || track.key in jobs) return null
        val upstream = resolverFactory ?: return null
        val requested = wanted(current, track.source)
        synchronized(readers) { _caching.update { it + (track.key to 0f) } }
        val task = scope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val complete = kotlinx.coroutines.withTimeoutOrNull(300_000L) {
                fill(track, requested, upstream)
            }
            if (complete == null) {
                if (isActive) onFailure()
            } else if (manual) {
                try {
                    cache.applyContentMetadataMutations(complete,
                        androidx.media3.datasource.cache.ContentMetadataMutations().set(manualFlag, 1L))
                } catch (_: java.io.IOException) {
                    if (isActive) onFailure()
                }
            }
        }
        jobs[track.key] = task
        task.invokeOnCompletion {
            synchronized(this) {
                if (jobs.remove(track.key, task)) _caching.update { it - track.key }
            }
            refresh()
        }
        task.start()
        return task
    }

    private suspend fun fill(track: Track, requested: AudioQuality, upstream: DataSource.Factory): String? {
        val context = kotlinx.coroutines.currentCoroutineContext()
        val trace = app.qsmusic.core.data.log.PlaybackTrace(app.qsmusic.core.data.log.Engine.OfflineDownloads)
        val uri = StreamResolver.uriFor(track)
        for (quality in playbackOptions(track.source, requested, 0L)) {
            val resource = fillResource(key(track.source, track.id, quality))
            val tagged = uri.buildUpon().appendQueryParameter("q", quality.name)
                .appendQueryParameter("playback", "1").build()
            val spec = DataSpec.Builder().setUri(tagged).setKey(resource).build()
            for (attempt in 0..1) {
                context.ensureActive()
                if (attempt > 0) kotlinx.coroutines.delay(850)
                try {
                    completeResource(track.source, track.id, quality)?.let { return it }
                    trace.mark(Step.STREAM, ResultCode.BEGIN, quality.ordinal)
                    val source = androidx.media3.datasource.cache.CacheDataSource.Factory()
                        .setCache(cache).setUpstreamDataSourceFactory(upstream).createDataSourceForDownloading()
                    val writer = CacheWriter(source, spec, null) { length, cached, _ ->
                        if (context.isActive && length > 0L) {
                            val percent = (100 * cached.toDouble() / length).toInt().coerceIn(0, 99)
                            val progress = percent / 100f
                            if (_caching.value[track.key] != progress) {
                                _caching.update { it + (track.key to progress) }
                            }
                        }
                    }
                    kotlinx.coroutines.runInterruptible { writer.cache() }
                    if (cache.containsCompleteAudio(resource)) {
                        trace.mark(Step.STREAM, ResultCode.OK, quality.ordinal)
                        return resource
                    }
                    trace.mark(Step.STREAM, ResultCode.UNAVAILABLE, quality.ordinal)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    val empty = generateSequence<Throwable>(failure) { it.cause }.take(8).any { it is EmptyStream }
                    trace.mark(Step.STREAM, if (empty) ResultCode.UNAVAILABLE else failureKind(failure), quality.ordinal)
                    if (empty) break
                    if (failure is app.qsmusic.core.data.player.StreamStatus && failure.status in 400..499) return null
                }
            }
        }
        return null
    }

    @Synchronized
    fun removeFromCache(track: Track) {
        if (!removing.add(track.key)) return
        val job = jobs[track.key]
        job?.cancel()
        scope.launch(Dispatchers.IO) {
            try {
                job?.join()
                AudioQuality.entries.forEach { q ->
                    val base = key(track.source, track.id, q)
                    cache.removeResource(base)
                    cache.removeResource(fillResource(base))
                }
            } finally {
                synchronized(this@OfflineCache) { removing.remove(track.key) }
                refresh()
            }
        }
    }

    // Never delete media files behind SimpleCache's index. Let an active read or
    // cache job finish; the result reports bytes actually left, including busy items.
    internal fun maintain(cutoff: Long?): Long {
        if (cutoff != null && cutoff > 0) {
            for (resource in cache.keys.toList()) {
                val track = audioTrackKey(resource)
                synchronized(readers) {
                    val busy = track == playingKey || track in readers || track in _caching.value
                    val last = cache.getCachedSpans(resource).maxOfOrNull { it.lastTouchTimestamp } ?: 0L
                    val manual = cache.getContentMetadata(resource).get(manualFlag, 0L) == 1L
                    if (evictAudio(last, cutoff, manual, busy)) cache.removeResource(resource)
                }
            }
            refresh()
        }
        return cache.cacheSpace
    }
}

/** Tests full coverage. A partial file or a resource of unknown length is not an offline copy. */
@OptIn(UnstableApi::class)
private fun Cache.containsCompleteAudio(key: String): Boolean {
    val length = ContentMetadata.getContentLength(getContentMetadata(key))
    return length > 0 && isCached(key, 0, length)
}

/** The caller supplies a stable, account-scoped and quality-specific DataSpec key. */
@OptIn(UnstableApi::class)
private fun Cache.audioSource(upstream: DataSource, allowWrites: Boolean = true): CacheDataSource =
    CacheDataSource(
        this, upstream, FileDataSource(),
        if (allowWrites) CacheDataSink(this, CacheDataSink.DEFAULT_FRAGMENT_SIZE) else null,
        CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR, null,
    )

/**
 * Size-bounded LRU for one Media3 SimpleCache. Use [resize] on an IO thread to apply a new
 * limit immediately. Span callbacks run under SimpleCache's monitor.
 */
@OptIn(UnstableApi::class)
private class AdjustableLruEvictor(maxBytes: Long) : CacheEvictor {
    private val spans = TreeSet<CacheSpan> { a, b ->
        when {
            a.lastTouchTimestamp != b.lastTouchTimestamp -> a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp)
            else -> a.compareTo(b)
        }
    }
    private var size = 0L
    private var limit = maxBytes

    init { require(maxBytes >= 0) }

    fun resize(cache: Cache, maxBytes: Long) {
        require(maxBytes >= 0)
        synchronized(cache) {
            limit = maxBytes
            evict(cache, 0)
        }
    }

    override fun requiresCacheSpanTouches(): Boolean = true
    override fun onCacheInitialized() {}
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        if (spans.add(span)) size += span.length
        evict(cache, 0)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (spans.remove(span)) size -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    private fun evict(cache: Cache, required: Long) {
        while (required > limit - size && spans.isNotEmpty()) {
            val span = spans.first()
            cache.removeSpan(span)
            if (spans.remove(span)) size -= span.length
        }
    }
}

internal class CacheFillFailed : java.io.IOException("Audio cache incomplete")
