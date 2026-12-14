package app.qsmusic.core.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    internal fun select(body: String, installed: String): Release? {
        val current = requireNotNull(parse(installed.removeSuffix("-pre")))
        val latest = Json.parseToJsonElement(body).jsonArray.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
            val version = parse(tag) ?: return@mapNotNull null
            version to Release(tag, obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }.maxByOrNull { it.first } ?: error("No supported release")
        return latest.second.takeIf { latest.first > current }
    }

    // GitHub's public feed also includes prereleases and is independent of the API quota.
    internal fun selectFeed(feed: String, installed: String): Release? {
        val current = requireNotNull(parse(installed.removeSuffix("-pre")))
        val href = Regex("""<link\s+[^>]*href=["']${Regex.escape(PROJECT)}/releases/tag/([^"']+)["']""")
        val latest = href.findAll(feed).mapNotNull { match ->
            val tag = match.groupValues[1]
            val version = parse(tag) ?: return@mapNotNull null
            version to Release(tag, "")
        }.maxByOrNull { it.first } ?: error("No supported release in feed")
        return latest.second.takeIf { latest.first > current }
    }

    private fun fetch(endpoint: String, accept: String): String {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 10000
            connection.useCaches = false
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("User-Agent", "QsMusic-Android")
            check(connection.responseCode == 200)
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun check(installed: String): Release? = withContext(Dispatchers.IO) {
        try {
            select(fetch(ENDPOINT, "application/vnd.github+json"), installed)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            selectFeed(fetch("$PROJECT/releases.atom", "application/atom+xml"), installed)
        }
    }
}
