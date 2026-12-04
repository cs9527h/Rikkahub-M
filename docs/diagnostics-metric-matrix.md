# #638 技术诊断：指标来源对照表（2026-12-04 第二轮）

上一轮（PR #640/#646/#661/#663/#668/#674）把白名单聚合器、运行期打点、会话链路打点接了进来。
这一轮不新增指标 id（服务端白名单不动），只处理两类真实缺陷：**同一指标被两个采集点重复统计**，
以及**没有生产来源的指标被当成"已接"**。

来源判定以源码为准：`DiagnosticsMetricSourceTest` 扫描 `src/main` 里每个 `MetricId.<NAME>` 的
非注释引用，把"谁在生产端写它"钉成一张显式清单。任何新增的第二个写入点都会让该测试变红。

## 1. 指标对照表

| 指标 | 生产来源（本 PR 后） | 本轮结论 |
| --- | --- | --- |
| `startup_cold_ms` / `startup_first_frame_ms` | `Diagnostics.recordFirstFrame` | 唯一来源 |
| `startup_warm_ms` | `Diagnostics.recordWarmFrame` | 唯一来源 |
| `frame_time_ms` / `jank_count` | `DiagnosticsRuntimeMetrics`（系统 `FrameMetrics`） | **修重复**：`FrameAndMemoryMonitor` 的 Choreographer 口径已移除 |
| `anr_count` | `FrameAndMemoryMonitor`（主线程回调迟到 ≥5s） | 唯一来源；系统不给应用侧 ANR 回调，只能算"卡死征兆"，报表需标注口径 |
| `crash_count` | `Diagnostics`（`CrashHandler` 只写 pending 码，下次启动补报） | 唯一来源（#669 之后） |
| `heap_java_kb` / `heap_native_kb` / `pss_kb` | `DiagnosticsRuntimeMetrics` 进程快照 | **修重复**：`FrameAndMemoryMonitor` 的 60s 内存采样已移除 |
| `cpu_time_ms` | `DiagnosticsRuntimeMetrics`（相邻快照差值） | 唯一来源 |
| `bg_wakeup_count` | `DiagnosticsRuntimeMetrics`（前台服务启动）+ `HistoryMemoryWorker`（Worker 唤醒） | 两处互补、互不重叠，保留并在测试里登记 |
| `api_first_token_ms` | `DiagnosticsChatMetrics.recordFirstToken`（Agent `FirstToken` 事件） | **修重复**：`UsageRecorder` 里按 provider 分片再记一遍已移除 |
| `api_gen_speed_tps` | `DiagnosticsChatMetrics.recordGenerationSpeed`（整轮结束） | **修重复**：`UsageRecorder` 的第二次统计已移除 |
| `api_error_count` / `api_timeout_count` | `DiagnosticsChatMetrics.recordApiFailure` | **修重复**：`UsageRecorder` 的第二次分类已移除 |
| `tokens_input/output/cache_read/cache_write` | `UsageRecorder` | 唯一来源（唯一写 usage 的地方） |
| `memory_recall_*` / `memory_cache_*` | `ChatRequestFactory` | 唯一来源 |
| `chat_page_load_ms` / `chat_messages_bucket` | `ChatService.loadConversation`（仅分页首屏） | **修口径**：全量读（编辑/删除/导出）不再计入分页耗时 |
| `db_query_ms` | `ChatService.loadConversation` | 唯一来源，分页与全量都记（都是真实查询） |
| `image_decode_ms` | `FileUtils.decodeBitmapBounded` | 唯一来源（只覆盖应用主动解码，Coil 显示解码不在应用侧） |
| `db_migration_ms` | `AppDatabaseFactory` | 唯一来源 |
| `backup_ms` / `restore_ms` | `BackupManager` / `BackupVM` | 唯一来源 |
| `tool_exec_success` / `tool_exec_failure` | `DiagnosticsChatMetrics.recordToolExecuted`（Agent `ToolExecuted` 事件） | **修重复**：`ChatToolFactory` 的包装层不再计数，只补 `tool_error` 错误码 |
| `update_install_result` | `UpdateInstaller` | 唯一来源 |
| `markdown_render_ms` | `MarkdownRenderTiming`（`MaterialMarkdown`：组合开始 → `onGloballyPositioned` 首次放置） | **已接线**：只测 256B–64KiB 文档；关闭诊断时零开销（先判开关再读时钟）；同一次渲染只记一次（起点 token 去重）；流式输出期间不测 |
| `feature_use_count` | `FeatureUsageRecorder.record()`（`SkillsTools` 技能加载、`McpManager.callTool` 工具调用） | **已接线**：固定 8 类枚举（voice_input/image_generation/web_search/mcp_tool/skill_use/export/tts/translation）；只累加总数——`rm-diag-1` 没有维度字段，分项要等协议升级（服务端白名单同步加 id），不造 8 个假指标 |

错误码侧：20 个固定码不变；`tool_error` 仍由 `ChatToolFactory` 在工具抛错时记录，计数不重复。

## 2. 行为前后对比

| 场景 | 之前 | 之后 |
| --- | --- | --- |
| 打开设置页滑动 1 分钟 | `frame_time_ms` 被系统 `FrameMetrics` 与 Choreographer 两个采集点各记一遍，`jank_count` 翻倍 | 只由 `FrameMetrics` 记一次；掉帧率不再虚高 |
| 进程存活 10 分钟 | 堆/PSS 被 60s 与 5min 两个采样器各记一遍，`count` 与 `sum` 都偏大 | 只由进程快照记（5 分钟 + 切后台补采） |
| 一次聊天请求成功 | 首 Token 与 TPS 各记两遍 | 各记一遍；`api_gen_speed_tps` 的 count 才等于请求数 |
| 一次聊天请求失败并重试 | `api_error_count` 与错误码翻倍 | 每次失败记一次（turn 级） |
| 打开长会话（分页） | 分页耗时与全量读共用 `chat_page_load_ms` | 只有分页首屏计入；全量读只影响 `db_query_ms` |
| 本地工具执行 | 成功/失败被 Agent 事件与工具包装层各记一遍 | 只由 Agent 事件计数，包装层只补错误码 |

## 3. 仍未完成（不得勾选为通过）

- `markdown_render_ms`、`feature_use_count`：无可靠生产来源，保持留空。
- 真实部署核验、真机性能对照、真实样本聚合报表：仍受"缺生产服务端凭据/真机条件"阻塞，与上一轮一致。
- 关闭开关后停止采集已有断言（`DiagnosticsMetrics.setCollectionEnabled` 清空并拒绝写入），
  但"关闭后不再启动新的采样循环"仍由既有生命周期控制，不在本 PR 范围。

## 4. 隐私边界

本 PR 未新增任何字段、指标 id 或日志：改动全部是删除重复写入点、把异常原文换成固定错误码、
以及把全量读排除出分页指标。载荷 schema（`rm-diag-1`）、服务端白名单与 30 天保留策略不变。

## 5. 本轮新接线的两个指标（2026-12-04 第三轮）

### `markdown_render_ms`

| 项目 | 状态 | 说明 |
| --- | --- | --- |
| 客户端测量（解析+组合+首次布局耗时） | **已接线（客户端）** | `MarkdownRenderTiming`：起点=组合开始，终点=`onGloballyPositioned` 首次放置；聊天与悬浮窗共用 `MaterialMarkdown`，只有一个采集点 |
| 按文档大小分桶（<2KB / 2–16KB / >16KB） | **待服务端 v2** | `rm-diag-1` 的指标 id 是扁平白名单、没有维度字段；线上服务端未部署 v2 前，**客户端上报里不存在任何分桶字段**（当前只有单指标的 count/sum/max/p50/p95） |
| 造 3 个分桶假 id | **不做** | 服务端会 400 拒收，并让报表多出 3 个恒为 0 的假指标——属于明令禁止的伪造数据 |

测量口径：
- **测量区间 256B–64KiB**：区间外的文档不记录（不记截断后的假值），保证分布可比；
- **关闭诊断零开销**：`begin` 先读 `DiagnosticsMetrics.isCollecting()`（`@Volatile`，读不加锁），关闭时**连时钟都不读**（用例用计数器断言）；
- **同一份文档只记一次**：`finish` 按 **(内容 hash, 起点纳秒)** 组合去重——只按起点会漏掉「同一时刻开始的两份不同文档」，
  只按 hash 会把同一文档的两次真实渲染合并；重组/滚动导致的重复回调只落一个样本；
- **流式输出不测**：内容每帧都在变，测到的是半个文档；
- 不上报内容：没有正文、标题、块类型。

### `feature_use_count`

| 项目 | 状态 | 说明 |
| --- | --- | --- |
| 固定 8 类枚举累加总数 | **已接线（客户端）** | `FeatureUsageRecorder.record()`：触发点只有 `SkillsTools`（技能真正加载）与 `McpManager.callTool`（MCP 工具调用） |
| 按功能分项（voice_input / … 各一项） | **待服务端 v2** | 同上是扁平白名单、无维度；线上服务端未部署 v2 前，**客户端不会上报任何分项字段**，只有 `feature_use_count` 总数 |
| 给每个功能造一个假 id | **不做** | 会被服务端拒收，并在报表里留 8 个恒为 0 的指标 |

隐私与开销：
- 只累加总数，**不记** MCP 服务器名、工具名、技能名、会话 id、模型名、提示词；
- 每类功能只在一个真实触发点计数，不为了凑数到处埋点（每多一个点就多一次隐私与开销审查）；
- 关闭开关即停：`record()` 先判开关，关闭后不再累加且待上传样本被清空（有用例）。

### 协议 v2 的前置条件（本轮不做）

分桶与分项都需要 **telemetry-server 同步新增指标 id + 白名单 + 上报 schema**，并且必须先看到服务端真实部署核验；
在那之前客户端只上报单指标聚合，不在载荷里出现任何「分桶/分项」字段，也不用本地 mock 冒充线上已支持。
