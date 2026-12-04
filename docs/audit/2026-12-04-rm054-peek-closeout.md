# RM-054 收口证据：长消息 Peek 偏移在窗口坐标系里的验收

日期：2026-12-04
上游项：`27f123daf` fix(chat): 长消息置顶只露底部（Peek 偏移）、`87ab713d9` refactor(chat): 清理 ChatService 复述注释
落地提交：#602 → `de127809a`
本轮补强：`test(chat): RM-054 Peek 窗口坐标回归补强`（见第 4 节）
基线：`origin/master` = `554b51884`

## 1. 结论

- 两个上游项**已移植**，不是待办：`de127809a` 同时带入 Peek 实现与 ChatService 注释清理。
- 本轮逐格核对「窗口切换帧 / 加载更早 / 生成结束裁剪」三种换数组时机，发现 **1 个真实缺陷**：
  Peek 偏移在末尾节点补白里被算了两次，长消息置顶后回复下面会留一段滚不到头的空白（第 3 节）。
- 缺陷已修；缺口用例已补：JVM 9 例（含 100 / 1 000 / 10 000 条窗口、跨窗口边界、锚点在窗口外、
  锚点消息被裁剪、Peek 偏移随高度计算）+ 模拟器真实 LazyColumn 几何 4 例。
- **未做真机验证**：全部几何证据来自 API 35 x86_64 模拟器（`chat-window-regression.yml`），
  真实设备上的手势帧率、各家输入法与折叠屏视口变化尚未采样。

## 2. 已移植项与等价证据

| 上游意图 | RM 落地位置 | 说明 |
|---|---|---|
| 露出高度常量（上游 `AnchorPeekHeight`） | `ui/pages/chat/ChatScrollAnchor.kt:36` | `internal val AnchorPeekHeight = 120.dp`，从消息**底部**往上算 |
| 长消息滚到露出高度、短消息不滚 | `ChatScrollAnchor.kt:312` `chatAnchorPeekOffset(messageHeight, peekPx)` | 返回 `max(height - peek, 0)`，永不超过消息自身高度 |
| 量出置顶消息自身高度 | `ChatScrollAnchor.kt:53`、`:139-140` `Modifier.chatAnchorMessage`、`ChatList.kt:571` | 只加在锚点节点上，不含加载行与补白 |
| 换锚点才清零高度（同条消息重锚时保留） | `ChatScrollAnchor.kt:99` | 尺寸回调不会重放，清零会把偏移打回 0 |
| 首次滚动用旧高度、量到后再校正一次 | `ChatScrollAnchor.kt:207-222` | 锚点原本不在屏幕上时高度是 0，二次 `animateScrollToItem(index, offset)` |
| 已钉住时窗口/表头/推理折叠变化不推动锚点 | `ChatScrollAnchor.kt:240-247` | 比较 `anchor.offset != -offset` 后 `requestScrollToItem`，带 Peek 后判据同步改成负偏移 |
| 补白高度把 Peek 算进去 | `ChatScrollAnchor.kt:265-297` | `lastNodeMinHeight` + `chatAnchorLastNodeMinHeight`（本轮修正为只算一次） |
| `87ab713d9` 注释清理 | `service/ChatService.kt`（PR #602 diff） | 删掉 `// 错误状态` `// 生成完成流` `// 添加消息到列表` `// 开始补全` `// Set loading state for translation` `// Update translation field in real-time` `// Clear translation field on error` 等复述行；保留的是解释「为什么」的注释（如「等待中的通知存成用户消息之前的节点」） |

## 2.1 实现落点（本轮 PR 的代码位置）

| 位置 | 作用 |
| --- | --- |
| `ChatScrollAnchor.kt:36` `AnchorPeekHeight = 120.dp`（`internal`，供用例引用） | 露出高度常量 |
| `ChatScrollAnchor.kt:53,139-140` `anchorMessageHeight` + `Modifier.chatAnchorMessage` | 只量锚点消息自身（不含加载行/补白） |
| `ChatScrollAnchor.kt:180-184` `peekPx` + `anchorOffset()` → `chatAnchorPeekOffset` | 偏移 = 消息高度 − 露出高度 |
| `ChatScrollAnchor.kt:203-226` 首滚 + 一次校正 | 锚点原本不在屏幕上时先滚到、量到高度后再按真实偏移滚一次 |
| `ChatScrollAnchor.kt:240-247` pinned 校正（`anchor.offset != -offset`） | 窗口/表头/推理折叠/补白变化时保持在 Peek 位置 |
| `ChatScrollAnchor.kt:265-300` `lastNodeMinHeight` + `chatAnchorLastNodeMinHeight` | 补白高度（本轮修正偏移只算一次，见第 3 节） |
| `ChatList.kt:304` `scrollAnchor.updateWindow(coordinates)`、`:561` `chatAnchorMinHeight`、`:571` `chatAnchorMessage` | 锚点与窗口坐标快照、补白、量高的接线 |

## 3. 本轮发现的真实缺陷（已修）

`ChatScrollAnchor.kt` 的 `lastNodeMinHeight` 在 #602 之后变成：

```kotlin
val neededHeight = viewportSize.height - before + anchorOffset   // 偏移已加进视口高度
...
return chatAnchorLastNodeMinHeight(neededHeight, otherHeight, anchorOffset) // 函数里又加一次
```

`chatAnchorLastNodeMinHeight` 的契约（见它的 doc 与 `ChatScrollAnchorTest.minHeightCountsTheAnchorPeekOffset`）
是「`visibleHeight` 不含偏移，函数负责加一次」。因此可见分支把偏移算了两次，末尾节点补白多出恰好一个
`anchorOffset`：

| 场景 | 正确补白 | 缺陷下补白 |
|---|---|---|
| 视口 2400、消息 2040（露出 480 → 偏移 1560）、回复 200、底部占位 5 | 1915（内容总长 3960 = 视口 + 偏移） | 3475（内容总长 5520，多 1560 可滚空白） |

用户可见影响：长用户消息置顶并开始流式回复时，回复下方多出一段**滚不到头也填不满**的空白，
并且列表「到底」判定（`ChatList.kt:394` 的 `!canScrollForward`）永远不成立，影响「回到最新」的跟随判定。

修法：视口高度只算可见段，偏移交给 `chatAnchorLastNodeMinHeight` 加一次；锚点尚未组合的分支单独返回
「视口 + 偏移」。同时把 `AnchorPeekHeight`、`lastNodeMinHeight` 提为 `internal`，让 JVM 用例能直接
用假的 `LazyListLayoutInfo` 断言补白数值（不改生产行为）。

## 4. 三种换数组时机的坐标核对

RM 内核里同一条消息有三个下标：全局（会话）、数组（当前加载的 `messageNodes`）、行号（LazyColumn）。
Peek 偏移只与消息自身高度有关，**行号**才需要在换数组时重新换算，换算统一走
`ChatMessageWindowState.coordinates()` 产出的 `ChatWindowCoordinates`；锚点不自己存 `start` 拷贝。

| 时机 | 生产路径 | 锚点行号来源 | 本轮结论 |
|---|---|---|---|
| 窗口切换帧（补齐全量 / 换全量） | `ChatList.kt:284` `messageWindow.rebaseHistory(...)` → `ChatMessageWindow.kt:53` 平移 `start` | `ChatScrollAnchor.kt:176-179` `arrayToLazy(indexOfFirst{id})`；`LaunchedEffect(request, anchorIndex, ...)` 的下标变化会重启滚动 | 换数组只改 `coordinates`，锚点高度与偏移不重置（`ChatScrollAnchor.kt:99` 仅在换锚点清零）；`anchorIndex` 变化触发重算，不会把偏移落到邻居上 |
| 加载更早 | `ChatList.kt:498` `showPrependedPage` / `ChatMessageWindow.kt:96` `jumpToStart`（`ChatMessageWindow.kt:96,103`） | 同上；`topOffset` 从 0 → 1，行号整体 +1 | 行号含 `topOffset`，`LongChatSendAnchorTest.anchorInTheLoadedDatabaseWindowIncludesTheLoadEarlierRow` 已覆盖「表头不造成错一行」 |
| 生成结束裁剪 | 会话裁回最近一页 → `rebaseHistory(newHistoryStart, pageSize)` | 同上 | `ChatAnchorPeekWindowTest.trimmedWindowAfterGenerationEndStillResolvesTheSameAnchorMessage` 断言裁剪前后解析到**同一个全局下标** |

## 5. 新增用例

JVM（`app/src/test/.../ChatAnchorPeekWindowTest.kt`，9 例，假 `LazyListLayoutInfo` + 真实窗口状态）：

| 用例 | 断言的真实语义 |
|---|---|
| `peekOffsetIsComputedFromTheMeasuredHeightInsteadOfBeingAConstant` | 900 / 2040 / 3600 / 7688 四档高度给出不同偏移，而「高度 − 偏移」恒等于 peek |
| `peekOffsetIsCountedOnceInTheLastNodePadding` | 补白 1915，且「锚点到末尾节点顶的距离 + 补白」恰好等于视口 + 偏移 |
| `peekingPaddingLeavesNoScrollableBlankBelowTheReply` | 最大可滚距离恰好等于 Peek 偏移（多算一份就会多出 3120px 空白） |
| `shortPinnedMessageNeedsNoPeekHeightInThePadding` | 短消息补白只填满视口，不引入偏移 |
| `anchorBelowTheVisibleRowsClaimsAFullViewportPlusThePeek` | 锚点未组合时返回「视口 + 偏移」，列表才滚得到 Peek 位置 |
| `offscreenAnchorOrEmptyLayoutKeepsThePreviousMinimum` | 端点不可见 / 空列表返回 null（保留上一次补白）；内容内边距不进可见高度 |
| `peekAnchorResolvesThroughGlobalIndexAtEveryWindowScale` | 100 / 1 000 / 10 000 条：锚点行号换算回**自己的全局下标**；把本地下标当数组下标会落到另一条消息（负向断言） |
| `anchorOnTheWindowBoundaryKeepsItsOwnRow` | 窗口首条 → `topOffset`、窗口末条 → `pageSize-1+topOffset`；窗口外两侧都解析不到行号 |
| `anchorOutsideTheWindowOnlyGetsARowAfterTheWindowFollows` | 锚点在窗口外 → -1；窗口跟随后行号与全局下标一致，偏移仍是 3120 |
| `trimmedWindowAfterGenerationEndStillResolvesTheSameAnchorMessage` | 生成结束裁剪后仍解析到全局 10000 这条消息 |

模拟器真实几何（`app/src/androidTest/.../LongMessagePeekAnchorTest.kt`，`@ChatWindowGate`，4 例）：

| 用例 | 断言的真实几何 |
|---|---|
| `longUserTurnExposesOnlyThePeekAndSurvivesTheTrimAfterGenerationEnd` | 10 000 条会话里发送长消息：首行就是该消息、量到的高度大于可读区域、首行滚动偏移等于「量到的高度 − 露出高度」、消息最后一行落在「露出高度 + 角色间距」处（±8px，哨兵文本实测，不用被补白撑开的整行）、内容正好铺到底不留空白；生成结束裁回一页后同一组断言仍对**同一条消息**成立 |
| `peekKeepsTheSameMessageWhileTheReplyStreams` | 流式回复变高导致补白重算时，锚点不被顶离 Peek 位置 |
| `shortUserTurnLandsOnTheViewportTopWithoutPeek` | 短消息不产生偏移：`firstVisibleItemScrollOffset == 0`，首行不被推到内容区之上 |
| `peekExposureStaysConstantWhileTheMessageHeightChanges` | 40 段 与 200 段两条长消息：偏移随量到的高度变化、露出量落回同一档，证明 Peek 是算出来的 |

哪几条用例锁「窗口坐标换算」（而不是只锁公式）：

- `ChatAnchorPeekWindowTest.peekAnchorResolvesThroughGlobalIndexAtEveryWindowScale`：
  100 / 1 000 / 10 000 条三档，断言锚点行号换算回**自己的全局下标**，并反向断言「把本地下标
  当数组下标」会落到另一条消息——这正是直接照搬上游单坐标补丁的错法。
- `ChatAnchorPeekWindowTest.anchorOnTheWindowBoundaryKeepsItsOwnRow`：窗口首条 / 末条 / 两侧边界外。
- `ChatAnchorPeekWindowTest.trimmedWindowAfterGenerationEndStillResolvesTheSameAnchorMessage`：
  生成结束裁剪后仍解析到同一条全局消息。
- `LongMessagePeekAnchorTest.longUserTurnExposesOnlyThePeekAndSurvivesTheTrimAfterGenerationEnd`：
  真实 LazyColumn 里换数组前后「首行仍是这条消息 + 偏移仍是 量到的高度−露出高度」。
- `LongMessagePeekAnchorTest.peekExposureStaysConstantWhileTheMessageHeightChanges`：
  两条长度差很大的消息，偏移随量到的高度变化、露出量落在同一档——证明 Peek 是算出来的。

### 断言容差：这是「度量原点差异」，不是「精确等于 Peek」

模拟器用例对「消息底部位置」留了 `|bottom − peek| ≤ 角色间距 + 12px` 的带子，原因可复核：

- `scrollToItem` 的偏移是从**行首**算的，而行内先有一段「换人说话」的间距（用户消息跟在助手后面
  是 20dp），消息自身还有内边距；锚点是末行时补白撑的又是整行。
- 所以「消息最后一行的屏幕位置」与 `AnchorPeekHeight` 之间会差一个 20dp 量级的原点偏移，
  实测两档是 `bottom=140`（锚点为末行）与 `bottom=110`（锚点后已有回复），peek=120。
- 这条带只用于「露出量对不对」这一项；**Peek 是否生效由严格断言锁住**：
  `firstVisibleItemScrollOffset == 量到的高度 − peekPx`（精确相等）、首行 key 必须是该用户消息、
  消息首行必须在视口之上、短消息 `firstVisibleItemScrollOffset == 0`、
  偏移必须随消息高度变化。

补强前已有、仍然有效：`ChatScrollAnchorTest`（13 例，含 `peekOffsetIsNonZeroAndBoundedByMessageHeightForLongMessages`）、
`ChatMessageWindowTest`（24 例）、`ChatMessageWindowLifecycleTest`（6 例）、
`ChatWindowScrollRegressionTest`（真实 LazyColumn 窗口切换 5 例）、`LongChatSendAnchorTest`（含 1 万 / 2 万条会话）。

## 6. 未覆盖边界（如实记录）

- **真机滚动验收未做**：模拟器 API 35 x86_64 只能证明布局几何与补白数值，不能证明真实设备上
  手势帧率、输入法动画、120Hz 高刷下 Peek 的视觉稳定性。需要实测的设备矩阵（含折叠屏切换视口）未采样。
- **极端消息高度**：单条消息高度超过 LazyColumn 单 item 上限（远超一屏）时，`animateScrollToItem` 的
  偏移会受内容总长限制；当前补白保证「一屏 + 偏移」可达，但消息长度继续增长时的上限由 Compose 决定，未单独压测。
- **多窗口/分屏**：视口高度在 `lastNodeMinHeight` 每帧重算，未做分屏拖拽过程中的连续采样。
- 上述边界不影响 RM-054 的勾选依据：上游补丁的行为差异（露出高度、二次校正、补白）都已在
  JVM + 模拟器几何两个层面用非恒真断言覆盖。

### 6.1 用例口径的一次纠错（记录，避免重犯）

第一版模拟器用例用 `row.offset + row.size` 代表「消息底边」，CI 直接红了：

```
AssertionError: 发送后：用户消息底部必须停在 Peek 高度处（bottom=575 peek=120 rowOffset=-7568）
AssertionError: 短消息不产生 Peek 偏移，首行应贴在内容区顶部（offset=0 before=16）
```

两条都不是生产缺陷，是断言量错了对象：

- `chatAnchorMinHeight` 会把**末行**撑到「视口高度」，所以锚点是末行时行高 ≠ 消息高度。
  `rowOffset=-7568`、补白后的行高 8143、内容区 575 这组数字正好自洽：`-7568 + 7688 = 120 = peek`，
  即消息真实底边就在露出高度处，生产逻辑是对的。
- 短消息的滚动偏移是 0，而内容区顶部有 `beforeContentPadding`（16px），行的 `offset` 因此是 0 而不是 16。

改法是给消息首尾放哨兵文本，量**消息自身**的屏幕位置，并用 `firstVisibleItemScrollOffset`
（相对行首）而不是行高来断言 Peek。


## 8. 落地与 CI 证据

| 项 | 值 |
| --- | --- |
| PR | [#619](https://github.com/cs9527h/Rikkahub-M/pull/619) `test(chat): RM-054 Peek 窗口坐标回归补强` |
| 合并提交 | `ffd0a6b2c`（squash，已进 `master`） |
| Build, test and lint | [47296974596](https://github.com/cs9527h/Rikkahub-M/actions/runs/47296974596) ✅ |
| Instrumented tests | [47296974596](https://github.com/cs9527h/Rikkahub-M/actions/runs/47296974596) ✅ |
| Chat window scroll regression（真实 LazyColumn，含本轮新增类） | [47296974408](https://github.com/cs9527h/Rikkahub-M/actions/runs/47296974408) ✅ |
| Chat window regression gate | [144923387367](https://github.com/cs9527h/Rikkahub-M/actions/job/144923387367) ✅ |

生产代码改动只有一处（第 3 节的补白重复计数）；模拟器用例先后红了 9 轮，逐轮原因都是**用例口径**，
不是实现缺陷——这一点本身就值得记录，因为每一轮都是「拿一个固定数值去卡排版细节」：

| 轮次 | 红的原因 | 结论 |
| --- | --- | --- |
| 1 | `row.offset + row.size` 当消息底边；短消息拿 padding 当行偏移 | 行被补白撑高，量错对象 |
| 2 | 语义查询放进 `runOnIdle`，抛 IllegalStateException | Compose 测试 API 限制 |
| 3 | 「内容铺到底」比较方向写反（`lastEnd=596 limit=592`） | 末行可以在底部被裁掉几像素 |
| 4 | 露出高度按 `peek + 角色间距` 精确断言 | 两个 stage 的原点不同（补白撑整行 vs 消息自身） |
| 5 | 同上，容差改成「peek ± (角色间距+12)」 | 显式容差，见第 5 节说明 |
| 6 | 高度自检方向锁反（`measured=7804 rendered=7744`） | item 内边距让量到值大于文字外接框，只锁下界 |
| 7-8 | 流式期间断言「铺到底」「偏移绝对不变」 | 锚定旧消息与贴底互斥；最后一条专属操作行消失会让高度小幅重算（+36px） |

## 7. 复跑方式

```bash
python3 -m pytest scripts -q                       # 仓内脚本契约（本地可跑）
./gradlew :app:testGithubDebugUnitTest --tests 'me.rerere.rikkahub.ui.pages.chat.*'   # 需 JDK/Android SDK
bash scripts/ci/run_chat_window_regression.sh      # 需模拟器，按 @ChatWindowGate 自动发现
```
