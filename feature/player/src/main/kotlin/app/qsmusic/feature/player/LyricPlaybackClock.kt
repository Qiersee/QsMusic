package app.qsmusic.feature.player

import kotlin.math.abs
import kotlin.math.roundToLong

/** The visual playhead follows audio without rewinding on jittery transport samples. */
internal class LyricPlaybackClock {
    private var shown = 0.0
    private var lastFrame = -1L
    private var seekingUntil = -1L
    private var seekStarted = -1L
    private var rewindAt = -1L
    private var previousSample = -1L
    private var previousPosition = -1L
    private var stalled = false
    private var advancing = false

    fun seek(target: Long, now: Long) {
        shown = target.coerceAtLeast(0).toDouble()
        lastFrame = now
        previousPosition = -1L
        stalled = false
        seekStarted = now
        seekingUntil = now + 1300
        rewindAt = -1
    }

    fun update(now: Long, sampleTime: Long, position: Long, playing: Boolean, duration: Long,
               sampledPosition: Long = position, speed: Float = 1f): Long {
        val dt = (now - lastFrame).coerceAtLeast(0)
        if (sampleTime != previousSample) {
            stalled = playing && advancing && sampledPosition == previousPosition && sampleTime > previousSample
            previousSample = sampleTime
            previousPosition = sampledPosition
        }
        val predicted = shown + if (advancing && playing && !stalled) dt * speed.toDouble() else 0.0
        val raw = position.coerceAtLeast(0).toDouble()
        val delta = raw - predicted
        val initial = lastFrame < 0
        lastFrame = now
        advancing = playing
        // A seek is optimistic until the player acknowledges it. Ignore late pre-seek callbacks.
        val waiting = now < seekingUntil && (sampleTime < seekStarted || abs(delta) > 320)
        val timeout = seekingUntil >= 0 && now >= seekingUntil
        if (!waiting) seekingUntil = -1
        if (waiting || delta > -750 || !playing || stalled) rewindAt = -1
        shown = when {
            waiting -> predicted
            initial || timeout || dt > 1500 -> raw
            !playing -> if (delta in -240.0..0.0) shown else raw
            stalled -> shown
            delta > 750 -> raw
            delta <= -750 -> {
                // Confirm a real external rewind or repeat before discarding the current line.
                if (rewindAt < 0) rewindAt = now
                if (now - rewindAt < 200 || sampleTime <= rewindAt) predicted else {
                    rewindAt = -1
                    raw
                }
            }
            else -> {
                // Retain fractional milliseconds even on high refresh rate displays.
                val correction = delta * (dt / (180.0 + dt))
                predicted + correction.coerceIn(-dt * .22, dt * .24)
            }
        }
        if (duration > 0) shown = shown.coerceAtMost(duration.toDouble())
        return shown.roundToLong()
    }
}
