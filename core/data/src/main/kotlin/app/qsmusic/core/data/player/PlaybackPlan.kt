package app.qsmusic.core.data.player

import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track

private val musicSources = setOf(Source.Netease, Source.Kugou, Source.QQ, Source.Qishui)

internal fun AppSettings.recoverySources(origin: Source, override: Source?): List<Source> {
    if (!autoSwitchSource || override != null || origin == Source.Local) return emptyList()
    return playbackPriority.distinct().filter {
        it != Source.Local && it != origin && (pinnedSources.isEmpty() || it in pinnedSources) &&
            isFeatureEnabled(it, PlatformFeature.Playback) && isFeatureEnabled(it, PlatformFeature.Search)
    }
}

internal fun Track.matchesForRecovery(other: Track): Boolean {
    fun normalized(text: String) = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
        .lowercase().filterNot(Char::isWhitespace)
    val titleKey = normalized(title)
    val singer = artists.firstOrNull()?.name?.let(::normalized).orEmpty()
    return titleKey.isNotEmpty() && titleKey == normalized(other.title) &&
        singer.isNotEmpty() && singer == other.artists.firstOrNull()?.name?.let(::normalized) &&
        durationMs > 0 && other.durationMs > 0 && kotlin.math.abs(durationMs - other.durationMs) <= 2500
}

internal fun canPreload(nextId: String?): Boolean =
    nextId != null && musicSources.any { nextId.startsWith(it.name + ":", ignoreCase = true) }

internal fun mixable(id: String?) = canPreload(id) || id?.startsWith("local:", true) == true

internal fun fadeFraction(elapsed: Long, length: Long): Float {
    if (length <= 0) return 1f
    val x = (elapsed.toFloat() / length).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

internal fun audioLabel(mime: String?, sampleRate: Int, bitrate: Int): String {
    val codec = when (mime) {
        "audio/mp4a-latm", "audio/aac" -> "AAC"
        "audio/mpeg" -> "MP3"
        "audio/raw" -> "PCM"
        "audio/x-flac" -> "FLAC"
        else -> mime?.takeIf { it.startsWith("audio/") }?.substringAfter('/')?.uppercase()
    }
    val rate = if (sampleRate > 0) (sampleRate / 1000.0).toString().removeSuffix(".0") + " kHz" else null
    val kbps = if (bitrate > 0) ((bitrate.toLong() + 500) / 1000).toString() + " kbps" else null
    return listOfNotNull(codec, rate, kbps).joinToString(" · ")
}

internal fun preloadSeconds(bitsPerSecond: Long, rebuffering: Boolean): Int = when {
    rebuffering -> 0
    bitsPerSecond <= 0 -> 4
    bitsPerSecond < 1_500_000 -> 6
    bitsPerSecond < 5_000_000 -> 4
    else -> 3
}

internal fun isOutputFailure(code: Int): Boolean =
    code == androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
        code == androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED

internal fun AppSettings.canOffload() =
    powerSaving && !soundScenes.activeMix && !soundScenes.speedActive && !eqEnabled && !loudnessNormalization && crossfadeSec == 0

internal fun exposesAudioFormat(id: String, mime: String?): Boolean =
    mixable(id) || id.startsWith("bilibili:", true) ||
        (id.startsWith("youtube:", true) && mime in setOf("audio/mp4a-latm", "audio/opus", "audio/vorbis", "audio/aac"))

internal fun bufferTargetUs(bitrate: Long, speed: Float): Long = when {
    speed > 1f -> 50_000_000L
    bitrate in 1..1_500_000L -> 45_000_000L
    bitrate >= 5_000_000L -> 18_000_000L
    else -> 30_000_000L
}

internal fun AppSettings.recoveryOrder(origin: Source, override: Source?, allowed: Set<Source>, attempted: Set<String>): List<Source> {
    if (origin == Source.Local) return emptyList()
    val same = if ((override == null || override == origin) && (override != null || pinnedSources.isEmpty() || origin in pinnedSources))
        listOf(origin) else emptyList()
    return (same + recoverySources(origin, override)).filter { source ->
        source in allowed && attempted.count { it.startsWith(source.name.lowercase() + ":") } <
            (if (source == origin) 3 else 1)
    }
}

internal fun Track.bestRecording(hits: List<Track>, source: Source, attempted: Set<String>): Track? =
    hits.asSequence().filter {
        it.source == source && it.key != key && it.key !in attempted && it.matchesForRecovery(this)
    }.minByOrNull { kotlin.math.abs(it.durationMs - durationMs) }

internal fun nextPlayableIndex(current: Int, next: Int, count: Int, skipped: Set<Int>, stopAfter: Boolean): Int? =
    next.takeIf { !stopAfter && it in 0 until count && it != current && it !in skipped }
