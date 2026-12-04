# RM-011 M3 Expressive：token 收敛（第二轮）

日期：2026-12-04
分支：`ui/rm011`
基线：`origin/master` @ `99b21ee9d`

## 一、这一轮补的是什么

第一轮（PR #435 线上的 `docs/audit/2026-12-04-rm011-013-014-acceptance.md`）建了 token 层，
但真正接进去的只有 5 个文件：`Theme.kt`、`Type.kt`、`ChatMessage.kt`、`ChatMessageActions.kt`、
`ChatMessageAvatar.kt`、`ChatList.kt`、`CardGroup.kt`。抽屉、会话列表、设置页的大量取值还是各自写死，
所以「同一层信息在不同页面里尺寸不一样」的问题仍然存在。这一轮做两件事：

1. 补上缺的那一档标度：**尺寸**（图标 / 头像 / 状态点 / 抽屉与面板尺寸）；
2. 把抽屉、会话列表、分组卡片里剩下的裸 `dp` 全部收敛掉，并加一条**源码级守卫**，
   让「写回魔法数字」直接变成红色用例。

## 二、新增的尺寸标度（`RmSizeTokens`）

`app/src/main/java/me/rerere/rikkahub/ui/theme/RmTokens.kt`

| token | 值 | 原来的写法 |
| --- | --- | --- |
| `iconSmall` | 12dp | 置顶标记 `size(12.dp)`、选中勾 |
| `iconTight` | 14dp | 文件夹片类目图标 `size(14.dp)` |
| `icon` | 16dp | 列表项图标 `size(16.dp)` |
| `iconMedium` | 18dp | 抽屉入口行图标 `size(18.dp)` |
| `iconLarge` | 20dp | 圆形快捷操作图标 `size(20.dp)` |
| `iconAction` | 24dp | 输入区主操作图标 |
| `actionTarget` | 32dp | 行尾圆形点击区 `size(32.dp)` |
| `avatarSmall` | 40dp | 助手头像 `size(40.dp)`、分组图标 `size(40.dp)` |
| `avatarMedium` | 50dp | 抽屉头部头像 `size(50.dp)` |
| `dot` | 4dp | 「正在生成」指示点 `size(4.dp)` |
| `drawerWidth` | 300dp | `ChatDrawerContent(drawerWidth = 300.dp)` |
| `drawerCompactHeight` | 640dp | `windowHeight < 640.dp` |
| `sheetMaxHeight` | 400dp | 移动文件夹/新建文件夹面板 `heightIn(max = 400.dp)` |
| `tonalElevation` | 2dp | 选中行的 `tonalElevation = 2.dp` |

字号不新增参数：排版走 `RmTypeScale.applyTo(Typography)`（第一轮已接进 `Type.kt`），
组件用 `MaterialTheme.typography.*`，所以这一轮**没有**要收敛的 `sp`。

## 三、被收敛的文件（守卫范围）

| 文件 | 收敛的点 | 用的 token |
| --- | --- | --- |
| `ui/pages/chat/ConversationList.kt` | 列表行距、空列表卡片内外边距与圆角、日期头/置顶头内边距、会话行内边距、胶囊形状、置顶图标与状态点尺寸 | `RmSpace` / `RmTheme.spacing` / `RmTheme.shapes` / `RmTheme.sizes` |
| `ui/pages/chat/ChatDrawer.kt` | **44 处**：抽屉头部与入口行间距、头像尺寸、文件夹片内边距、移动/新建文件夹面板高度与内边距、选中行 tonal elevation、行尾点击区、快捷操作圆、排序按钮、助手行、抽屉宽度、低窗高阈值 | `RmSpace` / `RmTheme.spacing` / `RmTheme.sizes` / `RmSizeTokens()` |
| `ui/components/ui/CardGroup.kt` | 分组图标圆的 40/20dp、标题行 start4/top8/bottom8、预览里的 16dp 外边距 | `RmTheme.sizes` / `RmTheme.spacing` |

收敛后三个文件里只剩两处 `0.dp`（「无间距」）和一处 `surfaceColorAtElevation(8.dp)`
（取色参数，不是布局尺寸，颜色本身归 RM-019 管）。

## 四、源码级守卫（`RmTokenSourceGuardTest`）

`app/src/test/java/me/rerere/rikkahub/ui/theme/RmTokenSourceGuardTest.kt`

- `guardedFilesUseTokensInsteadOfRawDimensions`：读上述三个源文件，去掉行注释后扫
  `数字.dp` / `数字.sp`；除 `0.dp` 与显式白名单（带理由）外一律失败，失败信息带 `文件:行号`。
- `guardedFilesActuallyConsumeTheTokenLayer`：反向守卫——列进收敛清单的文件必须真的引用
  `RmTheme.` / `RmSpace.` / `RmSizeTokens(`，防止「只 import 不用」凑数。
- `tokenLayerDefinesEveryScaleUsedByComponents`：尺寸标度本身要有序（图标递增、状态点最小、
  抽屉宽于面板高度上限），否则组件只能回去写数字。

配套 `RmTokensTest` 新增两条：`sizeScaleIsOrderedAndCoversComponents`、
`spacingSemanticsStayInsideTheScale`（语义间距必须落在 `RmSpace` 标度上，且角色切换间距 > 同角色间距）。

## 五、边界与未覆盖

1. **只收敛了三个文件**：`ChatInput.kt`（约 50 处 dp，含 280/360/800dp 的输入区尺寸，属 RM-020
   自适应外壳的范围）、设置页各页面、助手页、记忆页、扩展页、图片生成等仍未收敛。要一次全推，
   需要逐页视觉回归；本轮不做，也不把它们加进守卫列表假装已收敛。
2. **动效 token 仍未接管 Material 组件**：`MaterialExpressiveTheme(motionScheme = MotionScheme.expressive())`
   用的还是 Material 提供的方案（`MotionScheme` 在 material3 1.5.0-rc01 没有自定义工厂）。
   `RmMotionTokens` 只用于自绘组件（按压、折叠、内容尺寸变化）。
3. **不启用 GoogleSansFlex 可变字体**：`Type.kt` 里被注释掉的写法是既有产品决策，不是缺实现。
4. **真机观感未验收**：尺寸与间距是纯数值映射，JVM 单测能证明「取值只有一个来源」，
   不能证明「看上去更好看」。折叠屏/大字号下的实际排版仍需真机回归。
5. **没有改动的部分**：`versionName`、产品行为、功能开关、`docs/OPTIMIZATION_PLAN.md` 一律未动。

## 六、验证

本机无 JDK / Android SDK，Kotlin 单测由 CI 判定：

- `:app:testGithubDebugUnitTest --tests '*RmTokensTest*' --tests '*RmTokenSourceGuardTest*'`
- `:app:testGithubDebugUnitTest`（全量，防连带）

CI 结果以 PR 上的 check 为准。

---

# 第三轮：设置/扩展页三文件收敛（2026-12-04，基线 `d4aae51e1`）

第二轮把抽屉、会话列表、分组卡片收敛干净，并把「裸 dp」守卫立起来。这一轮接着收**设置与扩展页**：
`SettingThemePage.kt`、`SettingMcpDetailPage.kt`、`PromptPage.kt` 三个文件里的 120 处裸 `dp`
全部改成 token 取值，并一起进了 `RmTokenSourceGuardTest` 的守卫列表。

## 一、新增的 token

`ui/theme/RmTokens.kt`：

| token | 值 | 为什么单独给位 |
| --- | --- | --- |
| `RmShapeTokens.card` | 16dp | 设置行/卡片既有视觉是 16dp，而形状标度里 `md=14`、`lg=20` 中间没有 16；给它一个语义位，而不是为了对齐标度把卡片悄悄改圆或改方 |
| `RmSizeTokens.scrollContentBottomInset` | 128dp | 长列表底部留白，原本在扩展页、服务商详情页、MCP 详情页各写一遍 |
| `RmSizeTokens.multilineEditorHeight` | 150dp | 多行编辑框（4 行可见） |
| `RmSizeTokens.multilineEditorHeightWide` | 200dp | 多行编辑框（5 行可见） |

间距一律走 `RmSpace` 标度（2/4/6/8/10/12/16/20/24/32/40），图标与点击区走 `RmSizeTokens`
（`icon`/`iconSmall`/`iconMedium`/`avatarSmall`/`actionTarget`）。

## 二、收敛结果（棘轮计数）

`python3 scripts/ci/rm011_expressive_inventory.py --baseline docs/perf/rm011-expressive-baseline.json`

| 类别 | 收敛前 | 收敛后 | 变化 |
| --- | --- | --- | --- |
| `literal_spacing` | 774 | 726 | −48 |
| `literal_shape` | 78 | 74 | −4 |
| `legacy_card` | 54 | 54 | 0 |
| `hardcoded_fontsize` | 19 | 19 | 0 |
| `hardcoded_color` / `legacy_divider` | 0 / 0 | 0 / 0 | 0 |

注意：`literal_spacing` 只统计 `padding(N.dp)` 与 `Arrangement.spacedBy(N.dp)` 这类**匿名**写法，
三个文件里带参数名的 `padding(start = 16.dp, …)` 不进这个计数——实际搬走的裸 `dp` 是 120 处，
棘轮数字只是**下界**。

## 三、组合期取值的处理

`SettingThemePage` 的色环圆点半径原本写在 `Canvas` 的绘制回调里（`10.dp.toPx()`）。
绘制回调不是 `@Composable`，不能直接读 `RmTheme`，所以改成在 `CustomThemeItem` 组合期用
`LocalDensity` 把 `shapes.sm` / `shapes.xs` 换算成像素再传进 `Canvas`，数值不变、取值仍只有一处。

## 四、守卫与测试

- `RmTokenSourceGuardTest.guardedFiles` += 上述三个文件：以后在这三个文件里写回 `16.dp` 直接红。
- `RmTokensTest.shapeScaleIsMonotonic` += 断言 `md < card < lg`。
- 单元测试（CI 判定，本机无 JDK）：
  `:app:testGithubDebugUnitTest --tests '*RmTokensTest*' --tests '*RmTokenSourceGuardTest*'` + 全量。

## 五、仍未覆盖（不勾选 RM-011 的理由）

1. 设置页其余页面（服务商详情 32 处、存储/备份 15 处、统计页 27 处含 6 个裸 `Card`、图片生成 14 处…）、
   助手页、记忆页、`ChatInput.kt`（属 RM-020 自适应外壳）仍未收敛，`legacy_card` 54 个也没动。
2. 动效 token 仍未接管 Material 组件（`MotionScheme` 无自定义工厂）。
3. **真机观感未验收**：token 化只能证明「取值只有一个来源」，不能证明「200% 字号 / 折叠屏下更好看」。
   这一条按计划书仍属 RM-011 的未完成项，所以本轮**不勾选** RM-011。
