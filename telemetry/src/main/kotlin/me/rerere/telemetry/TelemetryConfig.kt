package me.rerere.telemetry

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * 远程统计配置。
 *
 * 三件事必须同时成立才认：签名对原始字节有效、版本严格递增、当前时间在有效期内且有效期
 * 不超过 24 小时。任一不满足整份作废——宁可不上报，也不接受一份来路不明或被回滚的配置。
 */
@Serializable
data class TelemetryConfig(
    val version: Int,
    @SerialName("issued_at") val issuedAt: Long,
    @SerialName("expires_at") val expiresAt: Long,
    val enabled: Boolean,
    val primary: String? = null,
    val backup: String? = null,
) {
    fun isActiveAt(nowSeconds: Long): Boolean =
        issuedAt <= nowSeconds && nowSeconds < expiresAt

    /** 有效期上限：配置最长 24 小时，停用后最多一天内一定生效。 */
    fun hasSaneWindow(): Boolean = expiresAt > issuedAt && expiresAt - issuedAt <= MAX_VALIDITY_SECONDS

    fun endpoints(): List<String> =
        listOfNotNull(primary, backup).map { it.trimEnd('/') }.filter { it.isNotEmpty() }

    companion object {
        const val MAX_VALIDITY_SECONDS = 24L * 60 * 60
    }
}

/** 一颗被接受或拒绝的配置，以及拒绝原因（只用于本地日志/测试，不上报）。 */
sealed interface ConfigDecision {
    data class Accepted(val config: TelemetryConfig, val raw: String) : ConfigDecision

    data class Rejected(val reason: Reason) : ConfigDecision

    enum class Reason {
        MALFORMED,
        MISSING_PUBLIC_KEY,
        BAD_SIGNATURE,
        STALE_VERSION,
        BAD_WINDOW,
        NOT_YET_VALID,
        EXPIRED,
        BAD_ENDPOINT,
        DISABLED_WITHOUT_ENDPOINT,
    }
}

object TelemetryConfigParser {
    private val json = Json { ignoreUnknownKeys = false }

    /**
     * @param raw 配置原始字节。签名对这几个字节算，改一个空格都会失效。
     * @param signatureBase64 `.sig` 文件内容
     * @param publicKeyPem 内置公钥；为空表示尚未配置，直接拒绝
     * @param nowSeconds 当前 UTC 秒
     * @param minimumVersionExclusive 本地已接受的最高版本，必须严格大于它
     */
    fun parse(
        raw: String,
        signatureBase64: String?,
        publicKeyPem: String = TELEMETRY_SIGNING_PUBLIC_KEY_PEM,
        nowSeconds: Long,
        minimumVersionExclusive: Int,
    ): ConfigDecision {
        if (publicKeyPem.isBlank()) return reject(ConfigDecision.Reason.MISSING_PUBLIC_KEY)
        val signature = signatureBase64?.trim()?.takeIf { it.isNotEmpty() }
            ?: return reject(ConfigDecision.Reason.BAD_SIGNATURE)
        if (!verifySignature(raw.toByteArray(Charsets.UTF_8), signature, publicKeyPem)) {
            return reject(ConfigDecision.Reason.BAD_SIGNATURE)
        }
        val config = try {
            json.decodeFromString(TelemetryConfig.serializer(), raw)
        } catch (_: Exception) {
            return reject(ConfigDecision.Reason.MALFORMED)
        }
        if (config.version <= minimumVersionExclusive) return reject(ConfigDecision.Reason.STALE_VERSION)
        if (!config.hasSaneWindow()) return reject(ConfigDecision.Reason.BAD_WINDOW)
        if (nowSeconds < config.issuedAt) return reject(ConfigDecision.Reason.NOT_YET_VALID)
        if (nowSeconds >= config.expiresAt) return reject(ConfigDecision.Reason.EXPIRED)
        val endpoints = config.endpoints()
        if (endpoints.isEmpty()) return reject(ConfigDecision.Reason.DISABLED_WITHOUT_ENDPOINT)
        if (endpoints.any { !isAcceptableEndpoint(it) }) return reject(ConfigDecision.Reason.BAD_ENDPOINT)
        return ConfigDecision.Accepted(config, raw)
    }

    /** 只接受 https，端口只能是 443；不允许 userinfo，避免把请求发去别处。 */
    fun isAcceptableEndpoint(url: String): Boolean {
        val match = ENDPOINT.matchEntire(url) ?: return false
        val port = match.groupValues[2]
        return port.isEmpty() || port == "443"
    }

    private val ENDPOINT = Regex("^https://([A-Za-z0-9.\\-]+|\\[[0-9a-fA-F:]+])(?::(\\d{1,5}))?(/[^\\s]*)?$")

    private fun reject(reason: ConfigDecision.Reason) = ConfigDecision.Rejected(reason)

    private fun verifySignature(raw: ByteArray, signatureBase64: String, publicKeyPem: String): Boolean =
        try {
            val der = publicKeyPem
                .replace(Regex("-----[A-Z ]+-----"), "")
                .replace(Regex("\\s"), "")
            val key = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(der)))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(raw)
            verifier.verify(Base64.getDecoder().decode(signatureBase64))
        } catch (_: Exception) {
            false
        }
}
