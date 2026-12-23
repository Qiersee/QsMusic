package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.log.httpResult
import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback.Failure
import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback.Rejected
import kotlinx.serialization.json.*
import okhttp3.Response
import java.io.IOException

/** Keep only an allowlisted classification. Never include server text in exceptions or logs. */
internal object SpotifyMediaError {
    private const val LIMIT = 8192L
    private val bearerError = Regex("""(?:^|,)\s*error\s*=\s*"?([a-z_]+)"?\s*(?:,|$)""", RegexOption.IGNORE_CASE)

    private fun known(value: String?): Failure? = when (value?.trim()?.lowercase()) {
        "insufficient_scope", "insufficient client scope", "insufficient_scope_for_resource" -> Failure.SCOPE
        "premium_required", "premium required", "premium account required" -> Failure.SUBSCRIPTION
        "market_restricted", "not_available_in_market", "not available in your market" -> Failure.MARKET
        "invalid_token", "the access token expired", "invalid access token" -> Failure.INVALID_TOKEN
        else -> null
    }

    private fun classify(response: Response): Failure? {
        for (header in response.headers("WWW-Authenticate")) {
            if (!header.startsWith("Bearer ", true)) continue
            known(bearerError.find(header.drop(7))?.groupValues?.get(1))?.let { return it }
        }
        if (response.body.contentLength() > LIMIT) return null
        val bytes = response.peekBody(LIMIT + 1).bytes()
        if (bytes.size > LIMIT) return null
        val root = Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject ?: return null
        val error = root["error"]
        fun JsonObject.field(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        val detail = error as? JsonObject ?: root
        return known(detail.field("reason")) ?: known(detail.field("code")) ?:
            known(root.field("error")) ?: known(detail.field("message"))
    }

    fun rejection(response: Response): Rejected {
        val reason = if (response.code == 401 || response.code == 403) {
            try {
                classify(response)
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        } else null
        return Rejected(reason ?: Failure.MEDIA, response.code)
    }

    fun result(reason: Failure, status: Int): ResultCode = when (reason) {
        Failure.SCOPE -> ResultCode.INSUFFICIENT_SCOPE
        Failure.SUBSCRIPTION -> ResultCode.SUBSCRIPTION
        Failure.MARKET -> ResultCode.MARKET
        Failure.INVALID_TOKEN -> ResultCode.INVALID_TOKEN
        else -> if (status in 400..599) httpResult(status) else ResultCode.PLAYBACK_FAILED
    }
}
