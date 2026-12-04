# 预制 MCP 与 Skills（2.1.0）

官方预制扩展 = 一份随 App 分发的清单（`app/src/main/assets/presets/catalog.json`）+ 安装器 + 管理页。
不引入新的运行时、不常驻后台、不默认连接任何外部服务。

## 1. 落地方式

| 层 | 位置 | 说明 |
|---|---|---|
| 清单 | `assets/presets/catalog.json` | 18 项：10 个 Skill、8 个 MCP |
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

## 3. 预制 MCP（8 + 1 不可用）

2026-12-04 实测（`curl -s -o /dev/null -w "%{http_code}"`）：

| ID | 地址 | 传输 | 实测 | 授权 |
|---|---|---|---|---|
| `mcp.context7` | `https://mcp.context7.com/mcp` | streamable_http | 200，返回真实 initialize | 无 |
| `mcp.microsoft-learn` | `https://learn.microsoft.com/api/mcp` | streamable_http | 200，`Microsoft Learn MCP Server 1.0.0` | 无 |
| `mcp.exa` | `https://mcp.exa.ai/mcp` | streamable_http | 200 | 无 Key 可用，额度受限 |
| `mcp.firecrawl` | `https://mcp.firecrawl.dev/mcp` | streamable_http | 200，`firecrawl-fastmcp 3.42.0` | 需 Key 才能抓取 |
| `mcp.github` | `https://api.githubcopilot.com/mcp/` | streamable_http | 401 | PAT（`Authorization: Bearer`） |
| `mcp.tavily` | `https://mcp.tavily.com/mcp/` | streamable_http | 401 | API Key |
| `mcp.notion` | `https://mcp.notion.com/mcp` | streamable_http | 401 | OAuth 2.1（复用现有 `McpOAuthState`） |
| `mcp.sequential-thinking` | — | stdio（npx） | 不可用 | Android 无 Node 运行时，清单标 `available=false`，只做说明 |

地址、协议、认证方式写在清单里，凭据一律用户自填；仓库内没有任何开发者密钥。

## 4. Token 口径

- **未启用任何预制项**：额外扩展 Token = 0。预制 MCP 不写入 `mcpServers`，预制技能不进入 `skills` 目录，微信读书工具不装配。
- **启用技能**：系统提示里只有 `name + description`（现有 `createSkillTools`，描述截断 1024 字符），正文由 `use_skill` 按需读取。
- **启用 MCP**：沿用现有注入；工具数 ≤ 40 全量注入并**稳定排序**（服务器名、工具名），命中历史前缀缓存；> 40 切换为 `mcp_search_tools` + `mcp_call_tool` 两个元工具（调用统一走审批）。
- **工具返回**：微信读书回包裁剪为书名/作者/进度字段，整包上限 12,000 字符；书架默认 30 条。

以上为设计口径。实际请求 Token 增量与缓存命中需在 CI 产出的请求日志上核对，未测前不写成结论。

## 5. 未完成 / 待联调

- 微信读书：代码路径完整，但仓库与 CI 没有真实 `WEREAD_API_KEY`，**未做真实账号联调**，只验证“无 Key 时明确报错”。
- GitHub / Tavily / Notion / Firecrawl：配置引导已就位，真实授权调用待用户凭据。
- APK 体积增量：需 Release 构建产物对比，当前未测，不填估算值。
- 按 ABI 拆包（RM-073）未做，属发布形态变更，需批准。
