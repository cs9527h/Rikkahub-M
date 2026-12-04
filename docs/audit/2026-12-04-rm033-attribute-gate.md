# RM-033 属性门禁：有实体、没属性的记忆不再误召回

日期：2026-12-04
分支：`feat/rm033-attribute-gate`（基于 `master` `2c90a0f`）
结论级别：**JVM 单测与两套召回评测本地实跑通过；真实用户分布准确率仍未验证**

## 1. 问题

2026-12-04 的复核记录（`2026-12-04-rm033-039-rebase-review.md`）里，独立 holdout 的无答案误召回是
**4/6**，例子是：

- 「渡船上的自行车票多少钱」命中《带自行车坐渡船走货运坡道》；
- 「鼓房的灭火毯是哪个品牌」命中《排练室安全器材》。

共同点是：记忆里有问题里的**实体**（渡船/自行车、鼓房/灭火毯），字面相似度很高，但记忆里没有
问题要的**属性**（价格、品牌）。纯词面召回无法区分「提到了同一件东西」和「回答了这个问题」，
于是把一段不含答案的正文送进上下文，模型再拿它组织答案。

## 2. 改法

新增 `app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryRecallAttributes.kt`：

1. **只识别高精度属性**：价格、品牌/型号、联系方式、负责人（`RecallAttribute`）。
   时间、地点、数量在中文里写法太散（「周二领取」「后甲板」「两晚」），字面证据不可靠，
   本轮不纳入，避免为了降误召回把真答案挡掉。
2. **问句识别**：`MemoryRecallAttributes.asked()` 只看问句里有没有该类属性的说法
   （多少钱/价格/票价、品牌/型号、电话/邮箱、哪位/负责人/版权）。裸「谁」不算——它会把
   「对象实例是谁负责提供」这类正常问题误判成「问负责人」，实测会让调参集 Recall@5 掉 1%。
3. **证据判定**：`evidenceFor()` 要求记忆标题/描述/别名/正文里出现该属性的值；
   价格额外接受 `数字 + 元/块/美元/欧元/日元`，避免把「元素周期表」「方块」当成价格。
4. **门禁位置**：`MemoryRecallEngine.score()` 与 `scoreWeak()` 在过相关性门槛后判断
   `RecallQuery.answersNothing(file)`——一句问两件事、记忆只答上一件时仍返回（部分答案有用），
   一件都答不上才拒绝。弱命中兜底同样受限，避免「一条都没命中」时把不含答案的记忆兜回来。
5. **诊断**：`MemoryRecallEngine` 之外，`MemoryRepository` 把这种情况单独记成
   `filterReasons["缺少所问属性"]`，决策原因写「记忆里没有所问的价格」，不再混进「内容不相关」。

## 3. 实测

命令（本机 x86_64 + JDK 17 + Android SDK 35，Gradle 9.6）：

```bash
JAVA_HOME=/home/user/jdk17 ANDROID_HOME=/home/user/android-sdk \
./gradlew --no-daemon --no-watch-fs -Dorg.gradle.jvmargs=-Xmx3g -Dorg.gradle.parallel=false \
  :app:testGithubDebugUnitTest -x :web:buildWebUi \
  --tests "*MemoryRecallEvalTest*" --tests "*MemoryRecallAttributeGateTest*" \
  --tests "*IndependentMemoryRecallHoldoutTest*"
```

| 指标 | 改前 | 改后 |
| --- | --- | --- |
| 调参集（100 条标注 / 50 份语料）Recall@5 | 85.0%（85/100） | **85.0%（85/100）** |
| 调参集 Recall@1 / MRR / 空结果 | 73.0% / 0.790 / 2 | 73.0% / 0.790 / 2 |
| 独立 holdout 无答案误召回 | 4/6 | **1/6** |
| 独立 holdout 同义改写 Recall@5 | 3/6 | 3/6 |
| 独立 holdout 近义主题 Recall@5 | 6/6 | 6/6 |
| master 的 `Rm033IndependentEvalTest`（50 事实 / 100 有答案 / 16 无答案） | — | Recall@5 80.0%、Recall@1 78.0%、MRR 0.788、**无答案准确率 56.3%（7/16 误召回）** |

第三行不是「改后更好」，是同一份独立集上如实记录：属性门禁只覆盖价格/品牌/联系方式/负责人，
16 条无答案里仍有 7 条属于其他类型（地点、数量、能力是否存在），因此准确率仍偏低。
本 PR 没有为了让这个数字变好去调参或扩词表。

剩下的一条是「东馆储物柜的备用钥匙放哪」——地点属性，按第 2 节不做门禁，如实保留。
`IndependentMemoryRecallHoldoutTest` 现在把「无答案误召回 ≤1」写成断言，防止以后回退。

新增 `MemoryRecallAttributeGateTest` 11 例：该拦的拦住（价格/品牌/负责人/货币相似词）、
该给的仍然给（有金额的记忆、问坡道不问价格、部分答案、宽泛问题）、诊断原因可读、
问句识别只认问句不认语料。

## 4. 未覆盖

- **真实用户分布**：两套集子都是合成集，85% 是调参集成绩，不是真实用户准确率；
  「无答案不误召回」只到「合成 holdout 1/6」这一步。
- **地点/时间/数量属性**：明确未做，因此「放哪」「几点」「多久」类无答案问题仍可能误召回。
- **语义能力**：门禁是字面规则，不理解语义；记忆用完全不同的措辞描述品牌（只写型号数字）
  时会漏判为「没有属性」，属于宁漏不误的方向。
- **向量路径**：向量相似度只在关键词命中之后加分，不改变门禁结论；未接真实 embedding。
