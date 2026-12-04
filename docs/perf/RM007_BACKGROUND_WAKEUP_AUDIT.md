# RM-007 后台轮询 / 唤醒审计

> 口径：源码静态核查 + JVM 行为用例。**真机耗电（mAh / 同场景前后对照）尚未测量**，
> 本文不填造耗电数字；模拟器与 JVM 结论只作为唤醒路径是否收敛的证据。

## 结论

代码库内**没有** `PeriodicWorkRequest`、没有 `Flow.interval` 周期扫描；后台任务全部是
事件驱动或一次性（OneTime）工作请求。空闲态下不应有周期性唤醒。

## 逐项核查

| 组件 | 触发方式 | 类型 / 边界 | 是否周期唤醒 |
| --- | --- | --- | --- |
| `MemoryConsolidationScheduler` | 回合结束（空闲 2min 或攒满 6 轮）、离开对话、应用切后台、启动恢复、手动整理 | 每记忆库一把互斥锁；定时器可被顶掉/取消；失败不自动重试 | 否。无回合结束不注册定时器（见 JVM 用例 `idle scheduler wakes up for no consolidation without a finished turn`） |
| `MateAutoBackupWorker` | 应用 ON_START/ON_STOP 生命周期、备份页手动触发 | `OneTimeWorkRequest` + `ExistingWorkPolicy.KEEP`，联网约束，指数退避 15min；`AutoBackupPolicy.isDue` 按间隔节流，未到期跳过 | 否。不是周期任务 |
| `HistoryMemoryWorker` | 记忆提取任务入队（`HistoryMemoryManager`） | 每作用域一次性唯一工作，联网约束，线性退避 15s；`isActive` 复核存活状态 | 否 |
| `McpSessionRegistry` | 传输层 onClose/onError 触发重连；设置页手动 `syncAll` | 单 session 单重连任务；最多 5 次，指数退避封顶 30s；配置失效即关闭 | 否。无心跳轮询 |
| `MediaCreationService` | 仅在存在进行中的生成任务时轮询进度 | 任务结束/取消即退出循环 | 否。空闲无循环 |
| 工作区 SSH 连接池 | 已由 #452 移除空闲定时唤醒 | 事件驱动 | 否 |

## 行为证据

- `MemoryConsolidationSchedulerTest.idle scheduler wakes up for no consolidation without a finished turn`：
  构造调度器后不结束任何回合，推进 10 分钟（超过多个空闲周期），整理调用为 0；
  切后台、离开对话在无待整理内容时也不触发。
- 调度器定时器只在 `onTurnFinished` 且助手开自动整理后 `restartTimer`；任务结束/被顶掉时
  `invokeOnCompletion` 释放保活句柄。

## 未完成 / 阻塞

- 真机同场景前后台耗电对照（mAh、wakelock 持有时长）未采集；需要真机或能耗基准。
- MCP 断线重连在弱网下的唤醒频次，需长连真机观测。

## 本轮削减（2026-12-04，RM-007 收口）

前一节核查的是**服务层**周期性任务（结论：没有 `PeriodicWorkRequest`、没有轮询扫描）。
这一轮把范围补到**UI 层**：Compose 的 Composition 在应用切到后台后不会销毁，
挂在它上面的计时器与 Flow 订阅照样会唤醒主线程。逐项审计结果如下。

### 改动前（应用不可见时的唤醒源）

| 源 | 触发方式 | 后台唤醒量（8 小时） |
| --- | --- | --- |
| `ChatDrawer` 的「停用更新检查」倒计时 | `LaunchedEffect { while (true) { delay(minOf(remaining, 1h)) } }` | 8 次/8h（每小时一次，只为重算一个纯 UI 标志） |
| `AttachmentChips` 的文件库 Flow | `filesManager.observe().collectAsState` | 无固定周期：文件表每次变化就唤醒 + 重组 |
| `FilesPicker` 的工作区列表 Flow | `workspaceRepository.listFlow().collectAsState` | 同上：工作区表变化即唤醒 + 重组 |
| 消息/工具耗时 ticker | `runTickerWhileVisible`（#413 已改为可见才跑） | 0（保持） |
| 后台任务日志 tail | `collectBackgroundTaskLog(visible = ...)` | 0（保持） |
| 媒体生成进度 | `collectAsStateWithLifecycle(minActiveState = RESUMED)` | 0（保持） |
| 网格渐变背景 | `MeshGradientBackground`（RM-008：#134 已修） | 0（保持） |
| WorkManager | 只有 `OneTimeWorkRequest`（`MateAutoBackupWorker`、`HistoryMemoryWorker`） | 0 |
| 前台服务 | 仅生成/媒体/工作区任务进行中；Live Update 通知已有 1s 上限节流 | 有任务时才存在 |

### 改动后

| 源 | 改法 | 后台唤醒量 |
| --- | --- | --- |
| `ChatDrawer` 倒计时 | 抽成纯挂起函数 `runUpdateCheckCountdown`，调用方按 `LocalLifecycleOwner` 的 `RESUMED` 起停；回到前台立刻补算 | **0**（可见时上限仍是 1 次/小时） |
| `AttachmentChips` | `collectAsStateWithLifecycle(initialValue = ...)` | **0**（后台不再订阅文件表） |
| `FilesPicker` | 同上，工作区列表按生命周期订阅 | **0** |
| 其余 | 不变 | 0 |

### 行为证据（JVM，虚拟时间）

`UpdateCheckCountdownTest`（3 例）：

- 可见 7 天：每小时最多一次复核，到期翻成可用后立即退出，之后 24 小时内零唤醒；
- 已过期的窗口：不睡、直接给一次可用，10 小时内不产生额外唤醒；
- 后台 7 天：**0 次唤醒**（旧实现 168 次），回到前台立刻补算并给出当前状态。

### 仍未覆盖

- 真机同场景耗电（mAh / wakelock 持有）未采集，本文不填耗电数字；本轮证据是唤醒次数与生命周期行为。
- MCP 弱网重连频次、长时前台服务（>1h 生成）的唤醒密度仍需真机观测。
