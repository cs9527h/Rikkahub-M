# UI 规范（2.1.0 起的统一口径）

这份文档是 RM 界面改动的**前置约束**，不是事后说明。改任何页面、组件、弹窗之前先对照本页；
与本文冲突的实现按本文修改，除非在同一 PR 里先把本文改掉并说明理由。

目标只有一句：**功能丰富，界面克制。** 简洁不等于简陋，Expressive 不等于大卡片堆叠。

---

## 1. 信息层级

每条消息 / 每个页面只有三层：

| 层 | 内容 | 表现 |
| --- | --- | --- |
| 内容 | 正文、气泡、代码块、表单主体 | 占主要视觉重量 |
| 操作 | 复制、重新生成、编辑、更多 | 紧凑、可触达、不遮挡内容 |
| 元信息 | 时间、模型名、Token、统计 | 小字号、低强调，不与操作抢同一行 |

- 辅助信息不得抢占主要视觉空间：说明文字默认收起（可展开），或降为 `labelSmall` + `onSurfaceVariant`。
- 不重复展示同一信息：标题已经说清楚的，不再用一行 supporting text 复述。
  （例：设置页「备份与恢复」不再配一行「备份与恢复数据」。）

## 2. 间距 / 尺寸 / 圆角 / 动效

只允许从 `RmTheme`（`ui/theme/RmTokens.kt`）取值，不允许在 Composable 里裸写 `xx.dp` / `xx.sp`。
`RmTokenSourceGuardTest` 会对纳入收敛范围的文件直接失败。

| Token | 用途 |
| --- | --- |
| `RmSpace.Xs`(4) / `Sm`(8) / `Md`(12) / `Lg`(16) / `Xl`(20) / `Xxl`(24) / `Xxxl`(32) | 间距标度 |
| `RmTheme.list.rowCompact`(48) / `rowRegular`(52) | 列表与菜单行高 |
| `RmTheme.list.quickActionMinSize`(64) | 宫格单元最小边长（含图标与文字） |
| `RmTheme.list.menuMaxHeightFraction`(0.62) | 底部菜单最大高度占可用高度比例 |
| `RmTheme.list.panelMaxWidth`(640) | 平板/横屏面板最大宽度 |
| `RmTheme.list.progressTrackHeight`(4) | 细进度条高度 |
| `RmTheme.shapes.rounded(n)` | 圆角，只能用 `RmShapeTokens` 的档位 |
| `RmTheme.motion.*` | 动效：`fast` 用于按压反馈，`default` 用于常规进出，`slow` 用于整块重排 |

新增语义尺寸先加进 `RmListTokens` / `RmSizeTokens`，再在组件里引用；不要在组件里定义私有常量。

## 3. 卡片与容器

- **不给每个普通选项套独立大圆角卡片。** 菜单项、设置项、扩展项用整行点击区 + 行高控制密度。
- 卡片只用于「一个独立内容区块」：一组设置、一个表单、一段需要框住的内容。
- 危险操作（删除、清空）**只**用 `error` 色的图标与文字表达；不加整块 `errorContainer` 背景。
- 分割线不是必需品：用间距分组，必要时才用 `HorizontalDivider`。
- 背景色、阴影、高亮色最多同时出现一种强调手段。

## 4. 弹窗 / 底部面板

- 高度按内容决定，最多占可用高度的 `RmTheme.list.menuMaxHeightFraction`；超出后**内部滚动**。
- 宽度不超过 `RmTheme.list.panelMaxWidth`，平板横屏不拉满整行。
- 必须处理状态栏、导航栏、IME 与安全区：底部面板依赖 M3 默认 windowInsets，内容自身不要再叠加一次。
- 文本不许出现异常断行、重叠、裁切；数字用等宽数字（`fontFeatureSettings = "tnum"`），避免刷新时宽度跳动。
- 面板打开时，首屏要能读到「结论」，明细与口径说明放后面或折叠。

## 5. 自适应与无障碍

- 宽度判断用**有效宽度**：`可用宽度 ÷ 字体缩放`（`PanelAdaptivePolicy`）。字体放大 100% → 200% 时，
  两列指标自动竖排、四列宫格自动降为两列/三列。
- 必须覆盖 320 / 360 / 412dp、平板、折叠屏、横屏、100%~200% 系统字号。
- 触控目标不小于 48dp。允许「视觉 32dp + 命中区 48dp」，但不允许把命中区缩到 48dp 以下。
- 图标必须有 `contentDescription`（纯装饰时显式传 `null`），可点整行要带 `Role.Button`。
- 浅色 / 深色 / AMOLED / 动态配色 / 用户自定义背景下的文字对比度都要过 `RmMetadataContrastTest` 的口径。

## 6. 数据类面板的口径

数值面板一律「只展示服务端回报的值」，缺失就是未上报，不估算、不补 0。两个百分比不能混：

- **上下文占用** = (prompt + completion) ÷ 模型窗口；窗口未知时只显示已用值。
- **缓存命中率** = 缓存读取 ÷ (缓存读取 + 未命中输入)；缓存写入是写入成本，不算未命中。

统一实现：`data/ai/UsageMath.kt`（`CacheUsage` / `ContextOccupancy`）。消息用量面板与统计页必须共用它。

## 7. 回归门禁

提交前必须跑：

```bash
./gradlew :app:testGithubDebugUnitTest --tests "me.rerere.rikkahub.ui.theme.*" \
  --tests "me.rerere.rikkahub.ui.components.*" --tests "me.rerere.rikkahub.data.ai.UsageMath*"
./gradlew spotlessCheck
```

- `RmTokenSourceGuardTest`：纳入收敛的文件不许裸写 dp/sp，且必须真的消费 token 层。
- `PanelAdaptivePolicyTest`：320/360/412dp、平板、100%~200% 字号下的列数/横竖排。
- `UsageMathTest`、`MessageUsagePanelModelTest`：命中率、上下文、累计、缺失数据的口径。
- `MessageMenuPlanTest`：菜单分组不漏项、不重复、删除永远在最后。
- 真实渲染证据：`ui-screenshots` 工作流（`scripts/run-ui-capture.sh`）跑模拟器截图，浅色/深色各一组；
  改到聊天页、消息菜单时，同一次运行里会额外抓菜单展开态。

## 8. 明确禁止

1. 为了「显得简洁」删掉功能或把常用操作藏进二级菜单。
2. 为了「显得 Expressive」给普通列表项加大面积动效、发光、渐变高亮。
3. 用 `cachedTokens / promptTokens` 冒充缓存命中率。
4. 用固定 `400.dp` 之类的面板高度上限，导致小屏溢出或平板留白。
5. 在同一屏里堆两种以上强调手段（大卡片 + 高亮色 + 阴影 + 分割线）。
