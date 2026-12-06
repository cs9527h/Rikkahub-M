# 上游 RikkaHub 新增提交分类（2026-12-07）

- 上游：https://github.com/rikkahub/rikkahub.git
- 区间：`c08d720036857445038249220a9168009e3160a0..8dd1d582419857d843b854947981d0a1707e77d8`，共 **28** 个提交（不含 merge）。
- RM 基线：`04dcc711e478bee766ad6a95c6b0f99738755901`（master，2.2.4 / versionCode 98）。
- 方法：逐提交取 `git show` 的改动文件与新增代码行，到 RM 对应文件逐行比对；不使用全仓关键字 grep 下结论。
- 沿用：区间前 19 个提交（至 `496c6311`，2026-12-03）已在 2026-12-04 全量矩阵分类，结论见 `docs/upstream-sync-state.json` 的 `full_range_review`；本轮只对其后 **9 个**（2026-12-05）做新比对，并复核了此前两个 `needs-module` 项的当前状态。

## 一、本轮新比对的 9 个提交

| 上游提交 | 主题 | 结论 | RM 证据 / 理由 |
|---|---|---|---|
| `1faa51c3` | fix(icon): 修复 Inkling 等模型被误认成百灵图标 | **已移植**（本地 `4f48baf37`） | 移植前 RM `utils/AIIconMatcher.kt:133` 仍是子串规则 `Regex("ling\|ring\|百灵")`，与上游修复前同病；改为 `\b(ling\|ring)(?![a-z])`，补词边界正反例用例 `AIIconMatcherTest.kt`。 |
| `7704b354` | feat(icon): 新增 Thinking Machines 图标 | **已移植**（本地 `5678a5c78`） | RM 原先无 `thinkingmachines` 规则与图标资产；按上游移植 SVG（方形 viewBox、fill 移根节点支持主题着色）、`PATTERN_THINKING_MACHINES = Regex("thinking.?machines\|inkling")` 与用例。图标来源 OpenRouter，随上游 AGPL 同源保留。 |
| `71628886` | fix(db): 修复落单代理字符导致会话打不开 | **部分移植**（写入侧，本地 `4bb8ee446`）；读取侧暂缓 | 写入侧已移植：`utils/SurrogateUtils.kt` 新增 `replaceLoneSurrogates()`；`ConversationRepository.kt:485,492,546,565,636`、`NodeFavoriteAdapter.kt:42`、`MessageFtsManager.kt:267` 落库前清理，附 `SurrogateUtilsTest.kt`。读取侧的损坏修复 `splitSqliteMergedSurrogates` + 跳过坏节点与 RM 不变量冲突：`ConversationRepository.kt:611` 明确「任一失败页必须整体抛错，不返回部分历史」，`ConversationNodeLoadingTest.kt:12` 钉住该行为；交数据侧评估后再决定。 |
| `c9645054` | fix(assistant): 修复滚动时文本选择手柄浮在顶栏和键盘上 | **暂缓（UI 执行者）** | RM 四个助手详情页仍是旧 modifier 顺序：`AssistantPromptPage.kt:159-163`、`AssistantBasicPage.kt:137-141`、`AssistantLocalToolPage.kt:227-231`、`AssistantRequestPage.kt:72-76`（`verticalScroll → padding(innerPadding) → imePadding`）。上游改为 `padding(innerPadding) → consumeWindowInsets → imePadding → verticalScroll`。属 `ui/**` 页面改动，按模块分工交 UI 执行者，本分支不越界改。 |
| `3f9d0d1a` | fix(ai): 发布版不再把对话内容写进 logcat | **部分移植**（本地 `02c34f1de`） | 复核结果：RM 四协议 onEvent 的 `data` 日志、错误响应原文 `println(bodyElement)`、`generateText` 响应体日志、`parseResponseOutput` 的 `println` 在此前重构中已去除；OCR `OcrTransformer.kt:117` 只记 `completed`，已等效。残余缺口在 Google 侧：`GoogleProvider.kt:162`（listModels 响应体）、`:502`（grounding 元数据）、`:524`（引用片段）仍无条件打日志；本轮在 `ai/util/RequestLog.kt` 新增 DEBUG 门控的 `logResponseContent` 并替换这三处。上游该提交未带测试，本轮同样未补自动化用例。 |
| `460ab5a9` | fix(chat): 修复音量键翻页有时失效 | **已有等效** | RM `ui/pages/chat/ChatList.kt:307` 已用 `LocalActivity.current`，`:309-311` 以 `rememberUpdatedState` 实时读 `displaySetting` 与 `innerPadding`，监听器注册一次但不捕获首次组合的 `Settings.dummy()`，与上游修法一致。 |
| `6a903da3` | refactor(prompt): 移除电池电量占位符 | **保留差异（不移植）** | RM `PlaceholderTransformer.kt:98-100,120-123` 仍保留 `battery_level`。RM 残余审计 `docs/audit/2026-12-01-prompt-prefix-residual.md` B1/D4 已明确：动态占位符是否允许进系统提示词需单独产品决策，不擅自改语义；直接删除会让既有用户人设里的 `{{battery_level}}` 残留为字面量。缓存稳定性方向认同，处置留待产品决策。 |
| `b5a2b6f2` | feat(mediagen): 媒体提供商支持自定义请求头 | **不移植（特性，暂缓）** | RM `mediagen/.../MediaGenerationProviderSetting.kt:28` 仅有 `downloadHeaders(url)`，无请求级 `customHeaders` 字段。这是跨 14 个提供商文件 + 设置页的新特性，不是缺陷修复；按预设扩展精简原则与模块分工，登记为后续可选特性，不在本专项落地。 |
| `8dd1d582` | feat(search): 新增 Kimi 搜索服务 | **不移植（特性，暂缓）** | RM `search/SearchService.kt:55-75` 的 `when()` 注册表无 Kimi/Moonshot 分支。新搜索提供商属产品与预设决策，RM 已有智谱/豆包/博查/秘塔等国内搜索；本轮不新增提供商，登记备查。 |

## 二、沿用 2026-12-04 矩阵的 19 个提交

汇总（以 `full_range_review.summary` 为准）：移植 4、已有等效 12、不适用 8、保留差异/冲突 3。

复核更新：

- `27f123da`（fix(chat): 发送后用户消息不置顶）：上轮标 `needs-module`（缺锚点 Peek/偏移/二次校正）。本轮复核 RM `ChatScrollAnchor.kt:180-220` 已有 `AnchorPeekHeight`、`peekPx` 与 `chatAnchorPeekOffset` 偏移校正，`ChatScrollAnchorTest.kt:111-128`、`ChatAnchorPeekWindowTest.kt` 已覆盖；**视为已有等效**。
- `87ab713d9`（refactor(chat): 清理 ChatService 复述注释）：上轮标 `needs-module`。本轮复核 RM `ChatService.kt` 已无上游删除的那批复述注释（错误状态/生成完成流/添加消息到列表等），**视为已有等效**。
- `6e709e04a`（gemini xhigh 推理）、`702ee1c14`（泰语翻译）：上轮已 `applied`，本轮复核仍在——`InteractionsAPI.kt:287` XHIGH/MAX 原样传 `xhigh`；`app/src/main/res/values-th/strings.xml` 存在。
- 版本号 bump（`892854d3`/`c3702e28f2`/`4a05c408`）、README 赞助商区块（`c79cc7ef`/`6d2b2ba6`/`417545ca`/`3bb5cf8d`）：不适用，RM 独立版本线 + 无赞助位政策。
- 滚动行为改动（`17739023`/`dfcf07dc`）、快速入门卡片（`c08d7200`，在上一基线文档）：与 RM 产品红线冲突，保留差异。
- 其余等效项证据见 `docs/upstream-sync-state.json` 各条目 `reason`/`evidence`。

## 三、本轮本地移植提交

| 本地提交 | 上游对应 | 内容 | 测试 |
|---|---|---|---|
| `4f48baf37` | `1faa51c3` | 百灵图标词边界匹配 | `AIIconMatcherTest.kt`（ling/ring 正例 + inkling/spring/scoring/kling/lingo 反例） |
| `5678a5c78` | `7704b354` | Thinking Machines 图标与匹配规则 | `AIIconMatcherTest.kt`（inkling-2-mini / thinkingmachines/inkling-2 / Thinking Machines） |
| `4bb8ee446` | `71628886`（写入侧） | 落单代理字符写库前替换 U+FFFD | `SurrogateUtilsTest.kt`（SQLite 往返 JSON 完好、干净串同实例、孤立代理替换） |
| `02c34f1de` | `3f9d0d1a`（残余缺口） | DEBUG 门控 `logResponseContent`，Google 三处响应内容日志改走门控 | 上游未带测试；本项无新增自动化用例 |

未改版本号、未建 Tag/Release、未动 `updates.json`/CHANGELOG/README/`docs/releases`、未引入已删除的预制扩展。

## 四、依赖与安全审计结论

- 声明口径：`gradle/libs.versions.toml` 声明 106 个坐标；本分支未改动该文件（`git diff origin/master -- gradle/libs.versions.toml` 为空）。
- CI 证据：最新一次 `Dependency audit`（run `47606792373`，release/2.2.2，2026-12-07 01:xx 前 13h 内）成功；OSV 扫描实际解析树 `githubReleaseRuntimeClasspath` 452 个坐标，**命中 0 条漏洞、0 个未检查坐标**；Actions 引用 130 个，无可变分支/缺 ref。报告与 SBOM 见该 run 的 `dependency-audit` 制品。
- 既有约束已生效：Guava 经约束抬到 `33.7.2-android`（GHSA-xxph-c9ww-hj94 反序列化内存失控修复，同 33.x 兼容）；OKHttp 解析为 `5.5.1`（声明 `5.5.0`，传递仲裁）；BouncyCastle `1.86`、snakeyaml `2.7`、jsoup `1.23.2`、commons-text `1.15.0`、jsch `2.28.8` 均为当前线。
- 行动项：本轮**无可升级的高危依赖**，不自动抬版本。PR 未触及 toml/构建脚本/wrapper，dependency-audit 的 PR 触发路径不会因本分支重跑；下一次周一定期扫描或 dispatch 会在同一份解析树上复查。
- 供应链备注（非阻断）：9 个第三方 action 仍按 tag 钉住而非 commit SHA（`actions/checkout@v4` 等），`actions-audit.md` 已逐项列出；换 SHA 属单独维护决策，本轮不动 CI 引用。

## 五、CI 证据（PR #829，head `d6c155d739d8ab4a2395e674c6ecee98bba71b8e`）

| 门禁 / 工作流 | Run | 结论 |
|---|---|---|
| CI build — Build, test and lint | [47687779045](https://github.com/cs9527h/Rikkahub-M/actions/runs/47687779045) | ✓ 16m7s；单元测试 `BUILD SUCCESSFUL in 4m 50s`，Assemble debug APK ✓，Android lint ✓ |
| CI build — Instrumented tests | [47687779045](https://github.com/cs9527h/Rikkahub-M/actions/runs/47687779045) | ✓ 9m20s |
| RM Android 8 兼容证据 | [47687778918](https://github.com/cs9527h/Rikkahub-M/actions/runs/47687778918) | ✓ 10m47s |
| Regression evidence (RM-072) | [47687778936](https://github.com/cs9527h/Rikkahub-M/actions/runs/47687778936) | ✓ |
| Chat window scope / regression gate | [47687778894](https://github.com/cs9527h/Rikkahub-M/actions/runs/47687778894) | ✓ |
| Unreferenced top-level declarations（死代码） | [47687779045](https://github.com/cs9527h/Rikkahub-M/actions/runs/47687779045) 同轮 ✓ | ✓ |

新增用例在 head 提交的 CI 单元测试中全部 PASSED：`AIIconMatcherTest` 3 例（thinking machines 匹配、ling/ring 正例、子串反例）、`SurrogateUtilsTest` 3 例（SQLite 往返 JSON 完好、干净串同实例、孤立代理替换）。

本地 Python 门禁：`test_upstream_review` 22 例 OK；`test_check_strings_parity` / `test_source_inventory` / `test_dead_code_scan` 33 例 OK。

## 六、未验证 / 受限项

- 本地 4 核 7 GB，按纪律未跑 Gradle；Kotlin 编译、JVM/Room/仪器测试一律走 GitHub Actions，本报告不含本地编译结果。
- 无真实 API Key：未验证服务商侧缓存命中率与真实模型行为。
- `71628886` 读取侧修复（坏节点还原/跳过）未移植，既有损坏记录在打开对应会话时仍可能抛错；已登记交数据侧决策。
- `c9645054` 助手详情页 inset 顺序修复未在本分支落地，UI 执行者按上游补丁点处理。
- 上游区间内未出现新的正式安全公告（CVE/GHSA）专项提交；安全项以本报告 `3f9d0d1a` 隐私日志门控为准。
