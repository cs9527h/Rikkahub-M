package me.rerere.rikkahub.data.sync.importer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CherryStudioProviderImporterTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun repeatedArchiveProvidersKeepTheUnionOfDistinctModels() {
        fun provider(name: String, mode: String, vararg models: String) = buildJsonObject {
            put("name", name)
            put("type", mode)
            put("apiHost", "https://example.invalid")
            put("apiKey", "SYNTHETIC-ONLY")
            put("models", JsonArray(models.map { id -> buildJsonObject { put("id", id) } }))
        }
        val llm = buildJsonObject {
            put("providers", JsonArray(listOf(
                provider("First", "openai", "a", "a"),
                provider("Duplicate", "openai", "a", "b"),
                provider("Responses", "openai-response", "c"),
            )))
        }
        val persisted = buildJsonObject { put("llm", llm.toString()) }
        val json = buildJsonObject {
            put("localStorage", buildJsonObject { put("persist:cherry-studio", persisted.toString()) })
        }
        val file = temporary.newFile("synthetic.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(json.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        val imported = CherryStudioProviderImporter.importProviders(file)
        assertEquals(listOf("First", "Responses"), imported.map { it.name })
        assertEquals(listOf("a", "b"), imported[0].models.map { it.modelId })
        assertEquals(listOf("c"), imported[1].models.map { it.modelId })
        assertTrue((imported[1] as ProviderSetting.OpenAI).useResponseApi)
    }

    @Test fun repeatConfirmationUsesCurrentSettingsWithoutOverwritingExistingProfile() {
        val existing = ProviderSetting.OpenAI(
            name = "Existing",
            baseUrl = "https://example.invalid/v1/",
            apiKey = "LOCAL-SYNTHETIC",
            models = listOf(Model(modelId = "existing")),
        )
        val same = ProviderSetting.OpenAI(
            name = "Incoming",
            baseUrl = "https://example.invalid/v1",
            apiKey = "LOCAL-SYNTHETIC",
            models = listOf(Model(modelId = "different")),
        )
        val differentMode = same.copy(useResponseApi = true)
        val differentCredential = same.copy(apiKey = "ANOTHER-SYNTHETIC")
        val selected = listOf(same, same.copy(), differentMode, differentCredential)
        val additions = CherryStudioProviderImporter.newProviders(listOf(existing), selected)
        assertEquals(2, additions.size)
        assertSame(differentMode, additions[0])
        assertSame(differentCredential, additions[1])
        assertTrue(CherryStudioProviderImporter.newProviders(listOf(existing) + additions, selected).isEmpty())
        assertEquals(listOf("existing"), existing.models.map { it.modelId })
    }
}
