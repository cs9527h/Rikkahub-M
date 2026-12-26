# RikkaM 4.1.1 实现说明与验证记录

- 最终代码提交：`aa27d997f5d5014a29269649caf231db0b899ef4`；分支 `feat/rm-4.1.1-rich-media`；Draft PR #874（未合并/未发布）。
- 说明：候选 APK 内嵌 VCS revision = `aa27d997f…`；其后的 docs-only 证据提交仅修改 `docs/` 与 `RM_RESUME.md`，不改变 app 源码、资源或 workflow。

## 设计边界

- 沿用 4.1.0 原生富媒体生产链路：`ChatRequestFactory` 默认注入 → `Rm4RichUiPrompt` → 模型文本 → `Rm4NativeRichMedia` 本地解析/修复/校验 → `Rm4SemanticLayout` → `Rm4RichRenderer`。不新增模型请求、不依赖 Function Calling、不把本地渲染伪装成工具调用。
- 所有新协议字段都经过 `Rm4RichProtocol.validate`；未知/非法字段安全降级，不把模型输出当可信程序。内部计算保持 Double 精度，展示层统一格式。
- 保留 `com.rikkahub.mate`、历史签名/覆盖升级、Android 8.0/API 26、arm64-v8a+x86_64、九语言、历史数据/备份、匿名遥测、无广告、25MB 门禁；不新增强制付费 API、不删除 `science_compute`。

## 文件改动（`47ba3f1d3` 及后续修复）

| 文件 | 改动 |
|---|---|
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormat.kt` | 重写有效数字 `number`；新增 fixed/percent/percentValue/scientific/engineering/siPrefix/localized/approximate/quantity；保留 `parameterLabel`/`trimNumber` |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemantics.kt` | 新增纯 Kotlin 图表语义：`Rm4ChartAxisSide`、`parseAxis`、`seriesMeta`（语义/表达式/未命名/右轴标注）、`axisTitle/axisUnit/axisLabelWithUnit/valuesForAxis/seriesForAxis/axisRange` |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol.kt` | `y2Label/y2Unit`、`series.axis/unit`、`parameter/variable.id`（末尾追加兼容位置构造）；axis 校验、通用图表系列≤8、ID 正则/去重、`stages`/`stage` 2–8 项与非嵌套校验 |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4SemanticLayout.kt` | `Rm4SemanticControl.id/stateKey`；控制项去重、参数名与自动组按 stateKey |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt` | 4875 字符（≤5000）：客户端数值格式、双轴/单位、语义系列名、参数 ID、stages |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4NativeRichMedia.kt` | parameters 转 `Rm4ScienceVariable` 透传 `id` |
| `app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt` | 控制器 `stateKeys`；进度改 `percentValue(progress.percent, 1, trim = true)`（`75%` 不再显示 `75.0%`）；`RichChart` 双轴图例/范围/缩放/命中/刻度/标题/语义；`RichMathBlock` 轻量复制 chip + 无障碍；`RichStages`（标签 `Selected`、内容区 `阶段 N/M` 去重、`rm4-stage-content-*` 描述）；`stages/stage` 分支 |
| `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormatTest.kt` | 新单测 + `75%`/`48.9%`（trim）断言 |
| `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemanticsTest.kt` | 新单测（含常量系列非零有限范围） |
| `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol411Test.kt` | 新单测（协议/语义布局/提示词） |
| `app/src/androidTest/.../Rm4RichMedia411AcceptanceTest.kt` | 生产路径验收（进度/双轴/stages/公式复制）；阶段测试改语义标签+描述+`Selected`；截图同步 MediaStore 公共 Pictures 供 CI 归档 |
| `app/src/androidTest/.../Rm4Ux402AcceptanceTest.kt` | 图例/触摸提示断言同步 `电阻（Ω）` |
| `scripts/test_native_rich_media_411_contracts.py` | 7 项契约守卫（进度 trim、阶段去重/语义、触摸提示、workflow 类清单与期望参数逐项一致、411 截图导出公共 Pictures） |
| `.github/workflows/daily-build.yml` | `rm4-surface` 类清单和期望 FQCN 加入 `Rm4RichMedia411AcceptanceTest`，并经 `b2b0aa786` 修正末项期望参数逗号笔误 |

## 提交栈（分支 `feat/rm-4.1.1-rich-media`）

- `47ba3f1d3` feat(rm4): 统一数值格式、双轴语义图例、参数ID与阶段式教学组件
- `6c1859bb8` chore(release): 准备 4.1.1 候选版本并适配契约测试基线
- `7aee8b755` fix(rm4): 将复制与阶段语义文案移出 semantics lambda 避免组合上下文编译错误
- `a04ce31fd` test(rm4): 适配图例单位断言并修复 4.1.1 仪器化阶段节点匹配
- `56d96d817` fix(rm4): 修复进度百分比精确整数格式与阶段标题重复并补充语义断言
- `95bf35ee3` test(rm4): 补充 SemanticsConfiguration.getOrNull 导入修复仪器化编译
- `8efcf0fc5` test(rm4): 触摸数据提示断言同步语义图例单位名称
- `b2b0aa786` fix(ci): 修正 rm4-surface 期望类参数分隔并加校验防止门禁误判
- `aa27d997f` test(rm4): 411 截图同步导出公共 Pictures 供最终 CI 归档审查（最终代码提交/候选 APK revision）

## 本地验证（遵循约束，未运行 app Gradle）

- 离线工具链：Gradle 缓存 `kotlin-compiler-embeddable-2.4.21.jar`、`kotlin-stdlib-2.4.21.jar`、`kotlinx-coroutines-core-jvm-1.10.2.jar`、`kotlinx-serialization-{core,json}-jvm-1.11.0.jar`、`kotlin-serialization-compiler-plugin-embeddable-2.4.21.jar`、`annotations-23.0.0.jar`、JUnit 4.13.2、hamcrest 1.3、`android-37.2/android.jar`；`-jvm-target 11`；输出 `/tmp/rm411-cls`。
- 编译源：`Rm4RichProtocol/Rm4Interactive/Rm4PlotMath/Rm4ChartSemantics/Rm4DisplayFormat/Rm4SemanticLayout/Rm4RichUiPrompt/Rm4NativeRichMedia/Rm4Science/Rm4ScienceOperations/Rm4Symbolic/Rm4OptionalPack/Rm4ScienceCapabilityRegistry/Rm4SubjectModuleRegistry` + 4 个 JVM 测试类。
- 结果：**36 tests OK，0 失败**（`Rm4DisplayFormatTest`、`Rm4ChartSemanticsTest`、`Rm4RichProtocol411Test`、`Rm4NativeRichMediaTest`）。
- Python：`python3 -m unittest discover -s scripts -p 'test_*.py'` **523 tests OK**；`check_version_consistency.py`：`versionName=4.1.1 versionCode=121 updates.json 条目数=105`。
- Compose `Rm4RichRenderer.kt` 与仪器化测试未在本机编译（按“本地禁止运行 app Gradle”约束），由 GitHub CI 编译与执行。

## GitHub CI 最终证据（提交 `aa27d997f…`）

- `CI build` run **51918110178**：全部 job success；`Instrumented tests (misc)` artifact `CI-instrumented-misc` ID `17900423483`，`rm4-surface` 9 类 **22 tests / 0 failures / 0 errors / 0 skipped**（`Rm4NativeRichMediaAcceptanceTest` 5/5、`Rm4RichMedia411AcceptanceTest` 1/1、`Rm4Ux402AcceptanceTest` 3/3）。
- `RM4 release candidate` run **51918127150**：Build signed candidate（job `160518735357`）与 Verify signed in-place upgrade from 0.2.4（job `160522753696`）均 success。
- `RM Android 8 compatibility evidence` 51918110141、`APK size` 51918110143、`Regression evidence` 51918110161、`Dead code scan` 51918110191、`Dependency audit` 51918110159、`RM-011 expressive inventory` 51918110199、`Chat window scroll regression` 51918110156、`PR path labels` 51918110134 全部 success。

## 候选 APK 与覆盖升级

- 候选 artifact `RM4-release-candidate-apk` ID **17900447523**，`RikkaM-4.1.1.apk` **19,637,909 B**，SHA-256 **`e29906e567cc538e8572e59f990f2fb1dd1c9f4ff3ac00d73e63a16e03ba97fc`**，`SHA256SUMS.txt` 本地校验 OK；APK 内嵌 revision `aa27d997f5d5014a29269649caf231db0b899ef4`。
- 本地 `apksigner`：V2 通过，证书主题沿用历史正式签名（旧品牌字面量只保留在正式签名证书与 `docs/releases/4.1.1.md` 白名单记录中，完整 DN 见该版本说明）、SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`aapt2`：`com.rikkahub.mate`、4.1.1/121、minSdk 26、targetSdk 37、`arm64-v8a x86_64`。
- 升级 artifact `RM4-release-candidate-upgrade-screens` ID **17901515218**：`signed-upgrade-data.json` `status=passed`、`version_before=10`、`version_after=121`，旧 DB `b159a950…` 与 sidecar/legacy 备份 `409a09a1…` 保留；仅 API35 x86_64 模拟器。
- 性能（同 artifact `perf-summary.json`，仅 API35 x86_64 模拟器同机 0.2.4 基线，非真机）：冷启动中位 2340→2197 ms；PSS 76,026→75,542 KB；Java 32,628→30,872 KB；Native 12,064→11,268 KB；渲染帧/掉帧 113/109→89/84；p50 101→89 ms、p90 125→133 ms、p95 150→150 ms、p99 150→550 ms（抖动如实记录）。
- 截图审查见 `docs/acceptance/rm-411/README.md`（Agent 自行目视，非独立审查）。

## 待真实环境验证 / 未完成（不虚报）

- 真实外部模型 API、真机/平板/折叠屏/横屏/多语言人工验收、TalkBack 人工朗读、真机性能/耗电/长期运行。
- 完整图表双指缩放/平移/全屏/图例显隐手势集、`science_plot` 时间序列统一双轴、跨阶段参数聚合、表格/滑块读数/结果卡片全面迁移数值格式、4.1.1 专项流式异常矩阵、stages 深色/200% 独立截图。
- 记忆无答案误召回 5/20 保持原算法（`docs/memory/audit-410-fp-analysis.md`）。
- PR #874 保持 Draft；未合并、未正式发布、未修改官网/镜像。