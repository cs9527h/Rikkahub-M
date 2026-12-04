# RM-019 深色模式对比度：页面级全状态矩阵

日期：2026-12-04
分支：`ui/rm011-013-019`（RM-019 部分）
基线：`origin/master` @ `554b51884`

## 一、这次做了什么

[#230]（`bfbaf6580`）已经把对比度做到「7 套预设的 token 逐对断言」。本次把断言从 token 层推到
**页面 × 状态**层，并且凡是断言不达标的地方都去改真实配色，而不是下调阈值。

| 页面 | 覆盖的状态与元素 | 断言条数 |
| --- | --- | --- |
| 聊天页 | 正文/次要信息；助手气泡 `onSurface/surfaceContainerHigh`；用户气泡 `onPrimaryContainer/primaryContainer`；引用块 `tertiary/surfaceContainer` 与标记；行内代码；选中态 `primary@65%` 压 `surface`/`surfaceContainerLow`/`surfaceContainerHigh`；禁用态 `onSurface@45%`；加载/错误/空态 | 21 |
| 设置页 | 分组标题 `primary/surface`；行标题 `onSurface/surfaceBright`；行描述 `onSurfaceVariant/surfaceBright`；开关选中轨道/拇指；开关关闭描边与图标；禁用行；加载/错误/空态 | 15 |
| 会话列表 | 行标题；选中行（`surfaceVariant`）标题与置顶图标；日期分组头；空列表文案 | 7 |
| 抽屉 | 入口文字/图标、行尾图标、文件夹片选中/未选中、快速操作按钮图标 | 6 |
| 底栏（聊天输入区） | 输入正文、占位提示、发送图标、停止生成按钮、空输入时的禁用发送图标 | 6 |
| 主题页 / 文件页 / 关于页 | 沿用 [#230] 之后的页面组合（正常/加载/空） | 18 |

合计 **19 个页面状态组合、73 条断言** × 7 套预设深色配色。另外新增一条「气泡不透明度」用例：
设置项滑块范围是 10%–100%，气泡底色是容器色乘透明度后压在 `surface` 上，100%/50%/10% 三档都要单独算。

代码位置：

- `app/src/test/java/me/rerere/rikkahub/ui/theme/PageDarkContrastTest.kt`（扩写）
- `app/src/test/java/me/rerere/rikkahub/ui/theme/DarkContrastTest.kt`（禁用态改用真实 token 常量）
- 断言口径：正文 ≥4.5:1；图标/边框/选中态/禁用态 ≥3:1。阈值一处没动。

## 二、发现并修复的真实不达标项

下面每个数字都是对 7 套预设深色配色逐套算出来的（WCAG 2.2，相对亮度 + 半透明先合成再算）。

### 1. 禁用态在真实禁用底上只有 2.6–2.9:1

禁用态统一走 `RmTextEmphasis.disabled` = `onSurface` 乘透明度。原来的 38% 是照抄 Material，
它按 `surface` 算刚好过 3:1，但禁用内容实际落在更亮的容器上：

| 底 | 38%（旧） | 45%（新） |
| --- | --- | --- |
| `surfaceBright`（设置页列表行） | 2.61–2.82（Claude 2.61 / Black 2.82） | **3.06–3.33** |
| `surfaceContainerHigh`（聊天操作区、输入框） | 2.89–3.15 | **3.46–3.80** |

修复：`RmTextEmphasis.DISABLED_ALPHA` 0.38 → **0.45**（`ui/theme/RmTextEmphasis.kt`）。

### 2. 深色文本选中色在气泡/输入框上只有 2.82:1

选中底色是 `primary` 乘透明度。#230 把它从 40% 提到 60%，但那是按 `surface`/`surfaceContainer`
量的；正文真正被选中的地方是聊天气泡（`surfaceContainerHigh`）和输入框（`surfaceContainerLow`）。
Claude 深色在 60% 下只有 **2.82:1**。

| 底 | 60%（旧） | 65%（新） |
| --- | --- | --- |
| `surfaceContainerHigh` | 2.82（Claude）–4.88 | **3.06–5.42** |
| `surfaceContainerLow` | — | **3.44–6.30** |
| `surface` | 3.28–6.4 | **3.63–6.76** |

修复：`Contrast.DARK_TEXT_SELECTION_ALPHA` 0.60 → **0.65**（`ui/theme/Contrast.kt`，`Theme.kt` 的注释同步）。

### 3. 开关关闭态描边在 3 套主题里看不见

`CardGroup.switchItem` 原来用 Material 默认的 `uncheckedBorderColor = outline`：

| 主题 | `outline`/`surfaceBright`（旧） | `onSurfaceVariant`/`surfaceBright`（新） |
| --- | --- | --- |
| Minimal | **2.16** | 4.76 |
| Claude | **2.21** | 5.83 |
| Black | **2.97** | 4.75 |
| 其余 4 套 | 3.62–3.64 | 6.73–6.79 |

修复：显式给 `Switch` 传 `SwitchDefaults.colors(uncheckedBorderColor = onSurfaceVariant,
uncheckedIconColor = onSurfaceVariant, uncheckedTrackColor = surfaceContainerHighest)`
（`ui/components/ui/CardGroup.kt`）。`onSurfaceVariant` 在浅色主题同样 ≥5.12:1，明暗两侧一致。

### 4. 会话列表选中行取不到具体 token，无法断言

`ConversationItem` 的选中底色原来是 `surfaceColorAtElevation(8.dp)`（surface 上叠 primary 的
tonal elevation）。叠出来的颜色不是任何 scheme token，深色下既难断言、也容易和抽屉底色（
`surfaceContainerLow`）糊在一起。

修复：改成显式的 `surfaceVariant`（和抽屉里「当前助手」等既有选中态一致）：选中行标题
**7.22–12.6:1**、置顶图标 **4.82–6.3:1**（`ui/pages/chat/ConversationList.kt`）。

### 5. 顺带确认：气泡不透明度拉到最低也是安全的

`bubbleOpacity` 滑块 10%–100%，气泡容器乘透明度压在 `surface` 上。实测最淡一档：
用户正文 **8.04–14.38:1**、助手正文 **13.54–16.25:1**，全部远高于 4.5:1 —— 这一项以前没有任何用例，
现在钉住了（`darkBubblesStayReadableAtEveryBubbleOpacity`）。

## 三、仍未覆盖 / 已知限制（不要当成全页面验收）

1. **会话行的时间戳与未读徽标：未覆盖**。当前会话行只渲染标题 + 置顶图标 + 生成中指示点，
   产品里没有时间戳和未读徽标这两个元素，因此没有「时间/未读」的对比度可断言。要做的是加功能，
   不是补断言。
2. **用户气泡内部的文本选中高亮：不达标且未修**。全局选中色只有一份（`LocalTextSelectionColors`），
   在 `primaryContainer`（用户气泡）上 `primary@65%` 最高只有 **2.38:1（Claude）/ 4.99:1（Black）**，
   Minimal 2.93 也低于 3:1。要修只能改用户气泡的配色族或按表面切换选中色，属于改视觉方案，
   本次不动；用例里显式排除并在本文件记录，避免被误读成「已覆盖」。
3. **选中高亮上的文字对比度**：合成后正文与高亮之间最低约 2.24:1。WCAG 不要求选区文字达标
   （选中的是用户当前操作对象，且高亮是瞬时的），这里只守住「高亮范围本身 ≥3:1」。
4. **输入框描边**：`outlineVariant@50%` 属于装饰性描边，沿用 `PageContrastMatrixTest` 的既有结论
   （不对装饰线套 3:1），本次没有改。
5. **真机观感未验收**：所有断言都是纯 Kotlin 的配色计算，不是模拟器/真机截图比对。
   深色模式在低亮度屏、系统「增强对比度」开关、AMOLED 纯黑模式下的实际观感仍待真机。
6. **其它页面未进矩阵**：记忆、扩展、备份、图片生成、语音等页面仍有自己的 `dp`/颜色写法，
   本次矩阵只覆盖上表列出的页面与状态。

## 四、验证

本机是 Android 手机上的 proot Ubuntu，没有 JDK / Android SDK，Kotlin 单测只能在 CI 上判定：

- `:app:testGithubDebugUnitTest --tests '*PageDarkContrastTest*' --tests '*DarkContrastTest*'`
- `:app:testGithubDebugUnitTest`（全量，防连带）

CI 结果与合并状态以 PR 上的 check 为准；本文只记录改动方法与实测数值，不替代 CI 结论。
