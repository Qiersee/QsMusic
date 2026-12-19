package app.qsmusic.core.data.player

import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Source
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

/** Only a successful lookup with no usable media permits a different quality. */
internal class EmptyStream(message: String) : IOException(message)

internal fun playbackOptions(source: Source, requested: AudioQuality, position: Long): List<AudioQuality> {
    if (position != 0L || source != Source.Netease && source != Source.Kugou) return listOf(requested)
    if (source == Source.Kugou && requested == AudioQuality.HiRes)
        return listOf(requested, AudioQuality.Lossless, AudioQuality.Exhigh, AudioQuality.Standard)
    return listOf(requested, AudioQuality.Exhigh, AudioQuality.Standard)
        .filter { it.ordinal <= requested.ordinal }.distinct()
}

internal class StreamStatus(val status: Int, message: String) : IOException(message)

internal fun JsonObject.streamStatus(): Int? =
    sequenceOf("code", "errcode", "error_code").mapNotNull { (this[it] as? JsonPrimitive)?.intOrNull }
        .firstOrNull { it == 401 || it == 403 || it == 429 || it in 500..599 }

internal fun JsonObject.mediaUrl(): String? =
    sequenceOf("url", "backup_url", "backupUrl").flatMap { field ->
        when (val value = this[field]) {
            is JsonArray -> value.asSequence()
            else -> sequenceOf(value)
        }
    }.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
        .firstOrNull { it.toHttpUrlOrNull() != null }

internal data class KugouFiles(val base: String?, val high: String?, val lossless: String?, val hires: String?,
    val album: String? = null, val albumAudio: String? = null) {
    fun hasTier(q: AudioQuality): Boolean = when (q) {
        AudioQuality.HiRes -> hires != null
        AudioQuality.Lossless -> lossless != null
        AudioQuality.Exhigh -> high != null
        else -> true
    }
    fun fileFor(quality: AudioQuality): String? = when (quality) {
        AudioQuality.HiRes -> hires ?: lossless ?: high ?: base
        AudioQuality.Lossless -> lossless ?: high ?: base
        AudioQuality.Exhigh -> high ?: base ?: lossless
        AudioQuality.Standard, AudioQuality.Higher -> base ?: high ?: lossless
    }
    companion object {
        fun parse(row: JsonObject): KugouFiles {
            fun field(vararg names: String) = names.firstNotNullOfOrNull {
                (row[it] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { value ->
                    value.isNotEmpty() && value != "0" && !value.equals("null", true)
                }
            }
            return KugouFiles(field("FileHash", "hash"), field("HQFileHash", "320hash"),
                field("SQFileHash", "sqhash"), field("ResFileHash", "hash_high"),
                field("AlbumID", "album_id", "albumid")?.toLongOrNull()?.takeIf { it > 0 }?.toString(),
                field("MixSongID", "album_audio_id")?.toLongOrNull()?.takeIf { it > 0 }?.toString())
        }
    }
}

internal fun stopPlaybackRetry(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(8).any {
        when (it) {
            is EmptyStream -> true
            is StreamStatus -> it.status in setOf(401, 403, 429)
            is app.qsmusic.core.data.netease.NeteaseException -> it.code in setOf(401, 403, 429)
            else -> false
        }
    }
