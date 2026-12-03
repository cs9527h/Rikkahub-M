package me.rerere.rikkahub.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class WebJwtTest {
    private val now = 1_750_000_000_000L

    private fun sign(secret: String = "secret", expiresAt: Long = now + 60_000) = WebJwt.sign(
        secret = secret,
        issuer = "rikkahub-web",
        audience = "rikkahub-web-client",
        subject = "web-access",
        issuedAtMillis = now,
        expiresAtMillis = expiresAt,
    )

    private fun verify(
        token: String,
        secret: String = "secret",
        audience: String = "rikkahub-web-client",
        nowMillis: Long = now,
    ) = WebJwt.verify(
        token = token,
        secret = secret,
        issuer = "rikkahub-web",
        audience = audience,
        subject = "web-access",
        nowMillis = nowMillis,
    )

    @Test
    fun `verifies a token it signed`() {
        assertTrue(verify(sign()))
    }

    @Test
    fun `accepts tokens issued by java-jwt before the migration`() {
        // Same header/claims layout java-jwt produced, signed with HMAC256("secret")
        val token = "eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzI1NiJ9." +
            "eyJzdWIiOiJ3ZWItYWNjZXNzIiwiYXVkIjoicmlra2FodWItd2ViLWNsaWVudCIsImlzcyI6InJpa2thaHViLXdlYiIsImV4cCI6MTgwMDAwMDAwMCwiaWF0IjoxNzAwMDAwMDAwfQ." +
            "YqARR0VPeii0WuIw5zKJnJx6sR7XXclvWRSrQWaV9QA"
        assertTrue(verify(token))
        assertFalse(verify(token, secret = "other"))
    }

    @Test
    fun `rejects wrong secret, audience and expired tokens`() {
        assertFalse(verify(sign(), secret = "other"))
        assertFalse(verify(sign(), audience = "someone-else"))
        assertFalse(verify(sign(expiresAt = now - 1_000)))
        // 允许 120s 以内的时钟偏差（手机 NTP 校准），超出才算签发自未来。
        assertTrue(verify(sign(), nowMillis = now - 30_000))
        assertFalse(verify(sign(), nowMillis = now - 300_000))
    }

    @Test
    fun `rejects tampered or malformed tokens`() {
        val (header, payload, signature) = sign().split('.')
        val forged = WebJwt.sign(
            secret = "attacker",
            issuer = "rikkahub-web",
            audience = "rikkahub-web-client",
            subject = "web-access",
            issuedAtMillis = now,
            expiresAtMillis = now + 3_600_000_000,
        ).split('.')[1]
        assertFalse(verify("$header.$forged.$signature"))
        assertFalse(verify("$header.$payload"))
        assertFalse(verify("$header.$payload.!!!"))
        assertFalse(verify(""))
    }

    private fun b64(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** 手工签一个头部/载荷自选、签名正确的 token，用来打算法与声明校验。 */
    private fun craft(headerJson: String, payloadJson: String, secret: String = "secret"): String {
        val content = "${b64(headerJson.toByteArray())}.${b64(payloadJson.toByteArray())}"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        return "$content.${b64(mac.doFinal(content.toByteArray()))}"
    }

    private val validClaims =
        """{"iss":"rikkahub-web","aud":"rikkahub-web-client","sub":"web-access",""" +
            """"iat":${now / 1000},"exp":${now / 1000 + 600}}"""

    @Test
    fun `rejects the none algorithm and other algorithms`() {
        // alg=none 是 JWT 的经典绕法：签名段留空，只看签名实现就会当成「无签名即可」
        assertFalse(verify("${b64("""{"alg":"none","typ":"JWT"}""".toByteArray())}.${b64(validClaims.toByteArray())}."))
        assertFalse(verify(craft("""{"alg":"none","typ":"JWT"}""", validClaims)))
        assertFalse(verify(craft("""{"alg":"HS384","typ":"JWT"}""", validClaims)))
        // 头里写 HS256、但用另一把密钥签名：算法标识不能替代密钥校验
        assertFalse(verify(craft("""{"alg":"HS256","typ":"JWT"}""", validClaims, secret = "other")))
    }

    @Test
    fun `rejects tokens without the required claims`() {
        val header = """{"alg":"HS256","typ":"JWT"}"""
        // 没有 exp 的 token 永不过期，必须拒绝
        assertFalse(
            verify(
                craft(
                    header,
                    """{"iss":"rikkahub-web","aud":"rikkahub-web-client","sub":"web-access"}""",
                ),
            ),
        )
        assertFalse(
            verify(
                craft(
                    header,
                    """{"aud":"rikkahub-web-client","sub":"web-access","exp":${now / 1000 + 600}}""",
                ),
            ),
        )
        assertFalse(
            verify(
                craft(
                    header,
                    """{"iss":"rikkahub-web","sub":"web-access","exp":${now / 1000 + 600}}""",
                ),
            ),
        )
        assertFalse(
            verify(
                craft(
                    header,
                    """{"iss":"rikkahub-web","aud":"rikkahub-web-client","exp":${now / 1000 + 600}}""",
                ),
            ),
        )
    }

    @Test
    fun `rejects a token whose signature was produced with another password`() {
        // 口令即签名密钥：改口令后旧 token 必须立刻失效
        assertFalse(verify(craft("""{"alg":"HS256","typ":"JWT"}""", validClaims, secret = "old-password")))
        assertTrue(verify(craft("""{"alg":"HS256","typ":"JWT"}""", validClaims, secret = "secret")))
    }

    @Test
    fun `rejects payloads that are not objects`() {
        assertFalse(verify(craft("""{"alg":"HS256","typ":"JWT"}""", "[1,2,3]")))
        assertFalse(verify(craft("""{"alg":"HS256","typ":"JWT"}""", "not-json")))
    }
}
