package me.rerere.ai.registry

import kotlinx.serialization.json.Json
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCapabilitiesTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    // ---- Google ----

    @Test
    fun `gemini flash is multimodal chat model`() {
        val caps = inferModelCapabilities("gemini-2.5-flash", ModelProviderKind.GOOGLE)
        assertTrue(caps.canVision)
        assertTrue(caps.canTool)
        assertTrue(caps.canReasoning)
        assertTrue(caps.canAudio)
        assertTrue(caps.canVideo)
    }

    @Test
    fun `legacy gemini id is still vision without registry entry`() {
        val caps = inferModelCapabilities("gemini-1.5-pro", ModelProviderKind.GOOGLE)
        assertTrue(caps.canVision)
        assertTrue(caps.canAudio)
        assertTrue(caps.canVideo)
    }

    @Test
    fun `gemini without google provider keeps audio and video conservative`() {
        val caps = inferModelCapabilities("gemini-1.5-pro", ModelProviderKind.OTHER)
        assertTrue(caps.canVision)
        assertFalse(caps.canAudio)
        assertFalse(caps.canVideo)
    }

    // ---- OpenAI ----

    @Test
    fun `gpt-4o is vision and tool but not reasoning`() {
        val caps = inferModelCapabilities("gpt-4o", ModelProviderKind.OPENAI)
        assertTrue(caps.canVision)
        assertTrue(caps.canTool)
        assertFalse(caps.canReasoning)
        assertFalse(caps.canAudio)
    }

    @Test
    fun `o3 mini is reasoning model`() {
        val caps = inferModelCapabilities("o3-mini", ModelProviderKind.OPENAI)
        assertTrue(caps.canReasoning)
        assertTrue(caps.canTool)
        assertTrue(caps.canVision)
    }

    @Test
    fun `audio preview model is detected as audio input`() {
        val caps = inferModelCapabilities("gpt-4o-audio-preview", ModelProviderKind.OPENAI)
        assertTrue(caps.canAudio)
        assertTrue(caps.canVision)
    }

    // ---- Anthropic ----

    @Test
    fun `claude sonnet 45 is vision tool reasoning`() {
        val caps = inferModelCapabilities("claude-sonnet-4.5", ModelProviderKind.ANTHROPIC)
        assertTrue(caps.canVision)
        assertTrue(caps.canTool)
        assertTrue(caps.canReasoning)
    }

    @Test
    fun `claude 3 falls back to keyword vision`() {
        val caps = inferModelCapabilities("claude-3-opus-20240229", ModelProviderKind.ANTHROPIC)
        assertTrue(caps.canVision)
        assertFalse(caps.canTool)
    }

    @Test
    fun `claude text only override is not blocked by keywords`() {
        val caps = inferModelCapabilities(
            "claude-3-opus",
            ModelProviderKind.ANTHROPIC,
            metadata = ModelCapabilities.NONE,
        )
        assertFalse(caps.canVision)
    }

    // ---- DeepSeek ----

    @Test
    fun `deepseek chat has tools but no vision`() {
        val caps = inferModelCapabilities("deepseek-chat", ModelProviderKind.DEEPSEEK)
        assertTrue(caps.canTool)
        assertFalse(caps.canVision)
        assertFalse(caps.canReasoning)
    }

    @Test
    fun `deepseek reasoner can reason`() {
        val caps = inferModelCapabilities("deepseek-reasoner", ModelProviderKind.DEEPSEEK)
        assertTrue(caps.canReasoning)
        assertTrue(caps.canTool)
    }

    @Test
    fun `deepseek vision experiment is vision`() {
        val caps = inferModelCapabilities("deepseek-v4-flash-vision-exp", ModelProviderKind.DEEPSEEK)
        assertTrue(caps.canVision)
        assertTrue(caps.canReasoning)
    }

    // ---- Qwen ----

    @Test
    fun `qwen vl is vision`() {
        val caps = inferModelCapabilities("qwen3-vl-8b-instruct", ModelProviderKind.QWEN)
        assertTrue(caps.canVision)
        assertTrue(caps.canTool)
    }

    @Test
    fun `qwen text model has no vision`() {
        val caps = inferModelCapabilities("qwen3-8b", ModelProviderKind.QWEN)
        assertFalse(caps.canVision)
        assertTrue(caps.canTool)
        assertTrue(caps.canReasoning)
    }

    @Test
    fun `qwen audio model is detected as audio input`() {
        val caps = inferModelCapabilities("qwen3-omni-flash", ModelProviderKind.QWEN)
        assertTrue(caps.canAudio)
        assertTrue(caps.canVision)
    }

    // ---- fallback ----

    @Test
    fun `unknown model supports nothing`() {
        assertEquals(ModelCapabilities.NONE, inferModelCapabilities("acme-unknown-9000"))
        assertEquals(ModelCapabilities.NONE, inferModelCapabilities(""))
        assertEquals(ModelCapabilities.NONE, inferModelCapabilities("   "))
    }

    @Test
    fun `explicit metadata wins over inference`() {
        val metadata = ModelCapabilities(canVision = false, canTool = true)
        assertEquals(metadata, inferModelCapabilities("gpt-4o", ModelProviderKind.OPENAI, metadata))
    }

    // ---- model bridge ----

    @Test
    fun `saved capabilities beat inference`() {
        val overridden = Model(
            modelId = "claude-3-opus",
            inputModalities = listOf(Modality.TEXT, Modality.AUDIO),
            abilities = emptyList(),
        )
        val caps = overridden.resolvedCapabilities(ModelProviderKind.ANTHROPIC)
        assertTrue(caps.canAudio)
        // 推断会给出 vision，用户手动关掉后必须以用户为准
        assertFalse(caps.canVision)
    }

    @Test
    fun `legacy model without capability fields is inferred`() {
        val legacy = Model(modelId = "gpt-4o")
        assertEquals(listOf(Modality.TEXT), legacy.inputModalities)
        val caps = legacy.resolvedCapabilities(ModelProviderKind.OPENAI)
        assertTrue(caps.canVision)
        assertTrue(caps.canTool)
    }

    @Test
    fun `with capabilities rewrites only modality and ability fields`() {
        val model = Model(modelId = "custom", displayName = "Custom", contextLength = 4096)
        val updated = model.withCapabilities(
            ModelCapabilities(canVision = true, canTool = true, canAudio = true, canVideo = true)
        )
        assertEquals(model.modelId, updated.modelId)
        assertEquals(model.displayName, updated.displayName)
        assertEquals(4096, updated.contextLength)
        assertEquals(listOf(Modality.TEXT, Modality.IMAGE, Modality.AUDIO, Modality.VIDEO), updated.inputModalities)
        assertEquals(listOf(ModelAbility.TOOL), updated.abilities)
    }

    @Test
    fun `capabilities round trip through settings json`() {
        val model = Model(
            modelId = "gemini-2.5-flash",
            inputModalities = listOf(Modality.TEXT, Modality.IMAGE, Modality.AUDIO, Modality.VIDEO),
            abilities = listOf(ModelAbility.TOOL, ModelAbility.REASONING),
        )
        val decoded = json.decodeFromString(Model.serializer(), json.encodeToString(Model.serializer(), model))
        assertEquals(model, decoded)
        assertTrue(ModelCapabilities.from(decoded).canVideo)
    }

    @Test
    fun `legacy json without new modalities still decodes`() {
        val decoded = json.decodeFromString(
            Model.serializer(),
            """{"modelId":"legacy-model","displayName":"Legacy"}""",
        )
        assertEquals(listOf(Modality.TEXT), decoded.inputModalities)
        assertEquals(emptyList<ModelAbility>(), decoded.abilities)
        assertNotEquals(Modality.AUDIO, decoded.inputModalities.first())
    }
}
