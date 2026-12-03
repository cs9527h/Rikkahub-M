package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** RM-006：有界 LRU 缓存的淘汰边界。 */
class BoundedLruCacheTest {
    @Test
    fun `size never exceeds the cap`() {
        val cache = BoundedLruCache<Int, String>(maxEntries = 8)
        repeat(10_000) { index ->
            cache.put(index, "value-$index")
            assertEquals("index=$index", true, cache.size() <= 8)
        }
        assertEquals(8, cache.size())
        // 最后写入的 8 个键仍在
        assertEquals("value-9999", cache.get(9_999))
        assertNull(cache.get(0))
    }

    @Test
    fun `reads refresh recency so hot entries survive eviction`() {
        val cache = BoundedLruCache<String, Int>(maxEntries = 3)
        cache.put("a", 1)
        cache.put("b", 2)
        cache.put("c", 3)
        // 读一次 a，让它变成最近使用；再插入 d 时应淘汰最久未用的 b
        assertEquals(1, cache.get("a"))
        cache.put("d", 4)
        assertEquals(setOf("a", "c", "d"), cache.keys())
        assertNull(cache.get("b"))
    }

    @Test
    fun `updating an existing key does not grow the cache`() {
        val cache = BoundedLruCache<String, Int>(maxEntries = 2)
        cache.put("a", 1)
        cache.put("b", 2)
        repeat(100) { cache.put("a", it) }
        assertEquals(2, cache.size())
        assertEquals(99, cache.get("a"))
    }

    @Test
    fun `getOrPut stores only once and removeIf prunes stale entries`() {
        val cache = BoundedLruCache<String, Int>(maxEntries = 4)
        var created = 0
        repeat(3) {
            cache.getOrPut("k") {
                created++
                7
            }
        }
        assertEquals(1, created)
        cache.put("stale", 0)
        assertEquals(1, cache.removeIf { _, value -> value == 0 })
        assertEquals(1, cache.size())
        cache.clear()
        assertEquals(0, cache.size())
    }
}
