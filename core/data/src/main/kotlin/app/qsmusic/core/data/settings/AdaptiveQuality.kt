package app.qsmusic.core.data.settings

import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Source

/** Only real network transfers contribute. Never change representations at a byte offset. */
internal class AdaptiveQuality {
    private var network = Long.MIN_VALUE
    private var at = 0L
    private var estimate = 0L
    private var samples = 0

    @Synchronized
    fun sample(id: Long, now: Long, bytes: Long, elapsedMs: Long) {
        if (bytes < 32_768 || elapsedMs <= 0 || elapsedMs > 60_000) return
        val speed = (bytes * 8000 / elapsedMs).coerceIn(1, 100_000_000)
        estimate = when {
            id != network || now - at !in 0..90_000L -> { samples = 0; speed }
            speed < estimate -> speed
            else -> (estimate * 2 + speed) / 3
        }
        samples++
        network = id
        at = now
    }

    @Synchronized
    fun select(id: Long, now: Long, downKbps: Int, wifi: Boolean, source: Source?): AudioQuality {
        val fresh = network == id && now - at in 0..90_000L
        // A link's advertised capacity is not a throughput measurement.
        val bps = when {
            fresh -> estimate
            downKbps > 0 -> (downKbps * 500L).coerceAtMost(if (wifi) 4_000_000 else 1_000_000)
            wifi -> 1_000_000L
            else -> 400_000L
        }
        return when {
            bps >= 10_000_000 && fresh && samples >= 2 &&
                (source == null || source == Source.Netease || source == Source.Kugou) -> AudioQuality.HiRes
            bps >= 3_000_000 -> AudioQuality.Lossless
            bps >= 720_000 -> AudioQuality.Exhigh
            bps >= 440_000 && (source == Source.Netease || source == Source.Bilibili) -> AudioQuality.Higher
            else -> AudioQuality.Standard
        }
    }
}
