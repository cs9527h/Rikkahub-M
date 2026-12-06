package me.rerere.ai.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import me.rerere.ai.util.httpStatus
import me.rerere.ai.util.isRetryableHttpStatus
import me.rerere.ai.util.retryAfterHint
import me.rerere.ai.util.retryableAllowed
import java.io.IOException
import kotlin.math.pow
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 请求模型失败时的重试策略。
 *
 * 默认规则（对应 [NETWORK]）：
 *
 * - 值得重试：网络故障（[IOException]，连接断开/超时/DNS），以及 408、429、5xx；
 * - 不值得重试：401/403/404 这类请求本身有问题的错误，以及用户主动取消；
 * - 等待时间：`initialDelay × 2^(n-1)` 指数退避，叠 ±[jitterRatio] 的随机抖动，上限 [maxDelay]；
 *   服务端给了 `Retry-After` 就按它等（同样受 [maxDelay] 截断）。
 *
 * 抖动是必须的：同时跑着的多路请求（正文、标题、建议、记忆整理）撞上同一个 429 后
 * 会一起醒来再一起撞上去，固定间隔等于把限流变成节奏固定的失败循环。
 */
data class RetryPolicy(
    val maxRetries: Int,
    val initialDelay: Duration = 1.seconds,
    val maxDelay: Duration = 30.seconds,
    val jitterRatio: Double = 0.25,
    val retryOn: (Throwable) -> Boolean = ::isRetryableFailure,
) {
    init {
        require(jitterRatio in 0.0..1.0) { "jitterRatio 必须在 0..1 之间：$jitterRatio" }
        require(maxDelay >= initialDelay) { "maxDelay 不能小于 initialDelay" }
    }

    /** 第 [retry] 次重试（从 1 开始）的等待时间；[random] 取 [0,1)，由调用方注入以便测试 */
    fun backoffDelay(retry: Int, random: Double): Duration {
        // 位移上限 16：再往后的重试早被 maxDelay 截断，也避免整数溢出
        val shift = (retry - 1).coerceIn(0, 16)
        val base = initialDelay * 2.0.pow(shift.toDouble())
        val jittered = if (jitterRatio == 0.0) {
            base
        } else {
            base * (1.0 - jitterRatio + 2.0 * jitterRatio * random)
        }
        return jittered.coerceAtMost(maxDelay).coerceAtLeast(Duration.ZERO)
    }

    companion object {
        val NONE = RetryPolicy(maxRetries = 0)

        /** 网络自动重试：最多 3 次，间隔 1s、2s、4s（各带 ±25% 抖动） */
        val NETWORK = RetryPolicy(maxRetries = 3)
    }
}

/**
 * 第 [retry] 次重试（共 [maxRetries] 次）将在 [delay] 后开始，[cause] 是上一次失败的原因。
 * [honoredServerHint] 为 true 表示这段等待来自服务端的 `Retry-After`，不是本地退避。
 */
data class RetryAttempt(
    val cause: Throwable,
    val retry: Int,
    val maxRetries: Int,
    val delay: Duration,
    val honoredServerHint: Boolean = false,
)

/**
 * 默认的"这个错误值不值得重试"判断。
 *
 * 先看有没有 HTTP 状态码（可能是被包了几层的 [me.rerere.ai.util.HttpFailureException]）：
 * 有就只看状态码，429/5xx 重试、401/403 直接抛；没有状态码时退回"是 IOException 就重试"。
 */
fun isRetryableFailure(error: Throwable): Boolean {
    if (error is CancellationException) return false
    // 显式标记不可重试（额度为 0、账号未开通等）优先于状态码规则：429 也不能再拉起
    if (!error.retryableAllowed()) return false
    val status = error.httpStatus()
    if (status != null) return isRetryableHttpStatus(status)
    return error is IOException
}

/**
 * 按 [policy] 执行 [block]：失败且允许重试时先调用 [onRetry]，等待后再执行一次。
 *
 * [random] 只用于抖动的随机数，测试里可以固定它来断言等待区间。
 */
suspend fun <T> withRetry(
    policy: RetryPolicy,
    onRetry: suspend (RetryAttempt) -> Unit = {},
    random: () -> Double = { Random.nextDouble() },
    block: suspend () -> T,
): T {
    var retries = 0
    while (true) {
        try {
            return block()
        } catch (error: Throwable) {
            // 用户主动停止生成时，底层连接也可能以 IOException("canceled") 收尾；
            // 先检查协程状态，确保取消不会被当作网络波动重新拉起。
            currentCoroutineContext().ensureActive()
            if (error is CancellationException || retries >= policy.maxRetries || !policy.retryOn(error)) {
                throw error
            }
            retries++
            val serverHint = error.retryAfterHint()
            val backoff = if (serverHint != null) {
                serverHint.coerceAtMost(policy.maxDelay)
            } else {
                policy.backoffDelay(retries, random())
            }
            onRetry(RetryAttempt(error, retries, policy.maxRetries, backoff, serverHint != null))
            if (backoff > Duration.ZERO) delay(backoff)
        }
    }
}
