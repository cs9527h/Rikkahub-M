# RM-033 独立标注集召回评测报告

日期：2026-12-04
评测代码：`app/src/test/java/me/rerere/rikkahub/data/ai/memory/Rm033IndependentEvalTest.kt`
语料：`app/src/test/java/me/rerere/rikkahub/data/ai/memory/Rm033IndependentCorpus.kt`
生产检索链路：`MemoryRepository.searchRecallWithDiagnostics`（两趟分页 + 相关性门槛 + 兜底召回），
不是直接调用排序私有函数。

## 1. 语料与口径

- 独立标注集，与仓库既有三套评测语料均无重叠：
  - `MemoryRecallEvalTest`（应用开发合成集）；
  - `IndependentMemoryRecallHoldoutTest`（场馆 / 渡船 / 苗圃）；
  - `MemoryRecallHybridHoldoutTest`（露营 / 厨房 / 家居养护）。
- 规模（测试结构断言运行时统计）：50 条生活事实；100 条有答案标注查询；16 条无答案查询。
- 覆盖维度：同义改写（PARAPHRASE）、口语化表达（COLLOQUIAL）、相似主题干扰（DISTRACTOR）、
  跨会话召回（CROSS_SESSION）；结构断言要求四个标签维度齐全、事实 id 唯一、查询不重复、
  标注答案都落在语料内。
- 不针对本集硬编码：扩展词只来自引擎内置通用同义组，没有「某条测试查询 → 某组同义词」的
  手工映射。未为凑数调整阈值或加词表。

## 2. 指标定义

- Recall@5：正确事实进入前 5 的有答案查询占比。
- Recall@1：正确事实排第 1 的占比。
- MRR@5：前 5 命中查询的倒数排名均值。
- 无答案正确率：无答案查询中前 5 为空（未误召回）的占比；误召回（FP）= 前 5 非空。

## 3. 真实结果（CI 单测，生产检索引擎路径）

来源：GitHub Actions `ci-fast.yml`，run 47260836475（分支 `d/rm033-recall-report`，
HEAD `ee728c7cb`），JUnit XML `<system-out>` 原始输出。

### 总体

| 指标 | 数值 |
| --- | --- |
| Recall@5 | **81.0%（81/100）** |
| Recall@1 | 79.0%（79/100） |
| MRR@5 | 0.798 |
| 无答案正确率 | **43.8%（7/16）** |
| 无答案误召回 FP | 9/16 |

### 按标签分组 Recall@5

| 标签 | Recall@5 | 命中 / 标注 |
| --- | --- | --- |
| PARAPHRASE 同义改写 | 84.8% | 39/46 |
| COLLOQUIAL 口语化表达 | 68.2% | 15/22 |
| DISTRACTOR 相似主题干扰 | 81.8% | 18/22 |
| CROSS_SESSION 跨会话 | 90.0% | 9/10 |

## 4. 结论与已知弱点

- 有答案召回在同义改写、相似主题干扰、跨会话三个维度上可接受；口语化表达（68.2%）
  是有答案里最弱的一档，主要受词面重叠不足影响。
- **无答案误召回是本套纯词面检索的结构性上限**：记忆条目里常含实体而缺少被问属性，
  字面上仍「很像」，导致 9/16 的无答案查询被顶出结果。该数字如实记录，未通过放宽/收紧
  阈值来做表面优化；真实用户分布下的准确率仍未验证（本集为手写合成标注集）。
- 混合检索（关键词 + 本地确定性向量）对照结果见 `docs/perf/RM038_HYBRID_RECALL_BENCHMARK.md`。

## 5. 复现

CI 触发（仅跑本评测类）：

```bash
gh workflow run ci-fast.yml --ref <branch> -f target=app \
  -f filter='me.rerere.rikkahub.data.ai.memory.Rm033IndependentEvalTest'
```

测试同时把逐题结果写入 `build/reports/memory-recall/rm033-independent.json`；
控制台汇总在 JUnit XML 的 `<system-out>` 中。

## 6. 前缀稳定性衔接（与 C 组对照）

注入层不抬升系统前缀：召回文本只追加到最新用户消息，系统消息与历史规范正文逐字不变
（由 `MemoryPrefixBodyStabilityTest` 等用例锁住）。本评测只断言「召回进入的位置」，
不依赖前缀文案；最终 HTTP 请求序列化内容的字节级用例由 C 组承接，本侧不重复实现。
