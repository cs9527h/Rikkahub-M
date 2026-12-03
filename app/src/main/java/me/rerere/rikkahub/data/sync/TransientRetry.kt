package me.rerere.rikkahub.data.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 只重试「瞬时失败」的通用循环，WebDAV 与 S3 共用。
 *
 * 两种协议的错误类型不同（`WebDavException` / `S3Exception`），所以判定由调用方注入
 * [isTransient]，这里只负责次数、退避与取消语义：
 *
 * - 取消原样抛出：用户点了停止不是网络故障；
 * - 参与重试的请求都幂等，重发不会多写一份数据；
 * - [sleeper] 可注入，测试里不真的等待。
 */
internal class TransientRetry(
    private val maxAttempts: Int = 3,
    private val initialDelayMillis: Long = 400,
    private val isTransient: (Throwable) -> Boolean,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts 至少为 1：$maxAttempts" }
        require(initialDelayMillis >= 0) { "initialDelayMillis 不能为负：$initialDelayMillis" }
    }

    suspend fun <T> run(block: suspend (attempt: Int) -> T): T {
        var attempt = 1
        while (true) {
            try {
                return block(attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (attempt >= maxAttempts || !isTransient(e)) throw e
                sleeper(initialDelayMillis shl (attempt - 1))
                attempt += 1
            }
        }
    }
}
