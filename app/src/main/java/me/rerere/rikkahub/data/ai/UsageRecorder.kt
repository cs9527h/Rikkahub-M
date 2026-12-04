package me.rerere.rikkahub.data.ai

import android.util.Log
import kotlinx.coroutines.CancellationException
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
import me.rerere.rikkahub.utils.ApiFailureClassifier
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import kotlin.math.roundToLong
import kotlin.time.TimeSource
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

    private inner class UsageRecordingProvider<T : ProviderSetting>(
        private val delegate: Provider<T>,
        private val tag: UsageTag,
    ) : Provider<T> by delegate {
        override suspend fun generateText(
            providerSetting: T,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult = delegate.generateText(providerSetting, messages, params).also { result ->
            result.usage?.let { record(tag, providerSetting, params, it) }
        }

        override suspend fun streamText(
            providerSetting: T,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> {
            val upstream = delegate.streamText(providerSetting, messages, params)
            return flow {
                // #638：首个可见 chunk 的延迟（首 token）。工具调用/用量/思考块不算「开始输出」。
                val requestedAt = TimeSource.Monotonic.markNow()
                var firstTokenMs: Long? = null
                // 同一次请求里的 usage 是逐步更新的快照，按 merge 合并；中途取消或出错时已经产生的用量也要记下
                var usage: TokenUsage? = null
                try {
                    upstream.collect { chunk ->
                        if (firstTokenMs == null && chunk.hasVisibleContent()) {
                            val elapsed = requestedAt.elapsedNow().inWholeMilliseconds
                            firstTokenMs = elapsed
                            DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.API_FIRST_TOKEN_MS, elapsed)
                        }
                        if (chunk is StreamChunk.Usage) usage = usage.merge(chunk.usage)
                        emit(chunk)
                    }
                } catch (e: CancellationException) {
                    // 用户停止生成不是 API 故障，不能计进错误率
                    throw e
                } catch (e: Throwable) {
                    // 只记固定错误码与计数；异常原文（可能含 URL/响应体）不进诊断
                    val code = ApiFailureClassifier.classify(e)
                    DiagnosticsMetrics.recordError(code)
                    DiagnosticsMetrics.increment(ApiFailureClassifier.countMetricFor(code))
                    throw e
                } finally {
                    usage?.let {
                        record(tag, providerSetting, params, it)
                        recordGenerationSpeed(it, firstTokenMs, requestedAt.elapsedNow().inWholeMilliseconds)
                    }
                }
            }
        }
    }

    private fun recordGenerationSpeed(usage: TokenUsage, firstTokenMs: Long?, totalMs: Long) {
        val tokens = usage.completionTokens
        val window = if (firstTokenMs != null) totalMs - firstTokenMs else totalMs
        if (tokens <= 0 || window <= 0) return
        DiagnosticsMetrics.increment(
            DiagnosticsMetrics.MetricId.API_GEN_SPEED_TPS,
            (tokens * 1000.0 / window).roundToLong().coerceAtLeast(1),
        )
    }
}

/** 只有正文/思考/图片这类「看得见」的输出才算首 token 到达；Start/End/用量事件会把延迟算短。 */
private fun StreamChunk.hasVisibleContent(): Boolean = when (this) {
    is StreamChunk.TextDelta -> text.isNotEmpty()
    is StreamChunk.ReasoningDelta -> text.isNotEmpty()
    is StreamChunk.ImageDelta -> data.isNotEmpty()
    is StreamChunk.ImageSnapshot -> data.isNotEmpty()
    else -> false
}
