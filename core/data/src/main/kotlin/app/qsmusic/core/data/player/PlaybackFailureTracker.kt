package app.qsmusic.core.data.player

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.PlaybackFailure
import app.qsmusic.core.model.PlaybackFailureScope
import app.qsmusic.core.model.PlaybackNotice
import app.qsmusic.core.model.PlaybackNoticeKind
import app.qsmusic.core.model.PlaybackRecoveryAction
import app.qsmusic.core.model.Source
import java.util.concurrent.atomic.AtomicLong

class PlaybackFailureTracker {
    private val idGen = AtomicLong(0L)

    @Volatile var activeOperationId: Long = 0L
        private set
    @Volatile var activeTrackKey: String? = null
        private set
    @Volatile var currentFailure: PlaybackFailure? = null
        private set
    @Volatile var latestNotice: PlaybackNotice? = null
        private set

    @Synchronized
    fun beginTrackOperation(trackKey: String): Long {
        val op = idGen.incrementAndGet()
        activeOperationId = op
        activeTrackKey = trackKey
        currentFailure = null
        return op
    }

    @Synchronized
    fun onTrackSwitched(newTrackKey: String?): Boolean {
        if (newTrackKey == activeTrackKey) return false
        activeTrackKey = newTrackKey
        activeOperationId = idGen.incrementAndGet()
        val prev = currentFailure
        if (prev != null && prev.trackKey != newTrackKey) {
            currentFailure = null
            return true
        }
        return false
    }

    @Synchronized
    fun onCurrentTrackPlaying(trackKey: String): Boolean {
        val cur = currentFailure
        if (cur != null && cur.scope == PlaybackFailureScope.CurrentTrack && cur.trackKey == trackKey) {
            currentFailure = null
            return true
        }
        return false
    }

    @Synchronized
    fun recordCurrentTrackFailure(
        trackKey: String,
        trackTitle: String,
        source: Source,
        detail: DiagnosticDetail,
        expectedOperationId: Long? = null,
        canReload: Boolean = true,
        canSwitchSource: Boolean = false,
        signInAvailable: Boolean = true,
    ): PlaybackFailure? {
        if (expectedOperationId != null && expectedOperationId != activeOperationId) return null
        if (activeTrackKey != null && activeTrackKey != trackKey) return null
        val action = when {
            (detail.kind == FailureKind.AuthRequired || detail.kind == FailureKind.AuthExpired) && signInAvailable ->
                PlaybackRecoveryAction.SignInSource
            canReload -> PlaybackRecoveryAction.ReloadCurrent
            canSwitchSource -> PlaybackRecoveryAction.SwitchSource
            else -> PlaybackRecoveryAction.None
        }
        val f = PlaybackFailure(
            operationId = activeOperationId.takeIf { it > 0L } ?: idGen.incrementAndGet(),
            scope = PlaybackFailureScope.CurrentTrack,
            trackKey = trackKey,
            trackTitle = trackTitle,
            source = source,
            detail = detail,
            action = action,
        )
        currentFailure = f
        return f
    }

    @Synchronized
    fun recordAttemptedSelectionFailure(
        trackKey: String,
        trackTitle: String,
        source: Source,
        detail: DiagnosticDetail,
        signInAvailable: Boolean,
    ): PlaybackFailure {
        val action = if (signInAvailable && (detail.kind == FailureKind.AuthRequired || detail.kind == FailureKind.AuthExpired)) {
            PlaybackRecoveryAction.SignInSource
        } else {
            PlaybackRecoveryAction.None
        }
        val f = PlaybackFailure(
            operationId = idGen.incrementAndGet(),
            scope = PlaybackFailureScope.AttemptedSelection,
            trackKey = trackKey,
            trackTitle = trackTitle,
            source = source,
            detail = detail,
            action = action,
        )
        currentFailure = f
        return f
    }

    @Synchronized
    fun canRetryCurrent(
        expectedOperationId: Long,
        expectedTrackKey: String,
        currentTrackKey: String?,
    ): Boolean {
        val cur = currentFailure ?: return false
        if (cur.scope != PlaybackFailureScope.CurrentTrack) return false
        if (cur.operationId != expectedOperationId) return false
        if (cur.trackKey != expectedTrackKey) return false
        if (currentTrackKey != expectedTrackKey) return false
        currentFailure = null
        activeOperationId = idGen.incrementAndGet()
        return true
    }

    @Synchronized
    fun dismissFailure(operationId: Long? = null): Boolean {
        val cur = currentFailure ?: return false
        if (operationId != null && cur.operationId != operationId) return false
        currentFailure = null
        return true
    }

    @Synchronized
    fun emitNotice(kind: PlaybackNoticeKind): PlaybackNotice {
        val n = PlaybackNotice(id = idGen.incrementAndGet(), kind = kind)
        latestNotice = n
        return n
    }

    @Synchronized
    fun consumeNotice(id: Long): Boolean {
        if (latestNotice?.id != id) return false
        latestNotice = null
        return true
    }
}
