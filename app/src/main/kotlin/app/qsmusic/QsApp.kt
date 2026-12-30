package app.qsmusic

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class QsApp : Application(), SingletonImageLoader.Factory, app.qsmusic.core.data.offline.ImageCacheOwner {
    private val images by lazy {
        ManagedImages(this, DiskCache.Builder()
            .directory(cacheDir.resolve("image_cache"))
            .maxSizeBytes(150L * 1024 * 1024)
            .build())
    }

    override fun maintainImages(cutoff: Long?) = images.maintain(cutoff)

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(app.qsmusic.core.data.player.PhoneVisibility)
        app.qsmusic.core.data.log.AppLogger.init(this)
        app.qsmusic.core.data.AppLanguage.localized(this).installLocalizedText()
        app.qsmusic.core.data.library.LibrarySyncService.schedule(this)
        CacheJob.schedule(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ->
                app.qsmusic.core.data.ReclaimableCaches.trim(severe = true)
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level in android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW..android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ->
                app.qsmusic.core.data.ReclaimableCaches.trim(severe = false)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(object : coil3.fetch.Fetcher.Factory<coil3.Uri> {
                    override fun create(data: coil3.Uri, options: coil3.request.Options, imageLoader: ImageLoader): coil3.fetch.Fetcher? {
                        if (data.scheme != "content" || !data.toString().contains("?qsTrack=")) return null
                        return coil3.fetch.Fetcher {
                            val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                app.qsmusic.core.data.local.embeddedArtwork(options.context, data.toString())
                            } ?: return@Fetcher null // Let Coil try the album URI.
                            coil3.fetch.SourceFetchResult(
                                coil3.decode.ImageSource(okio.Buffer().write(bytes), options.fileSystem),
                                null, coil3.decode.DataSource.DISK,
                            )
                        }
                    }
                })
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache { images }
            .crossfade(180)
            .build()
}
