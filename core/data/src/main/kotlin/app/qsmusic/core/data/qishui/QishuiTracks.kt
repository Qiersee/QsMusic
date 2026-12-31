package app.qsmusic.core.data.qishui

import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.log.Step
import app.qsmusic.core.data.player.StreamStatus
import app.qsmusic.core.model.AudioQuality
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal const val QISHUI_PC_UA = "LunaPC/3.0.0(290101097)"
internal const val QISHUI_WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

internal data class QishuiStream(val quality: AudioQuality, val bitrate: Int, val url: String, val codec: String = "")

internal fun List<QishuiStream>.forQuality(requested: AudioQuality): String? =
    lastOrNull { it.quality <= requested }?.url ?: firstOrNull()?.url

/** Keep the authenticated PC request first. The public player never receives the PC cookie. */
internal class QishuiTracks(
    http: OkHttpClient,
    private val cookie: () -> String,
    private val installId: () -> String? = { null },
    private val rememberLyrics: (String, JsonObject) -> Unit,
) {
    private val client = http.newBuilder().followRedirects(false).callTimeout(7, TimeUnit.SECONDS).build()
    private val json = Json { isLenient = true }

    fun streams(
        id: String,
        playback: Boolean,
        report: (Step, ResultCode) -> Unit = { _, _ -> },
    ): List<QishuiStream> {
        val session = cookie()
        fun read(data: JsonObject?, step: Step): List<QishuiStream>? {
            if (data == null) {
                report(step, ResultCode.NOT_READY)
                return emptyList()
            }
            val web = step == Step.QS_WEB
            val trackId = data.track()?.text("id")
            if (data.rejected() || (trackId != null && trackId != id) || (web && trackId == null)) {
                report(step, if (data.rejected()) ResultCode.DENIED else ResultCode.MISMATCH)
                return null
            }
            rememberLyrics(id, data)
            return data.options(web, playback) { report(step, it) }
        }

        val pc = fetch(id, web = false, session = session)
        val direct = read(pc, Step.QS_PC) ?: return emptyList()
        if (direct.isNotEmpty() || !playback) return direct

        // An empty web-client payload can occur even with a valid logged-in desktop session.
        // Reuse the account client's own install ID only on the same host and for playback.
        if (pc?.player() == null && session.isNotBlank()) {
            val iid = installId()?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            if (iid != null && cookie() == session) {
                val account = read(fetch(id, web = false, session = session, iid = iid), Step.QS_ACCOUNT)
                    ?: return emptyList()
                if (account.isNotEmpty()) return account
            }
        }
        report(Step.RETRY, ResultCode.BEGIN)
        return read(fetch(id, web = true), Step.QS_WEB).orEmpty()
    }

    fun lyricResponse(id: String, web: Boolean): JsonObject? =
        runCatching { fetch(id, web) }.getOrNull()?.takeIf {
            !it.rejected() && (it.track()?.text("id") ?: id) == id
        }

    private fun fetch(id: String, web: Boolean, session: String = if (web) "" else cookie(), iid: String? = null): JsonObject? {
        val url = if (web) "https://beta-luna.douyin.com/luna/h5/seo_track"
            else "https://api.qishui.com/luna/pc/track_v2"
        val endpoint = url.toHttpUrl().newBuilder().addQueryParameter("track_id", id).apply {
            if (!web) {
                addQueryParameter("media_type", "track")
                addQueryParameter("aid", "386088")
                if (iid == null) {
                    addQueryParameter("device_platform", "web")
                    addQueryParameter("channel", "pc_web")
                } else {
                    addQueryParameter("iid", iid)
                    addQueryParameter("version_code", "30020100")
                }
            }
        }.build()
        val request = Request.Builder().url(endpoint)
            .header("User-Agent", if (iid == null) QISHUI_WEB_UA else QISHUI_PC_UA)
            .header("Accept", "application/json, text/plain, */*")
            .apply {
                if (!web) {
                    header("Referer", "https://luna-web.douyin.com/")
                    session.takeIf(String::isNotBlank)?.let { header("Cookie", it) }
                }
            }.build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw StreamStatus(response.code, "Qishui HTTP ${response.code}")
            val raw = response.body.string()
            if (raw.isBlank()) return null
            runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        }
    }

    private fun JsonObject.rejected(): Boolean =
        listOfNotNull(this, obj("status_info"), obj("data"), obj("data")?.obj("status_info")).any { row ->
            listOf("status_code", "code", "error_code", "errcode").any { key ->
                row.text(key)?.toIntOrNull()?.let { it != 0 && it != 200 } == true
            }
        }

    private fun JsonObject.player() = obj("track_player") ?: obj("data")?.obj("track_player")
    private fun JsonObject.track() = player()?.obj("track") ?: obj("seo_track")?.obj("track")
        ?: obj("data")?.obj("seo_track")?.obj("track") ?: obj("track") ?: obj("data")?.obj("track")

    private fun JsonObject.options(web: Boolean, playback: Boolean, report: (ResultCode) -> Unit): List<QishuiStream> {
        fun unavailable(reason: ResultCode): List<QishuiStream> {
            report(reason)
            return emptyList()
        }
        val player = player()
        val track = track()
        var model = player?.get("video_model")
        repeat(3) {
            val encoded = (model as? JsonPrimitive)?.contentOrNull ?: return@repeat
            model = runCatching { json.parseToJsonElement(encoded) }.getOrNull()
        }
        val video = model as? JsonObject
        val media = player?.text("media_id") ?: video?.text("video_id")
        val duration = track?.text("duration")?.toDoubleOrNull()
        val seconds = video?.text("video_duration")?.toDoubleOrNull()
        if (media != null && (media == track?.obj("preview")?.text("vid") ||
                media == track?.obj("audition_info")?.text("vid"))) return unavailable(ResultCode.PREVIEW)
        if (media != null && video?.text("video_id")?.let { it != media } == true)
            return unavailable(ResultCode.MISMATCH)
        if (web && (media.isNullOrBlank() || media != track?.text("vid")))
            return unavailable(ResultCode.MISMATCH)
        if (web && (duration == null || !duration.isFinite() || duration <= 0 ||
                seconds == null || !seconds.isFinite() || seconds <= 0))
            return unavailable(ResultCode.NOT_READY)
        if (duration != null && duration > 0 && seconds != null &&
            (!seconds.isFinite() || abs(seconds * 1000 - duration) > 2000))
            return unavailable(ResultCode.MISMATCH)

        val choices = mutableListOf<QishuiStream>()
        fun add(row: JsonObject) {
            val meta = row.obj("video_meta") ?: row
            val keys = if (playback) listOf("main_play_url", "main_url", "backup_play_url", "backup_url")
                else listOf("main_play_url", "main_url", "backup_url")
            val url = keys.asSequence().flatMap { key ->
                when (val value = row[key]) {
                    is JsonArray -> if (playback) value.asSequence() else emptySequence()
                    else -> sequenceOf(value)
                }
            }.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.playableUrl() }.firstOrNull() ?: return
            val bitrate = meta.text("bitrate")?.toIntOrNull() ?: row.text("bitrate")?.toIntOrNull() ?: 0
            val tier = when {
                meta.text("vtype")?.lowercase() in listOf("flac", "alac") -> AudioQuality.Lossless
                bitrate >= 192000 -> AudioQuality.Exhigh
                bitrate >= 96000 -> AudioQuality.Higher
                else -> AudioQuality.Standard
            }
            choices += QishuiStream(tier, bitrate, url, meta.text("vtype").orEmpty().lowercase())
        }
        fun collect(element: JsonElement?, depth: Int = 0) {
            if (depth > 10) return
            when (element) {
                is JsonObject -> {
                    if ("main_url" in element || "main_play_url" in element || "backup_url" in element || (playback && "backup_play_url" in element)) add(element)
                    else element.values.forEach { collect(it, depth + 1) }
                }
                is JsonArray -> element.forEach { collect(it, depth + 1) }
                else -> Unit
            }
        }
        if (!web) {
            collect(track?.obj("audio_info")?.get("play_info_list"))
            collect(track?.get("play_info_list"))
            if (playback) {
                collect(player?.obj("audio_info")?.get("play_info_list"))
                collect(player?.get("play_info_list"))
            }
        }
        collect(video?.get("video_list") ?: model)
        if (choices.isEmpty()) return unavailable(ResultCode.UNAVAILABLE)
        return choices.sortedByDescending { it.bitrate }.distinctBy { it.url }.distinctBy { it.quality }
            .sortedBy { it.quality }
    }

    private fun String.playableUrl(): String? {
        val value = trim()
        val url = if (value.startsWith("https://") || value.startsWith("http://")) value
            else runCatching { String(Base64.getDecoder().decode(value), Charsets.UTF_8) }.getOrNull() ?: return null
        val parsed = url.toHttpUrlOrNull() ?: return null
        return url.takeIf { parsed.username.isEmpty() && parsed.password.isEmpty() }
    }

    private fun JsonObject.obj(key: String) = this[key] as? JsonObject
    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
