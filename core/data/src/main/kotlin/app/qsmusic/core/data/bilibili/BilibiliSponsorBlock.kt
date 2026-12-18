package app.qsmusic.core.data.bilibili

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class SkipSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String,
)

/**
 * Queries Bilibili SponsorBlock (bsbsb.top) for non-music / intro / outro / sponsor skip segments.
 */
@Singleton
class BilibiliSponsorBlock @Inject constructor() {
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.BilibiliSponsorBlock) }
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cache = ConcurrentHashMap<String, List<SkipSegment>>()

    suspend fun segments(trackId: String): List<SkipSegment> {
        val bvid = trackId.substringBefore('#').trim()
        if (!bvid.startsWith("BV", ignoreCase = true)) return emptyList()
        cache[bvid]?.let { return it }

        val fetched = withTimeoutOrNull(3_500L) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val url = "https://bsbsb.top/api/skipSegments".toHttpUrl().newBuilder()
                        .addQueryParameter("videoID", bvid)
                        .addQueryParameter("categories", """["music_offtopic","intro","outro","sponsor","selfpromo"]""")
                        .build().toString()
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "QsMusic/1.0 (Android)")
                        .build()
                    http.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) return@use emptyList()
                        val body = res.body?.string().orEmpty()
                        val arr = json.parseToJsonElement(body) as? JsonArray ?: return@use emptyList()
                        arr.mapNotNull { el ->
                            val obj = el as? JsonObject ?: return@mapNotNull null
                            val seg = obj["segment"] as? JsonArray ?: return@mapNotNull null
                            if (seg.size < 2) return@mapNotNull null
                            val s = (seg[0] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                            val e = (seg[1] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                            val cat = (obj["category"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                            if (e > s + 0.5) SkipSegment((s * 1000).toLong(), (e * 1000).toLong(), cat) else null
                        }.sortedBy { it.startMs }
                    }
                }.getOrDefault(emptyList())
            }
        }.orEmpty()

        cache[bvid] = fetched
        return fetched
    }
}
