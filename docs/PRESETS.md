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

`github`（PAT → Bearer 头）、`exa`（`x-api-key` 头，可匿名受限）、`tavily`（Bearer 头，
可 keyless 受限）、`firecrawl`（Bearer 头，可 keyless）、`notion`（OAuth）。

## 2. 服务端契约核对（2026-12-05）

核对方法：逐项对照官方文档的端点、传输方式、鉴权方式与必填参数；再从本机对每个地址发一条
标准 JSON-RPC `initialize`（`protocolVersion=2025-06-18`，
`Accept: application/json, text/event-stream`），记录实际状态码与回包。

| 预制 | 官方文档 URL | 官方传输 / 端点 | 官方鉴权 | 我们发的实际请求与实测 | 与官方一致 |
|---|---|---|---|---|---|
| Context7 文档查询 | https://context7.com/docs/resources/all-clients | Streamable HTTP，`https://mcp.context7.com/mcp` | 可选 Key：`Authorization: Bearer` 或 `Context7-API-Key` 头；匿名受限可用 | `POST /mcp`（无凭证）→ 200，回 `protocolVersion 2025-06-18` 与 capabilities | 一致。默认匿名、不预置 Key |
| Microsoft Learn | https://learn.microsoft.com/en-ie/training/support/mcp | Streamable HTTP，`https://learn.microsoft.com/api/mcp` | 无需鉴权 | `POST /api/mcp`（无凭证）→ 200，`serverInfo = Microsoft Learn MCP Server` | 一致。默认提供 |
| GitHub MCP | https://github.com/github/github-mcp-server | Streamable HTTP，`https://api.githubcopilot.com/mcp/` | PAT → `Authorization: Bearer <PAT>`；不走 OAuth | 无凭证 `POST /mcp/` → 401 `missing required Authorization header`；我们把 PAT 注入 `Authorization: Bearer` 头 | 一致。PAT 模式，不触发 OAuth 流程 |
| Exa 语义搜索 | https://exa.ai/docs/get-started/exa-mcp | Streamable HTTP，`https://mcp.exa.ai/mcp` | 可选 Key：`x-api-key` 头；匿名受限可用 | 无凭证 `POST /mcp` → 200（受限额度）；Key 走 `x-api-key` 头 | 一致。已从旧版 `exaApiKey` 查询参数改为官方 `x-api-key` 头 |
| Tavily 网络搜索 | https://docs.tavily.com/documentation/integrations/claude | Streamable HTTP，`https://mcp.tavily.com/mcp/` | OAuth 或 `Authorization: Bearer tvly-…`；匿名经 `X-Tavily-Access-Mode: keyless` 受限 | 裸请求 → 401；带 `X-Tavily-Access-Mode: keyless` → 200；Key 走 `Authorization: Bearer` 头 | 一致。已从旧版 `tavilyApiKey` 查询参数改为官方 Bearer 头 |
| Firecrawl 网页提取 | https://docs.firecrawl.dev/authentication | Streamable HTTP，`https://mcp.firecrawl.dev/v2/mcp` | 可选 Key：`Authorization: Bearer fc-…`；匿名受限可用 | 无凭证 `POST /v2/mcp` → 200，`serverInfo = firecrawl-fastmcp 3.42.0`；Key 走 Bearer 头 | 一致。已从旧版 URL 路径模板改为官方 Bearer 头 |
| Notion | https://developers.notion.com/docs/get-started-with-mcp | Streamable HTTP，`https://mcp.notion.com/mcp`（另提供 `/sse`） | 一键 OAuth 授权 | 未授权 `POST /mcp` → 401；客户端走动态注册 OAuth | 一致。可选安装，待授权状态引导 OAuth |
| Sequential Thinking | https://github.com/modelcontextprotocol/servers/tree/main/src/sequential-thinking | 仅 STDIO（`npx`），无官方远端 | — | Android 无 Node 运行时，无法起子进程；不建远端空壳 | 一致。已下线，仅清理未改过的旧空壳 |
| 微信读书（Skill，非 MCP） | https://weread.qq.com/r/weread-skills | 原生技能调用内置工具，无远端 MCP 端点 | 用户自填 `WEREAD_API_KEY`（`wrk-…`） | 未在 CI 用真实凭据联调；缺 Key 时调用明确报错 | 部分一致。真实账号链路待用户凭据验证 |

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

Exa 走 `x-api-key` 头，Tavily / Firecrawl 走 `Authorization: Bearer` 头，均由同一份 `presetAuth` 统一处理；
三种机制（header / query / URL 模板）在注入层都保留并有单测覆盖，当前清单只使用官方约定的头注入。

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

- 微信读书、GitHub、Notion 的真实账号联调需要用户自己的凭据；Exa / Firecrawl 匿名受限
  已实测 200，Tavily 匿名 `X-Tavily-Access-Mode: keyless` 已实测 200；带 Key 的完整额度链路
  未在 CI 验证。仓库与 CI 不含任何开发者密钥。
- APK 体积增量需 Release 构建产物对比，未测，不填估算值。
- 按 ABI 拆包（RM-073）属发布形态变更，需用户批准。
