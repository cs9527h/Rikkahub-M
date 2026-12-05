# 预制 MCP 与 Skills（2.1.0 起，2.1.1 修订）

官方预制扩展 = 一份随 App 分发的清单（`app/src/main/assets/presets/catalog.json`）+ 安装器 + 管理页。
不引入新的运行时、不常驻后台、不默认连接任何外部服务。

## 1. 落地方式

| 层 | 位置 | 说明 |
|---|---|---|
| 清单 | `assets/presets/catalog.json` | 18 项：10 个 Skill、8 个 MCP（其中 1 项由内置工具承担） |
| 技能正文 | `assets/presets/skills/<name>/SKILL.md` | 安装时复制到 `filesDir/skills`，用户可以改、可以删 |
| 状态 | `Settings.presetExtensions` | `removed/disabled/userModified/installedVersion/serverId`，随备份走 |
| 安装器 | `data/presets/PresetInstaller.kt` | 启动首帧后 `sync()`，只补缺失项 |
| 管理页 | 设置 → 预制扩展 | 单项/批量启停、删除、恢复、导入入口 |
| 模型侧 | `SkillManager.listSkills()` 过滤 + `ChatToolFactory` 按需装配 | 删除/禁用项不进入任何模型请求 |

### 删除语义（强约束）

- `removed=true` 后：删技能目录 / 删 `mcpServers` 条目（连同 OAuth 状态）/ 从所有助手的 `enabledSkills` 移除；
- 安装器**永远跳过** `removed` 项：重启不恢复、升级不恢复、恢复旧备份也保持删除；
- 只有用户在管理页点“恢复”才清标记并重新安装；
- `disabled` 同样持久化：技能文件保留但不可见，MCP 的 `enable=false`。

## 2. 预制 Skills（10）

| ID | 名称 | 实际能力 | 依赖 |
|---|---|---|---|
| `skill.weread` | 微信读书 | `weread_shelf/progress/notes/stats/search`，Kotlin 原生调官方 Agent API | 用户自填 `WEREAD_API_KEY` |
| `skill.web-reader` | 网页阅读 | `scrape_web` / `search_web` 正文提取与摘要 | 无 |
| `skill.study-coach` | 学习助手 | 知识卡、练习、错题归类、复习计划 | 无 |
| `skill.deep-research` | 深度研究 | 多轮检索、来源表、冲突标注 | 无 |
| `skill.doc-tools` | 文档处理 | `workspace_read_file` / `workspace_shell` 读取与转换 | 工作区有对应 CLI 时才能解析 PDF/Office |
| `skill.data-analysis` | 数据分析 | `workspace_shell` 计算 + `chart_display` 出图 | 有 python3 时脚本可复现 |
| `skill.code-review` | 代码助手 | 读代码、最小修复、回归命令 | 无 |
| `skill.github-helper` | GitHub 助手 | 优先 GitHub MCP；否则公开 REST（60 次/小时） | 私有仓库需 PAT |
| `skill.memory-curator` | 记忆管理 | `memory_*` 检索、冲突检查、整理 | 无 |
| `skill.writer` | 内容创作 | 文章/报告/邮件结构与改写 | 无 |

技能只描述**当前真实存在的工具**，没有把提示词包装成“可调用工具”。`weread` 的工具仅在助手的 `enabledSkills` 含 `weread` 时注入。

## 3. 预制 MCP（8）

2.1.1 的认证口径：PAT / API Key 由清单声明注入位置，用户只填令牌本身；只有 `auth=oauth` 的项才走 OAuth。

| ID | 地址 | 传输 | 认证（清单声明） | 2026-12-05 实测 |
|---|---|---|---|---|
| `mcp.context7` | `https://mcp.context7.com/mcp` | streamable_http | 无 | initialize + tools/list（2 个）+ `resolve-library-id` 实调成功 |
| `mcp.microsoft-learn` | `https://learn.microsoft.com/api/mcp` | streamable_http | 无 | initialize + tools/list（3 个）+ `microsoft_docs_search` 实调成功 |
| `mcp.exa` | `https://mcp.exa.ai/mcp` | streamable_http | `exaApiKey` 查询参数 | 无 Key / 假 Key 均被 Cloudflare 403；必须配置真实 Key 才能连接 |
| `mcp.tavily` | `https://mcp.tavily.com/mcp/` | streamable_http | `tavilyApiKey` 查询参数 | 无 Key 返回 401（带 OAuth 元数据）；带 Key 形态 initialize + tools/list（5 个）通过 |
| `mcp.firecrawl` | `https://mcp.firecrawl.dev/v2/mcp` | streamable_http | `{key}` 路径，可选 | keyless initialize + tools/list（3 个）+ `firecrawl_search` 实调成功 |
| `mcp.github` | `https://api.githubcopilot.com/mcp/` | streamable_http | PAT：`Authorization: Bearer` | 无令牌 401；GitHub 不提供 OAuth 动态注册，**不能走 OAuth** |
| `mcp.notion` | `https://mcp.notion.com/mcp` | streamable_http | OAuth 2.1 | 401 + `registration_endpoint` + `client_id_metadata_document_supported=true`，可自动注册 |
| `mcp.sequential-thinking` | —（内置 `sequential_thinking` 工具） | native | 无 | 不建 MCP 服务；应用内原生实现，无 Node.js 依赖 |

### 认证映射规则

- `auth=pat` / `api_key`：连接前检查凭据，缺失时状态是“待配置”，**不发起请求、不自动进入 OAuth**；
- 凭据注入位置三选一：请求头（`authHeader` + `authPrefix`）、查询参数（`authQueryParam`）、URL 路径（`authUrlTemplate` 的 `{key}`）；
- `auth=oauth`：401 才进入授权流程；`McpPresetAuth.mode` 非 `oauth` 时 401 直接显示“凭据无效”；
- 凭据只存 `McpCommonOptions.presetAuth.credential`，不写进 `headers` / `url`，日志与 `toString` 均脱敏；
- 用户手写的同名请求头优先于预制凭据，避免重复 `Authorization`。

### 状态语义

| 状态 | 含义 | 颜色 |
|---|---|---|
| `Connected` | initialize + tools/list 成功且至少有一个工具 | 绿色（唯一绿色） |
| `Connecting` / `Reconnecting` / `Authorizing` | 进行中 | 主色 |
| `NeedsAuthorization` | OAuth 待授权（正常中间状态） | 第三色 |
| `NotConfigured` | 缺地址 / 缺凭据 / 缺运行时 / 由内置工具承担 | 第三色 |
| `Error` | 失败，列表只显示可操作提示，原始异常折叠 | 错误色 |
| `Disabled` | 用户关闭开关；即使上次连接成功也不显示绿色 | 灰色 |

工具注入同时要求：开关打开 + 助手引用 + **当前真的连接成功**；仅凭历史工具表不再注入。

## 3.1 2.1.0 → 2.1.1 迁移

- 2.1.0 误建的 Sequential Thinking 空地址 HTTP 服务会被移除（空地址不再退化成 `localhost:80`），改为内置工具，首次同步写入助手本地工具；
- Firecrawl 旧地址 `https://mcp.firecrawl.dev/mcp` 修正为 `/v2/mcp`，并挂上路径 Key 规格；
- GitHub 清掉“点过授权但没拿到令牌”的残留 OAuth 状态，改为 PAT 待配置；
- 仅当服务仍是旧版地址且 `presetAuth == null` 时才迁移；用户改过地址、请求头、启停或已删除的项一律不动；
- 迁移幂等：写入 `presetAuth` 后再次同步不会重复修改。

## 4. Token 口径

- **未启用任何预制项**：额外扩展 Token = 0。预制 MCP 不写入 `mcpServers`，预制技能不进入 `skills` 目录，微信读书工具不装配。
- **启用技能**：系统提示里只有 `name + description`（现有 `createSkillTools`，描述截断 1024 字符），正文由 `use_skill` 按需读取。
- **启用 MCP**：沿用现有注入；工具数 ≤ 40 全量注入并**稳定排序**（服务器名、工具名），命中历史前缀缓存；> 40 切换为 `mcp_search_tools` + `mcp_call_tool` 两个元工具（调用统一走审批）。
- **工具返回**：微信读书回包裁剪为书名/作者/进度字段，整包上限 12,000 字符；书架默认 30 条。

以上为设计口径。实际请求 Token 增量与缓存命中需在 CI 产出的请求日志上核对，未测前不写成结论。

## 5. 未完成 / 待联调

- 微信读书：代码路径完整，但仓库与 CI 没有真实 `WEREAD_API_KEY`，**未做真实账号联调**，只验证“无 Key 时明确报错”。
- GitHub / Tavily / Notion / Exa：配置引导与认证映射已就位，真实授权调用待用户凭据；GitHub 明确只支持 PAT。
- Exa：本机探测被 Cloudflare 以 1010 拒绝（含假 Key），需真实 Key 复验。
- APK 体积增量：需 Release 构建产物对比，当前未测，不填估算值。
- 按 ABI 拆包（RM-073）未做，属发布形态变更，需批准。
