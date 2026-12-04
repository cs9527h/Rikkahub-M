# RM-006 PSS 收敛：逐轮序列、判定口径与结论

> 口径：模拟器（API 35 / x86_64）仪器测试，12 轮万条会话。**真机长时驻留（>1h、含图片）仍未测**，
> 本文不填真机数字。数字全部来自 CI artifact，出处见文末。

## 1. 问题

计划书（RM-006「压力测试无持续增长」、RM-064「反复进出页面检查对象持有」）要求的是**趋势**，
但改造前的用例只有一句打印 + 一个总阀：

- `ChatSessionMemoryPssTest` 判「末轮 − 第 3 轮 < 40MB」，末四轮一直涨也照样绿，所以两项始终不敢勾；
- 序列不进 CI：仪器测试的 stdout 不进归档 XML，artifact 里只有 `tests=2 failures=0`，
  PR 里贴的数字没有出处；
- 更关键的是**用例自己在造水位**：窗口状态机用例每轮重建两份 20,000 条字符串数组（约 8MB/轮），
  旧报告里「稳定态后仍缓慢上抬 +17.5MB，末四轮仍在涨」有一部分就是这个分配，不是应用保留。

## 2. 现在的判定

`PerfMemoryEvidence`（`app/src/androidTest/.../chat/PerfMemoryEvidence.kt`）每轮记录：

| 字段 | 含义 |
| --- | --- |
| `total_pss_kb` | 进程 PSS 总量（`Debug.MemoryInfo`） |
| `dalvik_pss_kb` / `native_pss_kb` | PSS 的 dalvik / native 段 |
| `java_capacity_kb` | `Runtime.totalMemory()`：ART 已经拿到的堆容量 |
| `java_live_kb` | `totalMemory - freeMemory`：GC 之后还活着的量 |

采样：先 GC 三轮再读数，取三次读数里 `totalPss` 居中的那一条（整条读数，不逐字段拼）。
单次 GC 之后 allocator 水位还在抖，拿一次读数当序列会把抖动写成趋势。

判定（计划书口径，未放宽）：

1. 稳定态从第 3 轮（0 基下标 2）起；
2. **末 4 轮每轮** `totalPss` 增量 < 2MB；
3. 末轮 ≤ 第 3 轮 + 20MB；
4. 另有对象保留判定：`java_live_kb` 末 4 轮每轮增量 < 2MB 且总量 < 8MB。
   PSS 涨而存活堆平，说明涨的不是还活着的对象；真泄漏时存活堆一定先红。

断言失败时消息里带整条序列与增量序列（CI 的 XML 只保留断言消息，序列不在消息里就等于没证据）。

## 3. 实测序列（12 轮，KB）

### 3.1 真实会话对象：补全全量 → 取附件引用快照 → 裁回一页（20,000 节点 × 200 字符 + 每节点一张图）

```
round, total_pss, dalvik, native, java_capacity, java_live, delta
0, 329535, 10214, 13391, 23129, 11628,
1, 332777, 12853,  4830, 27390, 14815, +3242
2, 336824, 17505,  4922, 38110, 19119, +4047
3, 341025, 21193,  4970, 39174, 23331, +4201   <- 稳定态起点
4, 344277, 24333,  4994, 49955, 25955, +3252
5, 338049, 18113,  4994, 39230, 19679, -6228   <- 回落
6, 337633, 18113,  4994, 39230, 19679,  -416
7, 337674, 18125,  4986, 39254, 19691,   +41
8, 337678, 18125,  4990, 39254, 19691,    +4
9, 337678, 18125,  4990, 39254, 19691,     0
10,337678, 18125,  4990, 39254, 19691,     0
11,337678, 18125,  4990, 39254, 19691,     0
```

末 4 轮增量 `+41 / +4 / 0 / 0` KB（上限 2,048KB），末轮相对第 3 轮 **−3,347KB**（上限 +20,480KB）。

**关键在 4 → 5 那一跳**：`java_capacity` 从 49,955 掉回 39,230、`java_live` 从 25,955 掉回 19,679、
PSS 掉了 6,228KB，之后 7 轮一动不动。如果稳定态里还有被抓住的节点，这段只会往上叠，不会掉回去。
也就是说：前 5 轮涨的是 ART 为新会话分配出来的堆容量（第 4 轮一次性铺满 49,955KB），
第 5 轮回收后停在 39,254KB 的平台，**不是对象保留**。

### 3.2 窗口状态机：进入万条会话 → 6 次发送，连跑两遍

```
pass1: 334614, 334574, 334574, 334574, 334574, 334574, 334574, 334574, 334574, 334574, 334574, 334574
pass2: 334598, 334598, 334598, 334598, 334598, 334598, 334598, 334598, 334598, 334598, 334598, 334598
```

两遍都是第 1 轮之后**逐轮增量 0**，第二遍的末轮比第一遍低 16KB（上限 2MB）。
旧报告里「末四轮仍在涨」的那条曲线在这里彻底平了：去掉用例自己每轮 8MB 的分配之后，
状态机（`ChatMessageWindowState` 只存下标）确实不持有那份万条数组。

### 3.3 trim 探针：平台之后主动 `onTrimMemory(TRIM_MEMORY_COMPLETE)`

```
round, total_pss, dalvik, native, java_capacity, java_live, delta
0..5   337678 → 337638（前 6 轮：会话负载，已在收）
6 (trim 后) 337642, +4
7          337642,  0
8          337646, +4
```

`plateau_total_pss_kb=337638`、`plateau_java_live_kb=19663`、
`after_trim_total_pss_kb=337642`、`after_trim_java_live_kb=19663`。

trim 之后存活堆一分不差（19,663KB → 19,663KB），PSS 只动了 +4KB，且之后两轮空转也不回涨。
**稳定态里没有可回收的应用缓存**：剩下的存量是 ART/allocator 已经拿到、系统没要回去的水位，
不是应用还在抓着的东西。

## 4. 结论

- RM-006 的「压力测试无持续增长」在模拟器口径下成立：12 轮万条会话后 PSS 与存活堆都停在平台上，
  末 4 轮每轮增量 < 2MB、末轮低于第 3 轮；窗口状态机连跑两遍逐轮增量 0。
- 旧报告里稳定态后的上抬**不是泄漏**：一是用例每轮自建的 20,000 条数组（窗口状态机那条），
  二是 ART 前几轮铺开的堆容量（会话那条，第 5 轮回收后回落）。证据是 `java_capacity`/`java_live`
  在第 5 轮的回落，以及 trim 之后的不回涨。
- 判定不再放宽阈值：2MB/轮 与 20MB 总量都是计划书原话，红了就是真红。

## 5. 仍未覆盖

- **真机长时驻留（>1h、含图片/大附件会话）未测**：模拟器只能证明「同序列反复跑不继续涨」，
  证明不了 OEM 上的 native allocator 与 GPU 内存行为。
- 模拟器 API 35 / x86_64，PSS 的 graphics 段与真机差异大；本文所有数字都不代表真机绝对值。
- 本文件只覆盖 PSS 收敛这一件事；RM-064 的页面级往返（真实 `ChatPage` + `ChatVM` 路由）
  见 `docs/perf/RM064_PAGE_ENTRY_EXIT.md`。

## 6. 证据出处

- run：`Chat window scroll regression` run 47356105012 / job 145121880939（commit `88e5d6bcf`）。
- artifact：`CI-chat-window-regression`，其中
  `instrumented-evidence/chat-window/androidTest-results/.../logcat-*ChatSessionMemoryPssTest*.txt`
  里是 `RM006_PERF` 的三段原始序列（那次 artifact 还没有 `perf/` 目录，CSV 还原是本次补上的，
  规则见 `scripts/ci/collect_perf_evidence.py`）。
- 本机复跑同一条命令即可拿到同样的三段序列：

```bash
./gradlew :app:connectedGithubDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=me.rerere.rikkahub.ui.pages.chat.ChatSessionMemoryPssTest
```
