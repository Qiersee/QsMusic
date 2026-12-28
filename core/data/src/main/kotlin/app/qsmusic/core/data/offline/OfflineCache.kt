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

    fun cachedQuality(source: Source, id: String): AudioQuality? {
        if (!source.supportsCache) return null
        for (q in AudioQuality.entries.reversed()) {
            val k = key(source, id, q)
            if (cache.containsCompleteAudio(k)) return q
        }
        return null
    }

    internal fun alignmentInput(track: Track): android.media.MediaDataSource? {
        val quality = cachedQuality(track.source, track.id) ?: return null
        val spans = cache.getCachedSpans(key(track.source, track.id, quality)).toList()
        val last = spans.lastOrNull() ?: return null
        return object : android.media.MediaDataSource() {
            override fun getSize(): Long = last.position + last.length
            override fun close() = Unit
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (size == 0) return 0
                val span = spans.lastOrNull { it.position <= position } ?: return -1
                val start = position - span.position
                if (start >= span.length) return -1
                return java.io.RandomAccessFile(requireNotNull(span.file), "r").use { file ->
                    file.seek(start)
                    file.read(buffer, offset, minOf(size.toLong(), span.length - start).toInt())
                }
            }
        }
    }

    fun isCached(track: Track): Boolean = cachedQuality(track.source, track.id) != null

    private fun wanted(s: AppSettings): AudioQuality =
        (if (s.cacheEnabled) s.cacheQuality else null) ?: settings.effectiveQuality(s)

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
            val want = if (decision.automatic || decision.manual || !s.cacheEnabled) decision.tier
                else s.cacheQuality ?: decision.tier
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
                    .setKey(key(source, id, q))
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

    private var resolverFactory: DataSource.Factory? = null

    fun attach(upstream: DataSource.Factory) { resolverFactory = upstream }

    private val removing = mutableSetOf<String>()

    @Synchronized
    fun cacheNow(track: Track, onFailure: () -> Unit = {}): Boolean {
        if (track.key in removing) return false
        val upstream = resolverFactory ?: return false
        if (!track.source.supportsCache || track.key in jobs) return false
        val q = wanted(current)
        val uri = StreamResolver.uriFor(track).buildUpon().appendQueryParameter("q", q.name).build()
        val spec = DataSpec.Builder().setUri(uri).setKey(key(track.source, track.id, q)).build()
        synchronized(readers) { _caching.update { it + (track.key to 0f) } }
        val task = scope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val resource = requireNotNull(spec.key)
            // A streaming reader may own an open span. A non-blocking source can read past
            // that hole without writing it. Never report success based on transferred bytes.
            var progress = 0f
            val complete = kotlinx.coroutines.withTimeoutOrNull(300_000L) {
                repeat(2) { attempt ->
                    if (attempt > 0) kotlinx.coroutines.delay(850)
                    try {
                        if (cache.containsCompleteAudio(resource)) return@withTimeoutOrNull true
                        val source = androidx.media3.datasource.cache.CacheDataSource.Factory()
                            .setCache(cache).setUpstreamDataSourceFactory(upstream).createDataSourceForDownloading()
                        val writer = CacheWriter(source, spec, null) { length, cached, _ ->
                            if (isActive && length > 0) {
                                val next = (cached.toFloat() / length).coerceIn(0f, .99f)
                                if (next > progress) {
                                    progress = next
                                    _caching.update { it + (track.key to next) }
                                }
                            }
                        }
                        kotlinx.coroutines.runInterruptible { writer.cache() }
                        if (cache.containsCompleteAudio(resource)) return@withTimeoutOrNull true
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A retry reuses existing spans and a fresh resolver.
                    }
                }
                false
            }
            if (complete == true) {
                // Automatic expiry must not turn "Cache now" into a short-lived stream.
                try {
                    cache.applyContentMetadataMutations(resource,
                        androidx.media3.datasource.cache.ContentMetadataMutations().set(manualFlag, 1L))
                } catch (_: java.io.IOException) {
                    if (isActive) onFailure()
                }
            } else if (isActive) onFailure()
        }
        jobs[track.key] = task
        task.invokeOnCompletion {
            synchronized(this) {
                if (jobs.remove(track.key, task)) _caching.update { it - track.key }
            }
            refresh()
        }
        task.start()
        return true
    }

    @Synchronized
    fun removeFromCache(track: Track) {
        if (!removing.add(track.key)) return
        val job = jobs[track.key]
        job?.cancel()
        scope.launch(Dispatchers.IO) {
            try {
                job?.join()
                AudioQuality.entries.forEach { q -> cache.removeResource(key(track.source, track.id, q)) }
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
