package me.rerere.telemetry

/**
 * 由 `scripts/sign_telemetry_config.py keygen` 生成并填充。
 *
 * 空串表示还没有配置签名公钥：此时 [TelemetryConfigParser] 会把任何远程配置判为无效，
 * 客户端不会上报。这是有意的失败关闭（fail closed），避免"配置还没配好就偷偷上报"。
 */
const val TELEMETRY_SIGNING_PUBLIC_KEY_PEM: String = ""
