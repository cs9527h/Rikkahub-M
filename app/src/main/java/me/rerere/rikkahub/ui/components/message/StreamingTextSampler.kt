package me.rerere.rikkahub.ui.components.message

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 流式文本的纯状态机：上游到得再快，显示值每次 tick 只追到最新完整字符串，
 * 不会截断、不会丢尾部；停止流式时直接对齐最终文本。
 *
 * 单独抽出来是为了能在 JVM 上压测“高速 chunk、慢 tick、最后一段在 tick 之间结束”这些边界，
 * 而不是只靠肉眼看界面。
 */
internal class StreamingTextSampler(initial: String = "") {
    var current: String = initial
        private set
    private var latest: String = initial

    /** 收到上游新文本；[streaming] 为 false 时立即完成，返回完整文本。 */
    fun accept(text: String, streaming: Boolean): String {
        latest = text
        if (!streaming) current = text
        return current
    }

    /** 到显示节拍；返回是否发生了变化。 */
    fun tick(): Boolean {
        if (current == latest) return false
        current = latest
        return true
    }

    /**
     * Wait only after an observed change. Keep collecting while its display window is open.
     * Never publish an unobserved snapshot: the source could revert before Flow emits it.
     */
    suspend fun collectChanges(
        changes: Flow<String>,
        intervalMillis: Long,
        waitForInterval: suspend (Long) -> Unit = { delay(it) },
        publish: (String) -> Unit,
    ): Unit = coroutineScope {
        val pending = Channel<String>(Channel.CONFLATED)
        val producer = launch {
            try {
                changes.collect { pending.send(it) }
            } finally {
                pending.close()
            }
        }
        try {
            for (first in pending) {
                if (first == current) continue

                waitForInterval(intervalMillis.coerceAtLeast(1L))
                // The conflated mailbox retains only the latest emission while we waited.
                val sampled = pending.tryReceive().getOrNull() ?: first
                accept(sampled, streaming = true)
                if (tick()) publish(current)
            }
        } finally {
            producer.cancel()
            pending.cancel()
        }
    }

    /** 停止流式或切换到另一条消息时强制对齐。 */
    fun finish(text: String = latest): String {
        latest = text
        current = text
        return current
    }
}
