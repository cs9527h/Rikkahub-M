# #638 技术诊断：交付与验收状态（2026-12-04）

状态：**开发与自动化验证完成一部分，真实环境验收未通过**。不宣称已上线，不以文档声明代替部署证据。

## 已合入

| 部分 | 提交 | 内容 |
| --- | --- | --- |
| 客户端白名单聚合 | `97589c9`（PR #640） | `DiagnosticsMetrics`：37 指标 / 20 错误码 / 12 固定耗时桶；载荷 `rm-diag-1`；移除 install_id、机型、语言、时区、屏幕、存储；崩溃改指纹 + 固定码；首帧、记忆召回打点；关闭即清队列；开发者页逐项披露 |
| Token 用量打点 | `101c18e`（PR #646） | `UsageRecorder` 落点累加 input/output/cache_read/cache_write |
| 服务端收集与聚合 | `4228f11` 起的 #638 服务端 PR + `5cadbd3`（PR #645） | `POST /v1/diagnostics` 严格校验（pydantic strict、未知字段/未知 id/自由文本/越界全拒）、32KB、限流、单日版本行帽、30 天保留与 `cleanup`、`GET /v1/diagnostics/report`（版本/档位分布、加权 P50/P95、错误排行、版本对比、<5 抑制）、聚合 CSV、`scripts/diagnostics_report.py`（JSON+Markdown，含口径与局限） |
| 运行期指标打点 | `bae29e6f`（PR #661） | 帧耗时/掉帧（`Window.OnFrameMetricsAvailableListener`，独立 HandlerThread 按 60 帧降采样，单帧 ≥32ms 计 jank）、JVM/Native 堆、PSS、CPU 差值、后台唤醒（前台服务启动时且进程未前台）、崩溃自动计数（`CrashHandler`） |
| 会话链路指标 | `fa44a0ca`（PR #663） | API 首 Token 延迟、生成 TPS、API 失败固定码分类（HTTP 状态优先，再沿 cause 链判 IO/序列化；取消与 OOM 单列）、工具执行成败（`AgentLoop` 事件）、记忆缓存命中/未命中、记忆注入 Token |
| 分页与查询指标 | `04a4cd8f`（PR #668） | `chat_page_load_ms`、`chat_messages_bucket`（`ChatService.loadConversation`）、`db_query_ms`（`getConversationById`） |
| 图片解码指标 | `8debb3ff`（PR #674） | `image_decode_ms`：`FileUtils.decodeBitmapBounded` 的读边界 + 降采样实际解码，按 5 次采样一次 |
| 协议/隐私/更新说明 | #640 内 | `docs/TELEMETRY.md` 技术诊断章节重写、`docs/TELEMETRY_PROTOCOL.md` §9、`docs/RELEASE_NOTES_2.1.0_DRAFT.md` |

## 验证证据

- 客户端 JVM：`DiagnosticsMetricsTest` 8 例（白名单字段集、分桶 P50/P95、计数语义、越界钳制、ABI/档位粗化、降采样、崩溃指纹稳定性、UTC 日界）；CI `47301847696` / `47299047504` Build 全绿。
- 服务端：`telemetry-server` 本地 `pytest tests` → **51 passed**（正常入库、各层级未知字段、非法枚举、自由文本/超长、p50>p95、32KB 413、限流 429、schema 不匹配、30 天清理、聚合手算对照、<5 抑制、管理员鉴权、报告不含实例标识、2.0.0 旧诊断体兼容）。
- 双端白名单一致性：脚本比对 Kotlin `MetricId`/`ErrorCode` 与 `telemetry-server/app/diagnostics.py` 的 `METRIC_IDS`/错误码 → 37 + 20 全部对齐，无单边多出。
- 载荷形状：服务端契约测试的 `DAY_ONE` 与客户端 `snapshot()` 字段逐项一致（schema/version/sdk/abi/tier/window/metrics/errors）。

## 未完成（不得勾选为验收通过）

1. **生产打点仍有 4 项未接**，其余已落地（见上表）：
   - `markdown_render_ms`：解析在 BetterText 的 `MaterialMarkdown` 内部完成，不包一层自定义解析拿不到纯解析耗时；包裹组合物测到的是排版与重组时间，会污染指标口径，故未接。
   - Coil 显示解码：不在应用侧，`image_decode_ms` 只覆盖应用主动解码（内联图片转文件/存相册）。
   - `feature_use_count`：需要逐个功能入口埋点，尚未确定口径（按功能还是按面板），未接。
   - ANR：应用侧没有可靠回调，`ActivityManager` 只给已发生的 ANR 名称且需轮询；不伪造，继续留空。
   - `db_migration_ms`、备份恢复、更新安装结果：由对应模块（Room 迁移、备份、更新器）接入，不在本轮范围。
2. **真实部署未核验**：仓库文档声明的 `https://8.133.167.195/telemetry` 根路径实际返回 **401（前置鉴权）**，`/health`、`/v1/diagnostics`、`/v1/diagnostics/report` 均无法在无凭据下读取版本与路由；因此无法确认线上是否已部署本 PR 的代码。外部阻塞：**缺生产服务器访问凭据/管理员令牌**。
3. **真机性能对比**未做：开启/关闭诊断的冷启动 P50/P95、内存、帧耗时、网络与耗电对照，需要真机与可重复条件；本轮只有设计上的有界性与低频论证（固定桶、无磁盘队列、每日一批、失败不重试）。
4. **聚合报表未用真实样本跑过**：只有一个合成样本的脚本冒烟，真实分布与稀有组合抑制需真实数据后复核。

## 边界

未创建 tag/Release、未改版本号与 `updates.json`、未 dispatch publish；未引入 Firebase/Crashlytics；未新增常驻服务；未上传任何聊天/记忆/凭据/路径/截图/位置/硬件标识字段。
