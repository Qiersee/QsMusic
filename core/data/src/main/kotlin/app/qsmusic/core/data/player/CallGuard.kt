package app.qsmusic.core.data.player

import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player

/** Watch the audio route only while focus management is disabled. No phone permissions. */
internal class CallGuard(private val audio: AudioManager, private val player: Player) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private var enabled = false
    private var unregister: (() -> Unit)? = null
    private val poll = Runnable { checkMode() }

    fun enable(value: Boolean) {
        if (enabled == value) return
        enabled = value
        if (value) {
            player.addListener(this)
            if (Build.VERSION.SDK_INT >= 31) {
                val listener = AudioManager.OnModeChangedListener { checkMode() }
                try {
                    audio.addOnModeChangedListener({ handler.post(it) }, listener)
                    unregister = { audio.removeOnModeChangedListener(listener) }
                } catch (_: SecurityException) {
                    // Fall back to polling on devices that restrict mode listeners.
                }
            }
            checkMode()
        } else {
            player.removeListener(this)
            handler.removeCallbacks(poll)
            unregister?.invoke()
            unregister = null
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = checkMode()

    private fun checkMode() {
        handler.removeCallbacks(poll)
        if (!enabled || !player.playWhenReady) return
        when (audio.mode) {
            AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_CALL_SCREENING -> player.pause()
            else -> if (unregister == null) handler.postDelayed(poll, 500L)
        }
    }
}
