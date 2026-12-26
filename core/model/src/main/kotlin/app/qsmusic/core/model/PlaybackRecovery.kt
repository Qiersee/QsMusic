package app.qsmusic.core.model

enum class PlaybackFailureScope {
    CurrentTrack,
    AttemptedSelection,
}

enum class PlaybackRecoveryAction {
    ReloadCurrent,
    SignInSource,
    SwitchSource,
    None,
}

data class PlaybackFailure(
    val operationId: Long,
    val scope: PlaybackFailureScope,
    val trackKey: String,
    val trackTitle: String,
    val source: Source,
    val detail: DiagnosticDetail,
    val action: PlaybackRecoveryAction,
)

enum class PlaybackNoticeKind {
    SkippedNonMusicSegment,
}

data class PlaybackNotice(
    val id: Long,
    val kind: PlaybackNoticeKind,
)
