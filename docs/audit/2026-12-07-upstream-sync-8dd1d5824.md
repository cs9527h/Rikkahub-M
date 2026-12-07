# 2.3.1 上游同步：`496c6311..8dd1d5824`（9 条提交）

- 上游：[rikkahub/rikkahub](https://github.com/rikkahub/rikkahub)，基线 `496c6311d395fefb21458535071ced6bbb694d2e`（2026-12-03，3.3.4 / 201），本次 HEAD `8dd1d582419857d843b854947981d0a1707e77d8`（2026-12-05）
- 与前一次同步（[RM-053~055 全量差异矩阵](2026-12-04-rm053-055-upstream-full-matrix.md)）衔接：基线之后的 9 条全部逐条分诊，无遗漏（`git rev-list --count 496c6311..rb/master` = 9）
- RM 侧核对提交：`420ab4279` 之后的工作树；本地不跑 Gradle，编译与仪器测试一律走 GitHub Actions

## 1. 汇总

| 分类 | 条数 | 提交 |
|---|---|---|
| 已等价实现（不重复移植） | 5 | `1faa51c3d` `7704b3549` `716288868` `3f9d0d1a7` `460ab5a9e` |
| 本次移植 | 3 | `c96450544` `b5a2b6f2d` `8dd1d5824` |
| 明确不吸收 | 1 | `6a903da37` |
| **合计** | **9** | |

## 2. 逐条结论

| 提交 | 标题 | 影响面 | 结论 | 理由与 RM 依据 |
|---|---|---|---|---|
| `1faa51c3d` | fix(icon): 修复 Inkling 等模型被误认成百灵图标 | `utils/AIIconMatcher.kt` | 已等价 | RM 的 `PATTERN_LING = Regex("\\b(ling|ring)(?![a-z])|百灵")` 已是上游改后的写法，`PATTERN_THINKING_MACHINES` 直接包含 `inkling`，Inkling 会先命中 Thinking Machines 分支。 |
| `7704b3549` | feat(icon): 新增 Thinking Machines 图标 | `assets/icons/thinkingmachines.svg`、`AIIconMatcher.kt` | 已等价 | RM 已存在 `thinkingmachines.svg` 与 `PATTERN_THINKING_MACHINES = Regex("thinking.?machines|inkling")`（`AIIconMatcher.kt:68/134`）。 |
| `716288868` | fix(db): 修复落单代理字符导致会话打不开 | `utils/SurrogateUtils.kt`、`data/repository/ConversationRepository.kt`、`MessageFtsManager.kt` | 已等价（写入侧）；读取侧有意不吸收 | RM 已有 `String.replaceLoneSurrogates()` 并在写入路径使用（文件头注释即标注移植自 `71628886`）。上游同提交里的「读取侧遇到坏行跳过、返回部分历史」与 RM「任一失败页整体抛错、不返回部分历史」的不变量冲突，见 [RM_VS_RB](../RM_VS_RB.md)。 |
| `3f9d0d1a7` | fix(ai): 发布版不再把对话内容写进 logcat | `ai/util/RequestLog.kt`、四家 provider、`OcrTransformer.kt` | 已等价 | RM `ai/src/main/java/me/rerere/ai/util/RequestLog.kt` 已有 `logRequestBody`（`BuildConfig.DEBUG` 门控）与 `logResponseContent`（`ResponseContentLogGate`，默认为 `BuildConfig.DEBUG`），注释直接引用上游 #2415。 |
| `460ab5a9e` | fix(chat): 修复音量键翻页有时失效 | `ui/pages/chat/ChatList.kt` | 已等价 | RM `ChatList.kt` 已用 `LocalActivity.current` + `rememberUpdatedState(settings.displaySetting/innerPadding/density)` + `DisposableEffect(activity, state, scope)`，并额外有 `followingLatest = false` 与 `coerceAtLeast(0f)`。 |
| `c96450544` | fix(assistant): 修复滚动时文本选择手柄浮在顶栏和键盘上 | 四个 `ui/pages/assistant/detail/*.kt` | **移植** | RM 四个页面仍是旧顺序（先 `verticalScroll` 再 `padding(innerPadding)`/`imePadding()`），问题原样存在。本次按上游改成 `padding(innerPadding) → consumeWindowInsets(innerPadding) → imePadding() → verticalScroll(...)`，并补源码级顺序守卫。 |
| `b5a2b6f2d` | feat(mediagen): 媒体提供商支持自定义请求头 | `mediagen` 模块 12 文件 + 媒体提供商设置页 2 文件 | **移植** | RM 无自定义请求头能力；自带「密钥只发同源」的 `sameOriginBearer`，但自定义头若一并下发会把中继令牌发给 CDN。本次按上游把自定义头纳入 `executeJson` 与同源下载校验。 |
| `8dd1d5824` | feat(search): 新增 Kimi 搜索服务 | `search` 模块（`KimiSearchService.kt` + 注册）、`SettingSearchDetailPage.kt` | **移植** | RM 无 Kimi 搜索；该服务是新的 API 兼容项（Moonshot `/tools/search_pro` 与 `/tools/fetch`），且设置页只复用既有 `search_detail_api_key`/`search_detail_api_url`，不新增 i18n key，成本可控。 |
| `6a903da37` | refactor(prompt): 移除电池电量占位符 | `PlaceholderTransformer.kt` + 9 语言 `strings.xml` | **不吸收** | 这是上游的产品取舍（删掉 `{{battery_level}}` 能力），不是缺陷修复；RM 的占位符是文档化的既有能力（`docs/references` 有占位符表），删除只会让 RM 用户的自定义提示词失效，且没有安全/兼容收益。 |

## 3. 移植细节与回归

### 3.1 `c96450544` 助手详情页滚动区内边距

- 改动：`AssistantBasicPage.kt`、`AssistantLocalToolPage.kt`、`AssistantPromptPage.kt`、`AssistantRequestPage.kt` 的 `Column` 修饰链顺序。
- 回归：`app/src/test/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantDetailScrollInsetOrderTest.kt`（`scrollViewportIsInsetBeforeItScrolls`）——源码级守卫：四个页面的 `padding(innerPadding)`、`consumeWindowInsets(innerPadding)`、`imePadding()` 都必须出现在 `verticalScroll(...)` 之前，且滚动之后不得再叠 `padding(innerPadding)`。

### 3.2 `b5a2b6f2d` 媒体提供商自定义请求头

- 数据：新增 `MediaGenerationCustomHeader`；`MediaGenerationProviderSetting.customHeaders`（默认空）进 `copyProvider`，六个子类同步 override。
- 请求：`ProviderHttp.executeJson(request, setting, provider)` 统一 `withCustomHeaders(setting)`，同名（忽略大小写）覆盖内置头，包括 `Authorization`；12 处调用点改传 `setting`。
- 下载：`downloadHeaders(url)` 改为「先判同源」——跨源（CDN 直链）一律空；同源时 `vendorDownloadHeaders()` 与自定义头合并，自定义优先。原 `sameOriginBearer` 拆成 `vendorDownloadHeaders()`/`bearer()`/`isSameOrigin()`。
- UI：媒体提供商详情页新增「高级设置」页签，复用助手侧 `CustomHeaders` 组件；保存时过滤空白名头。
- 回归：`mediagen/src/test/java/me/rerere/mediagen/provider/MediaGenerationProviderCustomHeadersTest.kt`（同源携带、跨源不带、scheme/host/port 任一不同即跨源、非法 URL 空、自定义 `Authorization` 覆盖厂商 Bearer、无自定义时仍带 Bearer、空白名过滤、空名单等价旧行为、`copyProvider` 往返保留）；`OpenRouterMediaGenerationProviderTest.customHeadersOverrideBuiltInHeadersOnEveryRequest`（`executeJson` 链路 + 小写 `authorization` 覆盖 + 既有 `X-Title` 不受影响）。
- 安全收益：旧实现只保护厂商密钥，自定义头若随下载下发会泄漏给第三方存储节点；本次把自定义头一并纳入同源校验。

### 3.3 `8dd1d5824` Kimi 搜索

- 新增 `search/src/main/java/me/rerere/search/KimiSearchService.kt`：`/tools/search_pro`（`text_query`、`limit` 夹紧到 20、可选 `sites`（≤5）与 `time_window.start/end`）、`/tools/fetch`（返回 `markdown`/`title`）。
- `SearchServiceOptions.KimiOptions`（`@SerialName("kimi")`，`apiKey` 与 `baseUrl` 默认值齐全）在 `getService` 分派、`TYPES`、`FACTORIES` 三处注册。
- 设置页 `KimiOptions` 编辑器只复用既有 key；默认国内站 `https://api.moonshot.cn/v1`，可改国际站 `https://api.moonshot.ai/v1`。
- 约定对齐：异常用 `runCatchingCancellable`、响应 `.use {}`、错误体用有界 `readErrorBody()`，与 DeepSeek/Bocha 等 RM 既有服务一致。
- 回归：`search/src/test/java/me/rerere/search/KimiSearchServiceTest.kt` 六例（请求体、可选参数、响应映射与无 snippet 回退、默认地址与尾斜杠、HTTP 500 返回 failure、注册一致性）；同时会进入 `SearchResponseLifecycleTest` 对全部 `FACTORIES` 的 401/429/500 失败与响应关闭断言。

## 4. 上游作者、来源与许可

- 上述移植均来自 `rikkahub/rikkahub`（AGPL-3.0），作者 `re-ovo`；改动文件头部注释已标注「移植自上游 rikkahub/rikkahub `<sha>`（作者 re-ovo）」。
- 不改变 RM 的包名、签名、品牌、9 语言资源集、预制扩展精简、四层记忆、每日一句与发布链路。

## 5. 未验证项

- 本地未跑 Gradle（4 核 7G，`-Xmx8g` 必 OOM）：编译、`:mediagen:test`、`:search:test`、仪器测试与整包门禁均以 GitHub Actions 结果为准。
- 未联调真实 Moonshot / 各媒体厂商接口，网络行为仅由夹具单测覆盖。
