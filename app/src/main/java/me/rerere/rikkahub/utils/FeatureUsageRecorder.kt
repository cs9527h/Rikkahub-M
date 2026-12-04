package me.rerere.rikkahub.utils

/**
 * #638 `FEATURE_USE_COUNT`：用户真正触发了某个功能时 +1。
 *
 * 协议边界：`rm-diag-1` 的指标是扁平白名单（`DiagnosticsMetrics.MetricId`），**没有维度字段**，
 * 服务端也只认白名单里的 id。所以现在上报的只有「功能使用总次数」，分项在客户端先用固定枚举
 * [FeatureUse] 固定下来，等协议升级成带维度的版本（服务端白名单同步加 id）再一次性打开分项，
 * 期间不为了分项去造 8 个假 id——那会被服务端 400 拒掉，也会让报表里多出 8 个永远为 0 的指标。
 *
 * 隐私红线：
 * - 只记「哪一类功能」这个固定枚举值，绝不记 MCP 服务器名、技能名、工具名、会话 id、模型名、提示词；
 * - 不写日志、不进备份、不进崩溃上报；
 * - 采集开关关闭时连枚举都不用传进来（[recordFeatureUse] 先判开关再累加）。
 */
object FeatureUsageRecorder {

    /** 固定的功能分类；新增分类要同时改这条白名单，避免出现自由文本。 */
    enum class FeatureUse(val wire: String) {
        VOICE_INPUT("voice_input"),
        IMAGE_GENERATION("image_generation"),
        WEB_SEARCH("web_search"),
        MCP_TOOL("mcp_tool"),
        SKILL_USE("skill_use"),
        EXPORT("export"),
        TTS("tts"),
        TRANSLATION("translation"),
        ;

        companion object {
            /** 线上可出现的取值集合；JVM 用例用它断言没有混进自由文本或用户配置。 */
            fun wireValues(): Set<String> = entries.map { it.wire }.toSet()
        }
    }

    /** 记一次功能使用。只累加总数，不带任何标识信息。 */
    fun record(feature: FeatureUse) {
        if (!DiagnosticsMetrics.isCollecting()) return
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.FEATURE_USE_COUNT)
    }
}
