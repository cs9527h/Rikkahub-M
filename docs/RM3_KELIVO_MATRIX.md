# Rikkahub-M 3.0 与 Kelivo 全量对标矩阵

> 性质：**只读对标调查**。本文件不修改生产代码、不创建分支、不发布 APK，也不构成任何 RM3 编号的验收证据。
> 调查日期：2026-12-09（UTC+8）。判定口径为“固定源码树中的生产链路存在性”，未构建、未运行、未真机、未真实 API。

## 0. 固定快照与可比性

| 项 | Rikkahub-M（RM） | Kelivo |
|---|---|---|
| 仓库 | `cs9527h/Rikkahub-M` | `Chevey339/kelivo` |
| 固定提交 | `feat/rm-3.1-full@1efb01428`（`master@1b1da22fc` 之上 13 个文件，集中在 ProjectArtifact） | `18c00a3cf6f36ff4e5bcefcd40ff2f5485abdfe5` |
| 版本 | `versionName 3.0.0` / `versionCode 106`（`app/build.gradle.kts:34-35`） | `pubspec.yaml` `1.3.9+92` |
| 技术栈 | Kotlin + Jetpack Compose + Material 3 Expressive；Room/DataStore；15 个 Gradle 模块（`settings.gradle.kts:37-52`） | Dart/Flutter + Provider + Drift(SQLite) + Hive；26 个 `lib/features` 域 |
| 规模 | — | 5,809 个受版本控制文件，其中 3,829 个 `.dart`；直接依赖约 109 条，`pubspec.lock` 解析约 323 个包 |
| 平台 | 单一 universal APK，`arm64-v8a` + `x86_64`，`minSdk 26`（`app/build.gradle.kts:32,40`） | Android/iOS/macOS/Windows/Linux；Android 三 ABI（含 `armeabi-v7a`），README 标 Android 7.0+ |
| 许可证 | AGPL-3.0（上游继承） | 根 `LICENSE` 为 AGPL-3.0；vendored 子包多为 MIT；Syncfusion 三件套为 pub.dev hosted、仓库内无许可证文本 |
| 体积口径 | 3.0.0 APK 19,725,365 B；CI 硬门禁 25,000,000 B | 多平台 Flutter 包，本机未测量，**不可直接对比** |

**可比性声明**：两者技术栈、平台数量、ABI/最低版本政策均不同。下文比较的是“产品面是否存在真实生产链路、交互与信息架构是否成熟”，**不是**性能、体积、稳定性或体验优劣的实测结论；任何“超越/领先”只用于描述能力覆盖或工程约束，不代表同一口径下的产品质量结论。

**判定等级（RM 侧）**

| 标记 | 含义 |
|---|---|
| ✅ 完整 | 真实用户入口 → 服务/持久化 → 至少 JVM 测试，链路可追 |
| ◐ 部分 | 有生产代码但只覆盖部分子能力，或缺关键边界（持久化、取消、隔离、可观测） |
| ○ 底层无入口 | 模型/工具/服务存在，但没有可达 UI 或未接入生产召回/执行路径 |
| ✗ 无 | 全仓检索未找到对应模型、入口或测试 |

---

## 1. 覆盖清单：20 个产品面

用户列出的 15 个指定产品面全部覆盖：其中“页面结构”与“信息架构”合并为第 1 行，因此带 ★ 的共 14 行 = 15 个指定面；另加 6 个跨面主题（第 3/4/6/14/19/20 行），合计 20 个面。

| # | 产品面 | 对应 RM3 编号 | 本章节 |
|---|---|---|---|
| 1 ★ | 页面结构与信息架构 | 001、031 | §2.1 |
| 2 ★ | 聊天体验 | 002–010 | §2.2 |
| 3 | 上下文、压缩与 Prompt Cache 产品化 | 011–020 | §2.3 |
| 4 | 长期记忆 | 021–030 | §2.4 |
| 5 ★ | 工作空间（文件/环境/终端/沙箱） | 031–035、041、046 | §2.5 |
| 6 | 项目化、任务与成果 | 031、036–040、047 | §2.6 |
| 7 ★ | 浏览器 | 071–077 | §2.7 |
| 8 ★ | 自动化任务 | 081–090 | §2.8 |
| 9 ★ | GenUI | 091–096 | §2.9 |
| 10 ★ | 媒体创作 | 098–100 | §2.10 |
| 11 ★ | 文档与文件编辑/预览/生成 | 043、097 | §2.11 |
| 12 ★ | 模型供应商管理 | 101–103、105–107 | §2.12 |
| 13 ★ | 多密钥管理 | 104 | §2.13 |
| 14 | 协议、账本与成本 | 101、108–110 | §2.14 |
| 15 ★ | MCP | 061–065 | §2.15 |
| 16 ★ | Skills | 066–070 | §2.16 |
| 17 ★ | 手机操作 | 078–080 | §2.17 |
| 18 ★ | 设置与交互细节 | 001、112、116 | §2.18 |
| 19 | 备份、迁移、更新与统计 | 109、118、119 | §2.19 |
| 20 | 工程、许可证与发布 | 111、112、115、119 | §2.20 |

---

## 2. 逐面对标矩阵

### 2.1 页面结构与信息架构

| 能力点 | Kelivo（`18c00a3`） | RM（`1efb01428`） | 判定 |
|---|---|---|---|
| 路由组织 | 无集中路由表，`Navigator.push` + 弹层分散在各 feature（`lib/main.dart:1585-1590` 仅做平台分流） | 集中 `NavDisplay` 注册：`RouteActivity.kt:361,418,447`，工作区子路由 `:700-730` | **RM 更可控**；Kelivo 新增页面需多点手工接入 |
| 移动端主结构 | 左侧抽屉（6 个可配置条目：搜索/媒体/历史/收藏/翻译/存储）+ 单聊天主体，无底部 Tab（`lib/core/models/sidebar_layout.dart:5`） | `ChatDrawer` + 单聊天主体；设置 5 组；扩展中心聚合记忆/快捷消息/提示词/技能/工作区（`SettingPage.kt:213-315`、`ExtensionsPage.kt:60-86`） | 同级；RM 的“扩展中心”聚合更集中 |
| 抽屉/导航可定制 | 条目 `show/more/hidden` 三态 + 多套布局预设/图标风格（`sidebar_layout.dart:7-44`） | 未见抽屉条目自定义 | **Kelivo 领先**（体验项） |
| 桌面/大屏形态 | 5 个主 Tab + 可关闭侧面板（话题/文件/网页/预览）（`desktop_tab.dart:5`、`side_panel_tab.dart:4`） | 无平板/桌面专用多面板布局 | **Kelivo 领先**；RM 的 116 只覆盖折叠屏/横屏排版 |
| 信息架构缺陷 | 移动端“存储”条目点击为空 `break`（`side_drawer.dart:1951-1952`），与桌面“存储”Tab 不对齐 | 设置/扩展/工作区三处都能进入文件相关页，入口职责有重叠 | 双方都有入口重复问题 |
| 入口可达性 | 设置内搜索可直达 30+ 目的地（`settings_search_navigation.dart:42-63`） | 设置页无页内搜索 | **Kelivo 领先** |

### 2.2 聊天体验

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 消息版本/分支 | 版本切换器（上一版/下一版 + 序号）、消息级 fork、删除当前/其他/全部版本（`chat_message_widget.dart:1384-1388,2226`；`message_more_sheet.dart:31-36,241-247`） | 节点内备选消息 + 分叉成新会话，有 JVM 测试（`Conversation.kt:12-30`、`ConversationForkTest.kt`） | 同级；RM 缺“任意深度树 + 跨分支对比”，Kelivo 缺集中路由下的分支导航 |
| 定点重生成 | 可指定消息重生成，按设置决定是否截断后续（`chat_actions.dart:1592,1664-1666`） | 有重生成/重试，未见“可选保留后续消息”的确认策略 | **Kelivo 略领先** |
| 多模型并行回答（004） | 未找到并行多流生产入口 | 单会话单 Job（`ChatVM.kt:93`），仅 `fallbackModel` 串行故障转移（`ChatRequestFactory.kt:261-279`） | **双方均无**，不是 Kelivo 强项 |
| 对话内切换模型（005） | 模型选择 sheet + 会话配置 | `setChatModel` 落会话配置（`ChatVM.kt:222`）；**无上下文/视觉/工具能力不兼容拦截** | RM 有链路、缺护栏 |
| 发送队列（006） | 未见队列 UI；重生成走 claim/状态机防重入 | 队首编辑/移除/暂停恢复 + JVM 测试（`ConversationInbox.kt`、`ConversationInboxTest.kt`）；**队列为内存态，进程死亡即丢** | RM 有、但持久化缺陷明显 |
| 代码/长文独立编辑（007） | 聊天内整页编辑 + vendored `re_editor`（`message_edit_page.dart`） | 只有只读代码块预览（`CollapsedCodePreview.kt`），输入栏全屏编辑器不等于消息编辑器 | **Kelivo 领先** |
| 选区局部改写（008） | 未见 | 未见 | 双方均无 |
| 连续语音（009） | `speech_to_text` + TTS + 语音页 | `VoiceSessionController.kt:55-162` 状态机 + 多家 ASR/TTS；缺真机中断/授权证据 | 同级，RM 有明确状态机 |
| 全局搜索与快捷命令（010） | 会话内查找条 + 全局会话搜索；无命令面板 | 跨助手/当前助手两档搜索（`SearchVM.kt:23-28`）；**无斜杠命令/命令面板**，范围不含工作区/记忆 | 双方都缺命令系统 |
| 流式渲染一致性 | 协议无关事件流，按 id 定位 part，非流式同 handler（`docs/ai-stream.md:8,17,35`） | 四协议各自序列化 + 统一 AgentLoop 事件；未见“交错到达按 id 定位”的正式契约文档 | **Kelivo 在协议契约文档化上更成熟** |
| 消息操作菜单 | 收藏、选择复制、复制源 Markdown、分级删除、编辑、fork（`message_more_sheet.dart:31-36`） | 复制/引用/编辑/重生成/分叉/重试/翻译/删除（`ChatMessageActions.kt`），无“选择复制/复制源 Markdown” | **Kelivo 细节更全** |

### 2.3 上下文、压缩与 Prompt Cache 产品化

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 统一装配（011） | 单一 `ChatApiService` 分派，四协议解码强类型（`chat_api_service.dart:60,458`） | `ChatRequestFactory` 统一装配，四协议仍各自序列化，靠前缀回归对齐（`ChatRequestFactory.kt:224,370`） | 同级；RM 缺字段级跨协议契约 |
| 自动压缩（012） | `compression_engine/planner` | 按 `contextLength * threshold` 触发，压缩请求复用系统前缀（`ChatService.kt:1416-1560`） | 同级；RM 有缓存友好设计 |
| 手动压缩策略（013） | 压缩规划器可选范围/模型 | 弹窗可填保留条数与附加指令；**无模型/阈值/取消**（`CompressContextDialog.kt`） | **Kelivo 领先** |
| 摘要编辑与重建（014） | 独立摘要编辑页（`context_summary_editor_page.dart`） | 无（摘要只作检查点写入） | **Kelivo 领先**，RM 缺 |
| 撤销压缩（015） | 有原历史保留 + 编辑页 | 原节点保留但无回切入口（`undoCompress` 无命中） | RM 有数据、无产品入口 |
| 上下文诊断（019） | 上下文使用页 + 占用展示（`context_usage_service.dart`） | 用量面板有占用率/缓存读写（`MessageUsagePanelModel.kt:24-40`）；**首个前缀差异只在 DEBUG 日志**（`ChatRequestFactory.kt:442-449`） | **Kelivo 领先**（产品化） |
| Token 分项预算（017） | 请求级用量六段拆分（`token_usage.dart`） | 请求级 + 记忆预算；**无图片/附件/工具结果分项预算** | 双方均未做“分项超限动作” |
| 稳定缓存前缀（018） | 未见同口径公开证据 | 系统提示固定 + 召回消息后置 + 问题逐字保留 + 四协议前缀回归（`ChatRequestFactory.kt:439-441`、`PromptPrefixAudit.kt`、`PromptCachePrefixTest.kt`） | **RM 结构性领先**，但只是客户端可控部分 |
| 真实 API 基准（020） | 未见真实缓存命中/费用公开记录 | 基准测试被凭据门控且用拦截器合成（`MemoryPromptCacheRealApiBenchmarkTest.kt`）；文档自陈“无真实命中数据”（`MEMORY_PROMPT_CACHE.md:108`） | **双方都缺真实证据** |

### 2.4 长期记忆

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 作用域 | 全局画像 + 助手记忆，未见项目/会话四层 | 五态作用域 GLOBAL/ASSISTANT/PROJECT/SESSION/SHARED（`MemoryScopes.kt:8,52-65`）+ 跨项目隔离矩阵测试 | **RM 明显领先** |
| 分类与标签 | `memory_entries_page` 条目管理 | 候选带 category/subject/fact，但**无独立标签模型/编辑/筛选 UI**（`HistoryMemoryCandidate.kt`） | **Kelivo 展示层更完整**，RM 数据层更细 |
| 来源/时间/置信度 | 轨迹页可看来源 | 来源会话/消息/时间有，**无数字置信度、无变更时间线**（`HistoryMemoryEntities.kt`） | 各有缺口 |
| Embedding | `embedding_api_service` 远端嵌入 | 默认本地词面哈希向量（**非神经 embedding**），远端可选，关闭退化为纯关键词（`MemoryRepository.kt:127`、`MemoryEmbeddingWiring.kt:34-61`） | **Kelivo 的嵌入默认更“真”**；RM 需补神经向量与回退测试 |
| 混合召回 | 未见同口径评测 | 关键词+向量+重要度+时间融合（`MemoryRecallEngine.kt:193,319,341`）+ 混合盲测 | **RM 领先** |
| 合并/冲突/回滚 | `memory_pipeline` 未见冲突回滚 | 近重复/否定/数值冲突拒绝 + 乐观锁 + 批量撤销前后哈希（`MemoryConflictDetector.kt:31,84-89`、`MemoryBulkUndo`） | **RM 领先** |
| 遗忘与重要度 | 设置页保留策略 | importance 0..5 + 价值门槛；**无可配置遗忘/重要事实保护规则**（`MemoryFile.kt`、`MemoryValueGate.kt`） | 双方都弱 |
| 后台整理/做梦 | `memory_pipeline` | 轮数/空闲/切后台/离开会话/启动补跑多触发 + 串行保活（`MemoryConsolidationScheduler.kt:121,139,167,172,180`） | **RM 领先** |
| 召回解释与纠正 | `memory_trace_page`、`memory_entries_page` | 阶段/原因/过滤原因落库（`MemoryRecallRecord`）；**纠正入口分散**，无统一纠错面板 | **Kelivo 体验更集中** |
| 独立评测 | 未见公开标注集 | 多份无重叠标注集，Recall@1/@5、MRR、无答案误召回（`Rm033IndependentEvalTest.kt`、`Rm033IndependentCorpus.kt`） | **RM 结构性领先**；缺千条规模与延迟 |

### 2.5 工作空间（文件 / 环境 / 终端 / 沙箱）

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 顶层实体 | `Workspace`（managed/linked），会话靠 `WorkspaceBinding` 绑定（`workspace.dart:3`、`workspace_binding.dart:5-20`） | `WorkspaceEntity` + `WorkspaceRepository`；助手/会话绑定工作区（`WorkspaceEntity.kt:39`、`ConversationEntity.kt:46-47`） | 同级，都**没有“项目”实体** |
| 文件树/预览 | 文件浏览器 + 6 类预览（图片/Markdown/HTML/代码/CSV/二进制） | FILES/LINUX 两区浏览、图片/SVG/HTML 预览（`WorkspaceDetailPage.kt:1104`） | 同级；RM 无页内搜索/容量统计 |
| 文件操作 | 创建/写/移动/重命名/删除/原子发布 | 写/导入/导出/删除（`WorkspaceBackend.kt:28,31,42`）；**无移动/重命名/新建目录/原子写** | **Kelivo 领先**（RM3-035 缺） |
| 编辑器 | 文本编辑器草稿 keep/save/discard/copy/reload + 快照原子发布（`workspace_text_editing.dart:23,163-174`） | `WorkspaceFileEditorPage.kt` 仅 FILES 文本可编辑，保存直接覆盖 | **Kelivo 领先**（RM3-038） |
| 环境管理 | rootfs 来源/磁盘占用/挂载/环境变量独立页（`core/services/sandbox/*`、`environment_page.dart`） | PRoot + `RootfsInstaller`，无环境管理 UI | **Kelivo 领先**（产品化） |
| 终端 | PTY 会话、OSC 1337 协议、会话标签（`terminal/osc_1337.dart`） | PRoot 终端 + **SSH 终端**（`WorkspaceTerminalPage`、`workspace/.../ssh/SshConnection.kt`） | 各有强项：Kelivo 终端协议细节、RM 远程 SSH |
| 远程执行 | 无 SSH；桌面走本机 shell | SSH 密码/私钥、主机指纹、未知主机拒绝、ProxyJump、退出码（`SshConfig.kt:15-43`、`SshConnection.kt:103-131`） | **RM 独有优势** |
| 命令安全 | 工作区工具 `shellNeedsApproval`、`disabledTools` | 不继承宿主环境、固定 PATH/HOME/TMPDIR、路径必须落在允许根、提权命令拒绝（`WorkspaceCommandPolicy.kt:55,71,103,155`）+ 测试 | **RM 更强**；但**未封网络出站** |
| Web App 沙箱 | `NAME.app.html` 单文件应用 + 文件桥（readJson/saveJson/readFile/writeFile，2 MiB、8 段、拒穿越/符号链接）+ 禁网络/帧（`docs/workspace-web-apps.md`） | 无 | **Kelivo 领先**，RM 无对应能力 |

### 2.6 项目化、任务与成果

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 项目实体/首页 | 无 Project 实体，Workspace 即最高单位 | 无聚合项目首页；`WorkspacePage/WorkspaceDetailPage` 只有 BASIC/FILES 两 Tab（`WorkspaceDetailPage.kt:149-150`） | **双方均无**；RM3-D 是 RM 自研 |
| 任务清单（036） | 未找到任务实体 | `ProjectTask` OPEN/DONE，JSON 持久化 `.rikkahub/project-tasks.json`，`ProjectTaskBoardPage` + JVM 测试（`ProjectTaskRepository.kt:17-42`），已有 CI/仪器化证据 | **RM 独有**，但仅两态、无依赖/关联 |
| 成果管理（037） | 未见成果版本 | 文本成果 + 版本链 + SHA-256 快照（`ProjectArtifact.kt:18-40`、`ProjectArtifactRepository.kt:32-86`） | **RM 独有**；二进制只登记不回滚 |
| 文件版本回滚（038） | 快照原子发布 + 冲突检测（Web App 桥） | 普通文件无版本历史；成果快照可预览校验**不可回写** | **Kelivo 在文件层更稳** |
| 模板复制/迁移（039） | 未见 | 未见 | 双方均无 |
| 聚合与联动（040） | 工作区绑定 + 侧面板文件标签 | 数据层按 workspaceId 关联会话/助手/任务/成果/记忆；**无聚合视图** | 双方都缺端到端视图 |

### 2.7 浏览器

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 浏览器工作区（071） | 独立 `BrowserService` + 主页面 2,695 行 + 会话级标签（`browser_page.dart`、`browser_service.dart:22`） | ✗ 只有通用 `Screen.WebView(url, contentId)` 预览（`RouteActivity.kt:877`） | **Kelivo 领先，RM 零实现** |
| 网页提取（072） | `extract` 支持 text/markdown/html，1–30000 字符，默认 16,000（`browser_tools_service.dart:137-147`） | ✗ | Kelivo 领先 |
| 元素识别（073） | DOM 快照 + ref 绑定快照失效；跨源 frame/closed shadow 不可达（`browser-agent-design.md:31-39`） | ✗ 浏览器侧无元素树（PhoneUse 侧有，不通用） | Kelivo 领先 |
| 网页操作（074） | 18 个动作：open/render/extract/snapshot/screenshot/click/type/select/press/scroll/wait/back/forward/reload/evaluate/标签操作（`browser_tools_service.dart:29-47`） | ✗ | Kelivo 领先 |
| 标签与会话隔离（075） | 标签归属会话，最多 3 个 Agent 标签，跨会话不可寻址（`browser_service.dart:42`） | ✗ | Kelivo 领先 |
| 上传下载（076） | 下载模型 `BrowserDownload` + 状态机（`browser_models.dart:221`） | ✗ | Kelivo 领先 |
| 轨迹与接管（077） | 人工接管使排队动作失效；写操作结果未确认后该标签拒绝继续 mutation（`browser_service.dart:1115,1139,1145`） | ✗ | Kelivo 领先 |
| 安全边界 | 页面文本/截图标 `untrusted_content`，文档明确“只是提示模型，不是沙箱”；相机/麦克风直接拒绝 | 无 | Kelivo 有边界意识，但仍非沙箱 |

### 2.8 自动化任务

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 统一调度中心（081） | `ScheduledTasksService` + `ScheduledTasksPage`，任务/运行记录/状态串齐备（`scheduled_task.dart:22-73,251-252`） | ✗ 只有 3 个固定 Worker（每日一句/记忆整理/自动备份），均 `OneTimeWorkRequest` | **Kelivo 领先，RM 零实现** |
| 一次性（082） | `onceDate` + 严格“after 后首次发生”计算，处理 DST | ✗ | Kelivo 领先 |
| 周期（083） | `weekdays/custom`、7 天窗口、幂等发布键 `taskId+revision+scheduledFor`（`prepared_scheduled_tasks.dart:15`） | ✗ | Kelivo 领先 |
| 条件/事件（084） | 未找到条件触发器 | ✗ | 双方均无 |
| 定时检索/摘要（085） | `preparationPrompt` 仅调文字模型，历史 ≤64 条、正文 ≤32000 单元，不读附件/不跑工具（`ios-scheduled-tasks.md:7`） | ✗ | Kelivo 领先 |
| 历史与通知（086） | 到期前登记通知，成功后同 ID 替换为结果；未登记不谎称送达（`prepared_scheduled_tasks.dart:347-354`） | ✗ | Kelivo 领先 |
| 暂停/恢复/取消（087） | 任务启停 + 运行取消；副作用防重靠幂等键 | ✗ 通用层无 | Kelivo 领先 |
| 项目/记忆联动（088） | 无项目实体 | ✗ | — |
| 远程长任务（089） | 明确“首版未做远端执行器”（`ios-scheduled-tasks.md:26`） | ✗ | 双方均无 |
| 可靠性（090） | Android 精确闹钟 + 电池优化影响；iOS 后台只保通知+短期执行；文档明确不承诺任意时间后台调用模型 | ✗ 无调度可靠性测试 | Kelivo 有真实边界说明，RM 无 |

### 2.9 GenUI

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 声明式协议（091） | 99 个 Dart 文件：catalog/protocol/runtime/host/widgets；解析→类型校验→闭包；未知组件/属性/函数诊断（`ui_validation.dart:198,205,477`） | ✗ 无协议/Schema | **Kelivo 领先，RM 零实现** |
| 组件目录 | 21 个注册组件（Column/Row/Section/Divider/Text/Markdown/Formula/Metric/Badge/Callout/TextField/NumberField/Slider/Switch/Checkbox/Select/RadioGroup/Button/Form/DataTable/Chart）（`ui_catalog.dart:184`） | 仅固定 `chart_display`（line/bar/scatter），参数校验（`ChartDisplayTool.kt:17,154`） | Kelivo 领先 |
| 图表 | 原生 Canvas 五类型（line/area/bar/scatter/pie），饼图中心显示选中项 | 固定三类型静态渲染 | Kelivo 领先 |
| 表单与提交（092） | 字段草稿 → 统一校验 → 提交；草稿可丢弃/保存/复制；生成“草稿请求”而非直接发送（`ui_interaction_controller.dart:59,109`、`ui_draft_request.dart:8-26`） | ✗ | Kelivo 领先 |
| 看板 | **目录中无独立 Dashboard 组件**，靠 Column/Row/Section + Metric/Chart 组合 | ✗ | 双方无独立看板 |
| 流程图（094） | 无交互流程图；Mermaid 只是聊天内静态渲染 | ✗（Mermaid 静态） | 双方均无 |
| 安全渲染（095） | Web 预览拒地理权限；`.app.html` 禁网络/外部资源/帧/弹窗/下载/外链（`ui_web_controller.dart:133`、`docs/workspace-web-apps.md`） | QuickJS 五重上限（`JavascriptTool.kt:76,139`）；WebView 未硬禁文件访问与网络（`WebView.kt:152-162`） | **Kelivo 更严**；RM 需补沙箱 |
| 事件回传/状态联动（096） | 草稿/提交/失效三态 + 快照 | ✗ | Kelivo 领先 |
| 交付可信度 | 自述实现位于本地 worktree **未推送未合并**；评测仅 30 题 Agent 复核 | — | **Kelivo 自身也未验收**，不可当作成熟基线 |

### 2.10 媒体创作

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 产出类型 | 仅图片/视频，**无音频创作**（`media_creation.dart:5`） | `MediaKind` 仅 IMAGE/VIDEO；音频只是视频参考输入（`MediaGenerationModel.kt:9-10`） | 同级，都无独立音频产出 |
| 组织方式 | 主题卡片 + 草稿/参考图/平台附图 + 图库图片/视频过滤（`media_creation_controller.dart:286-287`） | 会话式创作页 + 历史会话页 | **Kelivo 组织更清晰** |
| 供应商面 | 15+ 适配器（OpenAI/Google/Veo/Ark/DashScope/Replicate/Fal/Kling/Minimax…） | `mediagen/providers` 五家（aliyun/apimart/minimax/openai/openrouter/volcengine），另有 imggen | **Kelivo 覆盖更广**；RM 需按真实服务商扩 |
| 队列与状态 | 生成 runner + 轮询 + 批次等待卡 | 状态机 QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELLED/EXPIRED/UNKNOWN（`MediaGenerationTask.kt:34-42`）+ 取消/重试（`MediaCreationVM.kt:533,537`）+ 测试 | **RM 状态机更完整** |
| 保存/分享 | 灯箱保存到相册/分享/原生文件保存 | `GallerySaveTransaction` + 分享 | 同级 |
| 编辑 | 图片编辑器（裁剪/涂抹/文字/马赛克） | 未见图片编辑 | **Kelivo 领先** |

### 2.11 文档与文件编辑/预览/生成

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 解析 | PDF 抽文本、DOCX 解 zip 读 XML；`.doc` 不支持；xlsx/pptx 只有图标 | PDF/DOCX/EPUB/PPTX 解析（`document/.../PdfParser.kt` 等）；**无 XLSX 解析** | RM 覆盖 EPUB 与 PPTX，Kelivo 覆盖 PDF 更细；各有缺口 |
| 生成/导出（097） | 未找到 PDF/DOCX/XLSX/PPTX 生成 | **纯解析，无任何写入库**（`document/build.gradle.kts` 仅 kxml2；无 iText/POI/docx4j） | **双方都没有生成**；RM3-097 是真空白 |
| 文件预览 | 6 类预览（图片/Markdown/HTML/代码/CSV/二进制） | 图片/SVG/HTML/文本预览；CSV 无表格化预览 | Kelivo 略领先 |
| 文件操作 | 导入/导出/移动/重命名/删除 | 导入/导出/删除；无移动/重命名 | Kelivo 领先 |
| 格式伪造风险 | — | 台账已明确“不得只改后缀”，当前也没有此行为 | 无违规，但也无能力 |

### 2.12 模型供应商管理

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 供应商模型 | `ProviderConfig` 近百字段（协议、BaseURL、缓存 TTL、定价倍率、充值汇率、Vertex、模型覆盖、预算、代理、多密钥、余额配置）（`settings_provider.dart:7712-7844`） | `ProviderSetting` sealed（OpenAI/Google/Claude/ChatGPT/Grok）（`ProviderSetting.kt:115,159,207,275,313`） | **Kelivo 字段远多**；RM 更类型化，Kelivo 是胖 JSON |
| 分组 | 仅 UI 归类/折叠，无路由语义（`provider_groups_page.dart`） | 无分组 | Kelivo 领先（浅层） |
| 模型目录 | models.dev 快照 3.3 MB + 远程刷新 24h，能力/上下文/价格四段；优先级 override→catalog→learned→guess（`model_catalog_service.dart:20-52`、`model_spec_resolver.dart:21-26`） | `ModelCapabilities` + 手填上下文/价格，无外部目录 | **Kelivo 领先**；但有外部依赖与隐私风险 |
| 余额/额度（103） | 通用 HTTP + JSON 路径探测（默认 `data.total_usage`），可配刷新（`provider_balance_service.dart:121,163,234`） | `ProviderQuota` 部分（`Balance` 只存字符串，无时间戳）（`ProviderQuota.kt:13,40`） | Kelivo 更可用；**但“通用探测”不等于官方额度** |
| 任务级模型选择（105） | 助手固定模型/备用模型 | 能力/模态/上下文约束在（`Model.kt:15-21`），缺任务类型规则 | 同级偏弱 |
| 智能路由（106） | 未找到成本/速度/质量路由 | ✗ 人工选择 | 双方均无 |
| 故障切换（107） | 有请求级重试策略（可重试错误/退避/抖动），**无跨供应商切换**（`retry_policy.dart:33-55`） | `fallbackModelId` 单次切换，仅可重试且无部分内容/无副作用时切（`AgentLoop.kt:129,167`） | **RM 更完整**（有跨 Provider 主备切换） |

### 2.13 多密钥管理

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 数据结构 | `ApiKeyConfig` 独立实体：id/key/name/isEnabled/priority(1-10)/RPM 限制/usage/status/lastError/时间戳（`api_keys.dart:54-79`） | 单 `apiKey` 字段；多 key 靠空格/逗号分隔轮询（`KeyRoulette.kt:9,22`） | **Kelivo 明显领先**（RM3-104） |
| 状态机 | active/disabled/error/rateLimited + 失败阈值 3 次禁用 + 冷却 5 分钟自动恢复（`api_keys.dart:3,174-187`） | 无状态机，无失败隔离 | Kelivo 领先 |
| 轮换策略 | roundRobin / priority / leastUsed / random 四策略（`api_key_manager.dart:130,157-180`） | 轮询/随机/LRU（`KeyRoulette.kt:36,56`），无优先级与权重 | Kelivo 领先 |
| 隔离/撤销/备份 | 按 key 独立启停与错误记录；但密钥明文进入配置与备份 | 分隔字符串，无法单独撤销/隔离 | 双方凭据保护都依赖系统存储；Kelivo 能力更强 |
| 反模式 | 内置 XOR 混淆“试用密钥”按 host 匹配（`api_key_manager.dart:16-128`） | 无 | **Kelivo 该项不可借鉴** |

### 2.14 协议、账本与成本

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 协议覆盖 | OpenAI Completions/Responses、Claude Messages、Gemini/Vertex、Embedding（`chat_api_service.dart:41-45`） | OpenAI Completions/Responses、Claude、Google、Grok、ChatGPT（`ai/provider`） | 同级 |
| 流式容错 | SSE 帧解析含多行 data、`[DONE]`、相邻 JSON 容错拆分（`sse_framing.dart:50,184,240-256`） | 各 Provider 自有解码 + `StreamFailure` 分类 | Kelivo 帧层更细 |
| 用量模型 | 六段：prompt/completion/cached/cacheWrite/reasoning/total，可空区分“未上报 vs 0”（`token_usage.dart:7-26`） | prompt/completion/cached/cacheWrite/reasoning（`UsageRecordEntity.kt:14-45`） | 同级 |
| 费用与账本（108） | `costMicros` 可空、`estimated` 标记、币种、缓存读写分别计价、缺价返回 null（`model_cost.dart:76,105`、`usage_event.dart:69,75`） | 账本只落 Token，**不落费用/币种/估算标记**；费用在统计时现算（`StatsVM.kt:166-176`） | **Kelivo 领先**（RM3-108） |
| 未知价格 | 未定价单独计数，不按 0 混算 | 未配置单价不计入费用（`Model.kt:23-25`） | 同级 |
| 统计维度（109） | provider/model/purpose/assistant 四维 + 热力图 + 区间 + 未定价/异币种计数（`stats_models.dart:101-138`） | 模型/时间/热力；**无项目维度、无导出**（`StatsVM.kt:126,155,158`） | **Kelivo 领先** |
| 预期/实际区分 | `estimated` 沿请求传递 | 无“估算 vs 实际”标记 | Kelivo 领先 |

### 2.15 MCP

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 传输（062） | STDIO + SSE + Streamable HTTP，STDIO 绑定工作区运行时（`transport.dart:45,255`、`workspace_stdio_transport.dart:12`） | **仅 SSE + StreamableHTTP，无 STDIO**（`McpConfig.kt:117-139`、`McpSessionRegistry.kt:8-9`） | **Kelivo 领先**；台账“STDIO 路径已有”偏高，需下调 |
| 版本协商（061） | 客户端声明支持 2024-11-05～2025-11-25 多版本并按版本协商（vendored `mcp_client`） | initialize + tools/list + reconcile + 重连；clientInfo 版本写死（`McpSessionRegistry.kt:441`） | Kelivo 领先 |
| 资源/提示词（064） | 客户端具备 listResources/readResource/listPrompts/getPrompt，**应用层未暴露**（`client.dart:482,586`） | 只有工具，无资源/提示词管理 | 双方都未产品化；Kelivo 底层更全 |
| OAuth（063） | 发现 + 动态注册 + PKCE + CIMD + 刷新；**无服务端 revoke**（`mcp_oauth_service.dart:824`） | 授权/刷新/本地清除闭环；**无远端撤销**（`McpOAuthCoordinator.kt:52-103`） | 同级，都有撤销缺口 |
| 重名隔离 | 服务器名限定 + 唯一名后缀去重（`mcp_tool_service.dart:635-679`） | `mcp__server__tool` 前缀 + 稳定排序（`ChatToolFactory.kt:145,154`） | 同级；RM 前缀同时保护缓存 |
| 配置迁移/诊断（065） | JSON 导入（兼容桌面 `mcpServers`）+ 导出 + 状态枚举 + 错误详情 + 超时配置（`mcp_config_import.dart:7,21-31`） | 只随整机备份迁移；无导入导出、无连接诊断面板 | **Kelivo 领先** |
| 传输安全 | 导入白名单校验命令/URL/环境变量为字符串 | 远程 HTTPS + OAuth | 各有边界 |

### 2.16 Skills

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 格式（066） | SKILL.md + frontmatter（name/description，其余入 extras），容忍 BOM/CRLF，缺 frontmatter 取首个标题（`skill_frontmatter.dart:2-57`） | SKILL.md 解析 name/description/compatibility（`SkillManager.kt:260-275`、`SkillFrontmatterParser.kt:21`） | 同级 |
| 来源 | paste/file/github/bundled 四种（`skill_record.dart:1`） | 本地目录 + 内置 + 导入 | Kelivo 多 GitHub 来源 |
| 安装/更新/卸载（067） | 导入、zip 导出、删除、启停、手动改正文；无远端版本检查 | 创建/编辑/删除/启停 + **原子写 staging + 失败回滚**（`SkillManager.kt:188-237`） | **RM 更稳** |
| 归档安全 | 200 MB 上限、解压 500 MB、跳符号链接、zip-slip 校验（`skill_archive.dart:6-45`） | 256 KB 单文件上限、路径守卫、名称/描述 XML 转义（`SkillsTools.kt:46,83,97`） | 各有侧重；RM 缺压缩包体积治理 |
| 版本/依赖（068） | 无版本、无依赖、无 lockfile | 无版本/依赖；`compatibility` 被解析但未参与判定 | 双方均无 |
| 按需发现（069） | 可用技能上限 20、描述截 200 字符、正文按需 read_file（`skills_prompt.dart:6-7,20-45`） | 按 `enabledSkills` 过滤 + `use_skill` 时才读正文（`SkillsTools.kt:28,72-91`） | 同级；Kelivo 有显式数量/字符预算，**值得采用** |
| 安全（070） | 归档层防护，运行期无工具白名单 | 名称转义/路径/大小有；**正文未净化、缺网络与工具权限分级** | 双方都未解决正文注入 |

### 2.17 手机操作

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 平台 | 仅 Android 无障碍，532 行 Kotlin 服务（`PhoneControlService.kt`） | 仅 Android，GitHub 渠道；Play 渠道不提供（`PhoneController.kt:104-106`） | 同级；RM 分发渠道受限更明确 |
| 动作集 | 13 个：read_screen/tap/long_press/set_text/scroll/swipe/back/home/recents/notifications/quick_settings/list_apps/open_app（`local_tools_service.dart:652-666`） | 坐标网格 + 元素定位、列应用/开应用、返回/桌面等（`PhoneUseTool.kt:235-250`） | **Kelivo 动作更全**（RM3-079 需补） |
| 快照守卫（078） | `snapshot_id` 30 秒时效，节点操作校验内容变化，坐标只校验窗口/尺寸/时效（`PhoneControlService.kt:342,370,397`） | 0–1000 网格夹紧 + 元素下标失效提示（`PhoneUseTool.kt:35,446-448`） | 同级；Kelivo 的 30 秒强制重读值得借鉴 |
| 敏感操作（080） | 仅提示模型“重大动作先确认”，**无代码级强制闸门**（`local_tools_service.dart:644-646`） | 支付/银行应用黑名单 + 敏感标签正则 + 元素/坐标双路径校验 + submit/enter 审批 + `sideEffects`（`PhoneUseTool.kt:55-84,181-190,289-295`） | **RM 明显更强**，不应退化 |
| 隐私 | 密码节点脱敏，不持续录屏 | 悬浮窗可见、操作前复核可见包名 | RM 有旁观与包名复核 |
| 旋转/撤销 | 未见处理 | 未见旋转处理；权限撤销仅调用时校验 | 双方均缺 |

### 2.18 设置与交互细节

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 分组结构 | 通用 / 模型与服务 / 数据 / 关于 四组，模型与服务组下挂 14 项（`settings_page.dart:170-371`） | 通用 / 模型与服务 / 扩展连接 / 数据 / 关于 五组（`SettingPage.kt:132,213,272,317,365`） | 同级；RM 多“扩展连接”组 |
| 页内搜索 | 目的地枚举 + 搜索直达（`settings_search_navigation.dart:42-63`） | 未找到设置搜索 | **Kelivo 领先** |
| 主题/字体 | 主题高级设置 + 应用字体/代码字体分离 + Google Fonts 下载缓存预览（`google_fonts_picker_page.dart:46-95`） | M3E 主题 + 聊天字体含 CUSTOM（`SettingPreferencesUIPage.kt:100,243`），无在线字体库 | Kelivo 更丰富；RM 更轻 |
| 存储/缓存 | 按类别显示占用并单独清理，清理前确认（`storage_space_page.dart:292-328`） | 聊天存储页有占用计算（`SettingPage.kt:338-360`），无分类清理 | Kelivo 领先 |
| 条件入口 | 日志入口按开关显示（`settings_page.dart:444-457`） | 有调试/日志页 | 同级 |
| 隐私/遥测 | 未找到独立隐私分组 | 有遥测文档与既定政策；不新增首启弹窗 | RM 政策更明确 |
| 深色/大字号 | 有颜色模式与显示设置 | M3E + 深色；**无截图金样验收**（RM3-001） | 双方都缺视觉验收证据 |

### 2.19 备份、迁移、更新与统计

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 远端备份 | WebDAV + S3（virtual-host/path-style）+ 本地文件夹/快照 | WebDAV/S3 + 本地 + 待恢复暂存（`BackupManager.kt:70,210,610`） | 同级 |
| 范围 | 16 类（含 providers/mcp/skills/workspaces/searchServices 等）（`backup_scope.dart:1`） | 全量备份，凭据默认包含、可排除 | Kelivo 分类更细；RM 政策已批准 |
| 加密 | ZIP + AES-256-GCM(v3)/ChaCha20-Poly1305(v4)，PBKDF2→Argon2id（`backup_encryption_algorithm.dart:3-21`） | 未加密 ZIP（`RM_VS_RB.md` 已记录） | **Kelivo 更安全**；加密属安全增强，需用户决策 |
| 迁移 | Hive→SQLite 单向 + schema 显式锁定；拒绝未来格式（`app_database.dart:864-868`） | Room 迁移矩阵 `FullMigrationMatrixTest` | 同级；RM 覆盖更多历史版本 |
| 更新 | 单清单源 + 分平台目标（Android/桌面） | 独立更新源 + 签名校验 + 国内镜像 | **RM 更适合自身发布政策** |
| 统计 | provider/model/purpose/assistant + 热力 + 未定价计数 | 模型/时间 + 热力 | Kelivo 领先（见 §2.14） |

### 2.20 工程、许可证与发布

| 能力点 | Kelivo | RM | 判定 |
|---|---|---|---|
| 模块化 | vendored 子包（mcp_client/re_editor/markstream/terminal_view…），边界清晰 | 15 个 Gradle 模块；核心与可选工作区能力分离 | 同级 |
| 体积 | 未配置 Gradle 层 minify；三 ABI + 桌面/多平台 | 25 MB CI 硬门禁 + 双 ABI 单包；3.0.0 19.7 MB | **RM 政策更严格** |
| 兼容 | Android 7.0+，三 ABI | minSdk 26，双 ABI；API 26 兼容 CI | 政策不同，不可对比 |
| CI/供应链 | 未在本仓库核实 | 分层快返 + master 全量门禁 + SBOM/OSV 周扫（`ci-fast.yml`、`dependency-audit.yml`） | **RM 更强** |
| 许可证 | 根 AGPL-3.0；vendored 多 MIT；Syncfusion 授权需核实 | AGPL-3.0，上游继承 | 两者都需逐依赖审查 |
| 素材/品牌 | 自有品牌与图标 | 独立品牌；**禁止复制竞品素材** | RM 约束已写入规划 |

---

## 3. 六类结论

### 3.1 A 类：RM 已有（且多数强于或等价于 Kelivo）

| 能力 | RM3 | RM 证据 |
|---|---|---|
| 分支树与分叉、对话内切模型、连续语音 | 002、005、009 | `Conversation.kt`、`ChatVM.kt:222`、`VoiceSessionController.kt` |
| 统一装配 + 自动压缩 + 稳定缓存前缀 | 011、012、018 | `ChatRequestFactory.kt:224,439`、`CompressPrompt.kt`、`PromptCachePrefixTest.kt` |
| 五态记忆作用域与隔离、混合召回、冲突/撤销、做梦调度、独立评测 | 021、025、026、028、030 | `MemoryScopes.kt`、`MemoryRecallEngine.kt`、`MemoryConflictDetector.kt`、`MemoryConsolidationScheduler.kt`、`Rm033IndependentEvalTest.kt` |
| 工作区文件树/编辑（基础链路）、PRoot 终端、SSH 远程执行、命令安全策略 | 034、035、044、049 | `WorkspaceBackend.kt`、`ProotShellRunner.kt`、`SshConfig.kt`、`WorkspaceCommandPolicy.kt` |
| 项目任务板、文本成果版本链 | 036、037 | `ProjectTaskBoardPage.kt`、`ProjectArtifactRepository.kt` |
| 原生工具集、MCP OAuth/HTTP/SSE、Skills 创建编辑 | 042、061、063、067 | `LocalTools.kt`、`McpSessionRegistry.kt`、`McpOAuthCoordinator.kt`、`SkillManager.kt` |
| 手机操作坐标/敏感拦截守卫、媒体创作与生成队列 | 078、080、098、099 | `PhoneUseTool.kt`、`MediaCreationPage.kt`、`MediaGenerationTask.kt` |
| 四协议 + Responses、请求级 Token 分桶、备份/迁移、分层 CI | 101、108（部分）、118、119 | `ProviderSetting.kt`、`UsageRecordEntity.kt`、`BackupManager.kt`、`ci-fast.yml` |

### 3.2 B 类：RM 需补齐（Kelivo 有真实链路，RM 无或明显弱）

按 120 项编号排序，括号内为 Kelivo 证据：

1. **RM3-007 聊天内长文/代码编辑**（`message_edit_page.dart` + `re_editor`）——RM 只有只读代码块。
2. **RM3-013/014/015 压缩策略、摘要编辑、撤销入口**（`compression_planner.dart`、`context_summary_editor_page.dart`）——RM 有数据无产品面。
3. **RM3-019 上下文诊断面板**（`context_usage_service.dart`）——RM 首差异只在 DEBUG 日志。
4. **RM3-034/035 文件树搜索与容量、移动/重命名/新建目录/原子写**（`file_browser.dart` + ops 层）——RM 文件操作不完整。
5. **RM3-038 文件版本历史**（`workspace_text_editing.dart` 原子发布与冲突）——RM 保存即覆盖。
6. **RM3-071～077 浏览器七项**（`BrowserService` + 18 动作）——RM 零实现，差距最大。
7. **RM3-081～090 自动化十项**（`scheduled_task*.dart`）——RM 只有三个固定 Worker。
8. **RM3-091/092/094/096 GenUI 协议/表单/流程图/状态联动**（`intelligent_ui` 99 文件、21 组件）——RM 只有固定图表。
9. **RM3-097 文档生成导出**——双方都没有；Kelivo 的解析面可参考，生成必须自研。
10. **RM3-103 额度时间戳、RM3-104 多密钥结构化、RM3-105 目录元数据**（`api_keys.dart`、`model_catalog_service.dart`、`provider_balance_service.dart`）。
11. **RM3-062 MCP STDIO、RM3-065 配置导入导出与连接诊断**（`stdio_launch.dart`、`mcp_config_import.dart`）。
12. **RM3-068/069 技能版本依赖、发现预算**（`skills_prompt.dart:6-7`）。
13. **RM3-108 账本费用/币种/估算标记、RM3-109 统计维度与导出**（`model_cost.dart`、`stats_models.dart`）。
14. **设置页内搜索、应用/代码双字体、缓存分类清理**（体验项，归入 RM3-001/116 或 120 外）。

### 3.3 C 类：RM 有缺陷（已有实现存在实质问题，台账不得按“已有”勾选）

| # | 缺陷 | RM3 | 证据与影响 |
|---|---|---|---|
| 1 | 发送队列为内存态，进程死亡丢失；无“生成中编辑” | 006 | `ConversationInbox` 会话表内存化；仅草稿落 SharedPreferences |
| 2 | 收藏标签字段存在但未消费，无标签检索 | 003 | `FavoriteEntity.metaJson` 未被标签逻辑读取 |
| 3 | 模型切换无能力/协议不兼容拦截 | 005 | `ChatInput.kt` 只展示能力标签 |
| 4 | 压缩不可撤销、不可摘要编辑、关闭弹窗不取消 | 013–015 | `CompressContextDialog.kt` 注释自陈停止需回聊天页 |
| 5 | 首差异/前缀审计只在 DEBUG 日志，用户不可见 | 019 | `ChatRequestFactory.kt:442-449` |
| 6 | 真实 API 基准被凭据门控且用拦截器合成 | 020 | `MemoryPromptCacheRealApiBenchmarkTest.kt`、`MEMORY_PROMPT_CACHE.md:108` |
| 7 | Embedding 默认是词面哈希而非神经向量，“已有”表述偏高 | 024 | `LocalDeterministicEmbeddingProvider`、`Rm038HybridBenchmarkTest.kt:16` |
| 8 | 记忆分类/置信度/变更时间线不成体系 | 022、023 | 候选有 category，无标签编辑；无数字置信度 |
| 9 | 遗忘/重要事实保护不可配 | 027 | 仅手动全量清理会删 |
| 10 | 项目删除为硬删除，无归档/回收站；无聚合首页 | 031、040 | `WorkspaceRepository.delete` 关闭终端/SSH/删 rootfs |
| 11 | 普通文件无版本；成果快照不可回写 | 038 | `WorkspaceFileEditorPage.kt:122-127` |
| 12 | 命令策略不封网络出站，缺网络隔离测试 | 049 | `WorkspaceCommandPolicy.kt` 仅路径/提权/环境 |
| 13 | MCP STDIO 缺失，台账写“HTTP/SSE/STDIO 已有”偏高 | 062 | `McpConfig.kt:117-139` 仅两子类 |
| 14 | 技能正文未净化，可作提示注入面 | 070 | `SkillsTools.kt` 只转义名称/描述 |
| 15 | CSV/JSON 结构化生成缺失，台账写“代码完成”偏高 | 043 | 只有文件落盘与 Markdown |
| 16 | 成果与任务/会话无自动关联 | 047 | 成果板独立登记 |
| 17 | 图表只有固定三类型，无联动/空态 | 093 | `ChartDisplayTool.kt:17` |
| 18 | WebView/HTML 预览未硬禁文件访问与网络 | 095 | `WebView.kt:152-162` |
| 19 | 手机操作无旋转处理、权限撤销无真机验证 | 078 | `PhoneUseTool.kt` 无尺寸变化分支 |
| 20 | ChatGPT 走 Codex 后端镜像，非公开官方接口，需合规标注 | 102 | `ChatGPTProvider.kt:41-46` |
| 21 | 多 key 为分隔字符串，无法隔离/撤销/独立备份 | 104 | `KeyRoulette.kt:22` |
| 22 | 账本不落费用/币种，“未知价格不当零”只在统计层体现 | 108 | `UsageRecordEntity.kt` 无 cost 列 |
| 23 | 体积基线仍锚定 2.3.4，3.0/3.1 未同口径复测 | 112 | `docs/perf/apk-size-baseline.json` |
| 24 | 无障碍缺 TalkBack 断言与 48dp 触控校验 | 116 | 只有大字号/窄屏排版用例 |

### 3.4 D 类：RM 应保留优势（不得为“像 Kelivo”而降级）

1. **五态记忆作用域 + 隔离矩阵 + 独立标注集**：Kelivo 只有全局画像 + 助手记忆；RM 不得退化为两层，也不得为缓存命中关闭记忆（对应 021/025/030 与规划 §2）。
2. **客户端可控的缓存前缀布局**：系统提示固定、召回后置、问题逐字保留 + 四协议前缀回归。Kelivo 没有同口径证据；但必须继续区分“客户端前缀稳定性”与“供应商缓存过期策略”，不得宣称真实命中率。
3. **原生 Kotlin/Compose + minSdk 26 + 双 ABI 单 universal APK + 25 MB 门禁**：Kelivo 的三 ABI/Android 7/多平台形态不能作为 RM 的发布目标。
4. **原生 SSH（主机指纹/ProxyJump/退出码）+ PRoot + 命令策略**：Kelivo 无 SSH，桌面靠本机 shell；RM 的远程执行是差异化能力。
5. **手机操作硬拦截**：支付/银行黑名单 + 敏感标签 + 元素/坐标双路径 + 副作用标记。Kelivo 依赖模型自律，RM 不得退化为“提示词确认”。
6. **任务/成果以工作区文件持久化**（`.rikkahub/project-tasks.json`、`.rikkahub/artifacts/` + SHA-256）：避免第二套项目数据库，随备份迁移。
7. **分层 CI + SBOM/OSV + 签名发布门禁**：Kelivo 未核实同等门禁；RM 不应为提速削弱。
8. **已批准的产品政策**：无广告、匿名遥测不新增首启弹窗、备份默认含凭据且可排除、完整语言、独立包名/签名。

### 3.5 E 类：120 项以外的新增建议（单独记录，不得挤占核心交付）

> 以下不是用户原始 120 项，也不改变 120 项范围。是否进入 3.x 需另行批准；优先级一律低于 120 项未完成部分。

| 编号 | 建议 | Kelivo 依据 | 价值/成本 |
|---|---|---|---|
| K-01 | 工作区单文件 Web App 沙箱 + 受限文件桥（JSON/文本、2 MiB、版本/哈希冲突） | `docs/workspace-web-apps.md` | 高价值、安全模型复杂；可与成果页结合 |
| K-02 | 设置页内搜索直达（目的地枚举 + 导航映射） | `settings_search_navigation.dart:42-63` | 低成本高收益，直接改善“功能难发现” |
| K-03 | 应用字体与代码字体分离 + 字体下载缓存预览 | `google_fonts_picker_page.dart:46-95` | 中低成本；注意体积与网络 |
| K-04 | 会话内查找条 + “跳到上一条提问” + 选择复制/复制源 Markdown | `conversation_find_bar.dart`、`home_mobile_layout.dart:344-434` | 低成本体验补齐 |
| K-05 | 版本切换器 UI 精细化（上一版/下一版 + 删除范围选择） | `chat_message_widget.dart:1384-2226` | 低成本，需与分支模型对齐 |
| K-06 | 记忆中心三层呈现（条目 / 轨迹 / 画像） | `memory_entries_page.dart`、`memory_trace_page.dart`、`user_profile_page.dart` | 中成本；RM 数据层已具备 |
| K-07 | 存储页分类清理 + 容量明细 | `storage_space_page.dart:292-328` | 低成本 |
| K-08 | 备份归档加密（版本化算法号，AES-GCM/ChaCha20，密码不落明文） | `backup_encryption_algorithm.dart:3-21` | 中成本；需用户批准改变备份格式，且必须保持可选排除凭据 |
| K-09 | 模型目录本地快照 + 可替换远程源（能力/上下文/价格） | `model_catalog_service.dart:20-52` | 中成本；**不得只依赖单一外部源**，需离线兜底与来源标注 |
| K-10 | 媒体创作主题化草稿 + 参考图条 + 灯箱保存/分享 | `creation_topic_card.dart`、`creation_lightbox.dart` | 低成本体验优化 |
| K-11 | 图片编辑器（裁剪/涂抹/文字/马赛克） | Kelivo 图片编辑实现 | 中成本；与媒体创作/成果归档可联动 |
| K-12 | 平板/折叠屏侧面板多标签（话题/文件/网页/预览） | `side_panel_tab.dart:4` | 中成本；需先有 116 的适配基线 |

### 3.6 F 类：不适合 RM 的设计（含理由）

| 设计 | 为什么不适用 |
|---|---|
| Flutter/Drift/Hive/Provider 整套架构与状态管理 | RM 是 Kotlin/Compose/Room；跨语言“移植代码”会重写状态机、迁移与测试，且属 AGPL 衍生作品，需逐项法律审查 |
| 三 ABI + Android 7.0 + Web/桌面入口 | 违反 RM 已批准的单 universal APK、双 ABI、minSdk 26 政策；不得为对标拆 ABI 或降兼容 |
| “供应商配置 = 近百字段胖 JSON” | 可维护性差、迁移风险高；RM 应拆聚合根 + 子配置 + 版本化迁移 |
| 模型目录强依赖 models.dev 外部快照 | 供应链与隐私风险；离线兜底为“猜测值”，不能作为真实能力/价格依据 |
| 内置 XOR 混淆“试用密钥”按 host 匹配 | 供应商特定硬编码，安全与合规风险；不可复制 |
| 余额查询 = 通用 HTTP + JSON 路径探测 | 只能作“用户自配探测”，不能冒充官方额度；RM3-103 要求真实值与时间戳 |
| iOS“本地通知 + 短期后台”的定时承诺口径 | RM 是 Android；Doze/国产 ROM 白名单下不能承诺任意时间后台调用模型，必须写清“尽力执行” |
| 多 Agent 用多个聊天窗口/角色提示词冒充 | 用户指令明确禁止；RM3-054/055 需要独立执行上下文与任务状态 |
| GenUI 走 WebView 套壳或允许任意 HTML/网络 | RM3-091/095 要求版本化原生协议 + 沙箱；Kelivo 自己也是原生控件树，不是 WebView |
| 手机操作“靠模型自律确认敏感动作” | RM 已有黑名单/敏感标签硬拦截；退化会引入支付/删除风险 |
| 直接引入 Syncfusion 等许可不明依赖 | 与 AGPL-3.0 的兼容性未审查；RM3-097 应优先原生或已授权远程执行 |
| 复制竞品品牌、图标、截图、文案 | AGPL 与商标边界；规划已明确禁止 |

---

## 4. 不可移植清单（技术层）

| Kelivo 实现 | 绑定 | RM 应对 |
|---|---|---|
| `BrowserService`（ChangeNotifier + 平台 WebView 引擎） | Flutter + flutter_inappwebview/WKWebView/WebView2 | 用 AndroidX WebView + 协程命令队列 + 快照守卫重写 |
| `ScheduledTasksService` + `PreparedScheduledTasks` | Dart 定时器/平台通道 | WorkManager/AlarmManager + 幂等键（`taskId+revision+scheduledFor`）自研 |
| `intelligent_ui`（99 文件） | Flutter 控件树 + Drift schema | 自建版本化 DSL + Compose 渲染 + 校验/降级 |
| `WorkspaceRuntime`（proot/ish/桌面进程） | Dart FFI + 平台运行时 | 复用 RM 已有 PRoot/SSH 后端，不新建第二套 |
| `ProviderConfig` / `ApiKeyConfig` | Drift JSON 行存储 | Room 结构化实体 + 迁移 |
| `TokenUsage` / `UsageEvent` | Dart 可空模型 | Kotlin 可空 + 账本落费用/币种/估算标记 |
| vendored `mcp_client` | Dart | Kotlin MCP SDK 或自写 JSON-RPC（含 STDIO/HTTP/SSE） |
| 备份加密（sodium/pointycastle） | Dart | 原生 JCE/Conscrypt，算法版本号对齐 |
| `re_editor` / `markstream` | Dart | Compose 编辑器/渲染器另选 |

---

## 5. 许可证与合规（事实，不下法律结论）

- Kelivo 根 `LICENSE` 为 AGPL-3.0；vendored 子包（`mcp_client`、`re_editor`、`liquid_glass_widgets`、`terminal_view` 等）抽查为 MIT；Syncfusion 三件套为 pub.dev hosted，仓库内无许可证文本，商用/再分发条款需单独核实。
- RM 也为 AGPL-3.0（上游继承）。跨语言“翻译代码”仍可能构成衍生作品，需保留版权与许可、提供对应源码并履行网络服务义务；**只借鉴信息架构与交互，不整段搬运**。
- 第三方素材（图标、截图、品牌名、示例图）不得进入 RM 仓库或安装包。
- 本文件所有 Kelivo 判断均来自固定 commit 的静态阅读；**未构建、未运行其测试**，不能据此证明 Kelivo 体验或稳定性。

---

## 6. 对 3.0 台账的修正建议（只读核对结论）

以下仅修正“生产链路存在性”，**不改变六态定义，也不把任何项升级为验收完成**。

| 编号 | 现台账 | 建议 | 依据 |
|---|---|---|---|
| 036 | 自动化验证通过 | 保持 | 3.0.0 任务板有 CI/仪器化证据 |
| 037 | 未开发 | 上调为“开发中（代码完成，文本闭环）” | 3.1 成果版本 + SHA-256 + JVM 测试；二进制不回滚 |
| 034、035 | 代码完成 | 下调为“开发中” | 无树内搜索/容量；无移动/重命名/新建目录/原子写 |
| 043 | 代码完成 | 下调为“开发中” | 无 CSV/JSON 结构化生成链 |
| 062 | 代码完成 | 下调为“开发中” | 仅 SSE/StreamableHTTP，**无 STDIO** |
| 097 | 开发中 | 下调为“未开发（仅解析）” | `document` 无任何写入库 |
| 018 | 代码完成 | 保持，但证据标注“结构性回归，非真实命中” | `PromptCachePrefixTest` 为拦截器层 |
| 024 | 代码完成 | 保持，但证据标注“默认本地哈希向量，非神经 embedding” | `MemoryEmbeddingWiring.kt:34-61` |
| 015 | 开发中 | 保持，注明“无撤销入口” | `undoCompress` 无命中 |
| 020 | 未开发 | 保持 | 凭据门控 + 合成响应，无真实记录 |
| 071–077、081–090、091/092/094/096、052/054/055/056/057、106、120 | 未开发 | 保持 | 全仓未找到生产实现 |

**M0 基线口径影响**：按本文件 §0 的四态口径，本分支可判为“①完整/近完整链路”的共 **26 项**（RM3-001～040 中 15 项：002/005/006/009/011/012/018/021/025/026/028/030/032/036/037；RM3-041～120 中 11 项：042/044/049/063/067/078/080/098/099/101/119），其余为“底层无入口/部分/骨架/无实现”。这与 2.5 的 28 项并非简单增加：新增的是 036 任务板、037 成果版本两项闭环，同时 034/035/043/062/097 五项因核对更严被下调。**没有任何一项可视为 3.0 验收完成**；浏览器、自动化、GenUI、文档生成、多 Agent 五大空白仍在。

---

## 7. 在宣称“追平/超越 Kelivo”之前必须取得的证据

| 产品面 | 最低真实证据 | 不能替代它的东西 |
|---|---|---|
| 浏览器 071–077 | 真机 WebView 打开→提取→点击→接管全链路录像 + 恶意页面注入测试 | 页面截图、静态预览 |
| 自动化 081–090 | 真机 Doze/重启/断网/时区变更下的执行记录 + 幂等键日志 | WorkManager 单测、模拟器 |
| GenUI 091–096 | 协议校验用例 + 未知控件降级 + 表单提交事件回传 + 大字号/深色渲染 | 组件图库截图 |
| 文档 097 | 生成文件用 Office/PDF 阅读器打开校验（页数/字体/表格） | 改后缀、占位文件 |
| 多密钥 104 | 多 key 故障转移/冷却/撤销/备份恢复实测 | 分隔字符串单测 |
| 账本 108–109 | 真实 API 返回的 cached tokens/费用对账 + 未知价格不按 0 | 估算值 |
| 缓存 018/020 | 同模型同历史的冷/热请求 + 5/11 分钟间隔实测，区分客户端前缀与服务端过期 | 前缀哈希比较 |
| 记忆 021–030 | 千条规模召回延迟 + 跨项目隔离 + 冻结集未改动 | 测试集内指标 |
| 手机 078–080 | 真机旋转/权限撤销/支付页拦截 + 重复执行防护 | 坐标单测 |
| 性能/体积 112–116 | 3.0 同口径双 ABI Build + PSS/帧率/耗电 + TalkBack | 2.3.4 基线、模拟器 |

---

## 8. 一句话结论

Kelivo 的优势集中在**“把子系统做成完整产品面”**：浏览器、定时任务、GenUI、工作区 Web App、多密钥/目录/账本、设置搜索；RM 的优势集中在**“底层正确性与工程约束”**：五态记忆与评测、缓存前缀、原生 SSH/PRoot、手机操作硬拦截、单 APK/双 ABI/25 MB 门禁、分层 CI。

因此 3.0 的正确路径不是“移植 Kelivo”，而是：**保留 RM 的结构性优势，把 Kelivo 已验证的产品面（浏览器、自动化、GenUI、文件操作、多密钥、诊断）按 RM 原生架构重做为真实生产链路**，并对每一项用真机/真实 API 证据验收；在此之前，不得声称“全面超越 Kelivo”。
