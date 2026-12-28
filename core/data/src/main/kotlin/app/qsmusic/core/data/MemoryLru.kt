package app.qsmusic.core.data

/** In-memory copies only. Values are immutable and weights must remain stable. */
internal class MemoryLru<V : Any>(
    private val capacity: Int,
    private val budget: Int = capacity,
    private val weight: (V) -> Int = { 1 },
) {
    private val entries = LinkedHashMap<String, V>(16, .75f, true)
    private var used = 0L

    init { require(capacity > 0 && budget > 0) }

    @Synchronized operator fun get(key: String): V? = entries[key]

    @Synchronized operator fun set(key: String, value: V) {
        remove(key)
        val cost = weight(value).coerceAtLeast(1)
        if (cost > budget) return
        entries[key] = value
        used += cost
        while (entries.size > capacity || used > budget) {
            remove(entries.keys.first())
        }
    }

    @Synchronized fun remove(key: String) {
        entries.remove(key)?.let { used -= weight(it).coerceAtLeast(1) }
    }

    @Synchronized fun putIfAbsent(key: String, value: V): V {
        entries[key]?.let { return it }
        this[key] = value
        return value
    }

    @Synchronized fun clear() {
        entries.clear()
        used = 0L
    }

    // Only repositories backed by a durable source opt in. Never touch playback or offline files.
    fun reclaimable() = apply { ReclaimableCaches.register(this) }

    @Synchronized internal fun trim(severe: Boolean) {
        val slots = if (severe) 0 else (capacity / 2).coerceAtLeast(1)
        while (entries.size > slots || (entries.size > 1 && used > budget / 2)) {
            remove(entries.keys.first())
        }
    }

    @Synchronized fun snapshot(): List<V> = entries.values.toList()

    fun updateIfPresent(key: String, transform: (V) -> V) {
        while (true) {
            val before = get(key) ?: return
            val after = transform(before)
            synchronized(this) {
                if (entries[key] === before) {
                    if (after !== before) this[key] = after
                    return
                }
            }
        }
    }
}

object ReclaimableCaches {
    private val caches = java.util.WeakHashMap<MemoryLru<*>, Unit>()
    internal fun register(cache: MemoryLru<*>) = synchronized(caches) { caches[cache] = Unit }

    fun trim(severe: Boolean) {
        val live = synchronized(caches) { caches.keys.toList() }
        live.forEach { it.trim(severe) }
    }
}
