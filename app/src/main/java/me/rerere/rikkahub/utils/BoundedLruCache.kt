package me.rerere.rikkahub.utils

/**
 * RM-006 / RM-064：有硬上限的 LRU 缓存。
 *
 * 进程级单例里「按会话 / 按任务」累积的键值状态（通知节流时间戳、后台任务日志末尾）
 * 之前用普通 [HashMap] / [ConcurrentHashMap] 保存，只增不删：用户用得越久、
 * 打开的会话越多，常驻内存越大。这里给出一个可复用的有界实现，
 * 并保持纯 Kotlin（不持有 Context、不引用 Android 类型），便于 JVM 单测证明边界。
 */
internal class BoundedLruCache<K, V>(private val maxEntries: Int) {
    private val entries = LinkedHashMap<K, V>(16, 0.75f, true)

    init {
        require(maxEntries > 0) { "maxEntries must be positive: $maxEntries" }
    }

    @Synchronized
    fun get(key: K): V? = entries[key]

    @Synchronized
    fun put(key: K, value: V) {
        entries[key] = value
        evictOverflow()
    }

    /** 只在键不存在时写入；返回缓存里最终存的值。 */
    @Synchronized
    fun getOrPut(key: K, create: () -> V): V {
        entries[key]?.let { return it }
        val value = create()
        entries[key] = value
        evictOverflow()
        return value
    }

    @Synchronized
    fun remove(key: K): V? = entries.remove(key)

    /** 删除满足 [predicate] 的条目，返回删除数量。 */
    @Synchronized
    fun removeIf(predicate: (K, V) -> Boolean): Int {
        val doomed = entries.entries.filter { predicate(it.key, it.value) }.map { it.key }
        doomed.forEach { entries.remove(it) }
        return doomed.size
    }

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun keys(): Set<K> = entries.keys.toSet()

    @Synchronized
    fun clear() = entries.clear()

    private fun evictOverflow() {
        while (entries.size > maxEntries) {
            // accessOrder = true：最久未访问的条目排在最前面
            val eldest = entries.entries.firstOrNull() ?: return
            entries.remove(eldest.key)
        }
    }
}
