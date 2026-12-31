package app.qsmusic.core.data.qq

import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.data.player.AudioEncoding
import app.qsmusic.core.data.player.AudioVariant
import kotlinx.serialization.json.*
import java.io.IOException
import java.util.Base64

internal fun JsonObject.field(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { (get(it) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }

internal fun JsonObject.songRow(): JsonObject =
    listOf("songInfo", "musicData", "track_info").firstNotNullOfOrNull { this[it] as? JsonObject } ?: this

internal data class QqMedia(val mid: String, val file: String, val id: Long?, val type: Int,
    val hires: Boolean? = null, val aac192: Boolean? = null,
) {
    fun variants(quality: AudioQuality, extended: Boolean = false): List<String> = buildList {
        if (extended && quality == AudioQuality.HiRes && hires == true) add("RS01$file.flac")
        if (quality == AudioQuality.Lossless || quality == AudioQuality.HiRes) add("F000$file.flac")
        if (quality != AudioQuality.Standard && quality != AudioQuality.Higher) add("M800$file.mp3")
        if (extended && quality >= AudioQuality.Higher && aac192 == true) add("C600$file.m4a")
        add("M500$file.mp3")
        add("C400$file.m4a")
    }

    fun editParams(dir: Int, tid: Long) = buildJsonObject {
        put("dirId", dir)
        put("tid", tid)
        put("bFmtUtf8", true)
        putJsonArray("v_songInfo") {
            addJsonObject {
                put("songId", requireNotNull(id?.takeIf { it > 0 }))
                put("songType", when (type) {
                    0, 1 -> 0
                    5, 111, 112, 113 -> type
                    else -> 1
                })
            }
        }
    }

    companion object {
        fun parse(row: JsonObject): QqMedia? {
            val mid = row.field("mid", "songmid") ?: return null
            val file = (row["file"] as? JsonObject)?.field("media_mid", "mediaMid")
                ?: row.field("strMediaMid", "media_mid") ?: mid
            val metadata = row["file"] as? JsonObject
            fun available(key: String) = metadata?.field(key)?.toLongOrNull()?.let { it > 0 }
            return QqMedia(mid, file, row.field("id", "songid")?.toLongOrNull(),
                row.field("type", "songtype")?.toIntOrNull() ?: 0, available("size_hires"), available("size_192aac"))
        }
    }
}

internal fun decodeQqLrc(raw: String?): String? {
    val input = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val text = if (input.startsWith("[")) input else try {
        String(Base64.getMimeDecoder().decode(input), Charsets.UTF_8)
    } catch (_: IllegalArgumentException) { return null }
    return text.takeIf { it.contains(Regex("""\[\d+:\d+""")) }
        ?.replace("&#39;", "'")?.replace("&quot;", "\"")?.replace("&amp;", "&")
}

internal suspend fun <T> collectQqPages(
    size: Int, key: (T) -> String, load: suspend (Int) -> Pair<List<T>, Boolean?>,
): List<T> {
    val all = linkedMapOf<String, T>()
    var offset = 0
    repeat(200) {
        val (rows, more) = load(offset)
        val before = all.size
        rows.forEach { all.putIfAbsent(key(it), it) }
        if (more == false || (more == null && rows.size < size)) return all.values.toList()
        if (all.size == before) {
            if (more == true) throw IOException("Incomplete QQ Music page")
            return all.values.toList()
        }
        offset += rows.size
    }
    throw IOException("QQ Music page limit")
}

internal fun qqUrls(data: JsonObject, files: List<String>): Map<String, String> =
    qqVariants(data, files).mapValues { it.value.url }

internal fun qqVariants(data: JsonObject, files: List<String>): Map<String, AudioVariant> {
    val host = (data["sip"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        ?.firstOrNull { it.startsWith("http") } ?: "https://ws.stream.qqmusic.qq.com/"
    val urls = (data["midurlinfo"] as? JsonArray).orEmpty().mapIndexedNotNull { index, item ->
        val row = item as? JsonObject ?: return@mapIndexedNotNull null
        val path = row.field("purl") ?: return@mapIndexedNotNull null
        val pathFile = path.substringBefore('?').substringAfterLast('/').takeIf { it in files }
        val reported = pathFile ?: row.field("filename")
        val file = reported ?: files.getOrNull(index) ?: return@mapIndexedNotNull null
        if (row.field("result")?.let { it != "0" } == true) return@mapIndexedNotNull null
        val url = if (path.startsWith("http")) path else host.trimEnd('/') + "/" + path.trimStart('/')
        // Array position alone is sufficient to try playback, never to certify lossless.
        val encoding = when (reported?.take(4)) {
            "RS01" -> AudioEncoding(AudioQuality.HiRes, "flac")
            "C600" -> AudioEncoding(AudioQuality.Higher, "m4a", 192000)
            "F000" -> AudioEncoding(AudioQuality.Lossless, "flac")
            "M800" -> AudioEncoding(AudioQuality.Exhigh, "mp3", 320000)
            "M500" -> AudioEncoding(AudioQuality.Standard, "mp3", 128000)
            "C400" -> AudioEncoding(AudioQuality.Standard, "m4a")
            else -> AudioEncoding(null)
        }
        if (file.isExtendedQq() && (file != reported || row.field("result") != "0")) return@mapIndexedNotNull null
        file to AudioVariant(url.replaceFirst("http://", "https://"), encoding)
    }.toMap()
    val baseUrls = urls.filterKeys { !it.isExtendedQq() }.values.map { it.url.substringBefore('?') }.toSet()
    return files.mapNotNull { file ->
        val stream = urls[file] ?: return@mapNotNull null
        if (file.isExtendedQq() && stream.url.substringBefore('?') in baseUrls) null else file to stream
    }.toMap()
}

internal fun String.isExtendedQq() = startsWith("RS01") || startsWith("C600")

// Read only STREAMINFO. The advertised candidate alone cannot prove a high-resolution stream.
internal fun qqHeaderMatches(file: String, header: ByteArray): Boolean {
    if (header.size < 42) return false
    fun byte(index: Int) = header[index].toInt() and 255
    if (file.startsWith("C600")) return String(header, 4, 4, Charsets.US_ASCII) == "ftyp"
    if (!file.startsWith("RS01") || String(header, 0, 4, Charsets.US_ASCII) != "fLaC" ||
        byte(4) and 127 != 0 || byte(5) != 0 || byte(6) != 0 || byte(7) != 34) return false
    val rate = (byte(18) shl 12) or (byte(19) shl 4) or (byte(20) shr 4)
    val depth = ((byte(20) and 1) shl 4) + (byte(21) shr 4) + 1
    return rate in 44100..768000 && depth in 17..32
}
