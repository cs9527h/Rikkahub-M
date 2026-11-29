package me.rerere.telemetry

/**
 * 服务端 RSA-3072 公钥（`config/telemetry-signing-public.pem`，私钥只在服务器上）。
 *
 * 空串表示还没有配置签名公钥：此时 [TelemetryConfigParser] 会把任何远程配置判为无效，
 * 客户端不会上报。这是有意的失败关闭（fail closed），避免"配置还没配好就偷偷上报"。
 * 换密钥时这里和 `config/telemetry-signing-public.pem` 必须同步，否则线上配置全部验签失败。
 */
const val TELEMETRY_SIGNING_PUBLIC_KEY_PEM: String = """
-----BEGIN PUBLIC KEY-----
MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAyf/DoOhyr++WM2d7WEGt
ICDH9s+pHe4B/seqBb5v9HOJb48j+UFK7EmYNaZ+TlNBVqaTs0WowDvSo4A6sRs4
H0fq2WGg+9wyPpBPDKOHD08IW9gfNDo/DzIJsAIShWmbjEvrxe6+K6F9nlfbJ9YH
JTyoTMgdlGyzm12pXkVfwU0k9KNMoiYle50PHOEd+MAuJmPFc4UgtlCaL57nUZhu
RelWmOcKS6Slk9CofMm/dtZ1ukiKkE28U8M6w+A7WpWpCRvEy4hhaMkmuPZw+84H
IY52xdGMFJRir8c5T8D7KSuOD1E+BhA/hCOC18MAY6XUy0XueZUC1WBwprkjkEI9
hzkC3bRWz6YGQehUqyILaGvn6J3Q0O4UvEPZ38eQKuGHy5zzsm22QfJzOc7OnbGb
oSI0PSksLmNVx8OKCJxjoTqsz+K+SY5lvBtMMIcJMWVkT/wxqbdViUpkj+u6842W
K5U/D1piGw66BnA7xq8/BdSlyi90Cu8uQTkPeYqW3GCRAgMBAAE=
-----END PUBLIC KEY-----
"""
