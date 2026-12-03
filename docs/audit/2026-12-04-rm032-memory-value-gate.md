# RM-032 自动记忆提取：价值判定与噪声抑制

日期：2026-12-04
分支：`feat/rm032-auto-extraction`（rebase 到 `origin/master` `5037cdbb1`）
范围：`app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryValueGate.kt`、
`data/ai/tools/MemoryTools.kt`、`data/ai/MemoryConsolidator.kt`、
`data/ai/memory/HistoryMemoryExtraction.kt` 及对应 JVM 用例
结论级别：**JVM 单测通过；真实模型产出的提取质量未验证（无可用 API Key）**

## 1. 问题与根因

计划书里 RM-032 的缺口是「保留有价值信息」的判定。审计代码后确认，问题不在「有没有自动提取」，
而在**自动提取写库时没有人判定这句话值不值得记**：

- 自动路径两条，都会把模型给的一句话直接写进记忆库：
  - 会话结束后的后台整理：`ChatService` → `MemoryConsolidationScheduler.onTurnFinished`
    → `MemoryConsolidator.runAgent`（带 `memory_write` / `memory_append` 工具）；
  - 历史整理任务：`HistoryMemoryWorker.run` → `HistoryMemoryManager.run`
    → `parseHistoryCandidates` 产出候选，再按 `MemoryTriageEngine` 的建议落库。
- 判定侧只有零散的实现：`parseHistoryCandidates` 里几个长度/证据/类目检查，
  `MemoryTriageEngine.hasLongTermValue` 只管「长度 + 是否问号结尾」。
- 后果：`帮我查一下明天的天气`、`谢谢`、`这个配置怎么改`这类句子只要模型交上来就会被写入，
  之后每一轮召回都可能把它们带进上下文，用户还得手动删。
- 两条路径各写一套判断，也解释了为什么「改了历史提取的判定」不会影响后台整理。

## 2. 设计

### 2.1 纯函数判定

`MemoryValueGate`（`data/ai/memory/MemoryValueGate.kt`）只做一件事：给定一条候选事实，
返回「保留 / 丢弃 + 原因码 + 归一化正文 + 事实键」。不联网、不读数据库、不依赖 Android，
所以同一输入永远同一结果，可以直接被 JVM 用例覆盖。

判定顺序（命中即返回）：

| 顺序 | 规则 | 原因码 |
| --- | --- | --- |
| 1 | 去空白后为空 | `EMPTY` |
| 2 | 整句都是寒暄/确认词（`谢谢`、`收到，明白了`、`ok, thanks`） | `FILLER_ONLY` |
| 3 | 问句：句末问号 / 句末「吗」「呢」/ 含疑问词（`是多少`、`怎么`、`哪些`…） | `QUESTION_ONLY` |
| 4 | 归一化后不足 8 字或超过 600 字 | `TOO_SHORT` |
| 5 | 调用方给了来源证据但不足 4 字 | `NO_EVIDENCE` |
| 6 | 与记忆写入工具同一层守卫判定为证件号/卡号 | `SECRET` |
| 7 | 有效字母数字不足 6 个 | `TOO_SHORT` |
| 8 | 以「帮我/给我+动词/麻烦帮…」开头，或含「角色扮演/小说里/写一段」等 | `TRANSIENT_TASK` / `FICTIONAL` |
| 9 | 整句被引号包住 | `FICTIONAL` |
| 10 | 事实键已在已有记忆里 | `DUPLICATE` |

事实键沿用历史提取已有的 `factKey()`（NFKC + 小写 + 去句末标点 + SHA-256），
所以「我不吃香菜，点外卖时要注意」和「我不吃香菜,点外卖时要注意。」判为同一条。
返回的正文会去掉句末标点，避免同一句话在记忆库里出现两种写法。

批量入口 `judgeAll` 在判定时把「本次已保留的键」并入去重集合，所以同一批候选里的
近似重复也只会留下第一条；`droppedByReason` 给出各原因计数，方便统计「为什么这条没被记」。

### 2.2 接到真实写入路径（不是开关）

- `buildMemoryTools(..., valueGate)` 新增可选参数，**只有后台整理**传 `MemoryValueGate`：
  - `memory_append`：先判这一行（去掉 `- [stated] ` 前缀和 `<!-- history-source ... -->` 注释），
    丢弃时返回 `{"status":"skipped","message":...,}`，不写文件、不报告 `path`；
    判定用的已存键来自目标文件正文里已有的 `- [stated] ...` 行。
  - `memory_write`：`if_version="new"` 时判整份正文（跳过 frontmatter、标题行、来源注释），
    只有「有内容但全部被丢弃」才拒绝建文件；有一句真事实就照常写，
    避免把模型带结构的多行内容误判成噪声。
  - 已有正文的文件不做整体复核，`memory_str_replace` 不拦：那两个动作是模型在合并/纠正旧记忆，
    不是新提取的说法。
- 聊天里用户明确要求写记忆的路径**不传** gate，保持「用户让写就写」；
  用例 `chat path keeps writing whatever the user asked for` 锁住这一点。
- `parseHistoryCandidates` 对每条候选过同一个 `MemoryValueGate.judge`，
  来源字段（`conversationId` / `messageId` / `sourceTime` / `jobId` / `evidence`）原样保留。

### 2.3 去重与来源

- 去重：事实键 + 批内去重（`judgeAll`）+ 追加时与文件已有 `- [stated]` 行比对（工具层）。
- 来源：历史提取沿用既有的 `<!-- history-source 会话 消息 时间 任务 -->` 注释与候选字段；
  后台整理走工具写入，来源信息来自整理输入里的会话内容，本次没有新增字段。

## 3. 验证

### 3.1 命令

```bash
RM_ONLINE=1 /root/workspace/rm-build.sh /root/workspace/wt-mem \
  :app:testGithubDebugUnitTest --tests '*Memory*' -x :web:buildWebUi
```

（本机是 aarch64，Android SDK 的 `aapt2` 是 x86_64，通过
`~/.gradle/gradle.properties` 的 `android.aapt2FromMavenOverride=/root/aapt2-qemu/aapt2`
交给 `qemu-x86_64-static` 执行；这是本机环境配置，不在仓库里。）

### 3.2 结果

- `*Memory*`：**236 个用例，0 失败，25 个测试类**（本机 aarch64 + qemu aapt2，单次约 20 秒）。
  其中本次新增：
  - `MemoryValueGateTest` 13 例：保留真实事实、问句/寒暄/临时任务/虚构/凭据/过短被丢弃、
    标点与全半角不同的重复、批内去重与顺序、记忆行与整份正文判定、判定稳定性、已存键收集；
  - `HistoryMemoryExtractionNoiseTest` 3 例：噪声在成为候选前被丢弃、来源字段完整、
    只有噪声的一段不产出候选、证据不来自原文时仍被拒绝；
  - `MemoryValueGateToolTest` 7 例：后台整理拒绝寒暄/重复追加、拒绝整份噪声新建、
    仍写入真实事实与含一句真事实的文件、聊天路径不受影响、读/列工具不变。
- 全量 `:app:testGithubDebugUnitTest`（不加 `--tests` 过滤）：**236 个测试类 / 1516 个用例 / 0 失败**。

## 4. 未覆盖 / 边界

- **真实模型产出未验证**：本机没有可用 API Key，全部用例都是给定输入下的判定行为，
  不代表真实模型「愿意给出好事实」的比例，也不代表提取召回率。
- 判定只做字面规则，不理解语义：一句带疑问词但其实是陈述的句子（如「我知道他什么时候回来」）
  会被判成问句丢弃；这类误丢只会让记忆变少，不会写错，但确实存在。
- 整理 agent 一次性写进已有文件的**新事实行**不逐行复核（只复核追加与新建），
  因为整文件覆盖有乐观锁保护，逐行拦截会打断模型合并旧条目的动作。
- 英文事实的寒暄/任务词表覆盖弱于中文：`thanks`、`got it` 有收录，长尾表达没有。
- 未做真机/模拟器端到端验证（`MemoryConsolidationEndToEndTest` 是 instrumented 用例，
  本机只保证编译）。
