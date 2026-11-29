package me.rerere.telemetry

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 拉取并校验远程配置。
 *
 * 顺序固定：先拉 JSON，再拉 `.sig`，对**原始字节**验签，最后才落库。任一地址失败就换下一个；
 * 全都失败就保留旧配置直到过期——过期后自然停止上报。
 */
class TelemetryConfigUpdater(
    private val store: TelemetryStore,
    private val transport: TelemetryTransport,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val publicKeyPem: String = TELEMETRY_SIGNING_PUBLIC_KEY_PEM,
    private val sources: List<String> = DEFAULT_SOURCES,
) {
    suspend fun refresh(): ConfigDecision? {
        // 还没配公钥就别发请求：连"存在统计服务"这件事都不该暴露
        if (publicKeyPem.isBlank()) return null
        return withContext(Dispatchers.IO) {
            var lastDecision: ConfigDecision? = null
            for (source in sources) {
                val decision = try {
                    fetchOne(source)
                } catch (_: IOException) {
                    continue
                } catch (_: Exception) {
                    continue
                } ?: continue
                if (decision is ConfigDecision.Accepted) {
                    // 签名在 fetchOne 里已随配置一起落库
                    store.acceptedConfigJson = decision.raw
                    store.acceptedConfigVersion = decision.config.version
                    return@withContext decision
                }
                lastDecision = decision
            }
            lastDecision
        }
    }

    private suspend fun fetchOne(source: String): ConfigDecision? {
        val configReply = transport.get(source)
        if (configReply.code !in 200..299) return null
        val raw = configReply.body ?: return null
        val signatureReply = transport.get("$source.sig")
        if (signatureReply.code !in 200..299) return null
        val signature = signatureReply.body ?: return null
        val decision = TelemetryConfigParser.parse(
            raw = raw,
            signatureBase64 = signature,
            publicKeyPem = publicKeyPem,
            nowSeconds = clock() / 1000,
            minimumVersionExclusive = store.acceptedConfigVersion,
        )
        if (decision is ConfigDecision.Accepted) {
            store.acceptedConfigSignature = signature.trim()
        }
        return decision
    }

    companion object {
        /** 主源 + 镜像；都用 raw 静态文件，不带任何查询参数与用户信息。 */
        val DEFAULT_SOURCES = listOf(
            // 自建端点优先：国内直连 GitHub raw 基本拉不到，配置也就永远更新不了
            "https://8.133.167.195/updates/telemetry/config.json",
            "https://raw.githubusercontent.com/cs9527h/Rikkahub-M/master/config/telemetry.json",
        )
    }
}
