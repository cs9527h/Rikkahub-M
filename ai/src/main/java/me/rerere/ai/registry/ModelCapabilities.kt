package me.rerere.ai.registry

import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderSetting

/**
 * 模型「能干什么」的统一视图：输入能不能看图 / 听音频 / 看视频，能不能调工具、能不能推理。
 *
 * 这不是新的存储格式：模型里存下来的 `inputModalities` / `abilities` 就是解析结果，
 * 用户可以在设置页手动改，改完立刻落盘（provider 设置整包序列化），所以不需要数据库迁移。
 * 推断只发生在「新建 / 刷新模型」和「旧数据没有能力字段」这两种情况，
 * 因此手动覆盖的优先级天然高于推断。
 */
data class ModelCapabilities(
    val canVision: Boolean = false,
    val canTool: Boolean = false,
    val canReasoning: Boolean = false,
    val canAudio: Boolean = false,
    val canVideo: Boolean = false,
) {
    /** 模型是否带着任何一项能力标记；全 false 视为「没识别过」 */
    val hasAnyCapability: Boolean
        get() = canVision || canTool || canReasoning || canAudio || canVideo

    val inputModalities: List<Modality>
        get() = buildList {
            add(Modality.TEXT)
            if (canVision) add(Modality.IMAGE)
            if (canAudio) add(Modality.AUDIO)
            if (canVideo) add(Modality.VIDEO)
        }

    val abilities: List<ModelAbility>
        get() = buildList {
            if (canTool) add(ModelAbility.TOOL)
            if (canReasoning) add(ModelAbility.REASONING)
        }

    companion object {
        val NONE = ModelCapabilities()

        fun from(model: Model): ModelCapabilities = ModelCapabilities(
            canVision = Modality.IMAGE in model.inputModalities,
            canTool = ModelAbility.TOOL in model.abilities,
            canReasoning = ModelAbility.REASONING in model.abilities,
            canAudio = Modality.AUDIO in model.inputModalities,
            canVideo = Modality.VIDEO in model.inputModalities,
        )
    }
}

/**
 * 推断时用得到的 provider 类型。推断器本身不依赖 [ProviderSetting]（含 Compose 回调），
 * 调用方用 [of] 把设置对象换成这个枚举即可。
 */
enum class ModelProviderKind {
    GOOGLE,
    OPENAI,
    ANTHROPIC,
    DEEPSEEK,
    QWEN,
    OTHER;

    companion object {
        fun of(setting: ProviderSetting?): ModelProviderKind = when (setting) {
            is ProviderSetting.Google -> GOOGLE
            is ProviderSetting.OpenAI -> OPENAI
            is ProviderSetting.Claude -> ANTHROPIC
            else -> OTHER
        }
    }
}

/** 模型上已经解析好的能力（用户手动改过的就是最终值） */
fun Model.capabilities(): ModelCapabilities = ModelCapabilities.from(this)

/** 用能力集合重写模型的输入模态与能力字段，其余字段不变 */
fun Model.withCapabilities(capabilities: ModelCapabilities): Model = copy(
    inputModalities = capabilities.inputModalities,
    abilities = capabilities.abilities,
)

/**
 * 行为侧统一入口：已存下来的能力优先，旧数据（什么都没标）才按 id 重新推断，
 * 推断不出就是「不支持」，不再靠调用方硬编码 provider 类型。
 */
fun Model.resolvedCapabilities(providerType: ModelProviderKind = ModelProviderKind.OTHER): ModelCapabilities {
    val saved = capabilities()
    return if (saved.hasAnyCapability) saved else inferModelCapabilities(modelId, providerType)
}

fun Model.resolvedCapabilities(provider: ProviderSetting?): ModelCapabilities =
    resolvedCapabilities(ModelProviderKind.of(provider))

/**
 * 纯函数推断器。优先级：
 * 1. [metadata]：provider / 账号接口已经给出的能力，原样采用；
 * 2. [ModelRegistry]：内置模型表 + models.dev 数据（视觉、工具、推理）；
 * 3. id 关键词：`*-vl`、`vision`、`gpt-4o`、`claude-3*`、`gemini*`、`o1/o3`、`deepseek-r1`、
 *    `*-audio`、`*-video` 这类一眼能认出来的写法；
 * 4. 都没命中：未知即不支持。
 *
 * [providerType] 只在 id 认不出来时补一条保守线索：Gemini 系列走多模态通道，
 * 可接收音频与视频（旧代码里这里是 `provider is Google` 一刀切）。
 */
fun inferModelCapabilities(
    modelId: String,
    providerType: ModelProviderKind = ModelProviderKind.OTHER,
    metadata: ModelCapabilities? = null,
): ModelCapabilities {
    if (metadata != null) return metadata
    val id = modelId.trim().lowercase()
    if (id.isEmpty()) return ModelCapabilities.NONE
    val tokens = tokenize(id)
    val registry = ModelCapabilities(
        canVision = Modality.IMAGE in ModelRegistry.MODEL_INPUT_MODALITIES.getData(id),
        canTool = ModelAbility.TOOL in ModelRegistry.MODEL_ABILITIES.getData(id),
        canReasoning = ModelAbility.REASONING in ModelRegistry.MODEL_ABILITIES.getData(id),
        canAudio = Modality.AUDIO in ModelRegistry.MODEL_INPUT_MODALITIES.getData(id),
        canVideo = Modality.VIDEO in ModelRegistry.MODEL_INPUT_MODALITIES.getData(id),
    )
    val keywords = keywordCapabilities(tokens, providerType)
    return ModelCapabilities(
        canVision = inferVision(tokens, registry),
        canTool = registry.canTool,
        canReasoning = registry.canReasoning || keywords.canReasoning,
        // 内置表里没有音频/视频数据，关键词可以补
        canAudio = registry.canAudio || keywords.canAudio,
        canVideo = registry.canVideo || keywords.canVideo,
    )
}

// 一眼就是多模态的写法，可以直接补视觉能力
private val STRONG_VISION_TOKENS = setOf("vl", "vision", "image", "omni")
private val AUDIO_TOKENS = setOf("audio", "realtime", "tts", "voice", "speech", "omni")
private val VIDEO_TOKENS = setOf("video", "veo", "sora", "kling", "seedance", "hailuo", "runway")
private val REASONING_TOKENS = setOf("reasoner", "thinking")

private fun inferVision(tokens: List<String>, registry: ModelCapabilities): Boolean {
    if (STRONG_VISION_TOKENS.any { it in tokens }) return true
    if (registry.canVision) return true
    // 内置表认出了这个模型，它的模态就是结论，别用家族关键词翻回来
    if (registry.hasAnyCapability) return false
    val family = tokens.first()
    return family == "gemini" ||
        family == "claude" ||
        (family == "gpt" && tokens.getOrNull(1) == "4" && tokens.getOrNull(2) == "o")
}

private fun keywordCapabilities(
    tokens: List<String>,
    providerType: ModelProviderKind,
): ModelCapabilities {
    if (tokens.isEmpty()) return ModelCapabilities.NONE
    val family = tokens.first()
    val geminiMultimodal = family == "gemini" && providerType == ModelProviderKind.GOOGLE
    val reasoning = REASONING_TOKENS.any { it in tokens } ||
        (family == "o" && tokens.getOrNull(1)?.all { it.isDigit() } == true) ||
        (family == "deepseek" && "r1" in tokens)
    return ModelCapabilities(
        canAudio = AUDIO_TOKENS.any { it in tokens } || geminiMultimodal,
        canVideo = VIDEO_TOKENS.any { it in tokens } || geminiMultimodal,
        // 视觉和工具不在这里下结论：视觉走 inferVision，工具 id 看不出来
        canVision = false,
        canTool = false,
        canReasoning = reasoning,
    )
}
