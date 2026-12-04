package me.rerere.rikkahub.data.ai.memory

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.datastore.Settings

/**
 * RM-038：按用户设置选择记忆召回的向量来源，并且永远给出一条可用的回退路径。
 *
 * - 没打开「远端向量」→ 内置离线确定性向量（不联网、不需要 Key）；
 * - 打开了但没选模型 / 模型被删 / 供应商不是 OpenAI 兼容 / Key 为空 → 同样回退到本地，
 *   不抛异常、不阻断召回；
 * - 条件齐全 → [ProviderEmbeddingProvider]，走供应商的 `/embeddings`；
 * - 调用方在运行时拿不到向量（断网、401、5xx）时，[me.rerere.rikkahub.data.repository.MemoryRepository]
 *   会逐字节回退到纯关键词召回，效果与没有向量时一致。
 *
 * 这里不做缓存与连接管理：供应商实例由 [ProviderManager] 持有，本函数只做选择。
 */
object MemoryEmbeddingResolver {

    /** 已经选定的远端目标：供应商设置 + 模型。 */
    internal data class RemoteTarget(val setting: ProviderSetting.OpenAI, val model: Model)

    /**
     * 只做「设置是否构成一个可用的远端目标」的判定，不碰网络与 Provider 实例。
     *
     * 返回 null 表示必须走本地回退：没打开、没选模型、模型已被删除、供应商不是 OpenAI 兼容
     * （其他协议没有统一的 /embeddings 形状），或没有填写 Key。
     */
    internal fun remoteTarget(settings: Settings): RemoteTarget? {
        if (!settings.memoryEmbeddingEnabled) return null
        val modelId = settings.memoryEmbeddingModelId ?: return null
        val setting = settings.providers.firstOrNull { provider ->
            provider is ProviderSetting.OpenAI && provider.models.any { it.id == modelId }
        } as? ProviderSetting.OpenAI ?: return null
        val model = setting.models.firstOrNull { it.id == modelId } ?: return null
        if (setting.apiKey.isBlank()) return null
        return RemoteTarget(setting, model)
    }

    fun resolve(settings: Settings, providers: ProviderManager): EmbeddingProvider? {
        val target = remoteTarget(settings) ?: return LocalDeterministicEmbeddingProvider()
        val provider = runCatching { providers.getProviderByType(target.setting) }.getOrNull()
            ?: return LocalDeterministicEmbeddingProvider()
        return ProviderEmbeddingProvider(provider, target.setting, target.model)
    }
}
