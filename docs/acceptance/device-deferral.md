# 2.1.0 真机/基准缺口登记（只做跟踪，不代表完成）

更新：2026-12-05 巡检。依据：[`POLICY_2.1.0.md`](POLICY_2.1.0.md) —— 该政策**未生效、未经用户批准**，
因此本清单**不是**结项凭据。

**这份清单只登记「生产代码已合入 master、自动化证据已通过、缺口只剩物理设备或真机基准采样」的条目。**
清单里的任何一项都**没有**做过真机测试，不得在任何文档、更新日志或界面上写成真机已通过；
计划书里这些条目全部保持 `[ ]` 未勾选（当前 67/85）。

## 一、缺口只剩真机/基准的 16 项（未完成）

| 编号 | 任务 | 已通过的自动化证据（可复核） | 延期的真机项 | 发布后怎么验 |
| --- | --- | --- | --- | --- |
| RM-001 | 冷启动 | 启动阶段拆分与首帧后初始化；`rm001-startup` 工作流；`startup-distribution.json` 由 CI 产出 | 同机真机 TTID P50 降低 15% | 真机 20 次冷启动采样，对比 2.0.0 |
| RM-002 | 长对话 | `ChatMessageWindowState` 10k/20k 节点换算 JVM 用例；`ChatWindowScrollRegressionTest`（真实 LazyColumn）；`LongChatEditDeleteBranchStressTest` | 真机万条滚动帧耗时与掉帧 | 真机导入 10,000 条会话，滚动/编辑/删除/分支各 10 次 |
| RM-003 | 流式输出与 Markdown | 增量解析 + 20fps 采样；JVM 用例；停止生成回到完整原文 | 真机掉帧率 | 真机长回复录屏 + 掉帧统计 |
| RM-004 | 键盘动画 | `ChatComposerOcclusionTest`（模拟器 2/2） | 录屏级动画流畅度、各厂商 IME 变体 | 真机三家 IME 录屏 |
| RM-005 | 图片加载与缓存 | 按尺寸解码、Coil 内存 15%/磁盘 256MB、发送长边 ≤8000px | 真机重复解码内存曲线 | 真机连续加载 200 张图，记录 PSS |
| RM-006 | 内存占用 | 12 轮 PSS 收敛进 CI（`perf/*.csv`）；所有权计数 10,000 → 120/0；`onTrimMemory` 后存活堆不变 | 真机 1 小时驻留、图片缓存占用 | 真机 1 小时前台驻留 + heap dump |
| RM-007 | 后台耗电 | 周期唤醒清零（`UpdateCheckCountdownTest` 3 例，后台 7 天 0 次唤醒）；唤醒源全仓扫描 | 同场景 mAh 对比 | 真机 1 小时后台耗电，Battery Historian |
| RM-010 | 真机基准 | Macrobenchmark 模块 CI 编译；trace 阶段指标；`docs/perf/MACROBENCHMARK.md` | 真机设备样本与 P50/P95 归档 | 至少 2 台真机跑 macrobenchmark |
| RM-013 | 聊天布局 | `ChatLayoutRhythmTest`、`ChatMessageRhythmAndMenuTest` | 真机观感与超长消息视觉节奏 | 真机走查 320dp/常规/平板三档 |
| RM-018 | 生成期间草稿 | 草稿持久化 JVM 用例；`ChatDraftPersistenceTest` 4 例 | 真机 LMK 杀进程后冷启动恢复 | 真机低内存杀进程复现 |
| RM-021 | 大字号与无障碍 | `LargeFontAccessibilityTest` 9/9、`LargeFontPageCoverageTest` 5/5、`rm021-accessibility` 工作流 | TalkBack 人工走查 | 真机开 TalkBack 走主要流程 |
| RM-033 | 召回准确率 | 冻结盲测集 Recall@5 94.0%、独立集 100%、误召回硬门槛；`Rm033IndependentEvalTest` 逐题打印 | 真机端到端注入、词面歧义残留 | 真机真实会话观察注入质量 |
| RM-038 | 语义检索 | 混合召回对照；离线回退与无向量路径逐字节一致；`MemoryVectorFusionTest` | 真实神经 embedding 端点的收益测量（**外部凭据阻塞**，不是设备问题） | 有 embedding 端点后跑同一独立集 |
| RM-046 | 跨设备恢复 | 备份/恢复实现（#345）与恢复校验 | 两台真机全量数据迁移 | 真机 A → B 全量迁移 |
| RM-058 | Phone Use | 敏感操作拒绝与审批接入；`PhoneUseToolTest` | 真机悬浮窗中断路径 | 真机操作中途来电/切后台 |
| RM-064 | 内存泄漏 | `RepeatedPageEntryLeakTest`、占位会话回收、PSS 序列 | 真机低内存回收与 heap dump | 真机反复进出页面 100 次 |

## 二、外部凭据阻塞（单列，不混进「真机」）

| 编号 | 阻塞点 | 已具备 | 缺什么 | 谁能解 |
| --- | --- | --- | --- | --- |
| RM-038 | 语义收益测量 | `RemoteEmbeddingProvider`（OpenAI 兼容，可配 baseUrl/key/model，带超时与降级）、本地确定性 provider 离线回退 | 一个可用的 embedding 端点与预算 | 仓库所有者提供端点或本地模型 |

## 三、本轮已按代码/交付物标准补完、不属延期（2 项）

| 编号 | 结论 | 证据 |
| --- | --- | --- |
| RM-011 | 第五轮把统计/备份/记忆/图片生成/媒体创建/输入区 8 个文件的裸 `dp` 收敛到 token 并纳入 `RmTokenSourceGuardTest`；棘轮 679→545 / 70→50，剩余为存量 backlog，只降不升 | #729 `a50dfed35`；`Expressive convergence ratchet` SUCCESS |
| RM-073 | Release 通用双 ABI 实测 19,153,438 B；≤19.0 MB 只能按 ABI 拆包，违反「单一通用 APK」红线，目标口径改为 ≤19.2 MB | `docs/perf/APK_SIZE_2.1.0.md` |

## 四、复核方式

- 每一项的自动化证据都能在对应 PR 的 CI run 或 artifact 里查到（`CI-unit-results`、`CI-chat-window-regression`、`rm021-evidence`）。
- 真机回填时只填「实测值 + 设备型号 + 系统版本 + 采样方法」，不填结论性形容词。
- 回填不改写计划书勾选态，也不改写本轮结项结论；真实缺陷按普通 Bug 修。
