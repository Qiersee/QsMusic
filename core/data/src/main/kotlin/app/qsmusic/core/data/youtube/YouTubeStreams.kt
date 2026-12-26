package app.qsmusic.core.data.youtube

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder
import app.qsmusic.core.data.MemoryLru
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class YouTubeStreams @Inject constructor() {
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.YouTubeStreams) }
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    private data class Cached(val url: String, val expiresAt: Long)
    private val cache = MemoryLru<Cached>(128)
    @Volatile private var visitor: Pair<String, Long>? = null

    private val _modes = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val modes: StateFlow<Map<String, Boolean>> = _modes

    fun mode(videoId: String): Boolean? = _modes.value[videoId]

    fun markWeb(videoId: String) = _modes.update { it + (videoId to false) }

    fun invalidate(videoId: String) { cache.remove(videoId) }

    suspend fun audioUrl(videoId: String): String? {
        cache[videoId]?.takeIf { it.expiresAt > SystemClock.elapsedRealtime() }?.let { return it.url }
        val url = runCatching {
            lock.withLock {
                try {
                    resolve(videoId)
                } catch (e: IOException) {
                    visitor = null
                    resolve(videoId)
                }
            }
        }
            .onFailure { Log.w(TAG, "native resolve failed for $videoId: ${it.message}") }
            .getOrNull()
        _modes.update { it + (videoId to (url != null)) }
        return url
    }

    private suspend fun resolve(videoId: String): String? = withContext(Dispatchers.IO) {
        cache[videoId]?.takeIf { it.expiresAt > SystemClock.elapsedRealtime() }?.let { return@withContext it.url }
        val vd = visitorData()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "VISIONOS")
                    put("clientVersion", "0.1")
                    put("osName", "VISION_OS")
                    put("osVersion", "1.3")
                    put("deviceMake", "Apple")
                    put("deviceModel", "RealityDevice14,1")
                    put("platform", "MOBILE")
                    put("hl", "en")
                    put("gl", "US")
                    put("visitorData", vd)
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", UA)
            .header("X-Goog-Visitor-Id", vd)
            .header("X-YouTube-Client-Name", "101")
            .header("X-YouTube-Client-Version", "0.1")
            .header("Origin", "https://music.youtube.com")
            .post(body.toString().toRequestBody(JSON_TYPE))
            .build()
        val root = http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("player ${res.code}")
            json.parseToJsonElement(res.body.string()).jsonObject
        }
        val status = root["playabilityStatus"]?.jsonObject?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != "OK") {
            visitor = null
            throw IOException("playability $status")
        }
        val reportedId = root["videoDetails"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
        if (!reportedId.isNullOrBlank() && reportedId != videoId) throw IOException("Unexpected video")
        val formats = root["streamingData"]?.jsonObject?.get("adaptiveFormats") as? JsonArray ?: throw IOException("no formats")
        val best = formats.mapNotNull { it as? JsonObject }
            .filter { it["mimeType"]?.jsonPrimitive?.contentOrNull?.startsWith("audio/") == true }
            .filter { it["url"]?.jsonPrimitive?.contentOrNull != null }
            .maxByOrNull { it["bitrate"]?.jsonPrimitive?.intOrNull ?: 0 }
            ?: throw IOException("no direct audio")
        val url = best["url"]!!.jsonPrimitive.content
        val expireSec = Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
        val ttl = expireSec?.let { it * 1000 - System.currentTimeMillis() - 10 * 60_000 }?.coerceAtLeast(60_000) ?: 3_600_000L
        cache[videoId] = Cached(url, SystemClock.elapsedRealtime() + ttl)
        url
    }

    private fun visitorData(): String {
        visitor?.takeIf { it.second > SystemClock.elapsedRealtime() }?.let { return it.first }
        val req = Request.Builder().url("https://music.youtube.com/sw.js_data").header("User-Agent", UA).build()
        val text = http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("sw.js_data ${res.code}")
            res.body.string()
        }
        val raw = Regex("Cg[A-Za-z0-9_%-]{20,}").find(text)?.value ?: throw IOException("no visitorData")
        val vd = URLDecoder.decode(raw, "UTF-8")
        visitor = vd to SystemClock.elapsedRealtime() + 6 * 3_600_000L
        return vd
    }

    companion object {
        private const val TAG = "YouTubeStreams"
        const val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15"
        private val JSON_TYPE = "application/json".toMediaType()
    }
}
