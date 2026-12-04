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
