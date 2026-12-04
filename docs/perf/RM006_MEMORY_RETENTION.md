# RM-006 内存占用收敛：会话节点所有权审计

> 口径：源码所有权审计 + JVM 所有权断言 + 模拟器 PSS 采样。
> **真机长时驻留（>1h、含图片会话）尚未测量**，本文不填真机数字。

## 1. 原证据（改动前，模拟器）

`ChatSessionMemoryPssTest.repeatedLongConversationCyclesDoNotGrowPss`，12 轮万条会话 × 6 次发送，
`totalPss` 序列（KB）：

```
317171, 316804, 316804, 327141, 331113, 326997, 327125, 324318, 327934, 332590, 333266, 334762
```

第 3 轮 316804 → 末轮 334762，**+17.5MB**，末四轮仍在缓慢上抬 → 趋势未收敛，故没有勾选。

## 2. 上抬来源定位

该用例只驱动 `ChatMessageWindowState`（纯状态机，不碰会话对象），所以它只能证明「窗口状态机不泄漏」，
证明不了会话内存。按所有权逐层排查 12 轮万条会话的真实路径
（`ChatService` → `ConversationSessionManager` → `ConversationSession`）：

| 持有者 | 是否跟着裁剪释放 | 结论 |
| --- | --- | --- |
| `ConversationSession._state.value.messageNodes` | 是（裁成最近一页） | 正常 |
| `ConversationSession.lastWritten`（写入基线） | 是（换成同一份窗口） | 正常 |
| `ConversationSessionManager.sessions` | 是（空闲 5s 后 `removeIfIdle` → `cleanup()`） | 正常 |
| `SessionAttachmentReferenceCache.nodes` | **否** | **真实保留点** |
| `DraftAttachmentReferenceSources.providers` | 是（VM 清理时 `clear`） | 正常 |
| Coil 内存缓存 | 上限为可用堆 15% | 正常 |

### 保留点 1：附件引用缓存用节点对象做键

`SessionAttachmentReferenceCache` 是 `IdentityHashMap<MessageNode, AttachmentUrlReferences>`，
键就是会话节点本身。`ChatService` 每次会话更新都会取一次 `attachmentReferenceSnapshot()`，
于是**整份历史的节点对象被缓存收成键**；裁剪只换掉了 `_state` 和 `lastWritten`，
缓存要等到「下一次快照」才重建。裁剪后如果页面离开、没有后续更新，那 9,880 个节点
（连同 `UIMessage`、`UIMessagePart`、图片 URI）就一直挂在缓存里 —— 等于这次裁剪没释放内存。
这是「LazyColumn 已经回收、对象仍被引用」的那一类。

修法：裁剪与回收会话时一起丢掉缓存的节点键（`forgetAll()`）。窗口内节点的引用按需重算，
成本是 O(窗口大小)，被释放的是整份历史。

### 保留点 2：失败/取消的一轮不裁剪

`ChatService.onSessionGenerationFinished` 只在 `cause == null`（成功）时调用
`trimHistoryToRecent()`。失败或用户停止后，会话仍然停在万条全量上；页面离开后这份全量
本来没有任何理由继续常驻，却要等下一次成功生成才会被裁掉。

修法：失败/取消同样走裁剪。`trimHistoryToRecent()` 自带前置条件（有页面引用、还在生成、
有排队消息、有未落库修改时一律拒绝），所以这一改动只影响「确实空闲且已落库」的状态。

## 3. 所有权断言（确定性，不依赖 GC 时机）

`ConversationSessionTest` 新增：

- `trimming releases the nodes the attachment reference cache is keyed on`：
  10,000 条带图片的会话，取快照后缓存持有 10,000 个节点键；裁剪后 `retainedNodeCount == 120`
  且 `retainedAttachmentCacheCount == 0`（旧实现停在 10,000）；再次取快照只重建 120 个键，
  且窗口外节点的附件 URL 仍在 `protectedUrls` 里（后台清理不能误删老附件）。
- `evicting a session also releases the nodes its attachment cache still holds`：
  `cleanup()` 之后缓存节点数归零。

`ChatSessionMemoryPssTest.trimmedSessionsReleaseTheirNodesAcrossRounds`（模拟器）：
每轮真实构造 `ConversationSession`（20,000 条 × 200 字符 + 每节点一张图片）→ 补齐全量 →
取快照 → 裁剪，逐轮断言状态节点数与缓存节点数都落到 120 / 0，并输出
`totalPss / dalvikPss / nativePss` 三条序列。

## 4. 改动后数据

CI 复跑（PR #612，已 squash 合并为 `db737d26a`）：

| 用例 | 结尾 | 结论 |
| --- | --- | --- |
| `ChatSessionMemoryPssTest.trimmedSessionsReleaseTheirNodesAcrossRounds`（模拟器） | 通过 | 12 轮真实 `ConversationSession`（20,000 条 × 200 字符 + 每节点一张图片），**每轮**断言状态节点数 = 120、附件引用缓存节点数 = 0，且 `totalPss` 第 3 轮 → 末轮增量 < 40MB |
| `ChatSessionMemoryPssTest.repeatedLongConversationCyclesDoNotGrowPss`（模拟器，原场景） | 通过 | 原 40MB 上限仍然成立 |
| `ConversationSessionTest` 两个新用例（JVM） | 通过 | 所有权计数 10,000 → 120 / 0（旧实现停在 10,000） |

- 证据位置：`Chat window scroll regression` run [47277430638](https://github.com/cs9527h/Rikkahub-M/actions/runs/47277430638)
  的 artifact `CI-chat-window-regression`，其中
  `androidTest-results/me.rerere.rikkahub.ui.pages.chat.ChatSessionMemoryPssTest/TEST-*.xml` 为
  `tests=2 failures=0`。
- **逐轮 KB 序列没有写进本文**：仪器测试的 stdout 不进入 CI 归档的 XML，workflow 也没归档 logcat，
  抄一个没有出处的数字等于造假。要拿序列，在有模拟器/真机的机器上跑同一条命令：

```bash
./gradlew :app:connectedGithubDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=me.rerere.rikkahub.ui.pages.chat.ChatSessionMemoryPssTest
```

  日志里 `RM-006 PSS samples (KB)` 与 `RM-006 session PSS samples (KB)` 两行即前后对照用的序列。

- 能够确定成立的部分：所有权层面不再有「裁剪后仍被引用」的节点（两个探测计数裁剪后同时归零），
  原 40MB 上限在新旧两条用例上都通过。**真机长时驻留仍未测。**

## 5. 仍未覆盖

- 真机长时驻留（含图片、含大附件）未测。
- 原有 `repeatedLongConversationCyclesDoNotGrowPss` 的漂移主要来自用例每轮自建的两份 20,000 条
  字符串数组（测试侧分配，不是应用保留），它保留在原位只做「不回归」粗线；
  应用侧结论以新的会话用例与 JVM 所有权断言为准。

## 6. 逐轮序列（后续补上）

本文第 4 节当时写的是「逐轮 KB 序列没有写进本文」。现在有了机器证据：
`docs/perf/RM006_PSS_CONVERGENCE.md` 记录了 12 轮的 `totalPss / dalvikPss / nativePss /
Java 堆容量与存活量` 与逐轮增量，并给出收敛判定（末 4 轮每轮增量 < 2MB、末轮 ≤ 第 3 轮 + 20MB）
与 trim 探针结果。结论摘要：稳定态后不再增长，第 4 → 5 轮的回落说明前几轮的上抬是 ART 堆容量
铺开而不是对象保留；本文第 5 节提到的「测试侧 20,000 条数组」已从用例里去掉。
