package me.rerere.rikkahub.ui.pages.setting.components

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.registry.ModelRegistry

internal enum class ModelDraftOverride {
    DisplayName, InputModalities, OutputModalities, Abilities,
}

/**
 * Account adapters already turn provider catalog capabilities into models, including explicit
 * decisions such as a Grok model without selectable reasoning. Name guesses must not replace them.
 * API-key catalogs currently supply IDs/types, so the registry can fill their capability defaults.
 */
internal fun Model.withListedCapabilityDefaults(listHasCapabilityMetadata: Boolean): Model {
    if (listHasCapabilityMetadata) return this
    return copy(
        inputModalities = ModelRegistry.MODEL_INPUT_MODALITIES.getData(modelId),
        outputModalities = ModelRegistry.MODEL_OUTPUT_MODALITIES.getData(modelId),
        abilities = ModelRegistry.MODEL_ABILITIES.getData(modelId),
    )
}

/** Existing selected models may contain explicit user overrides; a remote refresh is preview only. */
internal fun Model.previewCapabilities(saved: Model?, listHasCapabilityMetadata: Boolean): Model =
    saved ?: withListedCapabilityDefaults(listHasCapabilityMetadata)

/** The selected rows belong to one connection; check it again when saving against current settings. */
internal fun ProviderSetting.withImportedCatalogSelection(
    catalogSource: ProviderSetting,
    selected: List<Model>,
): ProviderSetting {
    if (copyProvider(models = emptyList()) != catalogSource) return this

    val existingIds = models.mapTo(hashSetOf()) { it.modelId }
    val additions = selected
        .filter { existingIds.add(it.modelId) }
        .map { it.withListedCapabilityDefaults(catalogSource is ProviderSetting.Account) }
    return if (additions.isEmpty()) this else copyProvider(models = models + additions)
}

/** Re-detect only untouched fields in the Add Model draft. Explicit empty/default values count as overrides. */
internal fun Model.withEditedDraftModelId(id: String, overrides: Set<ModelDraftOverride>): Model {
    val updated = copy(modelId = id).withListedCapabilityDefaults(listHasCapabilityMetadata = false)
    return updated.copy(
        displayName = if (ModelDraftOverride.DisplayName in overrides) displayName else id,
        inputModalities = if (ModelDraftOverride.InputModalities in overrides) inputModalities else updated.inputModalities,
        outputModalities = if (ModelDraftOverride.OutputModalities in overrides) outputModalities else updated.outputModalities,
        abilities = if (ModelDraftOverride.Abilities in overrides) abilities else updated.abilities,
    )
}
