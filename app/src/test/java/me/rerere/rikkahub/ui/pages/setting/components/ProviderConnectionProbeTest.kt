package me.rerere.rikkahub.ui.pages.setting.components

import kotlinx.coroutines.runBlocking
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.common.util.formatExceptionForLog
import me.rerere.common.util.runCatchingCancellable
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.UnknownHostException

class ProviderConnectionProbeTest {
    private val fixture = ProviderSetting.OpenAI(
        baseUrl = "https://probe.example.invalid/v1",
        apiKey = "SYNTHETIC-CREDENTIAL",
    )
    private val model = Model(modelId = "synthetic-model")

    private suspend fun probeFailure(
        expected: ConnectionFailure,
        answer: (Interceptor.Chain) -> Response,
    ) {
        var attempts = 0
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .addInterceptor { chain ->
                attempts++
                assertEquals("/v1/chat/completions", chain.request().url.encodedPath)
                answer(chain) // Never delegate to a real connection.
            }
            .build()
        val result = runCatchingCancellable {
            probeNonStreamingConnection(OpenAIProvider(client), fixture, model)
        }
        val failure = requireNotNull(result.exceptionOrNull())
        assertEquals(1, attempts)
        val display = classifyConnectionFailure(failure)
        // 环境差异排查：分类不符时把真实异常文本带出来，否则只能看到 kind 不同。
        assertEquals("probe failure: ${failure.message}", expected, display)
        val diagnostics = formatExceptionForLog("provider.test", failure)
        assertFalse((display.toString() + diagnostics).contains("SYNTHETIC-PRIVATE-RESPONSE"))
        assertFalse((display.toString() + diagnostics).contains("SYNTHETIC-CREDENTIAL"))
    }

    @Test fun actualProbeSeparatesAuthenticationAndOffline() = runBlocking {
        probeFailure(ConnectionFailure(ConnectionFailureKind.Authentication, 401)) { chain ->
            response(chain, 401, """{"error":{"message":"SYNTHETIC-PRIVATE-RESPONSE"}}""")
        }
        probeFailure(ConnectionFailure(ConnectionFailureKind.Network)) {
            throw UnknownHostException("SYNTHETIC-PRIVATE-RESPONSE")
        }
    }

    @Test fun actualProbeSeparatesUnknownModelEndpointAndMalformedResponse() = runBlocking {
        probeFailure(ConnectionFailure(ConnectionFailureKind.Model, 404)) { chain ->
            response(chain, 404, """{"error":{"code":"model_not_found","message":"SYNTHETIC-PRIVATE-RESPONSE"}}""")
        }
        probeFailure(ConnectionFailure(ConnectionFailureKind.Protocol, 404)) { chain ->
            response(chain, 404, "SYNTHETIC-PRIVATE-RESPONSE: endpoint not found")
        }
        probeFailure(ConnectionFailure(ConnectionFailureKind.Protocol)) { chain ->
            response(chain, 200, """{"error":"SYNTHETIC-PRIVATE-RESPONSE",""")
        }
    }

    @Test fun timeoutStatusOutranksModelTextInActualProbe() = runBlocking {
        probeFailure(ConnectionFailure(ConnectionFailureKind.Network, 408)) { chain ->
            response(chain, 408, """{"error":{"message":"SYNTHETIC-PRIVATE-RESPONSE: model not found"}}""")
        }
    }

    private fun response(chain: Interceptor.Chain, status: Int, body: String): Response =
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(status).message("synthetic").body(body.toResponseBody()).build()
}
