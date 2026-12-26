package app.qsmusic.core.data.player

import app.qsmusic.core.data.log.Engine
import app.qsmusic.core.data.log.PlaybackTrace
import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.log.Step
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player

/** Watch the audio route only while focus management is disabled. No phone permissions. */
internal class CallGuard(private val audio: AudioManager, private val player: Player) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val trace = PlaybackTrace(Engine.PlaybackService)
    private val policy = CallPausePolicy()
    private var enabled = false
    private var unregister: (() -> Unit)? = null
    private val poll = Runnable { checkMode() }

    fun enable(value: Boolean) {
        if (enabled == value) return
        enabled = value
        if (value) {
            policy.reset(audio.mode)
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

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // Polling can miss a mode transition while idle. A resume is not a call edge.
        if (enabled && playWhenReady && unregister == null) policy.reset(audio.mode)
        checkMode()
    }

    private fun checkMode() {
        handler.removeCallbacks(poll)
        if (!enabled) return
        val mode = audio.mode
        if (policy.shouldPause(mode, player.playWhenReady)) {
            trace.mark(Step.CALL_GUARD, ResultCode.BLOCKED, mode)
            player.pause()
        } else if (unregister == null && player.playWhenReady) handler.postDelayed(poll, 500L)
    }
}

/** Communication mode also covers persistent voice chat. Interrupt once per entry.
 * Telephony retains priority even if the user presses play again. */
internal class CallPausePolicy {
    private var previous = AudioManager.MODE_NORMAL
    fun reset(mode: Int) { previous = mode }

    fun shouldPause(mode: Int, ready: Boolean): Boolean {
        val entering = previous != mode
        previous = mode
        return ready && when (mode) {
            AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_CALL_SCREENING -> true
            AudioManager.MODE_IN_COMMUNICATION -> entering
            else -> false
        }
    }
}
