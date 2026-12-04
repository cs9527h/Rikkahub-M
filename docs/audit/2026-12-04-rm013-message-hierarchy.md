# RM-013 聊天布局视觉层级（第三轮）

日期：2026-12-04
分支：`ui/rm013`
基线：`origin/master` @ `99b21ee9d`

## 一、上一轮已经做了什么

`docs/audit/2026-12-04-rm011-013-014-acceptance.md` 里 RM-013 的部分做了**纵向节奏**：
`ChatLayoutRhythm.gapAbove()` 让同角色连续消息贴紧（8dp）、换角色拉开（20dp），列表不再统一 12dp 间距。
剩下没做的是**横向层级与信息分层**。

## 二、这一轮补的三件事

### 1. 把「对齐 / 缩进 / 分层」收成一个纯数据规格

新增 `app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageVisualHierarchy.kt`：

- `ChatMessageLayer`：`Content` / `Actions` / `Meta` 三层；
- `ChatMessageVisualSpec`：内容对齐边、内容起始留白、气泡段间距、层顺序；
- `ChatMessageVisualHierarchy.specFor(role, chat = RmChatTokens())`：纯函数，按角色给规格。

之前这三件事分散在三处：用户气泡的 `padding(start = 24.dp)` 直接写在 `ChatMessage.kt` 里，
操作区自己对齐，时间戳和图标按钮挤在同一行。现在组件只负责把规格铺出来。

### 2. 时间戳从按钮行里拿出来，单独一层

`ChatMessageActionButtons`（`ui/components/message/ChatMessageActions.kt`）原来是：

```
FlowRow { 复制 / 重新生成 / 更多 / 分支选择 / 时间戳 }
```

改成：

```
FlowRow { 复制 / 重新生成 / 更多 / 分支选择 }   // Actions
Text(时间戳, labelSmall, onSurfaceVariant)      // Meta
```

两点动机：

- **层级**：操作是「可做」，时间是「参考」。挤在同一行时 `labelSmall` 的字和时间戳会被按钮的圆形底衬托得更弱，
  也没有任何「这是元信息」的提示。
- **稳定**：时间戳可以单独用设置关掉（`displaySetting.showDateTimeInMessage`）。它在按钮行里时，
  开关一关整个操作行宽度会跳变；现在操作行不受影响。

弱化方式没变：仍然是 `labelSmall` + `onSurfaceVariant`，**不**靠把正文压暗
（`RmMetadataContrastTest` 逐主题守着 4.5:1，见 RM-019）。

### 3. 操作区/时间戳跟随内容对齐边

`ChatMessage.kt` 里包住操作区的 `Column` 原来固定 `horizontalAlignment = Alignment.Start`，
用户消息（右对齐、带 24dp 起始缩进）的操作区因此贴在自己那一块的左侧，和气泡右边缘对不齐。
现在改成跟随 `visual.actionsFollowContentEdge`：用户消息 End、其余 Start。

## 三、token 变化（`RmChatTokens`）

| 新 token | 值 | 替换掉的硬编码 |
| --- | --- | --- |
| `userContentStartInset` | `RmSpace.Xxl`（24dp） | `Modifier.padding(start = 24.dp)` |
| `bubbleParagraphGap` | `RmSpace.Xs`（4dp） | 拆气泡段间距 `spacedBy(4.dp)`、注释块 `spacedBy(4.dp)` |
| `annotationRowGap` | `RmSpace.Sm`（8dp） | 注释行 `spacedBy(8.dp)` |
| `annotationBlockGap` | `RmSpace.Snug`（10dp） | 注释面板 `spacedBy(10.dp)` |

注释面板内边距 `padding(12.dp)` → `RmTheme.spacing.Md.value`；注释行 favicon `size(20.dp)` → `RmTheme.sizes.iconLarge.value`。

## 四、测试

`app/src/test/java/me/rerere/rikkahub/ui/components/message/ChatMessageVisualHierarchyTest.kt`（6 例）：

- `everyRoleHasAVisualSpec`：每个 `MessageRole` 都能拿到规格，三层各出现一次；
- `userMessagesAlignRightAndKeepTheStartInset`：用户消息 End + 起始留白取自 token 且 > 0；
- `assistantAndToolMessagesAlignLeftWithoutInset`：其余角色 Start、无缩进、操作区不跟随 End；
- `contentIsStrongestAndMetaIsWeakest`：内容必须第一、元信息必须最后、操作在元信息之前，下标唯一连续；
- `bothSidesShareTheSameParagraphGap`：两侧段间距一致且不超过起始留白；
- `specIsDeterministicAndTokenDriven`：换 token 规格就跟着变、同样入参结果一致。

这些是纯 Kotlin 断言，JVM 直接跑，不需要模拟器。

## 五、边界（明确没做）

1. **没有引入上游「钉住/吸顶用户消息」**：这条与 RM 的滚动锚点（RM-002/004）冲突，属红线行为，本轮不碰。
   `ChatMessageWindow`、`ChatScrollAnchor`、`followingLatest` 一行没改。
2. **没改纵向节奏**：`ChatLayoutRhythm` 与它的 4 个用例保持原样（上一轮已验收过映射关系）。
3. **消息头部的头像区没重构**：`ChatMessageAssistantAvatar` / `ChatMessageUserAvatar` 的双 weight 结构保留，
   本轮只处理对齐与分层。
4. **图片缩略图尺寸（72dp）与 favicon（18dp）未进 token**：`RmSizeTokens` 目前只覆盖抽屉/列表/分组图标那几档，
   图片缩略图属于媒体渲染，没有在本次一并收敛。
5. **真机观感未验收**：层级关系是纯数据断言，滚动中的实际观感、大字号下的折行、折叠屏宽度都仍需真机回归；
   上一轮新增的 `ChatMessageRhythmAndMenuTest`（androidTest）本轮没有改动。
6. **未改** `docs/OPTIMIZATION_PLAN.md`、`versionName`、任何功能行为与产品开关。

## 六、验证

本机无 JDK / Android SDK，Kotlin 单测由 CI 判定：

- `:app:testGithubDebugUnitTest --tests '*ChatMessageVisualHierarchyTest*' --tests '*ChatLayoutRhythmTest*'`
- `:app:testGithubDebugUnitTest`（全量，含 `RmMetadataContrastTest` 等元信息对比度用例）

CI 结果以 PR 上的 check 为准。
