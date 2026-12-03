package me.rerere.rikkahub.ui.pages.setting.components

import kotlinx.serialization.SerializationException
import me.rerere.ai.util.HttpException
import me.rerere.ai.util.HttpFailureException
import me.rerere.common.util.formatExceptionForLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ProviderConnectionFailureTest {
    @Test
    fun `DNS timeout and certificate failures point to the network`() {
        for (error in listOf(UnknownHostException(), SocketTimeoutException(), SSLHandshakeException("untrusted"))) {
            assertEquals(ConnectionFailure(ConnectionFailureKind.Network), classifyConnectionFailure(Exception(error)))
        }
    }

    @Test
    fun `HTTP authorization outranks the IOException used to wrap a streaming failure`() {
        val streaming = HttpFailureException(ProtocolException("raw server payload"), 401)
        val legacy = Exception("Failed to get response: 403 raw server payload")
        assertEquals(ConnectionFailure(ConnectionFailureKind.Authentication, 401), classifyConnectionFailure(streaming))
        assertEquals(ConnectionFailure(ConnectionFailureKind.Authentication, 403), classifyConnectionFailure(legacy))
    }

    @Test
    fun `an explicit model error is distinct from a missing protocol endpoint`() {
        val openAi = Exception("""Failed to get response: 404 {"error":{"code":"model_not_found"}}""")
        val google = HttpException("models/gemini-fixture is not found for API version v1beta", statusCode = 404)
        val endpoint = Exception("Failed to get response: 404 Endpoint not found")
        assertEquals(ConnectionFailure(ConnectionFailureKind.Model, 404), classifyConnectionFailure(openAi))
        assertEquals(ConnectionFailure(ConnectionFailureKind.Model, 404), classifyConnectionFailure(google))
        assertEquals(ConnectionFailure(ConnectionFailureKind.Protocol, 404), classifyConnectionFailure(endpoint))
    }

    @Test
    fun `malformed responses and empty probe replies are not network results`() {
        val malformed = SerializationException("Cannot parse response")
        val empty = EmptyConnectionProbeReply()
        val brokenProtocol = ProtocolException("malformed HTTP framing")
        val invalidUrl = IllegalArgumentException("Expected URL scheme 'http' or 'https'")
        for (error in listOf(malformed, empty, brokenProtocol, invalidUrl)) {
            assertEquals(ConnectionFailure(ConnectionFailureKind.Protocol), classifyConnectionFailure(error))
        }
    }

    @Test
    fun `rate limits and server failures are distinct from authentication and network`() {
        val rateLimited = Exception("Failed to get response: 429 retry later")
        val noEntitlement = HttpException("entitlement fixture", retryable = false)
        val server = HttpFailureException(ProtocolException("server error"), 503)
        assertEquals(ConnectionFailure(ConnectionFailureKind.RateLimit, 429), classifyConnectionFailure(rateLimited))
        assertEquals(ConnectionFailure(ConnectionFailureKind.RateLimit), classifyConnectionFailure(noEntitlement))
        assertEquals(ConnectionFailure(ConnectionFailureKind.Server, 503), classifyConnectionFailure(server))
    }

    @Test
    fun `selected UI metadata and safe diagnostics never contain exception payloads`() {
        val secretQuery = "https://api.example.invalid/?apiKey=rm-fixture-private"
        val secretResponse = "PRIVATE-RESPONSE-FIXTURE"
        val exception = Exception("Unexpected error from $secretQuery with $secretResponse and number 401")
        val displayMetadata = classifyConnectionFailure(exception).toString()
        val details = formatExceptionForLog("provider.test", exception)
        assertEquals(ConnectionFailure(ConnectionFailureKind.Unknown), classifyConnectionFailure(exception))
        assertFalse((displayMetadata + details).contains(secretQuery))
        assertFalse((displayMetadata + details).contains(secretResponse))
    }
}
