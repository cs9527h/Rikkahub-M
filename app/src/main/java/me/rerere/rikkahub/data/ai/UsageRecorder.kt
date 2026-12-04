package me.rerere.rikkahub.data.ai

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import me.rerere.common.util.runCatchingCancellable
import me.rerere.common.util.formatExceptionForLog
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.core.merge
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.db.dao.UsageRecordDAO
import me.rerere.rikkahub.data.db.entity.UsageRecordEntity
import me.rerere.rikkahub.utils.ApiDiagnostics
import me.rerere.rikkahub.utils.DiagnosticsChatMetrics
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import kotlin.uuid.Uuid

private const val TAG = "UsageRecorder"

/** 用量从哪类请求来，按名称存进 usage_record.source */
enum class UsageSource {
    CHAT,
    COMPRESSION,
    TITLE,
    SUGGESTION,
    TRANSLATION,
    MEMORY,
    OCR,
}

/** 记录用量时附带的归属信息 */
data class UsageTag(
    val source: UsageSource,
    val assistantId: Uuid? = null,
    val conversationId: Uuid? = null,
)

/**
 * 把每次模型请求的 usage 写进 usage_record。
 *
 * 发起请求的地方用 [wrap] 包一层 provider，每次 generateText / streamText 结束时记一行；
 * 重试的每次尝试都是独立的请求，各记各的。写库在 [scope] 里异步进行，失败只打日志，不影响请求本身。
 */
class UsageRecorder(
    private val dao: UsageRecordDAO,
    private val scope: CoroutineScope,
) {
    fun <T : ProviderSetting> wrap(provider: Provider<T>, tag: UsageTag): Provider<T> =
        UsageRecordingProvider(provider, tag)

    private fun record(tag: UsageTag, providerSetting: ProviderSetting, params: TextGenerationParams, usage: TokenUsage) {
        // #638：只累加数值，不落模型名/供应商/会话 id 到诊断链路。
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_INPUT, usage.promptTokens.toLong())
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_OUTPUT, usage.completionTokens.toLong())
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_CACHE_READ, usage.cachedTokens.toLong())
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_CACHE_WRITE, usage.cacheWriteTokens.toLong())
        if (usage.promptTokens <= 0 && usage.completionTokens <= 0) return
        val record = UsageRecordEntity(
            createdAt = System.currentTimeMillis(),
            source = tag.source.name,
            providerId = providerSetting.id.toString(),
            modelId = params.model.id.toString(),
            modelName = params.model.modelId,
            assistantId = tag.assistantId?.toString(),
            conversationId = tag.conversationId?.toString(),
            promptTokens = usage.promptTokens,
            completionTokens = usage.completionTokens,
            cachedTokens = usage.cachedTokens,
            cacheWriteTokens = usage.cacheWriteTokens,
            reasoningTokens = usage.reasoningTokens,
        )
        // Room 的 suspend 写入自己会切到后台线程
        scope.launch {
            runCatchingCancellable { dao.insert(record) }
                .onFailure { Log.w(TAG, formatExceptionForLog("usage.persist", it)) }
        }
    }

/**
     * 首 Token 与生成速度只对聊天请求统计：标题、翻译、记忆整理这些后台请求混进来会把
     * 「用户感知的首字延迟」稀释成看不出问题的平均值。
     */
    private fun recordFirstToken(tag: UsageTag, firstTokenMs: Long) {
        if (tag.source != UsageSource.CHAT || firstTokenMs < 0) return
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.API_FIRST_TOKEN_MS, firstTokenMs)
    }

    private fun recordSpeed(tag: UsageTag, usage: TokenUsage, startedAt: Long) {
        if (tag.source != UsageSource.CHAT) return
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        val tps = ApiDiagnostics.tokensPerSecond(usage.completionTokens, elapsedMs)
        if (tps > 0) DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.API_GEN_SPEED_TPS, tps.toLong())
    }

    /** 异常只映射到固定错误码：不上传异常原文、URL、模型名或请求体。取消不算失败。 */
    private fun recordApiError(tag: UsageTag, t: Throwable) {
        if (tag.source != UsageSource.CHAT) return
        if (t is kotlinx.coroutines.CancellationException) return
        val code = DiagnosticsChatMetrics.classify(t)
        if (code == DiagnosticsMetrics.ErrorCode.API_TIMEOUT) {
            DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.API_TIMEOUT_COUNT)
        }
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.API_ERROR_COUNT)
        DiagnosticsMetrics.recordError(code)
    }

    private inner class UsageRecordingProvider<T : ProviderSetting>(
        private val delegate: Provider<T>,
        private val tag: UsageTag,
    ) : Provider<T> by delegate {
        override suspend fun generateText(
            providerSetting: T,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult {
            val startedAt = System.nanoTime()
            val result = try {
                delegate.generateText(providerSetting, messages, params)
            } catch (t: Throwable) {
                recordApiError(tag, t)
                throw t
            }
            result.usage?.let { usage ->
                record(tag, providerSetting, params, usage)
                recordSpeed(tag, usage, startedAt)
            }
            return result
        }

        override suspend fun streamText(
            providerSetting: T,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> {
            val upstream = delegate.streamText(providerSetting, messages, params)
            return flow {
                // 同一次请求里的 usage 是逐步更新的快照，按 merge 合并；中途取消或出错时已经产生的用量也要记下
                var usage: TokenUsage? = null
                val startedAt = System.nanoTime()
                var firstTokenMs = -1L
                var failure: Throwable? = null
                try {
                    upstream.collect { chunk ->
                        if (chunk is StreamChunk.Usage) {
                            usage = usage.merge(chunk.usage)
                        } else if (firstTokenMs < 0) {
                            // 首 Token = 第一个非 usage 的分片（文本/推理/工具调用）到达的时刻
                            firstTokenMs = (System.nanoTime() - startedAt) / 1_000_000
                            recordFirstToken(tag, firstTokenMs)
                        }
                        emit(chunk)
                    }
                } catch (t: Throwable) {
                    failure = t
                    recordApiError(tag, t)
                    throw t
                } finally {
                    usage?.let {
                        record(tag, providerSetting, params, it)
                        if (failure == null) recordSpeed(tag, it, startedAt)
                    }
                }
            }
        }
    }
}
