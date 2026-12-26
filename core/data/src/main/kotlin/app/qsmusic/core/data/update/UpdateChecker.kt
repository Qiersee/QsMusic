package app.qsmusic.core.data.update

import app.qsmusic.core.data.AppUpdates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

data class ReleaseInfo(val tag: String, val title: String, val notes: String, val url: String, val prerelease: Boolean = false)

object UpdateChecker {
    const val CLOUDFLARE_SITE_URL = "https://qsmusic.qiersee.com"
    private const val MIRROR = "https://qsmusic.qiersee.com/latest.json"

    suspend fun fetchLatestRelease(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val releases = attempt { AppUpdates.published(AppUpdates.fetch(AppUpdates.ENDPOINT, "application/vnd.github+json")) }
            ?: attempt { AppUpdates.publishedFeed(AppUpdates.fetch("${AppUpdates.PROJECT}/releases.atom", "application/atom+xml")) }
            ?: attempt { mirror(AppUpdates.fetch(MIRROR, "application/json"))?.let(::listOf) }
            ?: return@withContext null
        releases.firstOrNull()?.let { ReleaseInfo(it.tag, "QsMusic ${it.tag}", it.notes, it.link) }
    }

    private inline fun <T> attempt(read: () -> T?): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    internal fun mirror(text: String): AppUpdates.Release? {
        val obj = Json.parseToJsonElement(text).jsonObject
        val tag = listOf("tag", "version").firstNotNullOfOrNull {
            obj[it]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
        } ?: return null
        if (!AppUpdates.validTag(tag)) return null
        return AppUpdates.Release(tag, obj["notes"]?.jsonPrimitive?.contentOrNull.orEmpty())
    }

    suspend fun checkForUpdate(currentVersion: String): ReleaseInfo? =
        fetchLatestRelease()?.takeIf { isNewerRelease(it.tag, currentVersion) }

    fun isNewerRelease(remoteTag: String, currentVersion: String): Boolean {
        val baseline = when {
            currentVersion.matches(Regex("dev [0-9]+")) -> "0.1.0.b0"
            "-dev" in currentVersion -> currentVersion.substringBefore("-dev") + ".b0"
            else -> currentVersion
        }
        return AppUpdates.isNewer(remoteTag, baseline)
    }
}
