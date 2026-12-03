package me.rerere.rikkahub.ui.pages.setting.components

import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelPricing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCapabilitySelectionTest {
    @Test
    fun `account catalog's explicit no reasoning is not replaced by name detection`() {
        val reported = Model(
            modelId = "grok-4-rm024-fixture",
            displayName = "Fixture",
            inputModalities = listOf(Modality.TEXT),
            abilities = listOf(ModelAbility.TOOL),
            contextLength = 16_384,
        )
        val account = reported.withListedCapabilityDefaults(listHasCapabilityMetadata = true)
        val guessed = reported.withListedCapabilityDefaults(listHasCapabilityMetadata = false)

        assertSame(reported, account)
        assertFalse(ModelAbility.REASONING in account.abilities)
        assertTrue(ModelAbility.REASONING in guessed.abilities)
        assertEquals(16_384, guessed.contextLength)
    }

    @Test
    fun `model picker previews the saved profile including manual empty capabilities`() {
        val remote = Model(modelId = "gpt-5.6-rm024-fixture", abilities = listOf(ModelAbility.TOOL))
        val saved = Model(
            modelId = remote.modelId,
            displayName = "Manual",
            inputModalities = listOf(Modality.TEXT),
            abilities = emptyList(),
        )
        assertSame(saved, remote.previewCapabilities(saved, listHasCapabilityMetadata = true))
        assertSame(saved, remote.previewCapabilities(saved, listHasCapabilityMetadata = false))
        assertSame(remote, remote.previewCapabilities(null, listHasCapabilityMetadata = true))
        assertTrue(ModelAbility.REASONING in remote.previewCapabilities(null, listHasCapabilityMetadata = false).abilities)
    }

    @Test
    fun `editing draft model id preserves explicit choices and unrelated settings`() {
        val draft = Model(
            modelId = "original",
            displayName = "My Alias",
            inputModalities = listOf(Modality.TEXT),
            outputModalities = listOf(Modality.IMAGE),
            abilities = emptyList(),
            contextLength = 6_144,
            pricing = ModelPricing(inputPerMillion = 1.25),
            tools = setOf(BuiltInTools.Search),
        )
        val nextId = "gpt-5.6-rm024-fixture"
        val edited = draft.withEditedDraftModelId(nextId, ModelDraftOverride.entries.toSet())
        assertEquals(draft.copy(modelId = nextId), edited)
    }

    @Test
    fun `new ID still detects untouched fields independently of a manual modality override`() {
        val draft = Model(inputModalities = listOf(Modality.TEXT), contextLength = 12_345)
        val detected = draft.withEditedDraftModelId(
            "gpt-5.6-rm024-fixture",
            setOf(ModelDraftOverride.InputModalities),
        )
        assertEquals(detected.modelId, detected.displayName)
        assertEquals(listOf(Modality.TEXT), detected.inputModalities)
        assertTrue(ModelAbility.REASONING in detected.abilities)
        assertEquals(12_345, detected.contextLength)

        val untouched = draft.withEditedDraftModelId("gpt-5.6-rm024-fixture", emptySet())
        assertTrue(Modality.IMAGE in untouched.inputModalities)
    }
}
