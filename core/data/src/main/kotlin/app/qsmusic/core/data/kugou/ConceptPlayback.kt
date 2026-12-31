package app.qsmusic.core.data.kugou

import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.player.AudioEncoding
import app.qsmusic.core.data.player.providerEncoding
import app.qsmusic.core.data.player.mediaUrl
import app.qsmusic.core.data.player.streamStatus
import app.qsmusic.core.model.AudioQuality
import kotlinx.serialization.json.*

internal fun AudioQuality.conceptTier() = when (this) {
    AudioQuality.HiRes -> "high"
    AudioQuality.Lossless -> "flac"
    AudioQuality.Exhigh -> "320"
    AudioQuality.Higher -> "192"
    AudioQuality.Standard -> "128"
}

private fun JsonObject.value(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.number(key: String) = value(key)?.toIntOrNull()

data class KugouPass(val active: Boolean, val expiresAt: Long?)

internal class ConceptMembership(
    val type: Int, val ticket: String?,
    val concept: KugouPass? = null, val listening: KugouPass? = null,
) {
    val active get() = concept?.active == true || listening?.active == true ||
        (concept == null && listening == null && type > 0)

    companion object {
        fun from(root: JsonObject, now: Long = System.currentTimeMillis()): ConceptMembership? {
            if (root.number("status") == 0 || root.streamStatus() != null) return null
            val data = root["data"] as? JsonObject ?: root
            val products = (data["busi_vip"] as? JsonArray)?.filterIsInstance<JsonObject>()
            fun JsonObject.kind() = number("vip_type") ?: number("vipType")
            fun JsonObject.pass(): KugouPass {
                val expiry = listOf("vip_end_time", "expire_time", "end_time")
                    .firstNotNullOfOrNull { value(it)?.toLongOrNull()?.takeIf { time -> time > 0 } }
                    ?.let { if (it < 100_000_000_000L) it * 1000 else it }
                val enabled = (number("is_vip") ?: 0) > 0 || (kind() ?: 0) > 0
                return KugouPass(enabled && (expiry == null || expiry > now), expiry)
            }
            fun product(name: String) = products?.filter { it.value("product_type") == name }
                ?.maxByOrNull { if (it.pass().active) it.pass().expiresAt ?: Long.MAX_VALUE else 0L }
            val svip = product("svip")
            val tvip = product("tvip")
            val explicit = svip != null || tvip != null
            val activeProducts = listOfNotNull(svip, tvip).filter { it.pass().active }
            fun JsonObject.ticket() = (value("vip_token") ?: value("vipToken"))
                ?.takeIf { it.isNotBlank() && it.all { c -> c in '!'..'~' && c != ';' } }
            val selected = activeProducts.firstOrNull { it.ticket() != null && (it.kind() ?: 0) > 0 }
                ?: activeProducts.firstOrNull()
            val type = when {
                explicit && selected == null -> 0
                else -> selected?.kind()?.takeIf { it > 0 } ?: data.kind()
                    ?: if (explicit || data.number("is_vip") != null) 0 else return null
            }
            val ticket = if (type > 0) selected?.ticket() ?: data.ticket() else null
            return ConceptMembership(type.coerceAtLeast(0), ticket,
                svip?.pass(), tvip?.pass())
        }
    }
}

internal class ConceptReply(val url: String?, val result: ResultCode, val code: Int,
    val encoding: AudioEncoding = AudioEncoding(null))

internal fun JsonObject.conceptReply(tier: String): ConceptReply {
    val data = get("data") as? JsonObject
    for (part in listOfNotNull(this, data, data?.get(tier) as? JsonObject)) {
        val code = part.streamStatus() ?: listOf("errcode", "error_code", "fail_process")
            .firstNotNullOfOrNull { key -> part.number(key)?.takeIf { it != 0 } } ?: 0
        val error = part.value("error").orEmpty() + part.value("error_msg").orEmpty() + part.value("message").orEmpty()
        val purchase = (part["fail_process"] as? JsonArray)?.any {
            (it as? JsonPrimitive)?.contentOrNull in listOf("pkg", "buy")
        } == true
        val result = when {
            purchase -> ResultCode.DENIED
            code == 401 || "登录" in error -> ResultCode.AUTH_FAILED
            code == 403 || "需要付费" in error || "无权限" in error -> ResultCode.DENIED
            code == 429 -> ResultCode.RATE_LIMIT
            code in 500..599 -> ResultCode.SERVER
            else -> ResultCode.UNAVAILABLE
        }
        if (part.number("status") == 0 || code != 0 || result != ResultCode.UNAVAILABLE)
            return ConceptReply(null, result, code)
        part.mediaUrl()?.let { url ->
            val rate = (part.number("bitrate") ?: part.number("bit_rate"))?.let {
                if (it in 1..9999) it * 1000 else it
            }
            val codec = part.value("extName") ?: part.value("extname") ?: part.value("format")
            val reported = part.value("quality") ?: tier.takeIf { data?.get(tier) === part }
            val level = AudioQuality.entries.find { it.conceptTier() == reported }
            val encoding = providerEncoding(level, codec ?: reported?.takeIf { it == "flac" }, rate)
            return ConceptReply(url, ResultCode.OK, 0, encoding)
        }
    }
    return ConceptReply(null, ResultCode.UNAVAILABLE, 0)
}

internal fun ConceptMembership.privilegeBody(
    uid: String, token: String, hash: String, albumAudio: String?, tier: String, key: String,
): String? {
    if (type <= 0 || ticket.isNullOrBlank()) return null
    return buildJsonObject {
        put("behavior", "play")
        put("userid", uid)
        put("token", token)
        put("vip", type.toString())
        put("qualities", JsonArray(listOf(JsonPrimitive(tier))))
        putJsonObject("resource") {
            put("type", "audio")
            put("album_audio_id", albumAudio ?: "0")
            put("hash", hash)
            put("id", 0)
        }
        putJsonObject("tracker_param") {
            put("priv_vip_type", type.toString())
            put("viptoken", ticket)
            put("key", key)
            put("pid", "411")
            put("pidversion", "3001")
            put("need_xcdn", 1)
        }
    }.toString()
}
