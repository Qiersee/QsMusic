package app.qsmusic.core.data.qq

/** Prefer the music service's own cookie. A parent-domain value may be stale. */
object QqSession {
    private val keys = listOf("qqmusic_key", "qm_keyst")
    private fun cookies(header: String) = buildMap {
        for (part in header.split(';')) {
            val name = part.substringBefore('=', "").trim()
            val value = part.substringAfter('=', "").trim()
            if (name.isNotEmpty() && value.isNotEmpty() && !containsKey(name)) put(name, value)
        }
    }

    // Do not let the 1.2 s poller immediately re-submit a known expired session.
    fun read(headers: List<String>, rejected: Set<String> = emptySet()): Pair<String, String>? {
        for (raw in headers) {
            val fields = cookies(raw).toMutableMap()
            val user = listOf("uin", "wxuin", "p_uin").firstNotNullOfOrNull { key ->
                normalizedId(fields[key])
            } ?: continue
            for (key in keys) {
                val value = fields[key] ?: continue
                if (value.length < 10 || value in rejected) fields.remove(key)
            }
            if (keys.none(fields::containsKey)) continue
            return fields.entries.joinToString("; ") { (k, v) -> "$k=$v" } to user
        }
        return null
    }

    fun musicKeys(headers: List<String>): Set<String> = headers.flatMap { raw ->
        val fields = cookies(raw)
        keys.mapNotNull(fields::get)
    }.toSet()

    internal fun normalizedId(raw: String?) = raw?.trim()?.removePrefix("o")?.trimStart('0')
        ?.takeIf { id -> id.isNotEmpty() && id.all { it in '0'..'9' } }

    internal fun verified(user: String, vararg ids: String?) =
        ids.any { normalizedId(it) == user }

    internal fun expired(previous: Boolean, identityCode: String?, verifiedIdentity: Boolean) = when {
        verifiedIdentity -> false
        identityCode == "-100" || identityCode == "1000" -> true
        else -> previous
    }
}
