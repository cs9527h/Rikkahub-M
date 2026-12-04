# C 组（RM-022 ~ RM-031）HTTP 请求级证据核查与外部阻塞清单

- 日期：2026-12-04
- 基线：master `de9466ef046761b073a537591873302e63b1ad59`（计划基线 `2c90a0f76` 之后）
- 范围：API、模型与多模态。本组只补证据强度到「最终 HTTP 请求 / 序列化请求体」级别，不重复开发生产路径。
- 环境边界：本地云主机仅 JDK 11、无 Android SDK，本地不跑 `./gradlew` 编译与单测；所有编译、单测、Lint、仪器化证据均来自 GitHub Actions 真实 run。本地只做文本 / grep / 静态核对。
- 调用边界：本轮**没有调用任何真实供应商 API**，也没有申请 Key。下文出现的所有 usage、费用、缓存命中、余额数字均来自本地合成脚本响应（`MockProviderGateway` / `ScriptedResponse`），不得解读为真实供应商成绩。

## 一、六态口径

1. 未开发；2. 开发中；3. 代码开发完成；4. 云端自动化测试通过；5. 待真机或真实服务验收；6. 最终验收完成。

本组各项生产代码与本地自动化用例均已落地（≥4）；凡需要真实供应商 Key / 付费账号才能核对的项目，统一停在 5「待真实服务验收」，不标 6。

## 二、逐项证据与阻塞

### RM-022 连通性测试（区分网络 / 鉴权 / 模型 / 协议错误）

- 六态：4（云端自动化通过）→ 5（待真实服务验收）。
- 生产落点：
  - `app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConnectionTester.kt:230` `probeNonStreamingConnection`（非流式探测走真实 Provider 入口）。
  - `app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConnectionFailure.kt:24` `classifyConnectionFailure`（401 鉴权 / 404 模型 / 408 超时 / 网络 / 协议分类）。
- 自动化证据：
  - `app/src/test/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConnectionProbeTest.kt`：3 例——离线 UnknownHost、HTTP 401 鉴权、404 模型不存在 / 畸形响应 / 408 超时；合成拦截器只截请求不联网。
  - `ai/src/test/java/me/rerere/ai/provider/ProviderFailureMatrixTest.kt`：10 例错误分类矩阵（401/404/429/5xx/HTML 错误页/非 SSE/连接失败/零额度 429）。
  - #512 回归用例在最终请求上断言鉴权头：OpenAI `Authorization: Bearer`、Claude `x-api-key`、Gemini `x-goog-api-key`。
- 既有证据：PR #120、#192；JVM run 47069062683（`ProviderConnectionProbeTest` 3/3）。
- 已完成替代验证：探测路径、状态码分类、私密信息不落日志（断言响应体 / Key 不进诊断串）。
- 外部阻塞：需要各供应商可用 API Key（OpenAI 兼容、Anthropic、Google、Grok 等），验证真实鉴权失败、真实模型不存在、真实端点不存在的返回形状；流式与工具探测的真实返回未测。
- 还差：带真实 Key 的连通性探测记录（响应时延、错误体形状、鉴权头是否被服务端接受）。

### RM-023 批量导入（预览 / 去重 / 选择导入）

- 六态：4。导入为本地数据处理，不依赖外部服务；真机 UI 回归不在本组阻塞项内。
- 生产落点：Chatbox 会话 / 供应商导入预览与逐条落库；供应商模型目录按模型 ID 去重、保留已有配置。
- 自动化证据：
  - `app/src/test/java/me/rerere/rikkahub/data/sync/importer/ChatboxImportPreviewTest.kt`：预览计数、重复标记、选择过滤、导入后 ID 稳定。
  - `app/src/test/java/me/rerere/rikkahub/ui/pages/setting/components/ModelCapabilitySelectionTest.kt:51`：目录导入保留已编辑模型、所选模型 ID 只加一次；`:70` 忽略陈旧端点与陈旧登录账号。
- 既有证据：PR #242（提交 `864321a0f`）、#186（提交 `b5fe7a02e`）。
- 外部阻塞：无。
- 还差：无本地口径缺口；如需真机验收，另走设备 UI 回归。

### RM-024 模型能力识别（元数据探测 + 手动覆盖）

- 六态：4 → 5（真实供应商 `/models` 目录探测未对接真实服务）。
- 生产落点：
  - `ai/src/main/java/me/rerere/ai/registry/ModelRegistry.kt:10`：内置模型表 + models.dev 数据。
  - `ai/src/main/java/me/rerere/ai/registry/ModelCapabilities.kt:118`：视觉 / 工具 / 推理 / 音频 / 视频能力推导。
  - 编辑页手动选择覆盖能力（`ModelCapabilitySelectionTest` 覆盖手动空能力不被名称探测覆盖）。
- 自动化证据：`ai/src/test/java/me/rerere/ai/registry/ModelRegistryTest.kt`、`ModelCapabilitiesTest.kt`（含 legacy id 回退、音频预览模型、未知 id 保守降级）。
- 外部阻塞：需要真实供应商账号，核对其 `/models` 目录返回与内置表 / 探测结果的一致性。
- 还差：真实远端模型清单拉取后的能力标注比对。

### RM-025 Token 统计（真实 usage 与本地估算区分）

- 六态：4 → 5（真实响应 usage 字段未对真实服务核对）。
- 生产落点：
  - `ai/src/main/java/me/rerere/ai/ui/UsageEstimation.kt:39` `resolveUsageSource`：Provider / Estimated / Unavailable 三态；`UsageEstimation.kt:53` 本地估算只出量级。
  - Provider 未回报 usage 时给估算并在界面标 `≈` / 「估算」；真实 usage 路径不被估算覆盖。
- 自动化证据：
  - `ai/src/test/java/me/rerere/ai/ui/UsageEstimationTest.kt`：真实来源不被估算覆盖、显式 0 仍记 Provider、缺失走估算、空 / 纯媒体记 Unavailable。
  - `app/src/androidTest/java/me/rerere/rikkahub/ui/components/message/ChatMessageUsageProvenanceTest.kt`：来源标注仪器化用例（由 `rm025-usage-provenance.yml` 按需取证）。
  - 四协议 usage 解析见 `ai/src/test/java/me/rerere/ai/provider/ProviderTokenUsageSplitTest.kt`。
- 既有证据：PR #198（`571d5c0e7`）、#279（`c90b0550f`）；合成用例 run 47105638965。
- 外部阻塞：需要真实 Key，比对服务端回报 usage 与本地估算在同回复上的偏差方向 / 量级。
- 还差：真实回复的「实报 vs 估算」对照记录；真实零 usage 回复的显示口径。

### RM-026 费用统计（自定义价格 / 币种 / 缓存与推理 Token）

- 六态：4 → 5（真实账单金额未对真实服务核对）。
- 生产落点：
  - `app/src/main/java/me/rerere/rikkahub/data/ai/UsageCost.kt:15` `of`：未命中输入 / 缓存读 / 缓存写 / 可见输出 / 推理五桶分别计价；缓存桶重叠或超量以 0 兜底，不出负费用。
  - `ai/src/main/java/me/rerere/ai/core/Usage.kt:6` `TokenUsage`：prompt / completion / cached / cacheWrite / reasoning 五字段归一化。
  - DB 42→43 已落价格 / 推理 token 字段与迁移用例。
- 自动化证据：
  - `app/src/test/java/me/rerere/rikkahub/data/ai/UsageCostTest.kt`：8 例桶拆分、重叠钳制、未配置价格、推理价缺失回退输出价。
  - `app/src/test/java/me/rerere/rikkahub/data/ai/UsageCostProvenanceBridgeTest.kt`（本组新增，PR #515 已合入）：Provider 回报五桶逐桶进入 `UsageCost.of`，手算复核缓存读 / 写与推理拆分；未配置价格记 0 且不冒充真实零账单；无回报时估算 / 不可用来源不进费用口径。
- 外部阻塞：需要真实 Key 与付费额度，按服务端账单核对各桶单价换算与币种汇总。
- 还差：真实账单 vs 本地费用计算的逐请求对账记录。

### RM-027 限流及错误（Retry-After / 有限退避 / 取消）

- 六态：4 → 5（真实 429 / 限流退避未对真实服务观测）。
- 生产落点：
  - `ai/src/main/java/me/rerere/ai/util/RetryAfter.kt:18` `parse`：秒数 / HTTP-Date 解析，无效值与过去时间忽略，超长封顶 1 小时。
  - 有限抖动退避、408/429/5xx 分类重试；4xx 与零额度不重试；取消沿 OkHttp Call 传播。
- 自动化证据：`ai/src/test/java/me/rerere/ai/util/RetryAfterTest.kt`；`ai/src/test/java/me/rerere/ai/agent/RetryTest.kt`；`ProviderFailureMatrixTest.kt` 中 429 带 Retry-After、零额度 429 分支。
- 既有证据：提交 `ecec7e5c3`。
- 外部阻塞：需要真实服务触发限流，观测退避时长、Retry-After 解析与取消行为。
- 还差：真实限流窗口下的重试次数与退避时序记录。

### RM-028 故障切换（授权备用模型，避免重复扣费与工具重放）

- 六态：4 → 5（真实切换成功率与账单未实测）。
- 生产落点：
  - `ai/src/main/java/me/rerere/ai/agent/AgentLoop.kt:99` `activeFailover`；`:136` 单步切换；仅在可重试失败、未产出流式内容、未执行工具时切换一次。
  - `app/src/main/java/me/rerere/rikkahub/data/ai/ChatRequestFactory.kt:174`：备用模型须用户显式选择；失败请求不记 usage，成功那次只记一次。
- 自动化证据：`ai/src/test/java/me/rerere/ai/agent/AgentFailoverTest.kt` 5 例——可重试失败切换并记实际模型；401 不切；已出内容不重放；失败前工具不二次执行；非流式路径同样切一次。
- 既有证据：PR #313（提交 `82e017d46`）；审计文档 `docs/audit/2026-12-04-rm028-failover.md`。
- 外部阻塞：需要真实 Key / 多模型账号，观测真实故障下的切换成功率、是否重复扣费、工具是否重复产生副作用。
- 还差：真实故障注入下的切换与账单记录。

### RM-029 余额查询（兼容接口，失败不显示假零）

- 六态：4 → 5（真实供应商余额 / 额度未对接账号）。
- 生产落点：`ai/src/main/java/me/rerere/ai/provider/QuotaQueryRunner.kt:40` `runQuotaQuery`：模板变量替换、URL / 头 / JSON body 渲染、失败保留状态与响应体。
- 自动化证据：`ai/src/test/java/me/rerere/ai/provider/QuotaQueryRunnerTest.kt`：模板变量、Key 覆盖头、POST body、NewAPI 额度点换算、畸形 / 空值 / 缺失判失败、HTTP 200 下真实零余额仍判成功、关闭查询不发请求。
- 既有证据：PR #176。
- 外部阻塞：需要各供应商账号，核对真实余额 / 额度接口字段、换算系数与失败形状。
- 还差：真实账号余额拉取与展示记录。

### RM-030 多模态（图片 / 音频 / 视频 / 文档请求）

- 六态：4 → 5（真实多模态接受度未对真实服务验证）。
- 生产落点：四协议消息 / 内容块构造（OpenAI Chat `image_url`、Responses `input_image` / `input_file`、Claude `image` / `document` 裸 base64、Gemini `inlineData`）；不可读文档 / 不支持类型降级为显式占位。
- 自动化证据（最终请求级，经真实 Provider 入口与 OkHttp 拦截器）：
  - 图片：`ai/src/test/java/me/rerere/ai/provider/ProviderImageRequestTest.kt`；`providers/openai/ChatCompletionsImageDataUriTest.kt`。
  - 文档：`ai/src/test/java/me/rerere/ai/provider/providers/DocumentMessageTest.kt`；`ai/src/test/java/me/rerere/ai/provider/DocumentAttachmentRequestTest.kt`。
  - 音频 / 视频占位：`ai/src/test/java/me/rerere/ai/provider/providers/MediaOmissionPlaceholderTest.kt`。
  - Google 媒体：`providers/google/GoogleMediaRequestTest.kt`。
  - 字段回归：本组新增 `FinalHttpRequestFieldRegressionTest.kt`（见第三节）。
- 既有证据：提交 `4b9ff1a99`。
- 外部阻塞：需要真实 Key，验证图片 / 文档被各协议真实接受；音频 / 视频在各模型上的真实支持度与降级表现。
- 还差：真实多模态请求的接受 / 拒绝响应记录。

### RM-031 供应商兼容（协议矩阵与模拟服务测试）

- 六态：4 → 5（未调用真实供应商）。
- 生产落点：四个 Provider 入口 `streamText` / `generateText`；请求体构造与 SSE 解码均为生产代码，仅网络被 `MockProviderGateway` 应用层拦截器接管。
- 自动化证据：
  - `ai/src/test/java/me/rerere/ai/provider/ProviderProtocolMatrixTest.kt` 6 例：四协议请求形状、图片编码、工具 / 推理字段；同输入两次序列化逐字节一致。
  - `ai/src/test/java/me/rerere/ai/provider/FinalHttpRequestSerializationTest.kt`：拦截器捕获最终请求体，OpenAI Chat 前缀字节稳定、记忆只改最新用户消息、20K/40K/50K 上下文不丢消息。
  - `ProviderFailureMatrixTest.kt` 10 例；`ProviderTokenUsageSplitTest.kt` 四协议 usage 拆分。
  - 本组新增 `FinalHttpRequestFieldRegressionTest.kt`：四协议 model / stream / 角色顺序 / 工具顺序 / 图片编码 / 鉴权头；Claude `cache_control` 在发送路径请求体上的开 / 关落点；Responses / Claude / Gemini 记忆前缀字节稳定性。
- 既有证据：PR #252（提交 `f09d5e5d`）。
- 外部阻塞：需要真实 Key 核对四协议线上请求被服务端接受、字段被正确解析。
- 还差：真实供应商协议兼容性回执。

## 三、本组新增 PR 与用例

| 分支 | PR / 状态 | HEAD SHA | 用例类 | CI run（结论） | 覆盖项 |
|---|---|---|---|---|---|
| `c/rm031-http-field-regression` | #512 MERGED（merge `24c06be5e7d19ec31bb88bf6225ce446a20bb511`） | `26c27f2f210733f9d15e0721a81b813af23067ea`（头提交） | `ai/src/test/java/me/rerere/ai/provider/FinalHttpRequestFieldRegressionTest.kt`（10 例） | fast [47255731060](https://github.com/cs9527h/Rikkahub-M/actions/runs/47255731060)（success，target=ai）；全量 build/test/lint [47255729328](https://github.com/cs9527h/Rikkahub-M/actions/runs/47255729328)（success） | RM-031 字段回归；RM-030 编码交叉核对；RM-022 鉴权头；RM-026/025 口径旁证 |
| `c/rm026-usage-cost-bridge` | #515 MERGED（merge `63683e60f909dcf0561c17f9316e0fb25b404e9c`） | `9d3f35a1c`（源提交） | `app/src/test/java/me/rerere/rikkahub/data/ai/UsageCostProvenanceBridgeTest.kt`（6 例） | fast [47253927266](https://github.com/cs9527h/Rikkahub-M/actions/runs/47253927266)（success，target=app）；全量 build/test/lint [47253926142](https://github.com/cs9527h/Rikkahub-M/actions/runs/47253926142)（success） | RM-026 费用桶桥接；RM-025 来源不混口径 |
| `c/audit-c-group-blockers` | 本文件所在分支（纯文档，按集成轮次策略未合入 master，分支保留） | `c21aca5e022e3882a188da1b66dcb489d0f044b2` | — | 无生产代码，无需测试 CI | 阻塞清单与逐项证据索引 |

证据均来自 GitHub Actions 真实 `ci-fast` / `CI build` run；本地不产出「编译通过」类结论。

## 四、外部阻塞汇总（按协议 / 服务）

| 阻塞项 | 需要的凭证 / 条件 | 影响验收项 | 已完成的替代验证 | 还差什么才能最终验收 |
|---|---|---|---|---|
| OpenAI 兼容（Chat Completions） | 有效 API Key + 付费额度 | RM-022/025/026/027/028/029/030/031 | 真实 Provider 入口 + OkHttp 拦截器捕获请求体；合成 SSE 解析 usage；错误分类矩阵 | 真实请求被服务端接受；真实 usage / 缓存 / 费用对账 |
| OpenAI Responses API | 同上（支持 Responses 的账号） | RM-025/026/030/031 | `input`/`instructions`/`store`/工具形状与图片编码请求级断言 | 真实 Responses 响应字段与缓存命中核对 |
| Anthropic Messages | 有效 API Key + 付费额度 | RM-022/025/026/027/028/030/031 | 顶层 system、裸 base64 图片 / 文档、`cache_control` 开/关落点、usage 拆分请求级断言 | 真实 prompt cache 命中（读 / 写 token）与费用核对 |
| Google Gemini | 有效 API Key（或 Vertex 服务账号） | RM-022/025/026/030/031 | URL 模型 id / `alt=sse`、systemInstruction、contents、functionDeclarations、裸 base64 请求级断言 | 真实 Gemini 响应 usage 与多模态接受度核对 |
| Grok / xAI 及其他兼容后端 | 对应账号 / Key | RM-022/029/031 | 失败分类与余额查询本地口径用例 | 真实后端请求与余额字段核对 |
| 余额 / 额度接口 | 各供应商账号或自托管 NewAPI 后台 | RM-029 | 模板渲染、换算、失败不显示假零的本地用例 | 真实余额拉取与展示 |
| 真实限流观测 | 能触发 429 的真实服务 | RM-027/028 | Retry-After 解析、有限退避、取消传播本地用例 | 真实限流窗口重试时序与切换账单 |

## 五、未决边界与纪律

- 记忆前缀稳定性：本组只在 Provider 序列化层断言「召回只进最新用户消息、此前缀字节不变」；长期记忆检索质量、跨会话召回准确率属 D 组（RM-032 ~ RM-041）范围，不在本文件结论内。
- 真实供应商缓存命中率（20K / 40K / 50K 长上下文、分支后、切换后台后）必须在带 Key 的真实会话上观测，本地用例只能保证发送前缀稳定，不能证明上游命中。
- 本轮未改共享文件：`docs/OPTIMIZATION_PLAN.md`、`docs/acceptance/rm85-manifest.json`、`docs/QUALITY_LEDGER.md`、版本号、DB schema 与迁移注册、导航图、`ui/theme`。
- 未触发任何发布流程：未打 2.1.0 tag、未建 Release、未改版本号、未发 Alpha/Beta/RC。
