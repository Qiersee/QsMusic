package app.qsmusic.soloist

internal fun acceptsPlaybackUri(uri: String?, requested: String, continuing: String?): Boolean =
    (requested.isNotBlank() && uri == "spotify:track:$requested") ||
        (!continuing.isNullOrBlank() && uri == "spotify:track:$continuing")

/** One request per song, only during the final seconds and with an unchanged local queue. */
internal class QueueBridge {
    private var candidate: String? = null
    private var canAdd = false
    private var checked = false
    private var added = false
    private var pending = false
    var expected: String? = null
        private set

    fun inspect(next: String?, remaining: Long, allowed: Boolean): Boolean {
        if (next != candidate) {
            candidate = next
            expected = null
            checked = false
            pending = false
        }
        canAdd = allowed
        if (next == null || checked || remaining !in 1..8500) return false
        checked = true
        pending = true
        return true
    }

    fun response(next: String?, first: String?, autoplay: Boolean): String? {
        if (!checked || next == null || candidate != next) return null
        if (first == "spotify:track:$next") {
            expected = next
            pending = false
            return null
        }
        if (!pending) return null
        pending = false
        if (added || !canAdd || (first != null && !autoplay)) return null
        added = true
        return next
    }
}
