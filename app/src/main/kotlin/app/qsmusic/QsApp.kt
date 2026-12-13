package app.qsmusic

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class QsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        installLocalizedText()
        app.qsmusic.core.data.library.LibrarySyncService.schedule(this)
    }
}
