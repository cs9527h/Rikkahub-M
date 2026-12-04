# #638 技术诊断：交付与验收状态（2026-12-04）

状态：**开发与自动化验证完成一部分，真实环境验收未通过**。不宣称已上线，不以文档声明代替部署证据。

## 已合入

| 部分 | 提交 | 内容 |
| --- | --- | --- |
| 客户端白名单聚合 | `97589c9`（PR #640） | `DiagnosticsMetrics`：37 指标 / 20 错误码 / 12 固定耗时桶；载荷 `rm-diag-1`；移除 install_id、机型、语言、时区、屏幕、存储；崩溃改指纹 + 固定码；首帧、记忆召回打点；关闭即清队列；开发者页逐项披露 |
| Token 用量打点 | `101c18e`（PR #646） | `UsageRecorder` 落点累加 input/output/cache_read/cache_write |
| 服务端收集与聚合 | `4228f11` 起的 #638 服务端 PR + `5cadbd3`（PR #645） | `POST /v1/diagnostics` 严格校验（pydantic strict、未知字段/未知 id/自由文本/越界全拒）、32KB、限流、单日版本行帽、30 天保留与 `cleanup`、`GET /v1/diagnostics/report`（版本/档位分布、加权 P50/P95、错误排行、版本对比、<5 抑制）、聚合 CSV、`scripts/diagnostics_report.py`（JSON+Markdown，含口径与局限） |
| 协议/隐私/更新说明 | #640 内 | `docs/TELEMETRY.md` 技术诊断章节重写、`docs/TELEMETRY_PROTOCOL.md` §9、`docs/RELEASE_NOTES_2.1.0_DRAFT.md` |

## 验证证据

- 客户端 JVM：`DiagnosticsMetricsTest` 8 例（白名单字段集、分桶 P50/P95、计数语义、越界钳制、ABI/档位粗化、降采样、崩溃指纹稳定性、UTC 日界）；CI `47301847696` / `47299047504` Build 全绿。
- 服务端：`telemetry-server` 本地 `pytest tests` → **51 passed**（正常入库、各层级未知字段、非法枚举、自由文本/超长、p50>p95、32KB 413、限流 429、schema 不匹配、30 天清理、聚合手算对照、<5 抑制、管理员鉴权、报告不含实例标识、2.0.0 旧诊断体兼容）。
- 双端白名单一致性：脚本比对 Kotlin `MetricId`/`ErrorCode` 与 `telemetry-server/app/diagnostics.py` 的 `METRIC_IDS`/错误码 → 37 + 20 全部对齐，无单边多出。
- 载荷形状：服务端契约测试的 `DAY_ONE` 与客户端 `snapshot()` 字段逐项一致（schema/version/sdk/abi/tier/window/metrics/errors）。

## 未完成（不得勾选为验收通过）

1. **生产打点只接了 3 类**：启动首帧/冷启动、记忆召回耗时与候选数、Token 用量。以下指标协议与聚合已就绪但尚未接入生产测量点：帧耗时/掉帧、ANR/崩溃自动计数、堆/PSS、后台唤醒与 CPU、API 首 Token 延迟与错误分类、记忆缓存命中/注入 Token、长会话分页、Markdown/图片解码、数据库查询/迁移、备份恢复、工具执行成功率、功能计数、更新安装结果。
2. **真实部署未核验**：仓库文档声明的 `https://8.133.167.195/telemetry` 根路径实际返回 **401（前置鉴权）**，`/health`、`/v1/diagnostics`、`/v1/diagnostics/report` 均无法在无凭据下读取版本与路由；因此无法确认线上是否已部署本 PR 的代码。外部阻塞：**缺生产服务器访问凭据/管理员令牌**。
3. **真机性能对比**未做：开启/关闭诊断的冷启动 P50/P95、内存、帧耗时、网络与耗电对照，需要真机与可重复条件；本轮只有设计上的有界性与低频论证（固定桶、无磁盘队列、每日一批、失败不重试）。
4. **聚合报表未用真实样本跑过**：只有一个合成样本的脚本冒烟，真实分布与稀有组合抑制需真实数据后复核。

## 边界

未创建 tag/Release、未改版本号与 `updates.json`、未 dispatch publish；未引入 Firebase/Crashlytics；未新增常驻服务；未上传任何聊天/记忆/凭据/路径/截图/位置/硬件标识字段。
