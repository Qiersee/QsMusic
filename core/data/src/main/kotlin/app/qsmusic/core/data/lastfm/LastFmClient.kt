package app.qsmusic.core.data.lastfm

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import android.content.Context
import app.qsmusic.core.recommend.ListeningStatsRepository
import app.qsmusic.core.recommend.ScrobbleRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class LastFmSession(
    val username: String = "",
    val apiKey: String = "",
    val apiSecret: String = "",
    val connected: Boolean = false,
    val lastUploadedAtMs: Long = 0L,
)

data class LastFmUploadResult(
    val uploaded: Int,
    val ignored: Int,
    val total: Int,
)

@Singleton
class LastFmClient @Inject constructor(
    @ApplicationContext context: Context,
    private val statsRepo: ListeningStatsRepository,
) {
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.LastFmClient) }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val prefs = context.getSharedPreferences("lastfm", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _session = MutableStateFlow(readSession())
    val session: StateFlow<LastFmSession> = _session.asStateFlow()

    private fun readSession(): LastFmSession {
        val key = prefs.getString(KEY_API_KEY, "").orEmpty()
        val secret = prefs.getString(KEY_API_SECRET, "").orEmpty()
        val user = prefs.getString(KEY_USERNAME, "").orEmpty()
        val sk = prefs.getString(KEY_SESSION_KEY, "").orEmpty()
        val lastAt = prefs.getLong(KEY_LAST_UPLOADED_AT, 0L)
        return LastFmSession(
            username = user,
            apiKey = key,
            apiSecret = secret,
            connected = sk.isNotBlank() && key.isNotBlank() && secret.isNotBlank(),
            lastUploadedAtMs = lastAt,
        )
    }

    suspend fun pendingCount(): Int {
        val s = _session.value
        val minMs = System.currentTimeMillis() - FOURTEEN_DAYS_MS
        return statsRepo.scrobbleCandidates(s.lastUploadedAtMs, minMs).size
    }

    suspend fun authenticate(
        apiKey: String,
        apiSecret: String,
        username: String,
        password: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val k = apiKey.trim()
            val sec = apiSecret.trim()
            val u = username.trim()
            val p = password
            require(k.isNotBlank() && sec.isNotBlank()) { "请填写 API Key 与 Shared Secret" }
            require(u.isNotBlank() && p.isNotBlank()) { "请填写 Last.fm 用户名与密码" }

            val params = TreeMap<String, String>().apply {
                put("api_key", k)
                put("method", "auth.getMobileSession")
                put("password", p)
                put("username", u)
            }
            val obj = postSigned(params, sec)
            val sess = obj["session"]?.jsonObject ?: throw IOException("Last.fm 返回数据无效")
            val sk = sess["key"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw IOException("未获取到 Last.fm Session Key")
            val name = sess["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: u

            prefs.edit()
                .putString(KEY_API_KEY, k)
                .putString(KEY_API_SECRET, sec)
                .putString(KEY_USERNAME, name)
                .putString(KEY_SESSION_KEY, sk)
                .apply()
            _session.value = readSession()
            name
        }
    }

    suspend fun uploadPendingScrobbles(reuploadAllRecent: Boolean = false): Result<LastFmUploadResult> = withContext(Dispatchers.IO) {
        runCatching {
            val k = prefs.getString(KEY_API_KEY, "").orEmpty()
            val sec = prefs.getString(KEY_API_SECRET, "").orEmpty()
            val sk = prefs.getString(KEY_SESSION_KEY, "").orEmpty()
            if (k.isBlank() || sec.isBlank() || sk.isBlank()) {
                throw IOException("请先登录 Last.fm 账号")
            }

            val minMs = System.currentTimeMillis() - FOURTEEN_DAYS_MS
            val afterMs = if (reuploadAllRecent) 0L else prefs.getLong(KEY_LAST_UPLOADED_AT, 0L)
            val candidates = statsRepo.scrobbleCandidates(afterMs, minMs)
            if (candidates.isEmpty()) {
                return@runCatching LastFmUploadResult(uploaded = 0, ignored = 0, total = 0)
            }

            var totalAccepted = 0
            var totalIgnored = 0
            for (batch in candidates.chunked(MAX_BATCH_SIZE)) {
                val (acc, ign) = scrobbleBatch(batch, k, sec, sk)
                totalAccepted += acc
                totalIgnored += ign
                val maxPlayedAt = batch.maxOf { it.playedAtMs }
                val prev = prefs.getLong(KEY_LAST_UPLOADED_AT, 0L)
                if (maxPlayedAt > prev) {
                    prefs.edit().putLong(KEY_LAST_UPLOADED_AT, maxPlayedAt).apply()
                    _session.value = readSession()
                }
            }
            LastFmUploadResult(
                uploaded = totalAccepted,
                ignored = totalIgnored,
                total = candidates.size,
            )
        }
    }

    fun disconnect() {
        prefs.edit()
            .remove(KEY_SESSION_KEY)
            .remove(KEY_USERNAME)
            .apply()
        _session.value = readSession()
    }

    private fun scrobbleBatch(
        batch: List<ScrobbleRecord>,
        apiKey: String,
        apiSecret: String,
        sessionKey: String,
    ): Pair<Int, Int> {
        val params = TreeMap<String, String>().apply {
            put("api_key", apiKey)
            put("method", "track.scrobble")
            put("sk", sessionKey)
        }
        batch.forEachIndexed { idx, rec ->
            params["artist[$idx]"] = rec.artist
            params["track[$idx]"] = rec.title
            params["timestamp[$idx]"] = (rec.playedAtMs / 1000L).toString()
            if (rec.album.isNotBlank()) params["album[$idx]"] = rec.album
            if (rec.durationSec > 0) params["duration[$idx]"] = rec.durationSec.toString()
        }
        val obj = postSigned(params, apiSecret)
        val attr = obj["scrobbles"]?.jsonObject?.get("@attr")?.jsonObject
        val accepted = attr?.get("accepted")?.jsonPrimitive?.intOrNull ?: batch.size
        val ignored = attr?.get("ignored")?.jsonPrimitive?.intOrNull ?: 0
        return accepted to ignored
    }

    private fun postSigned(sortedParams: TreeMap<String, String>, apiSecret: String): JsonObject {
        val sig = computeSignature(sortedParams, apiSecret)
        val body = FormBody.Builder().apply {
            for ((k, v) in sortedParams) add(k, v)
            add("api_sig", sig)
            add("format", "json")
        }.build()

        val req = Request.Builder()
            .url(ENDPOINT)
            .header("User-Agent", "QsMusic/1.0 (Android)")
            .post(body)
            .build()

        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            val errCode = obj?.get("error")?.jsonPrimitive?.intOrNull
            if (errCode != null) {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "Last.fm 错误 ($errCode)"
                if (errCode == 9) {
                    // Session key expired / invalidated
                    disconnect()
                }
                throw IOException(msg)
            }
            if (!resp.isSuccessful || obj == null) {
                throw IOException("Last.fm 请求失败 (HTTP ${resp.code})")
            }
            return obj
        }
    }

    private fun computeSignature(sortedParams: TreeMap<String, String>, apiSecret: String): String {
        val sb = StringBuilder()
        for ((k, v) in sortedParams) {
            if (k == "format" || k == "callback") continue
            sb.append(k).append(v)
        }
        sb.append(apiSecret)
        val digest = MessageDigest.getInstance("MD5").digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
        const val MAX_BATCH_SIZE = 50
        const val FOURTEEN_DAYS_MS = 14L * 86_400_000L
        const val KEY_API_KEY = "api_key"
        const val KEY_API_SECRET = "api_secret"
        const val KEY_USERNAME = "username"
        const val KEY_SESSION_KEY = "session_key"
        const val KEY_LAST_UPLOADED_AT = "last_uploaded_at_ms"
    }
}
