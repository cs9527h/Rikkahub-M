package me.rerere.telemetry

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.UUID

class TelemetryTestSupport {
    companion object {
        fun keyPair(): KeyPair =
            KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

        fun pem(publicKey: java.security.PublicKey): String =
            "-----BEGIN PUBLIC KEY-----\n" +
                Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(publicKey.encoded) +
                "\n-----END PUBLIC KEY-----\n"

        fun sign(privateKey: java.security.PrivateKey, raw: String): String =
            Base64.getEncoder().encodeToString(
                Signature.getInstance("SHA256withRSA").run {
                    initSign(privateKey)
                    update(raw.toByteArray(Charsets.UTF_8))
                    sign()
                },
            )

        fun configJson(
            version: Int,
            issuedAt: Long,
            expiresAt: Long,
            enabled: Boolean = true,
            primary: String = "https://telemetry.example.com",
            backup: String? = null,
        ): String = buildString {
            append("{")
            append("\"version\":").append(version).append(",")
            append("\"issued_at\":").append(issuedAt).append(",")
            append("\"expires_at\":").append(expiresAt).append(",")
            append("\"enabled\":").append(enabled).append(",")
            append("\"primary\":\"").append(primary).append("\",")
            if (backup == null) append("\"backup\":null") else append("\"backup\":\"").append(backup).append("\"")
            append("}")
        }

        fun uuid(): String = UUID.randomUUID().toString()
    }
}

class FakeTransport(
    private val handler: (url: String, body: String?) -> HttpReply = { _, _ -> HttpReply(204) },
) : TelemetryTransport {
    val requests = mutableListOf<Pair<String, String?>>()

    override suspend fun post(url: String, body: String): HttpReply {
        requests += url to body
        return handler(url, body)
    }

    override suspend fun get(url: String): HttpReply {
        requests += url to null
        return handler(url, null)
    }
}

class TelemetryConfigTest {
    private val now = 1_795_000_000L
    private val pair = TelemetryTestSupport.keyPair()
    private val pub = TelemetryTestSupport.pem(pair.public)

    private fun parse(
        raw: String,
        signature: String?,
        minVersion: Int = 0,
        nowSeconds: Long = now,
        publicKey: String = pub,
    ) = TelemetryConfigParser.parse(raw, signature, publicKey, nowSeconds, minVersion)

    @Test
    fun `accepts correctly signed config`() {
        val raw = TelemetryTestSupport.configJson(1, now - 60, now + 3600)
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw))
        assertTrue(decision is ConfigDecision.Accepted)
        assertEquals(listOf("https://telemetry.example.com"), (decision as ConfigDecision.Accepted).config.endpoints())
    }

    @Test
    fun `rejects body edited after signing`() {
        val raw = TelemetryTestSupport.configJson(1, now - 60, now + 3600)
        val signature = TelemetryTestSupport.sign(pair.private, raw)
        val tampered = raw.replace("\"enabled\":true", "\"enabled\":false")
        assertEquals(ConfigDecision.Reason.BAD_SIGNATURE, (parse(tampered, signature) as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects wrong key`() {
        val raw = TelemetryTestSupport.configJson(1, now - 60, now + 3600)
        val foreign = TelemetryTestSupport.keyPair()
        val decision = parse(raw, TelemetryTestSupport.sign(foreign.private, raw))
        assertEquals(ConfigDecision.Reason.BAD_SIGNATURE, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects version rollback`() {
        val raw = TelemetryTestSupport.configJson(3, now - 60, now + 3600)
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw), minVersion = 3)
        assertEquals(ConfigDecision.Reason.STALE_VERSION, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects expired config`() {
        val raw = TelemetryTestSupport.configJson(4, now - 7200, now - 60)
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw))
        assertEquals(ConfigDecision.Reason.EXPIRED, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects validity longer than a day`() {
        val raw = TelemetryTestSupport.configJson(5, now - 60, now + 90_000)
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw))
        assertEquals(ConfigDecision.Reason.BAD_WINDOW, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects not yet valid config`() {
        val raw = TelemetryTestSupport.configJson(6, now + 600, now + 3600)
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw))
        assertEquals(ConfigDecision.Reason.NOT_YET_VALID, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects when no public key is configured`() {
        val raw = TelemetryTestSupport.configJson(1, now - 60, now + 3600)
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw), publicKey = "")
        assertEquals(ConfigDecision.Reason.MISSING_PUBLIC_KEY, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects plain http endpoint`() {
        val raw = TelemetryTestSupport.configJson(1, now - 60, now + 3600, primary = "http://telemetry.example.com")
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw))
        assertEquals(ConfigDecision.Reason.BAD_ENDPOINT, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects non standard port`() {
        val raw = TelemetryTestSupport.configJson(1, now - 60, now + 3600, primary = "https://telemetry.example.com:8443")
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw))
        assertEquals(ConfigDecision.Reason.BAD_ENDPOINT, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `rejects malformed json that still has a valid signature`() {
        val raw = "{\"version\":1,"
        val decision = parse(raw, TelemetryTestSupport.sign(pair.private, raw))
        assertEquals(ConfigDecision.Reason.MALFORMED, (decision as ConfigDecision.Rejected).reason)
    }

    @Test
    fun `endpoint rules`() {
        assertTrue(TelemetryConfigParser.isAcceptableEndpoint("https://telemetry.example.com"))
        assertTrue(TelemetryConfigParser.isAcceptableEndpoint("https://telemetry.example.com:443/v1"))
        assertTrue(TelemetryConfigParser.isAcceptableEndpoint("https://1.2.3.4"))
        assertFalse(TelemetryConfigParser.isAcceptableEndpoint("http://telemetry.example.com"))
        assertFalse(TelemetryConfigParser.isAcceptableEndpoint("https://user@telemetry.example.com"))
        assertFalse(TelemetryConfigParser.isAcceptableEndpoint("https://telemetry.example.com:8080"))
        assertFalse(TelemetryConfigParser.isAcceptableEndpoint("ftp://telemetry.example.com"))
    }
}

class TelemetryReporterTest {
    private val now = 1795953600000L
    private val day = "2026-11-29"
    private val pair = TelemetryTestSupport.keyPair()
    private val pub = TelemetryTestSupport.pem(pair.public)

    private fun store(enabled: Boolean = true, config: String? = null): InMemoryTelemetryStore {
        val raw = config ?: TelemetryTestSupport.configJson(1, now / 1000 - 60, now / 1000 + 3600)
        return InMemoryTelemetryStore(
            enabled = enabled,
            acceptedConfigVersion = 1,
            acceptedConfigJson = raw,
            acceptedConfigSignature = TelemetryTestSupport.sign(pair.private, raw),
        )
    }

    private fun reporter(
        store: TelemetryStore,
        transport: TelemetryTransport,
        at: Long = now,
        random: kotlin.random.Random = kotlin.random.Random(7),
    ) = TelemetryReporter(store, transport, publicKeyPem = pub, clock = { at }, random = random)

    @Test
    fun `does nothing when user opted out`() = runBlocking {
        val transport = FakeTransport()
        val result = reporter(store(enabled = false), transport).reportIfDue("1.2.0", 34)
        assertEquals("disabled", (result as ReportResult.Skipped).reason)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `does nothing before the user has made a privacy choice`() = runBlocking {
        val transport = FakeTransport()
        val prefs = InMemoryTelemetryStore(enabled = true, consentDecided = false)
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34)
        assertEquals("no-consent", (result as ReportResult.Skipped).reason)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `does nothing without accepted config`() = runBlocking {
        val transport = FakeTransport()
        val prefs = InMemoryTelemetryStore(enabled = true)
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34)
        assertEquals("no-valid-config", (result as ReportResult.Skipped).reason)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `does nothing when remote config disables it`() = runBlocking {
        val raw = TelemetryTestSupport.configJson(1, now / 1000 - 60, now / 1000 + 3600, enabled = false)
        val prefs = InMemoryTelemetryStore(
            enabled = true,
            acceptedConfigVersion = 1,
            acceptedConfigJson = raw,
            acceptedConfigSignature = TelemetryTestSupport.sign(pair.private, raw),
        )
        val transport = FakeTransport()
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34)
        assertEquals("remote-disabled", (result as ReportResult.Skipped).reason)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `reports once per utc day`() = runBlocking {
        val transport = FakeTransport()
        val prefs = store()
        val subject = reporter(prefs, transport)
        assertEquals(ReportResult.Sent, subject.reportIfDue("1.2.0", 34))
        assertEquals(day, prefs.lastReportedDay)
        val second = subject.reportIfDue("1.2.0", 34)
        assertEquals("already-reported-today", (second as ReportResult.Skipped).reason)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `payload carries only allowed fields`() = runBlocking {
        val transport = FakeTransport()
        val prefs = store()
        reporter(prefs, transport).reportIfDue("1.2.0", 34)
        val body = transport.requests.single().second!!
        val keys = Regex("\"([a-z_]+)\":").findAll(body).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("install_id", "app_version", "sdk_major", "active_date", "delete_token"), keys)
        assertFalse(body.contains("model"))
        assertFalse(body.contains("chat"))
    }

    @Test
    fun `install id is uuid v4 and stable across attempts`() = runBlocking {
        val transport = FakeTransport()
        val prefs = store()
        reporter(prefs, transport).reportIfDue("1.2.0", 34)
        val first = prefs.installId
        assertNotNull(first)
        assertTrue(first!!.matches(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")))
        // 换一天、换一个 reporter 实例，标识保持不变
        reporter(prefs, transport, at = now + 86_400_000L).reportIfDue("1.2.0", 34)
        assertEquals(first, prefs.installId)
        assertTrue(prefs.deleteToken!!.length >= 16)
    }

    @Test
    fun `honours retry after when rate limited`() = runBlocking {
        val transport = FakeTransport { _, _ -> HttpReply(429, retryAfterSeconds = 120) }
        val prefs = store()
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34)
        val retry = result as ReportResult.Retry
        assertEquals("rate-limited", retry.reason)
        assertEquals(120_000L, retry.delayMillis)
        assertEquals(now + 120_000L, prefs.nextAttemptAt)
        assertNull(prefs.lastReportedDay)
    }

    @Test
    fun `backs off within bounds on server error`() = runBlocking {
        val transport = FakeTransport { _, _ -> HttpReply(503) }
        val prefs = store()
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34) as ReportResult.Retry
        assertTrue(result.delayMillis in TelemetryReporter.MIN_DELAY_MS..TelemetryReporter.MAX_DELAY_MS)
        assertEquals(1, prefs.failureCount)
    }

    @Test
    fun `treats network failure as retryable`() = runBlocking {
        val transport = FakeTransport { _, _ -> throw IOException("offline") }
        val prefs = store()
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34)
        assertEquals("network", (result as ReportResult.Retry).reason)
    }

    @Test
    fun `does not hammer server on client error`() = runBlocking {
        val transport = FakeTransport { _, _ -> HttpReply(422) }
        val prefs = store()
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34) as ReportResult.Retry
        assertEquals("client-422", result.reason)
        assertEquals(TelemetryReporter.MAX_DELAY_MS, result.delayMillis)
    }

    @Test
    fun `skips while backoff window is open`() = runBlocking {
        val transport = FakeTransport()
        val prefs = store()
        prefs.nextAttemptAt = now + 60_000L
        val result = reporter(prefs, transport).reportIfDue("1.2.0", 34)
        assertEquals("backoff", (result as ReportResult.Retry).reason)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `falls back to backup endpoint when primary fails`() = runBlocking {
        val raw = TelemetryTestSupport.configJson(
            1,
            now / 1000 - 60,
            now / 1000 + 3600,
            primary = "https://primary.example.com",
            backup = "https://backup.example.com",
        )
        val prefs = InMemoryTelemetryStore(
            enabled = true,
            acceptedConfigVersion = 1,
            acceptedConfigJson = raw,
            acceptedConfigSignature = TelemetryTestSupport.sign(pair.private, raw),
        )
        val transport = FakeTransport { url, _ ->
            if (url.startsWith("https://primary")) HttpReply(503) else HttpReply(204)
        }
        assertEquals(ReportResult.Sent, reporter(prefs, transport).reportIfDue("1.2.0", 34))
        assertEquals(
            listOf(
                "https://primary.example.com/v1/ping",
                "https://backup.example.com/v1/ping",
            ),
            transport.requests.map { it.first },
        )
    }

    @Test
    fun `delete clears identity only after server confirms`() = runBlocking {
        val transport = FakeTransport()
        val prefs = store()
        reporter(prefs, transport).reportIfDue("1.2.0", 34)
        assertEquals(DeleteResult.Deleted, reporter(prefs, transport).deleteData())
        assertNull(prefs.installId)
        assertNull(prefs.deleteToken)
        assertTrue(transport.requests.last().first.endsWith("/v1/delete"))
    }

    @Test
    fun `delete keeps identity when server rejects`() = runBlocking {
        val transport = FakeTransport { _, _ -> HttpReply(403) }
        val prefs = store()
        prefs.installId = TelemetryTestSupport.uuid()
        prefs.deleteToken = "a".repeat(32)
        val result = reporter(prefs, transport).deleteData()
        assertEquals(DeleteResult.Failed("credential-rejected"), result)
        assertNotNull(prefs.installId)
    }

    @Test
    fun `delete without identity is a no-op`() = runBlocking {
        val transport = FakeTransport()
        val result = reporter(store(), transport).deleteData()
        assertEquals(DeleteResult.NothingToDelete, result)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `backoff grows and stays capped`() {
        val random = kotlin.random.Random(1)
        val small = TelemetryReporter.backoffMillis(0, random)
        val large = TelemetryReporter.backoffMillis(10, random)
        assertEquals(TelemetryReporter.MIN_DELAY_MS, small)
        assertTrue(large in TelemetryReporter.MIN_DELAY_MS..TelemetryReporter.MAX_DELAY_MS)
    }

    @Test
    fun `utc day formatting`() {
        assertEquals("1970-01-01", TelemetryReporter.utcDay(0))
        assertEquals(day, TelemetryReporter.utcDay(now))
    }
}
