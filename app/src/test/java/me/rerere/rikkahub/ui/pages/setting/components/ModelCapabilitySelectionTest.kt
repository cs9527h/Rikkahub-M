package me.rerere.rikkahub.ui.pages.setting.components

import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelPricing
import me.rerere.ai.provider.OAuthCredential
import me.rerere.ai.provider.ProviderSetting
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
    fun `catalog import keeps edited models and adds each selected model ID once`() {
        val source = ProviderSetting.OpenAI(baseUrl = "https://api.example.com/v1")
        val saved = Model(modelId = "configured", displayName = "My model", pricing = ModelPricing(inputPerMillion = 2.5))
        val current = source.copy(models = listOf(saved))
        val candidate = Model(modelId = "gpt-5.6-rm023-fixture", displayName = "Catalog model")

        val result = current.withImportedCatalogSelection(
            source,
            listOf(Model(modelId = saved.modelId), candidate, candidate.copy(displayName = "Duplicate row")),
        )

        assertSame(saved, result.models.first())
        assertEquals(listOf(saved.modelId, candidate.modelId), result.models.map { it.modelId })
        assertEquals(candidate.displayName, result.models.last().displayName)
        assertTrue(ModelAbility.REASONING in result.models.last().abilities)
        assertSame(result, result.withImportedCatalogSelection(source, listOf(candidate)))
    }

    @Test
    fun `catalog import ignores a stale endpoint and a stale signed-in account`() {
        val source = ProviderSetting.OpenAI(baseUrl = "https://api.example.com/v1")
        val changedEndpoint = source.copy(baseUrl = "https://other.example.com/v1")
        val model = Model(modelId = "catalog-model")
        assertSame(changedEndpoint, changedEndpoint.withImportedCatalogSelection(source, listOf(model)))

        val signedIn = ProviderSetting.Grok(credential = OAuthCredential(accessToken = "synthetic", accountId = "first"))
        val changedAccount = signedIn.copy(credential = OAuthCredential(accessToken = "synthetic", accountId = "second"))
        assertSame(changedAccount, changedAccount.withImportedCatalogSelection(signedIn, listOf(model)))
        assertSame(model, signedIn.withImportedCatalogSelection(signedIn, listOf(model)).models.single())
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

    @Test
    fun `listed defaults detect audio and video by id and provider`() {
        val gemini = Model(modelId = "gemini-2.5-flash")
            .withListedCapabilityDefaults(
                listHasCapabilityMetadata = false,
                providerType = ProviderSetting.Google(),
            )
        assertTrue(Modality.IMAGE in gemini.inputModalities)
        assertTrue(Modality.AUDIO in gemini.inputModalities)
        assertTrue(Modality.VIDEO in gemini.inputModalities)
        assertTrue(ModelAbility.REASONING in gemini.abilities)

        val audio = Model(modelId = "gpt-4o-audio-preview")
            .withListedCapabilityDefaults(listHasCapabilityMetadata = false)
        assertTrue(Modality.IMAGE in audio.inputModalities)
        assertTrue(Modality.AUDIO in audio.inputModalities)
    }

    @Test
    fun `unknown model id falls back to text only without abilities`() {
        val unknown = Model(modelId = "acme-unknown-9000")
            .withListedCapabilityDefaults(listHasCapabilityMetadata = false)
        assertEquals(listOf(Modality.TEXT), unknown.inputModalities)
        assertEquals(emptyList<ModelAbility>(), unknown.abilities)
    }

    @Test
    fun `manual modalities are not replaced when the draft id changes`() {
        val draft = Model(modelId = "original", inputModalities = listOf(Modality.TEXT), abilities = emptyList())
        val edited = draft.withEditedDraftModelId(
            id = "gemini-2.5-flash",
            overrides = setOf(ModelDraftOverride.InputModalities, ModelDraftOverride.Abilities),
            providerType = ProviderSetting.Google(),
        )
        assertEquals(listOf(Modality.TEXT), edited.inputModalities)
        assertEquals(emptyList<ModelAbility>(), edited.abilities)
    }
}
