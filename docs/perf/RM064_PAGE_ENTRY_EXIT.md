# RM-064 反复进出会话页：对象持有与覆盖矩阵

> 口径：源码所有权审计 + 确定性持有断言（JVM）+ 模拟器器对象/内存序列。
> **真机长时驻留与真实路由往返（Koin + 数据库）仍未测**，本文不填真机数字。

## 1. 结论

页面进出本身没有泄漏：`ChatVM.init` → `ChatService.addConversationReference` →
`ConversationSessionManager.acquire`；`ChatVM.onCleared` → `removeConversationReference` → `release`
（先裁剪再排 5s 空闲检查）→ `removeIfIdle` → `cleanup()`。

真实持有链在**页面的相邻路径**上：`getOrCreate()` 唯一的出口是 `removeIfIdle()`，而它只由
`release()` 之后的空闲检查或生成任务结束触发。于是「只为读一个 StateFlow 建出来的会话」没有任何出口：

| 入口 | 谁在用 | 有出口吗 |
| --- | --- | --- |
| `ChatService.getConversationFlow(id)` | `ChatVM:72`（随后 `init` 会 acquire）、`ChatFloatingWindows:138`、`ConversationRoutes:214/251/399` | Web/浮动窗只读 Flow，**没有** |
| `getInboxFlow` / `getGenerationStartedAtFlow` / `getProcessingStatusFlow` / `getReplyMessageIdFlow` / `getGenerationJobStateFlow` | `ChatFloatingWindows:141-143`、`ConversationRoutes:152/213/250`、`ChatFloatingTracker:105` | 同上，**没有** |

后果不是「一条会话几个字节」，而是两处放大：

- `ConversationSessionManager.sessions` 只增不减，一个 id 一条；
- `observeRuntimeAttachmentReferences` 会对注册表里**所有**会话做 `combine`（`RuntimeAttachmentReferences:303-313`），
  `getConversationJobs()` 同样对所有会话建订阅 —— 注册表越大，每次状态变化的成本越高。

修法：`ConversationSession.schedulePlaceholderIdleCheck()`，插入注册表时排一次空闲检查，
**只回收从未被加载的占位会话**；已经有数据、还有引用、有任务或排队消息时一律不动
（回收一个别人正在显示的会话，会让那个 Flow 永远停在旧对象上）。`acquire()` 仍会 `cancelIdleCheck`，
页面/SSE 打开后的行为与改动前完全一致。

## 2. 断言（确定性，不依赖 GC 时机）

JVM `ConversationSessionManagerTest`：

| 用例 | 断言 |
| --- | --- |
| `flow accessors do not pin placeholder sessions in the registry` | 读 4 个 id 的 Flow → 注册表 4 条 → 前进 5s → 注册表清空（改动前永远停在 4，红） |
| `placeholder reclamation never drops a session that has data or a holder` | 已加载 / 已 acquire 的会话在 5s 后仍在注册表里 |

模拟器 `ConversationSessionPageEntryExitTest`（`@ChatWindowGate`，8 轮）：

| 阶段 | 断言 |
| --- | --- |
| 进入（acquire + initialize 20,000 节点） | `retainedNodeCount == 20,000` |
| 离开（release） | `retainedNodeCount == 120`、`retainedAttachmentCacheCount == 0` |
| 回收（removeIfIdle） | `manager.get(id) == null` |
| 全部轮次结束 | 退出过的会话 `WeakReference` **全部被 GC 回收**（有持有链时这里红） |

## 3. 逐轮内存序列

每次采样（`PerfMemoryEvidence`）记 `totalPss / dalvikPss / nativePss / Java 堆容量与存活量 + 逐轮增量`，
打成 `RM006_PERF` logcat，由 `scripts/ci/collect_perf_evidence.py` 还原成 `perf/page-entry-exit.csv`
随 `CI-chat-window-regression` artifact 归档。8 轮（20,000 节点 × 200 字符 + 每节点一张图），KB：

```
round, total_pss, dalvik, native, java_capacity, java_live, delta
0, 329701, 10196, 13478, 23089, 11608,
1, 334789, 15895,  4746, 29150, 18231, +5088
2, 337213, 17751,  4866, 38110, 19635, +2424
3, 344315, 24363,  4906, 49955, 26083, +7102   <- 稳定态起点
4, 338035, 18091,  4906, 39238, 19683, -6280   <- 回落（堆容量 49955 → 39238）
5, 338035, 18091,  4906, 39238, 19683,     0
6, 338105, 18099,  4918, 39254, 19691,   +70
7, 337693, 18099,  4918, 39254, 19691,  -412
# alive_sessions=0
```

末 4 轮增量 `-6280 / 0 / +70 / -412` KB（上限 2,048KB），末轮低于第 3 轮 6,622KB（上限 +20,480KB）——
和会话内裁剪那条用例同一个形状：前几轮是 ART 铺堆容量，第 4 → 5 轮收回后彻底平台化。

## 3.1 「退出后仍被持有」的判定窗口

`WeakReference` 断言给 3s 的有界窗口（`awaitCollected`），不是放宽：`release()` 排的空闲检查是
`scope.launch` 出去的，`cleanup()` 取消之后，那个已取消的任务还要等调度器跑完才松开最后一个引用
（第一次 CI 就卡在这里：8 个会话里剩 1 个，正是最后一轮那个还在队列里的已取消任务）。
3s 远大于调度器排空所需，又小于 5s 的空闲阈值 —— 真有一条活着的空闲任务/持有链时照样红。

## 4. 覆盖矩阵（RM-064 / RM-006 的持有面）

| 持有面 | 谁负责 | 证据 | 结论 |
| --- | --- | --- | --- |
| 会话节点（`messageNodes`、`UIMessage`、parts） | `ConversationSession.trimHistoryToRecent` | 本文第 2 节；`ChatSessionMemoryPssTest.trimmedSessionsReleaseTheirNodesAcrossRounds` | 裁剪后 120，可回收 |
| 附件引用缓存（`IdentityHashMap` 以节点为键） | `SessionAttachmentReferenceCache.forgetAll` | `retainedAttachmentCacheCount == 0`；`RuntimeAttachmentReferencesTest` | 随裁剪/回收一起放掉 |
| 窗口外历史附件 URL | `offWindowHistoryUrls`（只留字符串） | `ConversationSession.kt:213-236`、`:238-254` | 只存 URL，不留节点 |
| 注册表本身（占位会话） | 本文第 1 节 | 本文第 2 节 | **本 PR 修复** |
| Composition 级持有（`remember` 的会话负载） | `ComposeCompositionLeakTest` | 该用例断言卸载后 payload 可回收 | 已覆盖 |
| Coil 图片内存缓存 | `RouteActivity.kt:215-224`（上限 15% 可用堆）、Coil 3 自注册 `ComponentCallbacks2` trim | `ChatSessionMemoryPssTest.trimmingCachesAfterThePlateauDoesNotKeepGrowing`：trim 后存活堆 19,663KB → 19,663KB 不变、序列不回涨 | 有界缓存，不是无界持有；测试内不组合图片（无 Composition）故不单独断言 Bitmap |
| WebView（markdown / mermaid 预览） | `ui/.../WebView.kt:90-96`：`release()` = `resetState` + `about:blank` + `clearHistory` + `removeAllViews` + `destroy()`，`AndroidView` 的 `onReset`/`onRelease` 都走它 | 源码审计 | 有界；`ui/**` 正被外部 PR 改动，本次不改 |
| Room `InvalidationTracker` 观察者 | 会话 Flow 都在 `viewModelScope` 里 `stateIn`/`collect`，`onCleared` 后取消；没有对会话 Flow 的全局手写 collect（`appScope` 里只有 `noticeEvents.collect` 这一处共享流） | `ChatVM:72-170`、`ChatService.kt:303`、`ChatVM.onCleared` | 随 VM 清理释放 |
| 协程作用域 / Flow 收集器 | 同上 + `ConversationSessionManager.launchWithSession` | `ConversationSessionManagerTest.cancelled scoped operation releases its session reference` | 已覆盖 |

## 5. 仍未覆盖

- 真实 `ChatPage` + `ChatVM` 的**路由往返**（需要 Koin 与真实数据库注入）：本 PR 驱动的是同一个
  `ConversationSessionManager` 的 acquire/release/removeIfIdle，也就是页面进出的真实调用链。
- **Coil 解码后的 Bitmap 回收**：需要真实 Composition + Coil 请求，模拟器用例里没有组合图片，
  只有「trim 后存活堆不变」这一层。真机长时驻留同样未测。
- 浮动窗 / Web 读到的 Flow 在会话被回收后仍停在旧对象上：这是既有行为（回收前它们也读不到未加载的数据），
  本次只把「从未被加载」的占位会话回收掉，有数据的会话生命周期未变。
