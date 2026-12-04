# 记忆召回评测语料一览（RM-033 / RM-038）

日期：2026-12-05
用途：**后来者不用读完五个 PR 也知道该用哪套集、该看哪个数字、该去哪儿复核**。

> 所有数字都来自 GitHub Actions 上跑生产链路（`MemoryRepository.searchRecallWithDiagnostics`，
> 两趟分页 + 门槛 + 兜底 + 向量融合）的真实输出，不是本地估算。合成标注集上的数字**不代表真实用户
> 分布准确率**，只用于「同一套题、前后对比」的回归判断。

## 1. 一张表看全

| # | 语料 | 规模 | 标签冻结 | 达标线（用例里） | 当前实测 |
| --- | --- | --- | --- | --- | --- |
| 1 | `MemoryRecallEvalTest`（应用开发合成集） | 约 50 个主题 / 100 条有答案探针（无独立无答案子集，用「空结果 ≤2 条」代替） | 无（内联，靠「不得比旧引擎退化」自锁） | 空结果 ≤2 条；`lost` 为空；同义改写 holdout ≥9/16；相似主题 ≥5/6 | R@5 **87.0%（87/100）**、空结果 2 条 |
| 2 | `IndependentMemoryRecallHoldoutTest`（场馆 / 渡船 / 苗圃） | 18 事实 / 12 有答案 + 6 无答案 | 无（内联，词面与集 1 完全不同） | 整体 ≥9/12；近义改写 ≥3/6；近邻干扰 6/6；无答案 FP ≤1/6 | 整体 **9/12**、近义 3/6、近邻 6/6、FP **1/6** |
| 3 | `MemoryRecallHybridHoldoutTest`（露营 / 厨房 / 家居养护） | 15 事实 / 19 有答案 + 7 无答案 | 无（内联） | 无答案 FP **= 0**；R@5、R@1 不得低于旧引擎 | R@5 **89.5%**、FP **0/7** |
| 4 | `Rm033IndependentCorpus` + `Rm033IndependentEvalTest`（个人日常 / 工作行政 / 出行 / 健康饮食） | 50 事实 / 100 有答案 + 16 无答案 | 无（内联，结构断言只查规模与标签齐全） | 有答案 ≥100 条；四个标签维度齐全（无 R@5 数值门槛，防止为数字调参） | R@5 **100%**、R@1 97%、MRR 0.985、FP **2/16** |
| 5 | `rm033-blind-holdout.json` + `Rm033BlindHoldoutTest`（车辆保养 / 宠物 / 就医 / 银行 / 职场 / 家电 / 数码 / 运动 / 杂事） | 56 事实 / 100 有答案 + 20 无答案 | **sha256 `68bfabcde214e3c0539c8d8d37e56049a47384730429eae5e0fa0af3226e8984`** | R@5 ≥85%；无答案 FP ≤4/20 | R@5 **94.0%**、FP **4/20** |
| 6 | `rm033-abstention-holdout.json` + `Rm033AbstentionHoldoutTest`（住房家电运维 / 数码外设 / 运动场地 / 薪资福利 / 社区杂事） | 47 事实 / 47 有答案 + 20 无答案 | **sha256 `46db9f9237b76ba3ee08e519f0e15beec9800231149fce5107c4f5d2290bbcbc`** | R@5 ≥85%；无答案 FP ≤5/20 | R@5 **89%（42/47）**、R@1 87%、MRR 0.883、FP **5/20** |
| 7 | `Rm038HybridBenchmarkTest`（办公 / 差旅 / 理财 / 宠物 / 运动 / 追剧 / 盆栽） | 15 事实 / 16 有答案 + 4 无答案 | 无（内联） | 混合不得劣于纯关键词（同一批探针对照） | 纯关键词 R@5 **87.5%**、混合 R@5 **87.5%**、FP **0/4** |

## 2. 该用哪一套

| 你要回答的问题 | 用哪套 |
| --- | --- |
| 「这次改动有没有把召回改坏」 | 1、3、4 —— 内联集，跟旧引擎/既有基线比，最灵敏 |
| 「无答案问题会不会硬凑」 | **3**（闸门是 0 容错）、**5**（20 条）、**6**（20 条） |
| 「换说法还能不能召回」 | 2（近义改写 6 条）、4（PARAPHRASE 46 条）、6（PARAPHRASE 22 条） |
| 「相近主题会不会串味」 | 2（近邻干扰 6 条，要求 6/6）、4（DISTRACTOR 22 条） |
| 「改注入层（不是排序/门槛）后的效果」 | 用 `Rm033ExcerptFocusTest`（注入条目挑选的专项，前后行为同一次调用内对比） |
| 「向量 / 混合检索有没有收益」 | 7（同一批探针 keywords vs hybrid 对照） |

**别做的事**：拿 4/5/6 的数字去调阈值，再回来把达标线改成新数字。5、6 的达标线就是「当时的实测值」，
用来挡回归；想提高它必须换通道（例如真实 embedding），而不是调参——三组对照实验已经证明词面层
调阈值会同时压掉近义改写召回（见第 4 节）。

## 3. 怎么复核数字（不需要本地跑）

每次 CI（`Build, test and lint` 的 Unit tests 步骤）都会归档：

- artifact 名 **`CI-unit-results`**，内含
  - `app/build/test-results/testGithubDebugUnitTest/TEST-*.xml`：JUnit XML，各评测用例的汇总行与逐题明细都在 `<system-out>` 里；
  - `app/build/reports/memory-recall/*.json`：逐题结果（`rm033-independent.json`、`rm033-blind-holdout.json`、`rm033-abstention-holdout.json`、`rm033-value-question-holdout.json`、`rm038-hybrid-benchmark.json`）。

拿汇总行的两种方式：

```bash
# 1) 直接在 job 页面下载 artifact CI-unit-results 后解包
grep -h -E "RM-033 |RM-038 " app/build/test-results/testGithubDebugUnitTest/TEST-*.xml

# 2) 只想看某一套
grep -h "RM-033 INDEPENDENT" app/build/test-results/testGithubDebugUnitTest/TEST-*Rm033IndependentEvalTest.xml
```

`Rm033IndependentEvalTest` 会**逐题**打印漏召回与无答案误召回（`RM-033 INDEPENDENT MISS` /
`RM-033 INDEPENDENT NO-ANSWER-FP`），所以复核 4 号集的 2/16 具体是哪两条，不需要改任何代码，
看 artifact 里的 `<system-out>` 即可。当前这两条是：

- 「火星表面平均温度是多少」→ `/topics/water-heater.md`（「温度」词面命中）
- 「现在的房贷基准利率是几点几」→ `/topics/salary-card.md`（「房贷」词面命中）

只想快速跑某一套（避免全量门禁）：

```bash
gh workflow run ci-fast.yml --ref <branch> -f target=app \
  -f filter='me.rerere.rikkahub.data.ai.memory.Rm033AbstentionHoldoutTest'
```

## 4. 各集不重叠的依据

- 1（应用开发：Kotlin / Room / 发版 / 遥测 / 语音）与 2、3、4、5、6 主题完全不同；
- 2（场馆柜钥匙 / 渡船 / 苗圃 / 档案 / 观星）与 3（露营 / 厨房 / 家居养护）互不重叠；
- 4（个人日常 / 工作行政 / 出行 / 健康饮食）、5（车辆保养 / 宠物 / 就医 / 银行 / 职场 / 家电 / 数码 / 运动 / 杂事）、
  6（住房家电运维 / 数码外设 / 运动场地 / 薪资福利 / 社区杂事）在**具体事实、问法、答案 id** 上都不重复；
- 5、6 内有若干「同领域相邻但不同条」的干扰项（储物柜三馆、充电桩 vs 充电电费、猫砂 vs 猫疫苗），
  这是刻意设计：用来测「相近主题串味」，不是重复。

## 5. 当前结论（一句话版）

**词面通道的上限已经被三组对照实验证伪**：剩余无答案误召回（4 号集 2/16、5 号集 4/20、6 号集 5/20）
属于「需要语义层」的本质缺口，不是工程欠账。三次尝试的前后数字与回退依据：

| 尝试 | 结果 | 依据 |
| --- | --- | --- |
| 只让兜底通道弃权（实词字面近似 / 弱命中） | **0 效果** | 误召回全走强命中通道（stage=2/3） |
| 浅命中 + 主干缺席时连强命中一起弃权 | 误召回 5→3，但 2 号集 9/12→8/12、3 号集 89.5%→78.9%、4 号集 100%→98%、4 个用例红 | 超过「任何一套掉 >1pt 即回退」 |
| 属性-取值门（问取值但记忆只有属性名） | 4 号集 100%→98%、`MemoryPropertyAbstentionTest` 红 | 同上 |

设计与否决记录见 `docs/memory/rm033-value-gate-design.md`。真正能再往前一步的顺序是：
**真实 embedding 生产路径先解决「实体不存在」**（火星表面温度 vs 洗澡水温度），
取值门只作「属性名出现、取值缺失」的窄类收尾，且必须自带它自己的 holdout。

## 6. 维护约定

- 新增语料：放 `app/src/test/resources/memory/*.json`，**先冻结标签**（写死 sha256），再调算法；
  同时在本文第 1 节加一行。
- 改既有语料：必须同时改用例里的 `FROZEN_SHA256`，让评审在 diff 里看见。
- 达标线只允许**上抬**（指标变好之后把线顶到新实测值），不允许为了方便下调。
- 本文只做索引，不改 `docs/OPTIMIZATION_PLAN.md`、`docs/acceptance/rm85-manifest.json`、
  `docs/QUALITY_LEDGER.md` 的任何口径。
