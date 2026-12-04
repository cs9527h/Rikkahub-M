package me.rerere.rikkahub.utils


/**
 * #638 的真实生产测量点：生成速度换算。
 *
 * 错误分类只有 [DiagnosticsChatMetrics.classify] 一份（按异常类型 + HTTP 状态码判定），
 * 这里不再保留第二套按 message 猜状态的实现，避免同一种失败在不同路径落不同的码。
 *
 * 全部是纯函数，JVM 单测直接覆盖；调用方（[me.rerere.rikkahub.data.ai.UsageRecorder]）
 * 负责在流式请求里取时间点。
 */
internal object ApiDiagnostics {
    /** 首个内容块之前等待多久算「慢」不再由这里判断，只负责记录真实耗时。 */

    /** 生成速度：输出 token 数 ÷ 实际耗时（秒）。耗时太短或没有 token 时不产生样本。 */
    fun tokensPerSecond(completionTokens: Int, elapsedMs: Long): Int {
        if (completionTokens <= 0 || elapsedMs <= 0) return 0
        val tps = completionTokens * 1_000.0 / elapsedMs
        return tps.toInt().coerceIn(0, 100_000)
    }
}

/**
 * 计时包装：只记录真实耗时，任何异常原样抛出（不吞错、不改语义）。
 *
 * 用于备份/恢复、迁移这类「用户可感知的长操作」——指标是粗粒度毫秒直方图，
 * 不含文件名、路径、大小或内容。
 */
internal suspend fun <T> timedMetric(metric: DiagnosticsMetrics.MetricId, block: suspend () -> T): T {
    val startedAt = System.nanoTime()
    try {
        return block()
    } finally {
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        DiagnosticsMetrics.record(metric, elapsedMs)
    }
}
