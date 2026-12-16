package app.qsmusic.core.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tag: String,
    val title: String,
    val notes: String,
    val url: String,
    val apkUrl: String? = null,
    val prerelease: Boolean = false,
)

object UpdateChecker {
    const val GITHUB_REPO_URL = "https://github.com/Qiersee/QsMusic"
    private const val GITHUB_RELEASES_API = "https://api.github.com/repos/Qiersee/QsMusic/releases?per_page=10"
    const val CLOUDFLARE_SITE_URL = "https://qsmusic.qiersee.com"
    private const val CLOUDFLARE_LATEST_URL = "https://qsmusic.qiersee.com/latest.json"

    suspend fun fetchLatestRelease(): ReleaseInfo? = withContext(Dispatchers.IO) {
        runCatching { fetchFromGitHub() }.getOrNull()
            ?: runCatching { fetchFromCloudflare() }.getOrNull()
    }

    suspend fun checkForUpdate(currentVersion: String): ReleaseInfo? {
        if (currentVersion.isBlank()) return null
        val latest = fetchLatestRelease() ?: return null
        return if (isNewerRelease(latest.tag, currentVersion)) latest else null
    }

    private fun fetchFromGitHub(): ReleaseInfo? {
        val conn = (URL(GITHUB_RELEASES_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4_500
            readTimeout = 4_500
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "QsMusic-Android")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false)) continue
                val tag = obj.optString("tag_name").trim()
                if (tag.isEmpty()) continue
                val title = obj.optString("name").trim().ifEmpty { tag }
                val body = obj.optString("body").trim()
                val url = obj.optString("html_url").trim().ifEmpty { "$GITHUB_REPO_URL/releases" }
                val pre = obj.optBoolean("prerelease", false)
                val assets = obj.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (j in 0 until assets.length()) {
                        val a = assets.optJSONObject(j) ?: continue
                        val dl = a.optString("browser_download_url").trim()
                        if (dl.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = dl
                            break
                        }
                    }
                }
                return ReleaseInfo(tag = tag, title = title, notes = body, url = url, apkUrl = apkUrl, prerelease = pre)
            }
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchFromCloudflare(): ReleaseInfo? {
        val conn = (URL(CLOUDFLARE_LATEST_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 6_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "QsMusic-Android")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JSONObject(text)
            val tag = obj.optString("tag").trim().ifEmpty { obj.optString("version").trim() }
            if (tag.isEmpty()) return null
            val title = obj.optString("title").trim().ifEmpty { "QsMusic $tag" }
            val notes = obj.optString("notes").trim()
            val url = obj.optString("url").trim().ifEmpty { CLOUDFLARE_SITE_URL }
            val apkUrl = obj.optString("apkUrl").trim().takeIf { it.isNotEmpty() }
            val pre = obj.optBoolean("prerelease", false)
            ReleaseInfo(tag = tag, title = title, notes = notes, url = url, apkUrl = apkUrl, prerelease = pre)
        } finally {
            conn.disconnect()
        }
    }

    fun isNewerRelease(remoteTag: String, currentVersion: String): Boolean {
        val r = remoteTag.removePrefix("v").removePrefix("V").trim()
        val c = currentVersion.removePrefix("v").removePrefix("V").trim()
        if (r.isEmpty() || r.equals(c, ignoreCase = true)) return false
        fun parseParts(v: String): Pair<List<Int>, Int> {
            val main = v.substringBefore('-').substringBefore(".b").substringBefore("b")
            val nums = Regex("\\d+").findAll(main).map { it.value.toIntOrNull() ?: 0 }.toList()
            val betaNum = Regex("(?:\\.b|beta|b)(\\d+)", RegexOption.IGNORE_CASE).find(v)?.groupValues?.get(1)?.toIntOrNull()
            val devNum = Regex("dev(\\d+)", RegexOption.IGNORE_CASE).find(v)?.groupValues?.get(1)?.toIntOrNull()
            val rank = when {
                betaNum != null -> betaNum
                devNum != null -> -10000 + devNum
                else -> Int.MAX_VALUE
            }
            return nums to rank
        }
        val (rNums, rRank) = parseParts(r)
        val (cNums, cRank) = parseParts(c)
        val len = maxOf(rNums.size, cNums.size)
        for (i in 0 until len) {
            val rv = rNums.getOrElse(i) { 0 }
            val cv = cNums.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return rRank > cRank
    }
}
