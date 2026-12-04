# RM-020 折叠屏 / 平板：配置变更不重建 Activity，布局与状态连续

日期：2026-12-04
范围：`app/src/main/AndroidManifest.xml`、`app/src/main/java/me/rerere/rikkahub/ui/pages/chat/**`、
`app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/ChatAdaptiveFoldStateTest.kt`

## 问题

`ChatPage` 把「用户此刻在干什么」的界面状态放在 `remember` 里，位置在 `RouteActivity` 的
Compose 树上：

- `rememberDrawerState(...)`（`ChatPage.kt`）
- `rememberLazyListState()`（聊天滚动位置）
- `remember { ChatPageUiState() }`（概览 / 附件面板 / 删除确认）
- `rememberChatSelectionState()`（消息多选）

`RouteActivity` 在 `AndroidManifest.xml` 里声明的 `configChanges` 只有
`keyboardHidden|orientation|screenSize`，**缺 `screenLayout|smallestScreenSize`**。
折叠屏展开/合拢、分屏拖拽、部分厂商的「应用显示比例」改动只会改 `screenLayout` /
`smallestScreenSize` / `screenSize` 中的后两者，Activity 会被系统重建：

- `remember { ... }` 全部重新初始化 → 滚动位置回顶、多选清空、面板关闭；
- 输入草稿不丢（因为它在 `ChatVM` / `ChatDraftStore` 里），但「展开保持状态」在真机上
  只剩草稿这一项成立，其余都会回滚。

也就是说，PR #244 描述的「展开后保持会话与草稿」只在 Compose 预览 / 不重建的场景成立，
真机折叠一次就会看到滚动位置和多选状态回滚。

## 改动

`app/src/main/AndroidManifest.xml`（`RouteActivity`）：

```diff
-      android:configChanges="keyboardHidden|orientation|screenSize"
+      android:configChanges="keyboardHidden|orientation|screenSize|screenLayout|smallestScreenSize"
```

`android:windowSoftInputMode="adjustResize"` 保持不变（RM-004 的 IME 契约依赖它）。

补上两个 flag 之后，折叠与旋转只走 `onConfigurationChanged`：`LocalConfiguration`
更新 → `currentWindowDpSize()` 更新 → `ChatAdaptivePolicy.layoutFor(...)` 重新算单栏/双栏，
Compose 只重组受影响的子树，`remember` 状态对象原地保留。

## 用例

`app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/ChatAdaptiveFoldStateTest.kt`

1. `routeActivityHandlesFoldAndRotationWithoutRecreatingItself`
   - 从 `PackageManager.getActivityInfo(RouteActivity)` 读真实的 `configChanges`，
     断言 `orientation|screenSize|screenLayout|smallestScreenSize` 四位齐全；
   - 同时断言 `windowSoftInputMode` 仍是 `adjustResize`。
   - 这条断言直接守住本次修复：把任一 flag 删掉，CI 立刻红。
2. `expandingToTwoPanesKeepsComposerDraftAndTheStateHeldAboveTheShell`
   - 用生产组件 `ChatAdaptiveScaffold` + `ChatInput` 复现 `ChatPage` 的结构：
     界面状态 `remember { ChatPageUiState() }` 提到外壳之上；
   - 单栏 → 双栏：常驻列表栏出现、正文整体右移到列表栏右侧（不是被抽屉盖住）、
     输入框里的草稿原样保留、发送按钮命中区域仍 ≥48dp；
   - 双栏 → 单栏：草稿仍在，正文回到窗口左边缘；
   - 全程记录每次重组看到的 `ChatPageUiState` 实例，断言只有一个实例（切换形态没有重建状态）。

## 用例怎么模拟「折叠屏展开态」

`ChatAdaptiveFoldStateTest` 需要一块展开态宽度（≥600dp）的窗口，但 CI 模拟器是手机宽度：

- 直接把 `twoPane` 打开、画布仍是手机宽度 → 常驻抽屉吃掉大半宽度，输入行里的发送按钮被
  挤成 28dp 宽（CI 47281300256 / job 144867284962：`DpRect(width=28dp, height=48dp)`），
  这是场景不成立，不是组件缩水；
- 塞一个 `Modifier.requiredWidth(720.dp)` 的超宽 Box → 内容越出窗口，
  `assertIsDisplayed` 直接判「没显示」（CI 47283957611 / job 144867284962 之后那次）。

最终做法：把 1dp 对应的像素按比例改小（`LocalDensity provides Density(base.density * scale)`），
让**逻辑窗口宽度**变成 720dp。布局、断点判定、抽屉宽度与 48dp 命中区域全部仍按 dp 计算，
走的还是 `ChatAdaptiveScaffold` / `ChatInput` 的真实代码，断言（48dp 命中区域、两栏左右关系、
状态实例唯一、草稿保留）一条没放松。

## 判定入口

共享的 `daily-build` 仪器化批次不会跑这两个用例（它只跑 memory/dao/richtext/files/message 之外的固定批次），
所以新增 `rm020-foldable-config.yml`：只在 Manifest、`RouteActivity`、`ChatAdaptivePolicy`/
`ChatAdaptiveScaffold`/`ChatPage` 或该用例本身变化时触发，在 API 35 模拟器上跑
`ChatAdaptiveFoldStateTest`，并用 `scripts/ci/verify_android_test_results.py` 逐条要求通过
（`failure`/`error`/`skipped` 都判红）。

## 证据边界（如实标注）

- 本仓库本地环境没有 JDK / Android SDK，`connectedGithubDebugAndroidTest` 只能由 GitHub
  Actions 的模拟器判定；本文给出的结论以 PR 的 CI 结果为准。
- 用例验证的是「配置变更声明 + 外壳换形态时状态不重建」，**不等同于真机折叠屏人工验收**：
  真实折叠屏的折叠姿态、多窗口拖拽、厂商分屏行为仍需真机手动折一次确认。
- 用例不覆盖 `Activity` 真的被重建的情况（例如用户在开发者选项里改「最小宽度」）：
  那条路径上 `remember` 依旧会丢，需要 `rememberSaveable` 才能救，属于另一项工作，
  本次没有假装已经解决。
