# RM-014 / RM-011 / RM-013 全局 UI 精简审计（2.1.0）

范围：`app/src/main/java/me/rerere/rikkahub/ui/**` 的生产页面与共享组件。
原则与硬约束见 [`UI_GUIDELINES.md`](UI_GUIDELINES.md)。

## 结论先行

- 最影响效率的两处——**用量统计面板**和**消息操作菜单**——已按新规范重做，并配套纯逻辑单测、Compose 布局测试和模拟器截图。
- 全局层面建立了 `RmListTokens`（行高、面板高度、宫格尺寸、面板宽度）并纳入 `RmTokenSourceGuardTest`。
- 设置首页与 MCP 管理页做了密度/说明精简；统计页的缓存命中率改为与消息面板同一口径。
- **没有**为了统一而重写本来就合规的页面（会话列表、抽屉、Skills、设置分组卡片）。
- 仍有一个明确缺口：全仓库 121 处 `AlertDialog` / `ModalBottomSheet` 站点没有逐一手工验一遍，
  只统一了本次改动涉及的面板与新增的尺寸 token（见文末「剩余缺口」）。

## 页面级审计

| 区域 | 现状 | 本次动作 |
| --- | --- | --- |
| 聊天页正文（`ChatMessage.kt`） | 三层（内容/操作/元信息）已分离，气泡内边距走 `RmChatTokens` | 不动 |
| 消息操作菜单（`ChatMessageActions.kt`） | 十几个动作 = 十几张 `SegmentedListItem` 大卡片，整列接近全屏；删除铺 `errorContainer` 背景 | **重做**：宫格 + 48dp 紧凑列表 + 底部独立删除 |
| 用量统计（`ChatMessageNerdLine.kt`） | `RichTooltip` 锚在消息行上方，一打开盖住正文；说明文字常驻；没有命中率 | **重做**：底部面板 + 三个结论 + 折叠口径说明 |
| 会话列表 / 抽屉（`ConversationList.kt`、`ChatDrawer.kt`） | 已用 `RmSpace`/`RmSizeTokens` 收敛，密度一致 | 不动 |
| 设置首页（`SettingPage.kt`） | 部分行用 supporting text 复述标题（「设置默认模型」「备份与恢复数据」「管理助手与个性化」） | 删掉这 3 行复述，保留有信息量的说明（存储占用、预制扩展、Provider 说明） |
| MCP 管理（`SettingMcpPage.kt`） | 每项标题 22sp + 8dp 大间隙，列表像一堆卡片 | 标题降到 `titleMedium`，间隙降到 4dp，标题单行省略 |
| Skills / 预制扩展（`SkillsPage.kt`） | 已经是 `CardGroup` 分组 + 单行切换，密度合理 | 不动 |
| 统计页（`StatsPage.kt`） | 命中率用 `cached / prompt`，把缓存写入算成未命中 | 改用共享 `CacheUsage`，与消息面板同口径 |
| 记忆使用记录（`MemoryUsageScreen.kt`） | 诊断型页面，技术字段（过滤原因、注入内容、Token）本来就是主体 | 不动 |
| 模型选择（`ModelSelector`） | 已有大字号换行测试（RM-021） | 不动 |

## 代码落点

- 设计 token：`ui/theme/RmTokens.kt`（新增 `RmListTokens`，`RmTheme.list`）
- 口径计算：`data/ai/UsageMath.kt`（`CacheUsage`、`ContextOccupancy`）
- 宽度决策：`ui/components/ui/PanelAdaptivePolicy.kt`
- 用量面板：`ui/components/message/MessageUsagePanel.kt` + `MessageUsagePanelModel.kt`
- 消息菜单：`ui/components/message/ChatMessageActions.kt` + `MessageMenuActions.kt`（`planMessageMenu`）
- 测试：
  - `UsageMathTest`（命中率/上下文/缓存写入语义）
  - `MessageUsagePanelModelTest`（缺失数据、累计、速度）
  - `PanelAdaptivePolicyTest`（320/360/412dp、平板、100%~200%）
  - `MessageMenuPlanTest`（分组不漏项、删除最后）
  - `MessageUsagePanelLayoutTest`（androidTest，真实排版不重叠）
  - `RmTokenSourceGuardTest`（三个文件纳入裸 dp/sp 守卫）

## 验收状态

- 编译：`:app:compileGithubDebugKotlin` 通过。
- JVM 单测：见 PR 的 CI 结果。
- 模拟器截图：`ui-screenshots` 工作流（`label=baseline-rm014` / `candidate-rm014`），
  产物在对应 run 的 `ui-screenshots-*` artifact 里，覆盖空态聊天页、输入态、会话抽屉。
- **没截到消息菜单与用量面板**：CI 模拟器没有任何模型配置，发不出消息，两个入口都到不了；
  截图脚本在这台镜像上还会被抽屉抢走输入焦点（`no-2-typing.png` 里文字没进输入框）。
  这两处改由 `ChatMessageMenuTest`（菜单顺序、长按同入口、删除确认）与
  `MessageUsagePanelLayoutTest`（320dp/200%、600dp 真实排版）在模拟器里断言，视觉截图留到真机补。
- 真机（含折叠屏、TalkBack、MIDI/输入法动画）未验；本地环境无 KVM，无法起模拟器。

## 剩余缺口（诚实记录）

1. **弹窗宽度/高度没有全局统一组件**：只给本次两个面板接入了 `panelMaxWidth` / `menuMaxHeightFraction`，
   其余 40+ 个设置页 `AlertDialog` 仍是各自写法。下一步应抽 `RmDialog`/`RmSheet` 包装并逐个替换，
   而不是靠 review 记忆。
2. **截图基线只覆盖聊天页与消息菜单**：用量面板需要已配置模型才会出现，CI 的免配置启动到不了；
   目前由 `MessageUsagePanelLayoutTest` 在 320dp/200% 字号下做真实渲染断言。
3. **列表密度只改了 MCP 一项**：设置页、模型页、搜索页、TTS 页的列表行高尚未逐页核对，
   但都走 `CardGroup`/`ListItem`，默认密度一致，没有再出现 22sp 标题这种偏离。
4. **动效**：本次没有新增动画，只沿用 `RmTheme.motion`；长会话滚动与流式输出的性能未做基准对比，
   改动仅涉及消息底部的统计行与两个弹层，不进入消息列表的组合路径。
