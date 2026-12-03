# P0 长会话发送消息后跳回早期历史（2026-12-04）

现象（用户录屏描述，本次未拿到录屏文件，结论由代码路径复现）：

- 长会话（节点数 > 一页 120 条）里发送一条消息，聊天列表突然跳到很早的历史位置；
- 生成结束后又跳回底部。

## 根因

窗口只在 `LaunchedEffect` 里推进，而渲染用的起点读的是「上一帧」的值。

1. 打开长会话时首屏只反序列化最近一页：
   `ChatService.loadConversation` 传 `historyLimit = HISTORY_PAGE_SIZE`，
   `Conversation.historyComplete = false`，`messageNodes` 只有 120 条，`historyStart = total - 120`。
2. `ChatPage.kt:235` 用
   `remember(conversation.id, conversation.messageNodes.isNotEmpty())`
   建窗口。首帧空会话 → `ChatMessageWindowState(0)`；消息到位后 key 变化 → 重建为
   `ChatMessageWindowState(120)`，此时 `start = 120 - 120 = 0`。
3. 发送消息走 `ChatService.sendQueuedMessage` → `ensureFullHistory(session)`
   （`ChatService.kt:653`）。`ConversationSession.ensureFullHistory` 直接把
   `_state.value = full`：`messageNodes` 从 120 条变成全量（例如 500 条），
   `historyComplete = true`。
4. 这次状态变更触发组合。`ChatList.kt` 原文：

   ```kotlin
   val windowStart = messageWindow.start          // 仍是上一帧的 0
   val windowEnd = (windowStart + pageSize)...    // 120
   val visibleNodes = conversation.messageNodes.subList(windowStart, windowEnd)
   ```

   于是一个完整帧渲染的是**全量数组的 0..119，也就是这段会话最老的一页**。
5. 推进窗口的 `messageWindow.sync(...)` 写在 `LaunchedEffect(conversation.messageNodes.size)`
   里，必须等这一帧组合结束才执行，所以它救不了这一帧；等 `start` 变成 380 时，
   LazyColumn 的 firstVisibleItemKey（老页里的节点）已经不在新的窗口里，
   按 key 找不到就落回原下标，视觉上再从老页翻回尾部 —— 用户看到的两次跳动。

生成结束后 `trimHistoryToRecent(120)` 把内存裁回收最近一页、`historyComplete = false`，
窗口 `start` 被夹回 0，配合 pin 释放与自动跟随，列表回到尾部，即现象的后半段。

## 修复

窗口起点改成**在组合期由当前节点数直接算出**，不再依赖上一帧的快照：

- `ChatMessageWindowState.visibleStart(totalCount)` / `visibleEnd` / `topOffsetFor`：
  未展开历史时起点恒为 `max(total - pageSize, 0)`；用户主动翻历史后按 `start` 并夹紧。
- `start` 保留为持久化基准值，`sync()` 只负责「回到底部就恢复跟随」并把基准对齐。
- `ChatList` 的切片、`updateWindow`、概览页 `messageStart/messageTopOffset`、
  「加载更早」两处 `scrollToItem` 全部改用同一套 `visibleStart/localIndexFor`，
  避免渲染窗口与下标换算出现两套口径。
- 锚点动画把目标下标夹到当前列表末尾（`ChatScrollAnchor.kt`），
  窗口刚推进时不会滚到一个不存在的下标。

没有采取的做法：不撤销窗口化、不关闭自动滚动、不强制停留底部。

## 验证

JVM 回归用例 `ChatMessageWindowTest`（新增 5 条）：

| 用例 | 断言 |
|---|---|
| `growing from a partial page never renders the oldest nodes` | 窗口由 120 条创建后，全量 500 条进来的同一帧 `visibleStart(500) == 380`（不是 0） |
| `appending after the full history rides the tail` | 追加后 `visibleStart(501) == 381`，最后一条映射到 120 |
| `generation finish trimming keeps the same messages on screen` | 裁到 120 条后 `visibleStart == 0`、`visibleEnd == 120`，屏上仍是同一批消息 |
| `expanded window keeps the reading position while messages arrive` | 展开历史后新消息不抽走当前阅读位置 |
| 既有 8 条窗口用例 | 全部保持通过（含万条用例） |

真机复现步骤（待执行，需真机/模拟器）：

1. 造一个 500 条以上消息的会话（`ChatStressDataGeneratorTest`，`messageCount=1000`）；
2. 冷启动进入该会话，确认首屏在尾部；
3. 发送一条消息：修复后列表不应出现老页闪烁；
4. 等生成结束：列表应停在当前轮，不出现往返跳动。
