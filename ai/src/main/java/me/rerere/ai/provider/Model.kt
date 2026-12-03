package me.rerere.ai.provider

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
data class Model(
    val modelId: String = "",
    val displayName: String = "",
    val id: Uuid = Uuid.random(),
    val type: ModelType = ModelType.CHAT,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBodies: List<CustomBody> = emptyList(),
    val inputModalities: List<Modality> = listOf(Modality.TEXT),
    val outputModalities: List<Modality> = listOf(Modality.TEXT),
    val abilities: List<ModelAbility> = emptyList(),
    val tools: Set<BuiltInTools> = emptySet(),
    val providerOverwrite: ProviderSetting? = null,
    // 上下文窗口大小(token)
    val contextLength: Int = 1_000_000,
    /**
     * 用户为该模型填写的价格。null 表示没配过，统计里按「不计费」处理，
     * 不会把未知价格当成 0 元混进总费用。
     */
    val pricing: ModelPricing? = null,
)

/**
 * 每百万 Token 的价格。缓存读/写单独计价，未填就是 0；
 * OpenAI 的 cached input 与 Anthropic 的 cache read / cache write 都按这三个桶算。
 */
@Serializable
data class ModelPricing(
    val inputPerMillion: Double = 0.0,
    val outputPerMillion: Double = 0.0,
    val cacheReadPerMillion: Double = 0.0,
    val cacheWritePerMillion: Double = 0.0,
    /**
     * 推理（思考）Token 的单价。推理 Token 已含在输出 Token 里，
     * 计费时从输出桶中拆出来单独按这个价算；不填就按输出价算。
     */
    val reasoningPerMillion: Double = 0.0,
    val currency: Currency = Currency.USD,
) {
    val isConfigured: Boolean
        get() = inputPerMillion > 0 || outputPerMillion > 0 ||
            cacheReadPerMillion > 0 || cacheWritePerMillion > 0 || reasoningPerMillion > 0
}

/**
 * 只用于展示与统计的币种；不做汇率换算，不同币种各自汇总。
 * 用 `@SerialName` 固定代码，避免以后改枚举顺序导致旧设置读错。
 */
@Serializable
enum class Currency(val symbol: String, val code: String) {
    @SerialName("USD")
    USD("$", "USD"),

    @SerialName("CNY")
    CNY("¥", "CNY"),

    @SerialName("EUR")
    EUR("€", "EUR"),
}

/**
 * 按空格分隔的关键词筛选模型：忽略大小写，每个关键词都要命中模型 ID 或显示名称的一部分，
 * 关键词之间不要求顺序。没有关键词时返回原列表。
 */
fun List<Model>.filterByKeywords(query: String): List<Model> {
    val keywords = query.split(" ").filter { it.isNotBlank() }
    if (keywords.isEmpty()) return this
    return filter { model ->
        keywords.all { keyword ->
            model.modelId.contains(keyword, ignoreCase = true) ||
                model.displayName.contains(keyword, ignoreCase = true)
        }
    }
}

@Serializable
enum class ModelType {
    CHAT,
    IMAGE,
    EMBEDDING,
}

@Serializable
enum class Modality {
    TEXT,
    IMAGE,
    AUDIO,
    VIDEO,
}

@Serializable
enum class ModelAbility {
    TOOL,
    REASONING,
}

// 模型(提供商)提供的内置工具选项
@Serializable
sealed class BuiltInTools {
    // https://ai.google.dev/gemini-api/docs/google-search?hl=zh-cn
    @Serializable
    @SerialName("search")
    data object Search : BuiltInTools()

    // https://ai.google.dev/gemini-api/docs/url-context?hl=zh-cn
    @Serializable
    @SerialName("url_context")
    data object UrlContext : BuiltInTools()

    @Serializable
    @SerialName("image_generation")
    data object ImageGeneration : BuiltInTools()
}
