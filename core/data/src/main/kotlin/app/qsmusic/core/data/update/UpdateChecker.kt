package app.qsmusic.core.data.update

import app.qsmusic.core.data.AppUpdates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

data class ReleaseInfo(val tag: String, val title: String, val notes: String, val url: String)

object UpdateChecker {
    private const val MIRROR = "https://qsmusic.qiersee.com/latest.json"

    suspend fun fetchLatestRelease(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val latest = attempt { AppUpdates.select(AppUpdates.fetch(AppUpdates.ENDPOINT, "application/vnd.github+json")) }
            ?: attempt { AppUpdates.selectFeed(AppUpdates.fetch("${AppUpdates.PROJECT}/releases.atom", "application/atom+xml")) }
            ?: attempt { mirror(AppUpdates.fetch(MIRROR, "application/json")) }
        latest?.let { ReleaseInfo(it.tag, "QsMusic ${it.tag}", it.notes, it.link) }
    }

    private inline fun attempt(read: () -> AppUpdates.Release?): AppUpdates.Release? = try {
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

    fun isNewerRelease(remoteTag: String, currentVersion: String) =
        AppUpdates.isNewer(remoteTag, currentVersion)
}
