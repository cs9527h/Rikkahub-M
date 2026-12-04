# RM-059 图像视频生成：进度 / 取消 / 保存失败三态（2026-12-04）

分支：`fix/rm059-064`，基线 `origin/master`（`b5aecd25f`）。
前置：master 已合入 #402/#420「空结果不再保存为成功产物」，本分支不复述那部分，只补三态缺口。

本文只写**实际改了什么、为什么改、跑了什么**；没有跑到的部分在第 5 节明确列出。

---

## 1. 起始状态（读代码确认，不是假设）

链路骨架在 master 上是真实的：`MediaCreationService` 每条记录一个应用级协程，上传 → 提交 → 轮询 → 下载 → 落盘，
状态写库，`cancel()` 用 `cancelAndJoin` 停协程，`writeMediaResultFile` 先写 `.part` 再 rename，空结果按失败处理。

对照 RM-059 的三条要求，真实缺口是：

| 要求 | 现状 | 缺口 |
| --- | --- | --- |
| 进度对外可见 | 只有状态枚举（QUEUED/RUNNING/DOWNLOADING）与界面本地计时 | 厂商任务里的 `progress` 字段从未被读出来；下载阶段没有字节进度；用户只能看到「生成中 + 已等 3:20」 |
| 取消不落半成品 | 取消会把记录改成 `CANCELLED`，`.part` 由 `finally` 删除 | 一次下载多个产出时，前几个已经 rename 成功，取消/失败后这些文件留在记录目录里，记录本身却没有任何 outputs —— 磁盘上的孤儿文件 |
| 取消不弹错误 | `CancellationException` 直接重抛，不写 error | 取消没有清掉上一次失败留下的 `error/failureKind`（重试过再取消时会看到旧错误文案） |
| 保存失败分类 | 统一 `SAVE_FAILED` 一种分类、一句「保存结果失败」 | 磁盘满、没有权限、其他 I/O 的处理方式完全不同，用户看不出该清空间还是该改权限 |

## 2. 改动

### 2.1 真实进度（`service/MediaTaskProgress.kt` 新增）

- `MediaTaskProgress(stage, percent, detail)`：阶段复用 `MediaCreationStatus`，`percent` 只接受 0..100，构造期 `require`。
- `MediaTaskProgressTracker`：`StateFlow<Map<Uuid, MediaTaskProgress>>`，`report/clear/clearAll`；只存高频可丢的瞬时值，记录本身仍以数据库为准。
- `progressPercentFromMetadata()`：从厂商任务 metadata 读 `progress/percent/percentage/progress_percent/progressPercent`，
  也支持嵌一层 `data`；`0..1` 按比例（0.42 → 42），其余按百分数，四舍五入并夹在 0..100；认不出的值返回 **null**，不拿 0 顶替。
- `downloadPercent(index, count, fraction)`：多产出整批进度，下载完成最多 99，100 只留给「记录已 SUCCEEDED」。
- `MediaCreationService`：
  - `val progress: StateFlow<Map<Uuid, MediaTaskProgress>>`；
  - `submit/retry` 起点报 `PREPARING`，`create()` 报 `PREPARING → RUNNING`，每次轮询用厂商百分比报 `QUEUED/RUNNING`，
    下载阶段按已读字节报 `DOWNLOADING`（`detail = "2/3"`），`run()` 的 `finally` 清理；
  - `downloadOnce` 按 `Content-Length` 每变化 1% 回调一次，避免逐块刷 StateFlow。
- 界面 `MediaCreationRecordItem.RecordProgress(record, progress)`：显示「阶段 + 百分比 + 已等时间」，有百分比时加一条
  `LinearProgressIndicator`；拿不到百分比时只显示阶段，不编数字。

### 2.2 取消（`MediaCreationService.cancel` + `MediaOutputArtifacts`）

- 新增 `service/MediaOutputArtifacts.kt`：一条记录的输出目录 + `Mutex`。写入批次走 `transaction { }`，
  删除走 `discard()`，两者同一把锁 —— 避免「保存刚 rename 成功、取消同时清目录、文件又被留下」的时序。
  `deleteMediaOutputs()` 只删 `out_` 前缀（含 `.part`），输入素材 `in_*` 不受影响。
- `downloadOutputs` 的整批写入放进 `transaction`，批次开始先清上一次残留。
- `cancel()`：停协程 → 写 `CANCELLED`（同时清 `error`/`failureKind`，用户取消不是失败）→ 清进度 → 若确实是取消状态则 `discardOutputs()`。
- `run()` 的失败路径同样回滚未提交的输出：任何一批没写完整的结果都不会留在磁盘上。
- 取消后仍保留 `taskId`，`canRetry` 为真，可以「重试」接着查已有任务（沿用原有语义，未改）。

### 2.3 保存失败分类（`MediaFailure.kt` + `MediaFailureKind`）

- `MediaFailureKind` 新增三个值：`STORAGE_FULL(true)`、`PERMISSION_DENIED(false)`、`IO_ERROR(true)`；
  旧值 `SAVE_FAILED` 保留给「rename 失败」这类没有更细原因的情况。
- `MediaFailurePolicy.classifySaveFailure(error, message, emptyMessage)`：
  - `message == emptyMessage` → `EMPTY_RESULT`（厂商问题，优先于任何本地原因）；
  - 逐层看异常因果链的 message（最多 8 层）：`No space left/ENOSPC/disk full/not enough space/storage full` → `STORAGE_FULL`，
    `Permission denied/EACCES/EPERM/Operation not permitted/Read-only file system/access denied` → `PERMISSION_DENIED`；
  - 其余 `IOException` → `IO_ERROR`，其它 → `SAVE_FAILED`。
  Android 的 errno 会被包成 `IOException` 甚至 `IllegalStateException`，只看最外层类型分不出来，所以看因果链。
- `MediaCreationService.writeResultFile` 不再只捕 `IllegalStateException`：除 `CancellationException` 外的失败都收敛成
  `MediaFailureException(kind, 分类文案)`，记录里的 `error` 因此是「空间不足 / 没有权限 / I/O 错误 / 一般保存失败」里对应的一条。
- 新增字符串（`values`/`values-zh`）：`media_creation_error_save_no_space`、`..._save_permission`、`..._save_io`。

## 3. JVM 用例（真实临时目录 + 真实协程）

| 文件 | 例数 | 覆盖 |
| --- | --- | --- |
| `app/src/test/.../service/MediaOutputArtifactsTest.kt` | 4 | **取消中途**（写入挂起时取消 → 无 target、无 `.part`、目录空）；**保存抛 IO**（前一个产出已 rename，失败后整批回滚，分类为 `STORAGE_FULL`）；**取消与保存并发**（`discard` 必须等写入事务结束，之后目录为空）；**失败后重试**（首次 I/O 失败回滚，重试整批写成功、无 `.part`、`in_*` 输入保留） |
| `app/src/test/.../service/MediaTaskProgressTest.kt` | 6 | 比例/百分数归一、钳制、嵌套 metadata、认不出的值返回 null；任务自带进度；多产出下载百分比与 99 上限；tracker 只清目标记录；越界百分比被 `require` 拒绝 |
| `app/src/test/.../service/MediaCreationServicePolicyTest.kt` | +1（改 1） | 原 `classifySaveFailure` 用例改为新签名；新增「磁盘满 / 权限 / IO / 其它」分类，含**被包裹两层因果链**的 ENOSPC 与 SecurityException |

刻意没有做的：没有放宽既有断言，没有 `@Ignore`，没有把任何分类断言改成「非空即可」。

## 4. 验证

- 本机是 proot Ubuntu，无 Android SDK / 无 Gradle 缓存：**Kotlin 编译与单测只能由 PR CI 判定**。
- 本地可跑的 `python3 -m pytest scripts -q` 与本改动无关（未改 `scripts/`）。
- CI 结果不写进本文：以 PR 的 `CI build` 三个 job（Build/test/lint、Instrumented、preflight）实际状态为准。

## 5. 未覆盖边界（明确未验证）

1. **真实供应商**：所有轮询/进度字段来自代码与 JSON fixture，没有任何真实厂商 Key 参与的端到端生成；
   真实 API 是否返回 `progress`、字段名是否在 `PROGRESS_KEYS` 里，只有上线后能看到。拿不到时不显示百分比（不编数字）。
2. **磁盘满真实触发**：`STORAGE_FULL` 由异常链里的 ENOSPC 文案判定，本机没有把 filesystem 写满去触发真实 ENOSPC；
   权限分支同理（未用真实 `chmod 000` 目录走一遍 Android 侧写入）。
3. **真机 / 模拟器界面**：进度条、百分比文案、取消后的卡片状态只做到编译与逻辑层，没有在设备上点过。
4. **取消的数据库级竞态**：`cancel` 与 `retry/resumePending` 的串行化由既有 `MediaCreationTransitions` 保证，
   本轮没有新增设备侧并发用例（该路径依赖 Room）。
5. **进程重启**：进度快照是内存态，重启后清空（状态仍在库中）；没有做「重启后从任务元数据恢复百分比」。
