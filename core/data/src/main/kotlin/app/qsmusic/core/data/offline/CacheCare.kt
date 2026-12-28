package app.qsmusic.core.data.offline

import android.content.Context
import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.data.library.LibraryCache
import app.qsmusic.core.data.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Implemented by the mobile image loader. Eviction goes through Coil, never its journal files. */
interface ImageCacheOwner {
    fun maintainImages(cutoff: Long?): Long
}

data class CacheSummary(
    val sizes: Map<CacheGroup, Long> = emptyMap(),
    val busy: Boolean = false,
    val failed: Boolean = false,
) {
    val total get() = sizes.values.sum()
}

data class CacheResult(val removed: Long, val remaining: Long, val failed: Boolean)

@Singleton
class CacheCare @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
    private val audio: dagger.Lazy<OfflineCache>,
    private val library: dagger.Lazy<LibraryCache>,
    private val settings: dagger.Lazy<SettingsRepository>,
) {
    private val gate = Mutex()
    private val state = MutableStateFlow(CacheSummary())
    val summary = state.asStateFlow()
    private val prefs by lazy { context.getSharedPreferences("cache_care", Context.MODE_PRIVATE) }
    private val started = System.currentTimeMillis() -
        (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())

    val audioVersion get() = audio.get().version

    fun refreshAudio() {
        scope.launch(Dispatchers.IO) {
            gate.withLock {
                if (CacheGroup.Audio in state.value.sizes) {
                    val size = audio.get().maintain(null)
                    state.value = state.value.copy(sizes = state.value.sizes + (CacheGroup.Audio to size))
                }
            }
        }
    }

    fun refresh() {
        scope.launch(Dispatchers.IO) { gate.withLock { measure(emptyMap()) } }
    }

    fun clear(group: CacheGroup?, done: (CacheResult) -> Unit) {
        if (!gate.tryLock()) return done(CacheResult(0, 0, true))
        state.value = state.value.copy(busy = true)
        scope.launch {
            val old = state.value
            val result = try {
                withContext(Dispatchers.IO) {
                    val targets = group?.let { listOf(it) } ?: CacheGroup.entries
                    val before = measure(emptyMap(), keepBusy = true)
                    val after = measure(targets.associateWith { Long.MAX_VALUE })
                    val left = targets.sumOf { after.sizes[it] ?: 0L }
                    val freed = targets.sumOf { before.sizes[it] ?: 0L } - left
                    CacheResult(freed.coerceAtLeast(0), left, before.failed || after.failed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = old.copy(busy = false, failed = true)
                CacheResult(0, 0, true)
            } finally { gate.unlock() }
            done(result)
        }
    }

    /** Foreground and daily OS jobs share the same clock and lock. No network or wake loop. */
    suspend fun automatic(force: Boolean = false) {
        try {
            withContext(Dispatchers.IO) { sweep(force) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("CacheCare", "Maintenance deferred", e)
        }
    }

    private suspend fun sweep(force: Boolean) {
        gate.withLock {
            val now = System.currentTimeMillis()
            val free = context.cacheDir.usableSpace
            val low = free in 1 until LOW_BYTES
            val last = prefs.getLong(if (low) "pressure" else "daily", 0L)
            if (!force && now - last in 0 until (if (low) 3_600_000L else DAY_MS)) return@withLock
            val age = settings.get().settings.first().cacheRetentionDays
            val policy = CacheAge.entries.firstOrNull { it.days == age } ?: CacheAge.Month
            val targets = CacheGroup.entries.associateWith { retentionCutoff(policy, now, false, it) }
            if (!measure(targets, pressureAt = now.takeIf { low }).failed) {
                prefs.edit().putLong("daily", now).apply { if (low) putLong("pressure", now) }.apply()
            }
        }
    }

    private suspend fun measure(cutoffs: Map<CacheGroup, Long>, keepBusy: Boolean = false, pressureAt: Long? = null): CacheSummary {
        state.value = state.value.copy(busy = true)
        try {
            val sizes = mutableMapOf<CacheGroup, Long>()
            val order = if (pressureAt == null) CacheGroup.entries else listOf(
                CacheGroup.Temporary, CacheGroup.Images, CacheGroup.Library, CacheGroup.Lyrics, CacheGroup.Audio,
            )
            for (group in order) {
                currentCoroutineContext().ensureActive()
                val cutoff = if (pressureAt != null && context.cacheDir.usableSpace in 1 until LOW_BYTES)
                    retentionCutoff(CacheAge.Never, pressureAt, true, group) else cutoffs[group]
                try {
                    sizes[group] = when (group) {
                        CacheGroup.Audio -> if (File(context.cacheDir, "media").exists()) audio.get().maintain(cutoff) else 0L
                        CacheGroup.Images -> (context.applicationContext as ImageCacheOwner).maintainImages(cutoff)
                        CacheGroup.Lyrics -> CacheFiles.timingBytes(File(context.noBackupFilesDir, "word-times"), cutoff)
                        CacheGroup.Library -> if (context.getDatabasePath("library-cache.db").exists())
                            library.get().snapshotBytes(cutoff) else 0L
                        CacheGroup.Temporary -> OfflineDownloads.tempUsage(context.cacheDir, started, cutoff)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("CacheCare", "Cannot inspect $group", e)
                }
            }
            return CacheSummary(sizes, keepBusy, sizes.size != CacheGroup.entries.size).also { state.value = it }
        } catch (failure: Throwable) {
            state.value = state.value.copy(busy = false, failed = true)
            throw failure
        }
    }
}
