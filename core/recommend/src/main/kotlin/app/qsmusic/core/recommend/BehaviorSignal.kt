package app.qsmusic.core.recommend

import java.time.Instant
import java.time.ZoneId

enum class BehaviorType(val weight: Double, val countsAsPlay: Boolean) {
    CompletePlay(weight = 3.0, countsAsPlay = true),
    SubstantialPlay(weight = 1.5, countsAsPlay = true),
    Replay(weight = 2.2, countsAsPlay = true),
    ExplicitLike(weight = 4.2, countsAsPlay = false),
    AddToPlaylist(weight = 3.2, countsAsPlay = false),
    ExplicitUnlike(weight = -3.2, countsAsPlay = false),
    EarlySkip(weight = -2.4, countsAsPlay = false),
    MidSkip(weight = -0.6, countsAsPlay = false),
    PassiveExposure(weight = 0.15, countsAsPlay = false),
}

object BehaviorClassifier {

    fun classifyPlayback(
        listenedMs: Long,
        durationMs: Long,
        userSkipped: Boolean,
        playedWithin24h: Boolean,
    ): BehaviorType {
        val ratio = if (durationMs > 0L) listenedMs.toDouble() / durationMs.toDouble() else -1.0
        val completed = (ratio >= 0.78) || (listenedMs >= 120_000L && (!userSkipped || ratio >= 0.65))
        if (completed) return if (playedWithin24h) BehaviorType.Replay else BehaviorType.CompletePlay

        val substantial = (ratio >= 0.45) || (listenedMs >= 45_000L)
        if (substantial) return BehaviorType.SubstantialPlay

        if (userSkipped) {
            if (listenedMs < 20_000L && (ratio < 0.0 || ratio < 0.20)) return BehaviorType.EarlySkip
            return BehaviorType.MidSkip
        }
        return BehaviorType.PassiveExposure
    }

    fun timeBucketFor(epochMs: Long): Int {
        val hour = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).hour
        return when (hour) {
            in 5..10 -> 0
            in 11..16 -> 1
            in 17..22 -> 2
            else -> 3
        }
    }
}
