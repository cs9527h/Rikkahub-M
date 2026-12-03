# P0 长会话发送消息后跳回早期历史（2026-12-04）

现象（用户录屏描述；本轮未拿到录屏文件，结论由代码路径与新增回归用例复现）：

- 长会话（节点数超过一页 120 条）里发送一条消息，聊天列表突然跳到很早的历史位置；
- 生成结束后又跳回底部。

## 根因

窗口起点读的是「上一帧」的值，而会话数组会在发送时整体替换坐标系。

1. 打开长会话时首屏只反序列化最近一页：`ChatService.loadConversation` 传
   `historyLimit = HISTORY_PAGE_SIZE`，`historyComplete = false`，`messageNodes` 只有 120 条，
   `historyStart = total - 120`，`ChatMessageWindowState(120).start = 0`（本地下标）。
2. 发送走 `ChatService.sendQueuedMessage` → `ensureFullHistory(session)`，
   `ConversationSession` 直接 `_state.value = full`：`messageNodes` 从 120 条换成全量，
   `historyStart` 变成 0。
3. 这一帧组合时 `start` 仍是 0，`subList(0, 120)` 就是整段会话最老的一页；推进窗口的
   `sync()` 在 `LaunchedEffect` 里，要等这一帧结束才跑，救不了这一帧。
4. 等 `start` 变成 `total - 120`，LazyColumn 的首个可见 key 已不在窗口内，按 key 找不到就
   落回原下标，视觉上再从老页翻回尾部——用户看到的两次跳动。
5. 生成结束 `trimHistoryToRecent(120)` 把内存裁回一页、`historyComplete = false`，
   窗口 `start` 被夹回 0，配合自动跟随回到尾部，即现象的后半段。

## 修复（#165，`c3179b87d`）

- `ChatMessageWindowState.rebaseHistory(historyStart, total)`：窗口起点按全局下标平移，
  窗口页→全量、全量→窗口页两个方向都保持同一批消息。
- 跟随态只由真实手势（DragInteraction）、音量键翻页与「确实看到底部」决定，
  不再用换数组那一帧的 layoutInfo 推断。
- `jumpToStart` 用一次性标记，保证「加载更早」落在新拼进来那页的开头。
- 锚点在窗口外时把窗口带到锚点所在页，`animateScrollToItem` 才有目标。

没有采取的做法：没有撤销窗口化、没有关闭自动滚动、没有强制停留底部。

## 验证

- JVM：`ChatMessageWindowTest` 新增用例覆盖 100/1000/10000 条、裁回一页、前置拼接、
  读历史时新消息不拽走。
- 模拟器：`ChatWindowScrollRegressionTest` 用真实 `LazyColumn` 断言换数组后首条可见项
  仍落在最近一页、流式追加不离开最近一页、读历史时不跳到最新、锚点在窗口外时窗口跟随。
- CI：PR #165 的 `Build, test and lint` 与 `Instrumented tests` 均 SUCCESS 后合入。

## 仍未覆盖

- 真机（尤其是低端机）万条会话的发送/编辑/删除/重生成/分支/搜索/导出与滚动位置复测；
- 进程被杀后的恢复、并发写入、真机 PSS 与帧率。
