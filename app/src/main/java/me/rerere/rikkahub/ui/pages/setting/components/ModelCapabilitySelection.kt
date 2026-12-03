package me.rerere.rikkahub.ui.pages.setting.components

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.registry.ModelProviderKind
import me.rerere.ai.registry.ModelRegistry
import me.rerere.ai.registry.inferModelCapabilities

internal enum class ModelDraftOverride {
    DisplayName, InputModalities, OutputModalities, Abilities,
}

/**
 * Account adapters already turn provider catalog capabilities into models, including explicit
 * decisions such as a Grok model without selectable reasoning. Name guesses must not replace them.
 * API-key catalogs currently supply IDs/types, so the registry can fill their capability defaults.
 */
internal fun Model.withListedCapabilityDefaults(
    listHasCapabilityMetadata: Boolean,
    providerType: ProviderSetting? = null,
): Model {
    if (listHasCapabilityMetadata) return this
    val inferred = inferModelCapabilities(
        modelId = modelId,
        providerType = ModelProviderKind.of(providerType),
    )
    return copy(
        inputModalities = inferred.inputModalities,
        outputModalities = ModelRegistry.MODEL_OUTPUT_MODALITIES.getData(modelId),
        abilities = inferred.abilities,
    )
}

/** Existing selected models may contain explicit user overrides; a remote refresh is preview only. */
internal fun Model.previewCapabilities(
    saved: Model?,
    listHasCapabilityMetadata: Boolean,
    providerType: ProviderSetting? = null,
): Model = saved ?: withListedCapabilityDefaults(listHasCapabilityMetadata, providerType)

/** The selected rows belong to one connection; check it again when saving against current settings. */
internal fun ProviderSetting.withImportedCatalogSelection(
    catalogSource: ProviderSetting,
    selected: List<Model>,
): ProviderSetting {
    if (copyProvider(models = emptyList()) != catalogSource) return this

    val existingIds = models.mapTo(hashSetOf()) { it.modelId }
    val additions = selected
        .filter { existingIds.add(it.modelId) }
        .map { it.withListedCapabilityDefaults(catalogSource is ProviderSetting.Account, catalogSource) }
    return if (additions.isEmpty()) this else copyProvider(models = models + additions)
}

/** Re-detect only untouched fields in the Add Model draft. Explicit empty/default values count as overrides. */
internal fun Model.withEditedDraftModelId(
    id: String,
    overrides: Set<ModelDraftOverride>,
    providerType: ProviderSetting? = null,
): Model {
    val updated = copy(modelId = id)
        .withListedCapabilityDefaults(listHasCapabilityMetadata = false, providerType = providerType)
    return updated.copy(
        displayName = if (ModelDraftOverride.DisplayName in overrides) displayName else id,
        inputModalities = if (ModelDraftOverride.InputModalities in overrides) inputModalities else updated.inputModalities,
        outputModalities = if (ModelDraftOverride.OutputModalities in overrides) outputModalities else updated.outputModalities,
        abilities = if (ModelDraftOverride.Abilities in overrides) abilities else updated.abilities,
    )
}
