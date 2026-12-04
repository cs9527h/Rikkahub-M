# 记忆召回与项目隔离的证据索引（RM-032/033/034/035/038/039）

日期：2026-12-04
范围：`fix(memory)` 两条并行线的合并后落点 —— [#607](https://github.com/cs9527h/Rikkahub-M/pull/607)（RM-032/033/034/035/038 召回精度、拒答与可回退向量补召回）与 [#596](https://github.com/cs9527h/Rikkahub-M/pull/596)（RM-039/RM-041 项目级记忆隔离）。
本文只做证据索引：逐条给出实现文件与行号、用例文件、CI 运行链接、以及**尚未覆盖的边界**。计划书的勾选与状态矩阵由 lead 统一维护，本文不改台账。

行号口径：均为 rebase 到 `origin/master`（2026-12-04 `cee211030` 之后）的两条 PR 分支上的位置；文件内出现少量上下漂移以函数名为准。

---

## RM-032 自动记忆提取的价值判定与噪声抑制

- 实现
  - `app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryValueGate.kt:132` `judge()` 主判定链：空、寒暄、元叙述、问句、长度、密钥、瞬时任务、虚构、与原文冲突、重复。
  - `MemoryValueGate.kt:101` `isMetaCommentary()`：`用户问…/本轮对话…` 这类对话过程描述不算长期事实。
  - `MemoryValueGate.kt:179` `judgeAll()` 批量判定；`:207` `nearDuplicate()` 批内近似重复只留第一条。
  - 丢弃原因码：`MemoryValueGate.kt:20-40` 的 `MemoryDropReason`（召回诊断与统计都读这里）。
- 用例
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/MemoryExtractionHardeningTest.kt`
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/MemoryValueGateTest.kt`（master 既有，本轮未降低断言）
- CI
  - [CI build #607](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279055221)
- 未覆盖边界
  - 判定阈值与词表来自手工构造样例，**没有真实用户对话分布上的误杀率/漏杀率统计**。
  - 「值不值得记」的判定只看单条文本与可选 evidence，没有跨轮上下文比较；模型侧 prompt 变化未纳入回归。

## RM-033 召回精度：属性/答案形状/概念通道与拒答

- 实现
  - `MemoryQueryProperties.kt:47` `MemoryQueryProperties`（属性词表 `terms`、取值形态 `valuePatterns`、形状证据 `evidencePatterns`、`evidenced()`/`missing()`）。
  - `MemoryQueryProperties.kt:154` `MemoryQueryTargets`：查询点名的格式/渠道（PDF、WebDAV…），记忆没提就弃权。
  - `MemoryLexicon.kt:31` `MemoryLexicon`：概念通道（同义、上下位、中英对照）、通用词过滤、答案形状证据。
  - `MemoryRecallEngine.kt:233` `analyze()` 组装 `RecallQuery`（concepts / topicTerms / answerTypes / properties / targets）。
  - `MemoryRecallEngine.kt:403` `evaluate()` 三阶段打分 + 三条弃权规则（套话、仅标题、属性/形状缺失）；`:606` `scoreWeak()` 弱命中兜底同口径。
- 用例
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/MemoryRetrievalPrecisionTest.kt`
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/Rm033IndependentCorpus.kt` + `MemoryRecallIndependentCorpusTest.kt`（独立标注集：100 有答案 + 16 无答案）
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/MemoryRecallFourthHoldoutTest.kt`
- CI
  - [CI build #607](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279055221)
- 未覆盖边界
  - 精度数字只在这套**自建标注集**上成立（Recall@5 89.8%），不是用户真实记忆库上的指标。
  - 概念表是手写的，覆盖的是评测里出现过的领域；跨领域迁移与新同义词不在回归范围。
  - 属性词表刻意不收歧义词（如「多长」），因此「问尺寸但用了口语说法」的查询仍会走纯词面路径。

## RM-034 追加前去重（完全重复与近似重复）

- 实现
  - `MemoryConflictDetector.kt` `findDuplicates()`：规范化后（标点/大小写/子弹符/`[stated]` 前缀）完全相同即拦下。
  - `MemoryValueGate.kt:179` `judgeAll()` 批内近似重复：只差虚词/语序的同一事实不落两份。
- 用例
  - `MemoryExtractionHardeningTest.kt`（`paraphrased duplicates are dropped inside one batch`）
  - `MemoryValueGateTest.kt`（既有去重用例）
- CI
  - [CI build #607](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279055221)
- 未覆盖边界
  - 近似重复是字符二元组 + 数字模板的规则判定，语义改写（换一套说法讲同一件事）仍会存两条，属已知取舍：宁可留重复也不做有损合并。

## RM-035 追加前否定与数字冲突检测

- 实现
  - `MemoryConflictDetector.kt:150` `hasNegation()`：只认「不/没/未/别」紧挨谓词的说法，`不错/不但/差不多` 不算否定。
  - `MemoryConflictDetector.kt:168` `numbers()`：ASCII 数字 + 中文数字（三千五、三月十二号）统一成可比对的值；`:181` `chineseNumberToInt()` 处理口语省略（「三千五」= 3500）。
  - `explicitConflict()`：两边都有数字且不同即报冲突；数字差异会稀释字符相似度，因此两边带数字时相似度门槛放宽到 0.35。
- 用例
  - `MemoryExtractionHardeningTest.kt`（`chinese numerals are extracted for conflict detection`、`chinese numeral changes are detected as conflicts`、`buzhio is not treated as negation`）
- CI
  - [CI build #607](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279055221)
- 未覆盖边界
  - 中文数字解析覆盖到万/亿与口语省略，但「约三千五」「三千五左右」这类模糊量词仍按精确值比较。
  - 否定判定依赖紧邻谓词的模式，长句里跨分句的否定（「不是不能…」）可能漏报。

## RM-038 向量补召回与离线确定性回退

- 实现
  - `EmbeddingProvider.kt`（本轮新增运行时，接口沿用 master）：`MemoryEmbeddingRuntime`（超时 120ms、异常吞掉、连续失败熔断 60s、批量 `embedAll`）、`MemoryVectorCache`（按 `path:version` 有界 LRU，2 048 条）。
  - `LocalDeterministicEmbeddingProvider.kt`：主线的离线兜底实现（词面哈希、`minCosine = 0.42f`），本轮 rebase 保留 master 这一份，未重复定义。
  - `MemoryRecallEngine.kt:327` `fuseVectors()`：向量只做加法——关键词命中加 `KEYWORD_VECTOR_BOOST`，零命中但过阈值的记忆以 `VECTOR_ONLY_SCALE` 补位（stage 6）。
  - `MemoryRecallEngine.kt:377` `vectorCandidateAllowed()`：补召回同样要过主题词/概念/属性/答案形状闸门，防止绕过关键词精度规则。
  - `MemoryRecallInjection.kt:116`：把 `vectorFallback`/`vectorFallbackReason` 透出到召回诊断。
- 用例
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/MemoryEmbeddingFallbackTest.kt`（未配置/超时/异常/熔断四类回退）
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/MemoryVectorRecallTest.kt`
- CI
  - [CI build #607](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279055221)
- 未覆盖边界
  - **默认路径不加向量**：`vectors`/`queryVector` 为 null 时逐字节等同加向量之前，这条由用例锁住；但「装了向量后的收益」只在本地词面哈希向量上量过，**不能当作神经 embedding 的语义召回收益**（仓库里没有真实 embedding 服务，属外部阻塞）。
  - 真机记忆库规模（上万条）下的补召回耗时未测；`VECTOR_SCAN_LIMIT` 之外直接跳过并如实标记回退。
  - 远端 embedding 的超时/熔断行为只有单测覆盖，没有真实网络抖动数据。

## RM-039 项目级记忆隔离

- 实现
  - `app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryScopes.kt:88` `visibleScopes()`：主库（全局/项目/助手）→ 显式共享 → 项目补充 → 会话，按优先级去重；`writeScope()`（:144）给出本轮唯一可写库；`historyFilter()`（:151）决定整理时能吸收哪些会话。
  - `MemoryScopes.kt:58` `UNAVAILABLE_PROJECT_SCOPE`：项目模式但项目缺失时的哨兵作用域，**绝不回退到助手私有库**。
  - `app/src/main/java/me/rerere/rikkahub/data/repository/MemoryRepository.kt:625` `Assistant.memoryId`；`:635` `projectMemoryUnavailable`：召回/工具注册据此跳过。
  - `app/src/main/java/me/rerere/rikkahub/data/ai/MemoryConsolidator.kt:83`（构造注入 `WorkspaceMemoryAccess`）、`:94` 会话视角解析 `memoryId`、`:143` 按作用域筛选待整理会话、`:217` 整理前校验项目仍在（项目删除即不整理、不写）。
  - `app/src/main/java/me/rerere/rikkahub/data/db/dao/MemoryConsolidationDAO.kt`：项目/会话/助手三档更新查询；`ConversationEntity.kt` 新增 `workspace_id` 列 + `migrations/Migration_44_45.kt` + `app/schemas/…/45.json`。
  - `data/ai/tools/ChatToolFactory.kt`、`service/ChatService.kt`：工具与聊天入口统一走同一套作用域，项目删除后会话工具立即失效。
- 用例
  - `app/src/androidTest/java/me/rerere/rikkahub/data/ai/memory/ProjectMemoryIsolationMatrixTest.kt`（召回/写入/整理/删除四类路径 × 关闭记忆、共享、项目缺失等边界）
  - `ProjectMemoryConcurrencyTest.kt`、`ConversationProjectMigrationTest.kt`、`ChatProjectMemoryToolTest.kt`（androidTest）
  - `app/src/test/java/me/rerere/rikkahub/data/ai/memory/ProjectMemoryWriteTest.kt`、`ProjectMemoryIsolationMatrixTest.kt`（JVM）
- CI
  - [CI build #596](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279442367)
- 未覆盖边界
  - 隔离矩阵以**模拟器仪器化用例**为准，真机开关端到端（建项目 → 会话钉项目 → 切助手 → 删项目）仍未人工验收。
  - 备份/恢复与多设备同步下的 `project:<workspaceId>` 库未做跨设备压测；迁移只验证了 44→45 的列回填，历史版本 1..45 的升级由 `FullMigrationMatrixTest` 覆盖但与项目库内容无关。
  - 项目删除与正在进行的模型调用之间只有进程内互斥（`WorkspaceMemoryAccess`），跨进程/崩溃恢复窗口未测。

---

## rebase 冲突处理记录（语义合并，未丢功能）

- `EmbeddingProvider.kt`（add/add）：保留 master 的接口文档与 `minCosine` 默认值 + PR 新增的 `embedAll`；**删掉 rebase 时被重复抄进来的 `LocalDeterministicEmbeddingProvider`**，保留 master 独立文件的实现（否则同类两处声明编不过）。
- `MemoryQueryProperties.kt`（add/add）：master 的 `PASSWORD`/`BIOMETRIC` 属性、`valuePatterns`、`MemoryQueryTargets` 与 PR 的更宽词表、`evidencePatterns`、概念通道全部保留，`evidenced()` 同时看词表、取值形态与形状证据。
- `MemoryRecallEngine.kt`：`targetGapReason`（master）并入 PR 的 `vectorCandidateAllowed` 闸门；`evaluate()` 里 master 的属性约束与 PR 的概念通道并存；弱命中路径同时保留 master 的属性约束与 PR 的主题/形状约束。
- `MemoryConflictDetector.kt`：master 的 `Fact` 结构 + PR 的中文数字/否定函数；`Fact.numbers` 改走中文感知的 `numbers()`，两边带数字时相似度门槛放宽到 0.35。
- `MemoryValueGate.kt`：`judgeBody()` 同时保留 master 的 frontmatter/结构保留与 `filteredBody`、PR 的批内近似去重。
- `docs/*`：计划书与状态矩阵取主线口径后重新 `import`/`matrix` 生成，勾选数与条目一致（RM-039 勾选随本线补齐）。
