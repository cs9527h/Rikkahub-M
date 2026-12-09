# Rikkahub-M 3.0.0 历史需求恢复与完整规划核查

> 调查对象：`cs9527h/Rikkahub-M`，起点 `master@7f5a14d0b`（2.5.0 正式发布后）
> 竞品基线：`Chevey339/kelivo@18c00a3cf6f36ff4e5bcefcd40ff2f5485abdfe5`（`pubspec` 1.3.9+92，2026-12-08）
> 调查日期：2026-12-09
> 状态：**调查与规划文档；不启动 3.0.0 功能开发，不修改生产代码，不发布 APK**

## 0. 结论摘要

**当初想做的不是“把 Kelivo 抄一遍”，而是一个以 Kelivo 为竞争参照的 RM 原生“个人 AI 工作空间”大版本。**

已恢复出的硬证据只有一份完整的冻结规划文档：`docs/OPTIMIZATION_PLAN_3.0.md`，242 行，120 条编号项，12 个模块，提交 `17b36bd77`（2026-12-04）。它明确写了“以 Kelivo 为竞争参照、ChatGPT 交互为体验参照，不盲目复制功能”，并把 3.0 定位为从问答升级到目标、计划、工具、成果与项目协作。该文档同时写死“冻结待立项”“不是启动指令”，此后 Issue #497 的多次协调记录都写着“3.0 继续冻结”。

严格按证据来源分类：

| 类别 | 数量 | 含义 |
|---|---:|---|
| A 类：可证明的明确要求 | 17 条 | 产品原则 9 条、Kelivo 参照 1 条、120 项框架 1 条、冻结/发布边界 3 条、验收与证据规则 3 条 |
| B 类：有文档但缺逐条原话 | 120 条 | 完整编号项都在规划文档里，但没有找到用户逐条下达的原始聊天记录 |
| C 类：本轮根据 Kelivo 差异提出的新建议 | 18 条 | 不是历史要求，不得冒充“用户当初要的” |
| D 类：必须由用户重新确认的决策 | 12 条 | 范围、体积、浏览器/自动化/项目/Agent、许可证等 |

所以，**能确认“恢复了多少条原始要求”的口径是：120 条编号项 + 17 条原则/边界。** 120 条全部只能标 B，不标 A；没有用推测补成“用户原话”。

调查同时确认：RM 2.5.0 已经实现了 3.0 规划中的一部分（上下文压缩、稳定缓存前缀、四层记忆、工作区/终端/SSH、MCP OAuth、Skills、Phone Use、媒体创作等），但 **项目工作空间、自主多 Agent、浏览器工作区、通用定时任务、声明式 UI 五块仍没有生产实现**；其中“项目工作空间”和“多 Agent”也不是 Kelivo 现有能力，属于规划中的新增设计。

## 1. 调查范围、方法与证据等级

### 1.1 覆盖范围

- GitHub 仓库 `cs9527h/Rikkahub-M`：**513 个分支、104 个 Tag、89 个 Release、42 个 open Issue**；拉取了全部远程分支，本地可达 **5,600 个提交**。
- 全历史内容检索：`git log --all -S` 搜索 `Kelivo`、`kelivo`、`Kevil`、`3.0.0`、`3.0`、`对标`、`复刻`、`移植`、`记忆书`、`下一代`、`大版本`。
- 已删除文件：`git log --all --diff-filter=D --name-only -- docs`，没有发现 3.0 文档或 Kelivo 调研文档被删除。
- GitHub Issue/PR 标题、正文、评论：REST `search/issues` 与 GraphQL `search(type: ISSUE)`，关键词同上。
- Release 正文、PR #606、Issue #497/#637/#695 的评论与时间线。
- GitHub Discussions：0 条。
- 本地 Git：reflog、stash、悬空对象（`git fsck --unreachable`）、分支与提交。
- 本地 AI 上下文：`AGENTS.md`、`.agents/`、`.claude/`、`docs/` 下的交接/审计/记忆文档。
- Kelivo：固定 commit 的完整源码克隆，按目录、设置入口、服务类、生产调用链逐项核对；未只看 README。

### 1.2 明确没有访问到的来源

- 原始豆包/其他聊天记录已删除或不在本机；没有找到可解析的会话导出。
- 本机没有 Codex、Claude Code、DeepSeek、DSH 的历史会话目录或项目记忆文件；`~/.claude`、`~/.codex` 不存在。
- 本地 reflog 只有 2.5.0 收口分支的近期操作，没有 2026-12-04 的 3.0 讨论痕迹；stash 为空；没有悬空提交。
- GitHub 私有仓库、私信、未公开 Draft、已删除分支的远端引用不可见；GitHub 代码搜索只索引默认分支，因此以本地全分支 `git log -S` 为准。
- Kelivo 只做了静态源码调查，没有 Flutter SDK/设备，未构建、未运行其测试；所有“Kelivo 有”的判断都指生产代码路径存在，不等价于真机验收。

### 1.3 证据等级

- **A**：能在仓库历史文档、Issue/PR 原文或本轮用户指令中找到明确句子，且能定位日期/链接。
- **B**：有完整文档或编号项，但没有独立的用户原话；只能证明“规划存在”，不能证明“每一条都是用户亲自定的”。
- **C**：本轮调查根据 Kelivo 与 RM 差异提出的建议，不是历史要求。
- **D**：存在冲突、范围不清或必须用户批准的产品决策。

> 特别说明：`docs/OPTIMIZATION_PLAN_3.0.md` 的 Git 作者是用户账号 `liyu`，提交信息写的是“add frozen RM 3.0 roadmap”。但 Git 作者只能证明“由该账号提交”，不能证明每个条目由用户逐字口述。故 120 条按 B 类处理。

## 2. 完整历史时间线

| 时间（UTC） | 事件 | 证据 |
|---|---|---|
| 2026-10-18 / 10-19 | 上游 RikkaHub 历史里出现 `chore: bump version to 3.0.0` / `3.1.0` | 上游版本演进，**不是** RM 的 3.0 规划；分支 `55a108a44`、`eeef60b22` |
| 2026-12-04 05:32:48 | PR #606 创建，正文明确写“**不涉及 3.0.0 规划**，不发布 2.1.0” | https://github.com/cs9527h/Rikkahub-M/pull/606 |
| 2026-12-04 06:36:23 | PR #606 合并 | 同上 |
| 2026-12-04 07:28:56 | 提交 `17b36bd77` 新增 `docs/OPTIMIZATION_PLAN_3.0.md`（242 行，120 项，12 模块） | https://github.com/cs9527h/Rikkahub-M/commit/17b36bd77ed1d7b0b36a0bbd63607fe6ba9bd7e0 |
| 2026-12-04 07:59:14 | Issue #497 协调记录：“3.0继续冻结，最终发布仍须用户批准” | https://github.com/cs9527h/Rikkahub-M/issues/497#issuecomment-7405346608 |
| 2026-12-04 12:11:15 | Issue #497：“正式发布依然 HOLD……不启动3.0” | https://github.com/cs9527h/Rikkahub-M/issues/497#issuecomment-7411089691 |
| 2026-12-04 16:18:41 | Issue #497 记录真机验收口径调整，仍未解除 3.0 冻结 | https://github.com/cs9527h/Rikkahub-M/issues/497#issuecomment-7417215248 |
| 2026-12-04 16:53:22 | Issue #497 条件式发布授权结尾再次写“3.0仍冻结”；同分钟 PR #637 有同文评论 | https://github.com/cs9527h/Rikkahub-M/issues/497#issuecomment-7418110197 |
| 2026-12-08 18:46:58 | RM 2.5.0 正式发布 | https://github.com/cs9527h/Rikkahub-M/releases/tag/v2.5.0 |

**假线索排除**：上游历史里的 `3.0.0`/`3.1.0` 版本提交属于 RikkaHub 原始仓库的版本号，不是 RM 的 3.0 规划；RM 的 3.0 规划只有 `17b36bd77` 这一份新增文档。后续 `5b96f05eb`、`64bebfc1c` 也显示该文件为 `A`，但三者内容 sha256 完全一致（`7820350a…87fe`），是分支/合并树差异，不是三次改版。

## 3. 恢复出的原始需求

### 3.1 A 类：可证明的明确要求（17 条）

| 编号 | 要求 | 证据 |
|---|---|---|
| A-01 | 3.0 必须保持 Kotlin + Jetpack Compose 原生 Android，不因对标 Kelivo 改 Flutter | 规划 §2；本轮附件第五节 |
| A-02 | 保持 Material 3 Expressive 设计语言 | 规划 §2；附件第五节 |
| A-03 | 保持独立包名、签名、覆盖升级能力 | 规划 §2；附件第五节 |
| A-04 | 保持 Android 8.0（minSdk 26） | 规划 §2；附件第五节 |
| A-05 | 保持 arm64-v8a + x86_64 单一通用 APK | 规划 §2；附件第五节 |
| A-06 | 已有聊天、记忆、助手、附件、配置、备份数据不得丢 | 规划 §2；附件第五节 |
| A-07 | 保留长期记忆与 Prompt Cache 既有成果 | 规划 §2；附件第五节 |
| A-08 | 无广告、独立品牌、合法开源署名；不改统计/备份既定决策 | 规划 §2；附件第五节 |
| A-09 | 遵守已批准的 APK 体积与发布政策（理想 ≤25MB、常规 ≤30MB、>35MB 专项审查） | 规划 §2；附件第五节 |
| A-10 | 以 Kelivo 为**竞争参照**、ChatGPT 交互为体验参照，不盲目复制、不宣称未经实测的全面超越 | 规划 §2 定位段 |
| A-11 | 3.0 用 12 个模块、120 条编号项作为研发与验收框架，不等于 120 个全新功能 | 规划 §1、§3 |
| A-12 | 3.0 在 2.x（当时 2.1.0）收口、用户另行批准前冻结；不得认领 RM3、拆 3.0 PR、占 2.x CI | 规划 §1、标题状态行；Issue #497 多次“3.0冻结” |
| A-13 | 未经用户最终批准，不改版本号、不打 Tag、不建 Release、不发公开 APK | 规划 §1、§8；Issue #497/#637 |
| A-14 | 每项用六态台账：未开发/开发中/代码完成/自动化通过/待真实环境验收/最终验收完成 | 规划 §7 |
| A-15 | 无真实 API、真机或同口径基线时记录缺口，不虚构数字，不把模拟结果当真实效果 | 规划 §6、§7 |
| A-16 | 指标阈值由立项基线与用户批准确定，不得验收失败后反向降低 | 规划 §6、§3 开头 |
| A-17 | 本轮只做调查/规划，不启动 3.0 功能开发、不改生产代码、不发 APK/Release | 本轮附件第六节 |

### 3.2 B 类：120 条编号项（全部）

完整清单见附录 A。它们的共同证据是同一份规划文档；没有逐条用户原话，因此全部标 B。规划原文明确写：“所列120项是未来研发与验收框架，不等于120个全新功能，也不表示当前已经实现。”这句话必须保留，避免把规划当成已批准范围。

按 12 个模块统计：

| 模块 | 条目 | 当前判断（仅源码存在性，不是验收） |
|---|---|---|
| A 聊天与交互 | RM3-001～010 | 分支、收藏、模型切换、语音、搜索已有；多模型并行、代码独立编辑区、发送队列缺失 |
| B 上下文与缓存 | RM3-011～020 | 压缩、缓存前缀、Token 预算部分已有；统一装配、摘要编辑、真实 API 基准未完成 |
| C 长期记忆 | RM3-021～030 | 四层作用域、混合召回、Embedding、评测已有；分类标签、合并冲突、遗忘策略未完整 |
| D 项目工作空间 | RM3-031～040 | 工作区文件/终端已有；“项目首页、任务、成果、版本回滚、模板迁移”没有独立项目实体 |
| E 工具与执行扩展 | RM3-041～050 | 原生工具、PRoot、SSH、MCP 已有；统一执行契约、可选扩展框架仍部分 |
| F 自主智能体 | RM3-051～060 | 工具循环已有；目标驱动规划、并行 Agent、主子委派、预算与交付验证缺失 |
| G MCP 与 Skills | RM3-061～070 | MCP OAuth/传输、Skills 管理已有；资源提示词管理、依赖版本、安全审批仍部分 |
| H 浏览器与 Phone Use | RM3-071～080 | Phone Use 已有；浏览器工作区、网页提取、元素识别/操作、标签会话缺失 |
| I 自动化与后台 | RM3-081～090 | 只有每日一句/记忆整理/自动备份等固定 Worker；没有用户可建任务的调度中心 |
| J 交互式 UI 与创作 | RM3-091～100 | 媒体创作已有；声明式 GenUI、表单/图表/流程图、成果编辑归档缺失 |
| K 模型路由与成本 | RM3-101～110 | 多协议、OAuth 部分、额度、用量统计已有；多账号密钥、成本路由、请求级账本部分 |
| L 性能、安全与交付 | RM3-111～120 | APK 19.7MB、Android 8、双 ABI、CI 已有；万条压力、真实 API 基准、最终 120 项证据矩阵未完成 |

### 3.3 C 类：本轮根据 Kelivo 差异提出的新建议（18 条）

> 以下不是历史要求。它们是调查结论；是否进入 3.0 由用户决定。

| 编号 | 建议 | Kelivo 证据 | 价值/风险 |
|---|---|---|---|
| C-01 | 浏览器工作区（独立页面、标签、导航） | `lib/features/browser/pages/browser_page.dart`；`docs/browser.md` | 高价值；WebView 安全与体积成本高 |
| C-02 | 浏览器 Agent（DOM 提取、点击/输入/滚动） | `lib/core/services/browser/browser_tools_service.dart` | 可把“网页任务”变成真实执行 |
| C-03 | 书签/历史/下载/标签恢复 | 同 `docs/browser.md` | 体验补齐，低风险 |
| C-04 | 统一定时任务中心 | `lib/features/scheduled_tasks/pages/scheduled_tasks_page.dart`；`lib/core/services/scheduled_tasks_service.dart` | 高价值；后台可靠性是难点 |
| C-05 | 通知登记、提前准备、崩溃恢复 | `docs/ios-scheduled-tasks.md`；`scheduled_task_preparation.dart` | 决定“定时”是否可信 |
| C-06 | 工作区 Web App 沙箱与文件桥 | `docs/workspace-web-apps.md`；`workspace/pages` | 可做项目成果页；安全模型复杂 |
| C-07 | 工作区环境 UI（rootfs、挂载、环境变量） | `lib/features/workspace/pages/environment_page.dart` 等 | RM 工作区已有底层，缺产品化 |
| C-08 | 多密钥管理 | `lib/features/provider/pages/multi_key_manager_page.dart` | 多账号用户刚需；数据模型改动中等 |
| C-09 | 供应商分组/模型目录 | `provider_groups_page.dart`、`model_catalog_page.dart` | 大量供应商时的可管理性 |
| C-10 | 供应商余额/额度展示 | `provider_balance_page.dart` | 只展示真实接口值，不能估算 |
| C-11 | 声明式 GenUI | `lib/features/intelligent_ui/`；`docs/genui/` | 差异化强；协议、校验、注入风险高 |
| C-12 | GenUI 表单/图表/看板 | 同上，`ui_catalog.dart`、`genui_chart.dart` | 高成本，需版本化 Schema |
| C-13 | 记忆条目/轨迹 UI | `memory_entries_page.dart`、`memory_trace_page.dart` | RM 有召回解释，但缺统一查看/纠正入口 |
| C-14 | 用户画像/记忆分层展示 | `user_profile_page.dart`、`memory_settings_page.dart` | RM 四层更强，展示层可借鉴 |
| C-15 | 统计仪表盘 | `lib/features/stats/pages/stats_page.dart` | RM 已有 StatsPage，可补维度 |
| C-16 | 字体/主题细粒度设置 | `google_fonts_picker_page.dart`、`theme_advanced_settings_page.dart` | 低风险体验项，需防体积 |
| C-17 | Phone Use 可解释状态/接管 | `docs/android-phone-control.md`；`phone_control_settings_page.dart` | RM 已有守卫，可补可观测性 |
| C-18 | 聊天内代码/长文独立编辑 | `message_edit_page.dart`；`pubspec` 的 `re_editor` | 与 RM 工作区编辑器不同，需独立设计 |

### 3.4 D 类：必须由用户重新确认的决策（12 条）

| 编号 | 决策 | 冲突/原因 |
|---|---|---|
| D-01 | 120 条是否全部是 3.0 必须交付范围，还是只作为框架挑选子集 | 规划自己写“不等于120个全新功能”；若全做，工期和体积都不可控 |
| D-02 | 3.0 基线用 2.5.0 还是仍按 2.1.0 重算 | 规划写于 2.1.0；2.5 已新增工作区/Phone Use/媒体/记忆精度，旧基线已过期 |
| D-03 | RM 的 3.0 与上游 RikkaHub 的 3.x 版本号如何区分 | 历史里存在上游 `3.0.0/3.1.0` 提交，容易混淆 |
| D-04 | 120 项与 APK ≤25/30MB 的冲突如何取舍 | 2.5.0 已 19,725,309 B；再加浏览器/GenUI/多 Agent 很可能超限，不能删功能凑数 |
| D-05 | 浏览器是 3.0 核心还是可选扩展 | Kelivo 浏览器是完整子系统，安全/体积成本高 |
| D-06 | 通用定时任务是否进入 3.0 核心 | 后台执行受 Android 限制，需明确“到期不一定实时执行” |
| D-07 | “项目工作空间”与现有 Workspace 的关系 | RM 已有工作区文件/终端，但没有项目实体/任务/成果/版本；不能重复造两套 |
| D-08 | 自主 Agent、多 Agent、主子委派是否本轮做 | Kelivo 也没有多 Agent；这属于 RM 新设计，风险最高 |
| D-09 | GenUI 做到什么程度 | 21 组件/表单/图表/交互协议是完整子系统，非单个页面 |
| D-10 | 是否允许直接移植 Kelivo 代码 | Kelivo 是 AGPL-3.0；RM 也是 AGPL-3.0，但跨语言移植、第三方依赖（如 Syncfusion）需逐项法律审查 |
| D-11 | 官方账号 OAuth/订阅登录是否支持 | 只能支持供应商公开允许的接口；没有就明确不可用 |
| D-12 | 可选运行时/扩展的分发方式 | 规划允许可选扩展，但不能让核心依赖 Linux/Python/Node；需确认下载、校验、卸载策略 |

## 4. Kelivo 源码调查（固定 commit）

### 4.1 基线

| 项 | 值 |
|---|---|
| 仓库 | `Chevey339/kelivo` |
| Commit | `18c00a3cf6f36ff4e5bcefcd40ff2f5485abdfe5` |
| 版本 | `pubspec.yaml` 1.3.9+92 |
| 平台 | Flutter：Android/iOS/macOS/Windows/Linux；Android minSdk 7.0（Kelivo README） |
| 许可证 | AGPL-3.0（根 `LICENSE`） |
| 源码规模 | 5,809 个文件；克隆 133MB；`lib/features` 约 30 个功能域 |
| 架构 | Flutter + Provider + Drift(SQLite) + Hive；`lib/core/services` 分 API/记忆/MCP/工作区/搜索/调度等 |

### 4.2 经源码核对的功能域

| 功能域 | 证据（源码/文档） | 生产接线 |
|---|---|---|
| 浏览器 | `lib/features/browser/`、`lib/core/services/browser/browser_tools_service.dart`、`docs/browser.md` | `lib/features/home/services/tool_handler_service.dart` 注册浏览器工具；聊天工具菜单可打开 |
| 定时任务 | `lib/features/scheduled_tasks/`、`lib/core/services/scheduled_tasks_service.dart`、`docs/ios-scheduled-tasks.md` | `settings_page.dart` 的 `ScheduledTasksPage` 入口；`main.dart` 注入服务 |
| GenUI | `lib/features/intelligent_ui/`（catalog/runtime/widgets）、`docs/genui/` | `lib/features/chat/widgets/chat_message_widget.dart` 等接入消息渲染 |
| 工作区 | `lib/features/workspace/`、`lib/core/services/workspace/workspace_tools_service.dart`、`docs/workspace-web-apps.md` | `tool_handler_service.dart` 注册工作区工具；聊天工作区工具 UI |
| Phone Use | `lib/features/settings/pages/phone_control_settings_page.dart`、`docs/android-phone-control.md` | `local_tools_service.dart` 注册；无障碍服务 MethodChannel |
| 记忆 | `lib/core/services/memory/`、`memory_settings_page.dart`、`memory_trace_page.dart` | 记忆管线、工具与设置页均接线 |
| MCP | `lib/core/services/mcp/mcp_tool_service.dart`、`docs/mcp-oauth.md` | 设置页 MCP 入口、工具注入 |
| Skills | `lib/core/services/skills/`、`workspace/pages/skills_page.dart` | 助手/工作区设置入口 |
| 多密钥/供应商 | `multi_key_manager_page.dart`、`provider_groups_page.dart`、`provider_balance_page.dart`、`model_catalog_page.dart` | Provider 设置页导航 |
| 媒体创作 | `lib/features/media/`、`media_creation_page.dart` | 首页/创作入口 |
| 备份 | `lib/features/backup/`、WebDAV/S3 服务 | 设置页备份入口 |

### 4.3 关键结论

1. Kelivo 是**跨平台 Flutter 客户端**，不是 Android 原生；其工作区、浏览器、GenUI、调度都是长期独立子系统，不能当成“几个页面”估算。
2. Kelivo 根许可证是 **AGPL-3.0**，与 RM 的 AGPL 路线相容，但直接翻译 Dart 代码属于衍生作品，必须保留版权/许可、提供对应源码；第三方依赖（Syncfusion、liquid_glass、markstream 等）需单独审。
3. Kelivo 的 `PRODUCT.md` 明确把 RikkaHub 当作“positive reference, not surfaces to copy verbatim”；这与 RM 规划里“不盲目复制 Kelivo”是同一原则，双向都不应做表面照搬。
4. Kelivo 目前也没有“项目实体/多 Agent 委派”；RM3 的 D/F 模块是 RM 自己的产品设计，不是 Kelivo 功能移植。

## 5. RM 2.5.0 与 Kelivo 功能对照矩阵

> 判定口径：**已有** = 生产代码路径存在；**部分** = 只有底层/部分 UI；**缺失** = 未找到生产入口；**双方均无** = 两者都没有。没有做运行验收。

| # | 能力 | Kelivo 证据 | RM 2.5.0 现状 | 判定 |
|---|---|---|---|---|
| 1 | 消息分支树 | `chat_database_repository.dart` 分支行、消息版本 | `Conversation.kt` 的 `MessageNode`、`ChatPage.kt` 分支切换 | 双方已有；RM 结构更直接 |
| 2 | 消息收藏 | `message_favorites_repository.dart`、`favorites/` | `ui/pages/favorite/FavoritePage.kt` | 双方已有 |
| 3 | 多模型并行回答 | 未找到并行多流生产入口 | 未找到并行多流 | 双方均无；不是 Kelivo 强项 |
| 4 | 对话内切换模型 | `model_select_sheet.dart`、会话配置 | `ChatInput` 模型选择、会话配置快照 | 双方已有 |
| 5 | 聊天内代码/长文编辑 | `message_edit_page.dart`、`re_editor` 依赖 | 只有工作区 `WorkspaceFileEditorPage.kt`，非聊天内 | Kelivo 领先；RM 缺 |
| 6 | 语音连续交互 | `speech_to_text`、TTS 服务、语音页面 | `VoiceMode.kt`、`VoiceSessionController.kt`、`speech/` | 双方已有；均需真机验收 |
| 7 | 全库/会话搜索 | `conversation_search_page.dart`、消息搜索索引 | `HistoryPage.kt`、会话搜索/全局历史 | 双方已有 |
| 8 | 消息编辑/重生成 | `message_edit_page.dart`、版本 | `ChatMessage` 编辑、重生成、分支 | 双方已有 |
| 9 | 上下文压缩 | `compression_engine.dart`、`compression_planner.dart` | `CompressPrompt.kt`、`ChatRequestFactory` 压缩 | 双方已有 |
| 10 | 摘要编辑/重建 | `context_summary_editor_page.dart` | `CompressContextDialog.kt` 有触发，无独立摘要编辑页 | Kelivo 领先；RM 部分 |
| 11 | Token 预算/上下文诊断 | `context_usage_service.dart`、`context_dialog.dart` | 记忆/上下文预算部分，缺统一诊断面板 | Kelivo 领先；RM 部分 |
| 12 | 稳定缓存前缀 | 原生压缩/历史请求整形 | 2.5 有前缀稳定性回归与真实指标 | **RM 领先**；应保留 |
| 13 | 记忆作用域 | 用户画像 + 助手记忆，未见项目/会话四层 | 全局/助手/项目/会话四层，`MemoryContinuity.kt` | **RM 领先**；不要为对标降级 |
| 14 | 记忆提取/整理 | `memory_pipeline.dart`、`memory_extractor.dart` | `HistoryMemoryManager`、`MemoryConsolidator`、做梦 | 双方已有；RM 有更严评测 |
| 15 | Embedding/混合召回 | `embedding_api_service.dart`、`memory_repository.dart` | 2.5 混合召回、独立盲测 | RM 有量化证据；Kelivo 未同等披露 |
| 16 | 记忆轨迹/纠正 | `memory_trace_page.dart`、`memory_entries_page.dart` | 召回决策/解释有，统一查看入口弱 | Kelivo 体验领先；RM 部分 |
| 17 | 独立记忆评测 | 未见同口径公开集 | `Rm033*HoldoutTest`、2.5 独立集 | **RM 领先**；3.0 应沿用 |
| 18 | 项目实体/项目首页 | 只有 workspace 绑定，无 project 实体 | 只有 workspace，无 project 首页 | 双方均无；RM3-D 是新设计 |
| 19 | 文件树/文件编辑 | `workspace_files_page.dart`、`file_browser.dart` | `WorkspacePage.kt`、`WorkspaceFileEditorPage.kt` | 双方已有 |
| 20 | PRoot/终端/SSH | Android PROOT + 桌面原生 shell | `workspace/` 的 PRoot、`terminal/`、`SshTerminalTransport.kt` | 双方已有；RM SSH 是优势 |
| 21 | 工作区 Web App | `docs/workspace-web-apps.md`、workspace pages | 未找到 Web App 沙箱 | Kelivo 领先；RM 缺 |
| 22 | 项目任务/成果/版本 | 未见任务清单/成果版本 | 未见项目任务/成果版本 | 双方均无；RM3-D 是新设计 |
| 23 | MCP 传输/OAuth | `mcp_tool_service.dart`、`docs/mcp-oauth.md` | `McpSessionRegistry`、`McpOAuthCoordinator`、`McpToolCatalog` | 双方已有；RM 有重连/防重放补强 |
| 24 | Skills 加载/编辑 | `skills_page.dart`、`core/services/skills` | `SkillsPage.kt`、`SkillManager`、`SkillsTools` | 双方已有 |
| 25 | 工具审批/副作用防护 | `tool_approval_service.dart` | `PhoneUseTool` 敏感守卫、工具副作用恢复 | 双方已有；RM 需继续补 |
| 26 | 工具循环 | `tool_loop_runner.dart` | `ai/.../AgentLoop.kt`、`ChatService` | 双方已有 |
| 27 | 目标驱动/多 Agent/委派 | 未见 subagent/agent team | 只有工具循环，无规划/并行/委派 | 双方均无；RM3-F 是新设计 |
| 28 | 浏览器工作区 | `browser_page.dart`、`browser_tools_service.dart` | 只有通用 `WebViewPage.kt`，无浏览器 Agent | Kelivo 领先；RM 缺 |
| 29 | 浏览器安全/沙箱 | `docs/workspace-web-apps.md` 的 allowlist/隔离 | 无对应实现 | Kelivo 领先；RM 缺 |
| 30 | Phone Use | `docs/android-phone-control.md`、无障碍服务 | `PhoneUseTool.kt`、`PhoneController.kt` | 双方已有；RM 有坐标守卫 |
| 31 | 敏感操作守卫 | 手机控制文档的节点/快照校验 | `PhoneUseTool` 支付/删除命中测试 | 双方已有；需真机 |
| 32 | 定时任务中心 | `scheduled_tasks_page.dart`、`scheduled_tasks_service.dart` | 只有固定 Worker，无用户任务 | Kelivo 领先；RM 缺 |
| 33 | 通知/后台恢复 | `scheduled_task_preparation.dart`、通知服务 | 无通用实现 | Kelivo 领先；RM 缺 |
| 34 | 声明式 GenUI | `intelligent_ui/`、`ui_catalog.dart`、`docs/genui/` | 未找到 | Kelivo 领先；RM 缺 |
| 35 | 媒体创作 | `media_creation_page.dart`、media providers | `MediaCreationPage.kt`、`mediagen/` | 双方已有 |
| 36 | 文档生成/解析 | `syncfusion_flutter_pdf`、文档提取 | `document/` 解析 PDF/DOCX/PPTX/EPUB；生成链部分 | 双方部分；许可证需单独审 |
| 37 | 多协议模型 | `openai/chat_completions`、`claude`、`gemini`、`responses` | `ai/provider` 四协议、`ProviderManager` | 双方已有 |
| 38 | 多密钥 | `multi_key_manager_page.dart` | `ProviderSetting` 单密钥为主，未见多 key 管理 | Kelivo 领先；RM 缺 |
| 39 | 供应商分组/目录 | `provider_groups_page.dart`、`model_catalog_page.dart` | Provider 列表/模型列表，部分 | Kelivo 领先；RM 部分 |
| 40 | 官方 OAuth/额度 | `provider_oauth_adapter.dart`、`provider_balance_page.dart` | `AccountAuth`、`ChatGPTProvider`、`ProviderQuota` 部分 | 双方部分；以真实接口为准 |
| 41 | 用量统计 | `stats_page.dart`、usage 服务 | `StatsPage.kt`、`UsageRecorder` | 双方已有；维度不同 |
| 42 | Android 8/双 ABI/单 APK | Android 7+、3 ABI、跨平台 | minSdk 26、arm64/x86_64、单 universal APK | **RM 按既定政策领先**；不照搬 Kelivo |
| 43 | 备份/迁移 | WebDAV/S3、导入器 | 本地/WebDAV/S3 备份、Room 迁移 | 双方已有；需交叉迁移测试 |
| 44 | 许可证 | AGPL-3.0 | AGPL-3.0（上游继承） | 相容但需署名/源码/依赖审查 |
| 45 | APK 体积 | Flutter 多平台包，未在本机测量 | 2.5.0 = 19,725,309 B | 不可直接比较；RM 需守 25MB 红线 |

**矩阵结论**：
- RM 明确领先：四层记忆与无答案评测、缓存前缀稳定性、原生 Android 8/双 ABI/单 APK、SSH 工作区、Phone Use 守卫。
- Kelivo 明确领先：浏览器工作区、定时任务、GenUI、工作区 Web App、多密钥/供应商分组/模型目录、聊天内编辑器。
- 双方都没有：项目实体/任务/成果版本、多 Agent 委派、统一 120 项证据矩阵。
- 因此 3.0 不能写成“移植 Kelivo”；至少 D/F/I/J 中有一部分是 RM 自己的新设计。

## 6. 架构差异与可移植性

| 维度 | Kelivo | RM 2.5 | 影响 |
|---|---|---|---|
| 语言/UI | Dart/Flutter，跨 5 平台 | Kotlin/Compose，Android 单平台 | 不能直接复用代码；只能借鉴信息架构与交互 |
| 状态 | Provider/ChangeNotifier | Koin/ViewModel/StateFlow | 迁移需重写状态机 |
| 数据库 | Drift(SQLite)+Hive | Room+DataStore | 数据模型/迁移不能照搬 |
| 工作区 | PROOT + 桌面原生 shell + Web App 沙箱 | PRoot + SSH + 文件/终端 | RM 缺 Web App/环境管理 UI，底层可扩展 |
| 浏览器 | 自研 WebView 浏览器 + Agent + 书签/标签/下载 | 通用 WebView 页 | 需新建完整子系统，不能只加一个页面 |
| 定时 | 统一 ScheduledTasksService + 通知/提前准备 | 固定 Worker（每日一句/记忆/备份） | 需新建通用调度，不是加菜单 |
| GenUI | 原生 21 组件 + 版本化 DSL + 校验 | 无 | 需独立协议/渲染/安全层，成本最高 |
| Agent | 工具循环，未见多 Agent | AgentLoop + 工具循环 | 多 Agent 需新状态/预算/恢复模型 |
| 记忆 | 全局画像+助手记忆 | 四层作用域+评测 | RM 不应为“像 Kelivo”而降级 |
| 发布 | 多平台、3 ABI、Android 7 | 单 universal APK、双 ABI、Android 8 | 体积/兼容政策不同，不能直接对比 |

## 7. 技术可行性分析

| 能力 | 可行性 | 主要成本/前置 | 建议 |
|---|---|---|---|
| 工作区产品化（D/E） | 高 | 已有 PRoot/SSH/文件/终端；补环境管理、项目实体、任务/成果/版本 | 先做 D-M1，不要重写底层 |
| 浏览器（H） | 中 | WebView + DOM/无障碍 + 标签/书签/下载 + 沙箱；安全面大 | 作为独立里程碑，先只读提取再操作 |
| Phone Use（H） | 高 | 已有无障碍/快照/守卫；补跨应用与可解释状态 | 先补真机验收，不扩危险动作 |
| 定时任务（I） | 中 | WorkManager/AlarmManager + 通知 + 幂等 + 时区/重启 | 先做一次性/周期，后做条件任务 |
| GenUI（J） | 低-中 | 版本化 Schema、组件目录、表单/图表、注入防护、截图验收 | 先做只读组件，后做交互；不要一次上 21 组件 |
| 多 Agent（F） | 低 | 规划/预算/并发/委派/检查点/权限，RM 无现成模型 | 先做单 Agent 目标循环，再谈并行 |
| 多密钥/供应商（K） | 高 | 数据模型 + UI + 迁移；与现有 ProviderSetting 兼容 | 可作为 3.0 早期独立项 |
| 工作区 Web App（E） | 中 | 沙箱、桥、版本化文件 API、网络 allowlist | 与浏览器共享安全模型，后置 |
| 120 项全量并行 | 低 | 依赖交叉、体积、真机/API 证据 | 必须分期；不能把 120 项当成一个 sprint |

## 8. 冲突、风险与许可证

1. **范围冲突**：120 项覆盖 12 个子系统；规划自己说“不等于 120 个全新功能”。若全部按“新功能”做，3.0 将变成多个大版本叠加。
2. **体积冲突**：2.5.0 已 19,725,309 B，距 25MB 红线约 5.3MB；浏览器/GenUI/多 Agent/多平台资源很容易超限。规划禁止删功能/语言/ABI 凑数，因此必须按需扩展或调整政策，不能偷偷减。
3. **架构冲突**：Kelivo 是 Flutter/Drift，RM 是 Kotlin/Compose/Room；直接“移植代码”会带来状态、迁移、测试全重写。
4. **许可证**：Kelivo 根为 AGPL-3.0，RM 也为 AGPL-3.0；跨语言翻译仍属衍生，需保留版权、许可、源码提供与网络服务义务。第三方依赖（Syncfusion 等）可能不是 AGPL，禁止连带复制。品牌名/图标/截图不可照搬。
5. **竞品版本漂移**：规划写于 2026-12-04，本次固定的是 2026-12-08 的 Kelivo 1.3.9+92；两者不是同一 snapshot，功能对照只能代表最新版。
6. **基线漂移**：规划按 2.1.0 写，2.5.0 已新增工作区/Phone Use/媒体/记忆精度；120 项中一部分已经“事实完成”，必须先做 3.0-M0 重算，不能把已完成项重复立项。
7. **外部证据缺口**：2.5 仍有 13 项真机/凭据阻塞；缓存真实命中率未测；Compose 仪器化偶发超时根因未坐实。3.0 若声称“全面超越 Kelivo”，没有同机/同模型/同历史数据就是虚假结论。
8. **安全风险**：浏览器 prompt injection、GenUI 恶意内容、工作区路径穿越、Phone Use 支付/删除、MCP OAuth 令牌、定时任务后台执行，都需要独立威胁模型与审批。
9. **版本号混淆**：上游 RikkaHub 历史有 3.0.0/3.1.0 提交；RM 的 3.0 是产品规划，不是上游版本延续。发布时必须明确 `versionCode` 与 Tag 规则。

## 9. 建议开发顺序与验收标准（仅在用户批准后）

### 9.1 阶段

- **3.0-M0 需求重算（必须先做）**：以 2.5.0 为基线，把 120 项逐条标成“已实现/部分/缺失/不适用”，去掉已在 2.x 完成的项，确认 D 类 12 个决策。产出：更新版 120 项台账、范围决定、体积预算、依赖图。**没有 M0 不进入实现。**
- **3.0-M1 基础层**：B（上下文装配/压缩/诊断）、C（记忆分类/冲突/遗忘）、K（多密钥/供应商分组/成本账本）中用户批准的子集；先把数据模型与迁移稳定。
- **3.0-M2 工作空间与项目**：D（项目实体/首页/任务/成果/版本）+ E（统一执行契约/扩展框架）；复用现有 workspace/terminal，不新建第二套。
- **3.0-M3 自动化与浏览器/Phone**：I（定时任务中心）+ H（浏览器只读→操作、Phone Use 真机验收）；先做安全边界，再扩动作。
- **3.0-M4 GenUI 与创作**：J（只读组件→表单/图表→交互），与媒体创作/文档生成共用成果模型。
- **3.0-M5 Agent 与生态**：F（单 Agent 目标循环→检查点→预算→并行/委派）+ G（MCP/Skills 依赖、安全、资源管理）。
- **3.0-M6 集成与发布**：L（压力/兼容/无障碍/安全/迁移/真实 API）+ 120 项证据矩阵 + 候选 APK。没有用户最终批准不发布。

### 9.2 每项验收的最低门槛

1. **生产入口**：不是孤立页面/Demo，能从真实聊天/设置/项目进入。
2. **自动化**：JVM/仪器化/契约测试，失败即红；不得跳过、延长超时或降断言。
3. **六态台账**：未开发 → 开发中 → 代码完成 → 自动化通过 → 待真实环境验收 → 最终验收完成；后两态不得混写。
4. **真实证据**：真实 API 记录 cached tokens/费用；真机记录启动/帧率/内存/耗电；没有就标“待实测”，不编造。
5. **迁移/回滚**：从 2.5.0 升级、备份恢复、失败回滚；包名/签名/ABI/minSdk 不变。
6. **体积**：每次合并报告 APK 实际字节；超 25MB 必须走用户批准的专项，不得删功能/语言/ABI 凑数。
7. **安全**：路径穿越、越权、注入、凭据泄露、危险操作、依赖供应链逐项有测试或明确缺口。
8. **许可证**：新增 Kelivo 衍生代码/依赖必须在文件头与 NOTICE 标注来源、commit、AGPL 义务；第三方依赖单独审。

## 10. 本次调查覆盖范围与无法访问的来源

**已覆盖**：RM 全部分支/Tag/提交/删除文件/Issue/PR/评论/Release、GitHub Discussions（0）、本地 reflog/stash/悬空对象、`AGENTS.md`/`.agents`/`.claude`/`docs` 交接材料、Kelivo 固定 commit 源码与生产接线。

**无法访问/不足**：
- 原始聊天记录已删除，未找到导出；无法恢复用户逐条原话。
- 本机没有 Codex/Claude Code/DeepSeek/DSH 历史会话；没有其他 AI 的交接记忆文件。
- GitHub 私有内容、私信、已删除远端分支不可见；GitHub 代码搜索只覆盖默认分支，已用本地全分支检索补足。
- Kelivo 未构建/未运行测试；静态源码只能证明“代码路径存在”，不能证明体验、性能、真机行为。
- 规划文档是唯一完整历史载体；没有找到 3.0 的独立 Kelivo 调研文档、UI 稿或逐项需求表。

## 11. 直接回答“当初到底想做什么”

1. **想做 RM 的下一代个人 AI 工作空间**：从“聊天客户端”升级为“目标—计划—工具—成果—项目协作”的闭环，而不是只换 UI。
2. **想以 Kelivo 为竞争参照**：学习它的产品完整度（浏览器、工作区、调度、GenUI、供应商管理），但明确不盲目复制、不宣称未实测超越。
3. **想保持 RM 的原生优势**：Kotlin/Compose、M3E、Android 8、双 ABI、单 APK、无广告、AGPL、数据安全、长期记忆与缓存优化。
4. **想把 3.0 作为大版本框架**：12 模块、120 项、六态台账、真实 API/真机验收；先冻结，等 2.x 收口后再立项。
5. **没有想现在开工**：文档和 Issue 都反复写“冻结待立项”“不是启动指令”“3.0仍冻结”。

## 12. 还需要用户确认的问题

按优先级只问最少的必要问题：

1. **范围**：120 项是“全部必须交付”，还是“框架中挑选 M1 子集”？若全做，是否接受分期多年/多版本？
2. **基线**：是否同意把 3.0 基线改为 2.5.0（而不是 2.1.0），先做 M0 重算？
3. **体积**：若浏览器/GenUI/多 Agent 使 APK 超过 25MB，选择“按需扩展/可选下载”还是“调整 25MB 政策”？不能删功能凑数。
4. **代码复用**：Kelivo 只做 UX/架构参考，还是允许 AGPL 条件下的跨语言代码移植？后者需要逐依赖法律审查。
5. **首批**：M1 先做哪一组？建议优先 B/C/K（上下文、记忆、供应商），因为风险低、可量化；D/F/H/I/J 后置。

---

## 附录 A：120 条编号项原文清单（全部 B 类）

> 来源：`docs/OPTIMIZATION_PLAN_3.0.md`（提交 `17b36bd77`）。标题与验收意图为原文摘要；“证据等级”全部 B，原因是只有规划文档，没有逐条用户原话。编号与优先级不代表已批准。

### A. 聊天与交互（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-001 | 聊天信息层级与M3E一致性 | 关键页面视觉规范、浅深色和大字号截图验收。 | B |
| RM3-002 | 分支树及导航 | 多层分支可定位、切换、恢复，原记录不变。 | B |
| RM3-003 | 消息书签和标签 | 创建、检索、删除及备份恢复通过。 | B |
| RM3-004 | 多模型并行回答 | 独立流式状态、取消、用量和结果对比。 | B |
| RM3-005 | 对话内切换模型 | 协议适配、历史保留、能力不兼容提示。 | B |
| RM3-006 | 生成中编辑及发送队列 | 草稿恢复、顺序、取消和重试无重复发送。 | B |
| RM3-007 | 代码与长文独立编辑区 | 编辑、差异预览、版本保存及回退。 | B |
| RM3-008 | 选区局部改写 | 仅修改授权选区，支持撤销。 | B |
| RM3-009 | 连续语音交互 | 录音权限、中断、错误恢复和可用模型说明。 | B |
| RM3-010 | 全局搜索与快捷命令 | 跨授权范围检索、跳转、键盘及无障碍支持。 | B |

### B. 上下文与缓存（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-011 | 统一上下文装配引擎 | 四协议真实序列化契约和请求差异测试。 | B |
| RM3-012 | 自动压缩 | 按模型上下文容量与预算触发，不破坏原始记录。 | B |
| RM3-013 | 手动压缩与策略 | 可选择范围、模型、阈值与取消。 | B |
| RM3-014 | 摘要编辑与重建 | 展示来源，修改后可预测地重算上下文。 | B |
| RM3-015 | 撤销压缩 | 原始历史、分支及文件引用完整恢复。 | B |
| RM3-016 | 固定边界与关键消息 | 截断时保留用户指定内容及工具调用配对。 | B |
| RM3-017 | 分项Token预算 | 图片、附件、工具结果、记忆分别计量，超限提示。 | B |
| RM3-018 | 稳定缓存前缀 | 时间、记忆、工具排序、切换后台和分支回归。 | B |
| RM3-019 | 上下文诊断 | 展示构成、估算与服务端实测区别、首个差异位置，脱敏。 | B |
| RM3-020 | 真实API基准 | 20K/50K/100K/200K及模型允许范围，记录冷/热请求、5/11分钟间隔、实际cached tokens与费用。 | B |

### C. 长期记忆（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-021 | 分层记忆 | 全局、助手、项目、会话作用域及明确授权矩阵。 | B |
| RM3-022 | 记忆分类 | 事实、偏好、事件、任务、知识支持可编辑标签。 | B |
| RM3-023 | 来源和时间追踪 | 来源跳转、时间、置信度与变更记录。 | B |
| RM3-024 | Embedding接入 | API优先，可选本地模型，版本/维度校验，明确离线回退。 | B |
| RM3-025 | 混合召回 | 关键词、语义、时间和相关性融合，独立评测消融。 | B |
| RM3-026 | 合并与冲突 | 重复、数值更新、矛盾标记与回滚。 | B |
| RM3-027 | 重要度与遗忘 | 可配置保留策略，重要事实不被静默误删。 | B |
| RM3-028 | 后台整理与做梦 | 可查看输入范围、过程、结果及错误，不阻塞聊天。 | B |
| RM3-029 | 召回解释与纠正 | 来源、贡献原因、排除、编辑及撤销共享。 | B |
| RM3-030 | 质量评测 | 独立中英标注集、无答案、相似主题、跨项目及长历史；报告Recall@1/5、MRR、误召回和延迟。 | B |

### D. 项目工作空间（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-031 | 独立项目首页 | 建立、切换、归档和删除可恢复行为。 | B |
| RM3-032 | 多会话多助手 | 同项目共享授权资料，跨项目隔离。 | B |
| RM3-033 | 项目提示词知识与权限 | 配置继承顺序可见，变更影响明确。 | B |
| RM3-034 | 文件目录树 | 路径规范、搜索、引用和容量显示。 | B |
| RM3-035 | 文件操作 | 创建、上传、修改、移动、删除有权限和原子性。 | B |
| RM3-036 | 任务清单 | 状态、依赖、取消及重新打开后恢复。 | B |
| RM3-037 | 成果管理 | 报告、代码、生成物有来源及版本。 | B |
| RM3-038 | 文件版本回滚 | 保留变更历史，冲突不覆盖用户编辑。 | B |
| RM3-039 | 模板复制迁移 | 项目身份重建、路径重映射、凭据选择与校验。 | B |
| RM3-040 | 项目全链路 | 记忆、文件、会话、任务和成果端到端联动。 | B |

### E. 轻量工具与可选执行扩展（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-041 | 统一执行接口 | 原生、远程、可选本地适配器的能力声明、取消及错误契约。 | B |
| RM3-042 | Android原生工具集 | 文件读写、搜索、计算、文本转换和结构化处理，可在无额外运行时执行。 | B |
| RM3-043 | 原生文档及数据工具 | 常见CSV/JSON/Markdown及文件生成链路，复杂工作可转授权远程节点。 | B |
| RM3-044 | 远程SSH执行 | 用户自建主机、密钥管理、主机指纹确认、输出流与退出码。 | B |
| RM3-045 | 远程工具执行适配 | 远程MCP或用户自建沙箱，明确超时、权限、费用与连接状态。 | B |
| RM3-046 | 远程Shell与Git工作流 | 授权项目目录内命令、差异、提交及失败恢复，远程推送遵循用户授权。 | B |
| RM3-047 | 统一执行成果 | 文件、代码、日志与任务关联，可预览、导出和验证。 | B |
| RM3-048 | 执行资源与生命周期 | 并发、输出、时间、空间限制，取消与断线重连。 | B |
| RM3-049 | 工具隔离和审批 | 路径穿越、符号链接、越权、网络和危险操作测试。 | B |
| RM3-050 | 可选扩展框架 | 按需发现、安装、卸载、版本/ABI校验及容量提示；Python/Node/Linux具体运行时仅在后续技术验证及用户批准后立项，未安装时核心功能完整。 | B |

### F. 自主智能体与协作（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-051 | 目标驱动执行引擎 | 真实工具执行、状态持久化与终止条件。 | B |
| RM3-052 | 规划与动态重规划 | 依赖、失败及用户变更可追踪。 | B |
| RM3-053 | 执行过程展示 | 工具输入输出摘要、进度与错误分类，凭据脱敏。 | B |
| RM3-054 | 并行Agent | 独立上下文、并发上限、共享资源锁。 | B |
| RM3-055 | 主子Agent委派 | 结构化输入输出、超时及结果回收。 | B |
| RM3-056 | 授权成果共享 | 项目范围内共享文件，不传递未授权秘密。 | B |
| RM3-057 | 角色模型权限 | 每个Agent独立配置和最小权限。 | B |
| RM3-058 | 检查点与恢复 | 进程死亡、断线、重试不重复副作用。 | B |
| RM3-059 | 任务预算 | Token、费用、时间、并发限制与达到预算时停止。 | B |
| RM3-060 | 交付验证 | 汇总真实成果及测试证据，不把计划当完成。 | B |

### G. MCP与Skills生态（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-061 | MCP能力协商 | 协议版本及工具发现、断线恢复。 | B |
| RM3-062 | 传输支持 | HTTP/SSE，STDIO通过兼容远程或可选运行环境；无运行环境时明确不可用。 | B |
| RM3-063 | MCP OAuth | 标准授权、刷新、撤销及重连测试。 | B |
| RM3-064 | 工具资源提示词管理 | 来源、权限、刷新与重复名称隔离。 | B |
| RM3-065 | 服务配置迁移 | 导入导出、连接诊断、凭据选择。 | B |
| RM3-066 | Skills兼容 | 规范解析、依赖声明、描述及指令加载。 | B |
| RM3-067 | 技能创建编辑安装 | 预览来源、启停、删除及错误提示。 | B |
| RM3-068 | 依赖与版本 | 更新前差异、回退，未满足依赖不伪装可用。 | B |
| RM3-069 | 任务相关技能发现 | 按需加载、Token预算与不相关技能排除。 | B |
| RM3-070 | 技能安全 | 不可信内容、工具权限、外部网络与执行审批。 | B |

### H. 浏览器与Phone Use（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-071 | 浏览器工作区 | 独立页面状态及用户可见导航。 | B |
| RM3-072 | 网页提取 | 正文、结构及来源，处理不可信网页指令。 | B |
| RM3-073 | 元素识别 | 语义树和可见元素定位，失败可解释。 | B |
| RM3-074 | 网页操作 | 点击、滚动、输入、导航与元素过期处理。 | B |
| RM3-075 | 标签与会话 | 隔离Cookie及项目授权，清理和恢复。 | B |
| RM3-076 | 文件上传下载 | 显式授权、类型校验与成果保存。 | B |
| RM3-077 | 执行展示及接管 | 实时操作轨迹、停止、手动接管。 | B |
| RM3-078 | Phone Use定位 | 坐标边界、旋转、屏幕变化和权限撤销测试。 | B |
| RM3-079 | 跨应用任务 | 通过受支持的Android能力，取消及时生效。 | B |
| RM3-080 | 敏感操作 | 支付、账号、删除、隐私等按现有用户确认策略，防重复执行。 | B |

### I. 自动化与后台助理（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-081 | 统一调度中心 | 任务状态、来源与持久化队列。 | B |
| RM3-082 | 一次性任务 | 时区、执行时间、系统延迟及错过处理。 | B |
| RM3-083 | 周期任务 | 频率、夏令时、重复触发幂等。 | B |
| RM3-084 | 条件与事件任务 | 仅支持已授权可观测事件，触发条件可查。 | B |
| RM3-085 | 定时检索和摘要 | 真实数据来源与结果通知。 | B |
| RM3-086 | 历史及通知 | 成功、失败、延期与授权关闭说明。 | B |
| RM3-087 | 暂停恢复取消 | 执行中止、重试和副作用防重。 | B |
| RM3-088 | 项目助手记忆联动 | 固定作用域、删除项目后任务安全停用。 | B |
| RM3-089 | 远程长期任务 | 用户自建节点、状态同步、断连与凭据撤销。 | B |
| RM3-090 | 资源与可靠性 | 耗电、费用、调度误差、系统重启与进程死亡测试。 | B |

### J. 交互式UI与创作（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-091 | 声明式交互协议 | 版本化Schema、未知控件回退、数据大小上限。 | B |
| RM3-092 | 表单和输入控件 | 用户输入校验、可访问性与明确提交。 | B |
| RM3-093 | 交互图表及看板 | 数据和控件联动，错误与空数据状态。 | B |
| RM3-094 | 流程图及结构化图 | 安全解析、缩放、文本替代。 | B |
| RM3-095 | HTML预览 | 隔离沙箱，默认禁止任意网络、文件和系统桥接。 | B |
| RM3-096 | UI状态联动 | 状态恢复、用户触发操作及无隐式副作用。 | B |
| RM3-097 | 文档成果生成 | PDF/DOCX/XLSX/PPTX等按原生能力或已授权远程执行；真实文件可打开和校验。 | B |
| RM3-098 | 媒体创作区 | 图片、视频、音频按服务商能力，不能用占位结果。 | B |
| RM3-099 | 生成队列 | 真实进度、取消、失败分类、重试及历史。 | B |
| RM3-100 | 成果编辑导出归档 | 保留原始文件、用户可撤销修改、分享及项目归档。 | B |

### K. 模型路由与成本（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-101 | 模型协议 | 主流原生与兼容协议的请求/响应契约。 | B |
| RM3-102 | 官方账号授权 | 仅支持供应商公开允许的OAuth/订阅接口，不支持则明确标记。 | B |
| RM3-103 | 额度查询 | 仅展示授权接口提供的真实值和时间戳。 | B |
| RM3-104 | 多账号密钥 | 隔离、撤销、选择、脱敏及备份选项。 | B |
| RM3-105 | 任务模型选择 | 能力、上下文、媒体与工具支持约束。 | B |
| RM3-106 | 成本速度质量路由 | 可解释规则、用户覆盖及预算。 | B |
| RM3-107 | 故障切换 | 仅可重试请求自动切换，副作用幂等。 | B |
| RM3-108 | 请求级账本 | 输入/输出/缓存读写及币种，未知价格不当零。 | B |
| RM3-109 | 使用趋势 | 按项目/模型/时间统计，活动热力图及数据导出。 | B |
| RM3-110 | 诊断评测 | 脱敏请求结构、失败原因、真实能力及可重复测试。 | B |

### L. 性能、安全与交付（10项）

| 编号 | 标题 | 最低验收意图（原文摘要） | 证据等级 |
|---|---|---|---|
| RM3-111 | 模块化与按需扩展 | 核心不依赖可选环境，功能边界及构建契约。 | B |
| RM3-112 | APK体积 | 理想≤25MB、常规≤30MB、>35MB专项审查；同口径双ABI全语言Release；可选组件存储独立统计。 | B |
| RM3-113 | 压力测试 | 万条会话、多Agent、多任务、附件与连续操作。 | B |
| RM3-114 | 资源优化 | 冷启动、帧率、内存/PSS、耗电，记录同机基线和分布。 | B |
| RM3-115 | Android兼容 | API26至最新稳定版，真机与模拟器证据分开。 | B |
| RM3-116 | 适配与无障碍 | 平板折叠屏、横屏、200%字号、48dp与TalkBack。 | B |
| RM3-117 | 安全测试 | 提示词注入、越权、路径、凭据、工具及依赖供应链。 | B |
| RM3-118 | 数据升级与恢复 | 从2.1.0迁移、失败回滚、备份和跨设备一致性。 | B |
| RM3-119 | CI与外部验收 | 分层PR测试、完整master门禁、云端真机与真实API。 | B |
| RM3-120 | 最终集成交付 | 120项证据矩阵、2.1.0无回退、签名候选APK、中文说明与用户批准。 | B |
