package app.qsmusic.core.data.player

internal class PlaybackProgress {
    enum class Action { WAIT, RELOAD, PAUSE }
    var position = 0L
        private set
    private var since = 0L
    private var lastSample = 0L
    private var retries = 0
    private var healthySince = 0L
    private var starting = true

    fun start(now: Long, pos: Long, retry: Boolean = false) {
        position = pos
        since = now
        lastSample = now
        healthySince = 0
        starting = true
        if (!retry) retries = 0
    }

    fun sample(at: Long, pos: Long): Boolean {
        if (at <= lastSample || pos < 0) return false
        lastSample = at
        if (!starting && pos == position) return false
        if (starting && at - since < 3000 && kotlin.math.abs(pos - position) > 5000) return false
        if (healthySince == 0L || at - since > 6000) healthySince = at
        if (at - healthySince >= 30000) retries = 0
        starting = false
        position = pos
        since = at
        return true
    }

    fun check(now: Long, startupMs: Long): Action {
        if (now - since < (if (starting) startupMs else 10000L)) return Action.WAIT
        if (retries >= 1) return Action.PAUSE
        retries++
        start(now, position, retry = true)
        return Action.RELOAD
    }
}
