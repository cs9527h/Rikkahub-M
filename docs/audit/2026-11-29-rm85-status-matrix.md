# RM-001 – RM-085 真实状态矩阵（2026-11-29）

固定基线：

| 项 | 值 |
|---|---|
| RM `master` | `d26009f9d0aa77af0c5fd81f7efeb2a67af5b68f`（versionName 1.1.8 / versionCode 65） |
| RB `master` | `c08d720036857445038249220a9168009e3160a0`（`git ls-remote` 实取） |
| 本次审计分支 | `chore/rm85-audit-governance-20261129` |
| 本地构建能力 | 无 JDK 17 / Android SDK；JVM 与 Lint 由 GitHub Actions 验证 |
| 本地可执行证据 | `python3 -m pytest scripts -q` → 104 passed, 25 subtests passed（含新增 `test_no_firebase.py`） |

状态定义：

- **已实现**：源码具备该能力，且有对应自动化用例或契约脚本。
- **部分**：主路径在，但验收条件（真机、凭据、边界场景）未满足，或缺少子能力。
- **未实现**：源码中没有对应实现。
- **待验证**：实现存在，但本轮没有可执行的验证环境（真机 / 双设备 / 真实服务）。
- **不适用**：与 RM 产品定位冲突，或已在别处等效实现。

> 本表是**审计结论**，不是验收清单勾选。凡标「部分 / 待验证」的项，`OPTIMIZATION_PLAN.md` 中保持未勾选。

## 2026-12-03 第十轮增量

| 项 | 状态 | 证据 | 仍未满足 |
|---|---|---|---|
| RM-070 Lint | 已实现并勾选 | 284 → 102（W99/H3/E0）；#104 排印、#106 资源与拼写；剩余按五类原因记录，未关规则 | UseKtx/UsableSpace 等推荐性改写未做 |
| RM-071 依赖漏洞 | 部分 | OSV 扫描 104 声明依赖 0 命中；`scripts/ci/dependency_audit.py` | 传递依赖、Actions 版本未覆盖；Dependabot 关闭 |
| RM-073 APK 体积 | 部分 | githubDebug 63,002,286 字节；dex 77.7% / so 9.6% / res 8.3% | 未瘦身，未定目标 |
| RM-065 数据库迁移 | 部分 | 补 43.json（`fa620db07`）+ schema 门禁 `check_db_schemas.py`（正反用例） | 仅验证 42→43 |
| RM-031 Provider 请求体 | 部分 | #100 合并 `2ac705b2`，14 条断言 0 失败；Gemini 代际映射 #101 | 真实缓存命中与账单无 Key |

## 2026-12-02 增量（已合并 master，含 CI 证据）

| 项 | 状态 | 证据 | 仍未满足 |
|---|---|---|---|
| RM-033 召回准确率 | 已实现（机器指标达标） | #91 合并为 `4e17ce133`；`CI-unit-results` 中 `MemoryRecallEvalTest` 真实输出：new-50 Recall@5 85.0%（85/100）、Recall@1 72.0%、MRR 0.785、空结果 2；同语料 1156fe70 真实旧引擎 55.0%/51.0%/0.530/空 30。`MemoryRecallEngine` 改为有界两趟扫描（DEFAULT_RECALL_LIMIT=10、RECALL_PAGE_SIZE=16、WEAK_KEEP=2、FALLBACK_LIMIT=4） | 合成语料不等于真实分布；无 holdout 集；无答案时未做弃权（仍返回 2 条空结果） |
| RM-031 最终 HTTP 请求体 | 部分 | #92 合并为 `d3819b983`；`FinalHttpRequestSerializationTest` 6 条全 PASS（OpenAI 最终体、两次序列化逐字节一致、记忆前缀不动、工具声明顺序、Claude system 在顶层、20 条历史保序）；`ClaudeProvider` 逐条消息日志纳入 `!privateRequest` | 系统提示词稳定性、记忆更新/删除/恢复、时间占位符、重生成与分支、20K/40K/50K 上下文、多 Provider 组合 |
| RM-056 上游同步 | 部分 | #78 更新：`a45e43674`（8000px 长边）与 `27f123daf`（发送后置顶）核实为**本地已存在**（`FileEncoder.kt:123`、`ChatScrollAnchor.kt` pinned/awaitingUserMessage），状态由 candidate-conflict 改为 already-present，附 file:line 证据 | 其余 10 条提交未逐条落地，仅记录评估 |

CI 证据：run `46888682033`（#91，14m6s pass）、run `46910454565`（#92，18m23s pass）。

## 2026-12-01 增量复核（不改变下方历史结论）

| ID | 复核状态 | 本轮证据 | 仍未满足 |
|---|---|---|---|
| RM-001 | 部分 | `RikkaHubApp` 把模型目录、头像监听、媒体/记忆恢复推迟到首帧后；`Diagnostics.recordFirstFrame` 的 SharedPreferences 读写移到 IO | 同机 P50 未测 |
| RM-002 | 待验证 | 修复回到列表底部后 `userExpanded` 不重置导致窗口无限增长；新增 301/500/10,000 条窗口上限与编辑/重新生成锚点用例 | 数据库仍整段加载，万条真机未测 |
| RM-003 | 部分 | 20fps 限帧只影响显示；结束时立即使用完整文本；未闭合语法由 BetterText `streaming` 处理 | 帧率/掉帧实测 |
| RM-005 | 部分 | Coil 内存缓存 15%、磁盘 256MB 上限已确认 | 重复解码真机数据 |
| RM-010 | 部分 | 启动基准增加 `FrameTimingMetric` 与四个 `TraceSectionMetric`；`TraceSectionMetric.Mode.Sum` 与 `@OptIn(ExperimentalMetricApi)` 已按 benchmark-macro 1.5.0 修正，CI `46617332176` 编译 `:app:baselineprofile:assemble` 通过 | 新设备样本、P50/P95 |
| RM-085 | 部分 | 本表、路线图和 `docs/perf/MACROBENCHMARK.md` 已同步，区分已实现/待测 | 持续维护 |

隐私补充：关于页新增可见的匿名统计开关和既有隐私说明；开发者页新增带二次确认的「删除已上报的统计」，调用既有 `Telemetry.deleteAll`。服务端主/备地址仍由签名配置下发，仅接受 HTTPS/443。

图标补充：Manifest 仅一个 `@mipmap/ic_launcher`，无 activity-alias，mipmap 目录没有旧上游图标资源；分身/双开的旧图标属于 Launcher 缓存，代码侧无法强制刷新。

## 2026-12-01 第二轮增量（代码已改，CI/真机未验收）

| ID | 状态 | 本轮证据 | 仍未满足 |
|---|---|---|---|
| RM-002 | 部分 | 首屏按最近 120 节点加载；`MessageNodeDAO` 新增最近页与 `node_index+id` 键集前页；`ChatList` 数据库翻页且 LazyColumn 仍只交付一页；所有落库入口先补齐全量，`ConversationSession.flush` 拒绝窗口态写入；`MessageNodePagingTest` 在模拟器通过，CI `46636407905` success（1403 PASSED / 0 FAILED） | 万条真机编辑、删除、重生成、分支、搜索定位、导出未验收 |
| RM-003 | 部分 | `StreamingTextSampler` 纯状态机 + 逐字符公式/表格/300 行代码块测试；结束时直接返回完整文本；CI 单测通过 | 真机帧率、掉帧、公式闪烁、超长代码块折叠未测 |
| RM-085 | 部分 | 路线图、矩阵、真机报告模板同步本轮代码状态，明确区分已改代码/待 CI/待真机 | 持续维护 |

隐私补充：首次启动告知与 `consentDecided` 门禁已接入，未表态前拉配置、上报、首帧采样和自动诊断上传均被阻止；文案已资源化到 8 个 locale。删除入口、服务端失败重试、无网络场景仍未真机验证。


## 2026-12-01 第三轮增量（记忆 / Prompt Cache，不改变历史结论）

| ID | 状态 | 本轮证据 | 仍未满足 |
|---|---|---|---|
| RM-025 | 部分 | `TokenUsage.cacheWriteTokens`、Claude `cache_creation_input_tokens` 映射、DB 41→42、统计页和消息上下文条区分 cached/cache write/uncached/output | OpenAI/Google 等 Provider 的 prompt 语义未全量核对；无真实缓存写入数据 |
| RM-031 | 部分 | 召回从系统前缀移到最新用户消息；`PromptPrefixAudit` 只输出结构/哈希/首个差异；召回 path 排序与正文去重；CI `46663279804` success、1445 PASSED | 未实现 Fake Provider 捕获；没有真实 API 20K/40K/50K 对照 |
| RM-040 | 部分 | 召回仍受 `memoryRecallTokenBudget` 限制；系统规则与动态召回分离，减少前缀失效 | 未验证不同 Provider 的缓存计费差异 |
| RM-041 | 部分 | 助手独立库/全局库隔离用例继续通过；删除记忆后下一轮不再召回 | 隐私设置变更后的真实数据库/UI 失效未端到端验证 |
| RM-085 | 部分 | 本表、路线图和 `docs/MEMORY_PROMPT_CACHE.md` 记录本轮根因、改动、CI 与未完成项 | 真实 API 对照、真机手势、APK 发布仍未完成 |

## 2026-12-01 第四轮增量（Provider 边界抓包 / schema 补齐）

| ID | 状态 | 本轮证据 | 仍未满足 |
|---|---|---|---|
| RM-025 | 部分 | 补齐 `app/schemas/.../42.json`；新增模拟器用例 `UsageRecordMigrationTest` 验证 41→42 迁移后旧流水与 cached 原值保留、`cache_write_tokens` 默认 0 | OpenAI/Google 的 prompt 语义未全量核对；无真实缓存写入账单数据 |
| RM-031 | 部分 | `ChatRequestFactory` 改为可注入工具函数与输入转换链（生产接线不变）；新增 `PromptPrefixRequestTest`：真实装配路径 + 假 Provider 抓 `StepRequest`，覆盖连续三轮、重新生成、分支、关闭记忆、记忆库后台变化、工具/规则位置、sessionId 与 currentUserMessageId | 真实 API 20K/40K/50K 对照未执行；Provider 内部是否重排消息未逐行核对 |
| RM-040 | 部分 | 系统规则与动态召回分离的前提下，新增用例确认召回只出现在最新用户消息末尾、且不写回历史；`memoryRecallTokenBudget` 上限未改 | 不同 Provider 的缓存计费差异未验证 |
| RM-041 | 部分 | 关闭记忆的请求不含召回与记忆写入规则；跨助手隔离用例继续通过 | 隐私设置变更后真实 DB/UI 失效未端到端验证 |
| RM-085 | 部分 | 新增 `docs/audit/2026-12-01-prompt-prefix-residual.md` 记残余前缀源；`MEMORY_PROMPT_CACHE.md` 第 9 节记录本轮证据与缺口；CI 产物改为上传全部 schema 供核对 | 真实 API 对照、真机手势、APK 发布仍未完成 |

## 2026-12-02 第五轮（上游合并 / 草稿恢复 / 分类统计）

本轮动作：合并上游两个可复用的真实修复，新增输入草稿持久化，并把 85 项按现有结论重新归档。
**本轮没有任何一项达到「已正式验收」**：真机与真实 API 两类证据仍然缺失，勾选标准不变。

### 合并与新增

| 来源 | 内容 | 影响项 | 证据 |
|---|---|---|---|
| 上游 `562b9427d` | `conversation_search` 只检索当前助手的会话，跨助手隔离从「记忆库隔离」扩到「会话检索隔离」 | RM-041 | 代码已合并；RM 侧隔离用例继续通过 |
| 上游 `a45e43674` | 发送图片长边上限 10000 → 8000px，规避 OpenAI 等接口单边 8192px 限制导致整轮 400 | RM-005 | `FileEncoderExifTransformTest` 断言更新并新增超宽/超长截图预算用例 |
| 本轮新增 | 输入框草稿按会话持久化：切换会话、进程被杀后回来文字仍在；编辑已发消息时不覆盖 | RM-018 | `ChatDraftStoreTest`（空白/超长/边界）；真机未验收 |
| 未合并 | `3aade2e59` 工具调用中途落库、`b2b4eca6a` 悬浮球阴影 OOM、`fbfb9926f` Google displayName 回退、`1fb091529` 连接测试重写 | — | RM 已有同等或更强的实现（`saveTurnCheckpoint`、`morphingDropShadow`、`jsonPrimitiveOrNull` 容错、连接测试重写），不重复合入 |

### 85 项分类统计（按现有审计结论归档）

| 分类 | 数量 | 任务编号 |
|---|---|---|
| 尚未实现 | 1 | RM-033 |
| 部分实现 | 61 | RM-001 004 005 008 009 010 011 012 013 014 015 016 017 018 020 022 023 024 025 026 029 030 031 032 034 035 036 037 038 039 040 041 042 043 045 047 048 049 050 051 052 053 054 055 056 057 058 059 060 061 062 063 065 067 069 072 073 074 082 083 085 |
| 已实现但待自动化验证 | 8 | RM-006 007 019 021 028 046 064 070 |
| 自动化通过但待真机验收 | 15 | RM-002 003 027 044 066 068 071 075 076 077 078 079 080 081 084 |
| 已正式验收 | 0 | — |
| 已发布 | 0 | — |

> 说明：上表的「已发布」指**该任务本身**按计划书验收后被正式发布，而不是相关代码随版本发出。本轮 1.2.20–1.2.22 发布的是别的改动，不改变任何任务的验收结论。
> 分类口径：`部分` → 部分实现；`待验证`（缺可执行验证环境）→ 已实现但待自动化验证；`已实现` / `已修复（本轮）` → 自动化通过但待真机验收。RM-002/003 已有模拟器用例、只差万条真机与帧率实测，归「自动化通过但待真机验收」；RM-040/041 取第三、四轮增量结论（部分）。

## 10 性能与流畅度

| ID | 状态 | 源码证据 | 缺口 / 下一步 |
|---|---|---|---|
| RM-001 冷启动 | 部分 | `app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt:82-90`（仅存在 `backup-restore` 目录时才 `runBlocking`）；`:96` 之后 `startDeferredMaintenance()`；预热偏好 `:113` | 缺少同机新旧版本 P50 对照（`measured=false`） |
| RM-002 长对话 | 待验证 | `ui/pages/chat/ChatList.kt`、`ChatScrollAnchor.kt`；`ConversationRepository.loadConversationNodePages` 分页读取 + 20 万节点上限（2026-11-29 第二轮） | 万条会话未实测；UI 仍是全量加载（靠 Compose 懒列表），窗口化未做 |
| RM-003 流式与 Markdown | 部分 | `ChatRequestFactory.createAgent`（`stream = assistant.streamOutput`）；`ui/components/message/` 增量渲染 | 无掉帧/重组计数证据 |
| RM-004 键盘动画 | 部分 | `ChatInput.kt`、`ImeAutoScroller.kt`、`ui/components/ui/TextArea.kt` 使用 `imePadding` | 无录屏级验收 |
| RM-005 图片缓存 | 部分 | `gradle/libs.versions.toml:22` Coil 3.6.3；`utils/ImageUtils.kt` 有尺寸/采样处理 | 未验证「缩略图与大图共用缓存」的重复解码 |
| RM-006 内存 | 待验证 | 无 LeakCanary（`grep` 无结果） | 需要真机 LeakCanary/Profiler 报告 |
| RM-007 后台耗电 | 待验证 | 无 WakeLock；`MediaCreationService.kt` 前台服务；`HistoryMemoryWorker.kt` WorkManager | 无 `dumpsys batterystats` 对比 |
| RM-008 动态背景 | 正式验收完成 | `ChatPage` → `AssistantBackground` → `MeshGradientBackground`，以页面生命周期、窗口焦点和系统动效设置控制帧循环。`MeshGradientClockTest` 覆盖暂停后的相位连续性，`MeshGradientVisibilityTest` 覆盖失焦、暂停、恢复和零倍速时的实际绘制。[#134](https://github.com/cs9527h/Rikkahub-M/pull/134) 合并为 `573e830fdcd9f488b3ad2e2523b1b96e616ec44c`，同一 PR HEAD 的[模拟器](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052386707) 2/2，[完整 CI](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052386454) 通过 | 原始条件为「不可见暂停；保持视觉效果」。帧耗时和耗电实测归 RM-010、RM-007。 |
| RM-009 文件扫描 | 部分 | `SettingFilesPage.kt`、`FilesManager`；索引在 IO 线程 | 未测 1 万文件索引耗时 |
| RM-010 真机基准 | 部分 | `app/baselineprofile/src/main/java/me/rerere/baselineprofile/StartupBenchmarks.kt`；`docs/perf/baseline.json` 仅模拟器 2004.2ms | 真机数据缺失，`measured=false` |

## 11 UI 与交互

| ID | 状态 | 源码证据 | 缺口 |
|---|---|---|---|
| RM-011 M3 Expressive | 部分 | `material3` 1.5.0-rc01；`ui/components/ui/` 统一组件 | 未做逐页视觉清单 |
| RM-012 冗余设置 | 部分 | `ui/pages/setting/` 31 个页面文件（含 6 组 Preferences 子页 + 独立 Theme 页） | 未系统化合并重复入口 |
| RM-013 聊天布局 | 部分 | `ChatList.kt`、`ChatLayout.kt`、`CHAT_CONTENT_MAX_WIDTH` | 无视觉回归截图（`ui-screenshots.yml` 只监听 `work/0.9.0`） |
| RM-014 消息菜单 | 部分 | `ui/components/message/ChatMessageActions.kt`；`ChatSelection.kt` | 危险操作确认未逐项核对 |
| RM-015 代码块 | 部分 | `grep CodeBlock` 命中 7 个文件（复制/折叠/高亮） | 高亮主题与超长块折叠未验证 |
| RM-016 段落引用回复 | 部分 | `grep quote` 6 个文件；引用写入 `ChatItem` 同类字段 | 选区偏移未测 |
| RM-017 局部重试 | 部分 | `grep retry` 与 `ChatMessageActions` 重试入口 | 「不重复成功工具调用」未断言 |
| RM-018 生成期间草稿 | 部分 | `ui/hooks/ChatInputState.kt` 草稿状态、跨会话恢复 | 切会话不丢未做用例 |
| RM-019 深色模式 | 待验证 | `SettingThemePage.kt` 派生 `generateColorScheme(dark)` | 无逐页对比度数据 |
| RM-020 平板/折叠/横屏 | 部分 | 840dp expanded 断点固定抽屉（0.9.4 台账） | 真机三形态未回归 |
| RM-021 大字号与无障碍 | 待验证 | `grep fontScale` 为 0；无 TalkBack 用例 | 200% 字号未逐页检查 |

## 10 模型与 API

| ID | 状态 | 证据 | 缺口 |
|---|---|---|---|
| RM-022 连通性测试 | 部分 | `data/remote/RemoteFileStore.kt:110`、`webdav/WebDavSync.kt:34`、`WorkspaceSshEditorVM.kt:94`；模型侧有错误分类 `ai/util/ErrorParser.kt` | 模型供应商连通性未做「网络/鉴权/模型/协议」四分类展示 |
| RM-023 批量导入 | 部分 | `data/sync/importer/`（含 `ChatboxImporter.kt`） | 无预览/去重/勾选导入 |
| RM-024 能力识别 | 部分 | `data/remote/ModelsDevUpdater.kt` + models.dev 匹配 | 无手动覆盖 UI |
| RM-025 Token 统计 | 部分 | `data/ai/UsageRecorder.kt`、`UsageRecordDAO` | 真实 usage 与估算未在 UI 区分标注 |
| RM-026 费用统计 | 部分 | 仅 `ui/pages/memory/MemoryCenterPage.kt:1202` 估算；`stats/StatsVM.kt` 只有 Token | 无自定义价格/币种/缓存价/推理 Token |
| RM-027 限流与错误 | 已实现（本轮） | `Retry.kt`（指数退避 + maxDelay + ±25% 抖动）、`util/RetryAfter.kt`（秒数与 HTTP 日期）、`util/HttpFailure.kt`（408/429/5xx 重试，401/403 不重试，额度 0/0 明确不重试）、`ChatService.retryStatus` 按状态码分类；CI 1380 项通过 | 真机上未验证实际限流场景 |
| RM-028 故障切换 | 待验证 | `grep fallback` 16 处，多为解析降级 | 无授权备用模型与「不重复扣费」断言 |
| RM-029 余额查询 | 部分 | `ui/pages/setting/` 余额/配额相关页 | 兼容接口失败提示未验证 |
| RM-030 多模态 | 部分 | `ui/components/ai/` 图片/音频/文件附件链路 | 视频与文档未逐一验收 |
| RM-031 供应商兼容 | 部分 | `ai/` 模块多 Provider 实现 | 无协议矩阵与模拟服务测试 |

## 10 长期记忆

| ID | 状态 | 证据 | 缺口 |
|---|---|---|---|
| RM-032 自动提取 | 部分 | `data/ai/memory/HistoryMemoryExtraction.kt`、`HistoryMemoryWorker.kt` | 真实模型质量未评估 |
| RM-033 召回准确率 | 未实现 | `MemoryRecallEngine.kt` 有排序，但 `docs` 无标注集 | 缺 100 条标注与 Recall@5 报告 |
| RM-034 去重合并 | 部分 | `MemoryTriage.kt`、`HistoryMemoryManager` 合并/撤销 | 合并保留来源未逐条断言 |
| RM-035 冲突检测 | 部分 | `MemoryTriage.kt` 候选审核 | 无「新旧冲突不覆盖」用例 |
| RM-036 来源追溯 | 部分 | 候选含来源会话/时间（`HistoryMemoryExtraction`） | 原文引用未在 UI 全链路展示 |
| RM-037 过期管理 | 部分 | `MemoryFile.isOutdated`；过时标记与软删除 | 无「归档/失效/重新确认」状态机 |
| RM-038 语义检索 | 部分 | `MemoryRecallEngine`：关键词 + CJK bigram；`grep embedding` 仅导入器 | **无向量召回**，无混合检索 |
| RM-039 项目独立记忆 | 部分 | `Assistant.memoryId` 作用域 | 无「默认隔离 + 授权共享」的项目层 |
| RM-040 Token 预算 | 已实现 | `MemoryRecallInjection.kt:buildRecallInjection`（`memoryRecallTokenBudget` → 字符预算） | 需真实长对话 Token 实测 |
| RM-041 助手隔离 | 已实现 | `buildRecallInjection` 只取 `assistant.memoryId`；`MemoryRecallInjection` 注释与用例 | 跨助手泄露用例需在 CI 全量跑 |

## 10 备份与文件

| ID | 状态 | 证据 | 缺口 |
|---|---|---|---|
| RM-042 大文件备份 | 部分 | `BackupManager.kt:203-225` 流式读写；`BackupManifest` 流式校验 | 200MB/1GB 真机未测 |
| RM-043 失败回滚 | 部分 | `BackupManager.kt:192` 异常分支保留原数据；`PendingRestore` | 未覆盖「解压中途断电」 |
| RM-044 完整性检查 | 已实现 | `BackupManifest.kt`（SHA-256、大小、路径、重复、CRC、上限） | 需真实损坏包样本回归 |
| RM-045 可选排除凭据 | 部分 | 0.9.16 起统一携带凭据（`QUALITY_LEDGER.md`） | 无「排除凭据导出」选项 |
| RM-046 跨设备恢复 | 待验证 | 备份格式与迁移链在 | 需两台真机 |
| RM-047 WebDAV/S3 | 部分 | `data/sync/webdav/`、`data/sync/s3/`、`WebDavClient.kt` | 断网/空间不足/认证失效未真实验证 |
| RM-048 第三方迁移 | 部分 | `data/sync/importer/ChatboxImporter.kt` 等 | RikkaHub/DeepSeek/Cherry Studio 未逐个回归 |
| RM-049 文件预览 | 部分 | `SettingFilesPage.kt`、预览组件 | PDF/文档未逐一回归 |
| RM-050 无用附件清理 | 部分 | `AvatarStorage.kt`（隔离区 + 引用复核）；`MediaInputCleanup.kt` | 通用附件孤儿清理未开放为可预览操作 |
| RM-051 头像附件保护 | 部分 | `AvatarStorage` 1.1.7 加固（签名触发、原子移动、锁外清理） | 恢复/迁移后引用有效性未真机验证 |

## 9 上游同步

| ID | 状态 | 证据 | 缺口 |
|---|---|---|---|
| RM-052 全面差异 | 部分 | `docs/RM_VS_RB.md`、`docs/RM_VS_RB_FILE_DIFF.md` | 文档 SHA 停在 2026-11-22 的 0.4.5/3.3.1，需重生成 |
| RM-053 缺失功能 | 部分 | 同上 | 未对 RB `c08d7200` 做逐提交分类 |
| RM-054 Bug 修复 | 部分 | `.github/workflows/upstream-review.yml`（月度隔离分支） | 本轮未消化新提交 |
| RM-055 UI 改进 | 部分 | 同上 | — |
| RM-056 MCP 与 Skills | 部分 | `data/ai/mcp/McpSessionRegistry.kt`（重连退避、状态机） | 鉴权/工具错误处理未全链路验证 |
| RM-057 Workspace | 部分 | `workspace/` 模块、`WorkspaceSshEditorVM` | 权限隔离未做渗透测试 |
| RM-058 Phone Use | 部分 | `app/src/main/java/me/rerere/rikkahub/phoneuse/` | 敏感操作确认未逐项核对 |
| RM-059 图像视频生成 | 部分 | `mediagen/`、`MediaCreationService.kt` | 进度/取消/保存失败未真机 |
| RM-060 更新追踪 | 部分 | `upstream-review.yml` + `docs/upstream-sync-state.json` | 状态矩阵未按提交粒度维护 |

## 14 代码质量与安全

| ID | 状态 | 证据 | 缺口 |
|---|---|---|---|
| RM-061 逐文件审计 | 部分 | `docs/audit/` 12 份历史审计 | 未覆盖全部 ~1400 源文件 |
| RM-062 崩溃逻辑 | 部分 | 历史修复见 `2026-11-25-full-code-check.md` | 无自动化崩溃复现集 |
| RM-063 并发协程 | 部分 | `Retry.kt:52 ensureActive`；`AvatarStorage` 用 `NonCancellable` + Mutex | 未做全仓竞态审查 |
| RM-064 内存泄漏 | 待验证 | 无 LeakCanary | 依赖真机 |
| RM-065 数据库迁移 | 部分 | Room 迁移链 35→36→…41；`Migration_*` | 受支持历史版本未全量 fixture |
| RM-066 密钥泄露 | 已实现 | `common/util/ExceptionDiagnostics.kt`（不含 message/toString，只留类型、因果链、代码位置）；用例 `common/src/test/.../ExceptionDiagnosticsTest.kt` 断言 secret/path/url 均不出现 | 外部服务日志抽样仍需人工，不影响结论 |
| RM-067 Web 文件安全 | 部分 | `WebApiModule.kt:97-130` 逐请求鉴权；路径校验抽成 `web/WebPathSafety.kt`（穿越写法 / 顶层目录白名单 / 规范化前缀三层）；`AIIconRoutes.buildFallbackSvg` 转义 | 本轮补 `WebPathSafetyTest`、`FallbackSvgTest`（穿越、白名单、符号链接、SVG 转义）；仍未做对外渗透测试 |
| RM-068 Crashlytics | **已修复（本轮）** | 原 `app/build.gradle.kts:13,228` + `build.gradle.kts:7` 引用 Firebase；CI 生成占位 `google-services.json`（无效项目）→ 生产 APK 也无法上报 | 本轮移除 SDK 与插件，见提交 |
| RM-069 废弃代码 | 部分 | 历史清理记录 | 无自动检测（无 `detekt`/未引用扫描） |
| RM-070 Lint 警告 | 待验证 | 历史 263 项 | 本轮无法本地跑 Lint，依赖 CI |
| RM-071 依赖漏洞 | 已实现（本轮） | `.github/dependabot.yml`：gradle / actions / web-ui 三生态分组，AGP 与 Kotlin 仅人工评估 | 首次 PR 需人工复核；无 `dependencyCheck` 扫描 |
| RM-072 自动化回归 | 部分 | `app/src/test` + `androidTest` + `scripts/*.py` | 新修复必须补用例（本轮遵守） |
| RM-073 APK 瘦身 | 部分 | 双 ABI 保留；本轮移除 Firebase 可减体积（待 CI 实测） | 需前后 APK 大小对比 |
| RM-074 CI/CD | 部分 | `daily-build.yml` 编译/单测/Lint；`release.yml` 签名与产物校验 | 权限隔离基本满足 |

## 11 GitHub 与开源建设

| ID | 状态 | 证据 | 缺口 |
|---|---|---|---|
| RM-075 Issue 模板 | 已实现（2026-12-02 去重） | `.github/ISSUE_TEMPLATE/{bug-report,bug-report-en,feature-request,feature-request-en}.yml` + `config.yml`；已删除重复的 `bug_report.yml` / `feature_request.yml` | 模板字段为旧版子集，删除不丢信息 |
| RM-076 PR 模板 | 已实现（2026-12-02 修正门禁命令） | `.github/PULL_REQUEST_TEMPLATE.md`；`pytest` 改为真实可用的 `unittest discover -s scripts` | 本地实跑 123 passed |
| RM-077 贡献指南 | 已实现（本轮） | `CONTRIBUTING.md` | — |
| RM-078 安全反馈 | 已实现（本轮） | `SECURITY.md`（Private advisory 入口 + 边界说明） | 需仓库开启 Private vulnerability reporting |
| RM-079 开发教程 | 已实现（本轮） | `docs/DEVELOPMENT.md`（Debug 用默认 keystore，命令与排障） | — |
| RM-080 自动标签 | 已实现（本轮） | `.github/labeler.yml` + `.github/workflows/labeler.yml`（仅 contents:read、pull-requests:write） | 需仓库预置同名标签 |
| RM-081 依赖更新 | 已实现（本轮） | `.github/dependabot.yml` | — |
| RM-082 使用指南 | 部分 | `docs/MATE_USER_GUIDE.md` 等 | 未按 1.1.8 现状重写 |
| RM-083 RM/RB 差异 | 部分 | `docs/RM_VS_RB.md` 已更新基线 `d26009f9` / `c08d7200` | 逐提交分类与 `RM_VS_RB_FILE_DIFF.md` 仍为 11-22 快照 |
| RM-084 历史架构归档 | 已实现（2026-12-02 真正移入归档） | 5 份 Mate 期文档移入 `docs/archive/`（`git mv`），`MATE_USER_GUIDE.md` / `RM_VS_RB.md` / `ROADMAP_0_5_0.md` 链接同步；`RM_VS_RB_FILE_DIFF.md` 保持原路径不改（记录的是历史提交时的路径） | Python 门禁 123 passed |
| RM-085 台账与路线图 | 部分 | `QUALITY_LEDGER.md`、`OPTIMIZATION_PLAN.md` | 本文件补上真实矩阵 |

## 汇总（本轮审计口径）

| 状态 | 数量 | 说明 |
|---|---|---|
| 已实现 | 15 | RM-027、040、041、044、066、068、071、075、076、077、078、079、080、081、084 |
| 部分 | 60 | 主路径在，验收条件未满足（含 RM-067 只差对外渗透验证） |
| 待验证 | 9 | 需真机 / 双设备 / 真实服务 |
| 未实现 | 1 | RM-033（标注集与基线） |
| 不适用 | 0 | — |

> 计数为本表逐行实测（85 行）。「已实现」不等于「已验收」：RM-068 的编译结论仍需 CI 给出；RM-080 需仓库预置同名标签才真正生效。

## 本轮真正落地的修复

1. **RM-068 移除 Firebase Crashlytics**：仓库从不提交 `google-services.json`，CI 与 Release 都用无效占位项目构建，Crashlytics 在生产 APK 中既不能上报、又常驻 SDK 与网络唤醒。移除插件、BOM、依赖，并加契约测试防止回退。
2. **RM-076–079、081 开源治理补齐**：PR 模板、CONTRIBUTING、SECURITY、开发教程、Dependabot。
3. **RM-082/083/084/085**：更新差异文档 SHA、归档说明、台账与本矩阵。

## 2026-11-29 第二阶段（PR #46）

- **RM-027 转已实现**：`Retry-After` 解析、指数退避加抖动、上限 30s、408/429/5xx 分类重试、4xx 不重试、额度 0/0 直接放弃；重试提示不再把 429 说成"网络已断开"。
- **RM-002 进展**：分页读取函数加上限（20 万节点），超限抛错而不截断——截断后的列表一旦落库就是真删聊天记录。
- 测试：`RetryTest` 11 条、`RetryAfterTest` 8 条、`ConversationNodeLoadingTest` +2 条；CI 1380 passed / 0 failed。

## 未完成与阻塞

- 无真机 → RM-001/002/003/006/007/010/019/021/046/047/059/064 只能保持「待验证」。
- 无真实模型 Key / WebDAV / S3 凭据 → RM-030/031/047 无法端到端。
- 无向量库 → RM-038 仍缺向量召回；RM-033 缺标注集。
- 无 JDK17/SDK 本地环境 → 编译、Lint、JVM 单测由 CI 给出结论，本轮不预填结果。

## 2026-12-01 第三轮补充（PR #74，仅代码与 CI 证据）

| 项目 | 状态 | 证据 | 缺口 |
|---|---|---|---|
| RM-002 长会话性能 | 部分（未勾选） | 生成结束安全裁剪、节点/FTS 尾部增量写入、10,000 节点 Room 分页用例；CI `46646384968` 通过，单测 1409 PASSED，模拟器 `cases=10 failed=0` | 万条真机全操作链、裁剪后滚动/附件、进程恢复、并发写入、PSS/帧率未验收 |
| RM-003 流式 Markdown | 部分（未勾选） | 既有 `StreamingTextSampler` JVM 用例 | 无真机帧率/掉帧/公式闪烁数据 |
| 诊断手动上传 | 已改代码，CI 通过 | `Diagnostics.uploadNow` 需显式确认 + 隐私选择；开发者页二次确认；`DiagnosticsPolicyTest` | 真机 UI 与统计关闭/无网络/凭证失效场景未验证 |

> 本轮不新增任何勾选项，不改变上方“已实现 15 / 部分 60 / 待验证 9 / 未实现 1”的审计口径；上表只记录增量证据。

## 2026-12-03 RM-002 / RM-004 P0（发送后跳回历史）

- **现象**：万条级会话里发送消息，列表跳到一天前的历史，生成结束后又跳回底部（真机录屏确认）。
- **根因**：首屏只加载最近 120 条（`historyStart=9880`），发送前 `ensureFullHistory` 把数组换成全量（`historyStart=0`）。
  `ChatList` 的窗口 `start` 是**本地下标**，换数组后同一个 0 指到了最早一页；同时旧的跟随判断读换数组那一帧的
  `layoutInfo`（此时 LazyColumn 已按 index 0 布局），误判为“用户不在底部”，`sync` 因此拒绝把窗口移回最新页。
  生成结束 `trimHistoryToRecent` 把数组裁回一页，窗口起点被钳回 0，于是又“跳回底部”。
- **修复**：`ChatMessageWindowState.rebaseHistory(historyStart, total)` 用全局下标平移窗口；跟随态只由拖拽/音量键/回到底部决定；
  锚点落在窗口外时窗口跟到锚点页；`jumpToStart` 用一次性标记保证“加载更早”落在新页开头。
- **验证**：JVM `ChatMessageWindowTest` 新增 7 条（100/1000/10000、裁回、前置拼接、读历史不被拽走）；
  模拟器 `ChatWindowScrollRegressionTest` 4 条用真实 `LazyColumn` 断言换数组后首条可见项仍在最近一页。
- **落点**：PR [#165](https://github.com/cs9527h/Rikkahub-M/pull/165) 合入 `c3179b87d`；[CI 47066821983](https://github.com/cs9527h/Rikkahub-M/actions/runs/47066821983) 的 Build（含单元测试、lint）与 Instrumented 双作业通过。
- **未覆盖**：键盘弹出/收起的录屏级验证，以及万条真机上的帧率。

## 2026-12-02 RM-002 专项（裁剪后释放完整快照）

根因：`ConversationSession.trimHistoryToRecent` 只把 `_state` 换成 120 节点窗口，`lastWritten` 仍指向裁剪前的 10,000 节点 `Conversation`。会话对象因此继续持有整份历史，直到下一次 `ensureFullHistory` / `initialize`；「裁剪后释放内存」的验收条件实际没达成。

修复（最小改动，`service/ConversationSession.kt`、`service/ChatService.kt`）：

1. 裁剪时把 `lastWritten` 一并换成同一份窗口 → 会话自身只剩一页；被裁掉的节点不再被引用。
2. 窗口基线只做「有没有改动」的比较，`flush()` 对窗口态仍然拒绝整份落库（原有 `historyComplete` 检查一行未动，既有用例 `windowed history cannot be flushed before full history is loaded` 继续通过）。
3. 重新变成全量的两个入口都恢复全量基线：`ensureFullHistory`（原有）与 `replaceHistoryWindow`（新增，翻到最早一页时窗口已是全量）。
4. `ChatService` 的 `ConversationStore.write` 增加防御：`previous` 若是窗口态直接拒绝。窗口不能当完整快照做差异，否则会把数据库里仍存在的节点连带附件、FTS 行判成「已删除」。

证据：`ConversationSessionTest` 万节点用例（`trimming releases the full node list held by the session` 用 `retainedNodeCount` 这一所有权探针断言 10,000→120，不依赖 GC 与延时）；`MessageNodePagingTest.trimmingTheWindowKeepsAllDatabaseNodesAndNeverWrites`（Room + 10,000 行，裁剪后 `countNodesOfConversation` 仍是 10,000，写入器一次都没被调用）。

剩余缺口（保持「自动化通过但待真机」）：万节点真机 PSS/帧率、裁剪后滚动与加载更早的交互录屏、进程恢复后从窗口继续编辑。

### 关于「窗口态附件保护」的复核（2026-12-02 第二轮）

上一版这里写了一条推测的风险：窗口态 `attachmentReferenceSnapshot` 只覆盖窗口内节点，可能误删更早节点的附件。**按实际调用链复核后，这条推翻了**：

- 运行时附件集合 `protectedLocalFileReferences()` 的唯一消费方是 `AvatarStorage`（`di/RepositoryModule.kt:113` → `AvatarStorage.kt:263/276`），管的是**头像**文件，不是消息附件。
- 消息附件的删除只发生在落库差异 `ChatService.deleteUnreferencedFiles(previous, current)`，而 `Conversation.files` 是由 `messageNodes` 推导的（`Conversation.kt:53-57`）。
- 因此真正的防线是「窗口态不得落库 / 不得作为差异基准」：由 `requireFullHistorySnapshot`（文件级 internal，`ChatService.kt`）拦住，并有 `FullHistorySnapshotGuardTest` 5 例回归（窗口 current、窗口 previous、首次写入、全量对全量、附件文件集合差异）。

结论：不存在「窗口态误删历史附件」的现存缺陷，不再列为残余风险；真正已修的缺陷仍是 `lastWritten` 持有完整快照导致的内存不释放。

## 2026-12-02 第三轮（RM-033 门槛修正 / 全量快照守卫回归）

| 项目 | 结果 | 证据 |
|---|---|---|
| RM-033 评测落地 | 100 条合成标注（10 主题 × 10 问法），Recall@5 报告写 `build/reports/memory-recall/` | `MemoryRecallEvalTest`，CI run 46836539204 |
| 真实差距 | 首次 53% → 修短问法门槛后 **55%**（55/100），目标 85%，仍差 30 个百分点 | 测试输出 `RM-033 Recall@5 = 55.0%` |
| 修的缺陷 | 关键词 ≤6 的短问法要求「正文命中 ≥3」几乎不可能达成（如「界面是用什么搭的」返回空列表），改为正文 2 次、分数下限 6；长查询门槛不变 | `MemoryRecallEngine.score` |
| 全量快照守卫 | `requireFullHistorySnapshot` 提为文件级 internal，5 例回归（窗口 current/窗口 previous/首次写入/全量对全量） | `FullHistorySnapshotGuardTest`，CI run 46835052421 |
| 风险结论更正 | 上一版「窗口态可能误删历史附件」不成立：运行时附件集合只服务头像，消息附件删除只走落库差异且被守卫拦住 | 矩阵同名小节 |

> RM-033 仍是「部分实现」：合成标注不代表真实分布，55% 未达 85%，不勾选。

## 2026-12-02 第四轮（RM-033 召回判定重做）

| 项目 | 结果 | 证据 |
|---|---|---|
| 漏召回主因 | 不是阈值高低，而是「按命中个数」判相关性：查询切出的二元组里混着「入是」「是怎」这类跨词边界噪音，与「迁移」「指纹」同权，长文档占优、短问法命中数不够被整条丢弃 | 45 条漏召回明细（run 46845104215 的测试输出） |
| 改动 | 查询词按在记忆库中出现的份数做 IDF 加权；未出现的词权重为 0，不进覆盖率分母；相关性门槛改为加权覆盖 45%；一条都不命中时最多兜底 2 条弱命中 | `MemoryRecallEngine`，`MemoryRepository.searchRecallWithDiagnostics` 两趟扫描 |
| 语料 | 标注集补 40 条干扰记忆，语料 10→50 份：10 份时「返回前 5 条」有一半概率蒙对，Recall@5 会被语料规模放大 | `MemoryRecallEvalTest.distractorTopics` |
| CI 实测 | Recall@5 **76%（76/100）**、Recall@1 64%、MRR 0.700、空结果 5 条；旧规则在同一语料上的对照值由用例内 `naiveRank` 每次重算并打印 | run 46861166958 测试输出 |
| 仍未达成 | 目标 85%，差 9 个百分点；且合成标注不代表真实分布，RM-033 保持「部分实现」，不勾选 | 同上 |

> 取舍说明：新规则把「一条都不返回」从 30 条降到 5 条，代价是非空结果里首位命中率从 73% 降到约 67%。
> 记忆注入宁可多给两条可能相关的笔记，也不要让模型完全看不到资料；这个取舍写进代码注释，可回退。

## 2026-12-02 第五轮（第八组工程与文档实测）

| 项 | 核查方式 | 结论 |
|---|---|---|
| RM-075 | 列出 `.github/ISSUE_TEMPLATE/` 实际文件并比对字段 | 存在两套重复模板（`bug_report.yml` / `feature_request.yml` 是 `bug-report.yml` / `feature-request.yml` 的子集），已删除重复项，Issue 入口只剩中文/英文各一套 |
| RM-076 | 读模板正文，逐条核对命令 | 模板里的 `python3 -m pytest scripts -q` 在本仓库跑不通（无 pytest 依赖），已改为 CI 实际使用的 `python3 -m unittest discover -s scripts -p 'test_*.py'`；本地实跑 123 passed |
| RM-077 | `CONTRIBUTING.md` 46 行 | 保留，含分支/PR/测试要求 |
| RM-078 | `SECURITY.md` 29 行 | 内容在；仓库 Private vulnerability reporting 是否开启属 GitHub 仓库设置，非代码可验证，保留为待确认项 |
| RM-079 | `docs/DEVELOPMENT.md` 71 行 | 保留，Debug keystore 与常用命令在 |
| RM-080 | `.github/labeler.yml` + `workflows/labeler.yml` | 本轮多次 push 的 `PR path labels` 工作流均 pass（如 run 46861162793），标签链路实际生效 |
| RM-081 | `.github/dependabot.yml` | 每周一组、分组 androidx/kotlin、PR 上限 3；生效与否取决于仓库是否启用 Dependabot，代码侧无更多可验证内容 |
| RM-084 | `git mv` 5 份文档 + 链接同步 | 归档目录此前只有 README、原文仍在根目录（文档与事实不符），本轮真正移入并修链；`RM_VS_RB_FILE_DIFF.md` 按历史记录保留原路径 |

> 结论：RM-075/076/077/079/080/084 属于「文件与工作流可验证」类，本轮已用文件系统与 CI 工作流实际验证，不再挂在「待真机」；
> RM-078/081 的最后一公里在 GitHub 仓库设置里，代码侧无法自证，保留说明。

## 2026-12-02 第六轮（B 组：草稿恢复与编辑取消）

从 #81 里把草稿相关改动单独摘出来（原来和召回评测、裁剪常量混在一个 PR，且与 master 冲突）：

| 变更 | 用户可感知行为 | 测试 |
|---|---|---|
| `ChatDraftSession` 抽出草稿读写策略 | 打了一半的字在切会话、进程被杀后还在；正在编辑历史消息时不被旧草稿覆盖 | `ChatDraftSessionTest`（JVM，6 例） |
| `ChatInputState.beginEdit/cancelEdit` | 点「编辑」不再吃掉输入框里没发的话；点取消会把那句话放回来 | `ChatDraftPersistenceTest`（模拟器） |
| `ChatPage` 的编辑入口与建议点击走新入口 | 同上，避免编辑态残留 | 同上 |
| `ChatVM.deleteConversation` 清草稿 | 删掉的会话不会把草稿带到别的会话里 | `ChatDraftSessionTest` |

> 与 #88 的关系：#88 已单独合并召回评测，本 PR 不含任何召回改动；`ConversationSession.trimHistoryToRecent` 的默认窗口改为复用 `HISTORY_PAGE_SIZE` 常量，行为不变。

## 2026-12-02 第七轮（RM-033 真实旧引擎四组对照 / 有界检索 / 词面归因）

基线：master `1156fe704804074956adb9c3eeeaa568d0d43fe5`，PR #88 HEAD `7f5e09a91139bbf58f91c6d9973a9b1e8b5cc3cd`。
本轮不合并 #81 的评测文件（同文件改动，避免重复合入），只复用其「逐题报告」思路；#87 的漏召回日志继续作为原始证据来源。

### 同语料四组对照（真实 `MemoryRecallEngine.rank()`，非简化复刻）

| 组 | 候选数 | Recall@5 | Recall@1 | MRR@5 | 空结果 |
|---|---|---|---|---|---|
| 旧引擎 1156fe70 | 10 | 55.0%（55/100） | 55.0% | 0.550 | 36 |
| 旧引擎 1156fe70 | 50 | 55.0%（55/100） | 51.0% | 0.530 | 30 |
| 本轮实现 | 10 | 88.0%（88/100） | 86.0% | 0.870 | 3 |
| 本轮实现 | 50 | **85.0%（85/100）** | 72.0% | 0.785 | 2 |

- 旧引擎用 1156fe70 的 `MemoryRecallEngine.kt` 逐字副本（仅改包名/object 名），`naiveRank` 仅保留为「简化对照」，两者成绩不再混用。
- 50 份对照：新命中 30 条、新退化 0 条；逐题明细见 CI 产物 `app/build/reports/memory-recall/{report.json,per-query.tsv,misses.txt}`。

### 24 条漏召回归因（旧基线 76% 时）

| 类别 | 条数 | 说明 |
|---|---|---|
| 词面缺口（目标文档完全没有查询词） | 15（含 5 条空结果） | 如「加字段会不会清库」对「每次改表都要补一条 Migration」；「两个 ABI」对「arm64-v8a / x86_64」 |
| 部分命中但被同词干扰压出前五 | 9 | 如「老用户升级数据会丢吗」被应用更新文档的「升级」抢走 |
| 标签歧义（单列，不当作算法缺陷） | 5 | 「升级」= 应用更新 / 数据库迁移；「校验」= 发版证书 / APK / 恢复；「手势」= 悬浮球手势 / 手势页；「配色」= 主题 / 主题色；「长按」= 悬浮球 / 通知 / 搜索 |

改动：IDF 加权覆盖率（上一轮）、同义扩展表（0.6 权重）、宽泛问题按「实词」判定、`limit<=0/1` 边界、标题去重与引擎一致。

### 泛化验证（未参与调参的 holdout）

| 类别 | 结果 | 说明 |
|---|---|---|
| 同义改写 | 10/16 | 未参与同义表设计，是 85% 的主要水分来源 |
| 相似主题 | 6/6 | 数据库/更新、备份/恢复、主题/无障碍等 |
| 无答案 | 0/4 返回空 | 引擎刻意用弱命中兜底，宁可给两条也不返回空；对「无答案」场景是已知取舍 |

> 结论：**85% 只在合成标注集上成立**，holdout 同义改写 62.5%，真实用户分布未验证。RM-033 仍是「部分实现」，不勾选。

### 有界检索与一致性

| 项目 | 结果 | 证据 |
|---|---|---|
| 内存有界 | 两趟分页：第一趟只累计文档频率，第二趟有界维护候选；峰值候选 ≤ limit+2+4，决策样本 ≤ 64 | `MemoryRecallBoundedTest`（100/1,000/10,000 份） |
| 取消/并发 | 每页 `ensureActive()`；分页期间删除的记忆不返回且有 `FILTERED_DELETED` 决策；更新在下一轮生效 | 同上 |
| 评测与聊天一致 | 仓库路径与 `rank()` 共用打分/同分/标题去重；`limit=0/1` 不再吐两条 | `MemoryRecallBoundedTest`、`MemoryRecallEngineTest` |
| 诊断可解释 | `RecallResult.decisions` 记录 returned / filtered / weak / broad / deduped 及原因 | `report.json` 同级产物与单测 |

### 证据来源

- 旧基线 CI：run `46863010407`（success），产物 `CI-unit-results`、`CI-memory-verification`。
- 本轮本地四组：真实旧引擎副本 + 本轮实现，同 fixture、同 `updatedAt`、同排序；原始逐题结果随报告提交。
- 本轮 CI：run `46884646345`（success，PR #91），产物 `CI-unit-results`（15605616960，1489 tests / 0 failed）与 `CI-memory-verification`（15607531135，含 `build/reports/memory-recall/report.json`）；环境 ubuntu-latest / Temurin 17 / API 35。
- 源码残留「77%、差 8 个百分点」已更正为「76%、差 9 个百分点」；本表新增指标为 85%，与目标的差距为 0（仅合成集）。

## 2026-12-02 第八轮（全量开发：引用 / 备份凭据 / 费用 / 背景暂停）

本轮与并行合入的 #91、#92、#78、#93、#94 一起，把「记忆单模块」之外的剩余计划继续推进。
本表只记录本轮新增证据，不重写历史结论；勾选以 `OPTIMIZATION_PLAN.md` 为准。

| ID | 状态 | 本轮证据 | 仍未满足 |
|---|---|---|---|
| RM-002 | 部分 | #94：搜索结果带 `messageId` 跳转，命中分支被选中，而不是节点默认分支 | 万条真机全操作链、附件、帧率 |
| RM-008 | 部分 | #97：`MeshGradientBackground` 改用 `Animatable`，只在 `Lifecycle.RESUMED` 推进；不可见时冻结相位，回前台连续；每圈对 2π 取模 | 真机掉帧/功耗对照 |
| RM-016 | 部分 | #95：消息菜单「引用」整条 + 分段气泡长按引用该段 + 输入框引用条 + Markdown 引用块；`ChatInputQuoteTest` 6 例 | 任意文本选区（目前是整段）；真机手势 |
| RM-026 | 部分 | #96：`Model.pricing` 四档单价 + USD/CNY/EUR；统计页按币种汇总；缓存读/写分桶计价；`UsageCostTest` 5 例 | 推理 Token 未单列（上游 usage 无独立字段） |
| RM-031 | 部分 | #92：OkHttp 拦截器断言真正发出的请求体；两次序列化逐字节一致；记忆只追加到最后一条用户消息；工具顺序稳定；Claude system 在顶层；私密请求不再逐条打印消息 | 真实 API 20K/40K/50K 对照 |
| RM-045 | 已实现（本轮） | #95：`excludeCredentialsFromBackup` 默认 false，保持 0.9.16 以来带凭据的行为；本机导出/WebDAV/S3 统一；旧设置反序列化与凭据剔除有 JVM 用例 | 换机恢复真机 |
| RM-052/053/060 | 部分 | #78：月度上游审查记录 upstream head `17739023`，逐提交分类；`a45e4367`、`27f123da` 判为 already-present | 新的上游 feature 未合并 |
| RM-033 | 部分 | #91 合成集 85%，holdout 同义改写 10/16、无答案 0/4 返回空 | 真实用户分布；计划书勾选已撤回 |

### 验收口径修正（RM-033）

计划书此前把 RM-033 勾为完成，与本矩阵「85% 仅合成集、不勾选」冲突。
本轮统一为：**保留 85% 合成集成绩与 holdout 真实结果，但不勾选**；完成率按计划书重新统计为 13/85（15.3%），
其中撤回 RM-033、新增 RM-045。

### 本轮 CI

- #95：run `46929780159` success，含单测、`assembleGithubDebug`、Android lint、模拟器 migration 用例。
- #96：run `46923174435` success（单测、benchmark 编译、Debug APK）。
- #97：PR CI success（单测 + Debug APK）；合并后由 master CI 覆盖。
- master `938b80b9`：run `46927274827` success。


## 2026-12-03 第九轮（全量开发与验收加速）

本轮与并行合入的 #99（CI 并行 job）、#100（最终请求体覆盖矩阵）、#101（Gemini 思考参数）一起推进。
本表只记录本轮新增证据；勾选以 `OPTIMIZATION_PLAN.md` 为准，避免两处口径再次分叉。

| ID | 状态变化 | 本轮证据 | 仍未满足 |
|---|---|---|---|
| RM-017 | 部分 → **已勾选** | #103：`UIMessage.interrupted` 落库；`planFailedStepResume()` 截到最后一个已执行工具；有未执行工具时拒绝复用（结果未知，防重复副作用）；`AgentLoop` 依 `isExecuted` 跳过重放；`FailedStepResumeTest` 7 例；入口「从失败步骤继续」只在中断消息上出现 | 真机断网/杀进程后的手势复测 |
| RM-026 | 部分 → **已勾选** | #102：`TokenUsage.reasoningTokens`（completion 子集）；OpenAI Chat/Responses、Gemini 解析；Claude 无独立字段记 0；DB 42→43 + 迁移用例；`ModelPricing.reasoningPerMillion`，计费拆分不重复；`UsageCostTest` 8 例、`UsageRecorderTest` 落库断言 | 真实账单金额未核对（无 API Key） |
| RM-043 | 部分 → **已勾选** | 验收复核：`PendingRestoreTest` 覆盖设置写入失败回滚、取消回滚并重抛、日志写入失败、断电后继续、仅文件恢复；`BackupManager.stageRestore` 先暂存再 `publish` | 解压中途断电的真机注入仍未做 |
| RM-070 | 部分（未勾选） | 实测基线 0 error / 281 warning / 3 hint；修复 161 条排印告警后 120 warning / 3 hint；分类与后续批次见 `docs/audit/2026-12-03-lint-baseline.md`；未关闭规则 | `PluralsCandidate` 37、`UnusedResources` 17、`UseKtx` 17 等剩余 120 条 |
| RM-025 | 部分（未勾选） | 复核：消息统计只展示 Provider 真实 usage，缺失时只显示耗时，不补 0 不估算（`ChatMessageNerdLine`） | 计划要求「真实与估算区分」，当前没有估算值可区分 |
| RM-042 | 部分（未勾选） | 复核：备份写入与恢复均为 64KB 流式，不整包进内存；清单含逐文件 SHA-256/CRC/大小/路径校验 | 200MB 与 1GB 实测未做（需模拟器/真机长时任务） |
| RM-015 | 已实现待真机 | 复核：折叠/展开、行号、自动换行、横向滚动、复制、大代码预览均已在 `HighlightCodeBlock` 实现 | 长代码滚动帧率未实测 |
| RM-002 | 部分 | 复核：搜索已有 scope（当前助手/全部助手）与排序；#94 命中分支定位 | 时间/角色筛选与万条真机全链路未做 |
| RM-073 | 部分（未勾选） | 实测 debug APK `61,225,430` 字节（约 58.4 MiB），来自 master CI 产物 `CI-debug-apk`，作为后续瘦身对照基线 | 本轮未做体积裁剪 |
| RM-020 | 未实现 | 复核：源码无 `WindowSizeClass`/双栏布局 | 平板/折叠屏/横屏布局未开发 |

### 本轮验收口径

- 新增勾选 3 项（RM-017、RM-026、RM-043），正式勾选 **16 / 85 = 18.8%**。
- 不把「代码已实现、只差真机」的项目提前勾选；相关项统一标注「已实现待真机」。
- 本轮未再次调整 RM-033：合成集 85% 与 holdout 结果保持不变，不勾选。

### 本轮 CI 与产物

- #102 `47016728540` success：单测、benchmark 编译、Debug APK、lint、模拟器（含 42→43 迁移）。
- #103 `47021839617` 修复 schema 后 success：单测 7 例新增，模拟器 `cases=18 failed=0`。
- #104（排印/lint 文档）构建与模拟器均 success；修复后 lint 0 error / 120 warning / 3 hint。
- master `badb1fbc`：合并 #103 后触发，包含 43 号 schema。
- APK 基线：`CI-debug-apk` 61,225,430 bytes。

### 真实阻塞

- 无真实 API Key：账单金额、缓存命中计费、推理 Token 实际扣费只能代码级验证。
- 无真机：断网局部重试手势、200MB/1GB 备份、长代码帧率、折叠屏/平板布局、TalkBack。
- CI 的 instrumented job 只在 PR 事件运行；master push 会跳过，迁移用例回归依赖 PR。

## 2026-12-03 第十轮收尾（全量开发）

基线 `4232b910e4c6557133899d52084cb9e4631f559b`，至本轮收尾 master 累计合并 **86 个 PR**。下表只记本轮新增的勾选与状态变化；勾选仍以 `OPTIMIZATION_PLAN.md` 为准，避免两处口径分叉。

| ID | 状态变化 | 本轮证据 | 仍未满足 |
|---|---|---|---|
| RM-012 | 未勾选 → **已勾选** | #133：移除设置首页与关于页重复的「联系作者」，关于页入口、快速入门与分享保留 | — |
| RM-016 | 未勾选 → **已勾选** | #116 完整保留段落引用原文；#152 支持消息内任意选区引用，`SelectedMessageQuoteTest` / `ChatMessageSelectionQuoteTest` 含跨段落选择 | 真机长按拖拽手感 |
| RM-024 | 未勾选 → **已勾选** | #129 保留账号元数据与手动选择的能力；#200 能力推断含音频/视频；编辑页可手动覆盖 | — |
| RM-034 | 未勾选 → **已勾选** | #137：仅确认合并时追加新来源，不重复正文；版本过期不写、相同来源重试不新增；`HistoryMemoryDuplicateSourceTest` | — |
| RM-035 | 未勾选 → **已勾选** | #158：`memory_append` 写前检测否定相反 / 数字不一致 / 近乎同文，命中返回旧条目与 `current_version`，要求先读再 `memory_str_replace`；`MemoryConflictDetectorTest` 9 例 | 整文件覆盖仍只由 `if_version` 保护 |
| RM-037 | 未勾选 → **已勾选** | #197：`MemoryFile.confirmedAt` 解析 frontmatter `confirmed`，超 180 天在记忆管理与详情页提示「待确认」，点击写回确认日期，只提示不停止召回；`MemoryFileTest` +5 例 | 真机 UI 未验收 |
| RM-050 | 未勾选 → **已勾选** | #119 批量清理基于固定预览快照，执行前复核引用，无法确认的保留并计数；#228 补引用检查与安全清理 | — |
| RM-051 | 未勾选 → **已勾选** | #125：typed SETTINGS 归档发布暂存前确认头像/背景在包内，旧无清单备份兼容；#221 避免恢复时误绑本机同名头像；JVM 8 例 + 合成恢复 | — |
| RM-065 | 未勾选 → **已勾选** | #146 `FullMigrationMatrixTest` 对 1..43 每个起点用该版本 schema 建库并以生产 `AppDatabaseFactory` 升级，断言 22 张表、会话标题保留、`integrity_check` 通过；#126 加 schema 门禁 | 真机升级路径未测 |
| RM-020 | 未实现 → **部分（已实现待真机）** | #148 先落纯函数 `ChatAdaptivePolicy`；#244 把断点下调到 M3 medium **600dp**：≥600dp 常驻双栏，列表栏 600–839dp 取窗口 34%（夹 240–320dp）、≥840dp 从 360dp 起按字号加宽，不变量为 ≤45%/≤480dp 且正文 ≥320dp；折叠屏跨容器切换时把概览/附件面板/删除确认提到 `ChatPage` 外层、多选提到 `ChatPage` 作用域，展开不再自己关掉；`ChatAdaptivePolicyTest` 含 599/600dp 断点、折叠屏 673/720dp、平板 840/1024/1280dp、200% 字号与 600→1600dp × 5 档字体缩放扫描断言 | 折叠屏真机形态（铰链避让）、多窗口分屏极端尺寸、`androidTest` 形态切换用例 |
| RM-021 | 部分 → 部分（已有代码） | #143 导出工具栏读屏名称；#148 会话行 `selected` 语义与本地化描述；#219 48dp 命中区域 + 200% 字号用例 | TalkBack 全量手势未走查 |
| RM-019 | 部分 → 部分（已有代码） | #140 请求日志 JSON 明暗对比度；#230 深色模式对比度按 WCAG 计算，修代码块/引用块/选中态，`DarkContrastTest` 守住 3:1 与 4.5:1 | 全页面截图比对未做 |
| RM-015 | 已实现待真机 | #110 手动折叠并保留完整代码复制；#217 复制反馈、未知语言降级、折叠行数 | 长代码滚动帧率未实测 |
| RM-042 | 部分 | #155 在新主线复测 200 MiB / 1 GiB；#159 留存复测证据并移除一次性门禁 | 跨设备恢复仍需两台真机 |
| RM-047 | 部分 | #151 保留 WebDAV 目录探测原始错误；#160 S3 上传保留状态码；#232 瞬时失败重试与错误分类 | 断网/空间不足/认证失效注入未做 |
| RM-070 | 已勾选（本轮继续治理） | #106/#157/#164 修复无用资源、Trace/流泄漏、SharedPreferences KTX、SAF 流关闭；Lint 120 → **68**（0 error / 68 warning / 3 hint） | 剩余 68 条：`PluralsCandidate` 38 等文案/品牌决策项 |
| RM-072 | 部分 | #223 修好模拟器内联 `if` 被拆行导致的集体红灯；#224 修 PR 路径标签工作流 `startup_failure`；#249 加契约用例守住 emulator `script` 逐行自包含 | 85 项逐项自动化核对脚本未做 |
| RM-080 | 部分 | #224 修 PR 路径标签工作流永久 `startup_failure` | 标签规则与实际路径仍需一轮真实 PR 验证 |

### 本轮验收口径

- 新增勾选 9 项（RM-012/016/024/034/035/037/050/051/065），正式勾选 **33 / 85 = 38.8%**。
- 「代码已实现、只差真机」的项目一律不勾选（RM-011/018/019/020/021/046/049 等），在本表标注为「已实现待真机」或「部分」。
- 记忆冲突检测（RM-035）有意「宁可漏报不误报」：只在追加路径拦截，命中即要求模型先读再改，不做静默合并。

### 本轮 CI 与产物

- 单测：`1634 tests / 0 failures / 0 errors`（run `47065605876` 的 `CI-unit-results`）。
- Lint：`0 errors / 68 warnings / 3 hints`（同一 run 的 `CI-lint-results`），未关闭任何规则、未批量 suppress。
- 模拟器：`CONNECTED_TEST_EVIDENCE cases=11 failed=0 errors=0`，含 `MessageNodePagingTest` 万条窗口与 42→43 迁移。
- 大备份实测（master `75c962d`，dispatch `47057040818`）：200 MiB 导出 8401 ms / 暂存 1116 ms / 应用 35 ms；1 GiB 导出 38525 ms / 暂存 8866 ms / 应用 39 ms；ZIP 1,074,075,635 B，全程 64 KB 流式。
- Debug APK：`63,067,582` 字节；dex 48,811,322 B（77.7%，39 个、75,972 类）、so 6,045,091 B（9.6%）、res 3,483,680 B（5.5%）、assets 1,667,086 B（2.7%）。

### 真实阻塞

- 无真机：平板双栏、折叠屏展开/折叠、多窗口、TalkBack 全量手势、键盘动画、万条长会话全链路、1 GiB 备份峰值内存。
- 无真实 API Key：账单金额、缓存命中计费、推理 Token 实际扣费；备用模型切换后的重复扣费同样只能代码级验证。
- 无两台设备：跨设备恢复、200 MB / 1 GB 远端恢复。
- 传递依赖漏洞覆盖仍为空（RM-071），Dependabot 在本仓库关闭。
