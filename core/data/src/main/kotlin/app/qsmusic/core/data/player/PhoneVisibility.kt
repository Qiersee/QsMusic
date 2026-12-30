package app.qsmusic.core.data.player

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import app.qsmusic.core.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal enum class PhoneSurface { Background, App, FloatingLyricsSettings }

internal fun AppSettings.showLyricsWindow(surface: PhoneSurface) =
    desktopLyrics && (!hideLyricsInApp || surface != PhoneSurface.App)

/** Count visible activities, including split screen. A running playback service isn't a window. */
object PhoneVisibility : Application.ActivityLifecycleCallbacks {
    private val state = MutableStateFlow(PhoneSurface.Background)
    internal val surface: StateFlow<PhoneSurface> = state
    private val started = mutableSetOf<Activity>()
    private val editors = mutableSetOf<Activity>()
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val hidden = Runnable { if (started.isEmpty()) state.value = PhoneSurface.Background }

    // A stopped activity can retain its navigation stack while another window is visible.
    private fun updateVisibleSurface() {
        if (started.isEmpty()) return
        state.value = if (started.any { it in editors }) PhoneSurface.FloatingLyricsSettings
            else PhoneSurface.App
    }

    fun setFloatingLyricsEditor(activity: Activity, visible: Boolean) {
        if (visible) editors.add(activity) else editors.remove(activity)
        updateVisibleSurface()
    }

    override fun onActivityStarted(activity: Activity) {
        started.add(activity)
        updateVisibleSurface()
    }

    override fun onActivityStopped(activity: Activity) {
        started.remove(activity)
        if (started.isNotEmpty()) return updateVisibleSurface()
        // Avoid flashing the overlay while the system replaces a window after rotation.
        if (activity.isChangingConfigurations) handler.postDelayed(hidden, 500L)
        else state.value = PhoneSurface.Background
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        editors.remove(activity)
    }
}
