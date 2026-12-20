package app.qsmusic.core.data.qq

import app.qsmusic.core.model.AudioQuality
import kotlinx.serialization.json.*
import java.io.IOException
import java.util.Base64

internal fun JsonObject.field(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { (get(it) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }

internal fun JsonObject.songRow(): JsonObject =
    listOf("songInfo", "musicData", "track_info").firstNotNullOfOrNull { this[it] as? JsonObject } ?: this

internal data class QqMedia(val mid: String, val file: String, val id: Long?, val type: Int) {
    fun variants(quality: AudioQuality): List<String> = buildList {
        if (quality == AudioQuality.Lossless || quality == AudioQuality.HiRes) add("F000$file.flac")
        if (quality != AudioQuality.Standard && quality != AudioQuality.Higher) add("M800$file.mp3")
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
            return QqMedia(mid, file, row.field("id", "songid")?.toLongOrNull(),
                row.field("type", "songtype")?.toIntOrNull() ?: 0)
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

internal fun qqUrls(data: JsonObject, files: List<String>): Map<String, String> {
    val host = (data["sip"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        ?.firstOrNull { it.startsWith("http") } ?: "https://ws.stream.qqmusic.qq.com/"
    val urls = (data["midurlinfo"] as? JsonArray).orEmpty().mapIndexedNotNull { index, item ->
        val row = item as? JsonObject ?: return@mapIndexedNotNull null
        val file = row.field("filename") ?: files.getOrNull(index) ?: return@mapIndexedNotNull null
        val path = row.field("purl") ?: return@mapIndexedNotNull null
        if (row.field("result")?.let { it != "0" } == true) return@mapIndexedNotNull null
        val url = if (path.startsWith("http")) path else host.trimEnd('/') + "/" + path.trimStart('/')
        file to url.replaceFirst("http://", "https://")
    }.toMap()
    return files.mapNotNull { file -> urls[file]?.let { file to it } }.toMap()
}
