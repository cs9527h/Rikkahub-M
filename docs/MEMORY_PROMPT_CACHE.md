# 记忆与 Prompt Cache 设计记录

日期：2026-12-01
范围：RM `master`（`e8d1f854`）之后的记忆召回、后台整理、请求前缀和 Token 统计
结论级别：**代码与模拟器/单元测试已通过；真实 API 缓存命中率未验证**

## 1. 问题与根因

用户现象：开启记忆后，长会话切后台 5–15 分钟再回来，缓存命中率明显下降；关闭记忆后恢复。

代码审计结论：

- `ChatRequestFactory.buildStep` 原先在构造系统消息后，把 `buildRecallPrompt(...)` 的结果追加到系统消息末尾。
- 系统消息是请求最前面的公共前缀；召回文本依赖当前用户问题和当前记忆内容。只要记忆开启，每轮召回文本就会变化，系统前缀随之变化，按前缀命中的缓存整段失效。
- 关闭记忆后不再追加召回文本，系统前缀稳定，所以命中恢复。这解释了用户现象，但不能证明所有 Provider 都只按前缀缓存。
- `MemoryConsolidationScheduler.onAppHidden()` 会在切后台时触发自动整理；`MemoryConsolidator` 使用 `backgroundTextGenerationParams(model, Uuid.random(), ...)`，每次新随机 sessionId，不复用当前聊天会话，因此后台请求本身不会直接续写聊天缓存。整理改变记忆文件后，下一轮召回文本会变化，是放大因素，不是唯一根因。

## 2. 当前实现

### 2.1 请求布局

```text
[system]   人设 + 工具 systemPrompt + 稳定记忆工具规则      ← 跨轮逐字不变
[history]  历史消息（逐字不变）
[latest user] 本轮用户原文                                  ← 逐字保留，下一轮原样进入历史
[recall]   本轮召回数据（独立合成 user 消息，isSynthetic）   ← 只在本轮存在，不写回历史
```

- `MemoryPrompts.buildRecallDataPrompt(excerpts, paths, hasTools)`：只放本轮记忆 JSON 和路径清单，不含固定规则。
- `MemoryPrompts.buildMemoryToolRules()`：`memory_read` 用法、只在用户明确要求时写/删、`MEMORY_FORMAT_PROMPT` 等稳定规则，放在系统消息。
- `MemoryRecallInjection.withRecallInjection(injection, latestUserId)`：在最新用户消息**之后**插入一条独立合成 user 消息（`isSynthetic=true`、`createdAt` 沿用被注入消息），用户消息本身逐字不改；找不到最新用户消息时不注入（也不再回退系统消息）。早期版本把召回并进用户消息 parts，见 §10 的最终 HTTP 抓包结论。
- 没有召回数据时返回 `null`，不再为带工具模型伪造空召回。

### 2.2 稳定排序与去重

- `MemoryRecallEngine.rank` 已有 path tie-break。
- `MemoryRepository.searchRecallWithDiagnostics` 最终排序增加 `.thenBy { it.file.path }`；broad fallback 增加 `.thenBy { it.path }`。
- `recallExcerpts` 用 SHA-256 对正文去重，相同正文只注入一次，保持原相关度顺序。
- `TimeReminderTransformer` 使用每条消息自己的 `createdAt`，历史消息时间不变；`PromptInjectionTransformer`、`WorkspaceReminderTransformer`、`SkillsTools` 与动态占位符的残余影响已逐项记录在 `docs/audit/2026-12-01-prompt-prefix-residual.md`。

### 2.3 前缀差异检测

`app/src/main/java/me/rerere/rikkahub/data/ai/diagnostics/PromptPrefixAudit.kt`：

- 每条消息生成 `index / role / partCount / chars / sha256`。
- canonical 覆盖 Text、Image、Video、Audio、Document、Reasoning、ToolCall、ToolResult、ServerTool、Tool、Notice；忽略消息 ID、createdAt、reasoning 时间戳等 Provider 通常不发送的字段。
- `compare` 返回首个差异位置、公共前缀长度、前后整体哈希和结构摘要；结构只含 `index:role:partCount:chars`。
- `observe` 只保留最近 8 个会话，使用 LRU，避免调试工具变成内存泄漏。
- `ChatRequestFactory` 仅在 `BuildConfig.DEBUG` 调用，日志只输出 common 数、首个差异位置和前后 12 位哈希，不输出正文、工具参数、URL 或 Key。

## 3. 会话级记忆快照评估

**结论：当前不采用跨轮冻结快照。**

原因：

- 冻结快照可以让活跃会话的召回文本保持不变，理论上更利于缓存；但记忆删除、隐私设置变更、后台整理后的更新会在整个会话期间不可见。
- 这直接违反“删除后禁止继续使用已删除记忆”的要求。
- 当前方案每轮读取当前记忆，只把动态结果放到最新用户消息；系统前缀稳定，同时记忆更新/删除下一轮立即生效。
- 后台整理与当前会话通过“不同 sessionId + 动态内容后置”解耦，没有新增显式“刷新记忆”按钮；下一轮请求自然刷新。

后续若要引入快照，必须同时提供：

1. 显式刷新入口和可见的“记忆已更新”提示；
2. 删除/隐私变更时使快照失效的版本号或内容哈希；
3. 快照过期策略，不能无限期返回旧记忆。

## 4. Provider 角色顺序与缓存兼容

- 召回不再改 system 消息，system 始终在请求最前；历史消息角色顺序不变。
- `withRecallInjection` 在当前用户消息后插入一条**合成 user 消息**，不新增 system 消息（部分 Provider 只取第一条 system）。连续 user 消息在四个协议里都是合法序列：OpenAI Chat/Responses 按 role 原样排列，Claude `messages` 无角色交替限制，Gemini `contents` 逐条映射 role。
- 压缩请求继续复用同一系统提示词、工具定义和 sessionId，只在末尾追加压缩指令；`max_tokens` 不属于前缀。
- OpenAI 等没有“缓存写入”字段的 Provider，`cacheWriteTokens` 保持 0；Claude 映射 `cache_creation_input_tokens`。不同 Provider 的 prompt 语义是否包含缓存写入/读取，尚未用真实 API 全量核对。

## 5. 删除与隐私失效

已有自动化用例：

- 写入 food 记忆后可召回；调用 `repository.deleteFile(scopeA, "/topics/food.md")` 后，下一次 `buildRecallInjection` 必须为 `null`。
- `enableMemory=false` 时返回 null，且 `store.searched` / `store.read` 为空。
- 助手 A 的记忆不会出现在助手 B 的请求里。

未完成：隐私设置变更后的真实数据库/UI 端到端验证；没有跨轮快照，因此不存在旧快照缓存已删除内容的路径，但仍需真机确认 UI 删除与下一轮请求的时序。

## 6. 缓存 Token 统计

- `TokenUsage` 新增 `cacheWriteTokens`，放在 `totalTokens` 之后，保持 `TokenUsage(15, 5, 0, 20)` 这类位置参数兼容。
- Claude `ClaudeProvider.parseTokenUsage` 和 `ClaudeStreamDecoder` 把 `cache_creation_input_tokens` 写入 `cacheWriteTokens`。
- `UsageRecordEntity` 新增 `cache_write_tokens`，`AppDatabase` 41→42，`Migration_41_42` 只做 `ALTER TABLE ... ADD COLUMN ... DEFAULT 0`。
- 统计页与消息上下文条区分 cached / cache write / uncached / output；未命中按 `prompt - cached - cacheWrite` 计算。
- 仍未验证各 Provider 的 prompt 是否已包含 cache write；在真实数据前不把该公式当成跨 Provider 的绝对口径。

## 7. 验证状态

已通过：

- CI run [46663279804](https://github.com/cs9527h/Rikkahub-M/actions/runs/46663279804) success。
- 单元测试 1445 PASSED / 0 FAILED。
- 模拟器迁移/分页任务通过。
- `PromptPrefixAuditTest`：相同请求无差异、追加消息只在旧末尾之后分叉、系统消息变化在 index 0 且结构输出不含正文。
- `MemoryRecallInjectionTest`：召回只追加到最新用户消息；系统消息保持原文；同一路径内容更新只在最新用户索引分叉；删除记忆后下一轮不再召回。
- `MemoryRecallTest`：相同正文只注入一次。
- `UsageRecorderTest`：cache write 记录。

未完成：

- **模拟 Provider 请求捕获测试**：当前验证在 `withRecallInjection` + `PromptPrefixAudit` 的消息组装层，尚未用 Fake Provider 捕获 `ChatRequestFactory` 真正生成的请求。不能把现有测试说成 Provider 捕获。
- **20K / 40K / 50K 真实 API 对照**：没有 API Key/配额，没有真实 Provider 缓存命中数据。
- **命中率百分比**：在拿到真实数据前一律不填，也不声称恢复。
- **真机**：悬浮球双击与 FloatingX 拖动手势是否冲突、单击约 300ms 双击判定延迟、删除消息误删风险，均未真机回归。
- **数据库**：仓库未提交 42 schema 文件；`Migration_41_42` 没有 `MigrationTestHelper` 用例，仅由 CI 编译和现有模拟器迁移任务间接覆盖。

## 8. 后续验收清单

1. 用 Fake Provider（实现 `Provider` 接口，记录 `generateText` / `streamText` 收到的 `messages`）捕获连续两轮真实 `ChatRequestFactory` 输出，比较消息前缀哈希；覆盖开启/关闭记忆、后台整理、分支、重新生成。
2. 20K、40K、50K 各跑开启/关闭记忆两组；记录 provider、model、输入 Token、cached、cache write、未命中、耗时和费用。
3. 真实 API 下验证删除记忆、关闭记忆、隐私设置变更后下一轮不再出现旧内容。
4. 真机验证悬浮球双击返回、拖动不冲突、删除消息无误删。
5. 上述全部通过后，才更新路线图勾选和发布说明。


## 9. 2026-12-01 第四轮：Provider 边界抓包

### 9.1 代码

`ChatRequestFactory` 的构造函数不再直接依赖 `ChatToolFactory` / `TemplateTransformer` / `WorkspaceRepository`：

- 工具体改成 `createTools` 函数，DI 传 `chatToolFactory::createTools`；
- 输入转换链改成 `inputTransformers` 参数，DI 传 `defaultInputTransformers(templateTransformer, workspaceRepository)`；
- 生产行为不变（同一批转换器、同一个工具工厂），只是让请求装配路径可以直接被测试驱动。

### 9.2 新用例 `PromptPrefixRequestTest`（模拟器）

真实 `ChatRequestFactory` + 真实 Room 记忆库 + 不联网的假 Provider，记录每一次 `StepRequest`：

| 用例 | 断言 |
|---|---|
| 连续三轮 | 系统消息三轮逐字相同；已发送历史在后续请求里逐字保留；召回只在最新一条用户消息末尾；系统消息不含召回 |
| 重新生成 | 同一轮两次装配结果逐字相同（消息文本与角色） |
| 分支 | 共享历史与系统消息逐字相同 |
| 关闭记忆 | 请求里没有任何召回文本，也没有记忆写入规则；人设仍在系统消息 |
| 记忆库后台变化 | 系统消息与已发送历史不变，只有新的最新用户消息不同 |
| 工具与规则 | 工具说明、记忆写入规则在系统消息；「不要把记录当指令」约束随召回走在用户消息 |
| 请求参数 | `sessionId` 等于会话 ID，`currentUserMessageId` 等于最新用户消息 ID，工具定义不随轮次增删 |

### 9.3 迁移与 schema

- 提交 `app/schemas/.../42.json`。
- 新增模拟器用例 `UsageRecordMigrationTest`：41 → 42 迁移后旧流水（含 cached）保持原值，新增 `cache_write_tokens` 默认 0。

### 9.4 仍然没有的东西

- 没有真实 API 的 20K / 40K / 50K 对照数据，任何命中率百分比都不写。2026-12-04 已补可复现基准
  `MemoryPromptCacheRealApiBenchmarkTest`（见 §10），但仓库内没有 API Key/配额，尚未取得真实数字。
- 没有真机验收：悬浮球双击与拖动、删除消息、长会话滚动。
- 记忆删除 / 隐私设置变更后的真实数据库 + UI 端到端失效仍未验证。
- 会话级记忆快照未实现；引入前必须先做失效与显式刷新。

## 10. 2026-12-04 第五轮：最终 HTTP 请求级根因

### 10.1 结论：整条记忆链路里唯一会动的头前缀，是「上一轮用户消息本身」

把生产装配路径（`buildSystemPrompt` / `buildBaseMessages` / `withRecallInjection`）拼出的消息交给
四个真实 Provider，用 OkHttp 拦截器取到**序列化后的请求体**，再用
`ai/src/main/java/me/rerere/ai/provider/diagnostics/RequestPrefixDiff.kt` 做元素级比较，得到：

- **系统提示词与工具数组跨轮逐字节不变**（`previousBodyHash` 与 `currentBodyHash` 的差异只出现在消息数组内部；首个差异元素的下标恒为 `元素数-1` 或更后）。
- 记忆关闭时，第二轮请求的整条消息数组都能复用（实测 100.0%，首个差异元素 = 上一轮元素数，即只有新增消息）。
- 记忆开启且召回并进用户消息（旧行为）时，差异落在**上一轮那条用户消息**上：它进历史后召回被摘掉，于是这条消息本身、它之后的回复、本轮问题全部要重写。3000 字符粘贴问题的实测可复用比例是 **83.5%**。
- 召回改成独立合成消息（新行为）后，同一场景是 **97.7%**（+14.2pt），剩余损失只有召回块与它自己。

也就是说：用户看到的「切后台回来命中率掉」，在请求层对应的是**上一轮用户消息被就地改写**，而不是系统提示词或工具定义变化。这也解释了为什么 20K/40K/50K 都出现、且关闭记忆就恢复——关掉记忆后这条改写消失。

### 10.2 第二个协议级缺陷：Claude 的消息级断点落错了位置

`ClaudeProvider.insertMessagesCacheControl` 取「倒数第二条非 tool_result 的 user 消息」作为断点。
召回并进用户消息时，这条倒数第二是**上一轮问题**，本轮问题（含召回）永远落在断点之后：既不被复用，也不进入可缓存的段。
召回拆成独立消息后，倒数第二正好是**本轮问题**，断点语义回到「可复用的前缀到这里为止」。

回归用例 `PromptCachePrefixTest.claude cache breakpoint lands on the current question not on recall`：
解析最终 Claude 请求体，断言消息级断点只有一个、落在本轮问题原文、且末尾的召回消息不带 `cache_control`。
断点总数仍是 1 条消息级 + system 末尾 + 最后一个 tool，未超过 Anthropic 的 4 断点上限，`promptCacheTtl` 语义未变。

### 10.3 实测矩阵（最终请求体，非内部对象）

来源：`app/build/prompt-cache/prefix-matrix.md`（每个用例都会重写，数据由
`PromptCachePrefixTest` 的 20K/40K/50K × 四协议 × 场景矩阵产出）。「消息内可复用」只算消息数组，
不含排在 `messages` 之后的 `tools` 等顶层字段。

| 场景 | 元素数 | 首个差异（前→后角色） | 消息内可复用 | 整份公共前缀 |
|---|---|---|---|---|
| memory off · steady turn | 21→23 | 21（新增） | 100.0% | 13314/16450 |
| memory on · steady turn | 23→25 | 22（user→assistant） | 97.3% | 18054/21675 |
| memory on · background update | 23→25 | 22（user→assistant） | 97.3% | 18053/21674 |
| memory on · 3000 字符粘贴 | 23→25 | 22（user→assistant） | 97.7% | 21054/24675 |
| 旧布局（召回并进问题）· 同场景 | 22→24 | 21（user→user） | **83.5%** | 18030/24701 |
| gap 5m / 11m | 24→24 | 无差异 | 100.0% | 逐字节相同 |
| branch（换候选回复） | 24→24 | 23（assistant→assistant） | 99.8% | 18571/21720 |
| OPENAI_CHAT 20K/40K/50K | 23→24 / 43→44 / 53→54 | 末位前一位（user→assistant） | 97.1 / 98.3 / 98.6% | — |
| OPENAI_RESPONSES 20K/40K/50K | 22→23 / 42→43 / 52→53 | 同上 | 96.1 / 98.0 / 98.4% | — |
| CLAUDE 20K/40K/50K | 22→23 / 42→43 / 52→53 | 同上 | 95.6 / 97.8 / 98.2% | — |
| GEMINI 20K/40K/50K | 22→23 / 42→43 / 52→53 | 同上 | 96.0 / 97.9 / 98.4% | — |

Claude/Gemini 的「整份公共前缀」比 OpenAI 小，是因为这两个协议的 `system`/`systemInstruction`
排在 `messages` 之后（字节层面在消息数组里就断开了），不是前缀缺陷；按消息数组算的可复用比例才是可比口径。

### 10.4 动态日期 / 占位符 / 其他注入源的复核结论

- `{{cur_date}}` 按**消息自身 `createdAt`** 渲染，历史不会因为跨天重渲染；5 分钟、11 分钟间隔用例证明间隔本身不改前缀。
- 系统消息由 `UIMessage.system()` 创建（`createdAt=now`），因此 `{{battery_level}}` / `{{locale}}` 这类**每次请求重算**的占位符若写进人设，会每轮改写头前缀。这是用户可配置内容，不擅自改语义；已在残余清单保留告警。
- 世界书 `TOP_OF_CHAT` 注入仍可能前移分叉点；`findSafeInsertIndex` 只保证不插在 USER→ASSISTANCE(tool) 之间。
- 工作区 `AGENTS.md` 每次请求读取，远程侧有 `RemoteEnvironmentCache`（失败 TTL 60s）。

### 10.5 计费口径（RM-025 / RM-026）

- 缓存读/写/普通输入的拆分已由 `ProviderTokenUsageSplitTest` 覆盖四个协议的真实 usage 报文；Claude 的 `input_tokens` 不含缓存部分，已相加归一。
- 本轮补上的缺口：`UsageCost` 在 `cacheReadPerMillion` / `cacheWritePerMillion` 未配置（=0）时，原实现把缓存 Token 当免费。现改为**退回输入价**——这是下界，不会把缓存读算成 0，也不会高于输入价高估；配了单价仍以配置为准。新增两条 `UsageCostTest` 用例锁定。

### 10.6 仍然没有证据的部分（外部阻塞）

- 环境内**没有可用的真实 API Key**，因此：真实缓存命中（`cached_tokens` / `cache_read_input_tokens` 的真实数值）、账单差异、Provider 侧 TTL 与逐出行为**均未验证**，本文件与 PR 都不给出命中率百分比。
- 由此无法证伪的假设：切后台数分钟后 Provider 缓存过期导致的首次冷启动（与记忆无关）、后台整理请求占用同一账号缓存配额导致聊天缓存被逐出。这两条只能在真实 API 上做对照实验（同上下文、记忆开/关各跑一组连续请求）。
- 模拟器 `PromptPrefixRequestTest` / `MemoryConsolidationEndToEndTest` 已按新契约更新断言，但本机无 AVD，**未执行**。

## 10. 2026-12-04 第五轮：真实 API 缓存基准（待凭据）

`MemoryPromptCacheRealApiBenchmarkTest`（JVM 单测，`app/src/test/.../memory/`）：

- 凭据只从环境变量读：`RIKKAHUB_CACHE_BENCH_BASE_URL`、`RIKKAHUB_CACHE_BENCH_API_KEY`、
  `RIKKAHUB_CACHE_BENCH_MODEL`，可选 `RIKKAHUB_CACHE_BENCH_SIZES`（默认 20000,40000,50000 字符）。
- 目前仅测 **OpenAI 兼容 Chat Completions**。每档最多两次请求：先发固定的合成长历史和第一轮问题，
  再保留该前缀、追加上一轮合成答复和第二轮问题。第二轮走生产 `withRecallInjection` 与 OpenAI 供应商序列化，
  在用户原文之后单独放当前轮的召回消息；不改写用户原文。三个默认档位共六次请求，可能计费。
- 无网络用例检查最终请求体和完整消息前缀；只从真实响应的 `usage.prompt_tokens` 和
  `usage.prompt_tokens_details.cached_tokens` 读数字，遗漏记为 `null`、显式 0 保持为 0，另记录耗时。
  报告写入 `build/reports/memory-recall/prompt-cache-real-api.json`，不包含正文、地址或凭据。
- 没有凭据时只跳过真实调用，不生成新报告。配置凭据仍须事先授权；第二轮缓存字段缺失或为 0 均不计作通过。
  这是下一轮请求有无命中的探针，不是同条件的记忆开关 A/B，也不验证 Claude、Gemini、网关兼容或实际账单。

跑法：`./gradlew :app:testGithubDebugUnitTest --tests "*MemoryPromptCacheRealApiBenchmarkTest*"`。
拿到真实数据之前，§9.4 第 1 条仍然成立：文档里不写命中率。
