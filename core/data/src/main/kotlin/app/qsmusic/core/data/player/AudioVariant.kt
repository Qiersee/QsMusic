package app.qsmusic.core.data.player

import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.AudioQuality.*

/** Provider evidence, never the requested tier, URL extension or output PCM format. */
internal data class AudioEncoding(val tier: AudioQuality?, val codec: String = "", val bitrate: Int = 0)

// Avoid a generated toString containing a signed playback address.
internal class AudioVariant(val url: String, val encoding: AudioEncoding)

internal fun providerEncoding(level: AudioQuality?, type: String?, rate: Int?): AudioEncoding {
    val codec = type?.trim()?.lowercase()?.takeIf { it in setOf("aac", "mp3", "m4a", "flac", "alac", "ogg", "opus") }.orEmpty()
    val bps = rate?.takeIf { it >= 8000 } ?: 0
    val tier = when {
        codec == "flac" || codec == "alac" -> if (level == HiRes) HiRes else Lossless
        bps in 1..159999 -> Standard
        bps in 160000..255999 -> Higher
        bps in 256000..399999 -> Exhigh
        bps == 0 && level != null && level < Lossless -> level
        else -> null
    }
    return AudioEncoding(tier, codec, bps)
}

/** Manual choices are ordinal. Automatic playback can compare real representations
 * against the measured budget, including catalogues with only two lossy tracks. */
internal fun List<AudioVariant>.chooseAudio(requested: AudioQuality, budget: Int?): AudioVariant? {
    if (isEmpty()) return null
    val rated = filter { it.encoding.bitrate > 0 }
    if (budget != null && rated.size == size) {
        val eligible = rated.filter { (it.encoding.tier ?: Standard) < Lossless || requested >= Lossless }
        val best = eligible.filter { it.encoding.bitrate <= budget }
            .maxWithOrNull(compareBy({ it.encoding.tier ?: Standard }, { it.encoding.bitrate }))
        return best ?: eligible.minByOrNull { it.encoding.bitrate } ?: minByOrNull { it.encoding.bitrate }
    }
    return filter { (it.encoding.tier ?: Standard) <= requested }.maxByOrNull { it.encoding.tier ?: Standard }
        ?: minByOrNull { it.encoding.tier ?: Standard }
}
