package app.qsmusic.core.data.kugou

import kotlinx.serialization.json.*
import java.time.Instant
import java.time.ZoneId

enum class RewardStatus { Ready, Pending, Received, OfficialApp, Login, Failed }

data class KugouRewards(
    val automatic: Boolean = false,
    val status: RewardStatus = RewardStatus.Ready,
    val concept: KugouPass? = null,
    val listening: KugouPass? = null,
)

internal fun rewardDay(now: Long) = Instant.ofEpochMilli(now)
    .atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString()

internal fun rewardResult(response: JsonObject): RewardStatus {
    fun int(key: String) = (response[key] as? JsonPrimitive)?.intOrNull
    return when (int("error_code") ?: int("errcode") ?: 0) {
        131001 -> RewardStatus.Received
        20028 -> RewardStatus.OfficialApp
        20018, 401 -> RewardStatus.Login
        0 -> if (int("status") == 1) RewardStatus.Received else RewardStatus.Failed
        else -> RewardStatus.Failed
    }
}

internal fun shouldClaim(automatic: Boolean, enabled: Boolean, today: String, received: String?,
                         blocked: String?, retryAt: Long, now: Long): Boolean =
    received != today && blocked != today && (!automatic || enabled && now >= retryAt)
