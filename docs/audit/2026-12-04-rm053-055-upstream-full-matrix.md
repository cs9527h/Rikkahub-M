# RM-053/RM-054/RM-055 上游全量差异矩阵：`eb417de21..496c6311`（27 条）

本文覆盖分叉基点到上游当前 HEAD 的**全部 27 条提交**，逐条给出上游依据与 RM 现状证据，四分类之一：
**需要移植** / **已等价实现** / **不适用于 RM** / **与 RM 冲突**。

- 上游：`rikkahub/rikkahub`，HEAD `496c6311d395fefb21458535071ced6bbb694d2e`（2026-12-03 11:52 +0800）
- 分叉基点：`eb417de21`（`feat(notification): 通知设置新增忽略电池优化入口`）
- RM 基线：`d632fe29cc3ed067c585845f8f4bbb896eafe3a4`（分类时的 `origin/master`，2026-12-04）；PR 已 rebase 到 `23d2604e5`（期间 master 前进 7 条，未触及本 PR 的文件）
- 范围规模：149 个路径变更，`+3805 / −28308`（其中 43 个 `.kt/.java`；删行主要是 `.agents/skills` 文档，见 `b4d72df22`）
- 早前只审过 `17739023..496c6311` 的 7 条（[2026-12-04-upstream-496c6311.md](2026-12-04-upstream-496c6311.md)）；本文补齐另外 20 条，并复核那 7 条

## 1. 汇总计数

| 分类 | 条数 | 提交 |
|---|---|---|
| 需要移植 | 4 | `6e709e04a` `702ee1c14` `87ab713d9` `27f123daf` |
| 已等价实现 | 12 | `22b3473db` `e258d9de2` `1fb091529` `b2b4eca6a` `3aade2e59` `2afc907d2` `55a0631fe` `a45e43674` `562b9427d` `463ac23c7` `7f0a05043` `496c6311d` |
| 不适用于 RM | 8 | `4a05c4087` `892854d38` `c3702e28f` `c79cc7ef2` `6d2b2ba6e` `417545ca0` `3bb5cf8de` `b4d72df22` |
| 与 RM 冲突 | 3 | `c08d72003` `17739023e` `dfcf07dcb` |
| **合计** | **27** | 与 `git rev-list --count eb417de21..upstream/master` 一致 |

其中 4 条「需要移植」里 2 条已在本分支落地（`6e709e04a` `702ee1c14`），
2 条落在他人正在维护的目录，只在本文给出精确补丁点，未擅自改动：
`87ab713d9`（`service/ChatService.kt`）、`27f123daf`（`ui/pages/chat/*` + `ui/hooks/*`）。

## 2. 逐提交矩阵

`上游证据` 列给的是该提交自身的改动位置（提交即证据，行号为该提交后的文件行）；
`RM 现状` 列给的是 `origin/master` 上的 `file:line`，可用第 4 节的命令复跑。
「形态」说明 RM 侧是同一实现的本地改写，还是逐字节相同的文件。

| # | 上游提交 | 标题 | 分类 | 上游证据 | RM 现状（file:line） |
|---|---|---|---|---|---|
| 1 | `22b3473db` | feat(mediagen): 新增 APIMart 提供商 | 已等价实现 | `mediagen/.../apimart/ApiMartMediaGenerationProvider.kt`、`ApiMartImageGeneration.kt`、`ApiMartVideoGeneration.kt`、`MediaGenerationCapabilities.kt`、`MediaGenerationProviderSetting.kt`、`mediagen/README.md` + 测试 | 上述文件在 RM **逐字节相同**（`ApiMartMediaGenerationProvider.kt` 仅把 `runCatching` 换成 `runCatchingCancellable`，RM-059 取消语义）；测试 `mediagen/src/test/.../ApiMartMediaGenerationProviderTest.kt`、`MediaGenerationCapabilitiesTest.kt` 相同。`MediaCreationCommon.kt:277+`、`SettingMediaPage.kt:355+` 的差异是 RM 自己的存档/资源改造，不属于本提交缺失 |
| 2 | `e258d9de2` | perf(mediagen): 轮询间隔 15s→5s | 已等价实现 | `mediagen/.../MediaGenerationManager.kt`：`interval = 5.seconds` | `mediagen/.../MediaGenerationManager.kt:56`、`:73` 均为 `5.seconds`，与上游 HEAD 逐字节相同 |
| 3 | `1fb091529` | fix(provider): 连接测试用模型重写配置 | 已等价实现 | `ui/pages/setting/components/ProviderConnectionTester.kt`：`testModel.findProvider(listOf(internalProvider))`，三处状态机都改用 `providerSetting` | `app/.../ui/pages/setting/components/ProviderConnectionTester.kt:127` 同一行 `testModel.findProvider(listOf(internalProvider)) ?: internalProvider`，`:146`/`:182`/`:236` 传 `providerSetting` |
| 4 | `b2b4eca6a` | fix(floating): 悬浮球阴影缓存 OOM | 已等价实现 | `ui/floating/ChatFloatingContent.kt`：新增 `Modifier.morphingDropShadow`，每帧直接构造 `DropShadowPainter`、绕过 `ShadowContext` 缓存 | `app/.../ui/floating/ChatFloatingContent.kt:165` 用 `.morphingDropShadow(logoShape, BubbleShadow)`，`:183` 阴影常量、`:192-193` `drawBehind { DropShadowPainter(...).draw(size) }` |
| 5 | `3aade2e59` | fix(chat): 长时间工具调用中途落库 | 已等价实现 | `service/ChatService.kt`：`TurnCheckpointInterval = 30.seconds`、工具执行完且满 30s 调 `saveTurnCheckpoint`、失败只记日志 | `app/.../service/ChatService.kt:106` `TurnCheckpointInterval = 30.seconds`，`:975-977` 同一判定，`:1125-1129` `saveTurnCheckpoint` 捕获非取消异常写 `Log.w` |
| 6 | `2afc907d2` | feat(chat): 发送后用户消息滚到顶部 | 已等价实现 | `ui/pages/chat/ChatScrollAnchor.kt`（新增 182 行）、`ChatList.kt`、`ChatPage.kt` | RM 有一套自己的 `app/.../ui/pages/chat/ChatScrollAnchor.kt`（239 行，含消息窗口化 `windowIndex`/`updateWindow` 适配，上游没有）；`ChatScrollAnchorTest.kt` 9 例、`androidTest/.../LongChatSendAnchorTest.kt` 覆盖长会话置顶 |
| 7 | `55a0631fe` | feat(workspace): Shell 可选 `description` 作步骤标题 | 已等价实现 | `data/ai/tools/WorkspaceTools.kt` 增 `description` 参数；`ui/components/message/tools/WorkspaceToolUIs.kt` 用它作标题、命令留在摘要 | `app/.../data/ai/tools/WorkspaceTools.kt:261-263` 同一参数与说明；`app/.../ui/components/message/tools/WorkspaceToolUIs.kt:296` 取 `description`、`:300` 注释、`:311` 作为 `title()`，命令仍在摘要/审批里 |
| 8 | `c08d72003` | refactor(chat): 移除未配置模型时的快速入门卡片 | 与 RM 冲突 | 删 `ChatList.kt` 里的卡片入口与 `ui/pages/quickstart/QuickStartCard.kt` | 产品决策：RM 保留快速导入入口——`app/.../ui/pages/chat/ChatList.kt:72` 导入、`:633-634` `item(key = "QuickStartCard")`；`docs/upstream-sync.md` 22 项表已记「保留本地快速导入产品行为」 |
| 9 | `c79cc7ef2` | docs(readme): 移除随想AI 赞助商 | 不适用于 RM | `README*.md` + `docs/sponsors/suixiang.jpg` | RM 遵守 [NO_ADS_POLICY.md](../NO_ADS_POLICY.md)，`README.md` 无赞助商区块（`grep -in sponsor\|赞助` 无命中），删除对象不存在 |
| 10 | `a45e43674` | fix(chat): 发送图片长边上限降到 8000px | 已等价实现 | `ai/.../util/FileEncoder.kt`：`MAX_IMAGE_DIMENSION = 8_000`（原 10_000），常量改 `internal` | `ai/src/main/java/me/rerere/ai/util/FileEncoder.kt:128-129` `MAX_IMAGE_PIXELS = 4_000_000L` / `MAX_IMAGE_DIMENSION = 8_000`；`ai/src/test/.../FileEncoderExifTransformTest.kt:31-32` 断言两常量，`:84-102` 断言 1200×30000→320×8000、20000×100→8000×40 |
| 11 | `562b9427d` | fix(memory): `conversation_search` 只搜当前助手 | 已等价实现 | `data/ai/tools/ConversationTools.kt`：搜索按 `assistantId` 过滤 | 该文件在 RM 与上游 HEAD **逐字节相同**：`ConversationTools.kt:55` 传 `assistantId`、`:72` `searchMessages(..., assistantId)`、`:125-132` 后台记忆版按 `assistantIds` 集合过滤（RM 额外多一个 `searchMessagesOfAssistants`） |
| 12 | `463ac23c7` | feat(chat): 按会话持久化输入草稿 | 已等价实现 | `data/files/ChatDraftStore.kt`、`data/model/ChatDraft.kt`、`ChatVM.kt`、`ChatInputState.kt` + `ChatInputStateTest.kt` | RM 用自己的一套实现同一能力：`app/.../data/chat/ChatDraftStore.kt`（`SharedPreferencesChatDraftStore`，按会话 id 存取、`:6-11` 说明进程被杀/切换会话/桌面双击恢复）、`data/chat/ChatDraftSession.kt`、`ui/hooks/ChatComposerDraft.kt`；测试 `data/chat/ChatDraftStoreTest.kt`、`ChatDraftSessionTest.kt`、`androidTest/.../ChatDraftPersistenceTest.kt`、`ChatDraftSwitchWhileGeneratingTest.kt`，CI `rm018-draft-switch-while-generating.yml`。**边界**：RM 只持久化文本，故意不持久化附件与编辑态（`ChatDraftStore.kt:6-11` 的理由：附件有路径与生命周期，恢复会把已清理的临时文件挂回发送队列），这一半属于 RM-018 的既有决定，不按缺失处理 |
| 13 | `87ab713d9` | refactor(chat): 清理 ChatService 复述注释 | 需要移植（未落地，需 service 模块） | `service/ChatService.kt`：删「// 错误状态」「// 添加消息到列表」「// 开始补全」「// Update translation field in real-time」等复述代码的注释，`.collect { }`→`.collect()` | RM 仍保留同样三条：`ChatService.kt:217`「// 错误状态」、`:659`「// 添加消息到列表」、`:677`「// 开始补全」。纯注释整理、无功能影响，改动落在 `service/ChatService.kt`（并行执行者维护），未在本分支改动 |
| 14 | `b4d72df22` | chore(agents): 移除 claude-api / gemini-api-dev 技能 | 不适用于 RM（**不随上游删除**） | 删上游自己仓库里的 `.agents/skills/claude-api/**`（81 文件）、`.agents/skills/gemini-api-dev/**`（2 文件），共 28021 行 | `origin/master` 的 `.agents/skills` 共 96 个文件，`496c6311` 只剩 13 个：这两份通用 API 文档是 **RM 自己仓库里跟踪的内容**（`skills-lock.json` 有对应条目），删除不改变任何 RM 代码或产品行为，也不属于 RM-053~055 的同步范围。本轮曾照搬删除，已按 Lead 决定全量恢复（96 文件，锁 3 条），结论改为不适用 |
| 15 | `702ee1c14` | feat(i18n): 新增泰语翻译 | 需要移植（**本分支已移植**） | `app/src/main/res/values-th/strings.xml`（1937 行）、`ui/`、`search/`、`oauth/` 的 `values-th`、`app/build.gradle.kts` `localeFilters += "th"`、`tools/i18n/config.yml` 泰语术语表 | RM 四个模块都没有 `values-th`；`app/build.gradle.kts:123` `localeFilters` 里也没有 `th`。本分支按 RM 现有 key 集生成（见第 3 节） |
| 16 | `6e709e04a` | feat: gemini 接口支持 xhigh 推理 | 需要移植（**部分缺失，本分支已修**） | `GoogleProvider.kt` 的 `thinkingLevel` 分支：`XHIGH, MAX -> "xhigh"`；`InteractionsAPI.kt` 的 `thinkingLevel()`：`HIGH -> "high"`、`XHIGH, MAX -> "xhigh"` | `ai/.../google/GoogleProvider.kt:934` 已是 `XHIGH, MAX -> "xhigh"`（含 `:913-915` 注释），但 `InteractionsAPI.kt:265-275` 仍是 `else -> "high" // HIGH, XHIGH, MAX`，`InteractionsApiTest.kt:131` 还把「XHIGH→high」写成了断言。已在 `InteractionsAPI.kt` 与测试修正 |
| 17 | `892854d38` | chore: bump version to 3.3.2 | 不适用于 RM | `app/build.gradle.kts` 版本号 | RM 独立版本线（当前交付目标 2.0.0，见 [VERSIONING.md](../VERSIONING.md)）；不同步上游版本号 |
| 18 | `27f123daf` | fix(chat): 修复发送后用户消息不置顶，长消息只露出底部 | 需要移植（部分缺失，需 ui 模块） | `ui/hooks/ImeAutoScroller.kt` 增 `canScroll` 门闩；`ChatScrollAnchor.kt`：`AnchorPeekHeight = 120.dp`（:28）、`anchorMessageHeight`（:61）、`chatAnchorMessage` 量高（:108）、`anchorOffset()`（:139）、带偏移的滚动与二次校正（:164-167）、布局流带上偏移（:182, :209, :229-233）；`ChatList.kt` 给锚点节点加修饰符 | RM **IME 门闩已等价**：`ChatScrollAnchor.kt:142` `compensate = !pinned && !selfScrolling && !awaitingUserMessage` 与上游 `allowsImeScroll` 同效。**缺**的是长消息 Peek 与偏移：RM `:181-192` 只用 `animateScrollToItem(index)`（偏移恒 0）、`:205-209` 按 `anchor.offset != 0` 校正，没有 `anchorMessageHeight`/`AnchorPeekHeight`/二次校正。补丁点见第 3 节，文件属 `ui/**`（并行执行者维护） |
| 19 | `c3702e28f` | chore: bump version to 3.3.3 | 不适用于 RM | 版本号 | 同 #17 |
| 20 | `17739023e` | feat(chat): 自动滚动开关改为发送后滚动方式 | 与 RM 冲突 | `Settings.kt:122` 新增 `enum class ChatScrollMode { PIN_MESSAGE, FOLLOW_REPLY }`，`:183` `chatScrollMode` 取代 `enableAutoScroll`；`SettingPreferencesGeneralPage.kt` 两选一；`ChatList/ChatPage/ChatScrollAnchor` 按模式分支 | 产品红线：RM 钉住用户消息是默认且唯一行为，`data/datastore/Settings.kt:179` 仍是 `enableAutoScroll: Boolean = true`（表达「是否自动跟随」而不是「发送后怎么滚」）。RM 不引入会关闭置顶的模式开关，故不移植（`17739023e` 自身的默认值 `PIN_MESSAGE` 与 RM 一致，被拒的是这个开关本身） |
| 21 | `6d2b2ba6e` | docs(readme): 新增 CheapAI、云彩 AI 赞助商 | 不适用于 RM | `README*.md` + `docs/sponsors/*.png` | 同 #9，`NO_ADS_POLICY`：RM README 无赞助商区块，也不引入赞助商图片 |
| 22 | `417545ca0` | docs(readme): 赞助商排序 | 不适用于 RM | `README*.md` | 同 #9/#21 |
| 23 | `3bb5cf8de` | docs(readme): 赞助商排序 | 不适用于 RM | `README*.md` | 同 #9/#21 |
| 24 | `dfcf07dcb` | feat(chat): 发送后滚动默认改为跟随回复 | 与 RM 冲突 | `Settings.kt:183` 默认值 `PIN_MESSAGE` → `FOLLOW_REPLY` | 直接违反「聊天滚动钉住用户消息」的产品红线；RM 不跟随该默认值 |
| 25 | `7f0a05043` | feat(asr): Realtime 听写停止提交音频并等最终转写 | 已等价实现 | 原路径 `app/.../data/asr/providers/OpenAIRealtimeASRController.kt`（后被移到 `speech/` 模块）：`FINAL_TRANSCRIPT_TIMEOUT_MS`、`PendingTranscription`、停止时 `input_audio_buffer.commit` 后再关连接、`PendingTranscriptionTest.kt` | RM `speech/src/main/java/me/rerere/asr/providers/OpenAIRealtimeASRController.kt:45-46` 两个常量（`FINAL_TRANSCRIPT_TIMEOUT_MS = 5_000L`、`COMMIT_EMPTY_ERROR`）、`:57-72` `PendingTranscription`、`:175-181` 停止时 commit 并 `withTimeoutOrNull` 等答复、`:276-284` `speech_stopped`/`committed` 归档；`speech/src/test/.../PendingTranscriptionTest.kt` 3 例（上游同 3 例） |
| 26 | `4a05c4087` | chore: bump version to 3.3.4 | 不适用于 RM | 版本号 | 同 #17 |
| 27 | `496c6311d` | fix(google): 模型列表缺 `supportedGenerationMethods` 崩溃 | 已等价实现 | `ai/.../google/GoogleProvider.kt:157-175`：`as? JsonArray`、`name` 空则跳过 | RM `ai/.../google/GoogleProvider.kt:162` `models` 用 `jsonArrayOrNull ?: emptyList()`、`:165` 注释「单个条目畸形只丢自己」、`:170-171` `jsonArrayOrNull?.mapNotNull { jsonPrimitiveOrNull }`、`:177-179` `name` 取不到或空白即跳过；RM 比上游更严（上游在缺字段时整条跳过，RM 按「不支持=类型未知」退回空列表继续过滤，且 `models` 缺失时返回空列表而不是抛 `error("empty body")` 之外的崩） |

## 3. 「需要移植」项的落地说明

### 3.1 `6e709e04a` Interactions API 的 xhigh（已落地）

- 文件：`ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsAPI.kt`
- 改动：`thinkingLevel()` 由 `else -> "high"` 改为显式
  `ReasoningLevel.HIGH -> "high"` + `ReasoningLevel.XHIGH, ReasoningLevel.MAX -> "xhigh"`，
  与同模块 `GoogleProvider.kt:928-946` 的 `buildThinkingConfig` 同口径；注释写明这是 RM-054、上游 `6e709e04`。
- 影响面：只有走 Interactions API 的 Gemini 请求；`generateContent` 路径未改。
- 回归：`ai/src/test/java/me/rerere/ai/provider/providers/google/InteractionsApiTest.kt`
  `reasoning level maps to thinking level only` 由 4 条断言扩到 7 条：

  | 模型 | 级别 | 期望 |
  |---|---|---|
  | gemini-3.8-flash | AUTO | 不带 `thinking_level`（null） |
  | gemini-3-flash-preview | OFF | `minimal` |
  | gemini-2.5-flash | OFF | `low` |
  | gemini-2.5-pro | HIGH | `high` |
  | gemini-2.5-pro | XHIGH | `xhigh` |
  | gemini-3-pro-preview | XHIGH | `xhigh` |
  | gemini-3-pro-preview | MAX | `xhigh` |

  第 5 行是本次新增的失败回归（改前断言的期望值是 `high`）；第 6、7 行锁住 3 系与 MAX。

### 3.2 `702ee1c14` 泰语（已落地）

上游 `values-th` 是按上游 key 集写的，RM 的 `values/strings.xml` 已分叉（1881 key，上游 1936 key），
直接拷会让 RM 独有的 key 全部落到默认资源、同时带进 158 条 RM 不存在的 key（lint `MissingTranslation`/死资源）。
处理方式：以 **RM 的 key 与顺序**为准，逐条取上游泰语译文，条件不符则跳过回退英文。

- `app/src/main/res/values-th/strings.xml`：1777 条（RM 1881 条里的 94.5%）
- `ui/src/main/res/values-th/strings.xml`：30/30
- `search/src/main/res/values-th/strings.xml`：5/5
- `oauth/src/main/res/values-th/strings.xml`：15/15
- 跳过规则与结果：`missing=103`（RM 独有 key，如 `assistant_page_fallback_model*`、`backup_page_auto_*`、`chat_generation_failover_status`，回退英文源串）；
  `placeholder_mismatch=1` —— `quick_start_page_deepseek_import_desc`：RM 版本没有占位符，上游泰语带 `%1$s`，照抄会在界面上显示字面量 `%1$s`，故跳过回退英文
- `app/build.gradle.kts:123` `localeFilters` 增加 `"th"`：不加的话 `generateLocaleConfig` 会把新增的 `values-th` 当依赖库多余语言裁掉，整套翻译等于白加。该文件是 apk-size 门禁的敏感文件，本次改动只有 `"ru"` 与 `"zh"` 之间插入一个 `"th"`，不涉及任何其它字段
- `tools/i18n/config.yml` 增加 `values-th` 语言块与泰语术语表（照抄上游术语表，后续新增字符串沿用同一套译法）
- 品牌：上游泰语里 8 处 `RikkaHub` 已按 RM 品牌替换为 `Rikkahub-M`（`app/src/main/res/values-th/strings.xml`），与既有 8 套语言一致，也是 `scripts/test_file_manager_contracts.py::test_web_server_brand_is_updated_for_all_existing_translations` 的硬性约束——首版照抄上游品牌时该用例确实失败，替换后 223 个脚本用例全绿。`oauth/` 模块的泰语行文与 RM 既有 `values`/`values-zh` 完全同源（那几处仍是 `RikkaHub`），属于 RM 既有文本，不在本轮改动
- 不必改代码：RM 没有应用内语言列表，语言切换走 `generateLocaleConfig = true` 生成的系统「应用语言」入口，语言从资源目录自动发现

### 3.3 `87ab713d9` 注释整理（未落地，需 service 模块）

- 需改文件：`app/src/main/java/me/rerere/rikkahub/service/ChatService.kt`
- 具体点：删除 `:217`「// 错误状态」、`:659`「// 添加消息到列表」、`:677`「// 开始补全」以及翻译分支里
  `// Set loading state for translation` / `// Update translation field in real-time` / `// Clear translation field on error`
  一类复述代码的注释；`.collect { /* ... */ }` 改为 `.collect()`。
- 当前状态：未改。`service/**` 有并行执行者在改，本分支不动。**需要 service 模块执行者配合**，或由 Lead 决定是否值得为纯注释单独排期。

### 3.4 `27f123daf` 长消息只露底部的修复（未落地，需 ui 模块）

RM 已等价的部分：IME 补偿门闩（`ChatScrollAnchor.kt:142`）等价于上游新增的 `canScroll`/`allowsImeScroll`。

缺的部分与补丁点（文件全部在 `ui/**`，属并行执行者）：

1. `ui/pages/chat/ChatScrollAnchor.kt`
   - 新增 `private val AnchorPeekHeight = 120.dp` 与 `internal var anchorMessageHeight by mutableIntStateOf(0)`；
   - `anchorTo()` 换锚点时清零 `anchorMessageHeight`；
   - 新增 `internal fun Modifier.chatAnchorMessage(state)`（`onSizeChanged { state.anchorMessageHeight = it.height }`）量锚点消息自身高度；
   - `rememberLastNodeMinHeight` 里 `anchorOffset() = (anchorMessageHeight - peekPx).coerceAtLeast(0)`，
     `animateScrollToItem(index, anchorOffset())`，滚到后再按量到的高度补一次，
     `lastNodeMinHeight(...)` 把 `anchorOffset` 计入可见高度，校正条件从 `anchor.offset != 0` 改成 `anchor.offset != -offset`。
2. `ui/pages/chat/ChatList.kt`：给锚点 item 加 `Modifier.chatAnchorMessage(scrollAnchor)`
   （RM 的列表在 `ChatList.kt` 里，锚点节点行与上游不同，需按 RM 的 `ListSelectableItem` 结构挂）。
3. 回归：`app/src/test/.../ChatScrollAnchorTest.kt` 加纯函数级用例
   （`chatAnchorLastNodeMinHeight` 带 anchorOffset）；`androidTest/.../LongChatSendAnchorTest.kt` 加「用户消息 > 120dp 时回复仍可见」。

**需要 ui 模块执行者配合**，或 Lead 指派。本分支未改这些文件。

## 4. 复现

```sh
cd /root/workspace/Rikkahub-M
git fetch origin --prune && git fetch upstream --prune

# 27 条
git rev-list --count eb417de21..upstream/master

# 逐条文件清单 + 与 RM 现状的三态（SAME / DIFF / ABSENT）
for c in $(git rev-list --reverse eb417de21..upstream/master); do
  echo "## $(git log -1 --format='%h %s' $c)"
  for p in $(git show --name-only --format= $c); do
    if git cat-file -e origin/master:"$p" 2>/dev/null; then
      [ "$(git rev-parse $c:"$p")" = "$(git rev-parse origin/master:"$p")" ] \
        && echo "  SAME   $p" || echo "  DIFF   $p"
    else echo "  ABSENT $p"; fi
  done
done

# 单条证据
git show 6e709e04a -- ai/src/main/java/me/rerere/ai/provider/providers/google/
git show origin/master:ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsAPI.kt | sed -n '264,276p'
git diff --shortstat eb417de21..496c6311d
```

## 5. 验证与边界

本机实测（proot Ubuntu，约 3G 可用内存，Gradle 走 `rm-build.sh` 串行包装）：

| 命令 | 结果 |
|---|---|
| `rm-build.sh wt-up :ai:testDebugUnitTest` | 477 例 0 失败（63 个结果文件） |
| 同上，把 `InteractionsAPI.kt` 回退成 `else -> "high"` 后重跑 | 1 例失败：`expected:<[x]high> but was:<[]high>`（证明新断言真的抓得住回退） |
| `python3 -m unittest discover -s scripts -p 'test_*.py'` | 223 例 OK |
| `rm-build.sh wt-up :app:processGithubDebugResources -x :web:buildWebUi` | BUILD SUCCESSFUL；`app/build/generated/res/localeConfig/github/debug/xml/_generated_res_locale_config.xml` 生成结果含 `<locale android:name="th"/>`，`merged_res` 里有 `values-th`（165 个资源文件在 `mergeGithubDebugResources` 内合并） |

- 未验证：完整 `assembleGithubDebug`/`assembleGithubRelease`（本机内存不足，且 `:web:buildWebUi` 需要 `pnpm install` 联网），
  因此 APK 体积门禁（`apk-size` 工作流）与真机语言切换、泰语字形显示都没在本机复验；以 PR 的 CI 为准。
- 仪器化：`LongChatSendAnchorTest`、`ChatDraftPersistenceTest` 等需真机/模拟器，本机未执行。
- 泰语未做真人审校：译文来自上游已审校的 `values-th`，但 RM 自有字符串仍是英文回退（103 条）。
- `463ac23c7` 的附件与编辑态草稿：按 RM-018 决定不持久化（见 #12 边界），不作为缺失修复处理。
- 本矩阵只对「这 27 条提交」负责，不代表 `c08d7200` 之前的历史提交已全部回归；
  `reviewed_upstream` 是否前移由 Lead 决定。
