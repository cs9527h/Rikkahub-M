package me.rerere.rikkahub.ui.pages.backup

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.datastore.findModelById
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatboxProviderAdditionsTest {
    @Test fun repeatedImportDoesNotReplaceEditedProfileOrRebindRemovedModel() {
        val installedModel = Model(modelId = "existing")
        val removedModel = Model(modelId = "removed")
        val existing = ProviderSetting.OpenAI(
            name = "Locally edited profile",
            apiKey = "LOCAL-SYNTHETIC",
            baseUrl = "https://local.example.invalid",
            models = listOf(installedModel),
        )
        val archived = existing.copy(
            name = "Older backup profile",
            apiKey = "OLD-SYNTHETIC",
            baseUrl = "https://archive.example.invalid",
            models = listOf(installedModel.copy(displayName = "Old name"), removedModel),
        )
        val additions = chatboxProviderAdditions(listOf(existing), listOf(archived))
        assertTrue(additions.isEmpty())
        val resolved = listOf(existing) + additions
        assertSame(existing, resolved.single())
        assertSame(installedModel, resolved.findModelById(installedModel.id))
        assertNull(resolved.findModelById(removedModel.id))
    }

    @Test fun freshProfilesAppendOnceWhileModelIdCollisionsCannotShadowExistingSelections() {
        val model = Model(modelId = "synthetic-model")
        val existing = ProviderSetting.OpenAI(models = listOf(model))
        val collision = existing.copy(id = Uuid.random(), models = listOf(model.copy(displayName = "Wrong profile")))
        val fresh = ProviderSetting.OpenAI(models = listOf(Model(modelId = "another-model")))
        val installed = listOf(existing)
        val additions = chatboxProviderAdditions(installed, listOf(collision, fresh, fresh.copy()))

        assertEquals(listOf(fresh), additions)
        assertSame(model, (installed + additions).findModelById(model.id))
        assertTrue(chatboxProviderAdditions(installed + additions, listOf(fresh, collision)).isEmpty())
    }
}
