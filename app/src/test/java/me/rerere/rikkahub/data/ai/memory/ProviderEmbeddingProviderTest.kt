package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.ai.provider.EmbeddingGenerationParams
import me.rerere.ai.provider.EmbeddingGenerationResult
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-038：远端 embedding 生产路径的选择规则与失败回退。
 *
 * 这里锁两件事：
 * 1. 只有「打开 + 模型存在 + OpenAI 兼容 + 有 Key」才走远端，其余一律回退本地离线向量；
 * 2. 远端实现遇到异常、空结果、非有限值一律返回 null，交给调用方回退，绝不把异常抛进聊天。
 */
class ProviderEmbeddingProviderTest {

    private val modelId = Uuid.random()
    private val model = Model(modelId = "text-embedding-3-small", displayName = "embedding", id = modelId)
    private val setting = ProviderSetting.OpenAI(
        apiKey = "sk-test",
        baseUrl = "https://example.invalid/v1",
        models = listOf(model),
    )

    private fun settings(
        enabled: Boolean = true,
        selectedModel: Uuid? = modelId,
        provider: ProviderSetting = setting,
    ) = Settings(
        memoryEmbeddingEnabled = enabled,
        memoryEmbeddingModelId = selectedModel,
        providers = listOf(provider),
    )

    private class FakeProvider(
        val result: EmbeddingGenerationResult? = null,
        val error: Throwable? = null,
    ) : Provider<ProviderSetting.OpenAI> {
        var calls = 0
        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()
        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult = error("not used")

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): kotlinx.coroutines.flow.Flow<StreamChunk> = error("not used")
        override suspend fun generateEmbedding(
            providerSetting: ProviderSetting.OpenAI,
            params: EmbeddingGenerationParams,
        ): EmbeddingGenerationResult {
            calls++
            error?.let { throw it }
            return requireNotNull(result)
        }
    }

    @Test
    fun `remote target requires enabled plus existing model plus key`() {
        assertTrue(MemoryEmbeddingResolver.remoteTarget(settings()) != null)
        assertNull("关闭时必须回退本地", MemoryEmbeddingResolver.remoteTarget(settings(enabled = false)))
        assertNull("没选模型时必须回退本地", MemoryEmbeddingResolver.remoteTarget(settings(selectedModel = null)))
        assertNull(
            "模型被删后必须回退本地",
            MemoryEmbeddingResolver.remoteTarget(settings(selectedModel = Uuid.random())),
        )
        assertNull(
            "没有 Key 时必须回退本地",
            MemoryEmbeddingResolver.remoteTarget(
                settings(provider = ProviderSetting.OpenAI(models = listOf(model))),
            ),
        )
    }

    @Test
    fun `provider embedding returns the first vector`() = runBlocking {
        val fake = FakeProvider(
            result = EmbeddingGenerationResult(
                model = "text-embedding-3-small",
                embeddings = listOf(listOf(0.1f, 0.2f, 0.3f)),
            ),
        )
        val provider = ProviderEmbeddingProvider(fake, setting, model)
        val vector = provider.embed("记忆召回")
        assertEquals(3, vector?.size)
        assertEquals(0.2f, vector!![1], 0.0001f)
        assertEquals(1, fake.calls)
    }

    @Test
    fun `provider failure falls back to null instead of throwing`() = runBlocking {
        val failing = ProviderEmbeddingProvider(FakeProvider(error = IllegalStateException("401")), setting, model)
        assertNull(failing.embed("记忆召回"))
        val empty = ProviderEmbeddingProvider(FakeProvider(result = EmbeddingGenerationResult("m", emptyList())), setting, model)
        assertNull(empty.embed("记忆召回"))
        val nan = ProviderEmbeddingProvider(
            FakeProvider(result = EmbeddingGenerationResult("m", listOf(listOf(Float.NaN)))),
            setting,
            model,
        )
        assertNull(nan.embed("记忆召回"))
        assertNull("空白输入不发起请求", failing.embed("   "))
    }

    @Test
    fun `blank input never reaches the provider`() = runBlocking {
        val fake = FakeProvider(result = EmbeddingGenerationResult("m", listOf(listOf(1f))))
        ProviderEmbeddingProvider(fake, setting, model).embed(" ")
        assertEquals(0, fake.calls)
    }
}
