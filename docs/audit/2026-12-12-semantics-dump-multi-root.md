# 语义树取证自己会抛异常：多根场景把超时信息盖掉了

- 日期：2026-12-12
- 关联：第 18 轮加的「超时打印语义树」诊断（PR #862）
- 现场：run `48889148232` / job `150350887730`（`Instrumented tests (guards)`）

## 1. 现场

`MemoryFileSourceDetailTest#multipleDistinctSavedExcerptsAppearUnavailableWithoutGuessing`
失败，但报错不是断言，而是取证代码本身：

```
java.lang.AssertionError: Failed: assertExists.
Reason: Expected exactly '1' node but found '2' nodes that satisfy: (isRoot)
  at androidx.compose.ui.test.OutputKt.printToString(Output.kt:45)
  at ...MemoryFileSourceDetailTest.waitForText(MemoryFileSourceDetailTest.kt:139)
```

`onRoot()` 的语义是「恰好一个 Compose 根」。这个用例打开的是带对话框/弹层的详情页，
根有两个（Activity 根 + 对话框根），于是**等待超时后取证时自己崩了**，真正的
「等 `memory_source_unavailable` 超时」这一信息被替换成一条误导性的 assertExists。

## 2. 修复

新增 `app/src/androidTest/java/me/rerere/rikkahub/ui/testutil/SemanticsTreeDump.kt`：

- `ComposeTestRule.describeSemanticsTrees(maxDepth)` 用 `onAllNodes(isRoot())` 逐个根打印，
  多根时输出 `root #1 / root #2`；
- 整个取证过程包在 `runCatching` 里，取证失败时只输出 `<语义树不可用: ...>`，
  **永不掩盖原始超时**。

`ManagedFilePreviewDialogTest` 与 `MemoryFileSourceDetailTest` 两处 `waitForText` 改用它，
并删掉不再使用的 `onRoot` / `printToString` import。

说明：本次只改诊断代码，不改等待时长、不改断言、不加 retry。原始超时是否属模拟器抖动，
沿用既有口径继续观察；本次修的是「取证把现场吃掉」这个确定缺陷。

## 3. 边界

- 诊断代码在仪器化测试里，本地 Gradle 必 OOM，只能由 GitHub Actions 编译与执行；
  合入依据是该 PR 的 `Instrumented tests (guards)` 真跑。
- 85 项验收状态不变，产品代码零改动。
