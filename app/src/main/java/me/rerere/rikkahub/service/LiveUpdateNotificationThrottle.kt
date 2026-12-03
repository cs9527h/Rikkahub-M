package me.rerere.rikkahub.service

import me.rerere.rikkahub.utils.BoundedLruCache
import kotlin.uuid.Uuid

/**
 * RM-006：实时更新通知的按会话节流状态。
 *
 * 根因：`ChatNotificationManager` 把「会话 -> 上次发送时间」放在一个只增不删的
 * [java.util.concurrent.ConcurrentHashMap] 里，只有该会话发完成通知时才 remove。
 * 用户聊过很多会话、但对应会话没有走完成通知路径时，条目会一直留到进程退出；
 * 长会话列表场景下这是随会话数量线性增长的内存。
 *
 * 这里做两件事：
 * 1. 条目数量封顶（LRU 淘汰），最坏情况下的常驻内存与进程寿命无关；
 * 2. 超过 [windowMillis] 的旧时间戳不再抑制通知，淘汰也不会改变节流语义。
 *
 * 纯 JVM 类：不持有 Context / 通知对象，单测可直接证明有界性与节流行为。
 */
internal class LiveUpdateNotificationThrottle(
    private val windowMillis: Long,
    maxEntries: Int,
    private val clock: () -> Long,
) {
    private val lastSentAt = BoundedLruCache<Uuid, Long>(maxEntries)

    /**
     * 是否可以现在发送；返回 true 时同时记录时间戳。
     * 与旧实现的差别只有在条目被淘汰时：被淘汰的会话下一次会重新允许发送，
     * 不会因为内存上限把通知永久吞掉。
     */
    @Synchronized
    fun tryAcquire(conversationId: Uuid): Boolean {
        val now = clock()
        val last = lastSentAt.get(conversationId)
        if (last != null && now - last < windowMillis) return false
        lastSentAt.put(conversationId, now)
        return true
    }

    @Synchronized
    fun forget(conversationId: Uuid) {
        lastSentAt.remove(conversationId)
    }

    /** 仅测试/诊断用：当前留存的会话条目数。 */
    internal fun size(): Int = lastSentAt.size()
}
