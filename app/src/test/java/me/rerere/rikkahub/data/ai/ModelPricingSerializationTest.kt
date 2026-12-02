package me.rerere.rikkahub.data.ai

import kotlinx.serialization.json.Json
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelPricing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelPricingSerializationTest {

    @Test
    fun `models saved before pricing existed still decode`() {
        val model = Json.decodeFromString<Model>("""{"modelId":"gpt-x","displayName":"GPT X"}""")
        assertNull(model.pricing)
    }

    @Test
    fun `pricing and currency survive a round trip`() {
        val original = Model(
            modelId = "deepseek-chat",
            pricing = ModelPricing(
                inputPerMillion = 2.0,
                outputPerMillion = 8.0,
                cacheReadPerMillion = 0.5,
                currency = Currency.CNY,
            ),
        )
        val decoded = Json.decodeFromString<Model>(Json.encodeToString(Model.serializer(), original))
        assertEquals(2.0, decoded.pricing!!.inputPerMillion, 0.0)
        assertEquals(8.0, decoded.pricing!!.outputPerMillion, 0.0)
        assertEquals(0.5, decoded.pricing!!.cacheReadPerMillion, 0.0)
        assertEquals(Currency.CNY, decoded.pricing!!.currency)
    }
}
