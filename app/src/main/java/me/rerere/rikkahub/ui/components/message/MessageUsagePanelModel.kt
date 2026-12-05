package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.TokenUsage
import me.rerere.rikkahub.data.ai.CacheUsage
import me.rerere.rikkahub.data.ai.ContextOccupancy

/**
 * 用量面板的数据模型（RM-014）。
 *
 * 面板要同时表达三件互相独立的事：
 * 1. 上下文占用：最近一次回报的 prompt + completion / 模型窗口；
 * 2. 缓存命中率：缓存读取 / (缓存读取 + 未命中输入)，只跟输入有关；
 * 3. 这轮生成的产出：输出 Token、速度、耗时，以及多步调用的累计值。
 *
 * 三者用不同的字段承载，UI 不再自己做除法，也不会把「上下文占用率」和「命中率」混成一行。
 * 这里保持纯 Kotlin（没有 Compose 依赖），JVM 单测可以直接断言数值口径。
 */
internal data class MessageUsagePanelData(
    /** 最近一次回报的上下文占用；没有可用回报时为 null。 */
    val context: ContextOccupancy?,
    /** 最近一次回报的输入缓存口径；服务端没有回报缓存字段时为 null（面板显示「未上报」）。 */
    val cache: CacheUsage?,
    /** 最近一次回报的输出 Token。 */
    val outputTokens: Int?,
    /** 推理 Token（已包含在输出里，单独展示不重复计入总量）。 */
    val reasoningTokens: Int?,
    /** 工具调用步数，1 表示单次请求。 */
    val steps: Int,
    /** 生成速度（输出 Token / 秒），耗时为 0 或没有输出时为 null。 */
    val speedTps: Float?,
    /** 生成耗时。 */
    val durationMillis: Long?,
    /** 多步调用时累计的输入 / 输出 / 缓存，只有 steps > 1 才有意义。 */
    val totalInputTokens: Int?,
    val totalOutputTokens: Int?,
    val totalCachedTokens: Int?,
) {
    /** 有下一步可展示的明细（累计值）时才需要「按步累计」这一段。 */
    val showsTotals: Boolean
        get() = steps > 1 && (totalInputTokens != null || totalOutputTokens != null)
}

/**
 * 从消息里已记录的 usage 组装面板数据。
 *
 * [lastUsage] 是最近一次有回报的上下文，[total] 是多步累计；两者都可能为 null
 * （供应商没回报）。缺失就保持缺失：不做估算、不补 0、不把累计值当单次上下文。
 */
internal fun buildMessageUsagePanelData(
    lastUsage: TokenUsage?,
    total: TokenUsage?,
    steps: Int,
    durationMillis: Long?,
    contextWindow: Int?,
): MessageUsagePanelData? {
    if (lastUsage == null && total == null) return null
    val context = lastUsage?.let {
        ContextOccupancy(
            usedTokens = it.promptTokens + it.completionTokens,
            windowTokens = contextWindow?.takeIf { window -> window > 0 },
        )
    }
    // 只有服务端真的回报过缓存字段时才建立缓存口径：
    // promptTokens > 0 只说明「有输入」，不代表「有缓存」。之前那样构造会让
    // 完全不支持缓存的供应商在面板上显示「命中率 0.00%」——把未知当成零。
    val cache = lastUsage
        ?.takeIf { it.cachedTokens > 0 || it.cacheWriteTokens > 0 }
        ?.let { CacheUsage.of(it) }
    // 多步消息在面板上同时显示「本步输出」和「总计输出」；速度必须和它旁边的数字同口径。
    // 之前输出取 last、速度取 total，两步以上同屏两个数互相对不上。
    val output = (if (steps > 1) total?.completionTokens else lastUsage?.completionTokens)
        ?: lastUsage?.completionTokens
    val speedBase = if (steps > 1) total?.completionTokens ?: output else output
    val speed = if (durationMillis != null && durationMillis > 0) {
        speedBase?.toFloat()?.div(durationMillis)?.times(1000)
    } else {
        null
    }
    return MessageUsagePanelData(
        context = context,
        cache = cache,
        outputTokens = output,
        reasoningTokens = lastUsage?.reasoningTokens?.takeIf { it > 0 },
        steps = steps.coerceAtLeast(1),
        speedTps = speed?.takeIf { it.isFinite() && it > 0f },
        durationMillis = durationMillis?.takeIf { it > 0 },
        totalInputTokens = total?.promptTokens?.takeIf { steps > 1 },
        totalOutputTokens = total?.completionTokens?.takeIf { steps > 1 },
        totalCachedTokens = total?.cachedTokens?.takeIf { steps > 1 && it > 0 },
    )
}
