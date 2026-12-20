package app.qsmusic.core.data

import org.junit.Assert.*
import org.junit.Test

class MemoryLruTest {
    @Test fun accessOrderAndWeight() {
        val cache = MemoryLru<String>(3, 6) { it.length }
        cache["a"] = "aa"
        cache["b"] = "bbb"
        assertEquals("aa", cache["a"])
        cache["c"] = "cc"
        assertEquals(listOf("aa", "cc"), cache.snapshot())
        cache["a"] = "a"
        cache["d"] = "ddd"
        assertEquals(3, cache.snapshot().size)
        cache["d"] = "oversized"
        assertNull(cache["d"])
        assertEquals("a", cache.putIfAbsent("a", "x"))
        cache.clear()
        cache["e"] = "123456"
        assertEquals(listOf("123456"), cache.snapshot())
    }

    @Test fun newerValueWinsDuringEnrichment() {
        val cache = MemoryLru<String>(2)
        cache["a"] = "old"
        cache.updateIfPresent("a") {
            if (it == "old") cache["a"] = "new"
            it + "!"
        }
        assertEquals("new!", cache["a"])
        cache.updateIfPresent("a") { cache.remove("a"); it }
        assertNull(cache["a"])
    }

    @Test fun concurrentAccessStaysBounded() {
        val cache = MemoryLru<Int>(32)
        val threads = List(4) { worker ->
            kotlin.concurrent.thread {
                repeat(1000) { cache["$worker-$it"] = it }
            }
        }
        threads.forEach { it.join() }
        assertEquals(32, cache.snapshot().size)
    }
}
