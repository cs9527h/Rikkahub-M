package me.rerere.common.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-006 / RM-064：通用 LRU 缓存的容量上限、淘汰与过期契约。
 *
 * OCR 等上层缓存（容量 64）复用这个结构；这里直接证明它不会无界增长，
 * 淘汰时会同步清掉持久化条目，过期条目不再命中。
 *
 * 放在 app 模块测试目录：CI 的 `:app:testGithubDebugUnitTest` 会执行到；
 * common 模块在日常 CI 里没有独立单测任务。
 */
class LruCacheTest {

    private class MemoryStore<K : Any, V> : CacheStore<K, V> {
        val map = mutableMapOf<K, CacheEntry<V>>()
        val removed = mutableListOf<K>()

        override fun loadEntry(key: K): CacheEntry<V>? = map[key]
        override fun saveEntry(key: K, entry: CacheEntry<V>) {
            map[key] = entry
        }

        override fun remove(key: K) {
            map.remove(key)
            removed += key
        }

        override fun clear() {
            map.clear()
        }

        override fun loadAllEntries(): Map<K, CacheEntry<V>> = map
        override fun keys(): Set<K> = map.keys
    }

    @Test
    fun `cache never exceeds its capacity after many inserts`() {
        val store = MemoryStore<String, Int>()
        val cache = LruCache<String, Int>(capacity = 8, store = store)

        repeat(1_000) { index ->
            cache.put("key-$index", index)
        }

        assertTrue("size=${cache.size()} exceeds cap", cache.size() <= 8)
        assertEquals(8, cache.size())
    }

    @Test
    fun `eviction drops the eldest entry and notifies the store`() {
        val store = MemoryStore<String, Int>()
        val cache = LruCache<String, Int>(capacity = 2, store = store, deleteOnEvict = true)

        cache.put("first", 1)
        cache.put("second", 2)
        cache.put("third", 3)

        assertNull(cache.get("first"))
        assertEquals(2, cache.get("second"))
        assertEquals(3, cache.get("third"))
        assertTrue("evicted key should be removed from store", "first" in store.removed)
    }

    @Test
    fun `expired entries are not returned`() {
        val store = MemoryStore<String, String>()
        val cache = LruCache<String, String>(capacity = 8, store = store)

        cache.put("ttl-key", "value", ttlMillis = 1L)
        Thread.sleep(5)

        assertNull(cache.get("ttl-key"))
    }
}
