# 预制 MCP 与 Skills（2.2 收敛策略）

> 本文件记录 2.1.0 真实用户反馈后的策略调整。2.1.0 已于 2026-12-04 冻结，
> 本次改动随下一个版本（2.2）发布；不创建 Tag / Release，不改更新源。

## 0. 为什么改

2.1.0 上线后收到一条真实反馈（`FB-1N0H5-VRN5G`）：

> 预制 mcp 插件和 skill 有的无法使用，建议保留必要的其他删除

逐项复核后确认三类问题：

1. 一次默认安装 8 个 MCP、10 个 Skill，其中 7 个需要用户自己的账号 / Key / OAuth；
   用户既不知道该填什么，也会把 401 当成 App 坏了。
2. GitHub MCP 清单写了“需要 PAT”，但没有任何地方把 PAT 注入请求，所以永远是 401。
3. Sequential Thinking 官方只有 STDIO（npx），Android 没有 Node 运行时；2.1.0 仍为它建了
   地址为空的 HTTP 服务，实际会去打 `localhost:80`。

## 1. 分层：默认提供 / 可选安装 / 移除

| 层级 | 规则 | 当前条目 |
|---|---|---|
| 默认提供 | 免费、无需账号、2026-12-05 实测可 `initialize` | 8 个 Skill + Context7 + Microsoft Learn |
| 可选安装 | 需要用户账号 / API Key / OAuth；默认不落文件、不建服务、不注入工具 | 微信读书、GitHub 助手、GitHub MCP、Exa、Tavily、Firecrawl、Notion |
| 移除 | 当前 Android 环境无法运行 | Sequential Thinking（`mcp.sequential-thinking`） |

### 默认 Skills（8）

`web-reader`、`study-coach`、`deep-research`、`doc-tools`、`data-analysis`、`code-review`、
`memory-curator`、`writer`。

能力审计（2026-12-05）：逐个 SKILL.md 对照生产工具注册表，引用的工具全部真实存在：
`workspace_read_file` / `workspace_shell` / `workspace_write_file` / `chart_display` /
`search_web` / `scrape_web` / `memory_list` / `memory_read` / `memory_write` /
`memory_str_replace` / `memory_append` / `memory_delete` / `project_memory_read` /
`mcp__<server>__<tool>`。没有发现依赖不存在工具的空洞 Skill，也没有两个完全重复的 Skill。
`writer` / `study-coach` 不需要外部工具，靠模型自身能力执行，属于正常 Skill。

### 可选 Skills（2）

- `weread`：需要 `WEREAD_API_KEY`（`wrk-…`），只在助手启用 `weread` 时注入原生工具；
- `github-helper`：优先用已启用的 GitHub MCP，否则用公开 REST（60 次/小时）。

### 默认 MCP（2）

`context7`、`microsoft-learn`：官方远端、无需 Key，实测 200。

### 可选 MCP（5）

`github`（PAT）、`exa`（exaApiKey）、`tavily`（tavilyApiKey）、`firecrawl`（路径 Key，
可 keyless）、`notion`（OAuth）。

## 2. 实测证据（2026-12-05）

方法：对每个地址发一条标准 JSON-RPC `initialize`（`protocolVersion=2025-06-18`，
`Accept: application/json, text/event-stream`），看是否返回真实 `serverInfo`。

| 条目 | 地址 | 结果 | 结论 |
|---|---|---|---|
| `mcp.context7` | `https://mcp.context7.com/mcp` | 200，返回 `protocolVersion` 与 capabilities | 默认提供 |
| `mcp.microsoft-learn` | `https://learn.microsoft.com/api/mcp` | 200，`Microsoft Learn MCP Server` | 默认提供 |
| `mcp.exa` | `https://mcp.exa.ai/mcp` | 200，无 Key 可 initialize（额度受限） | 可选，Key 放 `exaApiKey` |
| `mcp.tavily` | `https://mcp.tavily.com/mcp/` | 401（缺 Key） | 可选，Key 放 `tavilyApiKey` |
| `mcp.firecrawl` | `https://mcp.firecrawl.dev/v2/mcp` | 200，`firecrawl-fastmcp 3.42.0` | 可选，Key 可放路径模板 |
| `mcp.github` | `https://api.githubcopilot.com/mcp/` | 401 `missing required Authorization header` | 可选，PAT → `Authorization: Bearer` |
| `mcp.notion` | `https://mcp.notion.com/mcp` | 401 | 可选，走 OAuth |
| `mcp.sequential-thinking` | —（stdio/npx） | 无可用远端 | 移除 |

## 3. GitHub MCP 认证修复

2.1.0 的 `authField` 只是展示文案，没有真正注入。现在清单把注入位置数据化：

```json
{
  "auth": "pat",
  "authHeader": "Authorization",
  "authPrefix": "Bearer ",
  "version": 2,
  "legacyUrls": ["https://api.githubcopilot.com/mcp/"]
}
```

- 用户在「可选安装 · MCP → GitHub → 填凭据」输入 PAT，凭据存
  `McpCommonOptions.presetAuth`，不写进 headers / URL；
- 连接时 `resolvedRequestHeaders()` 注入 `Authorization: Bearer <PAT>`；
- 未填凭据时 `configIssue = MISSING_CREDENTIAL`，**不发起连接**，界面显示「待填写凭据」，
  不会再把 401 误报成服务故障；
- PAT 的 401 不再触发 OAuth（GitHub 授权服务器没有动态注册，走 OAuth 只会缺 `client_id`）。
- `toString()` 对凭据脱敏，日志 / 诊断不会出现明文。

Exa / Tavily 走 query 参数，Firecrawl 走 URL 路径模板，均由同一份 `presetAuth` 统一处理。

## 4. 升级迁移规则（只清未修改项）

升级时（`computeInstallPlan`）：

- **只清理** 2.1.0 误建、地址为空且用户没加过请求头的 Sequential Thinking 服务；
- 可选安装项如果 2.1.0 已装且 `userModified=false`：只把 `enable` 置 false（保留配置和文件），
  用户点「启用」即可恢复；顺手把旧地址/旧认证结构修正；
- `userModified=true` 的服务：地址、请求头、工具开关一律不动，也不删除；
- 用户自建 MCP / Skill：没有预制标记（`presetAuth.presetId` 或稳定 serverId），永不匹配；
- `removed=true`：升级、重启、恢复备份都不复活。

## 5. Token 与注入口径

- 未启用任何预制项：额外 Token = 0；默认 MCP 未连接成功前不注入任何工具。
- 工具注入三条件：用户启用 + 助手引用 + **当前真的连上**（`initialize` + `tools/list` 成功）。
- 禁用 / 待配置 / 待 OAuth 的服务只保留状态，不进入模型上下文。
- 工具数 ≤ 40 全量注入并稳定排序；> 40 走 `mcp_search_tools` + `mcp_call_tool`。
- 微信读书回包裁剪为书名/作者/进度字段，整包上限 12,000 字符；书架默认 30 条。

## 6. 未完成 / 待真实凭据

- 微信读书、GitHub、Exa、Tavily、Firecrawl、Notion 的真实账号联调需要用户自己的凭据；
  仓库与 CI 不含任何开发者密钥，只验证了「未配置时明确提示、不连接、不报 401」。
- APK 体积增量需 Release 构建产物对比，未测，不填估算值。
- 按 ABI 拆包（RM-073）属发布形态变更，需用户批准。
