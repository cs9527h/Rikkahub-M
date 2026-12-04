# RM-053 / RM-054 / RM-055 上游差异收口：27 条最终结论（可勾选证据）

- 上游对照：`rikkahub/rikkahub`，分叉基点 `eb417de21` → 上游 HEAD `496c6311d`
- 收口复核基线：RM `origin/master` `0799bbd3b31161fffce67e4de99d3c94c022c0d2`（2026-12-04 复核，行号已在该基线重定位）
- 前置矩阵：[2026-12-04-rm053-055-upstream-full-matrix.md](2026-12-04-rm053-055-upstream-full-matrix.md)（分类与上游证据出处）；本文是该矩阵的**最终收口**，逐条给在最新 master 上复核过的结论、证据 `file:line`，以及两条转交并行执行者的待办补丁点与风险。
- 本文只做文档收口，未改动 `service/ChatService.kt`、`ui/pages/chat/*`、`ui/hooks/*`（A/B 组维护目录），也未改 `OPTIMIZATION_PLAN.md` / manifest / ledger（集成角色负责勾选）。

## 1. 最终计数（27 条，与 `git rev-list --count eb417de21..496c6311d` 一致）

| 最终结论 | 条数 | 提交 |
|---|---|---|
| 已落地（本轮已移植并在 master 上复核） | 2 | `6e709e04a` `702ee1c14` |
| 已等价实现（RM 同能力，本地改写或逐字节相同） | 12 | `22b3473db` `e258d9de2` `1fb091529` `b2b4eca6a` `3aade2e59` `2afc907d2` `55a0631fe` `a45e43674` `562b9427d` `463ac23c7` `7f0a05043` `496c6311d` |
| 不适用 RM（版本线 / 无广告策略 / 自有技能锁） | 8 | `4a05c4087` `892854d38` `c3702e28f` `c79cc7ef2` `6d2b2ba6e` `417545ca0` `3bb5cf8de` `b4d72df22` |
| 产品决策拒绝（红线，主动保留 RM 行为） | 3 | `c08d72003` `17739023e` `dfcf07dcb` |
| 未落地 · 转交 A/B 组（补丁点与风险见第 3 节） | 2 | `87ab713d9` `27f123daf` |

> RM-053（区分主动删除 vs 意外缺失）：3 条红线拒绝属**主动删除/不引入**，8 条不适用属范围外，12 条等价 + 2 条落地属**非缺失**；本轮没有「意外缺失且应补」的上游功能。
> RM-054（Bug 修复适配）：上游 fix `496c6311d` 在 RM 已有更稳实现；其余 bug 等价项见下表。
> RM-055（UI 改进保留 RM 定制）：滚动置顶、快速导入入口等 RM 定制按红线保留；长消息 peek/偏移一项尚缺，见 `27f123daf`。

## 2. 逐条最终结论

| # | 上游提交 | 标题 | 最终结论 | RM 证据（master `0799bbd3b`） | 备注 |
|---|---|---|---|---|---|
| 1 | `22b3473db` | feat(mediagen): 新增 APIMart 提供商 | 已等价 | `mediagen/.../apimart/ApiMartMediaGenerationProvider.kt` 等供应商/能力/设置文件与测试在 RM 存在；`ApiMartMediaGenerationProvider.kt` 把 `runCatching` 换成 `runCatchingCancellable`（RM-059 取消语义） | 逐字节同构，仅取消语义差异 |
| 2 | `e258d9de2` | perf(mediagen): 轮询间隔 15s→5s | 已等价 | `mediagen/src/main/java/me/rerere/mediagen/provider/MediaGenerationManager.kt:56` `interval: Duration = 5.seconds` | 已复核为 5s |
| 3 | `1fb091529` | fix(provider): 连接测试用模型重写配置 | 已等价 | `app/.../ui/pages/setting/components/ProviderConnectionTester.kt:127` `testModel.findProvider(listOf(internalProvider)) ?: internalProvider`；`:146`/`:182`/`:236` 传 `providerSetting` | 同状态机口径 |
| 4 | `b2b4eca6a` | fix(floating): 悬浮球阴影缓存 OOM | 已等价 | `app/.../ui/floating/ChatFloatingContent.kt:165` `.morphingDropShadow(...)`；`:192-193` `drawBehind { DropShadowPainter(...).draw(size) }` 绕过 `ShadowContext` 缓存 | — |
| 5 | `3aade2e59` | fix(chat): 长时间工具调用中途落库 | 已等价 | `app/.../service/ChatService.kt:106` `TurnCheckpointInterval = 30.seconds`；`:975-977` 工具执行完且满 30s 判定；`:1125-1129` `saveTurnCheckpoint` 捕获非取消异常只记 `Log.w` | 落库策略一致 |
| 6 | `2afc907d2` | feat(chat): 发送后用户消息滚到顶部 | 已等价 | RM 自有 `app/.../ui/pages/chat/ChatScrollAnchor.kt`（含消息窗口化 `windowIndex`/`updateWindow` 适配，上游没有）；`ChatScrollAnchorTest.kt` 9 例 + `androidTest/.../LongChatSendAnchorTest.kt` 覆盖长会话置顶 | 形态为本地改写 |
| 7 | `55a0631fe` | feat(workspace): Shell 可选 `description` 作步骤标题 | 已等价 | `app/.../data/ai/tools/WorkspaceTools.kt:261-263` 同一参数；`app/.../ui/components/message/tools/WorkspaceToolUIs.kt:296` 取 `description`、`:311` 作 `title()`，命令留在摘要/审批 | — |
| 8 | `c08d72003` | refactor(chat): 移除未配置模型时的快速入门卡片 | **产品决策拒绝** | `app/.../ui/pages/chat/ChatList.kt:72` 导入；`:669` `item(key = "QuickStartCard")` 仍在 | RM 保留快速导入入口；`docs/upstream-sync.md` 22 项表已记「保留本地快速导入产品行为」。属主动保留，不是缺失 |
| 9 | `c79cc7ef2` | docs(readme): 移除随想AI 赞助商 | 不适用 | RM `README.md` 无赞助商区块（`grep -in sponsor\|赞助` 无命中），删除对象不存在 | 守 `NO_ADS_POLICY.md` |
| 10 | `a45e43674` | fix(chat): 发送图片长边上限降到 8000px | 已等价 | `ai/src/main/java/me/rerere/ai/util/FileEncoder.kt:129` `MAX_IMAGE_DIMENSION = 8_000`；`FileEncoderExifTransformTest.kt:31-32` 断言常量，`:84-102` 断言 1200×30000→320×8000、20000×100→8000×40 | 已复核 |
| 11 | `562b9427d` | fix(memory): `conversation_search` 只搜当前助手 | 已等价 | `app/.../data/ai/tools/ConversationTools.kt:55` 传 `assistantId`；`:72` `searchMessages(..., assistantId)`；`:125-132` 后台记忆版按 `assistantIds` 集合过滤 | 与上游 HEAD 逐字节同构（RM 额外多 `searchMessagesOfAssistants`） |
| 12 | `463ac23c7` | feat(chat): 按会话持久化输入草稿 | 已等价（带边界） | `app/.../data/chat/ChatDraftStore.kt`（按会话 id 存取）、`data/chat/ChatDraftSession.kt`、`ui/hooks/ChatComposerDraft.kt`；测试 `ChatDraftStoreTest.kt`、`ChatDraftSessionTest.kt`、`androidTest/.../ChatDraftPersistenceTest.kt`、`ChatDraftSwitchWhileGeneratingTest.kt` | **边界**：RM 只持久化文本，故意不持久化附件与编辑态（附件有路径/生命周期，恢复会把已清理临时文件挂回发送队列），属 RM-018 既有决定，不按缺失处理 |
| 13 | `87ab713d9` | refactor(chat): 清理 ChatService 复述注释 | **未落地 · 转 A 组** | 见第 3.1 节补丁点 | 纯注释整理、无功能影响；文件在 `service/ChatService.kt`，A 组并行维护 |
| 14 | `b4d72df22` | chore(agents): 移除 claude-api / gemini-api-dev 技能 | 不适用（不随上游删除） | `skills-lock.json` 保留对应条目；`.agents/skills` 为 RM 自有跟踪内容 | 删除不改变 RM 代码/产品行为；本轮曾照搬删除，已按 Lead 决定全量恢复 |
| 15 | `702ee1c14` | feat(i18n): 新增泰语翻译 | **已落地** | `app/src/main/res/values-th/strings.xml`、`ui/src/main/res/values-th/strings.xml`、`search/src/main/res/values-th/strings.xml`、`oauth/src/main/res/values-th/strings.xml`；`app/build.gradle.kts:125` `localeFilters` 含 `"th"` | 以 RM key/顺序为准逐条取上游泰文；品牌替换为 `Rikkahub-M`；详见矩阵 3.2 |
| 16 | `6e709e04a` | feat: gemini 接口支持 xhigh 推理 | **已落地** | `ai/.../google/InteractionsAPI.kt:277` `ReasoningLevel.XHIGH, ReasoningLevel.MAX -> "xhigh"`；`ai/.../google/GoogleProvider.kt:934` 同口径；`InteractionsApiTest.kt:131-135` 锁定 XHIGH/MAX→`xhigh` | 两条请求路径同口径；回归见矩阵 3.1 七行断言表 |
| 17 | `892854d38` | chore: bump version to 3.3.2 | 不适用 | RM 独立版本线（交付目标 2.1.0，见 `VERSIONING.md`） | 不同步上游版本号 |
| 18 | `27f123daf` | fix(chat): 修复发送后用户消息不置顶，长消息只露出底部 | **未落地 · 转 B 组** | 见第 3.2 节补丁点 | IME 门闩已等价；缺长消息 peek 高度与滚动偏移/二次校正 |
| 19 | `c3702e28f` | chore: bump version to 3.3.3 | 不适用 | 同 #17 | — |
| 20 | `17739023e` | feat(chat): 自动滚动开关改为发送后滚动方式 | **产品决策拒绝** | `app/.../data/datastore/Settings.kt:179` 仍是 `enableAutoScroll: Boolean = true`（表达「是否自动跟随」，不是「发送后怎么滚」） | 红线：RM 钉住用户消息是默认且唯一行为，不引入会关闭置顶的模式开关。上游自身默认 `PIN_MESSAGE` 与 RM 一致，被拒的是开关本身 |
| 21 | `6d2b2ba6e` | docs(readme): 新增 CheapAI、云彩 AI 赞助商 | 不适用 | README 无赞助商区块，也不引入赞助商图片 | 守 `NO_ADS_POLICY.md` |
| 22 | `417545ca0` | docs(readme): 赞助商排序 | 不适用 | 同 #9/#21 | — |
| 23 | `3bb5cf8de` | docs(readme): 赞助商排序 | 不适用 | 同 #9/#21 | — |
| 24 | `dfcf07dcb` | feat(chat): 发送后滚动默认改为跟随回复 | **产品决策拒绝** | 默认仍为钉住用户消息（见 #20） | 直接违反「聊天滚动钉住用户消息」红线，不跟随该默认值 |
| 25 | `7f0a05043` | feat(asr): Realtime 听写停止提交音频并等最终转写 | 已等价 | `speech/src/main/java/me/rerere/asr/providers/OpenAIRealtimeASRController.kt:45-46` 两个常量、`:57-72` `PendingTranscription`、`:175-181` 停止时 commit 并 `withTimeoutOrNull` 等答复、`:276-284` `speech_stopped`/`committed` 归档；`speech/src/test/.../PendingTranscriptionTest.kt` 3 例 | 模块由 app 迁入 speech，能力一致 |
| 26 | `4a05c4087` | chore: bump version to 3.3.4 | 不适用 | 同 #17 | — |
| 27 | `496c6311d` | fix(google): 模型列表缺 `supportedGenerationMethods` 崩溃 | 已等价（RM 更严） | `ai/.../google/GoogleProvider.kt:162` `models` 用 `jsonArrayOrNull ?: emptyList()`；`:166` 注释「单个条目畸形只丢自己」；`:170-171` `mapNotNull { jsonPrimitiveOrNull }`；`:177-179` 名称取不到或空白即跳过 | 上游缺字段整条跳过；RM 按「不支持=类型未知」退回空列表继续过滤，`models` 缺失时返回空列表而非崩 |

## 3. 未落地两项：精确补丁点与风险（只写文档，未改 A/B 文件）

### 3.1 `87ab713d9` — `service/ChatService.kt` 复述注释清理（转 A 组）

**性质**：纯注释/格式整理，无行为变化。上游把「// 错误状态」「// 添加消息到列表」「// 开始补全」「// Set loading state for translation」等复述代码动作的注释删掉，`collect { /* ... */ }` 改为 `collect()`。

**当前 master `0799bbd3b` 仍存在的位置**（`app/src/main/java/me/rerere/rikkahub/service/ChatService.kt`）：

| 行 | 现状注释 | 处置建议 |
|---|---|---|
| `:217` | `// 错误状态`（`_errors` 声明上方） | 删除；字段名 `_errors`/`errors` 已自解释 |
| `:659` | `// 添加消息到列表` | 删除；下一行 `previousIds = ...` 与 `session.updateSubmittedHistory` 自解释 |
| `:677` | `// 开始补全` | 删除；`val result = if (queued.answer) runTurn(session) else null` 自解释 |
| `:1699` | `// Set loading state for translation` | 删除 |
| `:1710` | `// Update translation field in real-time` | 删除 |
| `:1712` | `.collect { /* Final translation already handled in onStreamUpdate */ }` | 上游写法为 `.collect()`；保留这条说明语义的话至少把块注释收进行内说明，避免空 lambda 复述 |
| `:1717` | `// Clear translation field on error` | 删除（catch 分支动作自解释） |

**风险**：
- 文件被 A 组并行修改（RM-057/059 会话、记忆、失败分类都在 `service/**`），补丁必须 rebase 到最新 master 后按行号重定位，不能机械套用上游 diff。
- 只动注释，不要顺手改动状态流转、异常分类或落库顺序；建议提交说明注明「纯注释，无行为变化」，回归由既有 `ChatResilienceTest`/`FailedStepResumeTest` 等服务层用例兜底。
- `:1712` 的空 lambda 若上游真的改成 `.collect()`，需确认该 Flow 仍被消费（不是被改成丢弃）；RM 这里注释写明「Final translation already handled in onStreamUpdate」，删除前保留这一语义说明更稳妥。

### 3.2 `27f123daf` — 长消息只露底部：peek 高度与滚动偏移（转 B 组）

**RM 已等价的部分**：IME 补偿门闩已在位——`ChatScrollAnchor.kt:141` `compensate = !pinned && !selfScrolling && !awaitingUserMessage`，与上游新增的 `canScroll`/`allowsImeScroll` 同效，不需要再搬。

**当前仍缺的部分**（`app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatScrollAnchor.kt`）：

1. **锚点消息自身高度**：上游新增 `anchorMessageHeight`（量锚点消息高度）与 `AnchorPeekHeight = 120.dp`（长消息至少露出的高度）；RM 状态类 `ChatScrollAnchorState`（`:35-122`）目前没有这个字段，`anchorTo()`（`:89-94`）换锚点时也没有清零高度的动作。
2. **带偏移的滚动**：RM `:194` 只有 `listState.animateScrollToItem(index)`（偏移恒 0）；上游在滚动时按「视口高度 − 锚点高度 + peek」算 `anchorOffset`，并在布局流（`ChatList.kt` 锚点节点）带上同一偏移。
3. **二次校正**：RM `:213` 仅在 `anchor.offset != 0` 时 `requestScrollToItem(index)` 兜底；上游在量到锚点高度后再校正一次，避免长消息贴底只露底部一行。
4. **锚点节点量高修饰符**：上游 `chatAnchorMessage(state)` 用 `onSizeChanged` 回写 `anchorMessageHeight`；RM `ChatList.kt:556-565` 目前只挂了 `chatAnchorMinHeight(lastNodeMinHeight)`（`:220-224`），没有量锚点自身高度的修饰符。

**建议落点**（供 B 组参考，非本 PR 改动）：
- `ChatScrollAnchorState` 增 `internal var anchorMessageHeight by mutableIntStateOf(0)`；`anchorTo(id)` 里清零。
- 新增 `internal fun Modifier.chatAnchorMessage(state)`（`onSizeChanged { state.anchorMessageHeight = it.height }`），挂到 `ChatList.kt:556` 锚点节点的 `Column` 修饰符链上。
- `:184-199` 的 `LaunchedEffect(request, anchorIndex, listState)` 在 `animateScrollToItem` 时传入计算出的 `scrollOffset`；`:201-216` 的快照流在 `anchorMessageHeight` 到位后做二次校正。

**风险**：
- RM 有上游没有的**消息窗口化**（`updateWindow`/`coordinates`/`arrayToLazy`，`:49-58`），滚动下标必须继续走 RM 的 `arrayToLazy(...)`，不能照搬上游的全量下标；偏移校正要同时考虑窗口起点。
- 该偏移与既有的 `chatAnchorMinHeight`（末行补足视口高度，`:220-224`、`lastNodeMinHeight` `:226-241`）相互约束：peek 高度不能把末行最小高度顶穿，否则长会话底部会跳动。
- 触碰的是 `ui/pages/chat/*` + `ui/hooks/*`（B 组独占）；必须在 B 组分支上做，回归用 `ChatScrollAnchorTest` 与 `androidTest/.../LongChatSendAnchorTest.kt`，并补一条「长消息锚点露出 ≥ peek 高度」的设备/仪器化用例。
- 红线约束：本项只修「长消息露出底部」的对齐问题，**不得**借此引入 `17739023e`/`dfcf07dcb` 的「发送后跟随回复」模式；默认与行为仍是钉住用户消息。

## 4. 复核方式（可复跑）

```bash
git fetch origin
git checkout origin/master
# 已落地两项
grep -n '"th"' app/build.gradle.kts
grep -n "XHIGH, ReasoningLevel.MAX -> \"xhigh\"" ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsAPI.kt
# 未落地两项仍在
grep -n "错误状态\|添加消息到列表\|开始补全" app/src/main/java/me/rerere/rikkahub/service/ChatService.kt
grep -n "AnchorPeekHeight\|anchorMessageHeight\|chatAnchorMessage" app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatScrollAnchor.kt
```

## 5. 边界与未覆盖

- 本文结论基于 RM master 静态代码比对；上游真实仓库的握手/运行时行为未在本轮真机复跑。
- `87ab713d9`、`27f123daf` 两条待办归 A/B 组；收口文档不替代其代码落地与对应仪器化回归。
- 历史更早分叉点（`eb417de21` 之前）的上游差异仍以 `RM_VS_RB.md` 为准，不在本 27 条范围内。
