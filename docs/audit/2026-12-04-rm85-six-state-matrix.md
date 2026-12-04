# RM-001 – RM-085 六态状态矩阵（2026-12-04 审计重建）

> 本文件是 H 组（RM-085 质量台账与 85 项状态矩阵重建）的**审计结论**；不修改 `OPTIMIZATION_PLAN.md`、`rm85-manifest.json`、`QUALITY_LEDGER.md`，也不改变计划书勾选。

## 一、审计基线与口径

| 项 | 值 |
|---|---|
| 审计基准 master | `0799bbd3b31161fffce67e4de99d3c94c022c0d2`（2026-12-04 本地 `git fetch origin` 后核对） |
| 仓库 | github.com/cs9527h/Rikkahub-M（公开），gh 以 cs9527h 登录 |
| 本地能力 | 4vCPU/7GB、JDK 11、无 Android SDK；只读代码 / git / CI 元数据，**本地未编译**；编译、单测、仪器测试结论均以 GitHub Actions 为准 |
| 计划书勾选 | 56 / 85（机器核对 `[x]` 计数；manifest 内 `checked` 字段回填滞后，以计划书为准） |
| 未勾选 | 29 项：RM-001/002/003/004/005/006/007/010/011/013/018/019/020/021/032/033/038/039/046/053/054/055/056/058/059/064/072/073/085 |
| 核对方法 | 逐项在 master 源码定位实现 file:line、测试用例类与 `@Test` 数；`git merge-base --is-ancestor <sha> origin/master` 核对提交可达；`gh` 核对 PR 合并态与 CI run 结论；计划书备注/台账叙述**不作为证据**，仅作线索 |
| 边界 | 只下可直接核实的结论；拿不准标「需开发组确认」；不把待验收记完成，不把合成/模拟器证据冒充真机或真实服务证据 |
| 流水线状态 | master 历史 CI build 为绿；审计快照时 HEAD 批次 CI build 排队/进行中，前序提交均 success |

### 六态定义

| 态 | 含义 |
|---|---|
| S1 未开发 | master 上无对应实现 |
| S2 开发中 | 实现仅在未合并开放 PR，master 缺失 |
| S3 代码开发完成 | 生产代码已合入 master，但未找到覆盖该改动的专用自动化用例/CI 证据 |
| S4 云端自动化通过 | 已合入 master，且有专用自动化用例并被绿色 CI（主构建 JVM 或专项模拟器工作流）覆盖 |
| S5 待真机或真实服务验收 | 云端自动化已通过，剩余验收只欠真机 / 真实服务 / 真实语料 |
| S6 最终验收完成 | 已有最终验收签核证据 |

## 二、四口径统计

| 口径 | 数值 | 说明 |
|---|---|---|
| 代码开发完成率 | 85/85（100.0%） | 已合入 master 的实现/交付物（态 ≥ S3）；**不等于验收通过** |
| 云端自动化通过率 | 77/85（90.6%） | 有专用自动化用例并被绿色 CI 覆盖（态 ≥ S4） |
| 计划书勾选率 | 56/85（65.9%） | `OPTIMIZATION_PLAN.md` 实际 `[x]` 计数；勾选不是代码完成率也不是验收率 |
| 最终验收完成率 | 0/85（0.0%） | 有最终验收签核证据的项；本轮无一项达到 S6 |

### 六态分布

- **S1 未开发**：0 项
- **S2 开发中**：0 项
- **S3 代码开发完成**：8 项：RM-010、RM-012、RM-038、RM-053、RM-054、RM-055、RM-064、RM-073
- **S4 云端自动化通过**：35 项：RM-003、RM-004、RM-006、RM-007、RM-011、RM-013、RM-019、RM-020、RM-021、RM-032、RM-033、RM-039、RM-052、RM-056、RM-058、RM-059、RM-060、RM-061、RM-068、RM-069、RM-070、RM-071、RM-072、RM-074、RM-075、RM-076、RM-077、RM-078、RM-079、RM-080、RM-081、RM-082、RM-083、RM-084、RM-085
- **S5 待真机或真实服务验收**：42 项：RM-001、RM-002、RM-005、RM-008、RM-009、RM-014、RM-015、RM-016、RM-017、RM-018、RM-022、RM-023、RM-024、RM-025、RM-026、RM-027、RM-028、RM-029、RM-030、RM-031、RM-034、RM-035、RM-036、RM-037、RM-040、RM-041、RM-042、RM-043、RM-044、RM-045、RM-046、RM-047、RM-048、RM-049、RM-050、RM-051、RM-057、RM-062、RM-063、RM-065、RM-066、RM-067
- **S6 最终验收完成**：0 项

## 三、85 项逐项矩阵

| 编号 | 六态 | 实现 file:line | 测试用例 | PR | 可达 SHA | CI run | 阻塞 / 限制 |
|---|---|---|---|---|---|---|---|
| RM-001 | S5 待真机或真实服务验收 | RikkaHubApp.kt:92,203（RM.AppOnCreate trace）；startup/AfterFirstContentDraw.kt；startup/FirstContentDrawTiming.kt；startup/StartupMaintenanceGate.kt | FirstContentDrawTimingTest(4 JVM)；StartupMaintenanceGateTest(4 JVM)；AfterFirstContentDrawTest(2 androidTest)；StartupNotificationChannelsTest(1 androidTest) | #222 #463 #481 #528 | 6c19a68083（master 可达） | master CI build green；#528 回填模拟器冷启动 TTID P50/P95（run 47254363327） | 同机 P50 降低 15% 未在真机测量（无设备）；模拟器 TTID 仅趋势口径，不构成真机验收 |
| RM-002 | S5 待真机或真实服务验收 | ui/pages/chat/ChatMessageWindow.kt:53 rebaseHistory/:77 sync；ChatList.kt；ConversationSession 窗口态 flush 守卫 | ChatMessageWindowTest(24)、ChatMessageWindowLifecycleTest(5)、ChatHistoryRetentionTest(4)、ConversationScaleMatrixTest(7) JVM；ChatWindowScrollRegressionTest(5)、MessageNodePagingTest(3)、LongChatSendAnchorTest(3)、LongChatSendLifecycleTest(4) androidTest | #165 #201 #254 #289 #293 #431 | c3179b87d（master 可达） | 47066821983 success；47120321888/47120321897 success；master CI build green | 万条真机全操作链（编辑/删除/分叉/翻页/搜索/导出）与帧率未测；#508 压力回归仍开放 |
| RM-003 | S4 云端自动化通过 | ui/components/message/StreamingTextSampler.kt:17 accept/:30 tick/:40 collectChanges | StreamingTextSamplerTest(6 JVM) | #430 #479 | aeb130bc4a / c80c9e1b48（master 可达） | master CI build green | 真机帧率/掉帧/公式闪烁数据未测；突发有界用例 #513 仍开放 |
| RM-004 | S4 云端自动化通过 | ui/hooks/ImeAutoScroller.kt:16 imeScrollDelta/:20 ImeLazyListAutoScroller；ChatComposerInsets | ChatComposerInsetDeltaTest(4 JVM)；ImeAutoScrollerTest(3 JVM)；ChatComposerInsetsTest(1 androidTest) | #483 #431 | 6743c1133a / ed1b420718（master 可达） | master CI build green | 物理键盘弹出/收起录屏级验收未做；输入框不被遮挡的 androidTest #516 仍开放 |
| RM-005 | S5 待真机或真实服务验收 | utils/ImageDecodeSizing.kt:14；ZoomableAsyncImage.kt decodeHeight；FileUtils.kt:139-159 两段式解码 | ImageDecodeSizingTest(9)、ImagePreviewViewportTest(5)、ImagePreviewBaseDecodeBudgetTest(2) JVM；ImagePreviewCacheStressTest(1 androidTest) | #141 #258 #443 #455 #520 | 1d12df4fbf / 009eb065c2（master 可达） | 47253599228 success；master CI build green | 真机重复解码内存曲线未测；缩略图观感未做截图对比 |
| RM-006 | S4 云端自动化通过 | service/LiveUpdateNotificationThrottle.kt（128 条 LRU）；service/FinishedTaskRetention.kt（30min TTL+64 上限）；utils/BoundedLruCache.kt | BoundedLruCacheTest(4)、AIIconMatcherCacheTest(2)、DoneNotificationDedupeTest(5)、LiveUpdateNotificationThrottleTest(3)、FinishedTaskRetentionTest(5) JVM；ComposeCompositionLeakTest(2)、ChatSessionMemoryPssTest(1) androidTest | #282 #358 #388 #454 #455 #511 | b09917c19f / f4f66f9929（master 可达） | master CI build green | 真机 PSS 趋势末四轮缓升、未收敛；图片缓存与长时驻留未覆盖 |
| RM-007 | S4 云端自动化通过 | ui/components/message/MessageVisibilityTicker.kt runTickerWhileVisible；BackgroundShellManager.pruneFinishedTasks；后台日志可见性暂停 | MessageVisibilityTickerTest(3)、BackgroundTaskLogRefreshTest(2)、BackgroundTaskElapsedClockTest JVM | #153 #266 #413 #452 #479 #521 | 56934ffa07 / 093045b062（master 可达） | master CI build green | 真机耗电（Battery Historian / 瓦时 / 百分比）未测 |
| RM-008 | S5 待真机或真实服务验收 | ui/components/background/MeshGradientBackground.kt；MeshGradientClock 相位保留；生命周期 <RESUMED/失焦停帧 | MeshGradientVisibilityTest(2 androidTest) | #134 | 573e830fdc（master 可达） | 47052386707 success | 视觉效果在真机长时间驻留下未复核（功能本身已被模拟器用例覆盖） |
| RM-009 | S5 待真机或真实服务验收 | data/files/FileCatalogIndex.kt 有序缓存 + 差异补丁；筛选/排序走缓存序 | FileCatalogIndexTest(7 JVM)（10,000 文件增量插入/筛选复用/归属切换/逐项对照） | #177 #245 | 38a79ec13（master 可达） | master CI build green | 万级文件目录的真机滑动帧率未测 |
| RM-010 | S3 代码开发完成 | app/baselineprofile/.../StartupBenchmarks.kt；docs/perf/MACROBENCHMARK.md；.github/workflows/rm010-startup-benchmark.yml | 无独立功能用例；benchmark 模块在 CI 编译通过 | #240 #448 #528 | 60cdb67680 / 6c19a68083（master 可达） | benchmark 模块 assemble success；#528 模拟器冷启动 TTID 趋势记录 | 尚无新设备 P50/P95/掉帧/内存/耗电样本；baseline.json 仍标注 physicalDeviceStatus=single_sample_inherited，模拟器仅作趋势口径 |
| RM-011 | S4 云端自动化通过 | ui/theme/RmTokens.kt（间距/形状/动效/排版 token）；RmShapeSpecs.kt；Theme.kt；Type.kt | RmTokensTest(11)、RmMetadataContrastTest(3) JVM；#541 Expressive 收敛度盘点脚本 + 契约测试 + 基线命中数 | #429 #459 #541 | a553da29d2（master 可达） | master CI build green | token 覆盖为渐进式（助手/记忆/扩展/备份等页仍裸 dp）；真机视觉与动效手感未验收；盘点脚本仅统计命中数，不替代视觉走查 |
| RM-012 | S3 代码开发完成 | 关于页/设置页重复匿名统计开关与重复「联系作者」入口移除 | 无对应自动化用例（纯入口文案清理） | #133 | 75c962d778（master 可达） | master CI build green | 去重后有效功能入口未在真机走查；缺回归断言 |
| RM-013 | S4 云端自动化通过 | ui/pages/chat/ChatLayoutRhythm.kt gapAbove；ChatMessageAvatar.kt；ChatList.kt 分组间距 | ChatLayoutRhythmTest(4) JVM；ChatMessageRhythmAndMenuTest(4) androidTest；#541 同批次收敛度盘点契约 | #142 #291 #444 #459 #541 | a553da29d2（master 可达） | master CI build green | 真机视觉层级/折叠屏/大字号下未录屏核对 |
| RM-014 | S5 待真机或真实服务验收 | ui/components/message/MessageMenuActions.kt CANONICAL_ORDER；ChatMessageActions.kt；删除整段对话二次确认 | MessageMenuActionsTest(8) JVM；ChatMessageMenuTest(4)、ChatMessageDeletionTest(3) androidTest | #435 #492 #514 | 4a040d7f03（master 可达） | 47257326436 success；master CI build green | 真机长按/误触回归未做（计划书已于 #547 勾选，但验收仍欠真机走查） |
| RM-015 | S5 待真机或真实服务验收 | richtext/CodeBlock*：复制取折叠前原文、语言归一、折叠状态机 | CodeBlockLanguageTest(6)、CodeBlockFoldStateTest(7) JVM；CodeBlockInteractionTest(7) androidTest | #217 | 9fc8d8b34（master 可达） | master CI build green | 超长代码块在真机滚动/折叠观感未测 |
| RM-016 | S5 待真机或真实服务验收 | 消息内任意选区引用；整段/整条引用 | SelectedMessageQuoteTest(3) JVM；ChatMessageSelectionQuoteTest(1) androidTest | #95 #152 | 6c5ff39766（master 可达） | master CI build green | 跨段落选区在真机长文未走查 |
| RM-017 | S5 待真机或真实服务验收 | 失败消息 interrupted 落库；planFailedStepResume 截到最后已执行工具；AgentLoop 跳过重放 | FailedStepResumeTest(11 JVM) | #103 | （PR 已合并 master） | master CI build green | 真机断网/进程终止后局部重试未复测 |
| RM-018 | S5 待真机或真实服务验收 | data/chat/ChatDraftStore.kt:12；ChatDraftSession.kt；ui/hooks/ChatComposerDraft.kt | ChatDraftSessionTest(10)、ChatDraftStoreTest(4) JVM；ChatDraftPersistenceTest(7)、ChatDraftStopLifecycleTest(1)、ChatDraftSwitchWhileGeneratingTest(1) androidTest | #144 #281 #477 #517 | 7062da2b42 / 4bfb9cdd4e（master 可达） | master CI build green；rm018-draft-switch-while-generating.yml | 真机进程死亡/切会话草稿恢复未验收 |
| RM-019 | S4 云端自动化通过 | ui/theme/Contrast.kt（WCAG 2.2 亮度/比值/半透明合成）；多处配色 token 修正 | DarkContrastTest(8)、PageDarkContrastTest(3)、JsonTextContrastTest(3)、ErrorCardContrastTest(2)、MediaComposerWarningContrastTest(2)、MediaThumbnailLabelContrastTest(2)、WebDavPlaintextWarningContrastTest(2) JVM | #140 #230 #274 #341 #386 #436 #453 #507 | bfbaf65804 / 407a2c44e3（master 可达） | 47252125584 success；master CI build green | 全页面/全状态（正常/加载/错误/空）深色对比度未整页回归；真机未核对 |
| RM-020 | S4 云端自动化通过 | ui/pages/chat/ChatAdaptiveScaffold.kt:33；ChatAdaptivePolicy.kt:60 layoutFor | ChatAdaptivePolicyTest(13) JVM；TranslatorViewportTest(1) androidTest | #138 #148 #244 #442 #519 | 40b3698d08 / ad3fdd4080（master 可达） | master CI build green | 旋转/折叠/分屏拖拽下布局连续与状态保留未真机实测 |
| RM-021 | S4 云端自动化通过 | ui/a11y/AccessibilityPolicy.kt（48dp 命中区/留白/换行/语义） | AccessibilityPolicyTest(8) JVM；LargeFontAccessibilityTest(9)、ChatSelectionAccessibilityTest(2) androidTest | #143 #219 #414 #473 #531 | 82a6111f40 / 76b35c4fbb（master 可达） | master CI build green；rm021-accessibility.yml | TalkBack 直接使用验收未做；自动化语义/字号测试不等同读屏走查 |
| RM-022 | S5 待真机或真实服务验收 | provider 连通性探测：离线/HTTP 408/401/模型不存在/错误端点/畸形响应分区 | ProviderConnectionProbeTest(3)、ProviderConnectionFailureTest(6) JVM | #120 #192 | 6c5be995af（master 可达） | 47069062683 success | 未验证真实供应商；流式与工具探测未接真实服务 |
| RM-023 | S5 待真机或真实服务验收 | 导入前预览/重复标记/按选择导入；模型目录按 ID 去重 | ChatboxImportPreviewTest(4) JVM；ModelFilterTest 等 | #186 #242 | 864321a0f / b5fe7a02e（master 可达） | master CI build green | 未在真实用户导出包上复测 |
| RM-024 | S5 待真机或真实服务验收 | ModelRegistry 模态/工具/推理能力探测；编辑页手动覆盖 | ModelCapabilitiesTest(22)、ModelCapabilitySelectionTest(9)、ModelRegistryTest(14) JVM | #129 | 200 合并 master | master CI build green | 真实账号元数据探测未对接在线目录 |
| RM-025 | S5 待真机或真实服务验收 | 未回报 usage 本地估算；行内 ≈/估算标注；真实/估算/不可用三态 | UsageEstimationTest(9)、MessageTokenUsageTest(6) JVM；ChatMessageUsageProvenanceTest(1) androidTest | #198 #279 | 571d5c0e7 / c90b0550f（master 可达） | 47105638965 success | 不等同真实 API 账单 Token 核对 |
| RM-026 | S5 待真机或真实服务验收 | ModelPricing.reasoningPerMillion；缓存/推理/输出拆分计费；DB 42→43 迁移 | UsageCostTest(8)、UsageCostProvenanceBridgeTest(6) JVM | #102 | （PR 已合并 master） | master CI build green；515 计费口径桥接回归 | 真实账单价格/币种未用真实 Key 核对 |
| RM-027 | S5 待真机或真实服务验收 | RetryAfter 解析、抖动退避、408/429/5xx 分类重试、4xx 与额度 0/0 不重试 | RetryAfterTest(8)、RetryTest(11)、ProviderCancellationTest(4) JVM | （提交 ecec7e5c3） | ecec7e5c3（master 可达） | master CI build green | 真实供应商限流/退避时序未在联网环境复测 |
| RM-028 | S5 待真机或真实服务验收 | Assistant.fallbackModelId 显式启用；AgentLoop 单步失败且无内容/无工具才切一次 | AgentFailoverTest(5 JVM)（切换/不切/内容不重放/工具不重放/非流式） | #313 | 82e017d46（master 可达） | master CI build green | 无真实 Key，切换成功率与扣费未实测 |
| RM-029 | S5 待真机或真实服务验收 | 真实零余额判成功；缺失/空值/格式错误余额判失败；Grok 无效周额度不显零 | QuotaQueryRunnerTest(12)、RateLimitEntitlementTest(4) JVM | #176 | 52717e9214（master 可达） | master CI build green | 未调用真实供应商余额接口 |
| RM-030 | S5 待真机或真实服务验收 | 图片四类协议 data URI/inlineData/裸 base64/input_image；音视频占位；文档内联/占位 | DocumentMessageTest(11)、MediaOmissionPlaceholderTest(6)、ProviderImageRequestTest(2) JVM | （提交 4b9ff1a99） | 4b9ff1a99（master 可达） | master CI build green | 真实 API Key 上传图片/音频/视频/文档未做 |
| RM-031 | S5 待真机或真实服务验收 | 四协议请求形状/工具顺序；流式分片/错误码/取消/usage 字段矩阵 | ProviderProtocolMatrixTest(6)、ProviderFailureMatrixTest(10)、FinalHttpRequestFieldRegressionTest(10) JVM | #252 #512 | f09d5e5d1（master 可达） | master CI build green | 未调用真实供应商；系统提示前缀稳定性/长上下文未联网验证 |
| RM-032 | S4 云端自动化通过 | data/ai/memory/MemoryValueGate.kt 价值判定/原因码；接入后台整理与历史提取两条写入路径 | MemoryValueGateTest(13)、MemoryValueGateToolTest(7)、HistoryMemoryExtractionTest(2)、HistoryMemoryExtractionNoiseTest(3)、MemoryTriageTest(9) JVM | #307 #456 | c48b5ea22（master 可达） | master CI build green | 真实会话提取准确率/噪声率无标注集；无真实 API Key 验证产出质量；#509 生产入口丢弃原因统计已合入 |
| RM-033 | S4 云端自动化通过 | MemoryRecallEngine 两趟分页/门槛/兜底；Rm033IndependentCorpus（100 有答案+16 无答案） | Rm033IndependentEvalTest(1)、IndependentMemoryRecallHoldoutTest(1)、MemoryRecallLexicalPrecisionTest(2)、MemoryRecallHybridHoldoutTest(1)、MemoryRecallEvalTest(5) JVM | #312 #340 #375 #500 #529 #543 | bd59be9c1e（master 可达） | master CI build green | #543 已把宽泛记忆兜底改为仅明确请求回顾时启用；holdout 误召回率仍需真实分布复核；合成标注集不等于真实用户分布；独立集未达 Recall@5 85% 口径 |
| RM-034 | S5 待真机或真实服务验收 | 确认合并才追加新来源、不重复正文；相同来源重试不新增 | HistoryMemoryDuplicateSourceTest(1 androidTest) | #137 | bdd70e6b53（master 可达） | master CI build green | 真实长会话多轮去重效果未走查 |
| RM-035 | S5 待真机或真实服务验收 | memory_append 写前检测肯定/否定相反、数字不一致、近乎同文；命中要求先读再 str_replace | MemoryConflictDetectorTest(13 JVM) | #158 | cd363d79f1（master 可达） | master CI build green | 整文件覆盖并发场景未在真机复现 |
| RM-036 | S5 待真机或真实服务验收 | 来源时间/原文留存；缺失或歧义显示不可用，不猜测不借用 | MemoryFileSourceDetailTest(3 androidTest) | #156 | c53c1fa65（master 可达） | 47058921347 success | 旧版本缺失原文的历史数据未补原文 |
| RM-037 | S5 待真机或真实服务验收 | MemoryFile.confirmedAt/lastConfirmedDate；180 天待确认提示；确认写入不改其余 frontmatter | MemoryFileTest(14 JVM) | #197 | c089f72ac（master 可达） | master CI build green | 真机记忆管理/详情页待确认交互未验收 |
| RM-038 | S3 代码开发完成 | data/ai/memory/MemoryVectorRecall.kt；MemoryVectorIndex 相似度/版本/维度门槛；rank 可选 vectors/queryVector，默认离线回退 | MemoryVectorRecallTest(9)、MemoryVectorFusionTest(4)、MemoryRecallHybridHoldoutTest(1) JVM | #362 #375 | cc142aaee4（master 可达） | master CI build green | 生产路径尚无 embedding Provider 产出真实向量；混合召回收益未在独立集测量；#527 可插拔 Provider/本地离线向量开放 |
| RM-039 | S4 云端自动化通过 | 助手级记忆库隔离（assistant.id / GLOBAL_MEMORY_ID 开关）；#540 项目级独立记忆接到写入路径（project:<workspaceId>、sharedMemoryScopeIds 授权只读共享库、设置页开关） | MemoryScopeIsolationTest(6)、MemoryAssistantSelectionTest(17)、MemoryRecallInjectionTest(17)、ProjectMemoryWriteTest(8) JVM；ProjectMemoryLibraryTest(1) androidTest | #501 #540 | 759fc2ea6b（master 可达） | 47257326436 全绿；master CI build green | 项目/会话/共享/关闭记忆注入层隔离端到端用例 #537 仍开放；真机开关端到端未验收；授权共享在真实多助手场景未走查 |
| RM-040 | S5 待真机或真实服务验收 | 只对可注入召回条计费；超长/转义放不下不占后续机会；字符上限 + estimateTokenCount 校验 | MemoryRecallCandidateBudgetTest(3)、ConversationContextTokensTest(5) JVM | #239 #297 | fb3827b17 / 7fe5047e（master 可达） | 47110952154 success | 不代表供应商实际分词或完整请求 Token 上限 |
| RM-041 | S5 待真机或真实服务验收 | conversation_search/记忆会话工具只返回当前助手会话；真实 Room + assistant 作用域 | ConversationToolIsolationTest(2 androidTest) | #174 | a1fc44c184（master 可达） | master CI build green | 隐私设置变更后端到端失效未在真机验证 |
| RM-042 | S5 待真机或真实服务验收 | 大附件流式导出/暂存/恢复；长度与 SHA-256 校验 | LargeBackupStreamingTest(1)、BackupArchiveFormatTest(3) JVM/androidTest | #113 #155 | （PR 已合并 master） | 47058752201 success（200 MiB / 1 GiB 合成附件往返） | 未测真机峰值内存；未测 WebDAV/S3 远端恢复 |
| RM-043 | S5 待真机或真实服务验收 | BackupManager 先写暂存区再原子发布；设置/取消/日志/断电续传/仅文件回滚 | PendingRestoreTest(10 JVM) | （提交 540b9dfaf） | 540b9dfaf（master 可达） | master CI build green | 真实备份包在换机场景回滚未实测 |
| RM-044 | S5 待真机或真实服务验收 | data/sync/BackupManifest.kt（FORMAT_VERSION/SHA-256/路径重复大小上限/CRC/条目上限） | BackupManifestTest(19 JVM) | （提交 46230631604 批次） | （master 可达） | 46230631604 success | 超大备份包完整性边界未在真机压测 |
| RM-045 | S5 待真机或真实服务验收 | excludeCredentialsFromBackup 默认 false；本机/WebDAV/S3 三路径统一；旧 settings 反序列化与凭据剔除用例 | BackupCredentialPolicyTest(5)、PortableSettingsTest(2) JVM | （提交 adf44a412） | adf44a412（master 可达） | master CI build green | 真实自动备份含凭据/排除凭据未在远端复测 |
| RM-046 | S5 待真机或真实服务验收 | 跨设备恢复路径；独立安装间合成备份恢复 | CrossDeviceRestoreTest(7) JVM；IndependentInstallBackupRestoreTest(1) androidTest | #345 #475 | 6da21569ae（master 可达） | master CI build green | 两台真机完整数据（聊天/助手/记忆/附件/配置/凭据）恢复未验证 |
| RM-047 | S5 待真机或真实服务验收 | S3/WebDAV 失败分类与瞬时重试；签名错误不重试；IO 原因链取最具体；取消不吞 | S3FailureTest(7)、WebDavRetryTest(10)、WebDavRestoreDownloadTest(4)、WebDavCollectionTest(6)、S3DownloadFaultTest(4) JVM | （提交 031a40da7） | 031a40da7（master 可达） | master CI build green | 真实远端断网/超时/配额/认证失效未接真机服务 |
| RM-048 | S5 待真机或真实服务验收 | RikkaHub/Chatbox/DeepSeek/Cherry Studio 四入口合成归档导入 | ChatboxImporterTest(2)、CherryStudioProviderImporterTest(2)、CherryStudioConversationImporterTest(8)、DeepSeekImporterTest(8)、UpstreamBackupCompatTest(3) JVM | #136 #188 #255 | f0da84856（master 可达） | master CI build green | 未导入真实用户导出包校验兼容 |
| RM-049 | S5 待真机或真实服务验收 | PDF 双向翻页/失败页离开/无效提示；合成 PNG 像素、DOCX 正文、Markdown 标题与替代文字 | ManagedFilePreviewPdfTest(3)、ManagedFilePreviewDialogTest(3) androidTest | #128 #161 | （PR 已合并 master） | 47051740039 / 47067585436 success | 不代表所有格式；真机预览未走查 |
| RM-050 | S5 待真机或真实服务验收 | 批量清理基于固定预览快照；执行前复核引用，无法确认保留并计数 | AttachmentCleanupTest(12)、QueuedAttachmentCleanupTest(7) JVM | #119 | 228 合并 master | master CI build green | 真实长会话附件引用清理未在真机核对 |
| RM-051 | S5 待真机或真实服务验收 | typed SETTINGS 归档发布前确认头像/背景在包内；旧无清单备份兼容 | AvatarReferencesTest(5)、AvatarFileQuarantineTest(6) JVM | #125 | 221 合并 master | master CI build green | 恢复/迁移改名后引用在真机附件库未复核 |
| RM-052 | S4 云端自动化通过 | docs/references/rm-upstream-diff-496c6311.txt 固定双方 SHA 完整文件差异；上游复核审计 | 无功能用例（差异清单 + 审计文档交付物） | #283 | b0303745e（master 可达） | master CI build green | 差异包含 RM 自有文档/品牌/备份/CI，不等于未同步；结论随上游更新需重跑 |
| RM-053 | S3 代码开发完成 | docs/audit/2026-12-04-rm053-055-upstream-full-matrix.md：27 条上游提交四分类 | 无功能用例（分类矩阵审计交付物） | #349 #371 #450 | 527ee00dfa（master 可达） | master CI build green | 历史全量分类仍以 RM_VS_RB.md 为准；2 条上游补丁点（service 注释整理、ui 长消息 peek）未落地 |
| RM-054 | S3 代码开发完成 | GoogleProvider.kt:162-179 模型列表畸形条目跳过（比上游更严） | 既有 Provider 用例覆盖 | #450 | 527ee00dfa（master 可达） | master CI build green | 历史上游 bug 修复未逐条回归；本轮窗口唯一 fix 已确认等价 |
| RM-055 | S3 代码开发完成 | ChatScrollAnchor.kt 钉住用户消息（RM 既有行为）；冲突上游默认值按产品决策拒绝 | ChatScrollAnchorTest 既有断言 | #450 | 527ee00dfa（master 可达） | master CI build green | 本轮无其他待移植 UI 项；结论性归档，无新增代码 |
| RM-056 | S4 云端自动化通过 | ai/util/ToolFailureSummary.kt 分类文案/脱敏；McpToolCatalog 分页目录提交；SkillsTools 读取边界；失败卡片 | ToolFailureTest(8)、ToolFailureSummaryTest(5)、McpToolCatalogTest(5)、McpToolCatalogCommitTest(6)、McpConnectionKeyTest(3)、SkillsToolsTest(6) JVM | #324 #329 #360 #376 #421 #465 #489 #535 #544 | f47e93d7b5（master 可达） | master CI build green | #544 已合入失败卡片 JSON error 信封解包与端到端分类/泄漏断言；真实 MCP 401/超时端到端与错误卡片真机 UI 仍未验证 |
| RM-057 | S5 待真机或真实服务验收 | WorkspaceFileSystem 边界/canonical 前缀；WorkspaceCommandPolicy 环境与路径白名单；WorkspaceTaskRegistry 断电恢复 | WorkspacePathGuardTest(3)、WorkspaceFileSystemBoundaryTest(6)、WorkspaceCommandPolicyTest(7)、WorkspaceTaskRegistryTest(7) JVM | #417 #457 #401 #432 | 128ce3af13 / b1989a58ab（master 可达） | master CI build green | PRoot 外直连路径文本兜底看不穿 sh -c；真实终端越权未在真机渗透 |
| RM-058 | S4 云端自动化通过 | data/ai/tools/local/PhoneUseTool.kt：支付/删除/卸载/格式化等敏感按钮强制拒绝；type+submit/press enter 走一次审批 | PhoneUseToolTest(18 JVM，含敏感词表正反矩阵用例) | #393 #546 | 0799bbd3b3（master 可达） | master CI build green | 中断依赖悬浮窗可见与用户停止；真机敏感操作确认链路未验收；输入不回车等边界用例 #552 仍开放 |
| RM-059 | S4 云端自动化通过 | MediaFailure 可重试/不可重试分类；相册保存事务；空结果不保存；同记录重试/恢复串行化 | MediaFailureTest(8)、MediaResultFileTest(3)、MediaRetryGateTest(4)、GallerySaveTransactionTest(4) JVM；MediaCancellationContractTest(1) | #264 #306 #402 #420 #457 #504 | 5f1ee218bf（master 可达） | 47251653496 success；master CI build green | 真机图像/视频生成整链（进度/取消/保存/失败/重试）未走真实服务；轮询退避/状态映射/取消连线/落盘分类接缝测试 #550 仍开放 |
| RM-060 | S4 云端自动化通过 | 上游更新追踪：待评估/待适配/待测试/已验收/拒绝理由归档于上游复核文档 | 无功能用例（追踪记录交付物） | （提交 f85e85aab） | f85e85aab（master 可达） | master CI build green | 后续上游新提交需持续补登状态 |
| RM-061 | S4 云端自动化通过 | scripts/ci/source_inventory.py 遍历 15 模块 891 源码文件逐文件产出证据；source-inventory.yml --check 门禁 | 脚本契约随 CI 校验；产物 docs/audit/2026-12-03-source-inventory.md | #342 | 2eb071f61（master 可达） | master CI build green | 命名匹配漏改名测试；反向引用不等于运行时可调用；无调用图/复杂度；UI 页面未逐页人工通读 |
| RM-062 | S5 待真机或真实服务验收 | FilesManager 内联图片解码失败即 null 契约；聊天保留原 data URL、相册中止、远程图片只记日志 | InlineImageDecodingTest(6 JVM) | #347 #365 | fc700d71（master 可达） | master CI build green | 线上真实崩溃样本未在真机复现验证 |
| RM-063 | S5 待真机或真实服务验收 | ConversationSession 读库期间并发更新合并进全量快照；lastWritten 指向 DB 全量；取消重抛/删除/写库逐项核对 | ConversationSessionTest(40 JVM) | #365 | 8d56cbc310（master 可达） | master CI build green | 高并发真实竞态未在长会话压测复现 |
| RM-064 | S3 代码开发完成 | 进程级按会话/任务持有边界化；Composition 释放契约（同 RM-006 有界持有） | ComposeCompositionLeakTest(2) androidTest；BoundedLruCacheTest(4) JVM；ChatSessionMemoryPssTest(1) androidTest | #282 #358 #388 #454 #455 #511 | b09917c19f / f4f66f9929（master 可达） | master CI build green | Activity/Compose 级反复进出对象持有未在真机或模拟器 hprof 验证；缺 LeakCanary 报告；#506 不可靠代理断言已转 Draft；批次脚本用例清单分类补全 #548 仍开放 |
| RM-065 | S5 待真机或真实服务验收 | FullMigrationMatrixTest 对 1..43 每起点用该版本 schema 建库并走生产 AppDatabaseFactory 升级 | FullMigrationMatrixTest(2 androidTest) | #146 | da2d4886d9（master 可达） | master CI build green | 覆盖受支持历史版本；真机旧库升级后数据完整性未抽样核对 |
| RM-066 | S5 待真机或真实服务验收 | common/util/ExceptionDiagnostics.kt 不输出 message/toString，只留类型/因果链/代码位置 | ExceptionDiagnosticsTest(4 JVM) | （提交 9f22b1928） | 9f22b1928（master 可达） | master CI build green | 线上日志回捞脱敏未做联网审计 |
| RM-067 | S5 待真机或真实服务验收 | 脚本类型降级 octet-stream+attachment；文件名净化；nosniff/CSP；私有目录符号链接拒绝；登录失败锁定 | WebPathSafetyTest(5)、UserFileResponseTest(4)、AuthAttemptLimiterTest(7)、WebJwtTest(8)、WebSettingsSanitizerTest(2)、WebSecurityHeadersTest(10) JVM | #251 #333 #366 #367 #437 | 956ec62cc1 / 0266a40c1b（master 可达） | master CI build green | 未覆盖真实浏览器点击上传 HTML/SVG 直链；公网暴露渗透测试未做 |
| RM-068 | S4 云端自动化通过 | 已移除 Firebase/Crashlytics 插件与依赖；无 google-services.json；di 无消费方绑定；scripts/test_no_firebase.py 防回退 | 源码层校验脚本 test_no_firebase.py（pytest） | （提交 b409a0191） | b409a0191（master 可达） | 46230631604 success | 无运行期崩溃上报通道本身即既定要求；无额外运行证据项 |
| RM-069 | S4 云端自动化通过 | scripts/ci/dead_code_scan.py + 基线门禁 dead-code.yml；已删无引用遗留声明 | 脚本 --check-baseline 随 CI 执行 | #227 #308 | 928e4d534 / 888e862cd（master 可达） | master CI build green | 动态加载路径（反射/资源名拼接）未纳入扫描，属已知盲区 |
| RM-070 | S4 云端自动化通过 | Lint 警告分类治理；未关闭规则；docs/audit/2026-12-03-lint-baseline.md | Lint 门禁随 CI（:app:lintGithubDebug） | #104 #106 | （PR 已合并 master） | master CI build green | 剩余推荐性改写（UseKtx/UsableSpace 等）未做；计划书头部 68 warning/3 hint 与条目 102 口径未复测 |
| RM-071 | S4 云端自动化通过 | 按 githubReleaseRuntimeClasspath 解析树扫传递依赖/版本仲裁；Actions 引用钉法扫描；CycloneDX SBOM | dependency_audit.py + 工作流引用审计；脚本单测随 CI | #147 #318 | c5405c70e / b83a3718b（master 可达） | 47107494429 success（451 坐标 0 漏洞） | 网络不可达包单列未检查；不推断其他变体/全仓绝对无漏洞 |
| RM-072 | S4 云端自动化通过 | scripts/ci/check_regression_evidence.py：生产代码改动必须有回归证据，缺测试须 [no-test] 豁免；滚动回归常驻门禁 | 门禁契约随 regression-evidence.yml 执行 | #223 #344 #396 #538 | 5c93e9b106（master 可达） | master CI build green | 豁免标注与门禁覆盖度需随新改动持续复核 |
| RM-073 | S3 代码开发完成 | apk-size.yml 同口径 Release 复测；docs/perf/APK_SIZE_BASELINE.md；R8 可见性放开 + 打包元数据排除 #346 | apk_size_report.py；CI 体积复测门禁 | #149 #243 #346 #389 #447 | c3de832160（master 可达） | 47122123475 实测 18,878,218 B；master CI build green | 净减仅 0.12%，不构成实质瘦身；按 ABI 拆包/合并两份 Mermaid 资产属产品决策未做；未达瘦身目标 |
| RM-074 | S4 云端自动化通过 | workflow 顶层权限收到 read/{}，写权限仅 job 级并登记；check_workflow_permissions.py 最小权限/危险触发器/发布门禁/secret 引用校验 | 脚本 18 条单测随 daily-build.yml 门禁 | #260 #371 线 | 9f1d662b5（master 可达） | master CI build green | 新增 workflow 清单漂移需随 PR 持续比对 |
| RM-075 | S4 云端自动化通过 | .github/ISSUE_TEMPLATE/ 4 模板 + config | 无功能用例（模板交付物） | （提交 854f84047） | 854f84047（master 可达） | master CI build green | — |
| RM-076 | S4 云端自动化通过 | .github/PULL_REQUEST_TEMPLATE.md（变更/风险/验证/未验证项） | 无功能用例（模板交付物） | （提交 ed89481d2） | ed89481d2（master 可达） | master CI build green | — |
| RM-077 | S4 云端自动化通过 | CONTRIBUTING.md（数据保护/不造假/验证要求/上游同步规则） | 无功能用例（文档交付物） | （提交 ed89481d2） | ed89481d2（master 可达） | master CI build green | — |
| RM-078 | S4 云端自动化通过 | SECURITY.md（私密报告渠道/安全边界/非问题范围） | 无功能用例（文档交付物） | （提交 ed89481d2） | ed89481d2（master 可达） | master CI build green | — |
| RM-079 | S4 云端自动化通过 | docs/DEVELOPMENT.md（Debug 默认 debug keystore、命令与排障） | 无功能用例（文档交付物） | （提交 ed89481d2） | ed89481d2（master 可达） | master CI build green | — |
| RM-080 | S4 云端自动化通过 | .github/labeler.yml + workflows/labeler.yml（仅 read/ pull-requests:write，不合并不评论） | 无功能用例（配置交付物） | （提交 ed89481d2） | ed89481d2（master 可达） | master CI build green | — |
| RM-081 | S4 云端自动化通过 | .github/dependabot.yml（gradle/actions/npm 分组；AGP/Kotlin 仅人工） | 无功能用例（配置交付物） | （提交 ed89481d2） | ed89481d2（master 可达） | master CI build green | — |
| RM-082 | S4 云端自动化通过 | docs/MATE_USER_GUIDE.md：备份风险/覆盖恢复/凭据/第三方导出提示 | UpdateNotesTest 既有断言 | #107 | a8c4a84c1（master 可达） | master CI build green | 指南文案随功能迭代需持续更新 |
| RM-083 | S4 云端自动化通过 | docs/RM_VS_RB.md 固定 RB 496c6311 / RM 859b21d4；产品差异与同步要求 | 无功能用例（文档交付物） | （提交 859b21d44） | 859b21d44（master 可达） | master CI build green | 差异基线随上游发布需刷新 |
| RM-084 | S4 云端自动化通过 | docs/archive/README.md 归档索引与引用禁令（原文保留避免断链） | 无功能用例（文档交付物） | （提交 ed89481d2） | ed89481d2（master 可达） | master CI build green | — |
| RM-085 | S4 云端自动化通过 | scripts/ci/acceptance_manifest.py 唯一计划状态/逐项快照 + matrix 子命令生成 docs/acceptance/rm85-status-matrix.md；acceptance-ledger.yml 机器校验（矩阵可重新生成且无 diff）；rm-monitor.yml 三小时巡检 | test_acceptance_manifest.py 17 例契约测试随 CI；本审计矩阵为人工核对产物 | #189 #285 #309 #343 #406 #486 #505 #524 | 334fd7b43b（master 可达） | Acceptance ledger success；master CI build green | 机器矩阵的 manifest 证据回填滞后于 master（部分条目仍缺 SHA/CI 链接）；未完成事项持续追踪随轮次更新 |

## 四、证据缺口清单

> 口径：已勾选项中，本轮**找不到可独立复核的提交 SHA / 专用 CI run / 自动化用例**之一者，单列于此。主构建（CI build）在 master 历史上为绿，仅能间接覆盖 JVM 批次，不替代专用证据。

### 4.1 已勾选但缺专用自动化用例
- **RM-012 冗余设置与文案**：源码为设置页/关于页重复入口与文案清理；无对应测试类，manifest 未记录 SHA 与 CI run。证据形态为静态改动，建议补一条设置项入口去重断言，或在真机走查后回填证据。

### 4.2 已勾选但 manifest 未记录独立 CI run（仅主构建 JVM/模拟器批次间接覆盖）
- RM-017 局部重试（#103）、RM-026 费用统计（#102）、RM-034 去重合并（#137）、RM-035 冲突检测（#158）、RM-050 无用附件清理（#119）、RM-051 头像附件保护（#125）、RM-063 并发协程（#365）、RM-065 数据库迁移（#146）、RM-070 Lint 警告（#106）。
- 说明：上述项在 master 上均能找到对应实现与测试类（见矩阵表），但 manifest 证据块无独立 CI run 链接；本轮未逐条重跑其专用工作流，结论以主构建历史绿灯为限。

### 4.3 纯交付物（脚本 / 模板 / 文档），无功能测试
- RM-052 全面差异、RM-060 更新追踪、RM-061 逐文件审计、RM-068 Crashlytics 移除、RM-069 废弃代码、RM-070 Lint 基线、RM-074 CI/CD 权限隔离、RM-075 Issue 模板、RM-076 PR 模板、RM-077 贡献指南、RM-078 安全反馈、RM-079 开发教程、RM-080 自动标签、RM-081 依赖更新、RM-083 RM/RB 差异文档、RM-084 历史架构文档。
- 证据形态：可执行脚本 + CI 门禁（`source_inventory.py`、`dead_code_scan.py`、`dependency_audit.py`、`check_workflow_permissions.py`、`test_no_firebase.py`）或仓库模板/文档文件本身；不存在功能级自动化用例，也不要求功能用例。

### 4.4 PR head 曾红、后于 master 修复或复跑的记录（非当前 master 红灯）
- `47252402948`：#501（RM-039）head 上 androidTest 编译错误（`ProjectMemoryLibraryTest` 对 `AppDatabase` 误用 `use {}`）；未由本轮代改他人分支，对应 RM-039 仍未勾选。
- `47252861308`：#512（RM-031）head 上 `FinalHttpRequestFieldRegressionTest` 在非 suspend 函数调用 suspend `streamText`，真实缺陷；master 已合入修复。
- `47224110519` / `47225012577`：长按菜单 `ComposeNotIdleException`，由 #493（`d757d36d8`）修复，修复后 message-menu 批次全过。
- 注：以上为历史 PR head 结论；master 前序提交 CI build 已绿。

## 五、外部阻塞清单

| # | 阻塞类别 | 缺什么 | 影响哪些项 | 已做的替代验证 | 还差什么才能最终验收 |
|---|---|---|---|---|---|
| B1 | 无物理 Android 设备（真机） | 真机 P50/P95、帧率/掉帧、PSS/内存曲线、耗电（Battery Historian/瓦时）、长会话全操作链、折屏/横屏/200% 字号/TalkBack 走查、换机完整恢复 | RM-001/002/003/004/005/006/007/009/011/013/014/015/016/017/018/019/020/021/036/037/042/043/045/046/048/049/050/051/057/058/059/062/063/065/066/067 | JVM 单测 + API 35 模拟器 androidTest + 合成附件/合成数据往返；窗口/分页/锚点/草稿/对比度等契约用例 | 真机同机前后对照、长会话编辑/删除/分叉/翻页/搜索/导出、系统交互与多形态屏幕走查、真机 hprof/LeakCanary 报告 |
| B2 | 无真实 API Key / 供应商服务 | 真实连通性、鉴权、限流退避、账单/Token、缓存命中、真实 MCP 401/超时端到端、真实图像/视频生成整链 | RM-022/023/024/025/026/028/029/030/031/032/033/038/047/056/059 | `MockProviderGateway`/`ScriptedResponse` 合成拦截；最终 HTTP 请求体序列化回归；失败分类/重试单测 | 真实供应商联网调用、账单核对、真实 MCP 连接鉴权与错误卡片 UI、真实媒体生成进度/取消/保存/失败/重试 |
| B3 | 无真实用户标注语料 | 真实分布 holdout 准确率、无答案弃权率、提取质量/噪声率达标证据 | RM-032、RM-033 | 独立标注集（100 有答案 + 16 无答案）、合成 holdout、词法精度/混合召回对照用例 | 真实会话语料上的 Recall@5/Recall@1/MRR/误召回率复核；提取噪声率人工评估 |
| B4 | 无 WebDAV / S3 真实远端 | 真实远端断网、超时、配额不足、认证失效与远端恢复 | RM-042、RM-045、RM-047 | HTTP/IO 层失败分类与重试单测；本地 200 MiB / 1 GiB 合成附件流式往返并校验长度/SHA-256 | 对接真实远端服务的上传/下载/恢复与异常注入验证 |
| B5 | 产品决策待定的优化项 | 按 ABI 拆包、合并两份 Mermaid 资产等瘦身方向；上游「发送后跟随回复」默认值与 RM 钉住用户消息红线冲突，已按决策拒绝 | RM-073（瘦身方向）、RM-055（上游 UI 默认值拒绝） | 现有同口径 Release 体积基线与 CI 体积复测门禁；冲突项已记录拒绝理由 | 需产品决策后再实施；本轮不擅自改发布形态或产品行为 |
| B6 | 增量仍在开放 PR（未合入 master） | 下列改动尚未落地，master 现状以矩阵表为准 | 见各行 | 对应已合入部分已有上述替代验证 | 待开放 PR 合入并在其 head 双门禁绿后，再回填矩阵证据 |

### 5.1 与未勾选项相关的开放 PR（2026-12-04 快照，`gh pr list --state open`）
- #508 RM-002 长会话编辑/删除/分叉/翻页压力回归（androidTest）
- #513 RM-003 流式突发下发布有界且末段文本完整
- #516 RM-004 键盘不遮挡输入框、IME 反复切换列表不漂移
- #527 RM-038 可插拔 EmbeddingProvider、本地确定性离线向量与回退
- #537 RM-039 项目/会话/共享/关闭记忆注入层隔离端到端用例
- #548 RM-064 批次脚本用例清单分类补全
- #549 RM-066 日志脱敏收敛并加源码门禁
- #550 RM-059 轮询退避/状态映射/取消连线/落盘分类接缝测试
- #552 RM-058 敏感按钮/提交审批/输入不回车边界用例
- #551 台账文档排空轮第二轮记录（文档，非功能项）

## 六、复核说明与待确认项

1. 本矩阵的「可达 SHA」均经 `git merge-base --is-ancestor <sha> origin/master` 核对为可达；引用的上游 SHA `496c6311`、`dfcf07dcb` 属于上游 RikkaHub 仓库，不在本仓库对象库内，不作为 RM 提交证据。
2. 计划书正文大量 PR 号 / SHA / CI 链接为历史叙述，已按最新 master 重新核对；与矩阵表不一致处以矩阵表为准。`docs/acceptance/rm85-status-matrix.md` 为 #524 机器生成（其 manifest 证据回填滞后），本文件不据其粗粒度标签下验收结论。
3. **需开发组确认**：RM-012 去重入口是否需要补自动化断言；RM-017/026/034/035/050/051/063/065/070 是否回填专用 CI run 链接；RM-038 生产 EmbeddingProvider 接入排期；RM-039 项目级授权共享在真实多助手场景的验收标准。
4. 本轮未修改版本号、未打 tag、未建 Release、未触发公开发布；审计分支仅新增本文件。
