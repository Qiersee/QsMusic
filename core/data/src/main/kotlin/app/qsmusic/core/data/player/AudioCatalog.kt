package app.qsmusic.core.data.player

import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.serialization.json.*
import javax.inject.Inject

data class AudioOption(val quality: AudioQuality, val bitrate: Int = 0) {
    val rate: String get() = if (bitrate > 0) "${(bitrate.toLong() + 500) / 1000} kbps" else ""
}

data class StreamInfo(
    val key: String,
    val mime: String?,
    val codecs: String?,
    val sampleRate: Int,
    val bitrate: Int,
    val channels: Int,
    val bits: Int,
    val peak: Int,
) {
    val label get() = audioLabel(mime, sampleRate, bitrate)
    val codec get() = audioLabel(mime, -1, -1)
}

fun List<AudioOption>.selectedTier(preferred: AudioQuality, actual: StreamInfo?): AudioOption? {
    val rate = actual?.bitrate ?: -1
    val sameRate = if (rate > 0) filter { it.bitrate > 0 }
        .minByOrNull { kotlin.math.abs(it.bitrate - rate) }
        ?.takeIf { kotlin.math.abs(it.bitrate - rate) <= rate / 40 } else null
    if (sameRate != null) return sameRate
    val lossless = actual?.mime == "audio/flac" || actual?.mime == "audio/x-flac"
    val eligible = when {
        lossless -> filter { it.quality >= AudioQuality.Lossless }
        actual?.mime in listOf("audio/mpeg", "audio/aac", "audio/mp4a-latm", "audio/opus", "audio/vorbis") ->
            filter { it.quality < AudioQuality.Lossless }
        else -> this
    }
    return eligible.lastOrNull { it.quality <= preferred } ?: eligible.firstOrNull()
}

internal fun neteaseOptions(song: JsonObject, privilege: JsonObject?): List<AudioOption> {
    fun JsonObject.number(field: String) = (this[field] as? JsonPrimitive)?.intOrNull
    if ((privilege?.number("st") ?: 0) < 0) return emptyList()
    val ceiling = privilege?.number("pl") ?: return emptyList()
    val level = (privilege["plLevel"] as? JsonPrimitive)?.contentOrNull
    val maxTier = AudioQuality.entries.find { it.neteaseLevel == level }
    return listOf("l", "m", "h", "sq", "hr").mapIndexedNotNull { index, field ->
        val rate = (song[field] as? JsonObject)?.number("br") ?: return@mapIndexedNotNull null
        if (rate <= 0 || ceiling <= 0 || (maxTier?.let { index > it.ordinal } ?: (rate > ceiling))) null
        else AudioOption(AudioQuality.entries[index], rate)
    }.distinctBy { it.bitrate }
}

class AudioCatalog @Inject constructor(
    private val netease: app.qsmusic.core.data.netease.NeteaseApi,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    private val kugou: app.qsmusic.core.data.kugou.KugouApi,
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
) {
    suspend fun options(track: Track): List<AudioOption> =
        app.qsmusic.core.data.lx.LxSources.entries.value
            .firstOrNull { it.id == track.lxId && it.supports(track.source) }
            ?.tiers?.mapNotNull { tier ->
                when (tier) {
                    "128k" -> AudioOption(AudioQuality.Standard, 128000)
                    "320k" -> AudioOption(AudioQuality.Exhigh, 320000)
                    "flac" -> AudioOption(AudioQuality.Lossless)
                    "flac24bit" -> AudioOption(AudioQuality.HiRes)
                    else -> null
                }
            } ?: builtInOptions(track)

    private suspend fun builtInOptions(track: Track): List<AudioOption> = when (track.source) {
        Source.Netease -> netease.audioOptions(track.id)
        Source.QQ -> qq.audioOptions(track.id)
        Source.Kugou -> kugou.audioOptions(track.id)
        Source.Bilibili -> bilibili.audioOptions(track.id)
        Source.Qishui -> qishui.audioOptions(track.id)
        else -> emptyList()
    }
}
