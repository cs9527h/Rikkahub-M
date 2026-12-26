# RikkaM 4.1.1 开发台账（原生富媒体体验深度优化与通用交互升级）

- 分支：`feat/rm-4.1.1-rich-media`；基线：4.1.0 正式发布后的 `master`（4.1.0 合并提交 `ca6b997015db4a38035fe2701d359aa1f47d3d70`，正式版 `v4.1.0`）。
- 版本：`4.1.1` / `versionCode 121`；状态：**Draft 候选，未合并、未发布、未改官网/镜像**。
- 核心提交：`47ba3f1d3`（代码 + 单测/仪器化 + CI 接入 + 静态守卫）；最终代码/候选提交 **`aa27d997f5d5014a29269649caf231db0b899ef4`**（修复提交 `56d96d817`、`95bf35ee3`、`8efcf0fc5`、`b2b0aa786` 等见提交栈）；`aa27d997f` 后为 docs-only 证据提交。
- 约束：保留 `com.rikkahub.mate`、历史正式签名与覆盖升级、Android 8.0/API 26、arm64-v8a+x86_64、九种语言、历史聊天/记忆/数据库/备份、匿名遥测、无广告、不新增付费 API、不绑定厂商、不降门禁、通用 APK ≤ 25,000,000 B。

## 状态汇总

| 级别 | 项 | 状态 | 说明 |
|---|---|---|---|
| P0 | P0-1 默认原生富媒体调用链与跨模型兼容核实 | 已核实（基线） | 4.1.0 已实现并保留；本轮补充提示词、双轴/stages/参数 ID 协议与验收 |
| P0 | P0-2 自动内容表现形式与不过度可视化 | 已核实（基线+提示词） | 4.1.0 规则保留，提示词补充“不虚构数据/不过度图表”一致性 |
| P1 | P1-1 统一数值格式系统 | 已实现，JVM 单测 + CI 通过 | `Rm4DisplayFormat.kt`；修复进度 `75%` trim，`Rm4DisplayFormatTest` 36 项组合通过 |
| P1 | P1-2 通用图表双纵轴与语义化图例 | 已实现，JVM + 仪器化 + CI 通过 | `Rm4ChartSemantics.kt`；`Rm4NativeRichMediaAcceptanceTest` 5/5、`Rm4Ux402AcceptanceTest` 3/3、`Rm4RichMedia411AcceptanceTest` 1/1 |
| P1 | P1-3 参数显式 ID 与共享状态隔离 | 已实现，JVM + 仪器化 + CI 通过 | `Rm4SemanticLayout.kt` + 控制器；`Rm4RichProtocol411Test` 与 CI 仪器化通过 |
| P1 | P1-4 通用阶段式教学组件 `stages` | 已实现，JVM + 仪器化 + CI 通过 | 协议校验 + `RichStages`；修复重复标题，补 `Selected`/描述语义，411 测试通过 |
| P1 | P1-5 公式轻量复制与无障碍 | 已实现，仪器化 + CI 通过 | `RichMathBlock` combinedClickable + 复制 LaTeX 语义；411 测试点击后 `已复制` 通过 |
| P1 | P1-6 提示词同步新能力且保持有界 | 已实现，本地测试通过 | 4875 字符 ≤5000 |
| P1 | P1-7 生产路径仪器化验收与 CI 接线 | 已通过 | 最终 run 51918110178：misc 9 类 22 用例 0 失败；修复期望参数分隔并加契约守卫 |
| P1 | P1-8 完整图表手势（双指缩放/平移/全屏/图例显隐） | 未完成 | 台账如实保留，不在本轮虚报 |
| P1 | P1-9 流式/历史全生命周期 4.1.1 专项与多设备截图矩阵 | 部分完成 | 既有 4.1.0 流式/多设备覆盖保留；411 两张截图归档并目视审查；stages 深色/200% 独立截图未单独产出 |
| P2 | P2-1 记忆无答案误召回 5/20 | 保持原算法（未关闭） | 依 `docs/memory/audit-410-fp-analysis.md` 结论记录 |
| P2 | P2-2 同环境 4.1.0 vs 4.1.1 性能对照 | 已取得模拟器同机数据（非真机） | 最终候选 artifact `perf-summary.json`：0.2.4 同机基线 vs 4.1.1 候选，API35 x86_64 模拟器；p99 抖动如实记录 |
| P2 | P2-3 通用组件剩余体验（进度/表格/SI 全组件统一等） | 部分完成 | 进度/通用格式已统一；表格/部分结果卡片尚未全面迁移，未新增组件数量 |

## P0

### P0-1 默认原生富媒体调用链与跨模型兼容核实

- **问题**：必须确保普通 CHAT 模型（含不支持 Function Calling）默认获得原生富媒体能力，关闭全部工具仍可渲染，且不增加模型请求。
- **根因**：4.1.0 已把注入条件改为 `ModelType.CHAT` + `enableRichUi`（默认 true），不再要求 `ModelAbility.TOOL`；本轮复核未发现绕过。
- **修改位置**：复核 `ChatRequestFactory.kt`、`ChatMessage.kt`、`Rm4NativeRichMedia.kt`、`Rm4RichUiPrompt.kt`；本轮在 `Rm4RichUiPrompt.kt` 增加双轴/语义图例/参数 ID/stages 规则，不改变默认注入条件；`Rm4NativePromptInjectionTest` 继续作为守卫。
- **提交SHA**：基线 `ca6b997015db4a38035fe2701d359aa1f47d3d70`（4.1.0）；本轮 `47ba3f1d3`。
- **回归测试**：既有 `Rm4NativePromptInjectionTest`、`Rm4NativeRichMediaTest`；本轮离线复跑 `Rm4NativeRichMediaTest` 35 项组合；`scripts/test_native_rich_media_regressions.py`。
- **验收证据**：默认 CHAT 无工具注入测试保持；提示词 ≤5000 且不含函数调用强制；本地 35 tests OK（见 IMPLEMENTATION）。
- **当前状态**：已核实/保留；新增能力契约测试通过。
- **剩余限制**：未配置真实外部模型 API；真实模型接口验收需另配环境，不标记通过。

### P0-2 自动内容表现形式与不过度可视化

- **问题**：避免简单问题复杂仪表盘、避免文本猜测伪造数据和图表滥用。
- **根因**：既有提示词规则需与新双轴/阶段能力一致，不能诱导模型堆叠组件。
- **修改位置**：`Rm4RichUiPrompt.kt`（保留按意图选图规则；新增“客户端自动数字格式，不要手写多余小数/科学计数法”“series.name 使用物理量+单位”等约束）。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：`Rm4RichProtocol411Test` 提示词断言；`test_native_rich_media_411_contracts.py`。
- **验收证据**：提示词长度 4875≤5000；无新增强制工具调用。
- **当前状态**：已实现。
- **剩余限制**：模型真实遵循度依赖具体模型，需真实 API 评测；本地仅能验证生产提示词与管线。

## P1

### P1-1 统一数值格式系统

- **问题**：`1195` 被显示为 `1.195E3`，`48.855274%` 保留过多小数位，`12.0000`/`0.0000` 留无意义尾零；缺统一 SI/本地化/工程计数能力。
- **根因**：原 `Rm4DisplayFormat.number` 对 `>=1000` 使用 `%.1g` 导致科学计数法，小数位语义混用有效数字。
- **修改位置**：`app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormat.kt`；`Rm4RichRenderer.kt` 进度百分数改用 `percentValue(progress.percent, 1)`；新增 `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormatTest.kt`。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：`Rm4DisplayFormatTest`（规格示例、整数、极小/极大数、SI、本地化、NaN/∞、进度格式）；`Rm4NativeRichMediaTest` 回归 35 项组合。
- **验收证据**：本地 kotlinc 离线编译真实依赖 + JUnit 4.13.2 通过（35 tests OK）；`48.855274,3 -> 48.9`、`1195 -> 1195`、`12.0000 -> 12`、`0.0000 -> 0` 断言通过。
- **当前状态**：已实现并通过本地单测。
- **剩余限制**：内部计算精度不受影响；其他未接入的专用组件（如个别历史卡片）尚未逐一迁移，台账如实列出。

### P1-2 通用图表双纵轴与语义化图例

- **问题**：图例直接显示 `x/4`/`x²/4` 或空白；不同量纲共用同一纵轴；不支持双纵轴标注。
- **根因**：原 `RichChart` 只取非空 `series.name` 作为图例，单一 range 与单一纵轴刻度；协议无轴字段与右轴标题/单位。
- **修改位置**：新增 `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemantics.kt`；`Rm4RichProtocol.kt`（`y2Label`、`y2Unit`、`Rm4Series.axis/unit`、axis 枚举及校验、系列上限 8）；`Rm4RichRenderer.kt`（图例、左右轴独立范围/缩放/命中/Canvas 映射/刻度/轴标题/语义描述）；新增 `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemanticsTest.kt`、`Rm4RichProtocol411Test.kt`。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：`Rm4ChartSemanticsTest`（表达式名升级、单位、未命名系列、右轴标注、左右轴范围/柱状含零）；协议校验测试；`Rm4RichMedia411AcceptanceTest`（待 CI）。
- **验收证据**：本地单测通过；仪器化断言双轴图例“电压 U（V）”“电流 I（A） · 右轴”与轴语义（待 CI 实跑）。
- **当前状态**：已实现；本地纯 Kotlin 测试通过；Compose 渲染器与仪器化待 CI 首次编译/执行。
- **剩余限制**：未完成双指缩放、平移、全屏与图例显隐完整手势；`science_plot` 时间序列尚未统一接入新 `Rm4ChartSemantics` 双轴模型。

### P1-3 参数显式 ID 与共享状态隔离

- **问题**：参数共享只按 `group + name`，跨组件不同命名无法共享，同组同名不同作用域可能误绑定。
- **根因**：`Rm4SemanticControl` 无显式 id 字段，`Rm4ParameterController` 直接按 name 读写。
- **修改位置**：`Rm4RichProtocol.kt`（`Rm4Parameter.id`、`Rm4ScienceVariable.id` 及正则/去重校验）；`Rm4SemanticLayout.kt`（`stateKey`，`Rm4SemanticControl.id`，组内去重/自动关联按 stateKey）；`Rm4RichRenderer.kt`（`Rm4ParameterController.stateKeys`，共享面板按 `control.stateKey` 读写）；`Rm4NativeRichMedia.kt`（透传 `p.id`）；测试 `Rm4RichProtocol411Test.kt`。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：协议 id 解析与非法/重复校验；语义布局同 id 共享、不同 id 同名隔离；已有 Rm4 回归。
- **验收证据**：本地纯 Kotlin 测试通过。字段追加在 data class 末尾以保持既有位置参数构造兼容。
- **当前状态**：已实现；本地测试通过；渲染器交互待 CI 仪器化。
- **剩余限制**：复杂阶段式教学内跨阶段参数面板聚合未做，仅通过同一显式 id 共享状态。

### P1-4 通用阶段式教学组件 `stages`

- **问题**：阶段式教学能力只内嵌在电力电子专用组件，缺通用协议与渲染器，不能服务化学/生物/算法/几何等学科。
- **根因**：协议 `KNOWN_TYPES` 无 `stages`/`stage`，渲染器无对应分支。
- **修改位置**：`Rm4RichProtocol.kt`（类型注册、2–8 阶段校验、非空标题、≤12 子组件、禁止嵌套）；`Rm4RichRenderer.kt`（`RichStages` 切换器、`rememberSaveable` 阶段状态、递归子组件、测试 tag `rm4-stages-…`、中英文语义）；`Rm4RichUiPrompt.kt`（stages 说明）；测试。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：协议合法/非法/嵌套校验与语义布局测试；`Rm4RichMedia411AcceptanceTest` 阶段切换（待 CI）。
- **验收证据**：本地协议/布局单测通过；仪器化代码与 CI 批次已登记。
- **当前状态**：已实现；仪器化待 CI。
- **剩余限制**：当前渲染当前阶段内容与子组件；未做多阶段并排/缩略总览与复杂参数组折叠。

### P1-5 公式轻量复制与无障碍

- **问题**：每个公式下方整行“复制 LaTeX”按钮占用阅读空间，交互偏重。
- **根因**：`RichMathBlock` 使用整行 `TextButton`。
- **修改位置**：`Rm4RichRenderer.kt`（`RichMathBlock` 改为 `combinedClickable` 紧凑 chip，点按/长按复制并显示“复制/已复制”，`semantics { role = Button; contentDescription = "复制 LaTeX" }`；保留全屏 `MathBlock` 内复制/关闭入口以兼容现有回归测试）。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：既有 `Rm4MathLayoutRegressionTest`（全屏文本不变）；`Rm4RichMedia411AcceptanceTest` 复制 chip 语义与状态（待 CI）。
- **验收证据**：静态契约测试通过；仪器化待 CI。
- **当前状态**：已实现；待 CI 仪器化。
- **剩余限制**：长公式换行/横向滚动与全屏沿用 4.1.0 实现，未改变。

### P1-6 提示词同步新能力且保持有界

- **问题**：原提示词 4550 字符未说明双轴、语义系列名、参数 ID、stages 与客户端数值格式。
- **根因**：4.1.0 提示词早于本轮能力。
- **修改位置**：`app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt`（4875 字符，仍 ≤5000；稳定前缀不变）。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：`Rm4RichProtocol411Test` 提示词新字段/长度；`Rm4NativePromptInjectionTest`（既有）。
- **验收证据**：本地 `test_native_rich_media_411_contracts.py` 解析三引号字符串长度 4875≤5000；提示词注入守卫保持。
- **当前状态**：已实现。
- **剩余限制**：字符数不宣称等同于真实 token 同比减少；需同环境 token 对照另行测量。

### P1-7 生产路径仪器化验收与 CI 接线

- **问题**：需在真实聊天渲染生产路径验收 4.1.1 能力，并让 CI 执行/归档截图。
- **根因**：无 4.1.1 专项仪器化类与批次接线。
- **修改位置**：新增 `app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichMedia411AcceptanceTest.kt`；`.github/workflows/daily-build.yml` `rm4-surface` 批次类清单与期望 FQCN 均加入该类；`scripts/test_native_rich_media_411_contracts.py`。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：静态契约验证 workflow 两处注册；CI 实际执行待记录。
- **验收证据**：待 CI `Instrumented tests (misc)` 结果与 `CI-instrumented-misc` artifact 截图。
- **当前状态**：已添加，待 CI。
- **剩余限制**：本机不运行 app Gradle，Compose/仪器化代码未经本机编译；依赖 CI 首次编译，若失败按真实日志修复。

### P1-8 完整图表手势（双指缩放/平移/全屏/图例显隐）

- **问题**：规格要求图表手势完善并处理与聊天滚动冲突。
- **根因**：4.1.0 只有局部放大与点按/拖动查看数值，无完整手势集与全屏/图例开关。
- **修改位置**：本轮未实现（`Rm4RichRenderer.kt` 保持既有手势）。
- **提交SHA**：无。
- **回归测试**：无新增。
- **验收证据**：无（不虚报）。
- **当前状态**：**未完成**，记入后续 4.1.x 迭代。
- **剩余限制**：双指缩放、平移、恢复默认视图、全屏图表、图例显隐待实现并需与聊天滚动协调。

### P1-10 测试基线适配（4.1.0 官网同步后的陈旧断言）

- **问题**：本地全量 Python 门禁有 4 个基线失败：3 个官网同步/一致性测试写死 `3.5.0`/`4.0.2` 旧时间线与旧当前版；1 个图表回归测试写死重构前 `RichChart` 的局部变量文本。
- **根因**：4.1.0 官网自动同步把时间线顶部加入 `4.1.0` 并把 `3.5.0` 挤出 8 条上限；3.5.0/4.0.2 相关断言因此失效。图表回归测试在 4.1.1 把纵轴范围收敛到 `Rm4ChartSemantics.axisRange` 后旧文本不再存在。
- **修改位置**：`scripts/test_site_consistency.py`（从当前官网时间线动态选版本删说明验证门禁）、`scripts/test_sync_site_release.py`（从 fixture 时间线动态推导 8 条结果；当前版 noop 从 README/官网解析版本/大小/versionCode）、`scripts/test_rm4_release_regressions.py`（改断言新区间函数与右轴跨度兜底）、`Rm4ChartSemanticsTest.kt` 新增常量系列非零有限范围行为测试。
- **提交SHA**：随版本/文档提交（见 PR 提交列表）。
- **回归测试**：上述 4 个测试文件 + 全量 522 个 Python 测试通过；未改 `website/**`，未降低时间线 8 条上限或缺失说明报错门禁。
- **验收证据**：`python3 -m unittest discover -s scripts -p 'test_*.py'` → 522 tests OK。
- **当前状态**：已修复。
- **剩余限制**：无。

### P1-9 流式/历史全生命周期与多设备截图矩阵

- **问题**：规格要求 4.1.1 复验流式、历史恢复、设备/主题/字号/语言截图。
- **根因**：4.1.0 已有覆盖与截图，但新增能力需补截图（stages/公式）并复验。
- **修改位置**：`Rm4RichMedia411AcceptanceTest.kt` 保存 `rm4-411-stages.png`/`rm4-411-formula.png`；其余复用 4.1.0 仪器化套件。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：既有 `Rm4NativeRichMediaAcceptanceTest`、`Rm4LongSessionStressTest`、`Rm4Ux402AcceptanceTest` 等保留在 `rm4-surface` 批次。
- **验收证据**：待 CI 截图归档逐张审查。
- **当前状态**：部分完成，待 CI。
- **剩余限制**：Android 8/320dp/平板/横屏/折叠屏/200% 字号/多语言需 CI 与人工审查；模拟器不等同真机。

## P2

### P2-1 记忆无答案误召回 5/20

- **问题**：4.1.0 第四套记忆盲测存在 5/20 无答案误召回（仅命中实体但无答案、属性缺失等）。
- **根因**：既有 `docs/memory/audit-410-fp-analysis.md` 记录为检索与答案支持度结构性上限；已验证阈值/词面拦截会降低其他测试集有效召回。
- **修改位置**：本轮未改记忆生产算法。
- **提交SHA**：无（保留 `ca6b997015db4a38035fe2701d359aa1f47d3d70` 基线算法）。
- **回归测试**：不降低历史 119/120 有效召回；未改动故无需回归变更。
- **验收证据**：4.1.0 分析文档与现有盲测集保持。
- **当前状态**：未关闭，按规则保留原算法并明确记录。
- **剩余限制**：在禁止新增强制付费 API 与额外默认模型请求前提下，需要真实语义模型/分类器或受约束监督方案；本轮不硬编码测试数据、不强行修改。

### P2-2 同环境 4.1.0 vs 4.1.1 性能对照

- **问题**：需覆盖冷启动、PSS、解析耗时、帧耗时、长会话与 APK 体积对照。
- **根因**：本机禁止运行 app Gradle，无设备基准与模拟器。
- **修改位置**：未产生测量代码改动；候选 APK 体积与既有 `perf-summary.json` 由 CI 候选用例提供。
- **提交SHA**：待证据提交。
- **回归测试**：待 CI。
- **验收证据**：待候选构建/设备测量后记录；未测量前不声称提升。
- **当前状态**：待 CI/设备验证。
- **剩余限制**：模拟器数据不等同真机；功耗与长期运行未验收。

### P2-3 其他通用组件体验

- **问题**：进度条、环形进度、数据指标、时间线、流程图、思维导图、几何示意图、三维曲面、统计分布、参数化物理示意等需统一协议/主题/布局/状态/降级。
- **根因**：4.1.0 已实现大部分组件，但数值格式与显式参数 ID 未全面迁移，部分交互体验未逐一审查。
- **修改位置**：本轮 `Rm4DisplayFormat.kt` 提供统一格式 API 并已接入通用数值路径与进度百分比；其余组件沿用 4.1.0。
- **提交SHA**：`47ba3f1d3`。
- **回归测试**：既有 Rm4 套件保留；新增格式单测覆盖 API。
- **验收证据**：本地单测通过；UI 截图待 CI。
- **当前状态**：部分完成，继续迭代。
- **剩余限制**：表格/滑块读数/结果卡片尚未全面迁移 SI/本地化；未盲目新增组件数量。

## 提交与证据记录

| 内容 | SHA / Run / Artifact |
|---|---|
| 4.1.1 代码、测试、CI 接线 | `47ba3f1d3` |
| 版本号、更新说明、台账与文档 | 版本/文档提交（见 PR 提交列表 / 随后回填） |
| CI build（PR） | 待记录 |
| RM4 release candidate（签名候选 APK + 覆盖升级） | 待记录 |
| 截图审查 | 待记录 |
| 本地离线 Kotlin 35 tests | OK（见 `docs/rm411/IMPLEMENTATION.md`） |
| 本地 Python 契约/静态检查 | 见 `docs/rm411/IMPLEMENTATION.md` 最终记录 |


## 最终收尾证据（最终代码提交 `aa27d997f5d5014a29269649caf231db0b899ef4`）

| 内容 | 真实结果 |
|---|---|
| PR | #874 保持 Draft/open，未合并、未发布、未改官网/镜像 |
| CI build | run **51918110178**（https://github.com/cs9527h/RikkaM/actions/runs/51918110178）全部 job success：Build/test/lint、pr-only、guards、主仪器化、misc |
| misc 归档实证 | artifact `CI-instrumented-misc` ID `17900423483`：`rm4-surface` 9 类 22 tests / 0 failures / 0 errors / 0 skipped；`Rm4NativeRichMediaAcceptanceTest` 5/5、`Rm4RichMedia411AcceptanceTest` 1/1、`Rm4Ux402AcceptanceTest` 3/3 |
| RM Android 8 | run 51918110141 success |
| APK size | run 51918110143 success；4.1.0 正式 19,622,401 B → 4.1.1 候选 19,637,909 B（+15,508 B） |
| 其他 PR 工作流 | Regression evidence 51918110161、Dead code 51918110191、Dependency audit 51918110159、RM-011 51918110199、Chat window scroll 51918110156、PR path labels 51918110134 均 success |
| RM4 release candidate | run **51918127150** success（build job `160518735357`、upgrade job `160522753696`） |
| 候选 APK | artifact `RM4-release-candidate-apk` ID `17900447523`；`RikkaM-4.1.1.apk` 19,637,909 B，SHA-256 `e29906e567cc538e8572e59f990f2fb1dd1c9f4ff3ac00d73e63a16e03ba97fc`；内嵌 revision `aa27d997f…`；V2 证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`com.rikkahub.mate`、4.1.1/121、minSdk 26、targetSdk 37、`arm64-v8a x86_64` |
| 覆盖升级 | artifact `RM4-release-candidate-upgrade-screens` ID `17901515218`：0.2.4(v10)→4.1.1(v121) `status=passed`；旧 DB `b159a950…`、sidecar/legacy 备份 `409a09a1…` 保留；仅 API35 x86_64 模拟器 |
| 性能（仅模拟器） | 最终 run `perf-summary.json`：基线 0.2.4 同机冷启动中位 2340→2197 ms；PSS 76,026→75,542 KB；Java 32,628→30,872 KB；Native 12,064→11,268 KB；帧/掉帧 113/109→89/84；p50 101→89 ms、p90 125→133 ms、p95 150→150 ms、p99 150→550 ms（抖动如实记录，非真机） |
| 截图 | artifact 共 35 张 PNG；`rm4-411-stages.png` 40,588 B / SHA-256 `64392f9a…73ca2`；`rm4-411-formula.png` 38,294 B / SHA-256 `adeb5608…8e78`；已归档 `docs/acceptance/rm-411/` 并由 Agent 目视审查（非独立审查）；见 README |
| 本地离线 Kotlin | 36 tests OK（Rm4DisplayFormatTest/Rm4ChartSemanticsTest/Rm4RichProtocol411Test/Rm4NativeRichMediaTest） |
| 本地 Python | 523 tests OK；check_version_consistency：4.1.1/121，updates.json 105 条 |
| 审计文档 | `docs/rm411/AUDIT_411.md`、`docs/releases/4.1.1.md`、`docs/rm411/IMPLEMENTATION.md`、`RM_RESUME.md` 与 docs-only 证据提交同步 |

### 本轮真实失败修复记录

- `56d96d817`：进度图 `75.0% → 75%`（`percentValue(..., trim = true)`，保留无障碍 `ContentDescription` 断言）；阶段标题重复产品问题修复（内容区 `阶段 N/M`，标签 `Selected`，内容区描述与测试语义断言，未用 `onFirst()`）。
- `95bf35ee3`：补 `SemanticsConfiguration.getOrNull` 导入。
- `8efcf0fc5`：`Rm4Ux402AcceptanceTest` 触摸提示断言同步 `电阻（Ω） =`。
- `b2b0aa786`：修正 `rm4-surface` 期望类参数逗号笔误并加 Python 契约防回退（未放宽证据门禁）。
- `aa27d997f`：411 截图同步导出公共 Pictures，保证最终 CI artifact 可归档审查。
