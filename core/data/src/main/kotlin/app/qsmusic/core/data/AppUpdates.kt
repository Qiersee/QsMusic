package app.qsmusic.core.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.*

object AppUpdates {
    const val PROJECT = "https://github.com/Qiersee/QsMusic"
    internal const val ENDPOINT = "https://api.github.com/repos/Qiersee/QsMusic/releases?per_page=100"

    data class Release(val tag: String, val notes: String) {
        val link get() = "$PROJECT/releases/tag/$tag"
    }

    private val pattern = Regex("""[vV]?(\d+)\.(\d+)\.(\d+)(?:\.b(\d+))?""")
    private data class Version(val major: Int, val minor: Int, val patch: Int, val beta: Int?) : Comparable<Version> {
        override fun compareTo(other: Version) = compareValuesBy(this, other,
            { it.major }, { it.minor }, { it.patch }, { it.beta == null }, { it.beta })
    }

    private fun parse(tag: String): Version? {
        val parts = pattern.matchEntire(tag.trim())?.groupValues ?: return null
        return Version(parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null,
            parts[3].toIntOrNull() ?: return null,
            if (parts[4].isEmpty()) null else parts[4].toIntOrNull() ?: return null)
    }

    internal fun select(body: String, installed: String? = null): Release? =
        published(body).first().takeIf { installed == null || isNewer(it.tag, installed) }

    internal fun published(body: String): List<Release> =
        Json.parseToJsonElement(body).jsonArray.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
            val version = parse(tag) ?: return@mapNotNull null
            version to Release(tag, obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }.sortedByDescending { it.first }.distinctBy { it.first }.map { it.second }
            .ifEmpty { error("No supported release") }

    // GitHub's public feed also includes prereleases and is independent of the API quota.
    internal fun selectFeed(feed: String, installed: String? = null): Release? =
        publishedFeed(feed).first().takeIf { installed == null || isNewer(it.tag, installed) }

    internal fun publishedFeed(feed: String): List<Release> {
        val href = Regex("""<link\s+[^>]*href=["']${Regex.escape(PROJECT)}/releases/tag/([^"']+)["']""")
        val content = Regex("""<content[^>]*>([\s\S]*?)</content>""")
        return Regex("""<entry\b[^>]*>([\s\S]*?)</entry>""").findAll(feed).mapNotNull { entry ->
            val tag = href.find(entry.value)?.groupValues?.get(1) ?: return@mapNotNull null
            val version = parse(tag) ?: return@mapNotNull null
            val notes = content.find(entry.value)?.groupValues?.get(1).orEmpty()
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace(Regex("""(?i)<(?:br\s*/?|/p|/li|/h[1-6])>"""), "\n")
                .replace(Regex("<[^>]+>"), "").replace("&quot;", "\"").replace("&amp;", "&").trim()
            version to Release(tag, notes)
        }.sortedByDescending { it.first }.distinctBy { it.first }.map { it.second }.toList()
            .ifEmpty { error("No supported release in feed") }
    }

    internal fun fetch(endpoint: String, accept: String): String {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 4500
            connection.readTimeout = 6000
            connection.useCaches = false
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("User-Agent", "QsMusic-Android")
            check(connection.responseCode == 200)
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    internal fun validTag(tag: String) = parse(tag) != null

    internal fun isNewer(remote: String, installed: String): Boolean {
        val next = parse(remote) ?: return false
        val current = parse(installed.removeSuffix("-pre")) ?: return false
        return next > current
    }
}
