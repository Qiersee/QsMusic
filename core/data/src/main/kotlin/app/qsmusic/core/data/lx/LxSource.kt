package app.qsmusic.core.data.lx

import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.serialization.json.*

internal object LxSource {
    val platforms = mapOf(Source.Netease to "wy", Source.QQ to "tx", Source.Kugou to "kg")
    private val tiers = listOf("128k", "320k", "flac", "flac24bit")
    private val field = Regex("""(?m)^[ \t]*\*?[ \t]*@(name|description|version|author|homepage)[ \t]+([^\r\n]*)""")

    fun metadata(script: String): Map<String, String> {
        val header = script.removePrefix("\uFEFF").trimStart().take(8192)
        if (!header.startsWith("/*") || "*/" !in header) return emptyMap()
        return field.findAll(header.substringBefore("*/").drop(2).removePrefix("*").removePrefix("!"))
            .associate { it.groupValues[1] to it.groupValues[2].trim().take(256) }
    }

    fun capabilities(event: JsonObject): Map<String, List<String>> {
        val sources = event["sources"] as? JsonObject ?: return emptyMap()
        return buildMap {
            for (id in platforms.values) {
                val entry = sources[id] as? JsonObject ?: continue
                if ("type" in entry && entry["type"] != JsonPrimitive("music")) continue
                val actions = entry["actions"] as? JsonArray ?: continue
                if (JsonPrimitive("musicUrl") !in actions) continue
                val available = (entry["qualitys"] ?: entry["qualities"]) as? JsonArray ?: continue
                val supported = tiers.filter { JsonPrimitive(it) in available }
                if (supported.isNotEmpty()) put(id, supported)
            }
        }
    }

    fun playbackUrl(result: JsonElement): String? {
        val url = (result as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (url.length !in 1..8192) return null
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank() ||
            uri.rawUserInfo != null || uri.port == 0 || uri.port > 65535) return null
        return url
    }

    fun request(track: Track, quality: AudioQuality, sources: Map<String, List<String>>): JsonObject? {
        val id = platforms[track.source] ?: return null
        val supported = sources[id] ?: return null
        val maxTier = when (quality) {
            AudioQuality.Standard, AudioQuality.Higher -> 0
            AudioQuality.Exhigh -> 1
            AudioQuality.Lossless -> 2
            AudioQuality.HiRes -> 3
        }
        val tier = tiers.take(maxTier + 1).lastOrNull { it in supported } ?: return null
        val duration = track.durationMs.coerceAtLeast(0L) / 1000L
        return buildJsonObject {
            put("source", id)
            put("action", "musicUrl")
            putJsonObject("info") {
                put("type", tier)
                putJsonObject("musicInfo") {
                    put("source", id)
                    put("name", track.title)
                    put("singer", track.artistText)
                    put("albumName", track.album)
                    put("albumId", track.albumId.orEmpty())
                    put("interval", "%02d:%02d".format(java.util.Locale.ROOT, duration / 60, duration % 60))
                    if (track.source == Source.Kugou) put("hash", track.id)
                    else put("songmid", track.id)
                }
            }
        }
    }
}
