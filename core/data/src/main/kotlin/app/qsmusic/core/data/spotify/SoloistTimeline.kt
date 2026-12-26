package app.qsmusic.core.data.spotify

/** The player's queue is authoritative. Only stage an adjacent Spotify track. */
object SoloistTimeline {
    private val valid = Regex("[a-zA-Z0-9]{22}")
    data class Pairing(val current: String, val next: String)
    internal var plan: Pairing? = null
        private set
    private var auto: Pairing? = null
    internal fun update(current: String?, next: String?, stop: Boolean) {
        fun id(key: String?) = key?.takeIf { it.startsWith("spotify:") }
            ?.substringAfter(':')?.takeIf { valid.matches(it) }
        val a = id(current)
        val b = id(next)
        plan = if (!stop && a != null && b != null && a != b) Pairing(a, b) else null
    }
    fun next(id: String) = plan?.takeIf { it.current == id }?.next
    internal fun transitioned(key: String?, natural: Boolean) {
        auto = plan?.takeIf { natural && key == "spotify:" + it.next }
    }
    internal fun consume(id: String?, next: String): Boolean {
        val match = auto
        auto = null
        return match != null && match.current == id && match.next == next
    }
    internal fun clear() { plan = null; auto = null }
}

internal fun heardPosition(position: Long, queued: Long, age: Long, duration: Long): Long {
    val heard = (position.coerceAtLeast(0L) - queued.coerceIn(0L, 20_000L)).coerceAtLeast(0L)
    val limit = duration.takeIf { it > 0 } ?: Long.MAX_VALUE
    return heard.coerceAtMost(limit) + age.coerceIn(0L, minOf(500L, (limit - heard).coerceAtLeast(0L)))
}

data class AudiblePosition(val id: String, val position: Long, val at: Long) {
    fun valid(trackId: String, now: Long) = id == trackId && now - at in 0..1750
    fun now(time: Long) = position + (time - at).coerceAtLeast(0L)
}
