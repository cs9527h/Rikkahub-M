package me.rerere.rikkahub.service

import kotlin.uuid.Uuid

/**
 * RM-006 / RM-064：生成完成通知的内存去重状态。
 *
 * 旧实现把「会话 -> (预览, 时间戳)」直接留在一个只增不删的 [ConcurrentHashMap] 里：
 * 长时间运行、打开过很多会话后会缓慢累积，属于页面/事件退出后仍被常驻的键值状态。
 *
 * 这里加两道边界：
 * 1. 去重窗口（[windowMillis]）之外的条目不再能抑制通知；
 * 2. 条目总数封顶 [maxEntries]，超出时按访问顺序淘汰最久未用的一条。
 *
 * 纯 JVM 状态持有者：不持有 Context、通知通道或任何 Android 框架对象，便于单测证明
 * 它不会随会话数量无限增长。
 */
internal class DoneNotificationDedupe(
    private val windowMillis: Long,
    private val maxEntries: Int,
    private val clock: () -> Long,
) {
    // accessOrder = true：淘汰时取最久未访问的条目（LRU）。
    private val entries = LinkedHashMap<Uuid, Pair<String, Long>>(16, 0.75f, true)

    /** @return true 表示同一会话相同预览仍在去重窗口内，应当抑制；false 表示应当发出。 */
    @Synchronized
    fun shouldSuppress(conversationId: Uuid, preview: String): Boolean {
        val previous = entries[conversationId] ?: return false
        return previous.first == preview && clock() - previous.second < windowMillis
    }

    /** 记录一次已发出的完成通知；超过硬上限时淘汰最久未用的条目。 */
    @Synchronized
    fun record(conversationId: Uuid, preview: String) {
        entries[conversationId] = preview to clock()
        while (entries.size > maxEntries) {
            val eldest = entries.entries.firstOrNull() ?: break
            entries.remove(eldest.key)
        }
    }

    /** 仅供测试/诊断读取当前留存条目数。 */
    internal fun size(): Int = entries.size
}
