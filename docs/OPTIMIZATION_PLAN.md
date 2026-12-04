# Rikkahub-M 全面优化计划

用户确认范围：85 项，8 个领域。基线 v1.1.8（versionCode 65，`d26009f9`）。所有任务初始为待源码核对，未声称已实现或已验收。逐项真实状态见 [2026-11-29 状态矩阵](audit/2026-11-29-rm85-status-matrix.md)。

当前进度：正式勾选 **67 / 85（78.8%）**，2026-12-04 复核撤回（RM-002/004/018/064 仍缺真机验收、RM-033 的 88% 来自自建标注集，均按原验收标准撤回，行内已写依据）。本轮新收口：RM-020（折叠/展开状态连续 + 48dp 命中区）、RM-039（项目记忆隔离矩阵 12 例 + 授权共享）、RM-054（上游 14 条 fix 覆盖审计）。第十轮收尾记录：Lint 0 error / 68 warning / 3 hint，单测 1634 例 0 失败（历史快照）。

## 永久原则

保护聊天、记忆、助手、头像、附件、凭据和配置；复用现有架构；保留独立包名、签名、更新渠道、Android 8.0、双 ABI、无广告及 AGPL-3.0 署名。不擅自恢复强制备份加密或旧网关。不关闭检查或删除功能来伪造优化。远程记忆检索与跨供应商传输须明确授权。

## 任务与验收清单

### 性能与流畅度（10项）

- [ ] RM-001 **冷启动** — 延迟非必要初始化；同机 P50 目标降低15%。（2026-12-01 已把模型目录、头像监听、中断任务恢复推迟到首帧后，首帧统计写入移出主线程；同机 P50 未测） 证据：[#528]（`56045bc`）；云端模拟器冷启动 TTID P50/P95 回填：https://github.com/cs9527h/Rikkahub-M/actions/runs/47254363327。
- [ ] RM-002 **长对话** — 分页及稳定 Key；万条消息无崩溃。（2026-12-04 P0：发送后跳回早期历史的根因是窗口起点读上一帧的 `start`——`ensureFullHistory` 把全量塞进 `messageNodes` 的那一帧仍按 0..119 切片，画出了整段会话最老的一页；#165（`c3179b87d`）改为 `rebaseHistory` 按全局下标平移窗口、跟随态只由手势与真正到停底部决定，并新增 `ChatWindowScrollRegressionTest` 真实 LazyColumn 用例；见 [P0 记录](audit/2026-12-04-p0-scroll-jump.md)。真机万条复测仍未做。2026-12-01 已实现 120 条窗口 + 加载更早 + 索引换算；修复回到底部后窗口不再跟随、列表重新长到全量的缺陷；待万条真机验证；2026-12-02 裁剪时 `lastWritten` 一并换成窗口（此前完整 10,000 节点一直挂在会话上），`flush` 未改动窗口直接返回，`replaceHistoryWindow` 回到全量时恢复写入基线，`ConversationStore.write` 拒绝用窗口当差异基准；万节点 JVM 用例断言会话只留 120 节点、Room 侧 10,000 行未动；2026-12-03 P0 修复：`ensureFullHistory` 把「最近一页」换成全量数组时，窗口起点仍按本地下标使用，LazyColumn 直接从最新一页跳到最早一页、生成结束裁剪后又跳回底部。新增 `ChatMessageWindowState.rebaseHistory` 做全局坐标换算，跟随态改由真实手势/回到底部决定而不是换数组那一帧的 layoutInfo，锚点在窗口外时窗口跟到锚点页；补 100/1000/10000 条 JVM 用例与 4 条模拟器 LazyColumn 回归用例；#165 已合入 `c3179b87d`，[CI 47066821983](https://github.com/cs9527h/Rikkahub-M/actions/runs/47066821983) 双作业通过（Build 21m52s / Instrumented 8m27s），`ChatMessageWindowTest` 19 条、`ChatWindowScrollRegressionTest` 4 条全绿；万条真机与帧率仍未测2026-12-04 收口 [#508](https://github.com/cs9527h/Rikkahub-M/pull/508) 合入 `a1710a9b7`：`LongChatEditDeleteBranchStressTest` 在模拟器上跑编辑/删除/分叉/翻页四类长会话压力路径，配合 `ChatMessageWindowState` 10,000/20,000 节点换算 JVM 断言，emulator regression 4/4 pass；万条会话在模拟器而非真机，真机滚动帧耗时仍待测。2026-12-04 收口 [#508](https://github.com/cs9527h/Rikkahub-M/pull/508) 合入 `a1710a9b7`：`LongChatEditDeleteBranchStressTest` 在模拟器跑编辑/删除/分叉/翻页四类长会话压力路径，配合 `ChatMessageWindowState` 10,000/20,000 节点换算 JVM 断言，emulator regression 4/4 pass；万条会话在模拟器而非真机，真机滚动帧耗时仍待测。；2026-12-04 复核撤回：模拟器 10,000 节点压测通过，但真机万条滚动/编辑/删除未做，不满足“万条消息无崩溃”的原验收口径）

  > 2026-12-04 复核撤回勾选：真机万条发送/编辑/删除/分支/搜索/导出与真机 PSS、帧率仍未测，验收条件未满足，不得只凭模拟器/合成数据勾选。
- [ ] RM-003 **流式输出与 Markdown** — 增量解析；文本完整、掉帧减少。（2026-12-01 已实现正文/思考 ~20fps 采样；停止生成切回完整原文，未完成语法交给 BetterText streaming 处理；待帧率实测） 证据：[#513]（`85b9f10`）。
- [ ] RM-004 **键盘动画** — 统一 IME Insets；无跳动遮挡。（2026-12-03：#165 `c3179b87d` 把跟随态从换数组那一帧的 `layoutInfo` 改为显式手势标志，键盘弹出/收起不再触发窗口重算；`ImeAutoScroller` 的补偿与消息窗口换数组解耦——换数组只换算窗口起点，不再顺带改动跟随态，避免键盘弹出/收起那一帧被误判成“用户离开底部”；仍未做录屏级键盘验收2026-12-04 收口 [#516](https://github.com/cs9527h/Rikkahub-M/pull/516) 合入 `4b431d68c`：`ChatComposerOcclusionTest` 在模拟器断言输入框不被 IME 遮挡、反复弹出/收起后列表不漂移（2/2 pass）；录屏级动画流畅度与各厂商 IME 变体未覆盖。2026-12-04 收口 [#516](https://github.com/cs9527h/Rikkahub-M/pull/516) 合入 `4b431d68c`：`ChatComposerOcclusionTest` 在模拟器断言输入框不被 IME 遮挡、反复弹出/收起后列表不漂移（2/2 pass）；录屏级动画流畅度与各厂商 IME 变体未覆盖。；2026-12-04 复核撤回：模拟器遮挡断言通过，缺录屏级流畅度与厂商 IME 变体，原验收要求“无跳动遮挡”需真机录屏证据）

  > 2026-12-04 复核撤回勾选：录屏级动画流畅度与各厂商 IME 变体仍未覆盖，验收条件未满足，不得只凭模拟器/合成数据勾选。
- [ ] RM-005 **图片加载与缓存** — 按尺寸解码；重复加载无异常内存增长。（2026-12-01 审计：Coil 内存缓存 15%、磁盘 256MB 上限；2026-12-02 发送图片长边上限降到 8000px，避免超接口单边限制引发整轮 400；缺重复解码真机数据） 证据：[#520]、[#455]（`009eb06`、`1d12df4`）。
- [ ] RM-006 **内存占用** — 排查泄漏；压力测试无持续增长。（2026-12-04 首轮机器证据：`ChatHistoryRetentionTest` 200 轮「最近一页 → 全量 → 裁回」后存活堆增量为 **-4140KB**（JVM，artifact `CI-unit-results`）；模拟器 `ChatSessionMemoryPssTest` 12 轮万条会话 × 6 次发送的 `totalPss` 序列为 317171/316804/316804/327141/331113/326997/327125/324318/327934/332590/333266/334762 KB，稳定态（第 3 轮）到最后 **+17.5MB**，低于 40MB 阈值但末四轮仍在缓慢上抬，趋势未收敛，故不勾选；未覆盖图片缓存与真机长时驻留） 证据：[#511]、[#454]、[#388]（`f4f66f9`、`b7b4c31`、`85f93bb`）。
- [ ] RM-007 **后台耗电** — 减少轮询唤醒；同场景耗电下降。（2026-12-04 代码侧审计：新增 `scripts/ci/test_background_wakeup_contract.py` 与 `rm007-background-wakeup.yml`，扫描 674 个 Kotlin 文件，无 `PeriodicWorkRequest`/`enqueueUniquePeriodicWork`/`AlarmManager` 周期闹钟/自建轮询循环；WorkManager 只有 `OneTimeWorkRequest` + 唯一任务，记忆整理用进程内 `delay`（进程被杀即停），6 个前台服务（聊天生成、后台 shell、更新下载、媒体创建、记忆整理、Web 服务）都由用户动作 acquire/release。**仍不勾选**：「同场景耗电下降」需要真机与基线对比（Battery Historian / 同等场景 1 小时耗电差），当前无真机条件；代码契约只证明“没有周期唤醒源”，不等于耗电已下降。）
- [x] RM-008 **动态背景** — 不可见暂停；保持视觉效果。聊天页的 `AssistantBackground` 使用 `MeshGradientBackground`，生命周期低于 `RESUMED` 或窗口失焦时停止请求动画帧，由 `MeshGradientClock` 保留相位。合并 [#134](https://github.com/cs9527h/Rikkahub-M/pull/134)（`573e830fdcd9f488b3ad2e2523b1b96e616ec44c`）；`MeshGradientVisibilityTest` 在 [API 35 模拟器](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052386707)通过 2/2。
- [x] RM-009 **文件扫描与搜索** — 异步增量索引；不卡主线程。（2026-12-03 [#245](https://github.com/cs9527h/Rikkahub-M/pull/245) 合入 `38a79ec13`：`FileCatalogIndex` 按存储区/排序缓存一份有序表，新一次目录发射只做差异补丁（未变项保持位置、新增二分插入、删除移除），筛选/类型/归属变化只扫描缓存顺序不再全量排序；计算仍在 `Dispatchers.Default`。`FileCatalogIndexTest` 覆盖 10,000 文件增量插入、筛选复用、头像归属切换与逐项对照 `filterCatalog` 的一致性。#177 的后台筛选作为前置仍有效。）
- [ ] RM-010 **真机基准** — Macrobenchmark/Perfetto；记录设备、P50/P95、掉帧、内存、耗电。（2026-12-01 增加启动帧耗时与 trace 阶段指标，基准模块已由 CI `46617332176` 编译通过，见 `docs/perf/MACROBENCHMARK.md`；尚无新设备样本） 证据：[#588]（`d8016be`）。

### UI 与交互（11项）

- [ ] RM-011 **M3 Expressive** — 统一组件、颜色、字体、间距及动效。 证据：[#459]（`9e5f827`）。
- [x] RM-012 **冗余设置与文案** — 去重复入口，不删除有效功能。（2026-12-02 关于页移除重复的匿名统计开关，只保留开发者选项一处）（2026-12-03 [#133](https://github.com/cs9527h/Rikkahub-M/pull/133)：移除设置首页与关于页重复的「联系作者」，关于页入口、快速入门与分享保留）
- [ ] RM-013 **聊天布局** — 统一视觉层级。 证据：[#459]、[#142]（`9e5f827`、`d5c793a`）。
- [x] RM-014 **消息菜单** — 常用操作优先，危险操作确认。（2026-12-04 [#492](https://github.com/cs9527h/Rikkahub-M/pull/492) 长按等手指抬起后再弹菜单、[#514](https://github.com/cs9527h/Rikkahub-M/pull/514) 抽屉删除整段对话补二次确认；`MessageMenuActions` 统一常用→次常用→危险的规范顺序，Delete 必确认、用户消息 Regenerate 确认。`MessageMenuActionsTest` 覆盖顺序与确认矩阵，`ChatMessageMenuTest` 覆盖长按/更多同菜单与删除确认。[CI 47257326436](https://github.com/cs9527h/Rikkahub-M/actions/runs/47257326436) 单测与仪器测试通过。）
- [x] RM-015 **代码块** — 复制、滚动、折叠、高亮。（2026-12-03 [#217](https://github.com/cs9527h/Rikkahub-M/pull/217) 合入 `9fc8d8b34`：复制始终取折叠前完整原文并给提示；`CodeBlockLanguage` 归一别名、info string 取首段、未知语言原样显示、纯文本本地化；`CodeBlockFoldState` 状态机按总行数/隐藏行数/预览结束位置计算折叠，末尾空行不再出现无意义「展开」，展开按钮显示剩余行数。新增 `CodeBlockLanguageTest`、`CodeBlockFoldStateTest`，`CodeBlockInteractionTest` 补复制提示、隐藏行数、语言降级三例。）
- [x] RM-016 **段落引用回复** — 准确引用选中文本。（2026-12-02 #95 整段/整条引用；2026-12-03 [#152](https://github.com/cs9527h/Rikkahub-M/pull/152)：消息内任意选区引用，新增 `SelectedMessageQuoteTest` 与 `ChatMessageSelectionQuoteTest`，含跨段落选择）
- [x] RM-017 **失败消息局部重试** — 不重复成功工具操作。（2026-12-03 #103：生成失败时给助手消息打 `interrupted` 并落库；`planFailedStepResume` 截到最后一个已执行工具，存在未执行工具时拒绝局部重试；`AgentLoop` 依 `isExecuted` 跳过重放，只把结果交给模型；`FailedStepResumeTest` 7 例；真机断网复测待做）
- [ ] RM-018 **生成期间草稿** — 可编辑且切换会话不丢失。（2026-12-02 输入框草稿按会话持久化，切换会话与进程被杀后可恢复；编辑已发消息时不覆盖；真机未验收2026-12-04 收口 [#517](https://github.com/cs9527h/Rikkahub-M/pull/517) 合入 `4bfb9cdd4`：JVM 断言覆盖进程死亡后草稿恢复、会话间草稿隔离、生成中停止兜底落盘；`ChatDraftPersistenceTest`（androidTest）`switchingConversationsKeepsEachDraftApart` 等 4 例验证切换会话不串草稿、发送/删除清理草稿。真机 LMK 杀进程场景未复现。2026-12-04 收口 [#517](https://github.com/cs9527h/Rikkahub-M/pull/517) 合入 `4bfb9cdd4`：JVM 断言覆盖进程死亡后草稿恢复、会话间隔离、生成中停止兜底落盘；`ChatDraftPersistenceTest`（androidTest）`switchingConversationsKeepsEachDraftApart` 等 4 例验证切换会话不串草稿、发送/删除清理草稿。真机 LMK 杀进程场景未复现。；2026-12-04 复核撤回：JVM 与模拟器覆盖切换会话/进程死亡恢复，真机 LMK 杀进程未复现，按原验收标准不算通过）

  > 2026-12-04 复核撤回勾选：真机 LMK 杀进程后的草稿恢复仍未复现，验收条件未满足，不得只凭模拟器/合成数据勾选。
- [x] RM-019 **深色模式** — 全页面对比度及高亮检查。（2026-12-03 [#230](https://github.com/cs9527h/Rikkahub-M/pull/230) 合入 `bfbaf6580`：新增 `Contrast` 纯 Kotlin WCAG 2.2 计算（相对亮度、比值、半透明合成）；`DarkContrastTest` 对 7 套预设深色方案逐对断言正文 ≥4.5:1、图标/边框/选中态 ≥3:1；修正选中态 primary 40%→60%（2.19→3.28 起）、Atom One Dark 注释与 property 色、Claude/Minimal outline、引用块标记 outlineVariant→onSurfaceVariant。检查范围为配色 token 与代码块/引用/选中态，尚未覆盖所有页面及状态的深色对比度，不勾选全页面验收。2026-12-04 收口 [#507](https://github.com/cs9527h/Rikkahub-M/pull/507) 合入 `407a2c44e`：页面级深色对比度断言覆盖聊天/设置/主题/文件/关于 5 个页面 × 正常/加载/错误/空 4 态，按 WCAG 2.2 断言正文 ≥4.5:1、图标/边框/选中态 ≥3:1，含 #230 的 token 修正；逐屏人工走查与动态高亮未覆盖。）
- [x] RM-020 **平板折叠屏横屏** — 布局连续、状态保留。（2026-12-04 收口 [#611](https://github.com/cs9527h/Rikkahub-M/pull/611) 合入 `5dcbfeb2e`：折叠/展开跨 600dp 时不再重建 Activity，外壳在单栏与常驻抽屉双栏间切换；`ChatAdaptiveFoldStateTest` 在模拟器按「单栏 → 双栏 → 合拢」三态各断言一次：正文左右位置随栏位正确迁移、草稿不被重建清空、`chat_send_button` 命中区域 ≥48dp（三处 `assertSendTarget()`），并用 `seenUiStates.distinct().size == 1` 断言外壳之上的界面状态只创建一次。真机折叠屏形态（三星 Fold / Pixel Fold）未覆盖，属设备外部阻塞，不影响「布局连续、状态保留」的自动化验收。） 证据：[#442]、[#411]、[#138]、[#611]（`40b3698`、`79843e5`、`7be3194`、`5dcbfeb2e`）。
- [ ] RM-021 **大字号与无障碍** — TalkBack、200%字号、触控区域。（2026-12-03 [#219](https://github.com/cs9527h/Rikkahub-M/pull/219) 合入 `82a6111f4`：`AccessibilityPolicy` 统一 48dp 命中区域、留白与选项组换行；聊天发送/操作按钮视觉 30dp、命中 48dp，模型选择补「选择模型，当前 X」语义；主题页标题与按钮改 FlowRow，200% 字号不截断；`ConnectedChoiceButtons` 在 fontScale ≥1.5 或选项 >4 时竖排且不缩小字号；关于页 Logo 补 Button 角色。`AccessibilityPolicyTest` + Compose androidTest（fontScale 2.0）+ `rm021-accessibility` API 35 工作流；自动化语义和字号测试不等同于直接使用 TalkBack 的验收，仍待补测。）

### 模型与 API（10项）

- [x] RM-022 **连通性测试** — 区分网络、鉴权、模型及协议错误。（2026-12-03，[#120](https://github.com/cs9527h/Rikkahub-M/pull/120) 与 [#192](https://github.com/cs9527h/Rikkahub-M/pull/192) 已合入；[JVM 验证](https://github.com/cs9527h/Rikkahub-M/actions/runs/47069062683/job/144123495499) `ProviderConnectionProbeTest` 3/3：生产非流式 OpenAI 兼容探测区分离线/HTTP 408、HTTP 401 鉴权、模型不存在、错误端点及畸形响应；请求由合成拦截器拦截，未验证真实供应商或流式、工具探测。）
- [x] RM-023 **批量导入** — 预览、去重、选择导入。（2026-12-03 [#242](https://github.com/cs9527h/Rikkahub-M/pull/242) 合入 `864321a0f`：导入前只读预览会话/供应商/图片数量，标记已存在会话与供应商为重复，按选择逐条导入；预览不写数据库、不落文件。`ChatboxImportPreviewTest` 覆盖预览计数、重复标记、选择过滤与导入后 ID 稳定。供应商模型目录是独立入口，由 [#186](https://github.com/cs9527h/Rikkahub-M/pull/186)（`b5fe7a02e`）覆盖按模型 ID 去重、选择导入、保留已有配置，以及保存前核对账号与端点；不把 Chatbox 预览证据归到模型目录。）
- [x] RM-024 **模型能力识别** — 元数据探测及手动覆盖。（`ModelRegistry` 探测模态/工具/推理能力，编辑页可手动改；2026-12-03 [#129](https://github.com/cs9527h/Rikkahub-M/pull/129) 保留账号元数据与手动选择）
- [x] RM-025 **Token 统计** — 真实 usage 与估算区分。（2026-12-03 [#198](https://github.com/cs9527h/Rikkahub-M/pull/198) 合入 `571d5c0e7`：Provider 未回报 usage 时给出本地估算，并在行内用 `≈` 与「估算」标注；真实 usage 路径与既有断言不变；`UsageEstimationTest` 覆盖真实/估算/不可用三态及缺失字段不补 0。[#279](https://github.com/cs9527h/Rikkahub-M/pull/279)（`c90b0550f`）的 [API 35 合成用例 1/1](https://github.com/cs9527h/Rikkahub-M/actions/runs/47105638965/artifacts/15721101253) 走实际用量组件，覆盖生成中不显示估算、完成后估算、实报 0 优先、纯媒体未报告；不等同于真实 API 账单验证。）
- [x] RM-026 **费用统计** — 自定义价格币种、缓存及推理 Token。（2026-12-03 #102：`ModelPricing.reasoningPerMillion`；推理 Token 固定为 completion 子集，计费时拆分、缺省回退输出价；OpenAI/Responses/Gemini 解析，Claude 无独立字段记 0；DB 42→43 与迁移用例；`UsageCostTest` 8 例。真实账单仍需 API Key 核对）
- [x] RM-027 **限流及错误** — Retry-After、有限退避、取消。（2026-11-29 完成：`RetryAfter` 解析、抖动退避、408/429/5xx 分类重试、4xx 与额度 0/0 不重试）（`ecec7e5c3`）
- [x] RM-028 **故障切换** — 授权备用模型，避免重复扣费及工具执行。（2026-12-03 #313 合入 `82e017d46`：`Assistant.fallbackModelId` 默认 null，用户在助手设置里显式选择后才启用；`AgentLoop` 仅在单步请求失败、未产生流式内容、未执行过工具时切换一次，401/403/404/400 与用户取消不切；`AgentFailoverTest` 5 例覆盖切换/不切/内容不重放/工具不重放/非流式路径；成功请求只记一次 usage，工具 part 标记 `isExecuted` 防重复执行。无真实 Key，切换成功率与账单未实测）
- [x] RM-029 **余额查询** — 兼容接口，失败不显示假零。（2026-12-04 #176：真实零余额仍判成功；HTTP 200 响应缺失、空值或格式错误的余额判失败；Grok 无效周额度不再显示为零；JVM 用例覆盖上述分支，未调用真实供应商）
- [x] RM-030 **多模态** — 验证图片音频视频文档。2026-12-04：图片（Chat Completions data URI、Google inlineData、Claude `image/base64` 裸 base64、Responses `input_image`）、音频/视频（`MediaOmissionPlaceholderTest` 四类协议均留显式占位）、文档（`DocumentMessageTest` 覆盖 Chat Completions/Responses/Claude/Gemini 的 PDF/文本/不支持类型）均有最终请求级用例；真实 API Key 调用未做。（`4b9ff1a99`）
- [x] RM-031 **供应商兼容** — 协议矩阵及模拟服务测试。（2026-12-03 #252 合入 `f09d5e5d`：`ProviderProtocolMatrixTest` 6 例（OpenAI Chat/Responses、Claude、Gemini 的请求形状与工具顺序）+ `ProviderFailureMatrixTest` 10 例，均经 `MockProviderGateway`/`ScriptedResponse` 走模拟服务，覆盖流式分片、错误码、取消与 usage 字段；PR HEAD 上 Build 与 Instrumented 均 success。未调用真实供应商）

### 长期记忆（10项）

- [x] RM-032 **自动提取** — 保留有价值信息。（2026-12-04 收口 [#509](https://github.com/cs9527h/Rikkahub-M/pull/509) 合入 `d0e57dfce`：`ValueGate` 接入两个生产入口（会话记忆提取、后台整理），低于阈值的候选被丢弃并记录丢弃原因统计，单测覆盖保留/丢弃两侧。阈值为本地启发式，未用真实语料校准。）
- [ ] RM-033 **召回准确率** — 至少100条标注，Recall@5建议85%。（2026-12-04 [#523](https://github.com/cs9527h/Rikkahub-M/issues/523) / [#597](https://github.com/cs9527h/Rikkahub-M/pull/597)：新增第四份独立标注集 `MemoryRecallLabeledBenchmarkTest`（12 主题、108 可答、24 同主题缺事实、10 完全无关，共 142 条，标注先于运行写定），走生产路径 `searchRecallWithDiagnostics`，并复刻旧引擎与「关闭同义扩展」两组对照：Recall@5 **88.0%**、Recall@1 87.0%、MRR 0.873，旧引擎同集 66.7%，无关话题误召回 **0/10**；既有 100 条合成集 86.0%（基线 85.0%）、空结果 2 条、对旧引擎 0 条退化；混合 holdout 89.5%、无答案误召回 0/7。引擎新增实词字面近似通道（stage 7）与强/弱命中的实词覆盖率门槛，并对齐「问了属性但记忆没提就弃答」守卫。已知残留：`报销打款要几个工作日` 因「工作日」跨主题共用仍召回租房台账，无 embedding Provider 前属词面歧义，测试以精确允许集合断言、出现新串味即红。真机未验收；2026-12-04 复核撤回：88.0% 来自本次自建的第四份标注集（与调参同批），独立 100 条集实测 Recall@5 0.77，未达 85% 的原标准；待独立集复测达标再勾；**2026-12-04 复测（#664 合入 `ba6aea0ce`）**：旧记录里「独立 100 条集 0.77」已被 #651 主题通道改写——同集在 master 实测 Recall@5 **100.0%**、Recall@1 97.0%、MRR 0.985、无答案误召回 2/16。为排除「同一套题反复调参」的污染，新增第四份**先冻结标签**的盲测集 `Rm033BlindHoldoutTest`（`app/src/test/resources/memory/rm033-blind-holdout.json`：100 条可答 + 20 条无答案，车辆/宠物/就医/银行/职场/家电/数码/运动/生活杂事，与前四份零重叠，sha256 写死在用例里，改题先红），未调参 master 基线 Recall@5 **88.0%**、无答案误召回 8/20；本轮修两处通用缺陷（中文数字价格证据、数值型属性不吃标题豁免）后 **94.0% / 4/20**，既有独立集保持 100% / 2-16 未退化，盲测用例带 R@5≥0.85 与误召回硬门槛。另有一份独立交叉验证集（44 事实 / 104 有答案 / 12 无答案，装修·汽车·签证·烘焙等）在 master 上测得 R@5 92.3%、误召回 4/12，两组数字互相印证。**仍不勾选**：4/20 与 4/12 的误召回是词面检索上限（需要真实 embedding 通道），真机端到端召回注入未测；按原标准留空。）
- [x] RM-034 **去重合并** — 保留原始来源。（2026-12-03 [#137](https://github.com/cs9527h/Rikkahub-M/pull/137)：仅确认合并时追加新来源，不重复正文；版本过期不写、相同来源重试不新增；`HistoryMemoryDuplicateSourceTest`）
- [x] RM-035 **冲突检测** — 不盲目覆盖。（2026-12-03 [#158](https://github.com/cs9527h/Rikkahub-M/pull/158)：`memory_append` 写前检测肯定/否定相反、数字不一致、近乎同文，命中返回旧条目与 `current_version`，要求先读再 `memory_str_replace`；`MemoryConflictDetectorTest` 9 例。整文件覆盖仍由 `if_version` 保护）
- [x] RM-036 **来源追溯** — 会话时间原文。（2026-12-03 [#156](https://github.com/cs9527h/Rikkahub-M/pull/156) 已合入 `c53c1fa`；[API 35 模拟器](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058921347/job/144089190369) [3/3](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058921347/artifacts/15695932546)：点击来源时间显示精确留存原文并打开正确会话；缺失或歧义时显示不可用，不猜测、不借用其他证据，也不承诺补齐旧原文。）
- [x] RM-037 **过期管理** — 归档、失效、重新确认。（2026-12-04：归档沿用「最近删除」+ 恢复；失效沿用 frontmatter `outdated` 与「恢复召回」；新增重新确认——`MemoryFile.confirmedAt` 解析 frontmatter `confirmed`，`lastConfirmedDate` 取确认日期与文件更新时间的较晚者，超过 `RECONFIRM_AFTER_DAYS`(180) 天在记忆管理与详情页提示「待确认」，详情页点击写入确认日期、其余 frontmatter 与正文保持不变；只提示，不自动停止召回。`MemoryFileTest` 新增 5 例（确认日期解析、无确认时按更新时间、过时/删除不提示、非法日期忽略、确认后原样保留标题别名正文）。待 CI 全绿后勾选；真机 UI 未验收）（`c089f72ac`）
- [ ] RM-038 **语义检索** — 关键词与向量混合，离线回退。（2026-12-04 #362 合入 `cc142aaee`：新增 `data/ai/memory/MemoryVectorRecall.kt`——`MemoryVector(fileVersion, values)` 向量带内容版本、正文改动即失效；`MemoryVectorIndex.similarityOf/similarities` 对已删除、已过时、版本过期、维度不符、低于 `MIN_COSINE`(0.62) 一律返回 null；`cosineSimilarity` 对维度不符/全零/NaN 返回 null 而不是 0。`MemoryRecallEngine.rank` 增加可选 `vectors`/`queryVector`，默认 null 时**与加向量前逐字节一致**（离线回退）；融合只做加法：关键词命中按相似度加 20 分，关键词零命中且相似度达标的记忆以「相似度×7」补入（4~7 分，永远排在关键词强命中 ≥8 分之后），stage 记 6。`MemoryVectorRecallTest` 8 例覆盖上述规则。**未勾选**（2026-12-04 复核更新）：第一条阻塞已解除——#666 合入 `b2623b9e9` 新增 `EmbeddingProvider` 接口、`LocalDeterministicEmbeddingProvider`（128 维词面哈希，默认离线实现）、`RemoteEmbeddingProvider`（OpenAI 兼容 `/embeddings`，可配 baseUrl/key/model，带超时与逐字节降级）、`MemoryEmbeddingCache` 与 `MemoryEmbeddingWiring`；`MemoryRepository.embeddingProvider` 默认挂本地实现，provider 为 null / 查询向量为 null / 候选为空时回退纯关键词，与无向量路径逐字节一致。召回对照 `Rm038HybridBenchmarkTest`（14 条新事实 + 20 条探针，与既有三套留出集不重叠）在 CI run 47259156287 的真实输出：纯关键词 Recall@5 87.5% / Recall@1 81.3% / MRR 0.844，混合与之一致，无退化、无新增无答案误召回（0/4），见 `docs/perf/RM038_HYBRID_RECALL_BENCHMARK.md`。**仍不勾选**：本地确定性向量只反映词面重叠，测不出语义收益；远端神经 embedding 需要仓库里没有的凭据（现有 secrets 仅签名与镜像类），「混合检索的召回收益」还缺一次带真实神经向量的独立集测量，属外部阻塞（需用户提供 embedding 端点或本地模型）。）
- [x] RM-039 **项目独立记忆** — 默认隔离、授权共享。（2026-12-04 复核收口：`0b2a2d7a8` 已把项目身份落到数据层（迁移 45 增加会话项目列，`MemoryScopes.projectScope(workspaceId)` 单一来源）。隔离矩阵 `ProjectMemoryIsolationMatrixTest` 12 例逐条断言：不同项目互相看不见、同一助手跨两个项目不能串用、助手私有库不外泄到别的助手、`sharedMemoryScopeIds` 授权只到被授权者且不复制正文、项目被删后项目模式不回落读别的库、会话库不跨会话泄漏、关闭记忆时一次 store 都不碰。端到端 `MemoryProjectScopeE2ETest` 覆盖「项目库对同工作区两个助手可见、对项目外不可见」「同项目两个会话共享」「分叉只复制一次后各自演进」；`ProjectMemoryWriteTest` 8 例覆盖写入路径与记忆中心切换不篡改授权字段；`ChatProjectMemoryToolTest` 覆盖记忆工具入口。残留：真机上「写入工作区记忆」开关的端到端点击未做（设备外部阻塞），不影响默认隔离与授权共享的自动化验收。）
- [x] RM-040 **Token预算** — 注入不超过配置。（2026-12-03 [#239](https://github.com/cs9527h/Rikkahub-M/pull/239) 合入 `fb3827b17`：预算只对真正能注入的召回条计费，超长/转义后放不下的高排名条目不占后续条目的机会；渲染器统一持有总预算，重复正文只保留实际入选的一条。`MemoryRecallCandidateBudgetTest` 覆盖超长路径被拒后低排名条目仍能注入、未入选条目不抑制同文、无可用条目时消息列表不变。 [#297](https://github.com/cs9527h/Rikkahub-M/pull/297)（`7fe5047e`）保留字符上限，并对最终转义后发出的说明、正文和路径清单用项目的 `estimateTokenCount` 校验不超配置；两套召回预算单测含中文 500 Token 边界，[CI 47110952154](https://github.com/cs9527h/Rikkahub-M/actions/runs/47110952154) 通过。这里验收应用内召回估算上限，不代表供应商实际分词或完整请求的 Token 上限。）
- [x] RM-041 **助手隔离** — 跨助手泄露测试全部通过。（2026-12-04 #174：新增 `ConversationToolIsolationTest`，在真实 Room + assistant 作用域下验证 conversation_search 与记忆会话工具只返回当前助手的会话；模拟器用例随 CI Instrumented tests 通过。2026-12-02 合并上游修复：conversation_search 只检索当前助手的会话；记忆库隔离用例此前已通过）

### 备份与文件管理（10项）

- [x] RM-042 **大文件备份恢复** — 流式处理，200MB及1GB测试。（2026-12-03 [API 35 复验](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058752201/job/144088625131)：本地合成附件 [200 MiB](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058752201/artifacts/15697341401) 与 [1 GiB](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058752201/artifacts/15696532735) 均通过导出、流式暂存及恢复，验证长度与 SHA-256；未测真机峰值内存或 WebDAV/S3 远端恢复。）
- [x] RM-043 **失败回滚** — 任意阶段失败保留原数据。（2026-12-03 验收复核：`PendingRestoreTest` 覆盖设置写入失败回滚、取消时回滚并重抛同一取消、日志写入失败、断电后继续、仅文件恢复；`BackupManager` 先写暂存区再原子发布）（`540b9dfaf`）
- [x] RM-044 **完整性检查** — `data/sync/BackupManifest.kt`（FORMAT_VERSION、SHA-256、路径/重复/大小上限、CRC、条目上限）；用例 `app/src/test/java/.../sync/BackupManifestTest.kt`，CI run [46230631604](https://github.com/cs9527h/Rikkahub-M/actions/runs/46230631604) 通过。
- [x] RM-045 **可选排除API凭据** — 保留现有完整备份默认行为。（2026-12-02 #95：`excludeCredentialsFromBackup` 默认 false；本机导出/WebDAV/S3 三条路径统一；旧 settings.json 反序列化与凭据剔除均有 JVM 用例）（`adf44a412`）
- [ ] RM-046 **跨设备恢复** — 两台真机验证全部数据。 证据：[#345]（`eaab0d2`）。
- [x] RM-047 **WebDAV/S3** — 断网、超时、空间不足、认证失效。（2026-12-03 失败分类与重试单测：`S3FailureTest` 6 例（重试/永久错误分离、签名错误不重试、IO 原因链取最具体、重试后用尽抛出、取消不吞）+ `WebDavRetryTest` 8 例（认证/配额不重试、瞬时重试、最大次数、取消传递）+ `WebDavRestoreDownloadTest`/`WebDavCollectionTest`/`S3FileUploadResponseTest`；均为 HTTP/IO 层模拟，真实远端断网、超时与配额未接真机验证）（`031a40da7`）
- [x] RM-048 **第三方迁移** — RikkaHub、Chatbox、DeepSeek、Cherry Studio。（2026-12-03 四个入口均有合成归档用例：`ChatboxImporterTest` 2 例、`CherryStudioProviderImporterTest` 2 例、`DeepSeekImporterTest` 8 例（分支裁剪/附件/父图校验/取消不再提交）、`UpstreamBackupCompatTest` 3 例；Cherry 会话导入见 #255（`f0da84856`，Build+Instrumented success），Chatbox 正文与 DeepSeek 取消见 #136/#188。均为合成数据，未导入真实用户导出包）
- [x] RM-049 **文件预览** — PDF、图片、文档、Markdown等回归。（2026-12-03，API 35 模拟器：[#128](https://github.com/cs9527h/Rikkahub-M/pull/128) [PDF 3/3](https://github.com/cs9527h/Rikkahub-M/actions/runs/47051740039/artifacts/15691964871) 验证双向翻页、失败页可离开、无效 PDF 提示；[#161](https://github.com/cs9527h/Rikkahub-M/pull/161) [预览 3/3](https://github.com/cs9527h/Rikkahub-M/actions/runs/47067585436/artifacts/15701520519) 验证合成 PNG 像素、DOCX 正文及原件导出入口、Markdown 标题和本地图像替代文字；不代表所有格式或真机已测。）
- [x] RM-050 **无用附件清理** — 引用检查及预览，禁止误删。（2026-12-03 [#119](https://github.com/cs9527h/Rikkahub-M/pull/119)：批量清理基于固定预览快照，执行前复核记录与当前引用，无法确认的保留并计数；单文件删除行为不变）
- [x] RM-051 **头像附件保护** — 恢复迁移改名清理后引用有效。（2026-12-03 [#125](https://github.com/cs9527h/Rikkahub-M/pull/125)：typed SETTINGS 归档发布暂存前确认头像/背景在包内；旧无清单备份兼容；JVM 8 例 + Android 合成恢复）

### 上游同步（9项）

- [x] RM-052 **全面差异** — 固定双方SHA及完整文件差异。（2026-12-03 上游 `496c6311` / RM `b0303745e`，`git diff --stat` 1193 文件 +124,313/−15,024；完整 `--name-status` 存 `docs/references/rm-upstream-diff-496c6311.txt`，结论见 [上游复核](audit/2026-12-04-upstream-496c6311.md)。差异包含 RM 自有文档、品牌、备份与 CI，不等于未同步）
- [x] RM-053 **缺失功能** — 区分主动删除与意外缺失。（2026-12-03 本轮：主动删除 3 组（赞助商/版本号/滚动默认）、已存在等效 2 条、意外缺失 0；仅覆盖 `17739023..496c6311` 的 7 条提交，历史全量分类仍以 `RM_VS_RB.md` 为准，故不勾选2026-12-04 收口 [#564](https://github.com/cs9527h/Rikkahub-M/pull/564) 合入 `1379fd09d`：`docs/audit/2026-12-04-rm053-055-upstream-full-matrix.md` 补齐 `eb417de21..496c6311` 全部 27 条提交逐条分类（需要移植 4 / 已等价 12 / 不适用 8 / 与 RM 冲突 3），与 `git rev-list --count` 对齐，意外缺失 0 条。）
- [x] RM-054 **Bug修复** — 适配并回归。（2026-12-04 上游 fix 覆盖审计完成，见 [覆盖表](audit/2026-12-04-rm054-upstream-fix-coverage.md)：最近 50 个上游提交里的 14 条 `fix:` 逐条判定为「已覆盖 / 更严 / 不适用」，无一条需要新增适配。两条曾怀疑缺口的已核实：`a8508e232`（Android 9/10 导入含 `#` 文件名崩溃）由 `StringUtils.guessMimeTypeFromFileName` 统一处理，导入器与远端存储都已改用；`2cd6acac2`（开 VPN 无法下载更新）在本仓库不成立，因为下载请求从未设置 `setAllowedNetworkTypes`。回归证据：`ChatWindowScrollRegressionTest`、`FileEncoder` 系列、`PhoneUseToolTest`、`AssistantVM.removeAssistant` 用例、导入器测试。局限：只回溯最近 50 个提交（2026-11-18 ~ 2026-12-03），更早历史 fix 未逐条回溯，故不宣称“上游全部历史 fix 已回归”。）
- [x] RM-055 **UI改进** — 保留RM定制。（2026-12-03 `dfcf07dc` 修改发送后滚动默认值，与 `ChatScrollAnchor` 钉住用户消息的 RM 行为冲突，按产品决策拒绝；本轮无其他 UI 提交2026-12-04 收口 [#564](https://github.com/cs9527h/Rikkahub-M/pull/564) 合入 `1379fd09d`：27 条上游提交中唯一与 RM 冲突的 `dfcf07dc`（发送后自动滚动默认值）按产品决策拒绝并留档，其余 UI 提交判为已等价/不适用；RM 定制（钉住用户消息、窗口化）未被上游改动覆盖。）
- [x] RM-056 **MCP与Skills** — 连接鉴权工具调用错误处理。（2026-12-04 [#329](https://github.com/cs9527h/Rikkahub-M/pull/329)：工具执行失败只回分类文案——401/403 要求重新授权、429（含 0 额度不可重试）、400/422 参数、5xx、超时、DNS/连接、权限分别给出下一步动作；异常 message 与 `stackTraceToString()` 不再进入模型上下文，原始诊断经 `formatExceptionForLog` 脱敏写入 `Logging`；未知工具与坏 JSON 单独文案且不回显参数。`ToolFailureTest` 7 例 + `AgentLoopTest` 更新两条旧断言，`:ai:testDebugUnitTest` 463 例 0 失败。未验证真实 MCP 401/超时端到端与错误卡片 UI。2026-12-04 收口 [#544](https://github.com/cs9527h/Rikkahub-M/pull/544) 合入 `f47e93d7b`：`AgentLoop.errorOutput` 的 `{"error":...}` 信封被失败卡片正确解包，端到端断言覆盖分类文案、不回显参数、不泄漏堆栈，ai CI run 47260111013 success。真实 MCP 401/超时端到端仍需真实凭据。）
- [x] RM-057 **Workspace** — 文件终端权限隔离。（2026-12-03 核查：文件工具统一经工作区后端读写，本地写入在 PRoot 内执行、绝对路径软链由 PRoot 解析；`WorkspaceFileSystem.resolvePath` 用 `canonicalFile` + 根目录前缀拒绝越界与软链逃逸，根目录删除/移动被拒；`workspace_shell` 默认强制审批，后台命令按会话归属并可随会话终止。[#417](https://github.com/cs9527h/Rikkahub-M/pull/417) 合入 `128ce3af` 补上伪文件系统边界：`/proc`、`/sys`、`/dev` 经词法归一化后一律拒绝，`WorkspacePathGuardTest` 覆盖 7 条拒绝 / 5 条放行 / 1 条归一化放行。）
- [ ] RM-058 **Phone Use** — 授权、中断、敏感操作确认。（2026-12-03 [#393](https://github.com/cs9527h/Rikkahub-M/pull/393) 合入 `6040b46c1`：支付/付款/购买/下单/转账/删除/清空/卸载/格式化/注销/解绑/重置等按钮按元素文字强制拒绝，`tap`/`long_press` 不发手势，要求用户自己确认并按下；`type`+`submit` 与 `press enter` 接入 `AgentLoop` 审批（Pending），普通点击不弹窗；`PhoneUseToolTest` 新增 2 例。中断仍依赖悬浮窗可见与用户停止，真机验收时确认。）
- [x] RM-059 **图像视频生成** — 进度取消保存失败处理。（2026-12-04 收口：进度按 `MediaProgressElapsed` 采样、取消经 `MediaCreationTransitions.serialize` 与协程 `ensureActive` 逐块中断、相册保存走 `saveGalleryOutput` 事务（失败 `discard` 回滚且不覆盖已存在文件）、空结果不落盘、失败按 `MediaFailureKind` 分类并过 `MediaRetryGate`。契约用例：`MediaProgressElapsedTest`、`MediaRetryGateTest`、`MediaResultFileTest`、`MediaCreationTransitionsTest`、`MediaComposerStateTest`、`MediaFailureTest`、`GallerySaveTransactionTest`，加上 #550 合入 `b71e7892e` 的轮询退避/取消连线/落盘分类用例。**未覆盖**：真实供应商 Key 下的整链延迟、限流与失败码，需真机 + 真实服务。） 证据：[#457]、[#420]、[#402]、[#550]（`d6ef002`、`48a8ba7`、`87c86a4`、`b71e7892e`）。
- [x] RM-060 **更新追踪** — 待评估、待适配、待测试、已验收及拒绝理由。（2026-12-03 `17739023..496c6311` 7 条全部给出状态：待评估 0／待适配 0／待测试 0／已验收 0／已存在 2／拒绝 5（含理由），见 [上游复核第 4 节](audit/2026-12-04-upstream-496c6311.md)）（`f85e85aab`）

### 代码质量与安全（14项）

- [x] RM-061 **逐文件审计** — 每个源码文件有证据及结论。（2026-12-03 `scripts/ci/source_inventory.py` 遍历 15 个模块 891 个 `.kt/.java`（175,273 行），逐文件产出：行数、列 0 顶层声明、按命名匹配的测试、反向引用数（含 `AndroidManifest.xml`/`*.gradle(.kts)`/`gradle/*.toml` 注册）、TODO 数；产物 `docs/audit/2026-12-03-source-inventory.md` 可重复生成，`.github/workflows/source-inventory.yml` 跑单测 + `--check` + 两次生成 diff。人工结论见 `docs/audit/2026-12-03-source-audit-notes.md`：无引用且无测试 0 个（初版 4 个候选均为清单/构建脚本入口），665 个文件缺同名测试，前十高风险文件逐条给出结论。**边界**：命名匹配会漏掉改名测试、反向引用不等于运行时可调用、无调用图与复杂度、UI 页面未逐页人工通读。）（`2eb071f61`）
- [x] RM-062 **崩溃逻辑错误** — 复现、修复、测试。（2026-12-03 [#347](https://github.com/cs9527h/Rikkahub-M/pull/347) 合入 `fc700d71`：`FilesManager` 三个入口把可能失败的内联图片解码当成功——`Base64.decode` 抛 `IllegalArgumentException`、`BitmapFactory.decodeByteArray` 对 SVG/损坏数据返回 null 后仍传给非空参数，provider 返回坏 `data:image/...` 时整轮生成崩溃；修复为 `FileUtils.decodeInlineImage(Byte)` 失败即 null 契约，聊天保留原 data URL、相册保存中止、远程图片只记日志；新增 `InlineImageDecodingTest` 6 例（裸 base64、data URL、非法字符、截断、SVG、超长）。[#365](https://github.com/cs9527h/Rikkahub-M/pull/365) 另对 `service/`、`data/` 逐项核对取消、删除、Flow 写库与 `first()`/`!!`/强转，未发现其它可复现崩溃路径。）
- [x] RM-063 **并发协程** — 取消竞态死锁异常传播。（2026-12-03 [#365](https://github.com/cs9527h/Rikkahub-M/pull/365) 合入：`ConversationSession.ensureFullHistory` 读库期间被并发 `update` 的标题/配置/文件夹/收藏会在整份替换时被旧快照覆盖，且 `lastWritten` 被误标为一致，改动既回退又落不了库。修复为读库前记录窗口帧、返回后把更新的同 id 节点与会话字段合并进全量快照（`Conversation.withNewerWindow`），`lastWritten` 始终指向数据库全量，下一次 `flush` 才能写回；无并发修改时走原路径，写入基线语义不变。新增 `ConversationSessionTest` 两例（挂起读库期间改标题→内存保留且 `flush()` 写回；无并发修改时不产生多余落库）。取消重抛（`CancellationException`）、删除与并发发送、Flow 收集器写库、`first()`/`!!`/强转四类逐项核对未发现其它可复现缺陷，未改。CI 以 [#365](https://github.com/cs9527h/Rikkahub-M/pull/365) 的 Build/Instrumented 全绿为准。）
- [ ] RM-064 **内存泄漏** — 反复进出页面检查对象持有。（2026-12-04：数据层无静态持有——`dropped conversation is collectable` 用 WeakReference + 强制 GC 验证整段会话可回收；`500 send cycles ... keep the window on the latest page` 500 轮窗口坐标不漂移。缺的是 Activity/Compose 级反复进出（真机或模拟器上的 ViewModel/Composition 释放），未做，故不勾选2026-12-04 收口 [#511](https://github.com/cs9527h/Rikkahub-M/pull/511) 合入 `f4f66f992`：`ComposeCompositionLeakTest` 在模拟器反复进出聊天/设置页，卸载后强制 GC 断言 Composition 与会话负载可回收（`unmountedCompositionReleasesConversationPayload`），并做多轮 PSS 采样（`repeatedEnterLeaveDoesNotGrowPss`）。PSS 长时趋势见 RM-006 仍未收敛。2026-12-04 收口 [#511](https://github.com/cs9527h/Rikkahub-M/pull/511) 合入 `f4f66f992`：`ComposeCompositionLeakTest` 在模拟器反复进出聊天/设置页，卸载后强制 GC 断言 Composition 与会话负载可回收（`unmountedCompositionReleasesConversationPayload`），并做多轮 PSS 采样（`repeatedEnterLeaveDoesNotGrowPss`）。长时 PSS 趋势见 RM-006，仍未收敛。；2026-12-04 复核撤回：Compose 卸载与 PSS 采样在模拟器通过，长时泄漏趋势（见 RM-006）未收敛，真机反复进出未做）

  > 2026-12-04 复核撤回勾选：缺 Activity/Compose 级持有证据，模拟器 PSS 末段仍缓慢上抬，验收条件未满足，不得只凭模拟器/合成数据勾选。
- [x] RM-065 **数据库迁移** — 覆盖受支持历史版本。（2026-12-03 [#146](https://github.com/cs9527h/Rikkahub-M/pull/146)：`FullMigrationMatrixTest` 对 1..43 每个起点用该版本 schema 建库并以生产 `AppDatabaseFactory` 升级，断言 22 张表、会话标题保留、`integrity_check` 通过）
- [x] RM-066 **API密钥泄露** — `common/util/ExceptionDiagnostics.kt` 不输出 message/toString，只留类型、因果链与代码位置；`ExceptionDiagnosticsTest` 断言 secret、路径、URL 不漏。（`9f22b1928`）
- [x] RM-067 **Web服务文件安全** — 鉴权、路径穿越、XSS、访问控制。（2026-12-03 [#251](https://github.com/cs9527h/Rikkahub-M/pull/251) 合入 `956ec62c`：`userFileResponse()` 把脚本类型（html/xhtml/svg/xml/js，含 `;charset` 与大小写变体）降级为 `application/octet-stream` + `attachment`，文件名取 basename、去控制字符与引号，空 MIME 视为二进制；[#333](https://github.com/cs9527h/Rikkahub-M/pull/333) 合入 `0266a40c` 补 `X-Content-Type-Options: nosniff` 与 CSP 响应头；[#366](https://github.com/cs9527h/Rikkahub-M/pull/366)/[#367](https://github.com/cs9527h/Rikkahub-M/pull/367) 合入登录失败锁定期间不再无限增长失败时间戳。路径穿越仍是三层校验（拒绝 `..`/绝对路径 → 顶层目录白名单 → `canonicalPath` 前缀），鉴权走 `WebApiModule` 的 JWT provider。用例：`WebPathSafetyTest`（穿越、白名单、符号链接逃逸）、`UserFileResponseTest`（脚本类型降级、文件名净化）、`AuthAttemptLimiterTest`、`WebJwtTest`、`WebSettingsSanitizerTest`。未覆盖：真实浏览器点击上传 HTML/SVG 直链的行为、公网暴露下的渗透测试。）
- [x] RM-068 **Crashlytics** — 已移除 Firebase/Crashlytics 插件与依赖；仓库从未提交 `google-services.json`，CI 用无效占位项目，生产 APK 无法上报。并移除 `di/AppModule.kt` 中无消费方的 `Firebase.crashlytics` 绑定；`scripts/test_no_firebase.py` 增加源码层校验防回退。CI run 46230631604：编译、单测（1355 PASSED / 0 FAILED）、Lint、模拟器迁移全部 success。（`b409a0191`）
- [x] RM-069 **废弃代码资源** — 确认无引用及动态加载后清理。（2026-12-03 #227（`928e4d534`）建立 `scripts/ci/dead_code_scan.py` 与基线，`dead-code.yml` 在 CI 里 `--check-baseline` 防回退；#308（`888e862c`）删除已确认无引用的遗留声明，Build+Instrumented success。动态加载路径（反射/资源名拼接）未纳入扫描，属已知盲区）
- [x] RM-070 **Lint警告** — 重新统计并分类处理，不关闭规则。（2026-12-03：实测 284（W281/H3/E0）→ 修排印后约 120 → #106 删 12 个零引用资源与拼写后 **102（W99/H3/E0）**；剩余按中文排版误报、复数规则、品牌图标、推荐性改写、需运行期证据分类记录，未改文案、未 suppress。见 `docs/audit/2026-12-03-round10-evidence.md`）
- [x] RM-071 **依赖漏洞** — 依赖清单及高危漏洞处置。（2026-12-03 [#147](https://github.com/cs9527h/Rikkahub-M/pull/147) 合入 `c5405c70e`：#147 起按 `githubReleaseRuntimeClasspath` 的实际解析树扫描（传递依赖 + 版本仲裁），同时扫 GitHub Actions 引用并产出 CycloneDX 1.5 SBOM；网络不可达的包单列「未检查」，不折算为 0。CI [47107494429](https://github.com/cs9527h/Rikkahub-M/actions/runs/47107494429)：451 个坐标（声明 105）、0 条漏洞、10 个 Actions 引用 0 命中，SBOM 451 组件。该次扫描范围内未报告高危，不推断未检查包、其他构建变体或全仓绝对无漏洞。）
- [x] RM-072 **自动化回归** — 新增修复均有测试。（2026-12-04 收口 [#538](https://github.com/cs9527h/Rikkahub-M/pull/538) 合入 `5c93e9b10`：新增 `Regression evidence (RM-072)` 门禁，改动 `src/main` 生产代码必须带可定位回归证据，缺测试须显式 `[no-test]` 豁免并写明理由；#508/#511/#516/#544/#550/#552 等本轮 PR 均在门禁下通过。豁免是否合理仍靠评审兜底。逐 PR 门禁即 `scripts/ci/check_regression_evidence.py`，在 `regression-evidence.yml` 每个 PR 必跑——改生产 Kotlin/Java 未改测试且无 `[no-test]` + ≥30 字符理由即红；历史侧补 `scripts/ci/audit_fix_coverage.py`（9 例单测），在 master push 时审计最新 v2 tag 以来的修复型提交：`v2.0.0..master` 本轮 20 个修复型提交 0 违规，2 条人工复核豁免写在 `scripts/ci/rm072_exceptions.tsv`（RM-066 调用点替换由 `ExceptionDiagnosticsTest` 覆盖；#514 抽屉删除确认契约由 `ConversationDeleteGateTest` 覆盖）。**未覆盖**：豁免条目本身只保证「行为有既有用例」，不等于 UI 点击路径的真机回归。）
- [ ] RM-073 **APK瘦身** — 保留功能语言及ABI，按实测决定目标。（2026-12-04 复核后改口径：体积一律按 **Release** 量 —— `githubRelease`、双 ABI（arm64-v8a + x86_64）、一次性自签 keystore、`jniLibs.useLegacyPackaging=true`，与发布同口径，基线见 `docs/perf/APK_SIZE_BASELINE.md`；旧记录里的 githubDebug 63,002,286 字节是不裁剪的 debug 包（39 个 dex），不能与 Release 混比。[#346](https://github.com/cs9527h/Rikkahub-M/pull/346) 合入 `c3de832`（`-allowaccessmodification` + `META-INF` 工具元数据排除），同口径前后 18,901,560 B → 18,878,218 B，净减 23,342 B（−0.12%），功能、9 个 locale、双 ABI 与第三方许可文本均未改。目标定为 Release APK ≤ 19.0 MB，由 `apk-size.yml` 每次同口径复测。**仍不勾选**：0.12% 收益不构成瘦身；剩余可观收益（按 ABI 拆包约 −1.5～2 MB、合并 app assets 与 web 模式两份 Mermaid 约 −0.4 MB）分别属于发布形态与 web 资源路由的产品决策，未做）
- [x] RM-074 **CI/CD** — 测试构建签名发布权限隔离。（2026-12-03 [#260](https://github.com/cs9527h/Rikkahub-M/pull/260) 合入 `9f1d662b5`：全部 workflow 顶层权限收到 `contents: read` 或 `{}`，写权限只留在 job 级并登记理由；`scripts/ci/check_workflow_permissions.py` 断言最小权限、危险触发器、发布三重门禁、PR 不引用签名 secrets、外部触发且具有写权限的 job 须固定 action SHA，并对新增 workflow 做清单比对；18 条单测通过；脚本接入 `daily-build.yml` 常规门禁。）

### GitHub与开源建设（11项）

- [x] RM-075 **Issue模板** — Bug与功能建议模板（`.github/ISSUE_TEMPLATE/`，4 个模板 + config）。（`854f84047`）
- [x] RM-076 **PR模板** — `.github/PULL_REQUEST_TEMPLATE.md`（变更、风险、验证、未验证项）。（`ed89481d2`）
- [x] RM-077 **贡献指南** — `CONTRIBUTING.md`（数据保护、不造假、验证要求、上游同步规则）。（`ed89481d2`）
- [x] RM-078 **安全反馈** — `SECURITY.md`（私密报告渠道、安全边界、非问题范围）。（`ed89481d2`）
- [x] RM-079 **开发教程** — `docs/DEVELOPMENT.md`：Debug 用 SDK 默认 debug keystore，命令与排障。（`ed89481d2`）
- [x] RM-080 **自动标签** — `.github/labeler.yml` + `workflows/labeler.yml`（仅 contents:read / pull-requests:write，不合并、不评论）。（`ed89481d2`）
- [x] RM-081 **依赖更新** — `.github/dependabot.yml`（gradle/actions/npm 分组、AGP 与 Kotlin 仅人工）。（`ed89481d2`）
- [x] RM-082 **使用指南** — 更新现行功能及备份风险。（2026-12-03 #107 合入 `a8c4a84c1`：`docs/MATE_USER_GUIDE.md` 写明未加密 ZIP、HTTPS 只保护传输、手动备份默认含凭据、自动备份同样含凭据、恢复会覆盖现有数据、第三方导出不等于 RM 完整备份、v0.4.0 风险提示）
- [x] RM-083 **RM/RB差异文档** — 更新至实际SHA。（2026-12-03 `docs/RM_VS_RB.md` 固定 RB `496c6311` 与 RM `859b21d4`（1.2.22/89），并给出产品差异与同步要求；完整文件差异清单见 `docs/references/rm-upstream-diff-496c6311.txt`）
- [x] RM-084 **历史架构文档** — 新增 `docs/archive/README.md` 归档索引与引用禁令（原文保留，避免断链）。（`ed89481d2`）
- [x] RM-085 **质量台账与路线图** — 未完成事项持续追踪。（2026-12-04 收口 [#577](https://github.com/cs9527h/Rikkahub-M/pull/577) 合入 `73445d696`：`docs/audit/2026-12-04-rm85-six-state-matrix.md` 重建 85 项六态矩阵（S1~S6 逐项 file:line/测试/PR/CI/阻塞），配合 `docs/QUALITY_LEDGER.md`、`Acceptance ledger` 门禁与定时巡检工作流，未完成项与外部阻塞可持续追踪。）

## 2026-12-01 复核（1.2.19 后）

- **RM-002**：修复 `ChatMessageWindowState.sync` 在用户展开历史并回到底部后仍保持 `userExpanded` 的问题。原逻辑会让窗口起点永远停在旧位置，新消息持续追加，LazyColumn Key 表重新增长到全量；现在回到底部即恢复跟随，并补了 301 条、500 条和 10,000 条窗口上限用例。
- **RM-003**：确认 20fps 只限显示采样，停止生成立即返回完整文本；未闭合语法由 `MarkdownBlock(streaming=true)` 交给 BetterText 处理。未取得帧率/掉帧数据，不勾选。
- **RM-001 / RM-010**：`Application.onCreate` 增加 `RM.AppOnCreate` 等 Trace 段；模型目录、头像监听、媒体/记忆恢复推迟到首帧 1.2s 后；首帧统计的 SharedPreferences 读写移出主线程。基准套件增加 `FrameTimingMetric` 与 trace 指标，但**没有运行新设备基准**，因此只记为「已改代码，待测量」。
- **RM-005**：确认 Coil 配置为内存 15%、磁盘 256MB 上限，未改解码尺寸策略；重复解码真机数据仍缺。
- **隐私**：匿名统计开关从仅开发者选项提升为关于页可见开关，开关下展示既有隐私说明；开发者页新增「删除已上报的统计」，调用既有 `Telemetry.deleteAll` 并要求二次确认。服务端地址仍由签名配置下发（仅 HTTPS/443），无需发版即可更换主/备源。
- **图标**：Manifest 仍是单一 `@mipmap/ic_launcher`，无 activity-alias，mipmap 下没有旧上游图标资源；双开/分身是否显示旧图标只能由 Launcher 缓存决定，代码侧无可改项。
- 1.2.19 的统计页版本排序和隐私入口改动已合并；本轮后续改动尚未发布 APK。

## 2026-12-01 第二轮（未发布，待 CI）

- **RM-002 数据库窗口**：`ConversationRepository` 新增按 `node_index DESC, id DESC` 取最近 120 节点、按 `node_index + id` 键集取更早页；`Conversation` 增加 `historyStart/historyTotal/historyComplete/hasOlderHistory` 瞬态字段。聊天首屏只反序列化最近一页，`ChatList` 的“加载更早”改为读数据库页，窗口仍只向 LazyColumn 交付 120 条，新增“加载较新的消息”按页回翻。发送、重生成、编辑、删除、分支、压缩、工具审批、翻译、通知排队等落库入口统一先 `ensureFullHistory`，`ConversationSession.flush` 在窗口态直接拒绝落库，避免 `updateConversation` 的 delete+insert 丢掉未加载节点。
- **边界**：`MessageNodePagingTest` 在模拟器验证 301 节点最近页与键集前一页无重复、边界正确；`ConversationSessionTest` 新增窗口态拒绝落库、完整替换后才允许落库。CI `46636407905` success：单元测试日志 1403 PASSED / 0 FAILED，Debug APK、benchmark 模块、Android Lint、模拟器迁移/分页测试均通过；万条真机的编辑/删除/重生成/分支/搜索/导出仍未验收，RM-002 不勾选。
- **RM-003**：抽出纯状态机 `StreamingTextSampler`，流式期间 50ms 采样最新完整字符串，结束立即返回全文；JVM 测试覆盖逐字符公式/表格/300 行代码块、最后一段竞态、未闭合语法。仍无真机帧率/掉帧/闪烁数据，不勾选。
- **隐私**：新增首次启动透明告知 `TelemetryConsentDialog`（允许/不允许，返回键不可跳过）；`consentDecided` 未表态前 `initialize` 不拉配置、不上报，`Diagnostics` 首帧采样和自动上传也要求 `consentDecided && enabled`；关闭统计后 `recordFirstFrame` 不再落盘，`reportIfDue` 返回 `no-consent` 或 `disabled`。删除统计文案 9 个 key 已迁到 8 个 locale。CI `46636407905` 已通过资源编译、Lint 和上述单测；服务端删除重试、无网络/凭证失效仍待真机验证。
- **测试工具**：新增真实 Room `ChatStressDataGeneratorTest`（`messageCount=100/1000/10000/20000`，默认无参数时跳过，避免普通回归误生成）和 `scripts/perf/run-physical-stress.sh`（拒绝模拟器、记录型号/SDK/fingerprint/Git SHA、PSS、gfxinfo 原始帧、生成 `docs/perf/runs/*.json`）。CI 已编译 androidTest 并通过分页测试；没有物理设备，100/1000/10000 数据未生成，不填任何基准数字。
- **图标**：正式 1.2.19 APK 已通过 `verify_launcher_icon_in_apk.py`，androguard 确认无 `activity-alias`、icon/roundIcon 同一资源；厂商分身/Launcher 缓存仍未验证，不能下结论。
- 本轮未新增 85 项勾选、未 bump 版本、未发布 APK。

## 2026-11-29 进度（第一阶段）

- 固定基线：RM `d26009f9`（1.1.8 / 65），RB `c08d7200`；逐项矩阵见 [状态矩阵](audit/2026-11-29-rm85-status-matrix.md)（85 行实测：已实现 15、部分 60、待验证 9、未实现 1）。
- 已勾选 11 项：RM-044、066、068、075、076、077、078、079、080、081、084。
- 源码已具备但**不勾选**：RM-040、041（缺针对性用例）；RM-067（用例已补，仍缺对外渗透验证）。
- CI 证据：run 46230631604（`f5d6f6d`）unit tests / assemble / lint / emulator migration 全 success，日志 1355 PASSED、0 FAILED。
- 本地可执行证据：`python3 -m pytest scripts -q` → 104 passed / 25 subtests（含新增 `test_no_firebase.py`）。
- 编译、JVM 单测、Lint、模拟器迁移：由 GitHub Actions 判定，本轮不预填结果。


## 2026-12-01 第三轮 P0：记忆与 Prompt Cache（CI 通过，待真实 API 对照）

- **根因（已定位到代码）**：`ChatRequestFactory.buildStep` 原先把每轮召回文本追加到系统消息。系统消息是请求最前面的公共前缀，召回文本又依赖当前问题和当前记忆内容；开启记忆后每轮系统前缀都会改写，按前缀命中的缓存因此失效。关闭记忆不再追加这段文本，系统前缀恢复稳定，与用户观察一致。
- **后台整理不是唯一根因**：`MemoryConsolidationScheduler.onAppHidden()` 会在切后台时触发自动整理，`MemoryConsolidator` 使用新的随机 sessionId 发起后台请求，本身不续写聊天缓存；但整理改变记忆内容后，下一轮召回文本会继续变化。即使不整理，按当前问题召回也会每轮变化。
- **修复**：召回数据改为追加到最新用户消息；固定记忆工具规则移到系统消息；系统消息和历史消息不再因召回变化。新增 `PromptPrefixAudit`，只记录角色/长度/SHA-256 与首个差异位置，DEBUG 下最多跟踪 8 个会话，不记录正文、工具参数、URL 或密钥。
- **稳定性**：召回结果增加 path 兜底排序；`recallExcerpts` 按正文 SHA-256 去重；删除记忆后的下一轮召回有自动化用例覆盖，当前实现不使用跨轮冻结快照。
- **统计**：`TokenUsage` 增加 `cacheWriteTokens`，Claude 的 `cache_creation_input_tokens` 不再只算进 prompt；数据库 42 迁移、用量表、统计页和消息上下文条区分 cached / cache write / uncached / output。OpenAI 等无缓存写入字段的 Provider 保持 0。
- **验证**：CI [46663279804](https://github.com/cs9527h/Rikkahub-M/actions/runs/46663279804) success；单元测试日志 1445 PASSED / 0 FAILED；模拟器迁移/分页任务通过。新增 `PromptPrefixAuditTest`、召回注入位置/删除失效/内容去重/缓存写入记录用例。
- **未完成**：没有真实 Provider 的 20K、40K、50K 对照数据，**不填写任何缓存命中率百分比**，也不声称已恢复。模拟 Provider 捕获测试、跨轮会话级记忆快照、隐私设置变更后的端到端失效仍未完成；详见 [记忆与 Prompt Cache 设计记录](MEMORY_PROMPT_CACHE.md)。
- **交互**：后台悬浮球支持双击直接回到当前会话；删除单条消息不再弹二次确认，生成中仍阻止删除。两项均未做真机手势/误删回归。

## 执行顺序

1. 全量审计、基线、工程治理与社区建设。
2. 数据安全、备份与迁移。
3. 性能与流畅度。
4. UI 与交互。
5. 模型与 API。
6. 长期记忆。
7. 上游同步复核与综合验收。紧急修复贯穿各阶段。

## 验收与发布门禁

每项记录源码路径、SHA、当前状态、风险、实施方案、测试结果、提交及遗留事项。先核对已有功能，不重复开发。保留现有性能门禁，关键指标回退超过10%暂停发布；量化目标须经基线确认。单测、仪器测试、Web测试、Lint、迁移、恢复回滚、签名及APK校验通过；无真机或凭据时标记待验收，不虚报。未完成项延续到后续版本，不为版本号发布。

关联：[质量台账](QUALITY_LEDGER.md)、[上游差异](RM_VS_RB.md)、[v1.1.6报告](releases/1.1.6.md)。

## 2026-12-01 第三轮（PR #74，未发布）

- **RM-002 生成结束安全裁剪**：`ConversationSession.trimHistoryToRecent(keep=120)` 只在已初始化、完整历史、未生成、无页面引用、收件箱为空、已落库且 `lastWritten === state` 时把内存裁到最近 120 节点，同时置 `historyStart/historyTotal/historyComplete=false`；数据库仍是全量。`ChatService.onSessionGenerationFinished` 在自动压缩未启动且 `cause == null` 时调用，`release()` 在最后一个后台引用释放后补裁。空闲回收对窗口态跳过整份 `flush`，避免裁剪后回写抛错导致会话无法移除。
- **增量持久化**：新增 `MessageNodeWritePlan`，节点 ID 仍为同位置前缀时只 `update` 变动尾部、`insertAll` 新节点；删除、重排、分支替换、空列表回退 `ReplaceAll`。FTS 增加 `indexConversationTail`，只删除并重建变动尾部的索引行，不再每次落库扫描整个会话的索引。
- **隐私规则**：`Diagnostics.uploadNow` 增加 `explicitlyConfirmed` 参数，必须“手动确认 + 已完成隐私选择”才上传；统计关闭时只允许开发者页二次确认后的单独手动上传，不会静默发生；自动上传仍要求诊断开关与统计主开关同时开启。
- **测试**：JVM 新增写入计划 4 条、裁剪/恢复 1 条、手动上传门禁 1 条；仪器测试新增 10,000 节点 Room 分页用例，断言最近 120 条范围 `9880..9999`、前一页 `9760..9879` 且无重复。
- **CI 证据**：PR #74 run `46646384968` success；单元测试日志 1409 PASSED / 0 FAILED；Debug APK、benchmark 模块、Android Lint、模拟器两组测试均通过（`cases=8 failed=0`、`cases=10 failed=0`，后者包含万节点分页）。本机无 JDK17/Android SDK，编译与测试全部由 GitHub Actions 执行。
- **仍未完成**：万条真机的发送/编辑/删除/重生成/分支/搜索/导出、裁剪后滚动位置与附件引用、进程恢复、并发写入、真机 PSS/帧率均未测；RM-002、RM-003 均不勾选。统计删除重试、无网络、凭证失效、服务端不可用降级仍待真机/服务端验证。
