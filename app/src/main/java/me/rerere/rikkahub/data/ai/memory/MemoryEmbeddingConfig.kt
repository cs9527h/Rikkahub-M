package me.rerere.rikkahub.data.ai.memory

import kotlinx.serialization.Serializable
import me.rerere.ai.provider.ProviderSetting
import kotlin.uuid.Uuid

/**
 * RM-038：语义向量召回的可配置生产路径。
 *
 * 这里是**全局**配置，不是助手级：向量只依赖「用哪个 Embedding 服务 + 哪个模型」，
 * 和某个助手的提示词、预算无关。默认关闭——关闭时召回完全走原来的关键词路径，
 * 结果与没有向量时逐字节一致（离线回退）。
 *
 * 开启即等于用户明确授权把**记忆片段正文**发给所选服务做向量化；
 * 因此界面上的开关必须写明这一点，不能在后台偷偷开启。
 */
@Serializable
data class MemoryEmbeddingConfig(
    val enabled: Boolean = false,
    /** 复用的 API Key 供应商；必须是 OpenAI 兼容、提供 `/embeddings` 的服务。 */
    val providerId: Uuid? = null,
    /** 模型名，例如 `text-embedding-3-small`、`BAAI/bge-m3`。 */
    val model: String = "text-embedding-3-small",
    /** 单次请求超时；超时即视为本条无向量，召回退回关键词，不阻塞聊天。 */
    val timeoutMs: Int = 2_000,
)

/** 能拿来做 Embedding 的供应商：必须有 baseUrl 与 apiKey，且是 OpenAI 兼容的 `/embeddings`。 */
fun ProviderSetting.supportsEmbeddings(): Boolean =
    this is ProviderSetting.OpenAI && baseUrl.isNotBlank() && apiKey.isNotBlank()

// 账号型供应商（ChatGPT / Grok / Claude / Google）没有 OpenAI 兼容的 /embeddings，
// 也不能把 OAuth 凭据拿去调别的接口，因此只有 ApiKey 型的 OpenAI 兼容服务可选用。

/** 该供应商的 `/embeddings` 完整地址；baseUrl 已带版本段（如 `/v1`）时直接拼接。 */
fun ProviderSetting.embeddingsUrl(): String? =
    (this as? ProviderSetting.OpenAI)?.let { it.baseUrl.trimEnd('/') + "/embeddings" }

/** 该供应商请求 Embedding 需要的鉴权头；空 Key 视为不可用。 */
fun ProviderSetting.embeddingsApiKey(): String? =
    (this as? ProviderSetting.OpenAI)?.apiKey?.takeIf { it.isNotBlank() }

/** 供应商自定义请求头原样带上（部分兼容服务要求 `x-api-version` 一类）。 */
fun ProviderSetting.embeddingsHeaders(): List<Pair<String, String>> = customHeaders.map { it.name to it.value }
