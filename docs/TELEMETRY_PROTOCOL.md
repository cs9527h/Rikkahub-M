# 匿名使用统计：协议与威胁模型

配套文档：[功能与授权规范](TELEMETRY.md)、[服务端部署](../telemetry-server/README.md)。
状态：协议已定稿、服务端已实现并通过测试、**客户端与部署均未上线**。

## 1. 上报

`POST https://<host>/v1/ping`，`Content-Type: application/json`

```json
{
  "install_id": "0f8fad5b-d9cb-469f-a165-70867728950e",
  "app_version": "1.2.0",
  "sdk_major": 34,
  "active_date": "2026-11-29",
  "delete_token": "9f2c…（32 字节随机数的十六进制）"
}
```

| 字段 | 约束 | 说明 |
| --- | --- | --- |
| `install_id` | UUIDv4 | 安装时本地随机生成，卸载重装会变，重装因此可能重复计数 |
| `app_version` | `x.y.z` 或 `x.y.z-tag` | 只用于版本分布 |
| `sdk_major` | 21–99 | Android API 主版本 |
| `active_date` | `YYYY-MM-DD` | 客户端 UTC 日期；服务端只接受昨天与今天，更早或未来一律按服务端今天记，防止伪造历史刷 DAU |
| `delete_token` | ≥16 字符 | 删除凭证，服务端只存 sha256；不随其他接口回显 |

成功 `204`。失败语义：`422` 字段非法（不要重试）、`429` 限流（按 `Retry-After` 等待）、
`503` 服务端停用或维护（退避后重试）、网络/证书错误（退避后重试）。

幂等键是 `(install_id, active_date)`：同一实例同一天上报多次只算一次，主备双活也不会重复。

## 2. 删除

`POST /v1/delete`，body `{"install_id": “…”, "delete_token": "…”}`。

- 凭证不符、实例不存在都返回 `403`，不区分——避免用删除接口探测某个 ID 是否存在。
- 成功 `204`，服务端删掉 `installs` 行与该实例全部 `active_days` 行，不留 tombstone。
- 不受停用开关影响：运维暂停统计时，用户仍必须能删掉自己的数据。
- 客户端收到 `204` 后清除本地 `install_id` 与 `delete_token`；失败则保留并允许重试，
  不谎报成功。

## 3. 远程配置

路径 `config/telemetry.json`（发布在仓库与镜像上），签名 `config/telemetry.json.sig`。

```json
{
  "version": 3,
  "issued_at": 1795000000,
  "expires_at": 1795086400,
  "enabled": true,
  "primary": "https://telemetry.example.com",
  "backup": null
}
```

校验顺序（任一不满足即整份配置作废、停止上报，继续用缓存里的旧有效配置直到过期）：

1. JSON 可解析，字段类型正确；
2. `version` 严格大于本地已缓存版本（防回滚）；
3. `issued_at <= now < expires_at`，且 `expires_at - issued_at <= 24h`（防长期有效）；
4. `primary`/`backup` 必须是 `https://` 绝对地址，端口非空时必须是 443；**不做重定向跟随**，
   避免降到 http；
5. `config/telemetry.json.sig` 的 RSA-3072 / SHA-256（PKCS#1 v1.5）签名对**原始字节**校验通过；
6. `enabled == false` 时客户端立即停发，但保留身份与凭证以便日后删除。

签名私钥只在发布者本机与 CI secret 中，仓库里只有公钥。公钥缺失或为空时，客户端把
远程配置一律判为无效——这保证了"还没配好就绝不会偷偷上报"。

`scripts/sign_telemetry_config.py` 负责生成密钥对与签名，用法见该文件头部。

## 4. 威胁模型

| 威胁 | 后果 | 处置 |
| --- | --- | --- |
| 中间人改配置 | 把上报指向攻击者 | TLS + 签名；签名对原始字节，改一个空格即失效 |
| 配置回滚 | 恢复旧的开启状态 | `version` 单调递增，本地持久化最大值 |
| 配置长期有效 | 停用后仍被旧配置指使 | 有效期 ≤24h，过期即停 |
| 重定向降级 | 明文上报 | 不跟随重定向；非 https 直接判无效 |
| 服务端日志泄露 | 暴露访问者 IP | 不写访问日志、不读转发头、库里没有 IP 列（有回归测试守着） |
| 库被拖走后滥用 | 关联到人 | 只有假名化 UUID 与日期，无 IP/UA/设备号；删除凭证只存 hash |
| 伪造删除请求 | 恶意删别人数据 | 需要独立凭证；仅凭 `install_id` 删不掉 |
| 刷量 | DAU 虚高 | IP 限流 + UUID 格式校验 + 日期窗口 + `(install_id, day)` 主键去重 |
| 凭证泄露 | 别人能删你的记录 | 凭证只在客户端本地，删除是幂等破坏性操作而非读取 |
| 备份复活已删数据 | 用户删除无效 | 恢复备份时必须重放删除请求或直接丢弃备份；保留期 ≤30 天 |

## 5. 不承诺的事

- 不宣称"完全匿名"：`install_id` 是假名化数据，长期稳定，理论上可与其它信息拼接；
- 重装、清数据、多设备会重复计数，指标是"参与统计的安装实例数"，不是人数；
- 远程停用不是瞬时生效：已缓存配置的客户端最多再报一次直到配置过期，服务端同时拒写兜底。

## 9. 技术诊断批量上报（2.1.0 起，#638）

`POST https://<host>/v1/diagnostics`，`Content-Type: application/json`，无安装标识、无自由文本。

```json
{
  "schema": "rm-diag-1",
  "app_version": "2.1.0",
  "sdk_major": 34,
  "abi": "arm64-v8a",
  "device_tier": 2,
  "window_start": "2026-12-04",
  "window_end": "2026-12-04",
  "metrics": [
    {"id": "startup_cold_ms", "count": 3, "sum": 1234, "p50": 420, "p95": 610, "max": 650}
  ],
  "errors": [{"code": "api_timeout", "count": 2}]
}
```

约束（客户端与服务端各自独立校验，任何一侧都不信任另一侧）：

| 字段 | 约束 |
| --- | --- |
| `schema` | 固定 `rm-diag-1` |
| `app_version` | `^[0-9]+(\.[0-9]+){1,3}(-(alpha\|beta\|rc)[0-9]+)?$`，≤20 字符 |
| `abi` | 五个枚举值之一 |
| `device_tier` | 0–3 |
| `window_start` / `window_end` | `YYYY-MM-DD`，同一天，且等于服务端当日（拒绝历史窗口） |
| `metrics` | ≤40 条；`id` 必须在固定 37 项白名单内；`count` 1–100000；`sum/p50/p95/max` 0–86400000 且 `p50≤p95≤max` |
| `errors` | ≤20 条；`code` 必须在固定 20 项白名单内；`count` 1–100000 |

拒绝语义：未知字段（任意层级）、未知 id、自由文本/超长字符串、非法枚举、数值越界、嵌套对象 → `400`；
超过 32KB → `413`；同来源超频 → `429 + Retry-After`；`schema` 不匹配 → `400`（旧客户端仍走原有 `/v1/ping` 与旧诊断体，互不影响）。

响应：`202 Accepted`（入库，不返回任何回执标识）。服务端不记录 IP/UA/请求头，不提供按请求查询原始内容的能力；聚合查询只走管理员令牌 `GET /v1/diagnostics/report`，且对样本批数 <5 的分组做抑制。

隐私边界、指标含义、开销与部署状态见 [TELEMETRY.md](TELEMETRY.md) 的「技术诊断」章节。
