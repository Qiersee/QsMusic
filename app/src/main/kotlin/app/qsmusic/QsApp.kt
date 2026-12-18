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
class QsApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        app.qsmusic.core.data.log.AppLogger.init(this)
        app.qsmusic.core.data.AppLanguage.localized(this).installLocalizedText()
        app.qsmusic.core.data.library.LibrarySyncService.schedule(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(150L * 1024 * 1024)
                    .build()
            }
            .crossfade(180)
            .build()
}
