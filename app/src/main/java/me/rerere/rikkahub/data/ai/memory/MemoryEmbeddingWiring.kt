package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.ai.provider.ProviderSetting
import okhttp3.OkHttpClient

/**
 * RM-038：把全局 Embedding 配置接到召回路径上。
 *
 * 只做一件事：设置一变就重建 provider，并写回 [MemoryRepository.embeddingProvider]。
 * - 关闭 / 未选供应商 / Key 为空 → 置 null，召回走纯关键词，与没有向量时逐字节一致；
 * - 开启 → 远端批量向量 + 有界缓存 + 超时降级（见 [CachingEmbeddingProvider]）。
 *
 * 配置指纹只比较影响请求结果的字段，避免每次 `Settings` 任意字段变化都清空缓存。
 */
class MemoryEmbeddingWiring(
    private val settingsStore: SettingsStore,
    private val client: OkHttpClient,
    private val repository: MemoryRepository,
    private val scope: CoroutineScope,
) {
    private var appliedFingerprint: String? = null

    fun start() {
        scope.launch {
            settingsStore.settingsFlow.collect { apply(it) }
        }
    }

    internal fun apply(settings: Settings) {
        val config = settings.memoryEmbedding
        val provider = settings.providers
            .firstOrNull { it.id == config.providerId && it.supportsEmbeddings() } as? ProviderSetting.OpenAI
        val fingerprint = if (config.enabled && provider != null) {
            "${provider.id}|${provider.baseUrl}|${config.model}|${config.timeoutMs}|${provider.apiKey.hashCode()}"
        } else {
            "off"
        }
        if (fingerprint == appliedFingerprint) return
        appliedFingerprint = fingerprint

        repository.embeddingProvider = if (!config.enabled || provider == null) {
            null
        } else {
            CachingEmbeddingProvider(
                delegate = RemoteEmbeddingProvider(
                    client = RemoteEmbeddingProvider.client(client, config.timeoutMs.toLong()),
                    url = requireNotNull(provider.embeddingsUrl()),
                    apiKey = requireNotNull(provider.embeddingsApiKey()),
                    model = config.model,
                    extraHeaders = provider.embeddingsHeaders(),
                    timeoutMs = config.timeoutMs.toLong(),
                ),
                prefetchScope = scope,
                queryTimeoutMs = config.timeoutMs.toLong(),
            )
        }
    }
}
