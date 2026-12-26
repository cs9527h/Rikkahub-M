# RikkaM 4.1.1 独立审计与规格对照（自查记录）

> 本文件为本轮实现后的同 Agent 自查（**非独立第三方审查**），基于最终候选提交 `aa27d997f5d5014a29269649caf231db0b899ef4` 与真实 CI artifact；不虚报真实模型 API、真机或人工无障碍验收。

## 已核对并关闭的问题

1. **无工具默认原生富媒体链路**：`ChatRequestFactory` 默认注入条件保持 `ModelType.CHAT` + `enableRichUi`（默认 true），不依赖 `ModelAbility.TOOL`；本轮未新增工具定义、未增加第二次模型请求。由既有 `Rm4NativePromptInjectionTest` 与生产路径仪器化 `toolDisabledPlainTextModelRendersNativeRichMediaAndLocalCalculation`（最终 CI 5/5 通过）覆盖；不等同真实外部模型验收。
2. **数值格式**：`1195` 不再显示科学计数法、`48.855274% → 48.9%`、`12.0000/0.0000` 去尾零；本轮修复进度图 `75%` 被格式化为 `75.0%` 的真实仪器化失败（`percentValue(..., trim = true)`），JVM 单测与无障碍 `ContentDescription` 原文断言均保留。
3. **语义图例与多量纲**：`seriesMeta` 为表达式系列提供“物理量（单位）（表达式）”并自动命名未命名系列，右轴标注 `· 右轴`；触摸数据提示复用同一图例名（`电阻（Ω） = 3`）；双轴左右独立范围/刻度/标题/单位。未硬编码欧姆定律。
4. **阶段式教学通用组件**：协议限制 2–8 个 `stage`、禁止嵌套与超限；渲染层任意子组件递归；本轮修复“选中标签 + 内容区标题重复显示”的产品问题（内容区改为 `阶段 N/M` 进度标记），并补 `Selected` 语义与阶段容器/内容区 `ContentDescription`；测试不再依赖歧义匹配，也未用 `onFirst()` 掩盖。
5. **参数共享与作用域**：显式 `id` 校验 `[A-Za-z_][A-Za-z0-9_]{0,63}` 且块内唯一；`stateKey=id.ifBlank { name }`，同组同名不同 id 不共享；同 id 跨组件共享状态与本地计算。
6. **安全边界**：新字段仍经 `Rm4RichProtocol.validate`；不执行任意 JS/HTML/外部脚本；未知/非法输出降级；数值计算保持本地声明式引擎，不新增强制付费 API。
7. **CI 门禁真实性**：
   - `rm4-surface` 期望参数曾被误写成逗号导致“22 用例全过仍判未执行”；`b2b0aa786` 修正为逐个 FQCN 并加入 Python 契约逐项核对，未放宽 `verify_android_test_results.py`。
   - 本轮用提交 `a04ce31fd`→`8efcf0fc5`→`b2b0aa786`→`aa27d997f` 的真实失败逐项修复，未用旧提交绿色记录替代最终提交。
   - `aa27d997f` 的 10 个工作流均 `completed success`；misc `rm4-surface` 9 类 22 用例 0 失败，`Rm4NativeRichMediaAcceptanceTest` 5/5、`Rm4RichMedia411AcceptanceTest` 1/1、`Rm4Ux402AcceptanceTest` 3/3。

## 真实缺陷与修复提交

| 现象 | 根因 | 修复 | 提交 |
|---|---|---|---|
| 环形进度找不到 `环形进度 75%：…` | 4.1.1 `percentValue(percent, 1)` 默认保留尾零输出 `75.0%`（真实产品格式回归，非选择器问题） | 进度图调用 `percentValue(..., trim = true)`，保留原无障碍描述断言；单测补 `75%`/`48.9%` | `56d96d817` |
| 阶段标题 `1. 导通` 匹配 2 个节点 | 产品在选中标签与内容区重复显示同一标题 | 内容区改为 `阶段 N/M` 轻量标记；标签加 `Selected` 语义；内容区加 `rm4-stage-content-*` 与描述；测试断言唯一标题、选中状态、容器/内容描述、切换后内容 | `56d96d817` |
| 仪器化测试编译失败 | 缺少 `androidx.compose.ui.semantics.getOrNull` 导入 | 补导入 | `95bf35ee3` |
| `Rm4Ux402AcceptanceTest` 触摸提示断言失效 | 语义图例升级后为 `电阻（Ω）`，旧断言仍查 `电阻 =` | 断言同步 `电阻（Ω） =` 并在契约测试防回退 | `8efcf0fc5` |
| 22 用例全过但 misc 证据门禁失败 | workflow 期望类参数最后一个用逗号连接，被脚本当成单个不存在 FQCN | 改空白分隔并加 Python 单测校验类清单与期望参数一致 | `b2b0aa786` |
| 411 截图未出现在 CI artifact | `connectedAndroidTest` 结束卸载应用清 `filesDir`；411 截图只写 `filesDir`，未像 4.1.0 测试那样写公共 `Pictures/RikkaM-RM4` | 411 截图同步 MediaStore（API29+）并加静态契约守卫 | `aa27d997f` |

## 规格对照（诚实状态）

- **P0 已实现/核实**：默认原生富媒体、无工具输出、本地渲染不伪造工具调用、不增模型请求；自动选型与不过度可视化依赖既有提示词规则，未做真实模型行为统计验收。
- **P1 已实现**：统一数值格式（核心 API + 进度/通用数值已接入）、语义图例与双轴、参数显式 id/共享、通用 stages、公式轻量复制与无障碍、提示词 4875 字符、流式/历史既有 4.1.0 回归保留、生产路径仪器化与截图守卫。
- **P1 未完成**：完整双指缩放/平移/全屏/图例显隐手势集；`science_plot` 时间序列统一双轴；跨阶段参数面板聚合；表格/滑块读数/结果卡片尚未全面迁移 SI/本地化；4.1.1 专项流式异常矩阵与完整多设备/多语言截图矩阵。
- **P2**：记忆无答案误召回 5/20 未改算法（结构性实体缺失，简单阈值/词面拦截会影响其他测试集，见 `docs/memory/audit-410-fp-analysis.md`）；性能为 API35 x86_64 模拟器同机 0.2.4 基线 vs 4.1.1 候选，非 4.1.0 真机基准，不宣称统计显著提升；通用组件其余体验部分完成。
- **未验证/阻塞**：真实外部模型 API（含无 Function Calling 普通模型）、真机/平板/折叠屏/横屏人工验收、TalkBack 人工朗读、真机性能/耗电/长期运行、多语言人工走查、stages 独立深色/200% 截图。
- **候选与边界**：候选 artifact `17900447523` 内嵌 revision 与 `aa27d997f` 一致；19,637,909 B；SHA-256 `e29906e5…97fc`；V2 原证书 `e4b90a5f…c94a`；0.2.4→4.1.1 覆盖升级 passed（旧 DB/sidecar/legacy 备份保留）。PR #874 保持 Draft，未合并、未正式发布、未改官网/镜像。
- **版本说明文件**：真实版本说明为 `docs/releases/4.1.1.md`；未创建其它路径文件。
- **文档与产品差异说明**：候选 APK 构建于最终代码提交 `aa27d997f`（APK 内嵌 revision 即该 SHA）；随后仅新增 docs-only 证据提交，不改 app 源码/资源/workflow，因此候选 artifact 对应“最终代码提交”，文档提交为证据记录，二者在 PR 提交列表中可区分。