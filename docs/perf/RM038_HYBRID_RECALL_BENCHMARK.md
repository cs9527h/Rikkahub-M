# RM-038 可插拔 EmbeddingProvider 与混合召回对照

日期：2026-12-04
代码：
- 接口：`app/src/main/java/me/rerere/rikkahub/data/ai/memory/EmbeddingProvider.kt`
- 默认离线实现：`app/src/main/java/me/rerere/rikkahub/data/ai/memory/LocalDeterministicEmbeddingProvider.kt`
- 仓库召回接线：`app/src/main/java/me/rerere/rikkahub/data/repository/MemoryRepository.kt`
- 对照测试：`app/src/test/java/me/rerere/rikkahub/data/ai/memory/Rm038HybridBenchmarkTest.kt`

## 1. 实现要点

- `EmbeddingProvider`：把一段文本编码成定长向量；算不出时返回 `null`，调用方必须逐字节
  回退到纯关键词路径。包含 `dimension` 属性，实现需线程安全、确定性。
- `LocalDeterministicEmbeddingProvider`（默认离线实现）：128 维词面哈希
  bag-of-ngram；NFKC 归一、小写、抽词，FNV-1a 分桶累加后 L2 归一；空/空白输入返回 `null`。
  **这是本地确定性词面向量，不是神经 embedding，不做语义匹配**。
- `MemoryRepository.embeddingProvider` 默认挂载本地实现；召回时若 provider 为 `null`、
  查询向量为 `null`、或候选条目为空，混合排序直接回退 `strong.sortedWith(...)` 的纯关键词结果，
  行为与无向量路径逐字节一致。
- 仓库当前不提供任何远端 / 本地神经 embedding 服务；接入真实服务时实现 `EmbeddingProvider`
  注入即可，无需改动召回引擎。

## 2. 关键词 vs 混合（同一份小语料）

对照测试新写 14 条事实、20 条探针（含同义改写、相似主题、无答案），与三套既有留出集不重叠。
来源：GitHub Actions `ci-fast.yml`，run 47259156287（分支 `d/rm038-embedding-provider`，
HEAD `590d58ed0`），JUnit XML `<system-out>` 原始输出。

| 检索方式 | Recall@5 | Recall@1 | MRR@5 | 无答案误召回 FP |
| --- | --- | --- | --- | --- |
| 纯关键词 | 87.5% | 81.3% | 0.844 | 0/4 |
| 混合（关键词 + 本地确定性向量） | 87.5% | 81.3% | 0.844 | 0/4 |

### 结论（如实）

- 在本套词面重叠为主的语料上，接入本地哈希向量后 **Recall@5 / Recall@1 / MRR 与纯关键词
  完全持平，无退化、无新增无答案误召回**；混合路径至少不劣于关键词基线。
- 该对照**不能**被写成「语义向量带来召回增益」：本地哈希向量只反映词面重叠，跨同义 / 概念
  泛化能力与神经 embedding 不同。语义层面的真实增益需要远端或本地神经 embedding 服务，
  仓库内尚不存在，属外部阻塞项，不在本轮交付。
- 回退性质由 `MemoryRepositoryEmbeddingFallbackTest`（null provider / provider 返回 null /
  默认本地实现三条路径）与 `MemoryHybridRecallTest`（null provider 两次召回一致且与纯关键词
  引擎一致；本地 provider 混合可出结果；无答案不被向量顶出）锁住。

## 3. 复现

```bash
gh workflow run ci-fast.yml --ref <branch> -f target=app \
  -f filter='me.rerere.rikkahub.data.ai.memory.Rm038HybridBenchmarkTest'
```

逐题结果写入 `build/reports/memory-recall/rm038-hybrid-benchmark.json`。
